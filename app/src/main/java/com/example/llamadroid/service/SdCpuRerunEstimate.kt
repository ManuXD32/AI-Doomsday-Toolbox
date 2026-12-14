package com.example.llamadroid.service

import com.example.llamadroid.data.model.GgufSplitFiles
import com.example.llamadroid.sd.SdVideoComponentPaths

/** Rough time class of a whole-job CPU rerun; only used for the "likely hours" copy. */
enum class SdCpuRerunTimeClass { MANY_MINUTES, HOURS }

/**
 * Typed offer attached to a video Error state after an accelerator failure. The whole job is never rerun on the CPU
 * silently; the user decides. [retryConfig] is the exact config to re-run with a one-run CPU engine override.
 */
data class SdCpuRerunOffer(
    val cpuRetryAvailable: Boolean,
    val cpuRetryEstimate: SdCpuRerunEstimate,
    /** Estimate is at most 85% of MemAvailable when the failure happened. */
    val cpuRetryFits: Boolean,
    val availableMiB: Long?,
    val retryConfig: VideoGenerationConfig? = null
)

data class SdCpuRerunEstimate(val peakMiB: Long, val timeClass: SdCpuRerunTimeClass) {
    val peakGiB: Double get() = peakMiB / 1024.0
}

/** Carries the offer from the sampling failure to the service's Error state. */
class SdCpuRerunOfferException(message: String, val offer: SdCpuRerunOffer, cause: Throwable? = null) :
    IllegalStateException(message, cause)

enum class VideoAcceleratorFailureAction { RETHROW, OFFER_CPU_RERUN }

object SdCpuRerunEstimator {
    private const val BYTES_PER_MIB = 1024L * 1024L
    private const val COMPONENT_OVERHEAD = 1.15
    const val TILED_DECODE_FLOOR_MIB = 2500L
    private const val MIB_PER_FRAME_PIXEL = 0.0005
    const val FIT_FRACTION = 0.85
    private const val HOURS_WORK_THRESHOLD = 20.0

    /** peak MiB = sum(component files) x 1.15 + 2500 + 0.0005 x frames x W x H (tiling forced). */
    fun estimatePeakMiB(
        componentBytes: Long,
        frames: Int,
        width: Int,
        height: Int
    ): Long {
        val components = componentBytes.coerceAtLeast(0L).toDouble() / BYTES_PER_MIB * COMPONENT_OVERHEAD
        val decode = MIB_PER_FRAME_PIXEL * frames.coerceAtLeast(1).toDouble() * width.coerceAtLeast(1) * height.coerceAtLeast(1)
        return (components + TILED_DECODE_FLOOR_MIB + decode).toLong()
    }

    fun timeClass(frames: Int, width: Int, height: Int, steps: Int): SdCpuRerunTimeClass {
        val work = frames.coerceAtLeast(1) * (width.toDouble() * height / 1_000_000.0) * steps.coerceAtLeast(1)
        return if (work >= HOURS_WORK_THRESHOLD) SdCpuRerunTimeClass.HOURS else SdCpuRerunTimeClass.MANY_MINUTES
    }

    fun componentPaths(components: SdVideoComponentPaths): List<String> = listOfNotNull(
        components.diffusionModelPath, components.fullModelPath, components.highNoiseDiffusionModelPath,
        components.uncondDiffusionModelPath, components.t5xxlPath, components.llmPath, components.vaePath
    ).filter { it.isNotBlank() }.distinct()

    fun estimate(
        config: VideoGenerationConfig,
        sizeOf: (String) -> Long = GgufSplitFiles::totalBytes
    ): SdCpuRerunEstimate {
        val bytes = componentPaths(config.resolvedVideoComponents()).sumOf(sizeOf)
        return SdCpuRerunEstimate(
            peakMiB = estimatePeakMiB(bytes, config.videoFrames, config.width, config.height),
            timeClass = timeClass(config.videoFrames, config.width, config.height, config.steps)
        )
    }

    /** Unknown free RAM never claims the rerun fits. */
    fun fits(estimate: SdCpuRerunEstimate, availableMiB: Long?): Boolean =
        availableMiB != null && availableMiB > 0L && estimate.peakMiB <= availableMiB * FIT_FRACTION

    fun buildOffer(
        config: VideoGenerationConfig,
        availableMiB: Long?,
        cpuRetryAvailable: Boolean,
        sizeOf: (String) -> Long = GgufSplitFiles::totalBytes
    ): SdCpuRerunOffer {
        val estimate = estimate(config, sizeOf)
        return SdCpuRerunOffer(
            cpuRetryAvailable = cpuRetryAvailable,
            cpuRetryEstimate = estimate,
            cpuRetryFits = fits(estimate, availableMiB),
            availableMiB = availableMiB,
            retryConfig = config
        )
    }

    /**
     * Decision after a whole-job video failure. A user cancel, a failed CPU decode retry (sampling already ran), a lost
     * helper, or a non-accelerator/ineligible failure rethrows; an eligible accelerator failure is offered, never
     * rerun automatically. The decode-only CPU retry stays automatic and happens earlier, inside the sampling run
     * (see [SdDecodeRetry.shouldRetry]).
     */
    fun decide(
        cancelledOrInactive: Boolean,
        decodeRetryAttempted: Boolean,
        helperWatchdogLost: Boolean,
        acceleratorBinary: Boolean,
        cpuRerunEligible: Boolean
    ): VideoAcceleratorFailureAction =
        if (cancelledOrInactive || decodeRetryAttempted || helperWatchdogLost || !acceleratorBinary || !cpuRerunEligible) {
            VideoAcceleratorFailureAction.RETHROW
        } else VideoAcceleratorFailureAction.OFFER_CPU_RERUN
}
