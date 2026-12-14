package com.example.llamadroid.sd.dgl

import com.example.llamadroid.sd.SdComponentRole
import com.example.llamadroid.sd.SdImageInputMode
import com.example.llamadroid.sd.SdLoraSpec
import com.example.llamadroid.sd.SdMainLayout
import com.example.llamadroid.sd.SdModelFamily
import com.example.llamadroid.sd.SdResolvedPipeline
import com.example.llamadroid.sd.activeInOrder
import com.example.llamadroid.sd.resolveSdFamilySpec
import com.example.llamadroid.sd.validateSdLoras
import com.example.llamadroid.service.SDConfig
import com.example.llamadroid.service.SDMode
import com.example.llamadroid.service.SdADetailerConfig
import com.example.llamadroid.service.SdBinaryCapabilities
import com.example.llamadroid.service.parseSdADetailerAdvancedArgs
import com.example.llamadroid.service.resolvedLoras
import com.example.llamadroid.service.sanitizeSdSigmas
import com.example.llamadroid.service.sdEffectiveScheduler
import com.example.llamadroid.service.validateSdADetailerConfig
import com.example.llamadroid.service.validateSdIpAdapterConfig
import java.io.File
import java.util.Locale
import kotlin.random.Random

/** Thrown by the native-only argument builders when the request needs a DGL script (use the launch planner). */
class SdDglRequiredException(val feature: SdDglFeature) :
    IllegalStateException("The request uses $feature, which runs as a DGL script; build it with planSdLaunch")

private fun SDConfig.hasSlg(): Boolean = slgScale != null || skipLayers.isNotBlank()

private fun SDConfig.hasRefImageOptions(): Boolean =
    refIndexMode != null || forceRefTimestepZero || !resizeRefBeforeVae

/** The DGL feature this image request needs, or null when plain native `img_gen` is enough. */
fun sdImageDglFeature(config: SDConfig, pipeline: SdResolvedPipeline?): SdDglFeature? {
    if (config.mode == SDMode.UPSCALE) return null
    val features = buildList {
        if (config.ipAdapter != null) add(SdDglFeature.IP_ADAPTER)
        if (!config.photoMakerPath.isNullOrBlank() || pipeline?.pathForRole(SdComponentRole.PHOTOMAKER) != null) {
            add(SdDglFeature.PHOTOMAKER)
        }
        if (config.mode == SDMode.ADETAILER || config.adetailer != null) add(SdDglFeature.ADETAILER)
        if (config.hasSlg()) add(SdDglFeature.SLG)
        if (config.hasRefImageOptions()) add(SdDglFeature.REF_IMAGE)
    }
    if (features.size > 1) {
        throw SdDglUnsupportedException(SdDglUnsupportedReason.FEATURE_COMBINATION, features.joinToString("+"))
    }
    return features.firstOrNull()
}

/**
 * Pure family gate for the image DGL features: null when [feature] can run on this family, variant
 * and layout, otherwise the "feature not available" detail. REF_IMAGE is not gated here.
 */
fun sdDglFeatureFamilyBlock(
    feature: SdDglFeature,
    family: SdModelFamily?,
    variant: String?,
    mainLayout: SdMainLayout?
): String? {
    if (feature == SdDglFeature.REF_IMAGE) return null
    if (family == null) return "unknown family"
    val checkpoint = family == SdModelFamily.CHECKPOINT && (variant == "sd1" || variant == "sdxl")
    val supported = checkpoint || (family == SdModelFamily.SD3 && feature == SdDglFeature.SLG)
    val photoMakerOk = feature != SdDglFeature.PHOTOMAKER || variant == "sdxl"
    if (!supported || !photoMakerOk || mainLayout != SdMainLayout.FULL_MODEL) {
        return "$feature on ${family.storedValue}${variant?.let { "/$it" }.orEmpty()}"
    }
    return null
}

fun sdDglFeatureFamilyBlock(feature: SdDglFeature, pipeline: SdResolvedPipeline): String? =
    sdDglFeatureFamilyBlock(feature, pipeline.family, pipeline.variant, pipeline.mainLayout)

