package com.example.llamadroid.sd.dgl

import com.example.llamadroid.sd.SdLoraSpec
import com.example.llamadroid.sd.SdVideoFamily
import com.example.llamadroid.sd.SdVideoWorkflow
import com.example.llamadroid.sd.activeInOrder
import com.example.llamadroid.service.SdBinaryCapabilities
import com.example.llamadroid.service.VideoGenerationConfig
import com.example.llamadroid.service.VideoLaunchContext
import com.example.llamadroid.service.VideoLoraStagingPlan
import com.example.llamadroid.service.buildVideoCommandArgs
import com.example.llamadroid.service.effectiveSdMaxVramCpuGiBForBinary
import com.example.llamadroid.service.effectiveSdRuntimeBackendModeForBinary
import com.example.llamadroid.service.resolvedLoras
import com.example.llamadroid.service.resolvedNativeOutputPath
import com.example.llamadroid.service.resolvedVideoComponents
import com.example.llamadroid.service.sdEffectiveScheduler
import com.example.llamadroid.service.validateVideoLaunch
import java.io.File
import java.util.Locale

/**
 * The DGL feature a video request needs, or null when native `vid_gen` is enough. Native `vid_gen` lost the
 * motion-module, IP-Adapter, SLG, per-pass high-noise guidance and reference-image options in master-1171.
 */
fun sdVideoDglFeature(config: VideoGenerationConfig): SdDglFeature? {
    val paths = config.resolvedVideoComponents()
    return when {
        config.increaseRefIndex || config.refImageArgs.isNotBlank() || config.disableAutoResizeRefImage ->
            SdDglFeature.REF_IMAGE
        !paths.motionModulePath.isNullOrBlank() || !paths.ipAdapterPath.isNullOrBlank() ||
            config.videoFamily == SdVideoFamily.ANIMATEDIFF -> SdDglFeature.ANIMATEDIFF
        config.slgScale != null || config.skipLayers.isNotBlank() || config.highNoiseCfgScale != null ||
            config.highNoiseSamplingMethod != null || config.highNoiseImgCfgScale != null ||
            config.highNoiseGuidance != null || config.highNoiseSlgScale != null ||
            config.highNoiseSkipLayerStart != null || config.highNoiseSkipLayerEnd != null ||
            config.highNoiseSkipLayers.isNotBlank() || config.highNoiseEta != null -> SdDglFeature.WAN
        else -> null
    }
}

/**
 * Route a video request: native `-M vid_gen` unless a DGL-only feature is used. [executablePath] is only used
 * for the accelerator-specific backend defaults; the plan's arguments exclude it.
 */
fun planVideoLaunch(
    config: VideoGenerationConfig,
    executablePath: String = "sd-cli",
    binaryCapabilities: SdBinaryCapabilities? = null,
    loraStaging: VideoLoraStagingPlan? = null,
    seedProvider: () -> Long = ::randomSdDglSeed
): SdLaunchPlan {
    val feature = sdVideoDglFeature(config)
        ?: return SdLaunchPlan.ofNative(
            buildVideoCommandArgs(config, executablePath, binaryCapabilities, loraStaging).drop(1)
        )
    requireSdDglMode(binaryCapabilities)
    val context = validateVideoLaunch(config)
    return SdLaunchPlan.ofDgl(buildVideoDglJob(config, context, File(executablePath), binaryCapabilities, feature, seedProvider))
}

