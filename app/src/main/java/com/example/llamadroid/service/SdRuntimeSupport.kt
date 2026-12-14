package com.example.llamadroid.service

import android.content.Context
import android.os.SystemClock
import com.example.llamadroid.R
import com.example.llamadroid.data.binary.BinaryRepository
import com.example.llamadroid.util.AccelerationWorkload
import com.example.llamadroid.util.DebugLog
import com.example.llamadroid.util.DeviceAcceleration
import com.example.llamadroid.sd.SdPipelineValidationException
import com.example.llamadroid.sd.dgl.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

internal object SdGenerationProcessLock {
    private val mutex = Mutex()

    /**
     * Exposes only the current lock state for bounded diagnostics. The lock itself remains owned
     * by the generation runner and is never acquired by a health sample.
     */
    val isLocked: Boolean
        get() = mutex.isLocked

    suspend fun <T> withLock(block: suspend () -> T): T = mutex.withLock { block() }
}

internal class SdToolGenerationRunner(
    private val context: Context
) {
    suspend fun generateTxt2Img(
        config: SDConfig,
        onProgress: (SdProgressSnapshot) -> Unit = {},
        onStatus: (String) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        require(config.mode == SDMode.TXT2IMG) { "SD tool generation supports txt2img only." }
        SdGenerationProcessLock.withLock {
            val outputPath = runGenerationWithFallback(config, onProgress, onStatus)
            val outputFile = File(outputPath)
            if (!outputFile.exists() || outputFile.length() <= 0L) {
                throw IllegalStateException(context.getString(R.string.imagegen_error_output_missing))
            }
            outputFile
        }
    }

    private suspend fun runGenerationWithFallback(
        config: SDConfig,
        onProgress: (SdProgressSnapshot) -> Unit,
        onStatus: (String) -> Unit
    ): String {
        val appContext = context.applicationContext
        val binaryRepo = BinaryRepository(appContext)
        val sdBinary = binaryRepo.getSdBinary()
            ?: throw IllegalStateException(context.getString(R.string.video_gen_error_sd_binary_missing))
        if (!sdBinary.exists()) {
            throw IllegalStateException(context.getString(R.string.video_gen_error_sd_binary_missing))
        }
        binaryRepo.sdCpuFallbackReason(sdBinary)?.let { reason ->
            val message = sdCpuFallbackStatus(context, reason)
            DebugLog.log("[SdCpuFallback] $message")
            onStatus(message)
        }

        return runCatching {
            runGenerationWithBinary(config, binaryRepo, sdBinary, onProgress, onStatus)
        }.getOrElse { error ->
            val cpuBinary = binaryRepo.getCpuSdBinary()
            if (shouldRetrySdGenerationOnCpu(sdBinary, cpuBinary, config.distributedRuntime, error)) {
                announceSdCpuRetry(context, sdBinary, error, onStatus = onStatus)
                runGenerationWithBinary(config, binaryRepo, requireNotNull(cpuBinary), onProgress, onStatus)
            } else {
                throw error
            }
        }
    }

    private suspend fun runGenerationWithBinary(
        config: SDConfig,
        binaryRepo: BinaryRepository,
        sdBinary: File,
        onProgress: (SdProgressSnapshot) -> Unit,
        onStatus: (String) -> Unit
    ): String {
        DeviceAcceleration.reportActiveBinary(AccelerationWorkload.STABLE_DIFFUSION, sdBinary)

        val binaryCapabilities = probeSdBinaryCapabilities(context, sdBinary, binaryRepo)
        val args = mutableListOf(sdBinary.absolutePath)
        val effectiveConfig = config.copy(
            maxVramCpuGiB = effectiveSdMaxVramCpuGiBForBinary(sdBinary, config.maxVramCpuGiB)
        )
        var launchPlan: SdLaunchPlan? = null
        try {
            val pipeline = resolveSdPipelineForLaunch(context, effectiveConfig)
            val plan = planSdLaunch(effectiveConfig, pipeline, binaryCapabilities)
            launchPlan = plan
            args.addAll(plan.prepare(File(context.cacheDir, "sd-dgl")))
        } catch (e: SdDglUnsupportedException) {
            throw SdConfigurationException(sdDglUnsupportedMessage(context, e))
        } catch (e: SdIpAdapterConfigurationException) {
            throw SdConfigurationException(sdIpAdapterErrorMessage(context, e))
        } catch (e: SdMissingComponentsException) {
            throw IllegalStateException(context.getString(R.string.imagegen_error_missing_required_components, e.roles.joinToString(", ") { it.name }))
        } catch (e: SdUnsupportedFlagsException) {
            throw IllegalStateException(context.getString(R.string.imagegen_error_binary_missing_flags, e.flags.joinToString(", ")))
        } catch (e: SdUnsupportedModesException) {
            throw IllegalStateException(context.getString(R.string.imagegen_error_binary_missing_modes, e.modes.joinToString(", ")))
        } catch (e: SdPipelineValidationException) {
            throw IllegalStateException(
                sdPipelineIssueMessage(context, e.pipeline.blockingIssues.firstOrNull())
            )
        }

        DebugLog.log("[SdToolGenerationRunner] Running command: ${args.joinToString(" ")}")
        val pb = ProcessBuilder(args)
            .redirectErrorStream(true)
            .directory(sdBinary.parentFile)

        val libDir = File(context.filesDir, "lib").apply { mkdirs() }
        setupSdLibrarySymlinks(sdBinary.parentFile, libDir, sdBinary.absolutePath)
        pb.environment()["LD_LIBRARY_PATH"] = sdProcessLibraryPath(binaryRepo, sdBinary, libDir)
        HexagonLaunchSupport.applyEnvironment(pb.environment(), sdBinary, context.filesDir)
        runSdDglPreflight(context, launchPlan, sdBinary, pb.environment())

        val progressTracker = SdProgressTracker(
            totalStepsHint = config.steps.coerceAtLeast(1),
            startedAtMs = SystemClock.elapsedRealtime(),
            isDgl = launchPlan?.dglJob != null,
            expectedSamplingPasses = launchPlan?.dglJob?.expectedSamplingPasses ?: 1
        )
        val nativeOutput = SdNativeOutputBuffer()
        val process = pb.start()
        process.inputStream.bufferedReader().use { reader ->
            var line = reader.readLine()
            while (line != null) {
                nativeOutput.add(line)
                DebugLog.log("SD tool: $line")
                onStatus(line)
                progressTracker.update(line, SystemClock.elapsedRealtime())?.let(onProgress)
                line = reader.readLine()
            }
        }

        val exitCode = process.waitFor()
        DebugLog.log("[SdToolGenerationRunner] Process exited with code $exitCode")
        if (exitCode != 0) {
            val failureReport = SdNativeFailureClassifier.classify(
                exitCode = exitCode,
                recentOutput = nativeOutput.snapshot(),
                stage = progressTracker.currentSnapshot()?.phase,
                acceleratorBinary = DeviceAcceleration.isAcceleratorBinary(sdBinary)
            )
            if (failureReport.category == SdFailureCategory.ACCELERATOR_FAILURE) {
                val detail = "Stable Diffusion accelerator ${sdBinary.name} failed with exit code $exitCode."
                DebugLog.log("[SdToolGenerationRunner] $detail")
                DeviceAcceleration.reportRuntimeFailure(AccelerationWorkload.STABLE_DIFFUSION, detail)
            }
            throw SdNativeFailureException(
                report = failureReport,
                message = sdDistributedExitMessage(context, sdBinary, failureReport, config.distributedRuntime)
            )
        }
        if (!File(config.outputPath).isFile) {
            // Exit code 0 without an image (e.g. OpenCL with no platform) must not look like success.
            DebugLog.log("[SdToolGenerationRunner] binary=${sdBinary.name} exited 0 without an output image")
            throw IllegalStateException(sdEngineNoImageMessage(context, sdBinary))
        }
        sdRejectBlankAcceleratorOutput(context, sdBinary, File(config.outputPath))

        return config.outputPath
    }
}

