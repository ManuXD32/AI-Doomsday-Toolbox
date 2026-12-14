package com.example.llamadroid.service

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.example.llamadroid.R
import com.example.llamadroid.util.DebugLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Foreground service boundary for keyed llama.cpp sessions. A single service process can own
 * several independent children because [LlamaServerSessionRuntime] keeps one controller/job per
 * session id. Legacy callers continue using [LlamaService].
 */
class LlamaServerSessionService : com.example.llamadroid.util.LocalizedService() {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val commandMutex = Mutex()
    private lateinit var runtime: LlamaServerSessionRuntime
    private var notificationTaskId: Int? = null
    @Volatile private var latestStartId: Int = 0

    override fun onCreate() {
        super.onCreate()
        runtime = LlamaServerSessionRuntime(applicationContext)
        scope.launch {
            while (isActive) {
                delay(15_000)
                commandMutex.withLock {
                    runCatching { runtime.stopIdleSessions() }
                    recycleWhenIdle(latestStartId)
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        val sessionId = intent?.getStringExtra(EXTRA_SESSION_ID).orEmpty()
        if (sessionId.isBlank() && intent?.action != ACTION_START) {
            // Blank-session STOP/CLEAR/REMOVE (or unknown/null intent) would otherwise leave a fresh
            // startForegroundService() launch without startForeground() or stopSelf().
            satisfyContractIfNotForeground()
            recycleWhenIdle(startId)
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_START -> {
                val profile = LlamaServerLaunchProfile.decode(intent.getStringExtra(EXTRA_PROFILE_JSON))
                val leaseToken = intent.getStringExtra(EXTRA_LEASE_TOKEN)
                if (sessionId.isBlank() || profile == null) {
                    DebugLog.log("LlamaServerSessionService: rejected start with missing session/profile")
                    satisfyContractIfNotForeground()
                    recycleWhenIdle(startId)
                } else if (LlamaOcrExclusiveLeaseStore.rejectsSessionCommand(
                        applicationContext,
                        sessionId,
                        leaseToken
                    )
                ) {
                    DebugLog.log("LlamaServerSessionService[$sessionId]: rejected start while OCR lease is active")
                    satisfyContractIfNotForeground()
                    recycleWhenIdle(startId)
                } else {
                    if (!ensureForeground()) {
                        stopSelf(startId)
                        return START_NOT_STICKY
                    }
                    val portOverride = intent.takeIf { it.hasExtra(EXTRA_PORT) }
                        ?.getIntExtra(EXTRA_PORT, profile.serverPort)
                    scope.launch {
                        commandMutex.withLock {
                            runtime.start(sessionId, profile, portOverride, intent.getBooleanExtra(EXTRA_ENSURE_RUNNING, false))
                                .onFailure { DebugLog.log("LlamaServerSessionService[$sessionId]: ${it.message}") }
                            recycleWhenIdle(startId)
                        }
                    }
                }
            }
            ACTION_STOP -> if (sessionId.isNotBlank()) {
                val leaseToken = intent.getStringExtra(EXTRA_LEASE_TOKEN)
                if (LlamaOcrExclusiveLeaseStore.rejectsSessionCommand(applicationContext, sessionId, leaseToken)) {
                    DebugLog.log("LlamaServerSessionService[$sessionId]: rejected stop while OCR lease is active")
                    recycleWhenIdle(startId)
                } else {
                    scope.launch {
                        commandMutex.withLock {
                            runtime.stop(sessionId)
                            recycleWhenIdle(startId)
                        }
                    }
                }
            }
            ACTION_CLEAR_LOGS -> if (sessionId.isNotBlank()) {
                val leaseToken = intent.getStringExtra(EXTRA_LEASE_TOKEN)
                if (LlamaOcrExclusiveLeaseStore.rejectsSessionCommand(applicationContext, sessionId, leaseToken)) {
                    DebugLog.log("LlamaServerSessionService[$sessionId]: rejected clear while OCR lease is active")
                    recycleWhenIdle(startId)
                } else {
                    scope.launch {
                        commandMutex.withLock {
                            runtime.clearLogs(sessionId)
                            recycleWhenIdle(startId)
                        }
                    }
                }
            }
            ACTION_REMOVE -> if (sessionId.isNotBlank()) {
                val leaseToken = intent.getStringExtra(EXTRA_LEASE_TOKEN)
                if (LlamaOcrExclusiveLeaseStore.rejectsSessionCommand(applicationContext, sessionId, leaseToken)) {
                    DebugLog.log("LlamaServerSessionService[$sessionId]: rejected remove while OCR lease is active")
                    recycleWhenIdle(startId)
                } else {
                    scope.launch {
                        commandMutex.withLock {
                            runtime.remove(sessionId)
                            recycleWhenIdle(startId)
                        }
                    }
                }
            }
            else -> recycleWhenIdle(startId)
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        ForegroundTimeoutSupport.handle(this, fgsType)
    }

    override fun onDestroy() {
        runtime.close()
        scope.coroutineContext.cancelChildren()
        notificationTaskId?.let(UnifiedNotificationManager::dismissTask)
        notificationTaskId = null
        super.onDestroy()
    }

    /** A rejected launch must still call startForeground once, or Android kills the app. */
    private fun satisfyContractIfNotForeground() {
        if (notificationTaskId == null) ForegroundStart.satisfyAndStop(this@LlamaServerSessionService)
    }

    private fun ensureForeground(): Boolean {
        if (notificationTaskId != null) return true
        val (taskId, notification) = UnifiedNotificationManager.startTaskForForeground(
            UnifiedNotificationManager.TaskType.LLAMA_SERVER,
            getString(R.string.llama_cards_title)
        )
        val startResult = ForegroundStart.start(
            this,
            taskId,
            notification,
            ForegroundServiceTypes.SPECIAL_USE
        )
        if (startResult is ForegroundStart.Result.Failed) {
            UnifiedNotificationManager.failTask(
                taskId,
                ForegroundStart.failureMessage(this, startResult.reason, getString(R.string.llama_cards_title))
            )
            return false
        }
        notificationTaskId = taskId
        return true
    }

    /**
     * Release the isolated runtime after its last exact session has stopped. The start-id guard
     * prevents an older STOP/REMOVE completion from stopping a service that has already received a
     * newer START command.
     */
    private fun recycleWhenIdle(commandStartId: Int) {
        if (latestStartId != commandStartId || !runtime.isIdle()) return
        runtime.close()
        notificationTaskId?.let(UnifiedNotificationManager::dismissTask)
        notificationTaskId = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelfResult(commandStartId)
    }

    companion object {
        const val ACTION_START = "com.example.llamadroid.action.LLAMA_SESSION_START"
        const val ACTION_STOP = "com.example.llamadroid.action.LLAMA_SESSION_STOP"
        const val ACTION_CLEAR_LOGS = "com.example.llamadroid.action.LLAMA_SESSION_CLEAR_LOGS"
        const val ACTION_REMOVE = "com.example.llamadroid.action.LLAMA_SESSION_REMOVE"
        const val EXTRA_SESSION_ID = "LLAMA_SESSION_ID"
        const val EXTRA_PROFILE_JSON = "LLAMA_SESSION_PROFILE_JSON"
        const val EXTRA_PORT = "LLAMA_SESSION_PORT"
        const val EXTRA_ENSURE_RUNNING = "LLAMA_SESSION_ENSURE_RUNNING"
        const val EXTRA_LEASE_TOKEN = LlamaOcrExclusiveLeaseStore.TOKEN_EXTRA
    }
}
