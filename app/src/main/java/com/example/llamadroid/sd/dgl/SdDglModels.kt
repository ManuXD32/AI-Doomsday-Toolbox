package com.example.llamadroid.sd.dgl

import java.util.Locale

/** Why a request cannot be expressed as a DGL script. Callers map these to localized messages. */
enum class SdDglUnsupportedReason {
    PHOTOMAKER_V1,
    PHOTOMAKER_EMBEDDING_REQUIRED,
    PHOTOMAKER_ID_IMAGES_REQUIRED,
    ADETAILER_ADVANCED_ARGS,
    FAMILY_FEATURE,
    VIDEO_WORKFLOW,
    REF_IMAGE_OPTIONS,
    MISSING_INPUT,
    FEATURE_COMBINATION
}

class SdDglUnsupportedException(
    val reason: SdDglUnsupportedReason,
    val detail: String = ""
) : IllegalStateException("Unsupported DGL request: $reason${if (detail.isNotBlank()) " ($detail)" else ""}")

/** The component a loader belongs to; backend/params_backend/split_mode strings are assigned per module. */
enum class SdDglModule(internal val keys: Set<String>) {
    DIFFUSION(setOf("diffusion", "unet", "dit")),
    TEXT_ENCODER(setOf("te", "clip", "text_encoder")),
    VAE(setOf("vae", "tae")),
    CLIP_VISION(setOf("clip_vision")),
    PHOTOMAKER(setOf("photomaker")),
    DETECTOR(setOf("detector")),
    /** IP-Adapter, motion modules and other loaders without their own assignment key. */
    OTHER(emptySet());

    internal val takesRuntimeOptions: Boolean
        get() = this == DIFFUSION || this == TEXT_ENCODER || this == VAE
}

/**
 * Loader placement and acceleration. The three `*Spec` strings use the same grammar as the former CLI
 * flags (`cpu`, `vulkan0`, `te=cpu,diffusion=vulkan0,vae=cpu`, `cuda0&cuda1`), so the app's existing
 * settings and [com.example.llamadroid.service.SdDistributedRuntimeConfig] values pass through unchanged.
 */
data class SdDglPlacement(
    val backendSpec: String = "",
    val paramsBackendSpec: String = "",
    val splitModeSpec: String = "",
    /** When false no flash/conv-direct loader options are emitted (runtime default `auto`). */
    val explicitAcceleration: Boolean = false,
    val diffusionFlashAttn: Boolean = false,
    val diffusionConvDirect: Boolean = false,
    val vaeConvDirect: Boolean = false,
    /** `--type` (loader `wtype`) and `--tensor-type-rules` for the diffusion, text-encoder and VAE loaders. */
    val weightType: String = "",
    val tensorTypeRules: String = ""
) {
    internal fun backendFor(module: SdDglModule): String = resolveSpec(backendSpec, module)
    internal fun paramsBackendFor(module: SdDglModule): String = resolveSpec(paramsBackendSpec, module)
    internal fun splitModeFor(module: SdDglModule): String = resolveSpec(splitModeSpec, module)

    /** Loader options (with leading ", ") for [module]; empty when nothing is configured. */
    internal fun loaderOptions(module: SdDglModule, backendOnly: Boolean = false): String = buildString {
        backendFor(module).takeIf { it.isNotEmpty() }?.let { append(", backend = ").append(dglString(it)) }
        paramsBackendFor(module).takeIf { it.isNotEmpty() }?.let { append(", params_backend = ").append(dglString(it)) }
        if (backendOnly) return@buildString
        if (module.takesRuntimeOptions) {
            weightType.trim().takeIf { it.isNotEmpty() }?.let { append(", wtype = ").append(dglString(it)) }
            tensorTypeRules.trim().takeIf { it.isNotEmpty() }?.let { append(", tensor_type_rules = ").append(dglString(it)) }
        }
        splitModeFor(module).takeIf { it.isNotEmpty() && module.takesRuntimeOptions }?.let {
            append(", split_mode = ").append(dglString(it))
        }
        if (explicitAcceleration && module.takesRuntimeOptions) {
            val flash = module == SdDglModule.DIFFUSION && diffusionFlashAttn
            val conv = when (module) {
                SdDglModule.DIFFUSION -> diffusionConvDirect
                SdDglModule.VAE -> vaeConvDirect
                else -> false
            }
            append(", flash_attn_mode = ").append(dglString(if (flash) "on" else "off"))
            append(", conv_direct_mode = ").append(dglString(if (conv) "on" else "off"))
        }
    }

    private fun resolveSpec(spec: String, module: SdDglModule): String {
        val trimmed = spec.trim()
        if (trimmed.isEmpty()) return ""
        if (!trimmed.contains('=')) return trimmed
        if (module.keys.isEmpty()) return ""
        return trimmed.split(',')
            .map { it.trim() }
            .firstNotNullOfOrNull { entry ->
                val name = entry.substringBefore('=').trim().lowercase(Locale.ROOT)
                if (name in module.keys) entry.substringAfter('=').trim().takeIf { it.isNotEmpty() } else null
            }
            .orEmpty()
    }
}