internal fun buildVideoDglJob(
    config: VideoGenerationConfig,
    context: VideoLaunchContext,
    sdBinary: File,
    binaryCapabilities: SdBinaryCapabilities?,
    feature: SdDglFeature,
    seedProvider: () -> Long = ::randomSdDglSeed
): SdDglJob {
    if (feature == SdDglFeature.REF_IMAGE) {
        throw SdDglUnsupportedException(SdDglUnsupportedReason.REF_IMAGE_OPTIONS, "video")
    }
    rejectUnsupportedVideoInputs(config, context)
    val seed = resolveSdSeed(config.seed, seedProvider)
    val placement = sdDglPlacement(
        runtimeBackendMode = effectiveSdRuntimeBackendModeForBinary(sdBinary, config.sdRuntimeBackendMode),
        paramsBackendSpec = config.sdParamsBackendSpec,
        paramsBackendMode = config.sdParamsBackendMode,
        distributed = config.distributedRuntime,
        binaryCapabilities = binaryCapabilities,
        diffusionFlashAttn = config.diffusionFa,
        diffusionConvDirect = config.diffusionConvDirect,
        vaeConvDirect = config.vaeConvDirect,
        weightType = "",
        tensorTypeRules = ""
    )
    val contextArgs = sdDglContextArgs(
        config.threads, config.mmap, config.distributedRuntime,
        effectiveSdMaxVramCpuGiBForBinary(sdBinary, config.maxVramCpuGiB), config.customFlags, binaryCapabilities
    )
    val sampling = SdDglSampling(
        seed = seed,
        steps = config.steps,
        cfgScale = config.cfgScale.asDecimal(),
        method = config.samplingMethod.cliName,
        scheduler = sdEffectiveScheduler(config.steps, config.scheduler)?.cliName ?: "discrete",
        flowShift = config.flowShift?.asDecimal(),
        eta = config.eta?.asDecimal()
    )
    val tiling = if (config.vaeTiling || config.temporalTiling || config.extraTilingArgs.isNotBlank()) {
        config.videoTilingForDgl()
    } else {
        null
    }
    val extras = config.videoExtras()
    val output = config.resolvedNativeOutputPath()
    return when (feature) {
        SdDglFeature.ANIMATEDIFF -> {
            val request = animateDiffRequest(config, context, sampling, placement, tiling, extras, output)
            SdDglJob(feature, SdDglScriptBuilder.animateDiff(request), contextArgs, 1, output)
        }
        SdDglFeature.WAN -> {
            val request = wanRequest(config, context, sampling, placement, tiling, extras, output)
            val passes = if (request.highNoiseModelPath != null) 2 else 1
            SdDglJob(feature, SdDglScriptBuilder.wan(request), contextArgs, passes, output)
        }
        else -> throw IllegalStateException("Unexpected video DGL feature $feature")
    }
}

private fun animateDiffRequest(
    config: VideoGenerationConfig,
    context: VideoLaunchContext,
    sampling: SdDglSampling,
    placement: SdDglPlacement,
    tiling: SdDglVaeTiling?,
    extras: SdDglVideoExtras,
    output: String
): SdDglAnimateDiffRequest {
    val paths = context.paths
    val inputs = context.inputs
    val weights = paths.fullModelPath ?: paths.diffusionModelPath
        ?: throw SdDglUnsupportedException(SdDglUnsupportedReason.MISSING_INPUT, "checkpoint")
    val motion = paths.motionModulePath?.takeIf { it.isNotBlank() }
        ?: throw SdDglUnsupportedException(SdDglUnsupportedReason.MISSING_INPUT, "motion module")
    val ip = paths.ipAdapterPath?.takeIf { it.isNotBlank() }?.let { adapter ->
        SdDglAnimateDiffIpAdapter(
            adapterPath = adapter,
            clipVisionPath = paths.clipVisionPath?.takeIf { it.isNotBlank() }
                ?: throw SdDglUnsupportedException(SdDglUnsupportedReason.MISSING_INPUT, "CLIP vision"),
            imagePath = inputs.ipAdapterImagePath?.takeIf { it.isNotBlank() }
                ?: throw SdDglUnsupportedException(SdDglUnsupportedReason.MISSING_INPUT, "IP-Adapter image"),
            strength = (config.ipAdapterStrength ?: 1f).asDecimal(),
            plus = File(adapter).name.contains("plus", ignoreCase = true)
        )
    }
    val img2vid = context.workflow == SdVideoWorkflow.IMAGE_TO_VIDEO
    return SdDglAnimateDiffRequest(
        files = SdDglCheckpointFiles(weights = weights, vae = paths.vaePath?.takeIf { it.isNotBlank() }),
        motionModulePath = motion,
        prompt = config.prompt,
        negativePrompt = config.negativePrompt,
        width = config.width,
        height = config.height,
        frames = config.videoFrames,
        fps = config.fps,
        sampling = sampling,
        outputPath = output,
        initImagePath = if (img2vid) {
            inputs.initImagePath?.takeIf { it.isNotBlank() }
                ?: throw SdDglUnsupportedException(SdDglUnsupportedReason.MISSING_INPUT, "init image")
        } else {
            null
        },
        strength = (config.strength ?: 0.75f).asDecimal(),
        loras = config.resolvedLoras().activeInOrder().toDglLoras(config.loraApplyMode?.cliName),
        ipAdapter = ip,
        slg = config.slgForVideo(),
        vaeTiling = tiling,
        extras = extras,
        placement = placement
    )
}