/** Build the DGL job for an image request that [sdImageDglFeature] flagged. */
fun buildSdImageDglJob(
    config: SDConfig,
    pipeline: SdResolvedPipeline,
    binaryCapabilities: SdBinaryCapabilities?,
    feature: SdDglFeature,
    seedProvider: () -> Long = ::randomSdDglSeed
): SdDglJob {
    requireSdDglMode(binaryCapabilities)
    val family = pipeline.family ?: throw SdDglUnsupportedException(SdDglUnsupportedReason.FAMILY_FEATURE, "unknown family")
    val spec = pipeline.spec ?: resolveSdFamilySpec(family, pipeline.variant)
    val seed = resolveSdSeed(config.seed, seedProvider)
    val placement = sdDglPlacement(
        runtimeBackendMode = config.sdRuntimeBackendMode,
        paramsBackendSpec = config.sdParamsBackendSpec,
        paramsBackendMode = config.sdParamsBackendMode,
        distributed = config.distributedRuntime,
        binaryCapabilities = binaryCapabilities,
        diffusionFlashAttn = config.diffusionFa && spec.supportsDiffusionFa,
        diffusionConvDirect = config.diffusionConvDirect,
        vaeConvDirect = config.vaeConvDirect && spec.supportsVaeConvDirect,
        weightType = config.quantizationType,
        tensorTypeRules = config.tensorTypeRules
    )
    val sampling = SdDglSampling(
        seed = seed,
        steps = config.steps,
        cfgScale = config.cfgScale.asDecimal(),
        method = config.samplingMethod.cliName,
        scheduler = sdEffectiveScheduler(config.steps, config.scheduler)?.cliName ?: "discrete",
        flowShift = config.flowShift?.takeIf { spec.supportsFlowShift }?.asDecimal()
    )
    val contextArgs = sdDglContextArgs(
        config.threads, config.mmap && spec.supportsMmap, config.distributedRuntime,
        config.maxVramCpuGiB, config.customFlags, binaryCapabilities
    )
    val loras = config.resolvedLoras().also { validateSdLoras(it) }.activeInOrder().toDglLoras(config.loraApplyMode?.cliName)

    if (feature == SdDglFeature.REF_IMAGE) {
        val request = refImageRequest(config, pipeline, sampling, placement, loras)
        return SdDglJob(feature, SdDglScriptBuilder.refImageEdit(request), contextArgs, 1, config.outputPath)
    }

    val variant = pipeline.variant
    val sd3 = family == SdModelFamily.SD3
    sdDglFeatureFamilyBlock(feature, pipeline)?.let {
        throw SdDglUnsupportedException(SdDglUnsupportedReason.FAMILY_FEATURE, it)
    }
    val base = SdDglImageBase(
        files = SdDglCheckpointFiles(
            weights = pipeline.mainModelPath,
            vae = pipeline.pathForRole(SdComponentRole.VAE),
            clipL = pipeline.pathForRole(SdComponentRole.CLIP_L),
            clipG = pipeline.pathForRole(SdComponentRole.CLIP_G),
            t5xxl = pipeline.pathForRole(SdComponentRole.T5XXL).takeIf { sd3 },
            tae = pipeline.pathForRole(SdComponentRole.TAE)
        ),
        prompt = config.prompt,
        negativePrompt = config.negativePrompt,
        width = config.width,
        height = config.height,
        sampling = sampling,
        outputPath = config.outputPath,
        loras = loras,
        placement = placement,
        vaeTiling = if (config.vaeTiling) config.vaeTilingForDgl() else null,
        vaeConvScale = if (variant == "sdxl") 0.03125 else null,
        slg = if (feature == SdDglFeature.SLG) config.slgForDgl() else null,
        family = if (sd3) "sd3" else null,
        extras = imageExtras(config, feature),
        sdxl = variant == "sdxl"
    )
    return when (feature) {
        SdDglFeature.IP_ADAPTER -> {
            val adapter = validateSdIpAdapterConfig(config.ipAdapter, supportsIpAdapter = spec.supportsIpAdapter)
                ?: error("IP-Adapter validation returned no configuration")
            val adapterVariant = when {
                variant == "sdxl" -> SdDglIpAdapterVariant.SDXL
                File(adapter.adapterPath).name.contains("plus", ignoreCase = true) -> SdDglIpAdapterVariant.SD15_PLUS
                else -> SdDglIpAdapterVariant.SD15
            }
            val script = SdDglScriptBuilder.ipAdapter(
                SdDglIpAdapterRequest(
                    base = base,
                    variant = adapterVariant,
                    adapterPath = adapter.adapterPath,
                    clipVisionPath = adapter.clipVisionPath,
                    imagePath = adapter.imagePath,
                    strength = adapter.strength.asDecimal()
                )
            )
            SdDglJob(feature, script, contextArgs, 1, config.outputPath)
        }
        SdDglFeature.PHOTOMAKER -> {
            val path = config.photoMakerPath ?: pipeline.pathForRole(SdComponentRole.PHOTOMAKER).orEmpty()
            val version = if (sdPhotoMakerFileIsV1(path)) SdDglPhotoMakerVersion.V1 else SdDglPhotoMakerVersion.V2
            if (variant != "sdxl") {
                throw SdDglUnsupportedException(SdDglUnsupportedReason.FAMILY_FEATURE, "PhotoMaker needs an SDXL checkpoint")
            }
            val script = SdDglScriptBuilder.photoMaker(
                SdDglPhotoMakerRequest(
                    base = base,
                    version = version,
                    photoMakerPath = path,
                    idImagesDir = config.photoMakerIdImagesDir.orEmpty(),
                    idEmbeddingPath = config.photoMakerIdEmbeddingPath,
                    styleStrengthPercent = config.photoMakerStyleStrength.asDecimal()
                )
            )
            SdDglJob(feature, script, contextArgs, 1, config.outputPath)
        }
        SdDglFeature.SLG -> SdDglJob(
            feature,
            SdDglScriptBuilder.slgImage(SdDglSlgImageRequest(base, requireNotNull(base.slg))),
            contextArgs, 1, config.outputPath
        )
        SdDglFeature.ADETAILER -> buildADetailerJob(config, base, contextArgs)
        else -> throw IllegalStateException("Unexpected image DGL feature $feature")
    }
}

