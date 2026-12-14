package com.example.llamadroid.service

import android.content.Context
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.data.binary.BinaryRepository
import com.example.llamadroid.util.DebugLog
import com.example.llamadroid.util.DeviceAcceleration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

enum class AcceleratorBenchState { PENDING, RUNNING, DONE, NOT_INSTALLED, UNSUPPORTED, FAILED, CANCELLED, OPENCL_UNAVAILABLE, CRASHED_AFTER_INIT }

/** One table row: a backend of the LLM or SD benchmark. [detail] is a raw engine error excerpt. */
data class AcceleratorBenchRow(
    val backend: String,
    val state: AcceleratorBenchState = AcceleratorBenchState.PENDING,
    val pp: Double = 0.0,
    val tg: Double = 0.0,
    val seconds: Double = 0.0,
    val detail: String? = null,
    /** Bounded OpenCL loader lines plus the last stderr lines, shown in the row's "Details" expander. */
    val diagnostics: String? = null
)

/**
 * Runs the on-device accelerator benchmark: llama-bench for the CPU tier, OpenCL and Hexagon, and sd-cli
 * (512x512, 4 steps, fixed seed) for the CPU tier, Vulkan and Hexagon. Runs are sequential; [cancel] kills the
 * current process. Results are written to [HexagonBenchmarkStore].
 */
class AcceleratorBenchmarkRunner(context: Context) {
    private val appContext = context.applicationContext
    private val binaryRepo = BinaryRepository(appContext)

    @Volatile
    private var cancelled = false

    @Volatile
    private var current: Process? = null

    fun cancel() {
        cancelled = true
        current?.destroyForcibly()
    }

    suspend fun runLlm(modelFile: File, onRow: (AcceleratorBenchRow) -> Unit) = withContext(Dispatchers.IO) {
        cancelled = false
        val modelKey = HexagonLaunchSupport.modelKey(modelFile)
        for (backend in listOf(AcceleratorBackend.CPU, AcceleratorBackend.OPENCL, AcceleratorBackend.HEXAGON)) {
            if (cancelled) {
                onRow(AcceleratorBenchRow(backend, AcceleratorBenchState.CANCELLED))
                continue
            }
            val binary = resolveLlama(backend)
            if (binary.state != null) {
                onRow(AcceleratorBenchRow(backend, binary.state))
                continue
            }
            onRow(AcceleratorBenchRow(backend, AcceleratorBenchState.RUNNING))
            val file = binary.file!!
            val isHexagon = backend == AcceleratorBackend.HEXAGON
            fun benchArgs(noHost: Boolean) = AcceleratorBenchmarkParser.llamaBenchArgs(
                file.absolutePath, modelFile.absolutePath,
                hexagon = isHexagon,
                opencl = backend == AcceleratorBackend.OPENCL,
                cpuThreads = if (backend == AcceleratorBackend.CPU) cpuThreadCount() else 0,
                hexagonNoHost = noHost
            )
            val savedNoHost = isHexagon && HexagonNoHost.saved(appContext, modelKey) == true
            var run = execute(benchArgs(savedNoHost), file, LLM_TIMEOUT_MINUTES)
            // R36 H1: an NPU run that ran out of IOVA space is retried once without host buffers.
            if (!cancelled && HexagonNoHost.shouldRetry(
                    hexagon = isHexagon, completedOk = run.exit == 0, stoppedIntentionally = false,
                    iovaFailureSeen = HexagonNoHost.isIovaFailure(run.stderr) || HexagonNoHost.isIovaFailure(run.stdout),
                    alreadyNoHost = savedNoHost
                )
            ) {
                DebugLog.log("AcceleratorBenchmarkRunner: hexagon IOVA failure; retrying with --no-host")
                run = execute(benchArgs(true), file, LLM_TIMEOUT_MINUTES)
                if (run.exit == 0) HexagonNoHost.save(appContext, modelKey, true)
            }
            val speeds = if (run.exit == 0) AcceleratorBenchmarkParser.parseLlamaBenchJson(run.stdout) else null
            val row = when {
                cancelled -> AcceleratorBenchRow(backend, AcceleratorBenchState.CANCELLED)
                speeds != null -> {
                    HexagonBenchmarkStore.recordLlm(modelKey, LlmBackendResult(backend, speeds.pp, speeds.tg))
                    AcceleratorBenchRow(backend, AcceleratorBenchState.DONE, pp = speeds.pp, tg = speeds.tg)
                }
                else -> failure(backend, run)
            }
            onRow(row)
        }
    }

