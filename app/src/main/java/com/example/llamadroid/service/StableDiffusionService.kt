package com.example.llamadroid.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Binder
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.documentfile.provider.DocumentFile
import com.example.llamadroid.R
import com.example.llamadroid.LlamaApplication
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.data.binary.BinaryRepository
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.data.db.ModelType
import com.example.llamadroid.sd.SdComponentRole
import com.example.llamadroid.sd.SdInspectionCache
import com.example.llamadroid.sd.SdLoraConfigurationException
import com.example.llamadroid.sd.SdPipelineValidationException
import com.example.llamadroid.sd.dgl.*
import com.example.llamadroid.sd.validateSdLoraModelCompatibility
import com.example.llamadroid.sd.validateSdLoras
import com.example.llamadroid.util.AccelerationWorkload
import com.example.llamadroid.util.DebugLog
import com.example.llamadroid.util.DeviceAcceleration
import com.example.llamadroid.util.WakeLockManager
import com.example.llamadroid.util.getParcelableExtraCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

/**
 * Service to run stable-diffusion.cpp image generation.
 *
 * Generation is intentionally started by explicit service intents so the full
 * lifecycle is owned by the foreground service rather than the screen binder.
 */
class StableDiffusionService : Service() {

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val modeJobs = mutableMapOf<SdWorkLane, Job>()
    private val modeProcesses = mutableMapOf<SdWorkLane, Process>()
    private val modeLifecycleLock = Any()
    private val modeDiagnostics = mutableMapOf<SDMode, ActivityDiagnostics>()
    private val modeSessionIds = mutableMapOf<SdWorkLane, String>()
    private val foregroundTimeoutGate = ForegroundTimeoutGate()
    private val timedOutLanes = mutableSetOf<SdWorkLane>()
    private var workflowJob: Job? = null
    @Volatile
    private var workflowTimedOut = false
    private var notificationTaskId: Int? = null
    private lateinit var powerManager: PowerManager
    private var wakeLock: PowerManager.WakeLock? = null
    private var stallMonitorJob: Job? = null
    @Volatile
    private var postRunHealthJob: Job? = null
    @Volatile
    private var postRunHealthGeneration: Long = 0L
    private var idleStopJob: Job? = null
    @Volatile private var latestStartId: Int = 0
    @Volatile
    private var latestStageTimings = SdStageTimings()

    private val _generationState = kotlinx.coroutines.flow.MutableStateFlow<SDGenerationState>(SDGenerationState.Idle)
    val generationState: kotlinx.coroutines.flow.StateFlow<SDGenerationState> = _generationState

    private val _progress = kotlinx.coroutines.flow.MutableStateFlow(0f)
    val progress: kotlinx.coroutines.flow.StateFlow<Float> = _progress

    inner class LocalBinder : Binder() {
        fun getService(): StableDiffusionService = this@StableDiffusionService
    }

    override fun onBind(intent: Intent?): IBinder = binder

    private fun laneFor(mode: SDMode, useDistributedStateHolder: Boolean): SdWorkLane =
        SdWorkLane(mode, useDistributedStateHolder)

    private fun storeModeJob(mode: SDMode, useDistributedStateHolder: Boolean, job: Job) {
        synchronized(modeLifecycleLock) {
            modeJobs[laneFor(mode, useDistributedStateHolder)] = job
        }
    }

    private fun removeModeJob(mode: SDMode, useDistributedStateHolder: Boolean): Job? = synchronized(modeLifecycleLock) {
        modeJobs.remove(laneFor(mode, useDistributedStateHolder))
    }

    private fun clearCompletedModeJob(mode: SDMode, distributed: Boolean, job: Job): Boolean =
        synchronized(modeLifecycleLock) {
            val lane = laneFor(mode, distributed)
            val current = modeJobs[lane]
            if (current != null && current !== job) false else {
                if (current === job) modeJobs.remove(lane)
                true
            }
        }

    private fun storeModeProcess(mode: SDMode, useDistributedStateHolder: Boolean, process: Process) {
        synchronized(modeLifecycleLock) {
            modeProcesses[laneFor(mode, useDistributedStateHolder)] = process.also { ThermalGuard.watch(applicationContext, it) }
        }
    }

    private fun removeModeProcess(mode: SDMode, useDistributedStateHolder: Boolean): Process? = synchronized(modeLifecycleLock) {
        modeProcesses.remove(laneFor(mode, useDistributedStateHolder))
    }

    private fun removeModeRuntime(mode: SDMode, useDistributedStateHolder: Boolean): Pair<Job?, Process?> = synchronized(modeLifecycleLock) {
        val lane = laneFor(mode, useDistributedStateHolder)
        modeJobs.remove(lane) to modeProcesses.remove(lane)
    }

    private fun snapshotModeKeys(): List<SdWorkLane> = synchronized(modeLifecycleLock) {
        modeJobs.keys.toList()
    }

    private fun snapshotModeProcesses(): List<Process> = synchronized(modeLifecycleLock) {
        modeProcesses.values.toList()
    }

    private fun clearAllModeProcesses(): List<Process> = synchronized(modeLifecycleLock) {
        modeProcesses.values.toList().also { modeProcesses.clear() }
    }

    private fun clearAllModeJobs(): List<Job> = synchronized(modeLifecycleLock) {
        modeJobs.values.toList().also { modeJobs.clear() }
    }

    private fun hasActiveModeJobs(): Boolean = synchronized(modeLifecycleLock) {
        modeJobs.values.any { !it.isCompleted }
    }

    private fun hasActiveModeJob(mode: SDMode, useDistributedStateHolder: Boolean): Boolean = synchronized(modeLifecycleLock) {
        modeJobs[laneFor(mode, useDistributedStateHolder)]?.isCompleted == false
    }

    private fun isModeProcessAlive(mode: SDMode): Boolean = synchronized(modeLifecycleLock) {
        modeProcesses.any { (lane, process) -> lane.mode == mode && process.isAlive }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LlamaApplication.updateLocale(newBase))
    }

    override fun onCreate() {
        super.onCreate()
        GenerationDiagnosticsStore.init(applicationContext)
        powerManager = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "AI-Doomsday:StableDiffusion"
        ).apply {
            setReferenceCounted(false)
        }
        recordServiceBreadcrumb("service_created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        idleStopJob?.cancel()
        idleStopJob = null
        recordServiceBreadcrumb("start_command", intent?.action)
        when (intent?.action) {
            ACTION_START_GENERATION -> {
                val config = intent.getParcelableExtraCompat<SDConfig>(EXTRA_CONFIG)
                val useWorkflowStateHolder = intent.getBooleanExtra(EXTRA_USE_WORKFLOW_STATE_HOLDER, false)
                val useDistributedStateHolder = intent.getBooleanExtra(EXTRA_USE_DISTRIBUTED_STATE_HOLDER, false)
                if (config == null) {
                    surfaceStartFailure(getString(R.string.imagegen_error_missing_config))
                    stopIfNeverForegrounded(startId)
                } else if (!useDistributedStateHolder && GenerationQueueRuntime.isActive) {
                    getModeStateHolder(config.mode, useWorkflowStateHolder, false).updateState(
                        SDGenerationState.Error(getString(R.string.generation_queue_manual_wait))
                    )
                    stopIfNeverForegrounded(startId)
                } else if (hasActiveModeJob(config.mode, useDistributedStateHolder)) {
                    val message = getString(R.string.imagegen_error_already_running)
                    getModeStateHolder(config.mode, useWorkflowStateHolder, useDistributedStateHolder)
                        .updateState(SDGenerationState.Error(message))
                    _generationState.value = SDGenerationState.Error(message)
                    stopIfNeverForegrounded(startId)
                } else {
                    startGenerationSafely(config, useWorkflowStateHolder, useDistributedStateHolder, startId)
                }
            }
            ACTION_START_UPSCALE -> {
                val config = intent.getParcelableExtraCompat<SDUpscaleConfig>(EXTRA_UPSCALE_CONFIG)
                val useDistributedStateHolder = intent.getBooleanExtra(EXTRA_USE_DISTRIBUTED_STATE_HOLDER, false)
                if (config == null) {
                    surfaceStartFailure(getString(R.string.imagegen_error_missing_config))
                    stopIfNeverForegrounded(startId)
                } else if (!useDistributedStateHolder && GenerationQueueRuntime.isActive) {
                    getModeStateHolder(SDMode.UPSCALE, false, false).updateState(
                        SDGenerationState.Error(getString(R.string.generation_queue_manual_wait))
                    )
                    stopIfNeverForegrounded(startId)
                } else if (hasActiveModeJob(SDMode.UPSCALE, useDistributedStateHolder)) {
                    val message = getString(R.string.imagegen_error_already_running)
                    getModeStateHolder(SDMode.UPSCALE, false, useDistributedStateHolder)
                        .updateState(SDGenerationState.Error(message))
                    _generationState.value = SDGenerationState.Error(message)
                    stopIfNeverForegrounded(startId)
                } else {
                    startUpscaleSafely(config, useDistributedStateHolder, startId)
                }
            }
            ACTION_START_WORKFLOW -> {
                val workflowConfig = intent.getParcelableExtraCompat<SDWorkflowConfig>(EXTRA_WORKFLOW_CONFIG)
                if (workflowConfig == null) {
                    surfaceStartFailure(getString(R.string.imagegen_error_missing_config))
                    stopIfNeverForegrounded(startId)
                } else if (hasActiveWork()) {
                    val message = getString(R.string.imagegen_error_already_running)
                    SDModeStateHolder.workflowTxt2img.updateState(SDGenerationState.Error(message))
                    stopIfNeverForegrounded(startId)
                } else {
                    startWorkflowSafely(workflowConfig)
                }
            }
            ACTION_CANCEL_MODE -> {
                val useDistributedStateHolder = intent.getBooleanExtra(EXTRA_USE_DISTRIBUTED_STATE_HOLDER, false)
                intent.getStringExtra(EXTRA_MODE)
                    ?.let { runCatching { SDMode.valueOf(it) }.getOrNull() }
                    ?.let { cancelMode(it, useDistributedStateHolder) }
                stopIfNeverForegrounded(startId)
            }
            ACTION_CANCEL_WORKFLOW -> {
                cancelWorkflow()
                stopIfNeverForegrounded(startId)
            }
            ACTION_CANCEL_ALL -> {
                if (intent.matchesNotificationTask(notificationTaskId)) cancel()
                stopIfNeverForegrounded(startId)
            }
            else -> stopIfNeverForegrounded(startId)
        }
        return START_NOT_STICKY
    }

    /**
     * A service started with startForegroundService() must call startForeground() or stop itself,
     * otherwise Android kills the process. Early-return start paths and cancels on an idle service
     * call this: with no active work the fresh service stops at once.
     */
    private fun stopIfNeverForegrounded(startId: Int) {
        if (hasActiveWork()) return
        recordServiceBreadcrumb("start_rejected_stop", "startId=$startId")
        stopSelfResult(startId)
    }

