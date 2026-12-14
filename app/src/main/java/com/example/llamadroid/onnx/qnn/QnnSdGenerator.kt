package com.example.llamadroid.onnx.qnn

import android.content.Context
import com.example.llamadroid.R
import com.example.llamadroid.onnx.OnnxImageGenConfig
import com.example.llamadroid.onnx.OnnxImageGenMode
import com.example.llamadroid.util.AccelerationWorkload
import com.example.llamadroid.util.DeviceAcceleration
import com.example.llamadroid.util.DynamicFeatureManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Locates the runner and QAIRT libraries of the installed `feature_media_snapdragon_qnn` split. */
object QnnNativeLibs {
    const val RUNNER = "libsd_qnn.so"
    const val DEFAULT_ARCH = "v75"
    /** Kept for the default (v75) architecture. */
    const val SKEL = "libQnnHtpV75Skel.so"
    val runtimeLibs = listOf("libQnnHtp.so", "libQnnSystem.so", "libQnnHtpV75Stub.so")

    private fun archTag(arch: String) = "V" + arch.removePrefix("v")
    fun skelName(arch: String) = "libQnnHtp${archTag(arch)}Skel.so"
    fun stubName(arch: String) = "libQnnHtp${archTag(arch)}Stub.so"
    fun runtimeLibsFor(arch: String) = listOf("libQnnHtp.so", "libQnnSystem.so", stubName(arch))

    fun candidateDirs(context: Context): List<File> {
        val dirs = linkedSetOf<File>()
        File(context.applicationInfo.nativeLibraryDir).takeIf { it.isDirectory }?.let(dirs::add)
        context.applicationInfo.splitSourceDirs?.forEach { split ->
            File(split).parentFile?.let { parent ->
                listOf("arm64-v8a", "arm64").map { File(parent, "lib/$it") }.filter { it.isDirectory }.forEach(dirs::add)
            }
        }
        return dirs.toList()
    }

    /** First directory containing the runner plus every runtime library and the skel. */
    fun findRuntimeDir(candidates: List<File>, arch: String = DEFAULT_ARCH): File? = candidates.firstOrNull { dir ->
        (listOf(RUNNER, skelName(arch)) + runtimeLibsFor(arch)).all { File(dir, it).isFile }
    }
}

/** Copies the Hexagon skel into a private directory only when its size or mtime changed. */
object QnnSkelStager {
    fun stage(source: File, destDir: File): File {
        destDir.mkdirs()
        val target = File(destDir, source.name)
        if (target.isFile && target.length() == source.length() && target.lastModified() == source.lastModified()) {
            return destDir
        }
        val tmp = File(destDir, "${source.name}.tmp")
        source.inputStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
        tmp.setLastModified(source.lastModified())
        if (target.exists()) target.delete()
        check(tmp.renameTo(target)) { "Could not stage ${source.name}" }
        return destDir
    }
}

/** Downloads the pinned CLIP tokenizer files into `<bundle>/tokenizer/` and verifies their SHA-256. */
object QnnTokenizerFetcher {
    suspend fun ensure(bundleDir: File) = withContext(Dispatchers.IO) {
        if (QnnBundleValidator.tokenizerReady(bundleDir)) return@withContext
        for (pinned in QnnSd15Bundle.tokenizerFiles) {
            val target = File(bundleDir, pinned.relativePath)
            if (target.isFile && target.length() == pinned.sizeBytes) continue
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.part")
            val connection = URL(pinned.url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 20_000
                connection.readTimeout = 30_000
                connection.instanceFollowRedirects = true
                check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
                connection.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            } finally {
                connection.disconnect()
            }
            if (tmp.length() != pinned.sizeBytes || QnnBundleValidator.sha256Hex(tmp) != pinned.sha256) {
                tmp.delete()
                error("Tokenizer checksum mismatch: ${pinned.relativePath}")
            }
            if (target.exists()) target.delete()
            check(tmp.renameTo(target)) { "Could not store ${target.name}" }
        }
    }
}

const val QNN_BACKEND_NAME = "SNAPDRAGON_NPU"

data class QnnGenerationRequest(
    val modelDir: File,
    val modelName: String,
    val options: QnnSdOptions,
    val outputFile: File,
    val easyMode: Boolean = false
)

/** Service launch config for an NPU run; [OnnxImageGenConfig.qnnSampler] selects the NPU branch. */
fun QnnGenerationRequest.toOnnxConfig(): OnnxImageGenConfig = OnnxImageGenConfig(
    modelPath = modelDir.absolutePath,
    modelName = modelName,
    mode = OnnxImageGenMode.TXT2IMG,
    prompt = options.prompt,
    negativePrompt = options.negativePrompt,
    width = QnnSdOptions.SIZE,
    height = QnnSdOptions.SIZE,
    steps = options.steps,
    cfgScale = options.cfgScale,
    seed = options.seed,
    outputPath = outputFile.absolutePath,
    easyMode = easyMode,
    qnnSampler = options.sampler.name
)