internal fun sdProcessLibraryPath(
    binaryRepo: BinaryRepository,
    sdBinary: File,
    libDir: File
): String = buildList {
    add(libDir.absolutePath)
    add(binaryRepo.getLibraryDir())
    if (DeviceAcceleration.isAcceleratorBinary(sdBinary)) {
        DeviceAcceleration.acceleratorLibrarySearchDirs()
            .map { it.absolutePath }
            .forEach(::add)
    }
}.flatMap { it.split(':') }
    .filter { it.isNotBlank() }
    .distinct()
    .joinToString(":")

internal fun shouldRetrySdGenerationOnCpu(
    sdBinary: File,
    cpuBinary: File?,
    distributedRuntime: SdDistributedRuntimeConfig,
    error: Throwable
): Boolean {
    if (error is SdConfigurationException) return false
    if (error is SdNativeFailureException && !sdFailureOffersCpuRetry(error.report)) {
        return false
    }
    if (!DeviceAcceleration.isAcceleratorBinary(sdBinary) ||
        cpuBinary == null ||
        !cpuBinary.exists() ||
        cpuBinary.absolutePath == sdBinary.absolutePath
    ) {
        return false
    }

    if (!distributedRuntime.enabled) {
        return true
    }

    val message = error.message.orEmpty()
    return listOf("--rpc-servers", "--backend", "--split-mode", "--params-backend", "--auto-fit", "--max-vram")
        .any { flag -> message.contains(flag) }
}

internal suspend fun probeSdBinaryCapabilities(
    context: Context,
    sdBinary: File,
    binaryRepo: BinaryRepository
): SdBinaryCapabilities? = withContext(Dispatchers.IO) {
    val libDir = File(context.filesDir, "lib").apply { mkdirs() }
    setupSdLibrarySymlinks(sdBinary.parentFile, libDir, sdBinary.absolutePath)
    val envPath = sdProcessLibraryPath(binaryRepo, sdBinary, libDir)

    NativeCliHelpProbe.probe(
        binary = sdBinary,
        workingDirectory = sdBinary.parentFile ?: context.filesDir,
        environment = mapOf("LD_LIBRARY_PATH" to envPath),
        timeoutMs = SD_CAPABILITY_PROBE_TIMEOUT_MS,
        maxOutputChars = SD_CAPABILITY_PROBE_OUTPUT_CHARS
    ).map(::parseSdBinaryCapabilities).maxByOrNull {
        it.supportedFlags.size + it.supportedModes.size
    }
}

