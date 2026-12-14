package com.example.llamadroid.onnx.qnn

import android.content.Context
import com.example.llamadroid.R
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.data.db.ModelEntity
import com.example.llamadroid.data.db.ModelType
import com.example.llamadroid.onnx.OnnxImageGenConfig
import com.example.llamadroid.onnx.OnnxImageGenMode
import com.example.llamadroid.onnx.OnnxRuntimeBackend
import com.example.llamadroid.onnx.isInstalledOnnxTxt2ImgBundle

/**
 * Decides when an NPU (QNN) failure should point the user to a CPU ONNX model. The NPU runner has no CPU
 * fallback of its own (SD1.5 512x512 only, Hexagon v75 only), so the generation fails and the message
 * names an installed CPU ONNX txt2img model the user can switch to.
 */
object QnnCpuRetry {
    /** Failures caused by the NPU/runtime/model, where a CPU model is a real alternative. */
    fun offersCpuRetry(failure: QnnFailure): Boolean = when (failure) {
        QnnFailure.RUNTIME_LOAD,
        QnnFailure.MODULE_MISSING,
        QnnFailure.MODEL_LOAD,
        QnnFailure.INFERENCE,
        QnnFailure.UNKNOWN -> true
        QnnFailure.BAD_ARGUMENTS,
        QnnFailure.OUTPUT_WRITE,
        QnnFailure.TOKENIZER -> false
    }

    /** True when [error] wraps a [QnnRunException] whose failure kind a CPU rerun can work around. */
    fun isCpuRetryable(error: Throwable): Boolean {
        var cause: Throwable? = error
        var depth = 0
        while (cause != null && depth++ < 5) {
            if (cause is QnnRunException) return offersCpuRetry(cause.failure)
            cause = cause.cause
        }
        return false
    }

    fun firstCpuModel(models: List<ModelEntity>): ModelEntity? =
        models.firstOrNull { it.isInstalledOnnxTxt2ImgBundle() }

    // QNN catalog entries use a qnn_* pipeline family, so isInstalledOnnxTxt2ImgBundle already excludes them.

    suspend fun findCpuModelName(context: Context): String? = runCatching {
        val dao = AppDatabase.getDatabase(context.applicationContext).modelDao()
        firstCpuModel(dao.getModelsByTypesSync(listOf(ModelType.ONNX_IMAGE_GEN)))?.filename
    }.getOrNull()

    fun hintText(context: Context, failure: QnnFailure, cpuModelName: String?): String? =
        if (cpuModelName != null && offersCpuRetry(failure)) {
            context.getString(R.string.onnx_qnn_cpu_retry_hint_named, cpuModelName)
        } else null

    /**
     * The same request as the failed NPU run, rerun on the ONNX CPU path (SD1.5 512x512, same prompt, steps,
     * guidance and seed). The NPU sampler is dropped because the CPU pipeline picks its own scheduler.
     */
    fun cpuRetryConfig(
        modelPath: String,
        modelName: String,
        options: QnnSdOptions,
        outputPath: String,
        easyMode: Boolean = false
    ): OnnxImageGenConfig = OnnxImageGenConfig(
        modelPath = modelPath,
        modelName = modelName,
        mode = OnnxImageGenMode.TXT2IMG,
        prompt = options.prompt,
        negativePrompt = options.negativePrompt,
        width = QnnSdOptions.SIZE,
        height = QnnSdOptions.SIZE,
        steps = options.steps,
        cfgScale = options.cfgScale,
        seed = options.seed,
        backend = OnnxRuntimeBackend.CPU,
        outputPath = outputPath,
        easyMode = easyMode,
        qnnSampler = null
    )
}
