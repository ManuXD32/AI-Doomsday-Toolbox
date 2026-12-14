package com.example.llamadroid.service

import com.example.llamadroid.media.VideoProcessingMetadata
import java.io.File

/**
 * Builds the gallery "Media details" sidecar for an interpolation (or interpolate + upscale) output.
 * [upscaleBackend] is the sidecar the upscaler wrote for the same file, used to surface its CPU retry.
 */
internal fun interpolationSidecar(
    operation: String,
    config: VideoInterpolationConfig,
    info: VideoInterpolationInfo?,
    backendUsed: VideoInterpolationBackend?,
    outputFps: Double?,
    outputFrames: Int?,
    startedAtMs: Long,
    width: Int = info?.width ?: 0,
    height: Int = info?.height ?: 0,
    upscaleModel: String? = null,
    upscaleBackend: VideoProcessingMetadata? = null
): VideoProcessingMetadata {
    val rifeCpu = backendUsed == VideoInterpolationBackend.CPU
    val rifeFallback = if (rifeCpu && config.backend == VideoInterpolationBackend.AUTO) "Vulkan failed" else null
    val fallback = listOfNotNull(
        rifeFallback?.let { "RIFE: $it" },
        upscaleBackend?.fallbackReason?.let { "Upscale: $it" }
    ).joinToString("; ").ifBlank { null }
    val backendText = buildString {
        append("RIFE ncnn ").append(if (rifeCpu) "CPU" else "Vulkan")
        upscaleBackend?.backend?.let { append(" + ").append(it) }
    }
    return VideoProcessingMetadata(
        operation = operation,
        width = width,
        height = height,
        fps = outputFps,
        frames = outputFrames,
        durationMs = info?.let { (it.durationSeconds * 1000).toLong() },
        modelName = listOfNotNull(config.modelId, upscaleModel).joinToString(" + "),
        backend = backendText,
        fallbackReason = fallback,
        processingTimeMs = System.currentTimeMillis() - startedAtMs,
        sourceName = File(config.inputPath).name
    )
}
