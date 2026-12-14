package com.example.llamadroid.ui.components

import com.example.llamadroid.R
import com.example.llamadroid.sd.SdVideoFamily
import com.example.llamadroid.sd.SdVideoFamilyProfile
import com.example.llamadroid.sd.SdVideoDecoderKind
import com.example.llamadroid.sd.SdVideoInputRole
import com.example.llamadroid.sd.SdVideoComponentRole
import com.example.llamadroid.sd.SdVideoFamilyProfiles
import com.example.llamadroid.sd.SdVideoWorkflow
import com.example.llamadroid.service.SdBinaryCapabilities
import com.example.llamadroid.service.VideoRuntimeOptions
import com.example.llamadroid.sd.SdLoraSpec
import com.example.llamadroid.sd.dgl.videoDglConflict

/**
 * Optional video controls that can be disabled without discarding their saved values.
 * The command builder remains the final authority; this model only keeps the editor in
 * sync with a probed binary and the selected family profile.
 */
enum class VideoAdditionalControl(
    val cliFlag: String,
    val requiresHighNoiseProfile: Boolean = false,
    /** Skip-layer guidance only has a DGL script for Wan and AnimateDiff. */
    val requiresSlgFamily: Boolean = false,
    /** No DGL video program uses reference-index options (upstream only has them for image-edit models). */
    val dglUnsupported: Boolean = false
) {
    IMG_CFG_SCALE("--img-cfg-scale"),
    GUIDANCE("--guidance"),
    SLG_SCALE("--slg-scale", requiresSlgFamily = true),
    SLG_START("--skip-layer-start", requiresSlgFamily = true),
    SLG_END("--skip-layer-end", requiresSlgFamily = true),
    SKIP_LAYERS("--skip-layers", requiresSlgFamily = true),
    ETA("--eta"),
    STRENGTH("--strength"),
    HIGH_NOISE_IMG_CFG_SCALE("--high-noise-img-cfg-scale", requiresHighNoiseProfile = true),
    HIGH_NOISE_GUIDANCE("--high-noise-guidance", requiresHighNoiseProfile = true),
    HIGH_NOISE_SAMPLING_METHOD("--high-noise-sampling-method", requiresHighNoiseProfile = true),
    HIGH_NOISE_SLG_SCALE("--high-noise-slg-scale", requiresHighNoiseProfile = true),
    HIGH_NOISE_SLG_START("--high-noise-skip-layer-start", requiresHighNoiseProfile = true),
    HIGH_NOISE_SLG_END("--high-noise-skip-layer-end", requiresHighNoiseProfile = true),
    HIGH_NOISE_SKIP_LAYERS("--high-noise-skip-layers", requiresHighNoiseProfile = true),
    HIGH_NOISE_ETA("--high-noise-eta", requiresHighNoiseProfile = true),
    MOE_BOUNDARY("--moe-boundary"),
    VACE_STRENGTH("--vace-strength"),
    IP_ADAPTER_STRENGTH("--ip-adapter-strength"),
    VAE_FORMAT("--vae-format"),
    SIGMAS("--sigmas"),
    REF_IMAGE_ARGS("--ref-image-args", dglUnsupported = true),
    EXTRA_SAMPLE_ARGS("--extra-sample-args"),
    EXTRA_TILING_ARGS("--extra-tiling-args"),
    INCREASE_REF_INDEX("--increase-ref-index", dglUnsupported = true),
    // Emitted as --ref-image-args "resize_before_vae=off"; the old standalone flag was removed upstream.
    DISABLE_AUTO_RESIZE_REF_IMAGE("--ref-image-args", dglUnsupported = true),
    CIRCULAR("--circular"),
    CIRCULAR_X("--circularx"),
    CIRCULAR_Y("--circulary"),
    TEMPORAL_TILING("--temporal-tiling")
}

/**
 * Native flags that stable-diffusion.cpp master-1171 removed but this app still offers: they run as DGL
 * scripts, so their availability follows the `dgl` mode instead of the flag appearing in `--help`.
 */
internal val VIDEO_DGL_BACKED_FLAGS: Set<String> = setOf(
    "--motion-module", "--ip-adapter", "--ip-adapter-image", "--ip-adapter-strength",
    "--slg-scale", "--skip-layer-start", "--skip-layer-end", "--skip-layers",
    "--high-noise-cfg-scale", "--high-noise-sampling-method", "--high-noise-guidance", "--high-noise-eta",
    "--high-noise-slg-scale", "--high-noise-skip-layer-start", "--high-noise-skip-layer-end",
    "--high-noise-skip-layers"
)