private fun buildADetailerJob(config: SDConfig, base: SdDglImageBase, contextArgs: List<String>): SdDglJob {
    val raw = config.adetailer ?: throw SdDglUnsupportedException(SdDglUnsupportedReason.MISSING_INPUT, "ADetailer detector")
    val adMode = config.mode == SDMode.ADETAILER
    val configured: SdADetailerConfig = if (adMode) {
        raw.copy(inpaintWidth = raw.inpaintWidth ?: config.width, inpaintHeight = raw.inpaintHeight ?: config.height)
    } else {
        raw
    }
    val ad = validateSdADetailerConfig(configured)
    val advanced = parseSdADetailerAdvancedArgs(ad.advancedArgs)
    fun bad(key: String): Nothing = throw SdDglUnsupportedException(SdDglUnsupportedReason.ADETAILER_ADVANCED_ARGS, key)
    fun int(key: String) = advanced[key]?.let { it.toIntOrNull() ?: bad(key) }
    fun dbl(key: String) = advanced[key]?.let { it.toDoubleOrNull()?.takeIf(Double::isFinite) ?: bad(key) }
    fun flag(key: String) = advanced[key]?.let {
        when (it.lowercase(Locale.US)) {
            "true", "1" -> true
            "false", "0" -> false
            else -> bad(key)
        }
    }
    val mode = advanced["mask_mode"]?.lowercase(Locale.US)?.also {
        if (it !in setOf("none", "merge", "merge_invert")) bad("mask_mode")
    }
    val sortBy = advanced["sort_by"]?.lowercase(Locale.US)?.also {
        if (it !in setOf("none", "left_to_right", "center_to_edge", "area")) bad("sort_by")
    } ?: "none"
    val inputImage = if (adMode) config.initImage else null
    val settings = SdDglADetailerSettings(
        detectorPath = ad.modelPath,
        detailPrompt = ad.prompt,
        detailNegativePrompt = ad.negativePrompt,
        confidence = ad.confidence.asDecimal(),
        topK = int("mask_k_largest") ?: 0,
        maxDetections = ad.maxDetections,
        inputSize = int("input_size"),
        nms = dbl("nms") ?: dbl("nms_threshold"),
        minAreaRatio = dbl("mask_min_ratio") ?: 0.0,
        maxAreaRatio = dbl("mask_max_ratio") ?: 1.0,
        sortBy = sortBy,
        dilateErode = int("dilate_erode") ?: 4,
        xOffset = int("x_offset") ?: 0,
        yOffset = int("y_offset") ?: 0,
        mergeMasks = flag("merge_masks") ?: (mode == "merge" || mode == "merge_invert"),
        invertMask = flag("invert_mask") ?: (mode == "merge_invert"),
        padding = ad.padding,
        maskBlur = ad.maskBlur,
        strength = ad.denoisingStrength.asDecimal(),
        inpaintWidth = ad.inpaintWidth ?: config.width,
        inpaintHeight = ad.inpaintHeight ?: config.height,
        steps = ad.detailSteps ?: config.steps,
        cfgScale = (ad.detailCfgScale ?: config.cfgScale).asDecimal(),
        method = advanced["sample_method"] ?: config.samplingMethod.cliName,
        scheduler = advanced["scheduler"] ?: sdEffectiveScheduler(ad.detailSteps ?: config.steps, config.scheduler)?.cliName ?: "discrete"
    )
    val request = SdDglADetailerRequest(
        base = base,
        settings = settings,
        inputImagePath = inputImage,
        resizeInputTo = if (inputImage != null && config.adetailerResizeInput) config.width to config.height else null,
        detailLoras = ad.loras.also { validateSdLoras(it) }.activeInOrder().toDglLoras(config.loraApplyMode?.cliName)
    )
    return SdDglJob(SdDglFeature.ADETAILER, SdDglScriptBuilder.adetailer(request), contextArgs, 1, config.outputPath)
}