/** Bound queue runs share the queue's foreground lifetime and notification. */
    fun isGenerationWakeLockHeld(): Boolean = wakeLock?.isHeld == true

    fun startQueued(config: SDConfig, onResult: (QueuedGenerationOutcome) -> Unit) {
        if (hasActiveModeJob(config.mode, false)) {
            onResult(QueuedGenerationOutcome.failed(getString(R.string.imagegen_error_already_running)))
            return
        }
        val binaryPath = config.sdBinaryPathOverride
        val issue = validateSdLaunchInputs(config.mode, config.modelPath, config.initImage,
            binaryPath, config.referenceImages)
        if (issue != null) {
            onResult(QueuedGenerationOutcome.failed(sdLaunchIssueMessage(this, config.mode, issue)))
            return
        }
        startGeneration(config, false, false, onResult)
    }

    fun startQueued(config: SDUpscaleConfig, onResult: (QueuedGenerationOutcome) -> Unit) {
        if (hasActiveModeJob(SDMode.UPSCALE, false)) {
            onResult(QueuedGenerationOutcome.failed(getString(R.string.imagegen_error_already_running)))
            return
        }
        val issue = validateSdLaunchInputs(SDMode.UPSCALE, config.modelPath,
            config.inputImagePath, config.sdBinaryPathOverride)
        if (issue != null) {
            onResult(QueuedGenerationOutcome.failed(sdLaunchIssueMessage(this, SDMode.UPSCALE, issue)))
            return
        }
        startUpscale(config, false, onResult)
    }

    private fun startGenerationSafely(
        config: SDConfig,
        useWorkflowStateHolder: Boolean,
        useDistributedStateHolder: Boolean,
        startId: Int
    ) {
        val launchDetails = buildSdLaunchBreadcrumbDetails(config)
        recordLaunchBreadcrumb(config.mode, "service_start_requested", launchDetails)

        val binaryPath = config.sdBinaryPathOverride
            ?: BinaryRepository(applicationContext).getSdBinary()?.absolutePath
        val launchIssue = validateSdLaunchInputs(
            mode = config.mode,
            modelPath = config.modelPath,
            inputImagePath = config.initImage,
            sdBinaryPath = binaryPath,
            referenceImagePaths = config.referenceImages
        )
        if (launchIssue != null) {
            val message = sdLaunchIssueMessage(this, config.mode, launchIssue)
            recordLaunchBreadcrumb(
                config.mode,
                "service_preflight_failed",
                "$launchDetails issue=${launchIssue.name}"
            )
            surfaceStartFailure(message, config.mode, useWorkflowStateHolder, useDistributedStateHolder)
            stopIfNeverForegrounded(startId)
            return
        }

        runCatching {
            recordLaunchBreadcrumb(config.mode, "service_foreground_starting", launchDetails)
            ensureForegroundTask()
            recordLaunchBreadcrumb(config.mode, "service_generation_handoff", launchDetails)
            startGeneration(config, useWorkflowStateHolder, useDistributedStateHolder)
        }.onFailure { throwable ->
            val message = throwable.message ?: getString(R.string.error_generic)
            DebugLog.log("[StableDiffusionService] Failed to start ${config.mode}: $message")
            recordLaunchBreadcrumb(
                config.mode,
                "service_start_failed",
                "$launchDetails error=${throwable.javaClass.simpleName}: $message"
            )
            surfaceStartFailure(message, config.mode, useWorkflowStateHolder, useDistributedStateHolder)
            failForegroundTask(message)
            cleanupAfterWork()
        }
    }

    private fun startWorkflowSafely(workflowConfig: SDWorkflowConfig) {
        val workflowDetails = buildString {
            append("txt2img{")
            append(buildSdLaunchBreadcrumbDetails(workflowConfig.txt2imgConfig))
            append("} upscale{")
            append(buildSdLaunchBreadcrumbDetails(workflowConfig.upscaleConfig))
            append("}")
        }
        recordServiceBreadcrumb("workflow_start_requested", workflowDetails)
        runCatching {
            recordServiceBreadcrumb("workflow_foreground_starting", workflowDetails)
            ensureForegroundTask()
            recordServiceBreadcrumb("workflow_generation_handoff", workflowDetails)
            startWorkflow(workflowConfig)
        }.onFailure { throwable ->
            val message = throwable.message ?: getString(R.string.error_generic)
            DebugLog.log("[StableDiffusionService] Failed to start workflow: $message")
            recordServiceBreadcrumb(
                "workflow_start_failed",
                "$workflowDetails error=${throwable.javaClass.simpleName}: $message"
            )
            SDModeStateHolder.workflowTxt2img.updateState(SDGenerationState.Error(message))
            SDModeStateHolder.workflowUpscale.updateState(SDGenerationState.Error(message))
            _generationState.value = SDGenerationState.Error(message)
            failForegroundTask(message)
            cleanupAfterWork()
        }
    }

    private fun startUpscaleSafely(config: SDUpscaleConfig, useDistributedStateHolder: Boolean, startId: Int) {
        val launchDetails = buildSdLaunchBreadcrumbDetails(config)
        recordLaunchBreadcrumb(SDMode.UPSCALE, "service_start_requested", launchDetails)

        val binaryPath = config.sdBinaryPathOverride
            ?: BinaryRepository(applicationContext).getSdBinary()?.absolutePath
        val launchIssue = validateSdLaunchInputs(
            mode = SDMode.UPSCALE,
            modelPath = config.modelPath,
            inputImagePath = config.inputImagePath,
            sdBinaryPath = binaryPath
        )
        if (launchIssue != null) {
            val message = sdLaunchIssueMessage(this, SDMode.UPSCALE, launchIssue)
            recordLaunchBreadcrumb(
                SDMode.UPSCALE,
                "service_preflight_failed",
                "$launchDetails issue=${launchIssue.name}"
            )
            surfaceStartFailure(message, SDMode.UPSCALE, false, useDistributedStateHolder)
            stopIfNeverForegrounded(startId)
            return
        }

        runCatching {
            recordLaunchBreadcrumb(SDMode.UPSCALE, "service_foreground_starting", launchDetails)
            ensureForegroundTask()
            recordLaunchBreadcrumb(SDMode.UPSCALE, "service_generation_handoff", launchDetails)
            startUpscale(config, useDistributedStateHolder)
        }.onFailure { throwable ->
            val message = throwable.message ?: getString(R.string.error_generic)
            DebugLog.log("[StableDiffusionService] Failed to start upscale: $message")
            recordLaunchBreadcrumb(
                SDMode.UPSCALE,
                "service_start_failed",
                "$launchDetails error=${throwable.javaClass.simpleName}: $message"
            )
            surfaceStartFailure(message, SDMode.UPSCALE, false, useDistributedStateHolder)
            failForegroundTask(message)
            cleanupAfterWork()
        }
    }

    private fun startGeneration(
        config: SDConfig,
        useWorkflowStateHolder: Boolean,
        useDistributedStateHolder: Boolean,
        queuedCallback: ((QueuedGenerationOutcome) -> Unit)? = null
    ) {
        cancelPostRunHealthSampling()
        val modeStateHolder = getModeStateHolder(config.mode, useWorkflowStateHolder, useDistributedStateHolder)
        modeStateHolder.easyOrigin.value = config.easyMode
        modeStateHolder.updatePrompt(config.prompt)
        ensureWakeLockHeld()
        modeSessionIds[laneFor(config.mode, useDistributedStateHolder)] = GenerationDiagnosticsStore.startSession(
            source = DIAGNOSTIC_SOURCE,
            mode = config.mode.name,
            details = buildSessionDetails(config, useWorkflowStateHolder),
            phase = "starting",
            wakeLockHeld = wakeLock?.isHeld == true,
            notificationActive = notificationTaskId != null,
            batteryExempt = powerManager.isIgnoringBatteryOptimizations(packageName),
            interactive = powerManager.isInteractive,
            powerSaveMode = powerManager.isPowerSaveMode
        )
        markActivity(config.mode, "starting")
        ensureStallMonitorRunning()

        val lane = laneFor(config.mode, useDistributedStateHolder)
        val completion = QueuedAttemptCompletion(queuedCallback)
        val job = serviceScope.launch(start = CoroutineStart.LAZY) {
            var queueOutcome = QueuedGenerationOutcome.interrupted(getString(R.string.generation_queue_interrupted))
            try {
                val result = executeGeneration(
                    config = config,
                    modeStateHolder = modeStateHolder,
                    exportSubfolder = subfolderForMode(config.mode),
                    useDistributedStateHolder = useDistributedStateHolder
                )
                markActivity(config.mode, "complete")
                _generationState.value = SDGenerationState.Complete(result)
                _progress.value = 1f
                modeStateHolder.updateState(SDGenerationState.Complete(result))
                queueOutcome = QueuedGenerationOutcome.succeeded(result)
                finishModeSession(config.mode, useDistributedStateHolder, "complete", File(config.modelPath).name)
                completeForegroundTask(getString(R.string.imagegen_notification_complete))
            } catch (cancelled: CancellationException) {
                if (isTimedOutLane(lane)) {
                    val message = timeoutMessage(cancelled)
                    queueOutcome = QueuedGenerationOutcome.interrupted(message)
                    publishTimeoutForLane(lane, message, event = "foreground_timeout_cancelled")
                    DebugLog.log("[StableDiffusionService] ${config.mode} stopped after foreground timeout")
                } else {
                    queueOutcome = if (cancelled.message == getString(R.string.action_cancelled))
                        QueuedGenerationOutcome.stopped()
                    else QueuedGenerationOutcome.interrupted(getString(R.string.generation_queue_interrupted))
                    markActivity(config.mode, "cancelled")
                    finishModeSession(config.mode, useDistributedStateHolder, "cancelled")
                    DebugLog.log("[StableDiffusionService] ${config.mode} cancelled")
                }
            } catch (e: Exception) {
                if (isTimedOutLane(lane)) {
                    val message = getString(R.string.imagegen_error_media_processing_timeout)
                    queueOutcome = QueuedGenerationOutcome.interrupted(message)
                    publishTimeoutForLane(lane, message, event = "foreground_timeout_failed")
                    DebugLog.log(
                        "[StableDiffusionService] ${config.mode} native process exited during foreground timeout: ${e.message}"
                    )
                } else {
                    val message = e.message ?: getString(R.string.error_generic)
                    queueOutcome = QueuedGenerationOutcome.failed(message)
                    markActivity(config.mode, "failed")
                    DebugLog.log("[StableDiffusionService] ${config.mode} failed: $message")
                    _generationState.value = SDGenerationState.Error(message)
                    modeStateHolder.updateState(SDGenerationState.Error(message))
                    finishModeSession(config.mode, useDistributedStateHolder, "failed", message)
                    failForegroundTask(message)
                }
            } finally {
                completion.record(queueOutcome)
            }
        }
        storeModeJob(config.mode, useDistributedStateHolder, job)
        job.invokeOnCompletion { cause ->
            val fallback = queuedFallback(cause, isTimedOutLane(lane),
                getString(R.string.imagegen_error_media_processing_timeout),
                getString(R.string.action_cancelled),
                getString(R.string.generation_queue_interrupted))
            try {
                if (clearCompletedModeJob(config.mode, useDistributedStateHolder, job)) {
                    removeModeProcess(config.mode, useDistributedStateHolder)
                    clearTimedOutLane(lane)
                    clearDiagnostics(config.mode)
                    cleanupAfterWork()
                }
            } catch (error: Exception) {
                DebugLog.log("[StableDiffusionService] queued cleanup failed: ${error.javaClass.simpleName}")
            } finally {
                completion.complete(fallback)
            }
        }
        job.start()
    }

    private fun startUpscale(
        config: SDUpscaleConfig,
        useDistributedStateHolder: Boolean,
        queuedCallback: ((QueuedGenerationOutcome) -> Unit)? = null
    ) {
        cancelPostRunHealthSampling()
        val modeStateHolder = getModeStateHolder(SDMode.UPSCALE, false, useDistributedStateHolder)
        ensureWakeLockHeld()
        modeSessionIds[laneFor(SDMode.UPSCALE, useDistributedStateHolder)] = GenerationDiagnosticsStore.startSession(
            source = DIAGNOSTIC_SOURCE,
            mode = SDMode.UPSCALE.name,
            details = buildUpscaleSessionDetails(config),
            phase = "starting",
            wakeLockHeld = wakeLock?.isHeld == true,
            notificationActive = notificationTaskId != null,
            batteryExempt = powerManager.isIgnoringBatteryOptimizations(packageName),
            interactive = powerManager.isInteractive,
            powerSaveMode = powerManager.isPowerSaveMode
        )
        markActivity(SDMode.UPSCALE, "starting")
        ensureStallMonitorRunning()

        val lane = laneFor(SDMode.UPSCALE, useDistributedStateHolder)
        val completion = QueuedAttemptCompletion(queuedCallback)
        val job = serviceScope.launch(start = CoroutineStart.LAZY) {
            var queueOutcome = QueuedGenerationOutcome.interrupted(getString(R.string.generation_queue_interrupted))
            try {
                val result = executeUpscaleGeneration(
                    config = config,
                    modeStateHolder = modeStateHolder,
                    useDistributedStateHolder = useDistributedStateHolder
                )
                markActivity(SDMode.UPSCALE, "complete")
                _generationState.value = SDGenerationState.Complete(result)
                _progress.value = 1f
                modeStateHolder.updateState(SDGenerationState.Complete(result))
                queueOutcome = QueuedGenerationOutcome.succeeded(result)
                finishModeSession(SDMode.UPSCALE, useDistributedStateHolder, "complete", File(config.modelPath).name)
                completeForegroundTask(getString(R.string.imagegen_notification_complete))
            } catch (cancelled: CancellationException) {
                if (isTimedOutLane(lane)) {
                    val message = timeoutMessage(cancelled)
                    queueOutcome = QueuedGenerationOutcome.interrupted(message)
                    publishTimeoutForLane(lane, message, event = "foreground_timeout_cancelled")
                    DebugLog.log("[StableDiffusionService] ${SDMode.UPSCALE} stopped after foreground timeout")
                } else {
                    queueOutcome = if (cancelled.message == getString(R.string.action_cancelled))
                        QueuedGenerationOutcome.stopped()
                    else QueuedGenerationOutcome.interrupted(getString(R.string.generation_queue_interrupted))
                    markActivity(SDMode.UPSCALE, "cancelled")
                    finishModeSession(SDMode.UPSCALE, useDistributedStateHolder, "cancelled")
                    DebugLog.log("[StableDiffusionService] ${SDMode.UPSCALE} cancelled")
                }
            } catch (e: Exception) {
                if (isTimedOutLane(lane)) {
                    val message = getString(R.string.imagegen_error_media_processing_timeout)
                    queueOutcome = QueuedGenerationOutcome.interrupted(message)
                    publishTimeoutForLane(lane, message, event = "foreground_timeout_failed")
                    DebugLog.log(
                        "[StableDiffusionService] ${SDMode.UPSCALE} native process exited during foreground timeout: ${e.message}"
                    )
                } else {
                    val message = e.message ?: getString(R.string.error_generic)
                    queueOutcome = QueuedGenerationOutcome.failed(message)
                    markActivity(SDMode.UPSCALE, "failed")
                    DebugLog.log("[StableDiffusionService] ${SDMode.UPSCALE} failed: $message")
                    _generationState.value = SDGenerationState.Error(message)
                    modeStateHolder.updateState(SDGenerationState.Error(message))
                    finishModeSession(SDMode.UPSCALE, useDistributedStateHolder, "failed", message)
                    failForegroundTask(message)
                }
            } finally {
                completion.record(queueOutcome)
            }
        }
        storeModeJob(SDMode.UPSCALE, useDistributedStateHolder, job)
        job.invokeOnCompletion { cause ->
            val fallback = queuedFallback(cause, isTimedOutLane(lane),
                getString(R.string.imagegen_error_media_processing_timeout),
                getString(R.string.action_cancelled),
                getString(R.string.generation_queue_interrupted))
            try {
                if (clearCompletedModeJob(SDMode.UPSCALE, useDistributedStateHolder, job)) {
                    removeModeProcess(SDMode.UPSCALE, useDistributedStateHolder)
                    clearTimedOutLane(lane)
                    clearDiagnostics(SDMode.UPSCALE)
                    cleanupAfterWork()
                }
            } catch (error: Exception) {
                DebugLog.log("[StableDiffusionService] queued cleanup failed: ${error.javaClass.simpleName}")
            } finally {
                completion.complete(fallback)
            }
        }
        job.start()
    }

    private fun startWorkflow(workflowConfig: SDWorkflowConfig) {
        cancelPostRunHealthSampling()
        val txt2imgHolder = SDModeStateHolder.workflowTxt2img
        val upscaleHolder = SDModeStateHolder.workflowUpscale
        txt2imgHolder.reset()
        upscaleHolder.reset()
        txt2imgHolder.updatePrompt(workflowConfig.txt2imgConfig.prompt)
        ensureWakeLockHeld()
        modeSessionIds[laneFor(SDMode.TXT2IMG, false)] = GenerationDiagnosticsStore.startSession(
            source = DIAGNOSTIC_SOURCE,
            mode = SDMode.TXT2IMG.name,
            details = buildSessionDetails(workflowConfig.txt2imgConfig, true),
            phase = "workflow-starting",
            wakeLockHeld = wakeLock?.isHeld == true,
            notificationActive = notificationTaskId != null,
            batteryExempt = powerManager.isIgnoringBatteryOptimizations(packageName),
            interactive = powerManager.isInteractive,
            powerSaveMode = powerManager.isPowerSaveMode
        )
        markActivity(SDMode.TXT2IMG, "workflow-starting")
        ensureStallMonitorRunning()

        workflowJob = serviceScope.launch {
            try {
                val txt2imgOutput = executeGeneration(
                    config = workflowConfig.txt2imgConfig,
                    modeStateHolder = txt2imgHolder,
                    exportSubfolder = null,
                    useDistributedStateHolder = false
                )
                txt2imgHolder.updateState(SDGenerationState.Complete(txt2imgOutput))
                finishModeSession(SDMode.TXT2IMG, false, "complete", File(workflowConfig.txt2imgConfig.modelPath).name)

                modeSessionIds[laneFor(SDMode.UPSCALE, false)] = GenerationDiagnosticsStore.startSession(
                    source = DIAGNOSTIC_SOURCE,
                    mode = SDMode.UPSCALE.name,
                    details = buildSessionDetails(workflowConfig.upscaleConfig, true),
                    phase = "starting",
                    wakeLockHeld = wakeLock?.isHeld == true,
                    notificationActive = notificationTaskId != null,
                    batteryExempt = powerManager.isIgnoringBatteryOptimizations(packageName),
                    interactive = powerManager.isInteractive,
                    powerSaveMode = powerManager.isPowerSaveMode
                )

                val finalOutput = executeGeneration(
                    config = workflowConfig.upscaleConfig,
                    modeStateHolder = upscaleHolder,
                    exportSubfolder = WORKFLOW_OUTPUT_SUBFOLDER,
                    useDistributedStateHolder = false
                )

                markActivity(SDMode.UPSCALE, "complete")
                upscaleHolder.updateState(SDGenerationState.Complete(finalOutput))
                finishModeSession(SDMode.UPSCALE, false, "complete", File(workflowConfig.upscaleConfig.modelPath).name)
                completeForegroundTask(getString(R.string.workflow_complete))
            } catch (cancelled: CancellationException) {
                if (workflowTimedOut) {
                    val message = timeoutMessage(cancelled)
                    publishWorkflowTimeout(message, event = "foreground_timeout_cancelled")
                    DebugLog.log("[StableDiffusionService] Workflow stopped after foreground timeout")
                } else {
                    markActivity(SDMode.TXT2IMG, "workflow-cancelled")
                    markActivity(SDMode.UPSCALE, "workflow-cancelled")
                    finishModeSession(SDMode.TXT2IMG, false, "cancelled")
                    finishModeSession(SDMode.UPSCALE, false, "cancelled")
                    DebugLog.log("[StableDiffusionService] Workflow cancelled")
                }
            } catch (e: Exception) {
                if (workflowTimedOut) {
                    val message = getString(R.string.imagegen_error_media_processing_timeout)
                    publishWorkflowTimeout(message, event = "foreground_timeout_failed")
                    DebugLog.log(
                        "[StableDiffusionService] Workflow native process exited during foreground timeout: ${e.message}"
                    )
                } else {
                    val message = e.message ?: getString(R.string.error_generic)
                    markActivity(SDMode.TXT2IMG, "workflow-failed")
                    markActivity(SDMode.UPSCALE, "workflow-failed")
                    finishModeSession(SDMode.TXT2IMG, false, "failed", message)
                    finishModeSession(SDMode.UPSCALE, false, "failed", message)
                    DebugLog.log("[StableDiffusionService] Workflow failed: $message")
                    val activeHolder = when {
                        upscaleHolder.state.value is SDGenerationState.Generating -> upscaleHolder
                        else -> txt2imgHolder
                    }
                    activeHolder.updateState(SDGenerationState.Error(message))
                    failForegroundTask(message)
                }
            } finally {
                workflowJob = null
                workflowTimedOut = false
                clearDiagnostics(SDMode.TXT2IMG)
                clearDiagnostics(SDMode.UPSCALE)
                cleanupAfterWork()
            }
        }
    }

    private suspend fun executeGeneration(
        config: SDConfig,
        modeStateHolder: SDModeStateHolder,
        exportSubfolder: String?,
        useDistributedStateHolder: Boolean
    ): String = withContext(Dispatchers.IO) {
        val startedAtMs = SystemClock.elapsedRealtime()
        latestStageTimings = SdStageTimings()
        val startingSnapshot = buildStartingSnapshot(config)
        _generationState.value = SDGenerationState.Generating(startingSnapshot)
        _progress.value = 0f
        modeStateHolder.updateState(SDGenerationState.Generating(startingSnapshot))
        modeStateHolder.updateTotalSteps(startingSnapshot.totalSteps)
        updateNotification(buildImageNotificationText(config.mode, startingSnapshot), startingSnapshot.progress)
        markActivity(config.mode, "starting")

        val result = SdEngineRunTracker.track(config) { runGeneration(config, modeStateHolder, useDistributedStateHolder) }
        val outputFile = File(result)
        markActivity(config.mode, "post-processing")
        postProcessOutputIfNeeded(config, outputFile)
        markActivity(config.mode, "exporting")
        exportImageIfConfigured(outputFile, exportSubfolder)
        writeImageMetadata(config, outputFile, SystemClock.elapsedRealtime() - startedAtMs, latestStageTimings)
        markActivity(config.mode, "generated")
        clearDiagnostics(config.mode)
        result
    }

    private suspend fun executeUpscaleGeneration(
        config: SDUpscaleConfig,
        modeStateHolder: SDModeStateHolder,
        useDistributedStateHolder: Boolean
    ): String = withContext(Dispatchers.IO) {
        val startedAtMs = SystemClock.elapsedRealtime()
        val startingSnapshot = buildStartingSnapshot(config.upscaleRepeats.coerceAtLeast(1))
        _generationState.value = SDGenerationState.Generating(startingSnapshot)
        _progress.value = 0f
        modeStateHolder.updateState(SDGenerationState.Generating(startingSnapshot))
        modeStateHolder.updateTotalSteps(startingSnapshot.totalSteps)
        updateNotification(buildImageNotificationText(SDMode.UPSCALE, startingSnapshot), startingSnapshot.progress)
        markActivity(SDMode.UPSCALE, "starting")

        val result = SdEngineRunTracker.track { runUpscaleGeneration(config, modeStateHolder, useDistributedStateHolder) }
        val outputFile = File(result)
        markActivity(SDMode.UPSCALE, "exporting")
        exportImageIfConfigured(outputFile, subfolderForMode(SDMode.UPSCALE))
        writeUpscaleImageMetadata(config, outputFile, SystemClock.elapsedRealtime() - startedAtMs)
        markActivity(SDMode.UPSCALE, "generated")
        clearDiagnostics(SDMode.UPSCALE)
        result
    }

    private suspend fun runGeneration(
        config: SDConfig,
        modeStateHolder: SDModeStateHolder,
        useDistributedStateHolder: Boolean
    ): String = withContext(Dispatchers.IO) {
        SdGenerationProcessLock.withLock {
        val binaryRepo = BinaryRepository(applicationContext)
        val sdBinary = config.sdBinaryPathOverride?.let(::File) ?: binaryRepo.getSdBinary()

        if (sdBinary == null || !sdBinary.exists()) {
            throw IllegalStateException(getString(R.string.video_gen_error_sd_binary_missing))
        }
        if (config.sdBinaryPathOverride == null) binaryRepo.sdCpuFallbackReason(sdBinary)?.let { announceSdCpuFallback(this@StableDiffusionService, it) { m -> modeStateHolder.updateState(SDGenerationState.Generating(SdProgressTracker.buildStartingSnapshot(1, statusText = m))) } }
        runCatching {
            runGenerationWithBinary(config, modeStateHolder, binaryRepo, sdBinary, useDistributedStateHolder)
        }.getOrElse { error ->
            val cpuBinary = binaryRepo.getCpuSdBinary()
            if (shouldRetrySdGenerationOnCpu(sdBinary, cpuBinary, config.distributedRuntime, error)) {
                announceSdCpuRetry(this@StableDiffusionService, sdBinary, error) { modeStateHolder.updateState(SDGenerationState.Generating(it)) }
                runGenerationWithBinary(config, modeStateHolder, binaryRepo, requireNotNull(cpuBinary), useDistributedStateHolder)
            } else {
                throw error
            }
        }
        }
    }

    private suspend fun runGenerationWithBinary(
        config: SDConfig,
        modeStateHolder: SDModeStateHolder,
        binaryRepo: BinaryRepository,
        sdBinary: File,
        useDistributedStateHolder: Boolean
    ): String = coroutineScope {
        validateSdLoraLaunch(config)
        validateOptionalComponentFile(
            config.textualInversionPath,
            getString(R.string.sd_type_textual_inversion)
        )
        DeviceAcceleration.reportActiveBinary(AccelerationWorkload.STABLE_DIFFUSION, sdBinary)

        val binaryCapabilities = probeSdBinaryCapabilities(applicationContext, sdBinary, binaryRepo)
        val args = mutableListOf(sdBinary.absolutePath)
        lateinit var launchPlan: SdLaunchPlan
        val effectiveConfig = config.copy(
            maxVramCpuGiB = effectiveSdMaxVramCpuGiBForBinary(sdBinary, config.maxVramCpuGiB),
            sdRuntimeBackendMode = effectiveSdRuntimeBackendModeForBinary(sdBinary, config.sdRuntimeBackendMode)
        )
        try {
            val pipeline = if (effectiveConfig.mode == SDMode.UPSCALE) {
                null
            } else {
                resolveSdPipelineForLaunch(this@StableDiffusionService, effectiveConfig)
            }
            pipeline?.let { resolved ->
                val inspection = resolved.inspection
                recordModeBreadcrumb(
                    mode = effectiveConfig.mode,
                    event = "pipeline_validated",
                    phase = "inspecting_model",
                    details = buildList {
                        add("model=${File(effectiveConfig.modelPath).name}")
                        add("modelBytes=${File(effectiveConfig.modelPath).length()}")
                        add("configuredFamily=${effectiveConfig.modelFamily ?: "unknown"}")
                        add("detectedFamily=${inspection?.detectedFamily?.storedValue ?: "unknown"}")
                        add("layout=${resolved.mainLayout.storedValue}")
                        add("inspectionVersion=${inspection?.inspectionVersion ?: 0}")
                        inspection?.headerFingerprint?.take(16)?.let { add("fingerprint=$it") }
                        add("binary=${sdBinary.name}")
                    }.joinToString(" ")
                )
            }
            args.addAll(planSdLaunch(effectiveConfig, pipeline, binaryCapabilities).also { launchPlan = it }.prepare(File(cacheDir, "sd-dgl")))
        } catch (e: SdDglUnsupportedException) {
            throw SdConfigurationException(sdDglUnsupportedMessage(this@StableDiffusionService, e))
        } catch (e: SdIpAdapterConfigurationException) {
            throw SdConfigurationException(sdIpAdapterErrorMessage(this@StableDiffusionService, e))
        } catch (e: SdADetailerConfigurationException) {
            throw SdConfigurationException(sdADetailerErrorMessage(this@StableDiffusionService, e))
        } catch (e: SdMissingComponentsException) {
            throw IllegalStateException(
                getString(
                    R.string.imagegen_error_missing_required_components,
                    e.roles.joinToString(", ") { componentRoleLabel(it) }
                )
            )
        } catch (e: SdUnsupportedFlagsException) {
            throw IllegalStateException(
                getString(
                    R.string.imagegen_error_binary_missing_flags,
                    e.flags.joinToString(", ")
                )
            )
        } catch (e: SdReferenceImageException) {
            throw IllegalStateException(getString(when (e.issue) {
                SdReferenceImageIssue.LIMIT_EXCEEDED -> R.string.imagegen_reference_images_limit_error
                SdReferenceImageIssue.BLANK_PATH -> R.string.imagegen_reference_image_path_error
            }))
        } catch (e: SdImageDimensionException) {
            throw IllegalStateException(
                getString(R.string.imagegen_qwen_dimensions_multiple, e.multipleOf)
            )
        } catch (e: SdUnsupportedModesException) {
            throw IllegalStateException(
                getString(
                    R.string.imagegen_error_binary_missing_modes,
                    e.modes.joinToString(", ")
                )
            )
        } catch (e: SdDisallowedDistributedFlagException) {
            throw IllegalStateException(getString(R.string.sd_dist_error_row_split_not_supported))
        } catch (e: SdPipelineValidationException) {
            throw IllegalStateException(
                sdPipelineIssueMessage(this@StableDiffusionService, e.pipeline.blockingIssues.firstOrNull())
            )
        }
        DebugLog.log("[StableDiffusionService] Running command: ${args.joinToString(" ")}")
        if (config.mode == SDMode.UPSCALE) {
            recordModeBreadcrumb(
                mode = config.mode,
                event = "command_prepared",
                phase = "launching",
                details = args.joinToString(" ").take(COMMAND_BREADCRUMB_LIMIT)
            )
        }

        val pb = ProcessBuilder(args)
            .redirectErrorStream(true)
            .directory(sdBinary.parentFile)

        val libDir = File(applicationContext.filesDir, "lib").apply { mkdirs() }
        setupSdLibrarySymlinks(sdBinary.parentFile, libDir, sdBinary.absolutePath)
        pb.environment()["LD_LIBRARY_PATH"] = sdProcessLibraryPath(binaryRepo, sdBinary, libDir)
        HexagonLaunchSupport.applyEnvironment(pb.environment(), sdBinary, applicationContext.filesDir)
        pb.environment().putAll(sdRpcClientEnvironment(config.distributedRuntime))
        runSdDglPreflight(this@StableDiffusionService, launchPlan, sdBinary, pb.environment())

        val process = pb.start()
        storeModeProcess(config.mode, useDistributedStateHolder, process)
        val progressTracker = SdProgressTracker(
            totalStepsHint = when (config.mode) {
                SDMode.UPSCALE -> config.upscaleRepeats.coerceAtLeast(1)
                SDMode.TXT2IMG, SDMode.IMG2IMG, SDMode.ADETAILER -> config.steps.coerceAtLeast(1)
            },
            startedAtMs = SystemClock.elapsedRealtime(),
            isDgl = launchPlan.dglJob != null, expectedSamplingPasses = launchPlan.dglJob?.expectedSamplingPasses ?: 1
        )
        val nativeOutput = SdNativeOutputBuffer()
        val etaTickerJob = launch {
            while (isActive) {
                delay(1000)
                progressTracker.tick(SystemClock.elapsedRealtime())?.let { liveSnapshot ->
                    val snapshot = liveSnapshot.copy(
                        statusText = withStageTimings(buildImageProgressStatus(liveSnapshot), latestStageTimings)
                    )
                    _progress.value = snapshot.progress
                    _generationState.value = SDGenerationState.Generating(snapshot)
                    modeStateHolder.updateState(SDGenerationState.Generating(snapshot))
                    modeStateHolder.updateTotalSteps(snapshot.totalSteps)
                    updateNotification(
                        buildImageNotificationText(config.mode, snapshot),
                        snapshot.progress
                    )
                }
            }
        }

        val lastOutputAtMs = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
        val watchdog = SdHelperWatchdog.startFor(this@StableDiffusionService, config.distributedRuntime, useDistributedStateHolder, process) { lastOutputAtMs.get() }
        try {
            process.inputStream.bufferedReader().use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    nativeOutput.add(line)
                    lastOutputAtMs.set(System.currentTimeMillis())
                    markNativeOutput(config.mode)
                    DebugLog.log("SD: $line")
                    latestStageTimings = latestStageTimings.withLine(line)
                    progressTracker.update(line, SystemClock.elapsedRealtime())?.let { parsedSnapshot ->
                        markProgressActivity(config.mode, parsedSnapshot)
                        val snapshot = parsedSnapshot.copy(
                            statusText = withStageTimings(buildImageProgressStatus(parsedSnapshot), latestStageTimings)
                        )
                        _progress.value = snapshot.progress
                        _generationState.value = SDGenerationState.Generating(snapshot)
                        modeStateHolder.updateState(SDGenerationState.Generating(snapshot))
                        modeStateHolder.updateTotalSteps(snapshot.totalSteps)
                        updateNotification(
                            buildImageNotificationText(config.mode, snapshot),
                            snapshot.progress
                        )
                    }

                    line = reader.readLine()
                }
            }
        } catch (e: java.io.IOException) {
            // cancelMode() closes the pipes while this coroutine reads them: that is a cancel, not a failure.
            if (watchdog?.lost != true) {
                ensureActive()
                throw e
            }
        } finally {
            etaTickerJob.cancel()
            watchdog?.stop()
        }
        watchdog?.lostMessage(this@StableDiffusionService)?.let { throw IllegalStateException(it) }

        val exitCode = process.waitFor()
        DebugLog.log("[StableDiffusionService] Process exited with code $exitCode")
        if (exitCode != 0) {
            val failureReport = SdNativeFailureClassifier.classify(
                exitCode = exitCode,
                recentOutput = nativeOutput.snapshot(),
                stage = progressTracker.currentSnapshot()?.phase,
                acceleratorBinary = DeviceAcceleration.isAcceleratorBinary(sdBinary)
            )
            recordModeBreadcrumb(
                mode = config.mode,
                event = "native_failure_classified",
                phase = failureReport.stage?.diagnosticName,
                details = buildString {
                    append(failureReport.technicalSummary)
                    append(" model=")
                    append(File(config.modelPath).name)
                    append(" binary=")
                    append(sdBinary.name)
                }
            )
            if (failureReport.category == SdFailureCategory.ACCELERATOR_FAILURE) {
                val detail = "Stable Diffusion accelerator ${sdBinary.name} failed with exit code $exitCode."
                DebugLog.log("[StableDiffusionService] $detail")
                DeviceAcceleration.reportRuntimeFailure(AccelerationWorkload.STABLE_DIFFUSION, detail)
            }
            throw SdNativeFailureException(
                report = failureReport,
                message = sdDistributedExitMessage(this@StableDiffusionService, sdBinary, failureReport, config.distributedRuntime)
            )
        }
        if (!File(config.outputPath).isFile) {
            throw RuntimeException(sdEngineNoImageMessage(this@StableDiffusionService, sdBinary))
        }
        sdRejectBlankAcceleratorOutput(this@StableDiffusionService, sdBinary, File(config.outputPath))

        config.outputPath
    }

    private suspend fun runUpscaleGeneration(
        config: SDUpscaleConfig,
        modeStateHolder: SDModeStateHolder,
        useDistributedStateHolder: Boolean
    ): String = withContext(Dispatchers.IO) {
        SdGenerationProcessLock.withLock {
        val binaryRepo = BinaryRepository(applicationContext)
        val sdBinary = config.sdBinaryPathOverride?.let(::File) ?: binaryRepo.getSdBinary()

        if (sdBinary == null || !sdBinary.exists()) {
            throw IllegalStateException(getString(R.string.video_gen_error_sd_binary_missing))
        }
        runCatching {
            runUpscaleGenerationWithBinary(config, modeStateHolder, binaryRepo, sdBinary, useDistributedStateHolder)
        }.getOrElse { error ->
            val cpuBinary = binaryRepo.getCpuSdBinary()
            if (shouldRetrySdGenerationOnCpu(sdBinary, cpuBinary, config.distributedRuntime, error)) {
                announceSdCpuRetry(this@StableDiffusionService, sdBinary, error) { modeStateHolder.updateState(SDGenerationState.Generating(it)) }
                runUpscaleGenerationWithBinary(config, modeStateHolder, binaryRepo, requireNotNull(cpuBinary), useDistributedStateHolder)
            } else {
                throw error
            }
        }
        }
    }

    private suspend fun validateSdLoraLaunch(config: SDConfig) {
        val baseLoras = config.resolvedLoras()
        val detailLoras = config.adetailer?.loras.orEmpty()
        val allLoras = baseLoras + detailLoras
        if (allLoras.isEmpty()) return

        val validated = try {
            // The base and ADetailer passes are independent native scopes. Reusing
            // one adapter in both is valid; duplicates remain rejected within
            // either ordered stack.
            validateSdLoras(baseLoras, requireReadableFiles = true) +
                validateSdLoras(detailLoras, requireReadableFiles = true)
        } catch (error: SdLoraConfigurationException) {
            throw IllegalStateException(
                getString(R.string.imagegen_error_lora_invalid, error.message.orEmpty())
            )
        }

        // The AI-tool API and the bundled pickers select installed model rows,
        // but old saved commands can still contain a readable external path.
        // Validate compatibility whenever the database has provenance for the
        // selected adapter; do not reject legacy external files merely because
        // an older database cannot describe their family.
        val database = AppDatabase.getDatabase(applicationContext)
        val models = database.modelDao().getModelsByTypesSync(
            listOf(ModelType.SD_CHECKPOINT, ModelType.SD_DIFFUSION, ModelType.SD_LORA)
        )
        val baseModel = models.firstOrNull { it.path == config.modelPath }
        if (baseModel != null) {
            val knownLoras = models.filter { model ->
                model.type == ModelType.SD_LORA && validated.any { it.path == model.path }
            }
            val issues = validateSdLoraModelCompatibility(baseModel, knownLoras)
            if (issues.isNotEmpty()) {
                val details = issues.joinToString(", ") { issue ->
                    "${issue.index}:${issue.code.name.lowercase()}"
                }
                throw IllegalStateException(
                    getString(R.string.imagegen_error_lora_invalid, details)
                )
            }
        }
    }

    private fun validateOptionalComponentFile(path: String?, label: String) {
        val selectedPath = path?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val selectedFile = File(selectedPath)
        if (!selectedFile.isFile || !selectedFile.canRead()) {
            throw IllegalStateException(
                getString(
                    R.string.imagegen_error_component_file_missing,
                    label,
                    selectedPath
                )
            )
        }
    }

    private suspend fun runUpscaleGenerationWithBinary(
        config: SDUpscaleConfig,
        modeStateHolder: SDModeStateHolder,
        binaryRepo: BinaryRepository,
        sdBinary: File,
        useDistributedStateHolder: Boolean
    ): String = coroutineScope {
        DeviceAcceleration.reportActiveBinary(AccelerationWorkload.STABLE_DIFFUSION, sdBinary)

        val binaryCapabilities = probeSdBinaryCapabilities(applicationContext, sdBinary, binaryRepo)
        val args = mutableListOf(sdBinary.absolutePath)
        val effectiveConfig = config.copy(
            maxVramCpuGiB = effectiveSdMaxVramCpuGiBForBinary(sdBinary, config.maxVramCpuGiB)
        )
        try {
            args.addAll(buildSdUpscaleCommandArgs(effectiveConfig, binaryCapabilities))
        } catch (e: SdUnsupportedFlagsException) {
            throw IllegalStateException(
                getString(
                    R.string.imagegen_error_binary_missing_flags,
                    e.flags.joinToString(", ")
                )
            )
        } catch (e: SdDisallowedDistributedFlagException) {
            throw IllegalStateException(getString(R.string.sd_dist_error_row_split_not_supported))
        }

        DebugLog.log("[StableDiffusionService] Running upscale command: ${args.joinToString(" ")}")
        recordModeBreadcrumb(
            mode = SDMode.UPSCALE,
            event = "command_prepared",
            phase = "launching",
            details = args.joinToString(" ").take(COMMAND_BREADCRUMB_LIMIT)
        )

        val pb = ProcessBuilder(args)
            .redirectErrorStream(true)
            .directory(sdBinary.parentFile)

        val libDir = File(applicationContext.filesDir, "lib").apply { mkdirs() }
        setupSdLibrarySymlinks(sdBinary.parentFile, libDir, sdBinary.absolutePath)
        pb.environment()["LD_LIBRARY_PATH"] = sdProcessLibraryPath(binaryRepo, sdBinary, libDir)
        HexagonLaunchSupport.applyEnvironment(pb.environment(), sdBinary, applicationContext.filesDir)
        pb.environment().putAll(sdRpcClientEnvironment(config.distributedRuntime))

        val process = pb.start()
        storeModeProcess(SDMode.UPSCALE, useDistributedStateHolder, process)
        val progressTracker = SdProgressTracker(
            totalStepsHint = config.upscaleRepeats.coerceAtLeast(1),
            startedAtMs = SystemClock.elapsedRealtime()
        )
        val nativeOutput = SdNativeOutputBuffer()
        val etaTickerJob = launch {
            while (isActive) {
                delay(1000)
                progressTracker.tick(SystemClock.elapsedRealtime())?.let { liveSnapshot ->
                    val snapshot = liveSnapshot.copy(
                        statusText = buildImageProgressStatus(liveSnapshot)
                    )
                    _progress.value = snapshot.progress
                    _generationState.value = SDGenerationState.Generating(snapshot)
                    modeStateHolder.updateState(SDGenerationState.Generating(snapshot))
                    modeStateHolder.updateTotalSteps(snapshot.totalSteps)
                    updateNotification(
                        buildImageNotificationText(SDMode.UPSCALE, snapshot),
                        snapshot.progress
                    )
                }
            }
        }

        val lastOutputAtMs = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
        val watchdog = SdHelperWatchdog.startFor(this@StableDiffusionService, config.distributedRuntime, useDistributedStateHolder, process) { lastOutputAtMs.get() }
        try {
            process.inputStream.bufferedReader().use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    nativeOutput.add(line)
                    lastOutputAtMs.set(System.currentTimeMillis())
                    markNativeOutput(SDMode.UPSCALE)
                    DebugLog.log("SD: $line")
                    progressTracker.update(line, SystemClock.elapsedRealtime())?.let { parsedSnapshot ->
                        markProgressActivity(SDMode.UPSCALE, parsedSnapshot)
                        val snapshot = parsedSnapshot.copy(
                            statusText = buildImageProgressStatus(parsedSnapshot)
                        )
                        _progress.value = snapshot.progress
                        _generationState.value = SDGenerationState.Generating(snapshot)
                        modeStateHolder.updateState(SDGenerationState.Generating(snapshot))
                        modeStateHolder.updateTotalSteps(snapshot.totalSteps)
                        updateNotification(
                            buildImageNotificationText(SDMode.UPSCALE, snapshot),
                            snapshot.progress
                        )
                    }

                    line = reader.readLine()
                }
            }
        } catch (e: java.io.IOException) {
            // cancelMode() closes the pipes while this coroutine reads them: that is a cancel, not a failure.
            if (watchdog?.lost != true) {
                ensureActive()
                throw e
            }
        } finally {
            etaTickerJob.cancel()
            watchdog?.stop()
        }
        watchdog?.lostMessage(this@StableDiffusionService)?.let { throw IllegalStateException(it) }

        val exitCode = process.waitFor()
        DebugLog.log("[StableDiffusionService] Upscale process exited with code $exitCode")
        if (exitCode != 0) {
            val failureReport = SdNativeFailureClassifier.classify(
                exitCode = exitCode,
                recentOutput = nativeOutput.snapshot(),
                stage = progressTracker.currentSnapshot()?.phase,
                acceleratorBinary = DeviceAcceleration.isAcceleratorBinary(sdBinary)
            )
            recordModeBreadcrumb(
                mode = SDMode.UPSCALE,
                event = "native_failure_classified",
                phase = failureReport.stage?.diagnosticName,
                details = "${failureReport.technicalSummary} model=${File(config.modelPath).name} binary=${sdBinary.name}"
            )
            if (failureReport.category == SdFailureCategory.ACCELERATOR_FAILURE) {
                val detail = "Stable Diffusion accelerator ${sdBinary.name} failed during upscale with exit code $exitCode."
                DebugLog.log("[StableDiffusionService] $detail")
                DeviceAcceleration.reportRuntimeFailure(AccelerationWorkload.STABLE_DIFFUSION, detail)
            }
            throw SdNativeFailureException(
                report = failureReport,
                message = sdEngineFailureMessage(this@StableDiffusionService, sdBinary, failureReport)
            )
        }
        SdUpscaleOutputCheck.requireValid(nativeOutput.snapshot().joinToString("\n"), config.inputImagePath, config.outputPath, getString(R.string.sd_upscale_error_not_enlarged))
        config.outputPath
    }

    fun cancelMode(mode: SDMode, useDistributedStateHolder: Boolean = false) {
        markActivity(mode, "cancel-requested")
        recordModeBreadcrumb(mode, "cancel_requested")
        val (job, process) = removeModeRuntime(mode, useDistributedStateHolder)
        job?.cancel(CancellationException(getString(R.string.action_cancelled)))
        process?.let { terminateNativeProcess(it, "cancel ${mode.name}") }
        clearDiagnostics(mode)

        getModeStateHolder(mode, false, useDistributedStateHolder).updateState(SDGenerationState.Idle)
        _generationState.value = SDGenerationState.Idle
        _progress.value = 0f

        if (!hasActiveWork()) {
            dismissForegroundTask()
            cleanupAfterWork()
        }
    }

    fun cancelWorkflow() {
        markActivity(SDMode.TXT2IMG, "workflow-cancel-requested")
        markActivity(SDMode.UPSCALE, "workflow-cancel-requested")
        recordModeBreadcrumb(SDMode.TXT2IMG, "workflow_cancel_requested")
        recordModeBreadcrumb(SDMode.UPSCALE, "workflow_cancel_requested")
        workflowJob?.cancel(CancellationException(getString(R.string.action_cancelled)))
        workflowJob = null
        clearAllModeProcesses().forEach { terminateNativeProcess(it, "cancel workflow") }
        clearDiagnostics(SDMode.TXT2IMG)
        clearDiagnostics(SDMode.UPSCALE)
        SDModeStateHolder.workflowTxt2img.reset()
        SDModeStateHolder.workflowUpscale.reset()
        dismissForegroundTask()
        cleanupAfterWork()
    }

    fun cancel() {
        snapshotModeKeys().forEach { lane -> cancelMode(lane.mode, lane.useDistributedStateHolder) }
        cancelWorkflow()
    }

    private fun ensureForegroundTask() {
        if (notificationTaskId != null) return
        val (taskId, notification) = UnifiedNotificationManager.startTaskForForeground(
            UnifiedNotificationManager.TaskType.IMAGE_GEN,
            getString(R.string.imagegen_title),
            cancellationOwner = UnifiedNotificationManager.CancellationOwner.STABLE_DIFFUSION
        )
        val started = ForegroundStart.start(this, taskId, notification, ForegroundServiceTypes.MEDIA_PROCESSING)
        if (started is ForegroundStart.Result.Failed) {
            val message = ForegroundStart.failureMessage(this, started, getString(R.string.imagegen_title))
            UnifiedNotificationManager.failTask(taskId, message)
            recordServiceBreadcrumb("foreground_start_failed", "${started.reason.name}: ${started.detail.orEmpty()}")
            // The caller's runCatching surfaces the message and runs the idle cleanup/stop path.
            throw IllegalStateException(message)
        }
        notificationTaskId = taskId
        recordServiceBreadcrumb("foreground_started", "taskId=$taskId")
    }

    private fun updateNotification(text: String, progress: Float = 0f) {
        notificationTaskId?.let { taskId ->
            UnifiedNotificationManager.updateProgress(taskId, progress.coerceIn(0f, 1f), text)
        }
    }

    private fun buildStartingSnapshot(config: SDConfig): SdProgressSnapshot {
        val totalSteps = when (config.mode) {
            SDMode.UPSCALE -> config.upscaleRepeats.coerceAtLeast(1)
            SDMode.TXT2IMG, SDMode.IMG2IMG, SDMode.ADETAILER -> config.steps.coerceAtLeast(1)
        }
        return buildStartingSnapshot(totalSteps)
    }

    private fun buildStartingSnapshot(totalSteps: Int): SdProgressSnapshot {
        return SdProgressTracker.buildStartingSnapshot(
            totalSteps = totalSteps,
            statusText = getString(R.string.gen_status_calculating_eta)
        )
    }

    private fun buildImageProgressStatus(snapshot: SdProgressSnapshot): String {
        val percent = SdProgressTracker.progressPercent(snapshot)
        return sdADetailerNoDetectionStatus(this, snapshot) ?: when (snapshot.phase) {
            SdProgressPhase.INSPECTING_MODEL -> getString(R.string.gen_status_inspecting_model)
            SdProgressPhase.PREPARING -> getString(R.string.gen_status_preparing)
            SdProgressPhase.LOADING_MODEL -> getString(R.string.gen_status_loading_model)
            SdProgressPhase.LOADING_VAE -> getString(R.string.gen_status_loading_vae)
            SdProgressPhase.LOADING_TEXT_ENCODERS -> getString(R.string.gen_status_loading_text_encoders)
            SdProgressPhase.LOADING_LORAS -> getString(R.string.gen_status_loading_loras)
            SdProgressPhase.VAE_ENCODING -> getString(R.string.gen_status_vae_encoding)
            SdProgressPhase.CONDITIONING -> getString(R.string.gen_status_conditioning)
            SdProgressPhase.DIFFUSION -> snapshot.etaSeconds?.let { eta ->
                getString(
                    R.string.gen_status_diffusion_progress_with_eta,
                    percent,
                    formatEtaShort(eta)
                )
            } ?: getString(R.string.gen_status_diffusion_progress, percent)
            SdProgressPhase.VAE_DECODING -> getString(R.string.gen_status_vae_decoding)
            SdProgressPhase.COMPOSITING -> getString(R.string.gen_status_compositing)
            SdProgressPhase.SAVING -> getString(R.string.gen_status_saving)
        }
    }

    private fun buildImageNotificationText(mode: SDMode, snapshot: SdProgressSnapshot): String {
        return getString(
            R.string.imagegen_notification_status,
            modeLabel(mode),
            snapshot.statusText.ifBlank { getString(R.string.gen_status_calculating_eta) }
        )
    }

    private fun formatEtaShort(etaSeconds: Double): String {
        val roundedSeconds = etaSeconds.coerceAtLeast(0.0).roundToInt()
        return when {
            roundedSeconds < 60 -> getString(R.string.gen_eta_seconds_short, roundedSeconds)
            roundedSeconds < 3600 -> getString(
                R.string.gen_eta_minutes_seconds_short,
                roundedSeconds / 60,
                roundedSeconds % 60
            )
            else -> getString(
                R.string.gen_eta_hours_minutes_short,
                roundedSeconds / 3600,
                (roundedSeconds % 3600) / 60
            )
        }
    }

    private fun completeForegroundTask(message: String) {
        notificationTaskId?.let { taskId ->
            UnifiedNotificationManager.completeTask(taskId, message)
            stopForegroundSafely("complete")
            notificationTaskId = null
            recordServiceBreadcrumb("foreground_completed", message)
        }
    }

    private fun failForegroundTask(message: String) {
        notificationTaskId?.let { taskId ->
            UnifiedNotificationManager.failTask(taskId, message)
            stopForegroundSafely("fail")
            notificationTaskId = null
            recordServiceBreadcrumb("foreground_failed", message)
        }
    }

    private fun dismissForegroundTask() {
        notificationTaskId?.let { taskId ->
            UnifiedNotificationManager.dismissTask(taskId)
            stopForegroundSafely("dismiss")
            notificationTaskId = null
            recordServiceBreadcrumb("foreground_dismissed", "taskId=$taskId")
        }
    }

    private fun stopForegroundSafely(reason: String) {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            .onFailure { error ->
                DebugLog.log("[StableDiffusionService] stopForeground failed during $reason: ${error.message}")
            }
    }

    private fun surfaceStartFailure(
        message: String,
        mode: SDMode? = null,
        useWorkflowStateHolder: Boolean = false,
        useDistributedStateHolder: Boolean = false
    ) {
        DebugLog.log("[StableDiffusionService] Start failure: $message")
        mode?.let {
            getModeStateHolder(it, useWorkflowStateHolder, useDistributedStateHolder)
                .updateState(SDGenerationState.Error(message))
        }
        _generationState.value = SDGenerationState.Error(message)
        _progress.value = 0f
        recordServiceBreadcrumb("start_failure", message)
    }

    private fun ensureWakeLockHeld() {
        if (wakeLock?.isHeld != true) {
            wakeLock?.acquire(GENERATION_WAKE_LOCK_TIMEOUT_MS)
            DebugLog.log("[StableDiffusionService] WakeLock acquired")
            recordServiceBreadcrumb("wake_lock_acquired")
        }
        WakeLockManager.acquireWifiLock(applicationContext, "StableDiffusionService")
    }

    private fun releaseWakeLockIfIdle() {
        if (!hasActiveWork()) {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
                DebugLog.log("[StableDiffusionService] WakeLock released")
                recordServiceBreadcrumb("wake_lock_released")
            }
            WakeLockManager.releaseWifiLock("StableDiffusionService")
        }
    }

    private fun ensureStallMonitorRunning() {
        if (stallMonitorJob?.isActive == true) return
        stallMonitorJob = serviceScope.launch {
            while (isActive) {
                delay(STALL_MONITOR_INTERVAL_MS)
                if (!hasActiveWork()) break
                val now = SystemClock.elapsedRealtime()
                modeDiagnostics.toMap().forEach { (mode, diagnostics) ->
                    val gapMs = now - diagnostics.lastActivityElapsedMs
                    val bucket = SdNativeLivenessPolicy.noOutputBucket(
                        gapMs = gapMs,
                        expectedWindowMs = diagnostics.expectedNoOutputWindowMs
                    )
                    if (bucket > diagnostics.lastLoggedStallBucket) {
                        if (!isModeProcessAlive(mode)) return@forEach
                        diagnostics.lastLoggedStallBucket = bucket
                        val message =
                            "gap=${formatDuration(gapMs)} " +
                                "expectedWindow=${formatDuration(diagnostics.expectedNoOutputWindowMs)} " +
                                "processAlive=true wakeLockHeld=${wakeLock?.isHeld == true} " +
                                "workflowActive=${workflowJob?.isActive == true} " +
                                "batteryExempt=${powerManager.isIgnoringBatteryOptimizations(packageName)} " +
                                "interactive=${powerManager.isInteractive} powerSave=${powerManager.isPowerSaveMode}"
                        DebugLog.log(
                            "[StableDiffusionService] No native output yet: mode=${mode.name} phase=${diagnostics.phase} $message"
                        )
                        recordModeBreadcrumb(
                            mode = mode,
                            event = "native_output_gap",
                            phase = diagnostics.phase,
                            details = message
                        )
                    }
                }
            }
        }
    }

    private fun stopStallMonitorIfIdle() {
        if (!hasActiveWork()) {
            stallMonitorJob?.cancel()
            stallMonitorJob = null
        }
    }

    private fun cleanupAfterWork() {
        releaseWakeLockIfIdle()
        stopStallMonitorIfIdle()
        if (!hasActiveWork()) {
            modeDiagnostics.clear()
            DeviceAcceleration.reportActiveBinary(AccelerationWorkload.STABLE_DIFFUSION, null)
            schedulePostRunHealthSampling()
            // This is a started, unbound service. Releasing the service object
            // after each completed/cancelled batch drops its executor, process
            // handles, diagnostics and notification state instead of retaining
            // them in the UI process until the whole app is force-stopped.
            idleStopJob?.cancel()
            val idleStartId = latestStartId
            idleStopJob = serviceScope.launch {
                delay(IDLE_SERVICE_STOP_DELAY_MS)
                if (!hasActiveWork()) {
                    recordServiceBreadcrumb("idle_service_stop_requested")
                    stopSelfResult(idleStartId)
                }
            }
        }
    }

    /**
     * Records a small resource sample at the end of a run and, when the service remains alive, a
     * second sample after the normal post-run settling window. If Android tears the normally
     * unbound service down during that short idle-stop grace period, [onDestroy] records the
     * pending second sample before cancellation. This is intentionally independent from
     * [idleStopJob]: a health sample must never keep an otherwise idle service alive.
     */
    private fun schedulePostRunHealthSampling() {
        if (postRunHealthJob?.isActive == true) return

        val generation = ++postRunHealthGeneration
        recordPostRunHealthSnapshot("completion")
        val samplingJob = serviceScope.launch {
            try {
                delay(POST_RUN_HEALTH_DELAY_MS)
                if (isActive && generation == postRunHealthGeneration && !hasActiveWork()) {
                    recordPostRunHealthSnapshot("delayed")
                }
            } finally {
                if (generation == postRunHealthGeneration) {
                    postRunHealthJob = null
                }
            }
        }
        // A concurrent start/destroy invalidates this sample. Do not retain a cancelled job in
        // the field, and do not allow a stale coroutine to clear a newer sampling job.
        if (generation == postRunHealthGeneration) {
            postRunHealthJob = samplingJob
        } else {
            samplingJob.cancel()
        }
    }

    private fun cancelPostRunHealthSampling() {
        postRunHealthGeneration += 1L
        postRunHealthJob?.cancel()
        postRunHealthJob = null
    }

    private fun recordPostRunHealthSnapshot(sample: String) {
        val (activeWorkCount, activeProcessCount) = activeRuntimeCounts()
        val snapshot = SdPostRunHealthSnapshot.capture(
            activeWorkCount = activeWorkCount,
            activeProcessCount = activeProcessCount,
            generationLockHeld = SdGenerationProcessLock.isLocked,
            wakeLockHeld = wakeLock?.isHeld == true
        )
        recordServiceBreadcrumb(
            event = if (sample == "completion") {
                "post_run_health_snapshot"
            } else {
                "post_run_health_snapshot_delayed"
            },
            details = snapshot.toDetails(sample)
        )
    }

    private fun activeRuntimeCounts(): Pair<Int, Int> = synchronized(modeLifecycleLock) {
        val activeModeWork = modeJobs.values.count { it.isActive }
        val activeWorkflowWork = if (workflowJob?.isActive == true) 1 else 0
        val activeProcesses = modeProcesses.values.count { process ->
            runCatching { process.isAlive }.getOrDefault(false)
        }
        (activeModeWork + activeWorkflowWork) to activeProcesses
    }

    private fun terminateNativeProcess(process: Process, reason: String) {
        runCatching { process.outputStream.close() }
        runCatching { process.inputStream.close() }
        runCatching { process.errorStream.close() }
        runCatching {
            if (process.isAlive) process.destroy()
            if (process.isAlive) process.destroyForcibly()
        }.onFailure { error ->
            DebugLog.log("[StableDiffusionService] Failed to terminate native process for $reason: ${error.message}")
        }
    }

    private fun hasActiveWork(): Boolean =
        workflowJob?.isActive == true || hasActiveModeJobs()

    private fun markActivity(mode: SDMode, phase: String) {
        val now = SystemClock.elapsedRealtime()
        val diagnostics = modeDiagnostics[mode]
        if (diagnostics == null) {
            modeDiagnostics[mode] = ActivityDiagnostics(
                phase = phase,
                lastActivityElapsedMs = now,
                expectedNoOutputWindowMs = DEFAULT_NATIVE_OUTPUT_WINDOW_MS
            )
            recordModeBreadcrumb(mode, "phase_changed", phase = phase)
            return
        }

        val gapMs = now - diagnostics.lastActivityElapsedMs
        recordNativeOutputResumedIfNeeded(mode, diagnostics, gapMs, phase)

        val phaseChanged = diagnostics.phase != phase
        diagnostics.phase = phase
        diagnostics.lastActivityElapsedMs = now
        diagnostics.lastLoggedStallBucket = 0
        if (phaseChanged) {
            recordModeBreadcrumb(mode, "phase_changed", phase = phase)
        }
    }

    /** Records real native output. The one-second ETA ticker never calls this. */
    private fun markNativeOutput(mode: SDMode) {
        val now = SystemClock.elapsedRealtime()
        val diagnostics = modeDiagnostics[mode]
        if (diagnostics == null) {
            modeDiagnostics[mode] = ActivityDiagnostics(
                phase = "generating",
                lastActivityElapsedMs = now,
                expectedNoOutputWindowMs = DEFAULT_NATIVE_OUTPUT_WINDOW_MS
            )
            return
        }
        val gapMs = now - diagnostics.lastActivityElapsedMs
        recordNativeOutputResumedIfNeeded(mode, diagnostics, gapMs, diagnostics.phase)
        diagnostics.lastActivityElapsedMs = now
        diagnostics.lastLoggedStallBucket = 0
    }

    private fun markProgressActivity(mode: SDMode, snapshot: SdProgressSnapshot) {
        val diagnostics = modeDiagnostics[mode] ?: return
        val phase = snapshot.phase.diagnosticName
        val phaseChanged = diagnostics.phase != phase
        diagnostics.phase = phase
        diagnostics.expectedNoOutputWindowMs =
            SdNativeLivenessPolicy.expectedNoOutputWindowMs(snapshot)
        if (phaseChanged) {
            recordModeBreadcrumb(mode, "phase_changed", phase = phase)
        }
    }

    private fun recordNativeOutputResumedIfNeeded(
        mode: SDMode,
        diagnostics: ActivityDiagnostics,
        gapMs: Long,
        phase: String
    ) {
        if (diagnostics.lastLoggedStallBucket <= 0 ||
            gapMs < diagnostics.expectedNoOutputWindowMs
        ) return
        val message =
            "afterGap=${formatDuration(gapMs)} wakeLockHeld=${wakeLock?.isHeld == true} " +
                "workflowActive=${workflowJob?.isActive == true} " +
                "batteryExempt=${powerManager.isIgnoringBatteryOptimizations(packageName)} " +
                "interactive=${powerManager.isInteractive} powerSave=${powerManager.isPowerSaveMode}"
        DebugLog.log(
            "[StableDiffusionService] Native output resumed: mode=${mode.name} phase=$phase $message"
        )
        recordModeBreadcrumb(mode, "native_output_resumed", phase = phase, details = message)
    }

    private fun clearDiagnostics(mode: SDMode) {
        modeDiagnostics.remove(mode)
    }

    private fun formatDuration(durationMs: Long): String {
        val totalSeconds = durationMs / 1000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return if (minutes > 0) {
            "${minutes}m${seconds.toString().padStart(2, '0')}s"
        } else {
            "${totalSeconds}s"
        }
    }

    private fun getModeStateHolder(
        mode: SDMode,
        useWorkflowStateHolder: Boolean,
        useDistributedStateHolder: Boolean = false
    ): SDModeStateHolder =
        if (useDistributedStateHolder) {
            SDModeStateHolder.getDistributedForMode(mode)
        } else if (useWorkflowStateHolder) {
            when (mode) {
                SDMode.TXT2IMG -> SDModeStateHolder.workflowTxt2img
                SDMode.UPSCALE -> SDModeStateHolder.workflowUpscale
                SDMode.IMG2IMG -> SDModeStateHolder.getForMode(mode)
                SDMode.ADETAILER -> SDModeStateHolder.getForMode(mode)
            }
        } else {
            SDModeStateHolder.getForMode(mode)
        }

    private fun subfolderForMode(mode: SDMode): String = when (mode) {
        SDMode.TXT2IMG -> "txt2img"
        SDMode.IMG2IMG -> "img2img"
        SDMode.ADETAILER -> "adetailer"
        SDMode.UPSCALE -> "upscaled"
    }

    private fun modeLabel(mode: SDMode): String = when (mode) {
        SDMode.TXT2IMG -> getString(R.string.imagegen_mode_txt2img)
        SDMode.IMG2IMG -> getString(if (SdEngineRunTracker.inpaintRun) R.string.imagegen_mode_inpaint else R.string.imagegen_mode_img2img)
        SDMode.ADETAILER -> getString(R.string.imagegen_mode_adetailer)
        SDMode.UPSCALE -> getString(R.string.imagegen_mode_upscale)
    }

    private fun postProcessOutputIfNeeded(config: SDConfig, outputFile: File) {
        if (!outputFile.exists()) return
        val inpaintMaskPath = config.maskImage
        if (config.mode == SDMode.IMG2IMG && !inpaintMaskPath.isNullOrBlank()) {
            try {
                val sourcePath = config.initImage
                    ?: throw IllegalArgumentException("Missing inpaint source image")
                SdInpaintImageCompositor.composite(
                    sourcePath = sourcePath,
                    maskPath = inpaintMaskPath,
                    outputFile = outputFile
                )
                recordModeBreadcrumb(
                    mode = config.mode,
                    event = "inpaint_composite_completed",
                    phase = "post-processing"
                )
            } catch (_: OutOfMemoryError) {
                recordModeBreadcrumb(
                    mode = config.mode,
                    event = "inpaint_composite_failed",
                    phase = "post-processing",
                    details = "oom"
                )
                throw IllegalStateException(getString(R.string.imagegen_error_inpaint_composite))
            } catch (failure: Exception) {
                recordModeBreadcrumb(
                    mode = config.mode,
                    event = "inpaint_composite_failed",
                    phase = "post-processing",
                    details = failure.javaClass.simpleName
                )
                throw IllegalStateException(getString(R.string.imagegen_error_inpaint_composite))
            }
            return
        }
        val initImagePath = config.initImage ?: return
        if (config.mode !in setOf(SDMode.IMG2IMG, SDMode.ADETAILER)) return

        try {
            val (origWidth, origHeight) = decodeImageBounds(initImagePath) ?: return
            val (outWidth, outHeight) = decodeImageBounds(outputFile.absolutePath) ?: return
            resolveSdAutoCropSkipReason(config.mode, outWidth, outHeight)?.let { reason ->
                DebugLog.log("[StableDiffusionService] Auto-crop skipped: $reason")
                recordModeBreadcrumb(
                    mode = config.mode,
                    event = "postprocess_crop_skipped",
                    phase = "post-processing",
                    details = reason
                )
                return
            }

            val outputBitmap = BitmapFactory.decodeFile(outputFile.absolutePath) ?: return
            val originalAspect = origWidth.toFloat() / origHeight.toFloat()

            val (targetWidth, targetHeight) = if (outWidth > outHeight) {
                if (originalAspect >= 1f) {
                    Pair(outWidth, (outWidth / originalAspect).toInt())
                } else {
                    Pair((outHeight * originalAspect).toInt(), outHeight)
                }
            } else {
                if (originalAspect >= 1f) {
                    Pair(outWidth, (outWidth / originalAspect).toInt())
                } else {
                    Pair((outHeight * originalAspect).toInt(), outHeight)
                }
            }

            if (outWidth == targetWidth && outHeight == targetHeight) {
                outputBitmap.recycle()
                return
            }

            val cropLeft = (outWidth - targetWidth) / 2
            val cropTop = (outHeight - targetHeight) / 2
            if (cropLeft <= 0 && cropTop <= 0) {
                outputBitmap.recycle()
                return
            }

            val finalWidth = targetWidth.coerceIn(1, outWidth - cropLeft.coerceAtLeast(0))
            val finalHeight = targetHeight.coerceIn(1, outHeight - cropTop.coerceAtLeast(0))

            val croppedBitmap = Bitmap.createBitmap(
                outputBitmap,
                cropLeft.coerceAtLeast(0),
                cropTop.coerceAtLeast(0),
                finalWidth,
                finalHeight
            )
            FileOutputStream(outputFile).use { out ->
                croppedBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            croppedBitmap.recycle()
            outputBitmap.recycle()
        } catch (oom: OutOfMemoryError) {
            DebugLog.log("[StableDiffusionService] Auto-crop skipped after OOM")
            recordModeBreadcrumb(
                mode = config.mode,
                event = "postprocess_crop_failed",
                phase = "post-processing",
                details = "oom"
            )
        } catch (e: Exception) {
            DebugLog.log("[StableDiffusionService] Auto-crop failed: ${e.message}")
            recordModeBreadcrumb(
                mode = config.mode,
                event = "postprocess_crop_failed",
                phase = "post-processing",
                details = e.message
            )
        }
    }

    private fun decodeImageBounds(path: String): Pair<Int, Int>? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, options)
        val width = options.outWidth
        val height = options.outHeight
        return if (width > 0 && height > 0) width to height else null
    }

    private fun exportImageIfConfigured(outputFile: File, subfolder: String?) {
        if (subfolder == null || !outputFile.exists()) return

        val settingsRepo = SettingsRepository(this)
        val customFolderUri = settingsRepo.outputFolderUri.value ?: return

        try {
            val rootDoc = DocumentFile.fromTreeUri(this, Uri.parse(customFolderUri)) ?: return
            var imagesDoc = rootDoc.findFile("images")
            if (imagesDoc == null) {
                imagesDoc = rootDoc.createDirectory("images")
            }
            var subfolderDoc = imagesDoc?.findFile(subfolder)
            if (subfolderDoc == null) {
                subfolderDoc = imagesDoc?.createDirectory(subfolder)
            }
            val newFile = subfolderDoc?.createFile("image/png", outputFile.name) ?: return
            contentResolver.openOutputStream(newFile.uri)?.use { outStream ->
                outputFile.inputStream().use { inStream ->
                    inStream.copyTo(outStream)
                }
            }
        } catch (e: Exception) {
            DebugLog.log("[StableDiffusionService] Failed to copy to custom folder: ${e.message}")
        }
    }

    private fun writeImageMetadata(
        config: SDConfig,
        outputFile: File,
        generationDurationMs: Long,
        stageTimings: SdStageTimings
    ) {
        if (!outputFile.exists()) return
        runCatching {
            SdGeneratedImageMetadata.fromConfig(config, outputFile, generationDurationMs, stageTimings)
                .writeToFile().also { SdEngineRunTracker.record(outputFile, config.sdRuntimeBackendMode) }
        }.onFailure { error ->
            DebugLog.log("[StableDiffusionService] Failed to write image metadata: ${error.message}")
        }
    }

    private fun withStageTimings(status: String, timings: SdStageTimings): String {
        val values = listOfNotNull(
            timings.conditioningMs?.let { getString(R.string.sd_stage_conditioning, formatStageDuration(it)) },
            timings.samplingMs?.let { getString(R.string.sd_stage_sampling, formatStageDuration(it)) },
            timings.decodingMs?.let { getString(R.string.sd_stage_decoding, formatStageDuration(it)) }
        )
        return if (values.isEmpty()) status else "$status • ${values.joinToString(" • ")}"
    }

    private fun formatStageDuration(durationMs: Long): String = "${durationMs / 1_000.0}s"

    private fun writeUpscaleImageMetadata(config: SDUpscaleConfig, outputFile: File, generationDurationMs: Long) {
        if (!outputFile.exists()) return
        runCatching {
            SdGeneratedImageMetadata.fromUpscaleConfig(config, outputFile, generationDurationMs)
                .writeToFile().also { SdEngineRunTracker.record(outputFile, config.sdRuntimeBackendMode) }
        }.onFailure { error ->
            DebugLog.log("[StableDiffusionService] Failed to write upscale metadata: ${error.message}")
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        if (!isMediaProcessingForegroundTimeout(
                fgsType,
                ForegroundServiceTypes.MEDIA_PROCESSING
            )
        ) {
            super.onTimeout(startId, fgsType)
            return
        }
        handleMediaProcessingForegroundTimeout(startId, fgsType)
    }

    private fun handleMediaProcessingForegroundTimeout(startId: Int, fgsType: Int) {
        if (!foregroundTimeoutGate.tryEnter()) {
            recordServiceBreadcrumb(
                "foreground_timeout_duplicate",
                "startId=$startId fgsType=$fgsType"
            )
            stopSelf()
            return
        }

        val message = getString(R.string.imagegen_error_media_processing_timeout)
        DebugLog.log(
            "[StableDiffusionService] Foreground media-processing timeout: startId=$startId fgsType=$fgsType"
        )
        recordServiceBreadcrumb("foreground_timeout", "startId=$startId fgsType=$fgsType")

        val workflowJobSnapshot = workflowJob
        val workflowActive = workflowJobSnapshot?.isActive == true
        val activeLanes = snapshotTimeoutLanes()
        markTimedOut(activeLanes, workflowActive)

        if (workflowActive) {
            publishWorkflowTimeout(message, event = "foreground_timeout")
        } else {
            activeLanes.forEach { lane ->
                publishTimeoutForLane(lane, message, event = "foreground_timeout")
            }
        }

        val jobs = clearAllModeJobs()
        val processes = clearAllModeProcesses()
        workflowJob = null
        jobs.forEach { job ->
            job.cancel(MediaProcessingForegroundTimeoutCancellation(message))
        }
        workflowJobSnapshot?.cancel(MediaProcessingForegroundTimeoutCancellation(message))
        forceStopProcesses(processes, "foreground_timeout")

        stallMonitorJob?.cancel()
        stallMonitorJob = null
        idleStopJob?.cancel()
        idleStopJob = null
        modeDiagnostics.clear()
        failForegroundTask(message)
        releaseWakeLocksForTimeout()
        stopSelf()
    }

    private fun snapshotTimeoutLanes(): List<SdWorkLane> = synchronized(modeLifecycleLock) {
        (modeJobs.keys + modeProcesses.keys + modeSessionIds.keys).distinct()
    }

    private fun markTimedOut(lanes: List<SdWorkLane>, workflow: Boolean) {
        synchronized(modeLifecycleLock) {
            timedOutLanes.addAll(lanes)
            if (workflow) workflowTimedOut = true
        }
    }

    private fun isTimedOutLane(lane: SdWorkLane): Boolean = synchronized(modeLifecycleLock) {
        lane in timedOutLanes
    }

    private fun clearTimedOutLane(lane: SdWorkLane) {
        synchronized(modeLifecycleLock) {
            timedOutLanes.remove(lane)
        }
    }

    private fun publishTimeoutForLane(
        lane: SdWorkLane,
        message: String,
        event: String
    ) {
        markActivity(lane.mode, "timeout")
        recordModeBreadcrumb(
            mode = lane.mode,
            event = event,
            phase = "timeout",
            details = message
        )
        _generationState.value = SDGenerationState.Error(message)
        _progress.value = 0f
        getModeStateHolder(
            mode = lane.mode,
            useWorkflowStateHolder = false,
            useDistributedStateHolder = lane.useDistributedStateHolder
        ).updateState(SDGenerationState.Error(message))
        finishModeSession(
            mode = lane.mode,
            useDistributedStateHolder = lane.useDistributedStateHolder,
            outcome = "timeout",
            details = message
        )
    }

    private fun publishWorkflowTimeout(message: String, event: String) {
        markActivity(SDMode.TXT2IMG, "workflow-timeout")
        markActivity(SDMode.UPSCALE, "workflow-timeout")
        recordModeBreadcrumb(
            mode = SDMode.TXT2IMG,
            event = event,
            phase = "timeout",
            details = message
        )
        recordModeBreadcrumb(
            mode = SDMode.UPSCALE,
            event = event,
            phase = "timeout",
            details = message
        )
        _generationState.value = SDGenerationState.Error(message)
        _progress.value = 0f
        SDModeStateHolder.workflowTxt2img.updateState(SDGenerationState.Error(message))
        SDModeStateHolder.workflowUpscale.updateState(SDGenerationState.Error(message))
        finishModeSession(SDMode.TXT2IMG, false, "timeout", message)
        finishModeSession(SDMode.UPSCALE, false, "timeout", message)
    }

    private fun forceStopProcesses(processes: Iterable<Process>, reason: String) {
        processes.forEach { process ->
            runCatching {
                if (process.isAlive) {
                    DebugLog.log("[StableDiffusionService] Force-stopping native process for $reason")
                    process.destroyForcibly()
                }
            }.onFailure { error ->
                DebugLog.log("[StableDiffusionService] Failed to force-stop native process: ${error.message}")
            }
        }
    }

    private fun releaseWakeLocksForTimeout() {
        if (wakeLock?.isHeld == true) {
            runCatching { wakeLock?.release() }
                .onSuccess {
                    DebugLog.log("[StableDiffusionService] WakeLock released after foreground timeout")
                    recordServiceBreadcrumb("wake_lock_released", "foreground_timeout")
                }
        }
        WakeLockManager.releaseWifiLock("StableDiffusionService")
    }

    private fun timeoutMessage(cancelled: CancellationException): String =
        (cancelled as? MediaProcessingForegroundTimeoutCancellation)?.userMessage
            ?: getString(R.string.imagegen_error_media_processing_timeout)

    override fun onDestroy() {
        recordServiceBreadcrumb("service_destroyed")
        // The ordinary idle stop is intentionally shorter than the two-second settling window.
        // Preserve a useful second post-run sample at teardown instead of silently losing it.
        if (postRunHealthJob?.isActive == true) {
            recordPostRunHealthSnapshot("destroyed")
        }
        clearAllModeProcesses().forEach { terminateNativeProcess(it, "service destroy") }
        clearAllModeJobs().forEach { it.cancel() }
        modeSessionIds.clear()
        workflowJob?.cancel()
        workflowJob = null
        modeDiagnostics.clear()
        stallMonitorJob?.cancel()
        stallMonitorJob = null
        cancelPostRunHealthSampling()
        idleStopJob?.cancel()
        idleStopJob = null
        serviceScope.cancel()
        dismissForegroundTask()
        if (wakeLock?.isHeld == true) {
            wakeLock?.release()
        }
        WakeLockManager.releaseWifiLock("StableDiffusionService")
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        recordServiceBreadcrumb("task_removed", rootIntent?.action)
        super.onTaskRemoved(rootIntent)
    }

    override fun onTrimMemory(level: Int) {
        recordServiceBreadcrumb("trim_memory", "level=$level")
        super.onTrimMemory(level)
    }

    private fun finishModeSession(
        mode: SDMode,
        useDistributedStateHolder: Boolean,
        outcome: String,
        details: String? = null
    ) {
        val sessionId = modeSessionIds.remove(laneFor(mode, useDistributedStateHolder)) ?: return
        GenerationDiagnosticsStore.finishSession(
            sessionId = sessionId,
            source = DIAGNOSTIC_SOURCE,
            mode = mode.name,
            outcome = outcome,
            details = details,
            wakeLockHeld = wakeLock?.isHeld == true,
            notificationActive = notificationTaskId != null,
            batteryExempt = powerManager.isIgnoringBatteryOptimizations(packageName),
            interactive = powerManager.isInteractive,
            powerSaveMode = powerManager.isPowerSaveMode
        )
    }

    private fun recordModeBreadcrumb(
        mode: SDMode,
        event: String,
        phase: String? = modeDiagnostics[mode]?.phase,
        details: String? = null
    ) {
        GenerationDiagnosticsStore.recordBreadcrumb(
            source = DIAGNOSTIC_SOURCE,
            sessionId = modeSessionIds[laneFor(mode, false)] ?: modeSessionIds[laneFor(mode, true)],
            mode = mode.name,
            event = event,
            phase = phase,
            details = details,
            wakeLockHeld = wakeLock?.isHeld == true,
            notificationActive = notificationTaskId != null,
            batteryExempt = powerManager.isIgnoringBatteryOptimizations(packageName),
            interactive = powerManager.isInteractive,
            powerSaveMode = powerManager.isPowerSaveMode
        )
    }

    private fun recordLaunchBreadcrumb(mode: SDMode, event: String, details: String? = null) {
        GenerationDiagnosticsStore.recordBreadcrumb(
            source = DIAGNOSTIC_SOURCE,
            mode = mode.name,
            event = event,
            details = details,
            wakeLockHeld = wakeLock?.isHeld == true,
            notificationActive = notificationTaskId != null,
            batteryExempt = if (::powerManager.isInitialized) {
                powerManager.isIgnoringBatteryOptimizations(packageName)
            } else {
                null
            },
            interactive = if (::powerManager.isInitialized) powerManager.isInteractive else null,
            powerSaveMode = if (::powerManager.isInitialized) powerManager.isPowerSaveMode else null
        )
    }

    private fun recordServiceBreadcrumb(event: String, details: String? = null) {
        GenerationDiagnosticsStore.recordBreadcrumb(
            source = DIAGNOSTIC_SOURCE,
            event = event,
            details = details,
            wakeLockHeld = wakeLock?.isHeld == true,
            notificationActive = notificationTaskId != null,
            batteryExempt = if (::powerManager.isInitialized) {
                powerManager.isIgnoringBatteryOptimizations(packageName)
            } else {
                null
            },
            interactive = if (::powerManager.isInitialized) powerManager.isInteractive else null,
            powerSaveMode = if (::powerManager.isInitialized) powerManager.isPowerSaveMode else null
        )
    }

    private fun buildSessionDetails(config: SDConfig, workflow: Boolean): String {
        val (family, variant) = inferSdFamilyForConfig(config)
        val modelFile = File(config.modelPath)
        val inspection = SdInspectionCache.get(modelFile)
        return buildList {
            add("model=${modelFile.name}")
            add("modelBytes=${modelFile.takeIf { it.isFile }?.length() ?: -1L}")
            add("size=${config.width}x${config.height}")
            add("steps=${config.steps}")
            add("sampler=${config.samplingMethod.cliName}")
            add("mode=${config.mode.name}")
            add("initImage=${config.initImage != null}")
            add("configuredFamily=${family?.storedValue ?: "unknown"}")
            variant?.let { add("variant=$it") }
            add("configuredLayout=${config.modelLayout?.storedValue ?: "unknown"}")
            inspection?.let {
                add("detectedFamily=${it.detectedFamily?.storedValue ?: "unknown"}")
                add("detectedLayout=${it.artifactLayout.storedValue}")
                add("inspectionVersion=${it.inspectionVersion}")
                it.headerFingerprint?.take(16)?.let { fingerprint -> add("fingerprint=$fingerprint") }
            }
            add("paramsBackend=${config.sdParamsBackendSpec}")
            add("runtimeBackend=${config.sdRuntimeBackendMode}")
            if (config.maxVramCpuGiB.isNotBlank()) {
                add("maxVramCpuGiB=${config.maxVramCpuGiB}")
            }
            add("workflow=$workflow")
        }.joinToString(" ")
    }

    private fun buildUpscaleSessionDetails(config: SDUpscaleConfig): String = buildList {
        add("model=${File(config.modelPath).name}")
        add("input=${File(config.inputImagePath).name}")
        add("repeats=${config.upscaleRepeats}")
        add("threads=${config.threads}")
        add("paramsBackend=${config.sdParamsBackendSpec}")
        add("runtimeBackend=${config.sdRuntimeBackendMode}")
        if (config.maxVramCpuGiB.isNotBlank()) {
            add("maxVramCpuGiB=${config.maxVramCpuGiB}")
        }
    }.joinToString(" ")

    private fun componentRoleLabel(role: SdComponentRole): String = when (role) {
        SdComponentRole.VAE -> getString(R.string.imagegen_component_vae)
        SdComponentRole.TAE -> getString(R.string.imagegen_component_tae)
        SdComponentRole.CLIP_L -> getString(R.string.imagegen_component_clip_l)
        SdComponentRole.CLIP_G -> getString(R.string.imagegen_component_clip_g)
        SdComponentRole.T5XXL -> getString(R.string.imagegen_component_t5xxl)
        SdComponentRole.LLM -> getString(R.string.imagegen_component_llm)
        SdComponentRole.LLM_VISION -> getString(R.string.imagegen_component_llm_vision)
        SdComponentRole.CONTROLNET -> getString(R.string.imagegen_component_controlnet)
        SdComponentRole.LORA -> getString(R.string.imagegen_component_lora)
        SdComponentRole.PHOTOMAKER -> getString(R.string.imagegen_component_photomaker)
        SdComponentRole.CLIP_VISION -> getString(R.string.sd_type_clip_vision)
        SdComponentRole.IP_ADAPTER -> getString(R.string.sd_type_ip_adapter)
        SdComponentRole.UPSCALER -> getString(R.string.imagegen_component_upscaler)
        SdComponentRole.MAIN_MODEL -> getString(R.string.imagegen_component_main_model)
    }

    companion object {
        private const val ACTION_START_GENERATION = "com.example.llamadroid.action.START_SD_GENERATION"
        private const val ACTION_START_UPSCALE = "com.example.llamadroid.action.START_SD_UPSCALE"
        private const val ACTION_START_WORKFLOW = "com.example.llamadroid.action.START_SD_WORKFLOW"
        private const val ACTION_CANCEL_MODE = "com.example.llamadroid.action.CANCEL_SD_MODE"
        private const val ACTION_CANCEL_WORKFLOW = "com.example.llamadroid.action.CANCEL_SD_WORKFLOW"
        private const val ACTION_CANCEL_ALL = "com.example.llamadroid.action.CANCEL_ALL_SD"
        private const val EXTRA_CONFIG = "extra_sd_config"
        private const val EXTRA_UPSCALE_CONFIG = "extra_sd_upscale_config"
        private const val EXTRA_WORKFLOW_CONFIG = "extra_sd_workflow_config"
        private const val EXTRA_MODE = "extra_sd_mode"
        private const val EXTRA_USE_WORKFLOW_STATE_HOLDER = "extra_sd_use_workflow_holder"
        private const val EXTRA_USE_DISTRIBUTED_STATE_HOLDER = "extra_sd_use_distributed_holder"
        private const val WORKFLOW_OUTPUT_SUBFOLDER = "workflow"
        private const val IDLE_SERVICE_STOP_DELAY_MS = 250L
        private const val POST_RUN_HEALTH_DELAY_MS = 2_000L
        private const val STALL_MONITOR_INTERVAL_MS = 15_000L
        private const val GENERATION_WAKE_LOCK_TIMEOUT_MS = 24 * 60 * 60 * 1_000L
        private const val DEFAULT_NATIVE_OUTPUT_WINDOW_MS = 5 * 60_000L
        private const val DIAGNOSTIC_SOURCE = "image_generation"
        private const val COMMAND_BREADCRUMB_LIMIT = 768

        fun createStartIntent(
            context: Context,
            config: SDConfig,
            useWorkflowStateHolder: Boolean = false,
            useDistributedStateHolder: Boolean = false
        ): Intent =
            Intent(context, StableDiffusionService::class.java).apply {
                action = ACTION_START_GENERATION
                putExtra(EXTRA_CONFIG, config)
                putExtra(EXTRA_USE_WORKFLOW_STATE_HOLDER, useWorkflowStateHolder)
                putExtra(EXTRA_USE_DISTRIBUTED_STATE_HOLDER, useDistributedStateHolder)
            }

        fun createStartUpscaleIntent(
            context: Context,
            config: SDUpscaleConfig,
            useDistributedStateHolder: Boolean = false
        ): Intent =
            Intent(context, StableDiffusionService::class.java).apply {
                action = ACTION_START_UPSCALE
                putExtra(EXTRA_UPSCALE_CONFIG, config)
                putExtra(EXTRA_USE_DISTRIBUTED_STATE_HOLDER, useDistributedStateHolder)
            }

        fun createStartWorkflowIntent(context: Context, workflowConfig: SDWorkflowConfig): Intent =
            Intent(context, StableDiffusionService::class.java).apply {
                action = ACTION_START_WORKFLOW
                putExtra(EXTRA_WORKFLOW_CONFIG, workflowConfig)
            }

        fun createCancelModeIntent(
            context: Context,
            mode: SDMode,
            useDistributedStateHolder: Boolean = false
        ): Intent =
            Intent(context, StableDiffusionService::class.java).apply {
                action = ACTION_CANCEL_MODE
                putExtra(EXTRA_MODE, mode.name)
                putExtra(EXTRA_USE_DISTRIBUTED_STATE_HOLDER, useDistributedStateHolder)
            }

        fun createCancelWorkflowIntent(context: Context): Intent =
            Intent(context, StableDiffusionService::class.java).apply {
                action = ACTION_CANCEL_WORKFLOW
            }

        fun createCancelAllIntent(context: Context, expectedTaskId: Int? = null): Intent =
            Intent(context, StableDiffusionService::class.java).apply {
                action = ACTION_CANCEL_ALL
                expectedTaskId?.let { putExtra(UnifiedNotificationManager.EXTRA_EXPECTED_TASK_ID, it) }
            }
    }

    private data class SdWorkLane(
        val mode: SDMode,
        val useDistributedStateHolder: Boolean
    )

    private data class ActivityDiagnostics(
        var phase: String,
        var lastActivityElapsedMs: Long,
        var expectedNoOutputWindowMs: Long,
        var lastLoggedStallBucket: Int = 0
    )
}