fun OnnxImageGenConfig.toQnnRequest(): QnnGenerationRequest = QnnGenerationRequest(
    modelDir = File(modelPath),
    modelName = modelName,
    options = QnnSdOptions(
        prompt = prompt,
        negativePrompt = negativePrompt,
        steps = steps,
        cfgScale = cfgScale,
        seed = seed,
        sampler = QnnSampler.entries.firstOrNull { it.name == qnnSampler } ?: QnnSampler.DPMPP_2M
    ),
    outputFile = File(outputPath),
    easyMode = easyMode
)

/**
 * Runs one NPU generation. Called by `OnnxImageGenerationService`, which owns the foreground
 * notification, cancellation (killing the child process), metadata and shared export.
 */
object QnnImageGeneration {
    /** Returns the seed used. Failures are thrown as [IllegalStateException] with a localized message. */
    suspend fun generate(
        context: Context,
        request: QnnGenerationRequest,
        onProgress: (Float, String) -> Unit
    ): Long {
        try {
            return execute(context.applicationContext, request, onProgress)
        } catch (e: QnnRunException) {
            request.outputFile.delete()
            if (e.failure == QnnFailure.RUNTIME_LOAD) {
                DeviceAcceleration.reportRuntimeFailure(
                    AccelerationWorkload.STABLE_DIFFUSION,
                    "QNN HTP: ${e.detail ?: "runtime load failed"}"
                )
            }
            val cpuModel = QnnCpuRetry.findCpuModelName(context)
            throw IllegalStateException(qnnErrorText(context, e, cpuModel), e)
        } catch (e: CancellationException) {
            request.outputFile.delete()
            throw e
        }
    }

    fun qnnErrorText(context: Context, e: QnnRunException, cpuModelName: String? = null): String {
        val base = context.getString(e.failure.messageRes)
        val text = if (e.detail.isNullOrBlank()) base else "$base (${e.detail})"
        val hint = QnnCpuRetry.hintText(context, e.failure, cpuModelName)
        return if (hint == null) text else "$text $hint"
    }

    private suspend fun execute(
        context: Context,
        request: QnnGenerationRequest,
        onProgress: (Float, String) -> Unit
    ): Long {
        val module = DeviceAcceleration.MODULE_MEDIA_SNAPDRAGON_QNN
        if (!DynamicFeatureManager.isModuleInstalled(context, module)) {
            onProgress(0f, context.getString(R.string.onnx_qnn_status_installing))
            DynamicFeatureManager.installModule(context, module)
            var waited = 0
            while (!DynamicFeatureManager.isModuleInstalled(context, module)) {
                if (waited >= 15 * 60 * 2) throw QnnRunException(QnnFailure.MODULE_MISSING)
                delay(500)
                waited++
            }
        }
        val deviceArch = QnnDeviceArch.current() ?: QnnNativeLibs.DEFAULT_ARCH
        val modelArch = QnnModelInspector.htpArchOf(request.modelDir)
        if (modelArch != null && modelArch != deviceArch) {
            throw QnnRunException(QnnFailure.MODEL_LOAD, "model is built for HTP $modelArch, this phone is $deviceArch")
        }
        val runtimeDir = QnnNativeLibs.findRuntimeDir(QnnNativeLibs.candidateDirs(context), deviceArch)
            ?: throw QnnRunException(QnnFailure.MODULE_MISSING, "libQnnHtp${deviceArch.uppercase()} stub/skel not packaged")
        val validation = QnnBundleValidator.validateModels(request.modelDir)
        if (!validation.isValid) throw QnnRunException(QnnFailure.MODEL_LOAD, validation.missingPaths.joinToString(", "))
        onProgress(0f, context.getString(R.string.onnx_qnn_status_tokenizer))
        try {
            QnnTokenizerFetcher.ensure(request.modelDir)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw QnnRunException(QnnFailure.TOKENIZER, e.message)
        }
        val skelDir = QnnSkelStager.stage(
            File(runtimeDir, QnnNativeLibs.skelName(deviceArch)),
            File(context.filesDir, "qnn/skel")
        )
        request.outputFile.parentFile?.mkdirs()
        val runner = QnnSdRunner(
            QnnRunnerPaths(
                executable = File(runtimeDir, QnnNativeLibs.RUNNER),
                modelDir = request.modelDir,
                tokenizerDir = File(request.modelDir, "tokenizer"),
                runtimeDir = runtimeDir,
                skelDir = skelDir,
                htpArch = deviceArch
            )
        )
        return runner.run(request.options, request.outputFile) { event ->
            if (event is QnnRunnerEvent.Progress) {
                val fraction = QnnRunnerProtocol.overallFraction(event.phase, event.done, event.total)
                val status = when (event.phase) {
                    QnnPhase.ENCODE -> context.getString(R.string.onnx_qnn_status_encoding)
                    QnnPhase.DENOISE -> context.getString(R.string.onnx_qnn_status_denoising, event.done, event.total)
                    QnnPhase.DECODE -> context.getString(R.string.onnx_qnn_status_decoding)
                }
                onProgress(fraction, status)
            }
        }
    }
}