private fun refImageRequest(
    config: SDConfig,
    pipeline: SdResolvedPipeline,
    sampling: SdDglSampling,
    placement: SdDglPlacement,
    loras: List<SdDglLora>
): SdDglRefImageEditRequest {
    val family = pipeline.family
    val spec = pipeline.spec ?: resolveSdFamilySpec(family ?: SdModelFamily.CHECKPOINT, pipeline.variant)
    val style = when (family) {
        SdModelFamily.QWEN_IMAGE_EDIT, SdModelFamily.QWEN_IMAGE -> SdDglRefStyle.QWEN
        SdModelFamily.FLUX_KONTEXT -> SdDglRefStyle.FLUX_KONTEXT
        SdModelFamily.FLUX_2 -> SdDglRefStyle.FLUX2
        else -> null
    }
    if (style == null || spec.img2imgInputMode != SdImageInputMode.REFERENCE_IMAGE ||
        pipeline.mainLayout != SdMainLayout.STANDALONE_DIFFUSION
    ) {
        throw SdDglUnsupportedException(SdDglUnsupportedReason.REF_IMAGE_OPTIONS, family?.storedValue.orEmpty())
    }
    fun need(role: SdComponentRole, label: String) = pipeline.pathForRole(role)
        ?: throw SdDglUnsupportedException(SdDglUnsupportedReason.MISSING_INPUT, label)
    val references = config.referenceImages.ifEmpty { listOfNotNull(config.initImage) }
    val clipL = if (style == SdDglRefStyle.FLUX_KONTEXT) need(SdComponentRole.CLIP_L, "CLIP-L") else null
    return SdDglRefImageEditRequest(
        modelPath = pipeline.mainModelPath,
        textEncoderPath = clipL ?: need(SdComponentRole.LLM, "text encoder"),
        visionPath = pipeline.pathForRole(SdComponentRole.LLM_VISION).takeIf { style == SdDglRefStyle.QWEN },
        vaePath = need(SdComponentRole.VAE, "VAE"),
        family = when (style) {
            SdDglRefStyle.QWEN -> "qwen_image"
            SdDglRefStyle.FLUX_KONTEXT -> "flux"
            SdDglRefStyle.FLUX2 -> "flux2"
        },
        style = style,
        clipLPath = clipL,
        t5xxlPath = if (style == SdDglRefStyle.FLUX_KONTEXT) need(SdComponentRole.T5XXL, "T5-XXL") else null,
        referenceImages = references,
        prompt = config.prompt,
        negativePrompt = config.negativePrompt,
        width = config.width.takeIf { it > 0 },
        height = config.height.takeIf { it > 0 },
        sampling = sampling,
        outputPath = config.outputPath,
        refIndexMode = config.refIndexMode ?: if (style == SdDglRefStyle.FLUX_KONTEXT) "fixed" else "increase",
        forceRefTimestepZero = config.forceRefTimestepZero,
        resizeBeforeVae = config.resizeRefBeforeVae,
        modelArgs = if (config.qwenImageZeroCondT && style == SdDglRefStyle.QWEN) "qwen_image_zero_cond_t=true" else "",
        placement = placement,
        loras = loras
    )
}