/** Sampler settings shared by every script. [seed] must be resolved (non-negative) by the caller. */
data class SdDglSampling(
    val seed: Long,
    val steps: Int,
    val cfgScale: Double,
    val method: String,
    val scheduler: String,
    val rngType: String = "cuda",
    val flowShift: Double? = null,
    val eta: Double? = null
) {
    init {
        require(seed >= 0) { "DGL seed must be resolved before building a script" }
        require(steps >= 1) { "steps must be positive" }
    }
}

data class SdDglLora(val path: String, val strength: Double = 1.0, val mode: String? = null)

/**
 * Skip-layer guidance. [startFraction]/[endFraction] are step fractions of the sigma schedule (the former
 * `--skip-layer-start/--skip-layer-end` defaults 0.01 and 0.2).
 */
data class SdDglSlg(
    val scale: Double,
    val layers: List<Int>,
    val startFraction: Double = 0.01,
    val endFraction: Double = 0.2
) {
    init {
        require(layers.isNotEmpty()) { "SLG needs at least one skipped layer" }
    }
}

/** VAE tiling in image pixels (the app stores latent units; convert with x8 before building). */
data class SdDglVaeTiling(
    val tileWidth: Int = 0,
    val tileHeight: Int = 0,
    val overlap: Double = 0.5,
    val temporal: Boolean = false,
    val extraArgs: String = ""
)

/** Video sampler extras shared by the Wan and AnimateDiff scripts. */
data class SdDglVideoExtras(
    val customSigmas: List<Double> = emptyList(),
    val cache: SdDglCache? = null,
    val circularX: Boolean = false,
    val circularY: Boolean = false,
    /** `--extra-sample-args`: passed as `sample(extra_args = ...)`. */
    val extraSampleArgs: String = ""
)

/** Checkpoint-style component files (SD1.5/SDXL). Unset roles come from [weights]. */
data class SdDglCheckpointFiles(
    val weights: String,
    val vae: String? = null,
    val clipL: String? = null,
    val clipG: String? = null,
    val t5xxl: String? = null,
    /** Tiny autoencoder (`--tae`/`--taesd`); replaces the VAE loader when set. */
    val tae: String? = null
)

/** `sample(cache = cache(...))` settings: DGL names, already translated from `--cache-mode/--cache-option`. */
data class SdDglCache(val mode: String, val options: Map<String, String> = emptyMap(), val scmMask: String = "")

data class SdDglInitImage(val path: String, val strength: Double)

data class SdDglControl(val modelPath: String, val imagePath: String, val strength: Double)

/** Optional extras shared by the SD1.5/SDXL/SD3 image pipeline (img2img, inpaint, ControlNet, sigmas, embeddings). */
data class SdDglImageExtras(
    val init: SdDglInitImage? = null,
    /** Inpaint mask; needs [init]. White (non-zero) pixels are repainted. */
    val maskPath: String? = null,
    val control: SdDglControl? = null,
    val customSigmas: List<Double> = emptyList(),
    /** Textual-inversion files; each becomes an `<embedding:path>` marker at the start of the prompt. */
    val embeddingPaths: List<String> = emptyList(),
    val cache: SdDglCache? = null
)