private const val SD_CAPABILITY_PROBE_TIMEOUT_MS = 10_000L
private const val SD_CAPABILITY_PROBE_OUTPUT_CHARS = 256 * 1024

internal fun inferSdRuntimeTierSuffix(binaryName: String): String = when {
    binaryName.contains("_snapdragon_vulkan") -> "_snapdragon_vulkan"
    binaryName.contains("_snapdragon_opencl") -> "_snapdragon_opencl"
    binaryName.contains("_i8mm") -> "_i8mm"
    binaryName.contains("_armv9") -> "_armv9"
    binaryName.contains("_dotprod") -> "_dotprod"
    binaryName.contains("_baseline") -> "_baseline"
    else -> ""
}

internal fun setupSdLibrarySymlinks(sourceDir: File?, targetDir: File, binaryPath: String) {
    if (sourceDir == null) return

    val binaryName = File(binaryPath).name
    val tier = inferSdRuntimeTierSuffix(binaryName)

    DebugLog.log("StableDiffusion: Inferred tier '$tier' from $binaryName")

    val librariesToLink = listOf(
        "libmtmd.so" to listOf("libmtmd${tier}.so", "libmtmd.so"),
        "libmtmd.so.0" to listOf("libmtmd${tier}.so", "libmtmd.so"),
        "libllama.so" to listOf("libllama.so", "libllama.so.0.so"),
        "libllama.so.0" to listOf("libllama.so.0", "libllama.so", "libllama.so.0.so"),
        "libggml.so" to listOf("libggml.so", "libggml.so.0.so"),
        "libggml.so.0" to listOf("libggml.so.0", "libggml.so", "libggml.so.0.so"),
        "libggml-cpu.so" to listOf("libggml-cpu.so", "libggml-cpu.so.0.so"),
        "libggml-cpu.so.0" to listOf("libggml-cpu.so.0", "libggml-cpu.so", "libggml-cpu.so.0.so"),
        "libggml-base.so" to listOf("libggml-base.so", "libggml-base.so.0.so"),
        "libggml-base.so.0" to listOf("libggml-base.so.0", "libggml-base.so", "libggml-base.so.0.so")
    )

    for ((linkName, sourceCandidates) in librariesToLink) {
        val sourceFile = sourceCandidates
            .map { candidateName -> File(sourceDir, candidateName) }
            .firstOrNull { it.exists() }

        val linkFile = File(targetDir, linkName)
        if (sourceFile != null) {
            try {
                if (linkFile.exists()) {
                    linkFile.delete()
                }
                val result = Runtime.getRuntime()
                    .exec(arrayOf("ln", "-sf", sourceFile.absolutePath, linkFile.absolutePath))
                    .waitFor()
                if (result != 0 || !linkFile.exists()) {
                    sourceFile.copyTo(linkFile, overwrite = true)
                }
            } catch (e: Exception) {
                DebugLog.log("StableDiffusion: Error creating link/copy for $linkName: ${e.message}")
                try {
                    sourceFile.copyTo(linkFile, overwrite = true)
                } catch (_: Exception) {
                }
            }
        }
    }
}

internal fun sdAcceleratorEngineLabel(binary: File): String {
    val name = binary.name.lowercase(java.util.Locale.US)
    return when {
        "hexagon" in name -> "Hexagon NPU"
        "opencl" in name -> "OpenCL"
        "vulkan" in name -> "Vulkan"
        else -> "accelerator"
    }
}

internal fun sdShortFailureReason(error: Throwable): String {
    val raw = (error as? SdNativeFailureException)?.report?.category?.name?.lowercase(java.util.Locale.US)?.replace('_', ' ')
        ?: error.message?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()
        ?: error.javaClass.simpleName
    return if (raw.length <= 80) raw else raw.take(79) + "\u2026"
}

/** Visible status text for the one-shot accelerator-to-CPU retry. */
internal fun sdCpuRetryStatus(context: Context, binary: File, error: Throwable): String =
    context.getString(R.string.sd_cpu_retry_status, sdAcceleratorEngineLabel(binary), sdShortFailureReason(error))

/** Logs and surfaces the retry; [onStatus] receives the user-visible message. */
internal fun announceSdCpuRetry(
    context: Context,
    binary: File,
    error: Throwable,
    onStatus: (String) -> Unit = {},
    onSnapshot: (SdProgressSnapshot) -> Unit = {}
) {
    val message = sdCpuRetryStatus(context, binary, error)
    DebugLog.log("[SdCpuRetry] $message")
    SdEngineRunTracker.noteFallback(sdShortFailureReason(error))
    onStatus(message)
    onSnapshot(SdProgressTracker.buildStartingSnapshot(totalSteps = 1, statusText = message))
}