    suspend fun runSd(modelFile: File, onRow: (AcceleratorBenchRow) -> Unit) = withContext(Dispatchers.IO) {
        cancelled = false
        val modelKey = HexagonLaunchSupport.modelKey(modelFile)
        val output = File(appContext.cacheDir, "accelerator_bench_sd.png")
        for (backend in listOf(AcceleratorBackend.CPU, AcceleratorBackend.VULKAN, AcceleratorBackend.HEXAGON)) {
            if (cancelled) {
                onRow(AcceleratorBenchRow(backend, AcceleratorBenchState.CANCELLED))
                continue
            }
            val binary = resolveSd(backend)
            if (binary.state != null) {
                onRow(AcceleratorBenchRow(backend, binary.state))
                continue
            }
            onRow(AcceleratorBenchRow(backend, AcceleratorBenchState.RUNNING))
            val file = binary.file!!
            val args = AcceleratorBenchmarkParser.sdBenchArgs(
                file.absolutePath, modelFile.absolutePath, output.absolutePath,
                hexagon = backend == AcceleratorBackend.HEXAGON
            )
            val started = System.nanoTime()
            val run = execute(args, file, SD_TIMEOUT_MINUTES)
            val seconds = (System.nanoTime() - started) / 1e9
            val row = when {
                cancelled -> AcceleratorBenchRow(backend, AcceleratorBenchState.CANCELLED)
                run.exit == 0 && output.isFile && output.length() > 0 -> {
                    HexagonBenchmarkStore.recordSd(modelKey, backend, seconds)
                    AcceleratorBenchRow(backend, AcceleratorBenchState.DONE, seconds = seconds)
                }
                else -> failure(backend, run)
            }
            output.delete()
            onRow(row)
        }
    }

    private fun failure(backend: String, run: RunOutput): AcceleratorBenchRow {
        if (backend == AcceleratorBackend.HEXAGON) {
            DebugLog.log("AcceleratorBenchmarkRunner: hexagon run failed exit=${run.exit}")
        }
        val excerpt = run.errorExcerpt()
        val diagnostics = AcceleratorDiagnostics.details(run.stdout, run.stderr, run.exit)
        AcceleratorDiagnostics.debugLines(run.stdout, run.stderr).forEach {
            DebugLog.log("AcceleratorBenchmarkRunner: $backend $it")
        }
        if (AcceleratorBenchmarkParser.isOpenClUnavailable(run.stderr) ||
            AcceleratorBenchmarkParser.isOpenClUnavailable(run.stdout)
        ) {
            DebugLog.log("AcceleratorBenchmarkRunner: ${backend} reports no OpenCL platform exit=${run.exit}")
            return AcceleratorBenchRow(backend, AcceleratorBenchState.OPENCL_UNAVAILABLE, diagnostics = diagnostics)
        }
        if (run.exit != 0 && AcceleratorDiagnostics.crashedAfterInit(run.stdout, run.stderr)) {
            DebugLog.log("AcceleratorBenchmarkRunner: $backend crashed after init ${AcceleratorDiagnostics.describeExit(run.exit)}")
            return AcceleratorBenchRow(
                backend, AcceleratorBenchState.CRASHED_AFTER_INIT,
                detail = AcceleratorDiagnostics.describeExit(run.exit), diagnostics = diagnostics
            )
        }
        return AcceleratorBenchRow(backend, AcceleratorBenchState.FAILED, detail = excerpt, diagnostics = diagnostics)
    }

    /** Same thread count the chat engine uses (Settings), so the CPU row reflects real usage. */
    private fun cpuThreadCount(): Int =
        runCatching { SettingsRepository(appContext).threads.value }.getOrDefault(0)

    private data class Resolved(val file: File? = null, val state: AcceleratorBenchState? = null)