/** One-line reasons shown when a control is disabled because the job would run as a DGL script. */
enum class VideoDglGateReason {
    /** DGL-only options are on, so hires, control, reference, VACE and unconditional inputs are disabled. */
    BLOCKERS_DISABLED,
    /** Hires, control, reference, VACE or unconditional inputs are on, so the DGL-only options are disabled. */
    TRIGGERS_DISABLED,
    /** Both sides are already set (an older draft): clear one of them. */
    CONFLICT,
    HIGH_NOISE_IMG_CFG,
    NAMED_SIGMAS
}

internal fun VideoDglGateReason.messageRes(): Int = when (this) {
    VideoDglGateReason.BLOCKERS_DISABLED -> R.string.sd_dgl_gate_video_blockers
    VideoDglGateReason.TRIGGERS_DISABLED -> R.string.sd_dgl_gate_video_triggers
    VideoDglGateReason.CONFLICT -> R.string.sd_dgl_gate_video_conflict
    VideoDglGateReason.HIGH_NOISE_IMG_CFG -> R.string.sd_dgl_gate_video_high_noise_img_cfg
    VideoDglGateReason.NAMED_SIGMAS -> R.string.sd_dgl_gate_video_named_sigmas
}

private val DGL_TRIGGER_CONTROLS = setOf(
    VideoAdditionalControl.SLG_SCALE, VideoAdditionalControl.SLG_START, VideoAdditionalControl.SLG_END,
    VideoAdditionalControl.SKIP_LAYERS, VideoAdditionalControl.HIGH_NOISE_GUIDANCE,
    VideoAdditionalControl.HIGH_NOISE_SAMPLING_METHOD, VideoAdditionalControl.HIGH_NOISE_SLG_SCALE,
    VideoAdditionalControl.HIGH_NOISE_SLG_START, VideoAdditionalControl.HIGH_NOISE_SLG_END,
    VideoAdditionalControl.HIGH_NOISE_SKIP_LAYERS, VideoAdditionalControl.HIGH_NOISE_ETA,
    VideoAdditionalControl.IP_ADAPTER_STRENGTH
)
private val DGL_TRIGGER_FLAGS = setOf("--high-noise-cfg-scale", "--ip-adapter", "--ip-adapter-image", "--motion-module")

/**
 * UI-only availability derived from profile and binary facts. While a capability probe is
 * pending, controls stay editable. A completed probe with no binary is a separate unavailable
 * state so the editor can offer recovery instead of displaying an endless loading message.
 * Saved values are never cleared when a control becomes unavailable.
 */
data class VideoUiAvailability(
    /** Union of [familyBlockedControls] and [binaryBlockedControls]. */
    val unavailableControls: Set<VideoAdditionalControl> = emptySet(),
    /** Controls the selected model family has no use for (e.g. high-noise pass outside Wan). */
    val familyBlockedControls: Set<VideoAdditionalControl> = emptySet(),
    /** Controls the probed native binary does not advertise. */
    val binaryBlockedControls: Set<VideoAdditionalControl> = emptySet(),
    /** False when the family has no high-noise pass; the editor hides that whole group. */
    val highNoiseFamilySupported: Boolean = true,
    val unavailableFlags: Set<String> = emptySet(),
    val workflowEnabled: Boolean = true,
    val highNoiseEnabled: Boolean = true,
    val hiresEnabled: Boolean = true,
    val vaeTilingEnabled: Boolean = true,
    val taeEnabled: Boolean = true,
    val audioEnabled: Boolean = true,
    val lingBotPromptEnabled: Boolean = true,
    val binaryProbePending: Boolean = false,
    val binaryProbeUnavailable: Boolean = false,
    /** Controls disabled by the DGL gate (see [videoDglConflict]); separate from binary/family blocks. */
    val dglBlockedControls: Set<VideoAdditionalControl> = emptySet(),
    val dglBlockedFlags: Set<String> = emptySet(),
    val dglGateReasons: Set<VideoDglGateReason> = emptySet()
) {
    fun isEnabled(control: VideoAdditionalControl): Boolean =
        control !in unavailableControls && control !in dglBlockedControls

    fun isFlagEnabled(flag: String): Boolean = flag !in unavailableFlags && flag !in dglBlockedFlags
}