/** Img2img, mask, ControlNet, custom sigmas, embeddings and sampling cache carried into a DGL image job. */
private fun imageExtras(config: SDConfig, feature: SdDglFeature): SdDglImageExtras {
    val sigmas = config.sigmas.trim().takeIf { it.isNotEmpty() }?.let { raw ->
        val clean = sanitizeSdSigmas(raw)
        val numeric = clean?.split(',')?.mapNotNull { it.toDoubleOrNull() }
        if (clean == null || numeric == null || numeric.size != clean.split(',').size) {
            // Named presets (e.g. `qwen-image-2.1-turbo`) are resolved inside the native CLI only.
            throw SdDglUnsupportedException(SdDglUnsupportedReason.FEATURE_COMBINATION, "named sigma preset")
        }
        numeric
    }.orEmpty()
    val adetailerOnExisting = feature == SdDglFeature.ADETAILER && config.mode == SDMode.ADETAILER
    val init = config.initImage?.takeIf { config.mode == SDMode.IMG2IMG && !adetailerOnExisting }
    return SdDglImageExtras(
        init = init?.let { SdDglInitImage(it, config.strength.asDecimal()) },
        maskPath = config.maskImage,
        control = if (config.controlNetPath != null && config.controlImagePath != null) {
            SdDglControl(config.controlNetPath, config.controlImagePath, config.controlStrength.asDecimal())
        } else {
            null
        },
        customSigmas = sigmas,
        embeddingPaths = listOfNotNull(config.textualInversionPath?.takeIf { it.isNotBlank() }),
        cache = sdDglCache(config.cacheMode?.cliName, config.cacheOption, config.scmMask)
    )
}

private fun SDConfig.slgForDgl(): SdDglSlg {
    val layers = parseSdSkipLayers(skipLayers)
    if (layers.isEmpty()) throw SdDglUnsupportedException(SdDglUnsupportedReason.MISSING_INPUT, "skip layers")
    return SdDglSlg(
        scale = (slgScale ?: 0f).asDecimal(),
        layers = layers,
        startFraction = skipLayerStart?.asDecimal() ?: 0.01,
        endFraction = skipLayerEnd?.asDecimal() ?: 0.2
    )
}

/** Stored tile sizes are latent units (`32x32`); DGL tiling counts image pixels (x8). */
private fun SDConfig.vaeTilingForDgl(): SdDglVaeTiling {
    val numbers = vaeTileSize.trim().lowercase(Locale.US).split('x').mapNotNull { it.trim().toIntOrNull() }
    val width = numbers.getOrNull(0)?.times(8) ?: 0
    val height = numbers.getOrNull(1)?.times(8) ?: width
    return SdDglVaeTiling(width, height, vaeTileOverlap.coerceIn(0f, com.example.llamadroid.service.SD_VAE_TILE_OVERLAP_MAX).asDecimal())
}

internal fun List<SdLoraSpec>.toDglLoras(mode: String?): List<SdDglLora> =
    map { SdDglLora(it.path, it.strength.asDecimal(), mode) }

internal fun randomSdDglSeed(): Long = Random.nextLong(0, 1L shl 31)

/** One resolution rule for native and DGL launches: a negative seed means a fresh random seed. */
fun resolveSdSeed(seed: Long, random: () -> Long = ::randomSdDglSeed): Long = if (seed >= 0) seed else random()
