package com.example.llamadroid.onnx.qnn

import androidx.annotation.StringRes
import com.example.llamadroid.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Directories and executable handed to the runner (see docs/snapdragon-npu-image-engine.md). */
data class QnnRunnerPaths(
    val executable: File,
    val modelDir: File,
    val tokenizerDir: File,
    val runtimeDir: File,
    val skelDir: File,
    val htpArch: String = QnnNativeLibs.DEFAULT_ARCH
)

/** One parsed stdout line of the runner. */
sealed interface QnnRunnerEvent {
    data class Seed(val seed: Long) : QnnRunnerEvent
    data class Progress(val phase: QnnPhase, val done: Int, val total: Int, val elapsedMs: Long) : QnnRunnerEvent
    data class Done(val path: String) : QnnRunnerEvent
}

enum class QnnPhase(val token: String) {
    ENCODE("encode"), DENOISE("denoise"), DECODE("decode");

    companion object {
        fun fromToken(value: String): QnnPhase? = entries.firstOrNull { it.token == value }
    }
}

/** User-facing failure classes for the runner exit codes. */
enum class QnnFailure(@StringRes val messageRes: Int) {
    BAD_ARGUMENTS(R.string.onnx_qnn_error_bad_arguments),
    RUNTIME_LOAD(R.string.onnx_qnn_error_runtime_load),
    MODEL_LOAD(R.string.onnx_qnn_error_model_load),
    INFERENCE(R.string.onnx_qnn_error_inference),
    OUTPUT_WRITE(R.string.onnx_qnn_error_output_write),
    MODULE_MISSING(R.string.onnx_qnn_error_module_missing),
    TOKENIZER(R.string.onnx_qnn_error_tokenizer),
    UNKNOWN(R.string.onnx_qnn_error_unknown)
}

class QnnRunException(val failure: QnnFailure, val detail: String? = null) :
    Exception(detail ?: failure.name)

object QnnRunnerProtocol {
    private val defaultDspPaths = listOf("/vendor/dsp/cdsp", "/vendor/lib/rfsa/adsp", "/system/lib/rfsa/adsp", "/dsp")

    fun buildArguments(paths: QnnRunnerPaths, options: QnnSdOptions, outputPath: String): List<String> = listOf(
        paths.executable.absolutePath,
        "--model-dir", paths.modelDir.absolutePath,
        "--tokenizer-dir", paths.tokenizerDir.absolutePath,
        "--runtime-dir", paths.runtimeDir.absolutePath,
        "--skel-dir", paths.skelDir.absolutePath,
        "--htp-arch", paths.htpArch,
        "--prompt", options.prompt,
        "--negative-prompt", options.negativePrompt,
        "--steps", options.steps.coerceIn(QnnSdOptions.MIN_STEPS, QnnSdOptions.MAX_STEPS).toString(),
        "--cfg", String.format(Locale.US, "%.2f", options.cfgScale),
        "--seed", options.seed.toString(),
        "--sampler", options.sampler.cliValue,
        "--output", outputPath
    )

    /** Library search path for the child process: the runtime dir plus the vendor libraries (libcdsprpc). */
    fun libraryPath(runtimeDir: File): String =
        listOf(runtimeDir.absolutePath, "/system/lib64", "/vendor/lib64").joinToString(":")

    /** The runner also prepends --skel-dir itself; this keeps the vendor defaults visible to tests. */
    fun dspLibraryPath(skelDir: File): String =
        (listOf(skelDir.absolutePath) + defaultDspPaths).joinToString(";")

    fun parseLine(line: String): QnnRunnerEvent? {
        val parts = line.trim().split(' ', limit = 5).filter { it.isNotEmpty() }
        return when (parts.firstOrNull()) {
            "SEED" -> parts.getOrNull(1)?.toLongOrNull()?.let { QnnRunnerEvent.Seed(it) }
            "PROGRESS" -> {
                val phase = parts.getOrNull(1)?.let(QnnPhase::fromToken) ?: return null
                val done = parts.getOrNull(2)?.toIntOrNull() ?: return null
                val total = parts.getOrNull(3)?.toIntOrNull() ?: return null
                val elapsed = parts.getOrNull(4)?.trim()?.toLongOrNull() ?: 0L
                QnnRunnerEvent.Progress(phase, done, total, elapsed)
            }
            "DONE" -> line.trim().removePrefix("DONE").trim().takeIf { it.isNotEmpty() }?.let { QnnRunnerEvent.Done(it) }
            else -> null
        }
    }