/** The same typed prerequisite result drives the editor, footer, and launch preflight. */
internal data class VideoGenerationReadiness(
    val unsupportedWorkflow: Boolean = false,
    val missingComponents: List<SdVideoComponentRole> = emptyList(),
    val missingInputs: List<SdVideoInputRole> = emptyList()
) {
    val isSatisfied: Boolean
        get() = !unsupportedWorkflow && missingComponents.isEmpty() && missingInputs.isEmpty()
}

internal fun videoGenerationReadiness(options: VideoRuntimeOptions): VideoGenerationReadiness {
    val profile = options.videoFamily?.let { SdVideoFamilyProfiles.resolve(it, options.videoVariant) }
    val workflow = options.workflow
        ?: profile?.supportedWorkflows?.firstOrNull()
        ?: SdVideoWorkflow.TEXT_TO_VIDEO
    if (profile == null) return VideoGenerationReadiness()
    if (!profile.supports(workflow)) {
        return VideoGenerationReadiness(unsupportedWorkflow = true)
    }
    val result = profile.prerequisites(options.videoComponents, options.videoInputs, workflow)
    return VideoGenerationReadiness(
        missingComponents = result.missingComponents,
        missingInputs = result.missingInputs
    )
}

/** Only enabled adapters are sent to the launch validator; disabled rows remain editable drafts. */
internal fun videoLorasForValidation(
    loras: List<SdLoraSpec>,
    highNoiseLoras: List<SdLoraSpec>
): List<SdLoraSpec> = (loras + highNoiseLoras).filter { it.enabled }

/**
 * Explicitly clear values that the selected profile or binary cannot consume. This is opt-in so
 * switching profiles never silently destroys a reusable draft.
 */