    private fun resolveLlama(backend: String): Resolved = when (backend) {
        AcceleratorBackend.CPU ->
            binaryRepo.getCpuTieredBinary("llama-bench")?.let { Resolved(it) } ?: Resolved(state = AcceleratorBenchState.NOT_INSTALLED)
        AcceleratorBackend.OPENCL -> acceleratorBinary(
            "llama-bench", SettingsRepository.NATIVE_BINARY_LLM_SNAPDRAGON_OPENCL, "opencl",
            DeviceAcceleration.isSnapdragonCompatible()
        )
        else -> acceleratorBinary(
            "llama-bench", SettingsRepository.NATIVE_BINARY_LLM_HEXAGON, "hexagon",
            DeviceAcceleration.isSnapdragonCompatible() && DeviceAcceleration.hexagonHtpArch() != null
        )
    }

    private fun resolveSd(backend: String): Resolved = when (backend) {
        AcceleratorBackend.CPU ->
            binaryRepo.getCpuSdBinary()?.let { Resolved(it) } ?: Resolved(state = AcceleratorBenchState.NOT_INSTALLED)
        AcceleratorBackend.VULKAN -> acceleratorBinary(
            "sd", SettingsRepository.NATIVE_BINARY_SD_SNAPDRAGON_VULKAN, "vulkan",
            DeviceAcceleration.isSnapdragonCompatible()
        )
        else -> acceleratorBinary(
            "sd", SettingsRepository.NATIVE_BINARY_SD_HEXAGON, "hexagon",
            DeviceAcceleration.isSnapdragonCompatible() && DeviceAcceleration.hexagonHtpArch() != null
        )
    }

    /** The repository falls back to the CPU tier when the engine is missing, so check the file name. */
    private fun acceleratorBinary(name: String, selection: String, marker: String, supported: Boolean): Resolved {
        if (!supported) return Resolved(state = AcceleratorBenchState.UNSUPPORTED)
        val file = binaryRepo.getTieredBinaryForSelection(name, selection)
        return if (file != null && marker in file.name.lowercase()) Resolved(file)
        else Resolved(state = AcceleratorBenchState.NOT_INSTALLED)
    }

    private class RunOutput(val exit: Int, val stdout: String, val stderr: String) {
        fun errorExcerpt(): String? =
            (stderr.trim().ifBlank { stdout.trim() }).takeLast(EXCERPT_CHARS).ifBlank { null }
    }

    private fun execute(args: List<String>, binary: File, timeoutMinutes: Long): RunOutput {
        val pb = ProcessBuilder(args).directory(appContext.filesDir)
        val libDir = File(appContext.filesDir, "lib").apply { mkdirs() }
        val ldPath = buildList {
            add(libDir.absolutePath)
            add(binaryRepo.getLibraryDir())
            if (DeviceAcceleration.isAcceleratorBinary(binary)) {
                DeviceAcceleration.acceleratorLibrarySearchDirs().forEach { add(it.absolutePath) }
            }
        }.flatMap { it.split(':') }.filter { it.isNotBlank() }.distinct().joinToString(":")
        pb.environment()["LD_LIBRARY_PATH"] = ldPath
        pb.environment()["HOME"] = appContext.filesDir.absolutePath
        pb.environment()["AIDOOM_OPENCL_DEBUG"] = "1"
        if (!HexagonLaunchSupport.applyEnvironment(pb.environment(), binary, appContext.filesDir)) {
            pb.environment()["GGML_BACKEND_PATH"] = ""
        }
        return try {
            val process = pb.start()
            current = process
            val err = StringBuilder()
            val errThread = thread(isDaemon = true) {
                runCatching { process.errorStream.bufferedReader().forEachLine { err.appendLine(it) } }
            }
            val out = StringBuilder()
            val outThread = thread(isDaemon = true) {
                runCatching { process.inputStream.bufferedReader().forEachLine { out.appendLine(it) } }
            }
            val finished = process.waitFor(timeoutMinutes, TimeUnit.MINUTES)
            if (!finished) process.destroyForcibly()
            outThread.join(2_000)
            errThread.join(2_000)
            RunOutput(if (finished) process.exitValue() else -1, out.toString(), err.toString())
        } catch (e: Exception) {
            RunOutput(-1, "", e.message.orEmpty())
        } finally {
            current = null
        }
    }

    private companion object {
        const val LLM_TIMEOUT_MINUTES = 10L
        const val SD_TIMEOUT_MINUTES = 15L
        const val EXCERPT_CHARS = 300
    }
}