/** Fields common to the SD1.5/SDXL image scripts. */
data class SdDglImageBase(
    val files: SdDglCheckpointFiles,
    val prompt: String,
    val negativePrompt: String,
    val width: Int,
    val height: Int,
    val sampling: SdDglSampling,
    val outputPath: String,
    val loras: List<SdDglLora> = emptyList(),
    val placement: SdDglPlacement = SdDglPlacement(),
    val vaeTiling: SdDglVaeTiling? = null,
    /** SDXL VAEs need `0.03125` for stable half-precision convolutions. */
    val vaeConvScale: Double? = null,
    val slg: SdDglSlg? = null,
    /** DGL model family id forced on every loader (`sd3`); null lets the runtime detect SD1.5/SDXL. */
    val family: String? = null,
    val extras: SdDglImageExtras = SdDglImageExtras(),
    /** SDXL with an empty negative prompt uses the zeroed negative conditioning (native behaviour). */
    val sdxl: Boolean = false
)

enum class SdDglIpAdapterVariant(val family: String, val pooled: Boolean) {
    SD15("sd1", true),
    SD15_PLUS("sd1", false),
    SDXL("sdxl", true)
}

data class SdDglIpAdapterRequest(
    val base: SdDglImageBase,
    val variant: SdDglIpAdapterVariant,
    val adapterPath: String,
    val clipVisionPath: String,
    val imagePath: String,
    val strength: Double = 1.0
)

enum class SdDglPhotoMakerVersion { V1, V2 }

data class SdDglPhotoMakerRequest(
    val base: SdDglImageBase,
    val version: SdDglPhotoMakerVersion,
    val photoMakerPath: String,
    val idImagesDir: String,
    /** Precomputed InsightFace `.npy` identity embedding; required for V2. */
    val idEmbeddingPath: String?,
    /** Percent of steps rendered with the plain (non-identity) prompt before switching. */
    val styleStrengthPercent: Double = 20.0
)

data class SdDglADetailerSettings(
    val detectorPath: String,
    val detailPrompt: String,
    val detailNegativePrompt: String,
    val confidence: Double,
    /** `mask_k_largest`: keep only the K largest/most confident boxes; 0 keeps all. */
    val topK: Int,
    /** Detector cap after NMS (`max_detections`). */
    val maxDetections: Int = 100,
    val inputSize: Int? = null,
    val nms: Double? = null,
    val minAreaRatio: Double = 0.0,
    val maxAreaRatio: Double = 1.0,
    val sortBy: String = "none",
    /** Positive dilates, negative erodes (pixels). */
    val dilateErode: Int = 4,
    val xOffset: Int = 0,
    /** Positive moves the mask up (WebUI convention). */
    val yOffset: Int = 0,
    val mergeMasks: Boolean = false,
    val invertMask: Boolean = false,
    val padding: Int,
    val maskBlur: Int,
    val strength: Double,
    val inpaintWidth: Int,
    val inpaintHeight: Int,
    val steps: Int,
    val cfgScale: Double,
    val method: String,
    val scheduler: String
)

/** ADetailer over a freshly generated image ([inputImagePath] null) or an existing file. */
data class SdDglADetailerRequest(
    val base: SdDglImageBase,
    val settings: SdDglADetailerSettings,
    val inputImagePath: String? = null,
    /** Resize an existing input to this size before detection; null keeps its resolution. */
    val resizeInputTo: Pair<Int, Int>? = null,
    val detailLoras: List<SdDglLora> = emptyList()
)

/** SLG on a single-model image pipeline (SD1.5/SDXL checkpoints). */
data class SdDglSlgImageRequest(val base: SdDglImageBase, val slg: SdDglSlg)