private fun wanRequest(
    config: VideoGenerationConfig,
    context: VideoLaunchContext,
    sampling: SdDglSampling,
    placement: SdDglPlacement,
    tiling: SdDglVaeTiling?,
    extras: SdDglVideoExtras,
    output: String
): SdDglWanRequest {
    if (config.videoFamily != SdVideoFamily.WAN) {
        throw SdDglUnsupportedException(SdDglUnsupportedReason.FAMILY_FEATURE, config.videoFamily?.storedValue.orEmpty())
    }
    val paths = context.paths
    val inputs = context.inputs
    val workflow = context.workflow
    if (workflow !in setOf(SdVideoWorkflow.TEXT_TO_VIDEO, SdVideoWorkflow.IMAGE_TO_VIDEO, SdVideoWorkflow.FIRST_LAST_FRAME)) {
        throw SdDglUnsupportedException(SdDglUnsupportedReason.VIDEO_WORKFLOW, workflow.storedValue)
    }
    val model = paths.diffusionModelPath ?: throw SdDglUnsupportedException(SdDglUnsupportedReason.MISSING_INPUT, "diffusion model")
    val text = paths.t5xxlPath?.takeIf { it.isNotBlank() }
        ?: throw SdDglUnsupportedException(SdDglUnsupportedReason.MISSING_INPUT, "text encoder")
    val vae = paths.vaePath?.takeIf { it.isNotBlank() }
        ?: throw SdDglUnsupportedException(SdDglUnsupportedReason.MISSING_INPUT, "VAE")
    val imageWorkflow = workflow != SdVideoWorkflow.TEXT_TO_VIDEO
    val first = if (imageWorkflow) {
        inputs.initImagePath?.takeIf { it.isNotBlank() }
            ?: throw SdDglUnsupportedException(SdDglUnsupportedReason.MISSING_INPUT, "first frame")
    } else {
        null
    }
    val last = if (workflow == SdVideoWorkflow.FIRST_LAST_FRAME) {
        inputs.endImagePath?.takeIf { it.isNotBlank() }
            ?: throw SdDglUnsupportedException(SdDglUnsupportedReason.MISSING_INPUT, "last frame")
    } else {
        null
    }
    val lowSlg = config.slgForVideo()
    val low = SdDglWanPass(
        cfgScale = config.cfgScale.asDecimal(),
        method = config.samplingMethod.cliName,
        eta = config.eta?.asDecimal(),
        slg = lowSlg,
        guidance = config.guidance?.asDecimal()
    )
    val high = SdDglWanPass(
        cfgScale = (config.highNoiseCfgScale ?: config.cfgScale).asDecimal(),
        method = (config.highNoiseSamplingMethod ?: config.samplingMethod).cliName,
        eta = (config.highNoiseEta ?: config.eta)?.asDecimal(),
        slg = config.highNoiseSlgForVideo() ?: lowSlg,
        guidance = (config.highNoiseGuidance ?: config.guidance)?.asDecimal()
    )
    val loras = config.resolvedLoras().activeInOrder()
    return SdDglWanRequest(
        modelPath = model,
        highNoiseModelPath = paths.highNoiseDiffusionModelPath?.takeIf { it.isNotBlank() },
        textEncoderPath = text,
        vaePath = vae,
        prompt = config.prompt,
        negativePrompt = config.negativePrompt,
        width = config.width,
        height = config.height,
        frames = config.videoFrames,
        fps = config.fps,
        sampling = sampling,
        outputPath = output,
        lowPass = low,
        highPass = high,
        highNoiseSteps = config.highNoiseSteps,
        moeBoundary = config.moeBoundary?.asDecimal(),
        firstFramePath = first,
        lastFramePath = last,
        loras = loras.filterNot(SdLoraSpec::highNoiseOnly).toDglLoras(config.loraApplyMode?.cliName),
        highNoiseLoras = loras.filter(SdLoraSpec::highNoiseOnly).toDglLoras(config.loraApplyMode?.cliName),
        vaeTiling = tiling,
        extras = extras,
        visionPath = paths.clipVisionPath?.takeIf { it.isNotBlank() },
        ti2v = config.videoVariant?.contains("ti2v", ignoreCase = true) == true,
        placement = placement
    )
}