internal fun VideoRuntimeOptions.clearUnavailableAdvancedSelections(
    availability: VideoUiAvailability
): VideoRuntimeOptions {
    var next = this

    fun clear(control: VideoAdditionalControl, update: (VideoRuntimeOptions) -> VideoRuntimeOptions) {
        if (!availability.isEnabled(control)) next = update(next)
    }

    clear(VideoAdditionalControl.IMG_CFG_SCALE) { it.copy(imgCfgScale = null) }
    clear(VideoAdditionalControl.GUIDANCE) { it.copy(guidance = null) }
    clear(VideoAdditionalControl.SLG_SCALE) { it.copy(slgScale = null) }
    clear(VideoAdditionalControl.SLG_START) { it.copy(skipLayerStart = null) }
    clear(VideoAdditionalControl.SLG_END) { it.copy(skipLayerEnd = null) }
    clear(VideoAdditionalControl.SKIP_LAYERS) { it.copy(skipLayers = "") }
    clear(VideoAdditionalControl.ETA) { it.copy(eta = null) }
    clear(VideoAdditionalControl.STRENGTH) { it.copy(strength = null) }
    clear(VideoAdditionalControl.HIGH_NOISE_IMG_CFG_SCALE) { it.copy(highNoiseImgCfgScale = null) }
    clear(VideoAdditionalControl.HIGH_NOISE_GUIDANCE) { it.copy(highNoiseGuidance = null) }
    clear(VideoAdditionalControl.HIGH_NOISE_SAMPLING_METHOD) { it.copy(highNoiseSamplingMethod = null) }
    clear(VideoAdditionalControl.HIGH_NOISE_SLG_SCALE) { it.copy(highNoiseSlgScale = null) }
    clear(VideoAdditionalControl.HIGH_NOISE_SLG_START) { it.copy(highNoiseSkipLayerStart = null) }
    clear(VideoAdditionalControl.HIGH_NOISE_SLG_END) { it.copy(highNoiseSkipLayerEnd = null) }
    clear(VideoAdditionalControl.HIGH_NOISE_SKIP_LAYERS) { it.copy(highNoiseSkipLayers = "") }
    clear(VideoAdditionalControl.HIGH_NOISE_ETA) { it.copy(highNoiseEta = null) }
    clear(VideoAdditionalControl.MOE_BOUNDARY) { it.copy(moeBoundary = null) }
    clear(VideoAdditionalControl.VACE_STRENGTH) { it.copy(vaceStrength = null) }
    clear(VideoAdditionalControl.IP_ADAPTER_STRENGTH) { it.copy(ipAdapterStrength = null) }
    clear(VideoAdditionalControl.VAE_FORMAT) { it.copy(vaeFormat = null) }
    clear(VideoAdditionalControl.SIGMAS) { it.copy(sigmas = "") }
    clear(VideoAdditionalControl.REF_IMAGE_ARGS) { it.copy(refImageArgs = "") }
    clear(VideoAdditionalControl.EXTRA_SAMPLE_ARGS) { it.copy(extraSampleArgs = "") }
    clear(VideoAdditionalControl.EXTRA_TILING_ARGS) { it.copy(extraTilingArgs = "") }
    clear(VideoAdditionalControl.INCREASE_REF_INDEX) { it.copy(increaseRefIndex = false) }
    clear(VideoAdditionalControl.DISABLE_AUTO_RESIZE_REF_IMAGE) { it.copy(disableAutoResizeRefImage = false) }
    clear(VideoAdditionalControl.CIRCULAR) { it.copy(circular = false) }
    clear(VideoAdditionalControl.CIRCULAR_X) { it.copy(circularX = false) }
    clear(VideoAdditionalControl.CIRCULAR_Y) { it.copy(circularY = false) }
    clear(VideoAdditionalControl.TEMPORAL_TILING) { it.copy(temporalTiling = false) }

    if (!availability.highNoiseEnabled) {
        next = next.copy(
            highNoiseSteps = null,
            highNoiseCfgScale = null,
            highNoiseSamplingMethod = null,
            highNoiseImgCfgScale = null,
            highNoiseGuidance = null,
            highNoiseSlgScale = null,
            highNoiseSkipLayerStart = null,
            highNoiseSkipLayerEnd = null,
            highNoiseSkipLayers = "",
            highNoiseEta = null
        )
    }
    if (!availability.isFlagEnabled("--control-strength")) next = next.copy(controlStrength = null)
    if (!availability.isFlagEnabled("--seed")) next = next.copy(seed = -1L)
    if (!availability.vaeTilingEnabled || !availability.isFlagEnabled("--vae-tile-overlap")) {
        next = next.copy(vaeTileOverlap = 0.5f)
    }
    if (!availability.vaeTilingEnabled || !availability.isFlagEnabled("--vae-relative-tile-size")) {
        next = next.copy(vaeRelativeTileSize = "")
    }
    if (!availability.hiresEnabled || !availability.isFlagEnabled("--hires")) {
        next = next.copy(hires = next.hires.copy(enabled = false))
    }
    if (!availability.isFlagEnabled("--hires-width")) next = next.copy(hires = next.hires.copy(width = null))
    if (!availability.isFlagEnabled("--hires-height")) next = next.copy(hires = next.hires.copy(height = null))
    if (!availability.isFlagEnabled("--hires-steps")) next = next.copy(hires = next.hires.copy(steps = null))
    if (!availability.isFlagEnabled("--hires-scale")) next = next.copy(hires = next.hires.copy(scale = null))
    if (!availability.isFlagEnabled("--hires-denoising-strength")) {
        next = next.copy(hires = next.hires.copy(denoisingStrength = null))
    }
    if (!availability.isFlagEnabled("--hires-upscale-tile-size")) {
        next = next.copy(hires = next.hires.copy(upscaleTileSize = null))
    }
    if (!availability.isFlagEnabled("--hires-sigmas")) next = next.copy(hires = next.hires.copy(sigmas = ""))
    if (!availability.taeEnabled || !availability.isFlagEnabled("--tae")) next = next.copy(useTae = false)
    if (!availability.audioEnabled) next = next.copy(audioCodec = null)
    if (!availability.lingBotPromptEnabled && next.promptFormat == com.example.llamadroid.sd.SdVideoPromptFormat.LINGBOT_CAPTION_JSON) {
        next = next.copy(promptFormat = com.example.llamadroid.sd.SdVideoPromptFormat.PLAIN)
    }
    return next
}