/**
 * State of image generation
 */
sealed class SDGenerationState {
    object Idle : SDGenerationState()
    data class Generating(val snapshot: SdProgressSnapshot) : SDGenerationState()
    data class Complete(val outputPath: String) : SDGenerationState()
    data class Error(val message: String) : SDGenerationState()
}

/**
 * Enum for SD generation modes
 */
enum class SDMode {
    TXT2IMG,
    IMG2IMG,
    UPSCALE,
    /** Detector-guided detail repair. It may optionally carry an img2img source. */
    ADETAILER
}

/**
 * State holder for a specific SD generation mode
 * Each mode has its own instance to allow concurrent operations
 */
class SDModeStateHolder(val mode: SDMode) {
    private val _state = kotlinx.coroutines.flow.MutableStateFlow<SDGenerationState>(SDGenerationState.Idle)
    val state: kotlinx.coroutines.flow.StateFlow<SDGenerationState> = _state

    private val _progress = kotlinx.coroutines.flow.MutableStateFlow(0f)
    val progress: kotlinx.coroutines.flow.StateFlow<Float> = _progress

    private val _totalSteps = kotlinx.coroutines.flow.MutableStateFlow(20)
    val totalSteps: kotlinx.coroutines.flow.StateFlow<Int> = _totalSteps