    /** Overall 0..1 fraction: encode 5%, denoise 90%, decode 5%. */
    fun overallFraction(phase: QnnPhase, done: Int, total: Int): Float {
        val inner = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
        return when (phase) {
            QnnPhase.ENCODE -> 0.05f * inner
            QnnPhase.DENOISE -> 0.05f + 0.90f * inner
            QnnPhase.DECODE -> 0.95f + 0.05f * inner
        }
    }

    fun failureForExitCode(code: Int): QnnFailure = when (code) {
        2 -> QnnFailure.BAD_ARGUMENTS
        3 -> QnnFailure.RUNTIME_LOAD
        4 -> QnnFailure.MODEL_LOAD
        5 -> QnnFailure.INFERENCE
        6 -> QnnFailure.OUTPUT_WRITE
        else -> QnnFailure.UNKNOWN
    }

    /** Extracts the message of the last `ERROR <code> <message>` stderr line. */
    fun parseErrorMessage(stderr: List<String>): String? =
        stderr.lastOrNull { it.trimStart().startsWith("ERROR ") }
            ?.trim()?.removePrefix("ERROR")?.trim()
            ?.substringAfter(' ', "")?.takeIf { it.isNotBlank() }
}

/** Launches libsd_qnn.so, streams its stdout and maps failures; cancelling the coroutine kills the process. */
class QnnSdRunner(private val paths: QnnRunnerPaths) {

    suspend fun run(
        options: QnnSdOptions,
        outputFile: File,
        onEvent: (QnnRunnerEvent) -> Unit
    ): Long = withContext(Dispatchers.IO) {
        val builder = ProcessBuilder(QnnRunnerProtocol.buildArguments(paths, options, outputFile.absolutePath))
        builder.environment().apply {
            put("LD_LIBRARY_PATH", QnnRunnerProtocol.libraryPath(paths.runtimeDir))
            put("ADSP_LIBRARY_PATH", QnnRunnerProtocol.dspLibraryPath(paths.skelDir))
            put("DSP_LIBRARY_PATH", QnnRunnerProtocol.dspLibraryPath(paths.skelDir))
        }
        val process = builder.start()
        process.outputStream.close()
        var seed = options.seed
        val stderrLines = mutableListOf<String>()
        try {
            coroutineScope {
                // Killing the process closes its streams, which unblocks the blocking readers on cancel.
                val watcher = launch {
                    try {
                        awaitCancellation()
                    } finally {
                        if (process.isAlive) process.destroy()
                    }
                }
                val errReader = async {
                    process.errorStream.bufferedReader().forEachLine {
                        synchronized(stderrLines) { if (stderrLines.size < 200) stderrLines += it }
                    }
                }
                process.inputStream.bufferedReader().forEachLine { line ->
                    ensureActive()
                    val event = QnnRunnerProtocol.parseLine(line) ?: return@forEachLine
                    if (event is QnnRunnerEvent.Seed) seed = event.seed
                    onEvent(event)
                }
                errReader.await()
                watcher.cancel()
            }
            process.waitFor(30, TimeUnit.SECONDS)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            if (process.isAlive) {
                process.destroy()
                if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly()
            }
        }
        val exit = if (process.isAlive) -1 else process.exitValue()
        if (exit != 0) {
            val detail = synchronized(stderrLines) { QnnRunnerProtocol.parseErrorMessage(stderrLines) }
            throw QnnRunException(QnnRunnerProtocol.failureForExitCode(exit), detail)
        }
        if (!outputFile.isFile) throw QnnRunException(QnnFailure.OUTPUT_WRITE, "missing output")
        seed
    }
}