/** True when [control] holds a non-default saved value in these options. */
internal fun VideoRuntimeOptions.hasSavedValue(control: VideoAdditionalControl): Boolean = when (control) {
    VideoAdditionalControl.IMG_CFG_SCALE -> imgCfgScale != null
    VideoAdditionalControl.GUIDANCE -> guidance != null
    VideoAdditionalControl.SLG_SCALE -> slgScale != null
    VideoAdditionalControl.SLG_START -> skipLayerStart != null
    VideoAdditionalControl.SLG_END -> skipLayerEnd != null
    VideoAdditionalControl.SKIP_LAYERS -> skipLayers.isNotEmpty()
    VideoAdditionalControl.ETA -> eta != null
    VideoAdditionalControl.STRENGTH -> strength != null
    VideoAdditionalControl.HIGH_NOISE_IMG_CFG_SCALE -> highNoiseImgCfgScale != null
    VideoAdditionalControl.HIGH_NOISE_GUIDANCE -> highNoiseGuidance != null
    VideoAdditionalControl.HIGH_NOISE_SAMPLING_METHOD -> highNoiseSamplingMethod != null
    VideoAdditionalControl.HIGH_NOISE_SLG_SCALE -> highNoiseSlgScale != null
    VideoAdditionalControl.HIGH_NOISE_SLG_START -> highNoiseSkipLayerStart != null
    VideoAdditionalControl.HIGH_NOISE_SLG_END -> highNoiseSkipLayerEnd != null
    VideoAdditionalControl.HIGH_NOISE_SKIP_LAYERS -> highNoiseSkipLayers.isNotEmpty()
    VideoAdditionalControl.HIGH_NOISE_ETA -> highNoiseEta != null
    VideoAdditionalControl.MOE_BOUNDARY -> moeBoundary != null
    VideoAdditionalControl.VACE_STRENGTH -> vaceStrength != null
    VideoAdditionalControl.IP_ADAPTER_STRENGTH -> ipAdapterStrength != null
    VideoAdditionalControl.VAE_FORMAT -> vaeFormat != null
    VideoAdditionalControl.SIGMAS -> sigmas.isNotEmpty()
    VideoAdditionalControl.REF_IMAGE_ARGS -> refImageArgs.isNotEmpty()
    VideoAdditionalControl.EXTRA_SAMPLE_ARGS -> extraSampleArgs.isNotEmpty()
    VideoAdditionalControl.EXTRA_TILING_ARGS -> extraTilingArgs.isNotEmpty()
    VideoAdditionalControl.INCREASE_REF_INDEX -> increaseRefIndex
    VideoAdditionalControl.DISABLE_AUTO_RESIZE_REF_IMAGE -> disableAutoResizeRefImage
    VideoAdditionalControl.CIRCULAR -> circular
    VideoAdditionalControl.CIRCULAR_X -> circularX
    VideoAdditionalControl.CIRCULAR_Y -> circularY
    VideoAdditionalControl.TEMPORAL_TILING -> temporalTiling
}

internal fun VideoRuntimeOptions.hasUnavailableAdvancedSelections(
    availability: VideoUiAvailability
): Boolean = this != clearUnavailableAdvancedSelections(availability)