    private val _currentStep = kotlinx.coroutines.flow.MutableStateFlow(0)
    val currentStep: kotlinx.coroutines.flow.StateFlow<Int> = _currentStep

    private val _status = kotlinx.coroutines.flow.MutableStateFlow("")
    val status: kotlinx.coroutines.flow.StateFlow<String> = _status

    private val _etaSeconds = kotlinx.coroutines.flow.MutableStateFlow<Double?>(null)
    val etaSeconds: kotlinx.coroutines.flow.StateFlow<Double?> = _etaSeconds

    private val _currentPrompt = kotlinx.coroutines.flow.MutableStateFlow("")
    val currentPrompt: kotlinx.coroutines.flow.StateFlow<String> = _currentPrompt

    private val _generatedImages = kotlinx.coroutines.flow.MutableStateFlow<List<File>>(emptyList())
    val generatedImages: kotlinx.coroutines.flow.StateFlow<List<File>> = _generatedImages

    /** True while the holder's current/last run was started by Easy mode (set by the service from the config). */
    val easyOrigin = kotlinx.coroutines.flow.MutableStateFlow(false)

    fun updateState(newState: SDGenerationState) {
        _state.value = newState
        when (newState) {
            is SDGenerationState.Generating -> {
                _progress.value = newState.snapshot.progress
                _totalSteps.value = newState.snapshot.totalSteps
                _currentStep.value = newState.snapshot.currentStep
                _status.value = newState.snapshot.statusText
                _etaSeconds.value = newState.snapshot.etaSeconds
            }
            is SDGenerationState.Complete -> {
                _progress.value = 1f
                _currentStep.value = _totalSteps.value
                _status.value = ""
                _etaSeconds.value = null
                val outputFile = File(newState.outputPath)
                if (outputFile.exists() && !easyOrigin.value) {
                    _generatedImages.value = _generatedImages.value + outputFile
                }
            }
            is SDGenerationState.Error -> {
                _progress.value = 0f
                _currentStep.value = 0
                _status.value = newState.message
                _etaSeconds.value = null
            }
            is SDGenerationState.Idle -> {
                _progress.value = 0f
                _currentStep.value = 0
                _status.value = ""
                _etaSeconds.value = null
            }
        }
    }

