package com.example.llamadroid.data.easy

import com.example.llamadroid.sd.SdBundleGenerationDefaults
import com.example.llamadroid.service.SamplingMethod
import com.example.llamadroid.service.SdScheduler

/** Model families Easy mode knows fixed image settings for. */
enum class EasyImageKind { SD15_SDCPP, SD15_LCM, SDXS, SDXL_TURBO, FLUX_SCHNELL, ONNX_SD15 }

/**
 * Fixed standard settings for one image model family. [sizes] lists the allowed canvases;
 * the first entry is always the 512x512 default. [sampler] and [scheduler] are null for ONNX,
 * whose pipeline has no sampler selection.
 */
data class EasyImagePreset(
    val kind: EasyImageKind,
    val steps: Int,
    val cfgScale: Float,
    val sampler: SamplingMethod?,
    val scheduler: SdScheduler?,
    val sizes: List<Pair<Int, Int>>,
    val negativePrompt: String? = null,
    /** Strength of the curated LCM-LoRA that Easy adds to the launch (SD15_LCM only). */
    val loraStrength: Float? = null
) {
    val defaultSize: Pair<Int, Int> get() = sizes.first()
}

object EasyImagePresets {
    private const val SD_NEGATIVE =
        "blurry, low quality, deformed, extra fingers, bad anatomy, watermark, text"

    /**
     * ONNX txt2img only requires width and height divisible by 8
     * (OnnxTxt2ImgPipeline.kt:46; grid in OnnxRuntimeSupport.kt:104-114,405). The SD1.5 sizes
     * below are all multiples of 64, so they are valid and stay in the LOW/MEDIUM RAM profile.
     */
    private val sd15Sizes = listOf(512 to 512, 512 to 768, 768 to 512)

    // Steps, CFG and sampler come from the shared bundle defaults; sizes stay Easy's own grid.
    private val sd15 = checkNotNull(SdBundleGenerationDefaults.forFileId("sd15-q4"))
    private val sd15Lcm = checkNotNull(SdBundleGenerationDefaults.forBundle(SdBundleGenerationDefaults.SD15_LCM_BUNDLE_ID))
    private val sdxs = SdBundleGenerationDefaults.sdxs()
    private val sdxlTurbo = checkNotNull(SdBundleGenerationDefaults.forFileId("sdxl-turbo-q4"))
    private val fluxSchnell = checkNotNull(SdBundleGenerationDefaults.forFileId("flux-schnell-q4"))

    val all: List<EasyImagePreset> = listOf(
        EasyImagePreset(
            EasyImageKind.SD15_SDCPP, steps = sd15.steps, cfgScale = sd15.cfg,
            sampler = sd15.sampler, scheduler = SdScheduler.DISCRETE,
            sizes = sd15Sizes, negativePrompt = SD_NEGATIVE
        ),
        // LCM: the bundle's 4 steps / CFG 1 / lcm sampler plus the LoRA; cfg 1 makes a negative prompt moot.
        EasyImagePreset(
            EasyImageKind.SD15_LCM, steps = sd15Lcm.steps, cfgScale = sd15Lcm.cfg,
            sampler = sd15Lcm.sampler, scheduler = SdScheduler.DISCRETE,
            sizes = sd15Sizes, loraStrength = sd15Lcm.loraStrength
        ),
        // SDXS-512: one step, cfg 1, euler, 512 only, no negative prompt.
        EasyImagePreset(
            EasyImageKind.SDXS, steps = sdxs.steps, cfgScale = sdxs.cfg,
            sampler = sdxs.sampler, scheduler = SdScheduler.DISCRETE,
            sizes = listOf(512 to 512)
        ),
        EasyImagePreset(
            EasyImageKind.SDXL_TURBO, steps = sdxlTurbo.steps, cfgScale = sdxlTurbo.cfg,
            sampler = sdxlTurbo.sampler, scheduler = SdScheduler.DISCRETE,
            sizes = listOf(512 to 512, 768 to 768)
        ),
        EasyImagePreset(
            EasyImageKind.FLUX_SCHNELL, steps = fluxSchnell.steps, cfgScale = fluxSchnell.cfg,
            sampler = fluxSchnell.sampler, scheduler = SdScheduler.DISCRETE,
            sizes = listOf(512 to 512, 768 to 768, 1024 to 1024)
        ),
        EasyImagePreset(
            EasyImageKind.ONNX_SD15, steps = 20, cfgScale = 7.5f,
            sampler = null, scheduler = null,
            sizes = sd15Sizes, negativePrompt = SD_NEGATIVE
        )
    )

    fun forKind(kind: EasyImageKind): EasyImagePreset = all.first { it.kind == kind }
}