fun videoUiAvailability(
    profile: SdVideoFamilyProfile? = null,
    binaryCapabilities: SdBinaryCapabilities? = null,
    binaryProbePending: Boolean = binaryCapabilities == null,
    binaryProbeUnavailable: Boolean = false,
    /** Current options: enables the DGL conflict gates (hires/control/reference/VACE vs skip-layer, high-noise...). */
    options: VideoRuntimeOptions? = null
): VideoUiAvailability {
    val dglSupported = binaryCapabilities == null ||
        binaryCapabilities == SdBinaryCapabilities.ALLOW_ALL ||
        binaryCapabilities.supportsMode("dgl")

    fun supportsFlag(flag: String): Boolean = if (flag in VIDEO_DGL_BACKED_FLAGS) {
        dglSupported
    } else {
        binaryCapabilities == null ||
            binaryCapabilities == SdBinaryCapabilities.ALLOW_ALL ||
            binaryCapabilities.supports(flag)
    }

    val trackedFlags = buildSet {
        addAll(VideoAdditionalControl.entries.map { it.cliFlag })
        addAll(
            listOf(
                "--diffusion-model",
                "--model",
                "--high-noise-diffusion-model",
                "--uncond-diffusion-model",
                "--vae",
                "--tae",
                "--t5xxl",
                "--llm",
                "--llm_vision",
                "--audio-vae",
                "--embeddings-connectors",
                "--motion-module",
                "--clip_vision",
                "--control-net",
                "--hires-upscalers-dir",
                "--hires-upscaler",
                "--lora-model-dir",
                "--lora-apply-mode",
                "--init-img",
                "--end-img",
                "--control-image",
                "--control-video",
                "--control-strength",
                "--ref-image",
                "--ref-video",
                "--ref-video-audio",
                "--ref-audio",
                "--ip-adapter",
                "--ip-adapter-image",
                "--seed",
                "--high-noise-steps",
                "--high-noise-cfg-scale",
                "--vae-tiling",
                "--vae-tile-overlap",
                "--vae-relative-tile-size",
                "--hires",
                "--hires-width",
                "--hires-height",
                "--hires-steps",
                "--hires-scale",
                "--hires-denoising-strength",
                "--hires-upscale-tile-size",
                "--hires-sigmas"
            )
        )
    }
    val slgFamilySupported = profile == null ||
        profile.family == SdVideoFamily.WAN || profile.family == SdVideoFamily.ANIMATEDIFF
    val familyBlocked = VideoAdditionalControl.entries.filter {
        (it.requiresHighNoiseProfile && profile?.supportsHighNoisePass == false) ||
            (it.requiresSlgFamily && !slgFamilySupported) || it.dglUnsupported
    }.toSet()
    val binaryBlocked = VideoAdditionalControl.entries.filter {
        !supportsFlag(it.cliFlag)
    }.toSet()
    val unavailable = familyBlocked + binaryBlocked
    val unavailableFlags = trackedFlags.filterNot(::supportsFlag).toSet()
    val conflict = options?.let(::videoDglConflict)
    val dglControls = mutableSetOf<VideoAdditionalControl>()
    val dglFlags = mutableSetOf<String>()
    val dglReasons = linkedSetOf<VideoDglGateReason>()
    var hiresGate = true
    if (conflict != null) {
        if (conflict.inConflict) dglReasons += VideoDglGateReason.CONFLICT
        if (conflict.disableBlockers) {
            dglReasons += VideoDglGateReason.BLOCKERS_DISABLED
            hiresGate = false
            dglControls += VideoAdditionalControl.VACE_STRENGTH
            dglFlags += setOf(
                "--uncond-diffusion-model", "--control-net", "--control-image", "--control-video",
                "--control-strength", "--ref-image", "--ref-video", "--ref-video-audio", "--ref-audio"
            )
        }
        if (conflict.disableTriggers) {
            dglReasons += VideoDglGateReason.TRIGGERS_DISABLED
            dglControls += DGL_TRIGGER_CONTROLS
            dglFlags += DGL_TRIGGER_FLAGS
        }
        if (dglSupported) {
            // The high-noise image cfg has no DGL script, and any DGL-capable binary routes it there.
            dglReasons += VideoDglGateReason.HIGH_NOISE_IMG_CFG
            dglControls += VideoAdditionalControl.HIGH_NOISE_IMG_CFG_SCALE
        }
        if (conflict.namedSigmas) dglReasons += VideoDglGateReason.NAMED_SIGMAS
    }
    return VideoUiAvailability(
        unavailableControls = unavailable,
        familyBlockedControls = familyBlocked,
        binaryBlockedControls = binaryBlocked,
        highNoiseFamilySupported = profile?.supportsHighNoisePass != false,
        unavailableFlags = unavailableFlags,
        workflowEnabled = binaryProbePending ||
            (!binaryProbeUnavailable && (
                binaryCapabilities == SdBinaryCapabilities.ALLOW_ALL ||
                    binaryCapabilities?.supportsMode("vid_gen") == true
                ) && (profile?.family != SdVideoFamily.ANIMATEDIFF || dglSupported)),
        highNoiseEnabled = profile?.supportsHighNoisePass != false &&
            supportsFlag("--high-noise-steps"),
        hiresEnabled = hiresGate && profile?.supportsHires != false && supportsFlag("--hires"),
        vaeTilingEnabled = profile?.supportsVaeTiling != false && supportsFlag("--vae-tiling"),
        taeEnabled = profile?.let {
            it.decoderKind == SdVideoDecoderKind.TAE ||
                it.decoderKind == SdVideoDecoderKind.VAE_OR_TAE
        } ?: true,
        audioEnabled = profile?.supportsAudioOutput != false,
        lingBotPromptEnabled = profile == null ||
            profile.promptFormat == com.example.llamadroid.sd.SdVideoPromptFormat.LINGBOT_CAPTION_JSON,
        binaryProbePending = binaryProbePending,
        binaryProbeUnavailable = binaryProbeUnavailable,
        dglBlockedControls = dglControls,
        dglBlockedFlags = dglFlags,
        dglGateReasons = dglReasons
    )
}