    fun updateTotalSteps(total: Int) {
        _totalSteps.value = total
    }

    fun updatePrompt(prompt: String) {
        _currentPrompt.value = prompt
    }

    fun reset() {
        _state.value = SDGenerationState.Idle
        _progress.value = 0f
        _currentStep.value = 0
        _status.value = ""
        _etaSeconds.value = null
        _currentPrompt.value = ""
    }

    fun clearGallery() {
        _generatedImages.value = emptyList()
    }

    fun addImage(file: File) {
        if (file.exists()) {
            _generatedImages.value = _generatedImages.value + file
        }
    }

    fun removeImage(file: File) {
        _generatedImages.value = _generatedImages.value.filter { it.absolutePath != file.absolutePath }
    }

    companion object {
        val txt2img = SDModeStateHolder(SDMode.TXT2IMG)
        val img2img = SDModeStateHolder(SDMode.IMG2IMG)
        val adetailer = SDModeStateHolder(SDMode.ADETAILER)
        val upscale = SDModeStateHolder(SDMode.UPSCALE)

        val workflowTxt2img = SDModeStateHolder(SDMode.TXT2IMG)
        val workflowUpscale = SDModeStateHolder(SDMode.UPSCALE)

        val distributedTxt2img = SDModeStateHolder(SDMode.TXT2IMG)
        val distributedImg2img = SDModeStateHolder(SDMode.IMG2IMG)
        val distributedAdetailer = SDModeStateHolder(SDMode.ADETAILER)
        val distributedUpscale = SDModeStateHolder(SDMode.UPSCALE)

        fun getForMode(mode: SDMode): SDModeStateHolder = when (mode) {
            SDMode.TXT2IMG -> txt2img
            SDMode.IMG2IMG -> img2img
            SDMode.ADETAILER -> adetailer
            SDMode.UPSCALE -> upscale
        }

        fun getDistributedForMode(mode: SDMode): SDModeStateHolder = when (mode) {
            SDMode.TXT2IMG -> distributedTxt2img
            SDMode.IMG2IMG -> distributedImg2img
            SDMode.ADETAILER -> distributedAdetailer
            SDMode.UPSCALE -> distributedUpscale
        }

        fun getForModeIndex(index: Int): SDModeStateHolder = when (index) {
            0 -> txt2img
            1 -> img2img
            2 -> upscale
            else -> txt2img
        }
    }
}

/**
 * Backward compatibility - delegate to txt2img by default
 */
object SDGenerationStateHolder {
    val state get() = SDModeStateHolder.txt2img.state
    val progress get() = SDModeStateHolder.txt2img.progress
    val totalSteps get() = SDModeStateHolder.txt2img.totalSteps
    val currentStep get() = SDModeStateHolder.txt2img.currentStep
    val status get() = SDModeStateHolder.txt2img.status
    val etaSeconds get() = SDModeStateHolder.txt2img.etaSeconds
    val currentPrompt get() = SDModeStateHolder.txt2img.currentPrompt
    val generatedImages get() = SDModeStateHolder.txt2img.generatedImages

    fun updateState(newState: SDGenerationState) = SDModeStateHolder.txt2img.updateState(newState)
    fun updateTotalSteps(total: Int) = SDModeStateHolder.txt2img.updateTotalSteps(total)
    fun updatePrompt(prompt: String) = SDModeStateHolder.txt2img.updatePrompt(prompt)
    fun reset() = SDModeStateHolder.txt2img.reset()
    fun clearGallery() = SDModeStateHolder.txt2img.clearGallery()
}