private fun rejectUnsupportedVideoInputs(config: VideoGenerationConfig, context: VideoLaunchContext) {
    fun reject(what: String): Nothing =
        throw SdDglUnsupportedException(SdDglUnsupportedReason.FEATURE_COMBINATION, what)
    val paths = context.paths
    val inputs = context.inputs
    if (!paths.controlNetPath.isNullOrBlank() || !inputs.controlImagePath.isNullOrBlank() ||
        !inputs.controlVideoPath.isNullOrBlank()
    ) reject("control")
    if (inputs.referenceImages.any(String::isNotBlank) || inputs.referenceVideos.any(String::isNotBlank) ||
        inputs.referenceAudios.any(String::isNotBlank)
    ) reject("reference inputs")
    if (config.hires.enabled) reject("hires")
    if (config.highNoiseImgCfgScale != null) reject("high-noise image cfg")
    // `--circular` (both axes) is circularx + circulary in DGL; hires has a per-family latent upscale program that
    // is not generated here (docs/dgl/*/ video hires lives in src/api/templates/video_hires.dgl).
    if (config.vaceStrength != null || !paths.uncondDiffusionModelPath.isNullOrBlank()) reject("vace/uncond")
}

private fun VideoGenerationConfig.slgForVideo(): SdDglSlg? {
    val layers = parseSdSkipLayers(skipLayers)
    if (slgScale == null && layers.isEmpty()) return null
    if (layers.isEmpty()) throw SdDglUnsupportedException(SdDglUnsupportedReason.MISSING_INPUT, "skip layers")
    return SdDglSlg(
        scale = (slgScale ?: 0f).asDecimal(),
        layers = layers,
        startFraction = skipLayerStart?.asDecimal() ?: 0.01,
        endFraction = skipLayerEnd?.asDecimal() ?: 0.2
    )
}

/** High-noise SLG inherits any unset field from the main SLG settings; null when no high-noise SLG field is set. */
private fun VideoGenerationConfig.highNoiseSlgForVideo(): SdDglSlg? {
    if (highNoiseSlgScale == null && highNoiseSkipLayerStart == null && highNoiseSkipLayerEnd == null &&
        highNoiseSkipLayers.isBlank()
    ) return null
    val layers = parseSdSkipLayers(highNoiseSkipLayers).ifEmpty { parseSdSkipLayers(skipLayers) }
    if (layers.isEmpty()) throw SdDglUnsupportedException(SdDglUnsupportedReason.MISSING_INPUT, "high-noise skip layers")
    return SdDglSlg(
        scale = (highNoiseSlgScale ?: slgScale ?: 0f).asDecimal(),
        layers = layers,
        startFraction = (highNoiseSkipLayerStart ?: skipLayerStart)?.asDecimal() ?: 0.01,
        endFraction = (highNoiseSkipLayerEnd ?: skipLayerEnd)?.asDecimal() ?: 0.2
    )
}

private fun VideoGenerationConfig.videoExtras(): SdDglVideoExtras {
    val sigmas = parseVideoSigmas(sigmas)
    return SdDglVideoExtras(
        customSigmas = sigmas,
        cache = sdDglCache(cacheMode?.cliName, cacheOption, scmMask),
        circularX = circular || circularX,
        circularY = circular || circularY,
        extraSampleArgs = extraSampleArgs
    )
}

/** `--sigmas` as numbers (accepts `[a,b]` or `a,b`); named presets have no DGL form. */
private fun parseVideoSigmas(raw: String): List<Double> {
    val body = raw.trim().removePrefix("[").removeSuffix("]").trim()
    if (body.isEmpty()) return emptyList()
    return body.split(',').map { it.trim().toDoubleOrNull()?.takeIf(Double::isFinite) }.let { parsed ->
        if (parsed.any { it == null }) {
            throw SdDglUnsupportedException(SdDglUnsupportedReason.FEATURE_COMBINATION, "named sigma preset")
        }
        parsed.filterNotNull()
    }
}

private fun VideoGenerationConfig.videoTilingForDgl(): SdDglVaeTiling {
    val numbers = vaeTileSize.trim().lowercase(Locale.US).split('x').mapNotNull { it.trim().toIntOrNull() }
    val width = numbers.getOrNull(0)?.times(8) ?: 0
    val height = numbers.getOrNull(1)?.times(8) ?: width
    return SdDglVaeTiling(width, height, vaeTileOverlap.coerceIn(0f, com.example.llamadroid.service.SD_VAE_TILE_OVERLAP_MAX).asDecimal(), temporal = temporalTiling, extraArgs = extraTilingArgs)
}
