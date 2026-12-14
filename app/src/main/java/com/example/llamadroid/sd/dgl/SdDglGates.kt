package com.example.llamadroid.sd.dgl

import com.example.llamadroid.sd.SdMainLayout
import com.example.llamadroid.sd.SdVideoFamily
import com.example.llamadroid.service.VideoRuntimeOptions
import java.io.File

/*
 * Pure UI gates for the combinations stable-diffusion.cpp f93d45b cannot express as DGL scripts
 * (docs/sd-dgl.md, "Not expressible"). Each function mirrors one typed error so the UI can disable the
 * control or show a readiness issue before Start instead of failing afterwards.
 */

/** Detail of the FEATURE_COMBINATION error when two or more DGL-only image features are selected, else null. */
fun sdDglFeatureCombinationBlock(features: Set<SdDglFeature>): String? =
    features.takeIf { it.size > 1 }?.joinToString("+")

/** PhotoMaker only has a text-to-image script: an init image, mask or ControlNet cannot be combined with it. */
fun sdDglPhotoMakerModeBlocked(hasInitImage: Boolean, hasMask: Boolean, hasControl: Boolean): Boolean =
    hasInitImage || hasMask || hasControl

/** True for a PhotoMaker v1 file name (same rule as the DGL router); v1 has no DGL script. */
fun sdPhotoMakerFileIsV1(path: String): Boolean {
    val name = File(path).name
    return name.contains("v1", ignoreCase = true) && !name.contains("v2", ignoreCase = true)
}

enum class SdDglPhotoMakerInputIssue { V1_MODEL, MISSING_EMBEDDING, MISSING_ID_IMAGES }

/** First reason a selected PhotoMaker cannot launch as a DGL script, or null. */
fun sdDglPhotoMakerInputBlock(
    photoMakerPath: String?,
    embeddingPath: String?,
    idImagesDir: String?
): SdDglPhotoMakerInputIssue? = when {
    photoMakerPath.isNullOrBlank() -> null
    sdPhotoMakerFileIsV1(photoMakerPath) -> SdDglPhotoMakerInputIssue.V1_MODEL
    embeddingPath.isNullOrBlank() -> SdDglPhotoMakerInputIssue.MISSING_EMBEDDING
    idImagesDir.isNullOrBlank() -> SdDglPhotoMakerInputIssue.MISSING_ID_IMAGES
    else -> null
}

const val SD_DGL_MAX_REFERENCE_IMAGES = 10

/** Reference-image options need a standalone diffusion model and at most 10 references; null when fine. */
fun sdDglRefImageBlock(mainLayout: SdMainLayout?, referenceCount: Int): String? = when {
    mainLayout != null && mainLayout != SdMainLayout.STANDALONE_DIFFUSION -> "layout"
    referenceCount > SD_DGL_MAX_REFERENCE_IMAGES -> "more than $SD_DGL_MAX_REFERENCE_IMAGES references"
    else -> null
}

/** Video inputs that `rejectUnsupportedVideoInputs` refuses when a DGL-only option routes the job to DGL. */
enum class VideoDglBlocker { HIRES, VACE_UNCOND, CONTROL, REFERENCE_INPUTS }

/**
 * Which side of the video DGL conflict is active. [triggers] is true when a DGL-only option (SLG, high-noise
 * guidance, motion module, IP-Adapter, AnimateDiff) is set; [blockers] are the inputs DGL cannot express.
 * The high-noise image cfg is never a trigger: it has no DGL form at all ([highNoiseImgCfg]).
 */
data class VideoDglConflict(
    val triggers: Boolean,
    val blockers: Set<VideoDglBlocker>,
    val highNoiseImgCfg: Boolean,
    val namedSigmas: Boolean
) {
    /** Blocker controls get disabled: DGL is needed and nothing blocking is set yet. */
    val disableBlockers: Boolean get() = triggers && blockers.isEmpty()

    /** DGL-triggering controls get disabled: a blocker is set and no trigger is. */
    val disableTriggers: Boolean get() = !triggers && blockers.isNotEmpty()

    /** Both sides are already set (an old draft): nothing is disabled so the user can fix it. */
    val inConflict: Boolean get() = triggers && blockers.isNotEmpty()
}

fun videoDglTriggered(o: VideoRuntimeOptions): Boolean {
    val c = o.videoComponents
    return o.videoFamily == SdVideoFamily.ANIMATEDIFF ||
        !c.motionModulePath.isNullOrBlank() || !c.ipAdapterPath.isNullOrBlank() ||
        o.slgScale != null || o.skipLayers.isNotBlank() || o.highNoiseCfgScale != null ||
        o.highNoiseSamplingMethod != null || o.highNoiseGuidance != null || o.highNoiseSlgScale != null ||
        o.highNoiseSkipLayerStart != null || o.highNoiseSkipLayerEnd != null ||
        o.highNoiseSkipLayers.isNotBlank() || o.highNoiseEta != null
}

/** True when `--sigmas` is a named preset (not a numeric list), which has no DGL form. */
fun videoSigmasAreNamedPreset(raw: String): Boolean {
    val body = raw.trim().removePrefix("[").removeSuffix("]").trim()
    if (body.isEmpty()) return false
    return body.split(',').any { it.trim().toDoubleOrNull()?.let(Double::isFinite) != true }
}

/** Pure mirror of `rejectUnsupportedVideoInputs` plus the high-noise image cfg and named sigmas checks. */
fun videoDglConflict(o: VideoRuntimeOptions): VideoDglConflict {
    val c = o.videoComponents
    val i = o.videoInputs
    val blockers = buildSet {
        if (o.hires.enabled) add(VideoDglBlocker.HIRES)
        if (o.vaceStrength != null || !c.uncondDiffusionModelPath.isNullOrBlank()) add(VideoDglBlocker.VACE_UNCOND)
        if (!c.controlNetPath.isNullOrBlank() || !i.controlImagePath.isNullOrBlank() ||
            !i.controlVideoPath.isNullOrBlank()
        ) add(VideoDglBlocker.CONTROL)
        if (i.referenceImages.any(String::isNotBlank) || i.referenceVideos.any(String::isNotBlank) ||
            i.referenceAudios.any(String::isNotBlank)
        ) add(VideoDglBlocker.REFERENCE_INPUTS)
    }
    val triggers = videoDglTriggered(o)
    return VideoDglConflict(
        triggers = triggers,
        blockers = blockers,
        highNoiseImgCfg = o.highNoiseImgCfgScale != null,
        namedSigmas = triggers && videoSigmasAreNamedPreset(o.sigmas)
    )
}
