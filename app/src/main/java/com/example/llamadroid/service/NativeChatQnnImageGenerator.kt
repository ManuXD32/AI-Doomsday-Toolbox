package com.example.llamadroid.service

import android.content.Context
import com.example.llamadroid.R
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.data.db.ModelType
import com.example.llamadroid.onnx.OnnxStorage
import com.example.llamadroid.onnx.qnn.QnnDeviceArch
import com.example.llamadroid.onnx.qnn.QnnGenerationRequest
import com.example.llamadroid.onnx.qnn.QnnImageGeneration
import com.example.llamadroid.onnx.qnn.QnnRunnerCapabilities
import com.example.llamadroid.onnx.qnn.QnnSampler
import com.example.llamadroid.onnx.qnn.QnnSdOptions
import com.example.llamadroid.onnx.qnn.isInstalledQnnBundle
import com.example.llamadroid.onnx.qnn.qnnFamily
import com.example.llamadroid.ui.ai.QnnLicensePrefs
import com.example.llamadroid.util.DeviceAcceleration
import com.example.llamadroid.util.DynamicFeatureManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** Which backend the chat ONNX image tool runs on; legacy saved settings decode to [ONNX_RUNTIME]. */
enum class NativeChatOnnxEngine {
    ONNX_RUNTIME,
    QNN
}

/** Maps the chat tool parameters onto the fixed-size (512x512) NPU options: steps 1..50, cfg <= 30. */
internal fun buildChatQnnOptions(
    prompt: String,
    negativePrompt: String,
    params: NativeChatImageToolParams,
    sampler: QnnSampler = QnnSampler.DPMPP_2M
): QnnSdOptions = QnnSdOptions(
    prompt = prompt,
    negativePrompt = negativePrompt.takeIf { it.isNotBlank() } ?: params.negativePrompt,
    steps = params.steps.coerceIn(QnnSdOptions.MIN_STEPS, QnnSdOptions.MAX_STEPS),
    cfgScale = params.cfgScale.coerceIn(NativeChatImageToolParams.MIN_CFG, QnnSdOptions.MAX_CFG),
    seed = params.seed.trim().toLongOrNull() ?: -1L,
    sampler = sampler
)

/** Maps a sampler name (cli or enum style) to the NPU sampler; unknown names use DPM++ 2M. */
internal fun mapChatQnnSampler(name: String?): QnnSampler {
    val key = name?.trim()?.lowercase(Locale.US).orEmpty()
    return QnnSampler.entries.firstOrNull { it.cliValue == key || it.name.lowercase(Locale.US) == key }
        ?: QnnSampler.DPMPP_2M
}

/**
 * Snapdragon NPU variant of the chat image tool. It never shows dialogs and never starts the long
 * feature-module install: missing license or module returns a clear error pointing at Image Generation.
 */
class NativeChatQnnImageGenerator(
    private val context: Context,
    private val database: AppDatabase
) : NativeChatImageGenerator {

    override suspend fun generateImage(
        prompt: String,
        negativePrompt: String,
        config: NativeChatToolConfig
    ): Result<NativeChatGeneratedImage> = withContext(Dispatchers.IO) {
        try {
            if (!QnnDeviceArch.runnerSupported()) return@withContext fail(R.string.native_chat_qnn_unsupported)
            if (!QnnLicensePrefs.isAccepted(context)) return@withContext fail(R.string.native_chat_qnn_license_required)
            if (!DynamicFeatureManager.isModuleInstalled(context, DeviceAcceleration.MODULE_MEDIA_SNAPDRAGON_QNN)) {
                return@withContext fail(R.string.native_chat_qnn_module_missing)
            }
            val models = database.modelDao().getModelsByTypesSync(listOf(ModelType.ONNX_IMAGE_GEN))
                .filter { it.isInstalledQnnBundle() && it.qnnFamily()?.let(QnnRunnerCapabilities::supports) == true }
                .sortedBy { it.filename.lowercase() }
            val params = config.imageParams
            val wanted = params.model?.trim().orEmpty()
            val model = models.firstOrNull { it.filename == wanted || it.path == wanted }
                ?: models.firstOrNull()
                ?: return@withContext fail(R.string.native_chat_qnn_model_missing)
            val options = buildChatQnnOptions(prompt, negativePrompt, params)
            val outputFile = OnnxStorage.buildOutputFile(context, prefix = "native_chat")
            val seed = QnnImageGeneration.generate(
                context,
                QnnGenerationRequest(File(model.path), model.filename, options, outputFile)
            ) { _, status ->
                status.takeIf { it.isNotBlank() }?.let { com.example.llamadroid.util.DebugLog.log("[NativeChatQnn] $it") }
            }
            val path = outputFile.absolutePath
            val alt = prompt.trim().replace(Regex("""[\[\]\n\r]"""), " ").replace(Regex("""\s+"""), " ").take(80)
                .ifBlank { "Generated image" }
            val content = buildString {
                appendLine("tool: generate_image")
                appendLine("status: created")
                appendLine("image_path: $path")
                appendLine("note_markdown: ![$alt]($path)")
                appendLine("model: ${model.filename}")
                appendLine("runtime_resolution: ${QnnSdOptions.SIZE}x${QnnSdOptions.SIZE}")
                appendLine("steps: ${options.steps}")
                appendLine("cfg: ${String.format(Locale.US, "%.1f", options.cfgScale)}")
                appendLine("seed: $seed")
                appendLine("backend: QNN")
            }.trimEnd()
            Result.success(NativeChatGeneratedImage(content = content, imagePath = path))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun fail(res: Int): Result<NativeChatGeneratedImage> =
        Result.failure(IllegalStateException(context.getString(res)))
}