/** Qwen-Image-Edit style reference editing with explicit reference options. */
/** Reference-edit program families; they differ in text loaders, resize factor and guidance. */
enum class SdDglRefStyle(val resizeFactor: Int, val usesCfg: Boolean) {
    QWEN(32, true),
    FLUX_KONTEXT(16, false),
    FLUX2(16, false)
}

data class SdDglRefImageEditRequest(
    val modelPath: String,
    val textEncoderPath: String,
    val visionPath: String?,
    val vaePath: String,
    val family: String = "qwen_image",
    val style: SdDglRefStyle = SdDglRefStyle.QWEN,
    /** Extra text-encoder files (Flux Kontext: CLIP-L and T5-XXL). */
    val clipLPath: String? = null,
    val t5xxlPath: String? = null,
    val referenceImages: List<String>,
    val prompt: String,
    val negativePrompt: String,
    val width: Int?,
    val height: Int?,
    val sampling: SdDglSampling,
    val outputPath: String,
    val refIndexMode: String = "increase",
    val forceRefTimestepZero: Boolean = false,
    /** False disables the area-fit resize of reference pixels before VAE encoding. */
    val resizeBeforeVae: Boolean = true,
    /** `key=value` list passed to every loader, e.g. `qwen_image_zero_cond_t=true`. */
    val modelArgs: String = "",
    val placement: SdDglPlacement = SdDglPlacement(),
    val loras: List<SdDglLora> = emptyList()
)

data class SdDglAnimateDiffRequest(
    val files: SdDglCheckpointFiles,
    val motionModulePath: String,
    val prompt: String,
    val negativePrompt: String,
    val width: Int,
    val height: Int,
    val frames: Int,
    val fps: Int,
    val sampling: SdDglSampling,
    val outputPath: String,
    /** Non-null selects img2vid; the image is resized to [width]x[height] and noised by [strength]. */
    val initImagePath: String? = null,
    val strength: Double = 0.75,
    /** Domain adapter and other LoRAs applied to the base UNet before the motion module. */
    val loras: List<SdDglLora> = emptyList(),
    val ipAdapter: SdDglAnimateDiffIpAdapter? = null,
    val slg: SdDglSlg? = null,
    val vaeTiling: SdDglVaeTiling? = null,
    val extras: SdDglVideoExtras = SdDglVideoExtras(),
    val placement: SdDglPlacement = SdDglPlacement()
)

data class SdDglAnimateDiffIpAdapter(
    val adapterPath: String,
    val clipVisionPath: String,
    val imagePath: String,
    val strength: Double,
    val plus: Boolean = false
)

/** Settings for one pass of a (possibly split) Wan sampler. */
data class SdDglWanPass(
    val cfgScale: Double,
    val method: String,
    val eta: Double? = null,
    val slg: SdDglSlg? = null,
    val guidance: Double? = null
)

data class SdDglWanRequest(
    val modelPath: String,
    /** Wan2.2 A14B high-noise expert; null selects a single-model run. */
    val highNoiseModelPath: String?,
    val textEncoderPath: String,
    val vaePath: String,
    val prompt: String,
    val negativePrompt: String,
    val width: Int,
    val height: Int,
    val frames: Int,
    val fps: Int,
    val sampling: SdDglSampling,
    val outputPath: String,
    val lowPass: SdDglWanPass,
    /** Per-pass overrides for the high-noise expert; null inherits [lowPass]. */
    val highPass: SdDglWanPass? = null,
    val highNoiseSteps: Int? = null,
    val moeBoundary: Double? = null,
    val firstFramePath: String? = null,
    val lastFramePath: String? = null,
    /** Wan 2.1 I2V CLIP vision tower (single-model image workflow). */
    val visionPath: String? = null,
    /** Wan 2.2 TI2V-5B: first frame frozen into the latent instead of a concat condition. */
    val ti2v: Boolean = false,
    val loras: List<SdDglLora> = emptyList(),
    val highNoiseLoras: List<SdDglLora> = emptyList(),
    val vaeTiling: SdDglVaeTiling? = null,
    val extras: SdDglVideoExtras = SdDglVideoExtras(),
    val placement: SdDglPlacement = SdDglPlacement()
)
