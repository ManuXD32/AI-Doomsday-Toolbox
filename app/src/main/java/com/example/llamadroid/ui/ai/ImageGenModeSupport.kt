package com.example.llamadroid.ui.ai

import com.example.llamadroid.data.db.ModelEntity
import com.example.llamadroid.sd.SdMainLayout
import com.example.llamadroid.sd.SdModelFamily
import com.example.llamadroid.sd.dgl.SdDglFeature
import com.example.llamadroid.sd.dgl.sdDglFeatureCombinationBlock
import com.example.llamadroid.sd.dgl.sdDglFeatureFamilyBlock
import com.example.llamadroid.sd.dgl.sdDglPhotoMakerInputBlock
import com.example.llamadroid.sd.dgl.sdDglPhotoMakerModeBlocked
import com.example.llamadroid.sd.dgl.sdDglRefImageBlock

internal const val IMAGE_GEN_MODE_TXT2IMG = 0
internal const val IMAGE_GEN_MODE_IMG2IMG = 1
internal const val IMAGE_GEN_MODE_UPSCALE = 2
internal const val IMAGE_GEN_MODE_INPAINT = 3
internal const val IMAGE_GEN_MODE_ADETAILER = 4

/** The two deliberate ADetailer workflows supported by the native CLI. */
internal enum class ADetailerInputMode {
    EXISTING_IMAGE,
    GENERATED_IMAGE;

    companion object {
        fun fromStoredValue(value: String?): ADetailerInputMode =
            entries.firstOrNull { it.name == value } ?: EXISTING_IMAGE
    }
}

/**
 * A user-facing operation is more precise than the underlying sd.cpp mode. Inpaint uses
 * img_gen, existing-image ADetailer uses the dedicated mode, and generated ADetailer uses
 * img_gen plus detector flags.
 */
internal enum class ImageGenOperation {
    CREATE,
    TRANSFORM,
    UPSCALE,
    INPAINT,
    ADETAILER_EXISTING,
    ADETAILER_GENERATED
}

internal fun resolveImageGenOperation(
    selectedMode: Int,
    adetailerInputMode: ADetailerInputMode = ADetailerInputMode.EXISTING_IMAGE
): ImageGenOperation = when (selectedMode) {
    IMAGE_GEN_MODE_IMG2IMG -> ImageGenOperation.TRANSFORM
    IMAGE_GEN_MODE_UPSCALE -> ImageGenOperation.UPSCALE
    IMAGE_GEN_MODE_INPAINT -> ImageGenOperation.INPAINT
    IMAGE_GEN_MODE_ADETAILER -> when (adetailerInputMode) {
        ADetailerInputMode.EXISTING_IMAGE -> ImageGenOperation.ADETAILER_EXISTING
        ADetailerInputMode.GENERATED_IMAGE -> ImageGenOperation.ADETAILER_GENERATED
    }
    else -> ImageGenOperation.CREATE
}

internal enum class ImageGenReadinessIssue {
    MODEL,
    PROMPT,
    SOURCE_IMAGE,
    MASK,
    DETECTOR,
    FAMILY_SUPPORT,
    REQUIRED_COMPONENTS,
    /** Two or more DGL-only features are on at once (docs/sd-dgl.md "Not expressible"). */
    FEATURE_COMBINATION,
    /** PhotoMaker is v1 or lacks its ID embedding / ID images folder. */
    PHOTOMAKER_INPUTS,
    /** Reference-image options need a standalone diffusion model and at most 10 references. */
    REF_IMAGE_LAYOUT
}

internal data class ImageGenReadiness(
    val issues: Set<ImageGenReadinessIssue>,
    /** True when a DGL-only feature other than skip-layer guidance is already selected (SLG cannot join it). */
    val otherDglFeatureActive: Boolean = false
) {
    val isReady: Boolean get() = issues.isEmpty()
}

/** Pure input contract shared by the CTA and the launch dispatcher. */
internal data class ImageGenReadinessInput(
    val operation: ImageGenOperation,
    val hasReadableModel: Boolean,
    val hasPrompt: Boolean,
    val hasReadableSourceImage: Boolean,
    val hasReadableMask: Boolean,
    val hasReadableDetector: Boolean,
    val supportsTxt2Img: Boolean,
    val supportsImg2Img: Boolean,
    val hasRequiredComponents: Boolean,
    /** DGL-only features the request would use; each is checked against the model family. */
    val dglFeatures: Set<SdDglFeature> = emptySet(),
    val family: SdModelFamily? = null,
    val variant: String? = null,
    val mainLayout: SdMainLayout? = null,
    /** Raw option state the DGL gates are derived from; null keeps only [dglFeatures] (tests, legacy callers). */
    val dglGates: ImageGenDglGateInput? = null
)

/** Raw UI state behind the DGL "not expressible" gates, resolved with the operation in [resolveImageGenReadiness]. */
internal data class ImageGenDglGateInput(
    val ipAdapterEnabled: Boolean,
    val photoMakerPath: String?,
    val options: SdDglImageOptions,
    /** Source image plus reference images currently selected. */
    val referenceCount: Int
)

/** PhotoMaker has only a text-to-image DGL script, so its picker and inputs exist only in that mode. */
internal fun imageGenPhotoMakerAllowed(selectedMode: Int, controlNetEnabled: Boolean): Boolean =
    !sdDglPhotoMakerModeBlocked(
        hasInitImage = selectedMode == IMAGE_GEN_MODE_IMG2IMG || selectedMode == IMAGE_GEN_MODE_ADETAILER,
        hasMask = selectedMode == IMAGE_GEN_MODE_INPAINT,
        hasControl = controlNetEnabled && selectedMode == IMAGE_GEN_MODE_IMG2IMG
    )

/** DGL features implied by the current operation and option toggles. */
internal fun imageGenDglFeatures(
    operation: ImageGenOperation,
    ipAdapterEnabled: Boolean,
    photoMakerSelected: Boolean,
    slgEnabled: Boolean,
    refOptionsActive: Boolean = false
): Set<SdDglFeature> = buildSet {
    if (operation == ImageGenOperation.UPSCALE) return@buildSet
    val detail = operation == ImageGenOperation.ADETAILER_EXISTING || operation == ImageGenOperation.ADETAILER_GENERATED
    if (detail) add(SdDglFeature.ADETAILER)
    // The IP-Adapter card is hidden (and its config dropped) in inpaint and ADetailer.
    if (ipAdapterEnabled && !detail && operation != ImageGenOperation.INPAINT) add(SdDglFeature.IP_ADAPTER)
    if (refOptionsActive) add(SdDglFeature.REF_IMAGE)
    if (photoMakerSelected) add(SdDglFeature.PHOTOMAKER)
    if (slgEnabled) add(SdDglFeature.SLG)
}

internal fun resolveImageGenReadiness(input: ImageGenReadinessInput): ImageGenReadiness {
    val issues = linkedSetOf<ImageGenReadinessIssue>()
    if (!input.hasReadableModel) issues += ImageGenReadinessIssue.MODEL
    if (!input.hasRequiredComponents) issues += ImageGenReadinessIssue.REQUIRED_COMPONENTS

    when (input.operation) {
        ImageGenOperation.CREATE -> {
            if (!input.hasPrompt) issues += ImageGenReadinessIssue.PROMPT
            if (!input.supportsTxt2Img) issues += ImageGenReadinessIssue.FAMILY_SUPPORT
        }
        ImageGenOperation.TRANSFORM -> {
            if (!input.hasPrompt) issues += ImageGenReadinessIssue.PROMPT
            if (!input.hasReadableSourceImage) issues += ImageGenReadinessIssue.SOURCE_IMAGE
            if (!input.supportsImg2Img) issues += ImageGenReadinessIssue.FAMILY_SUPPORT
        }
        ImageGenOperation.UPSCALE -> {
            if (!input.hasReadableSourceImage) issues += ImageGenReadinessIssue.SOURCE_IMAGE
        }
        ImageGenOperation.INPAINT -> {
            if (!input.hasPrompt) issues += ImageGenReadinessIssue.PROMPT
            if (!input.hasReadableSourceImage) issues += ImageGenReadinessIssue.SOURCE_IMAGE
            if (!input.hasReadableMask) issues += ImageGenReadinessIssue.MASK
            if (!input.supportsImg2Img) issues += ImageGenReadinessIssue.FAMILY_SUPPORT
        }
        ImageGenOperation.ADETAILER_EXISTING -> {
            if (!input.hasPrompt) issues += ImageGenReadinessIssue.PROMPT
            if (!input.hasReadableSourceImage) issues += ImageGenReadinessIssue.SOURCE_IMAGE
            if (!input.hasReadableDetector) issues += ImageGenReadinessIssue.DETECTOR
            if (!input.supportsImg2Img) issues += ImageGenReadinessIssue.FAMILY_SUPPORT
        }
        ImageGenOperation.ADETAILER_GENERATED -> {
            if (!input.hasPrompt) issues += ImageGenReadinessIssue.PROMPT
            if (!input.hasReadableDetector) issues += ImageGenReadinessIssue.DETECTOR
            if (!input.supportsTxt2Img) issues += ImageGenReadinessIssue.FAMILY_SUPPORT
        }
    }
    val gates = input.dglGates
    val features = if (gates == null) input.dglFeatures else input.dglFeatures + imageGenDglFeatures(
        input.operation, gates.ipAdapterEnabled, gates.photoMakerPath != null, gates.options.slgEnabled,
        refOptionsActive = input.family in sdDglReferenceEditFamilies && gates.options.hasRefImageOptions()
    )
    if (sdDglFeatureCombinationBlock(features) != null) issues += ImageGenReadinessIssue.FEATURE_COMBINATION
    if (gates != null && SdDglFeature.PHOTOMAKER in features &&
        sdDglPhotoMakerInputBlock(gates.photoMakerPath, gates.options.embeddingPath, gates.options.idImagesDir) != null
    ) issues += ImageGenReadinessIssue.PHOTOMAKER_INPUTS
    if (SdDglFeature.REF_IMAGE in features &&
        sdDglRefImageBlock(input.mainLayout, gates?.referenceCount ?: 0) != null
    ) issues += ImageGenReadinessIssue.REF_IMAGE_LAYOUT
    if (input.hasReadableModel && features.any {
            sdDglFeatureFamilyBlock(it, input.family, input.variant, input.mainLayout) != null
        }
    ) {
        issues += ImageGenReadinessIssue.FAMILY_SUPPORT
    }
    return ImageGenReadiness(issues, features.any { it != SdDglFeature.SLG })
}

internal fun resolveInitialImageGenMode(targetScreen: String?): Int {
    return when (targetScreen) {
        "imagegen_upscale" -> 2
        "imagegen_img2img" -> 1
        else -> 0
    }
}

internal fun resolveImageGenActiveModels(
    selectedMode: Int,
    generationModels: List<ModelEntity>,
    upscalerModels: List<ModelEntity>
): List<ModelEntity> {
    return if (selectedMode == 2) upscalerModels else generationModels
}

internal fun resolveImageGenSelectedMainModel(
    selectedMode: Int,
    selectedModelPath: String?,
    generationModels: List<ModelEntity>
): ModelEntity? {
    if (selectedMode == 2) return null
    return generationModels.firstOrNull { it.path == selectedModelPath }
}

internal fun hasValidImageGenSelection(
    selectedMode: Int,
    selectedModelPath: String?,
    generationModels: List<ModelEntity>,
    upscalerModels: List<ModelEntity>
): Boolean {
    if (selectedModelPath == null) return false
    return when (selectedMode) {
        2 -> upscalerModels.any { it.path == selectedModelPath }
        else -> generationModels.any { it.path == selectedModelPath }
    }
}

internal fun normalizeImageGenSelectionForMode(
    targetMode: Int,
    currentSelectedModelPath: String?,
    generationModels: List<ModelEntity>,
    upscalerModels: List<ModelEntity>
): String? {
    val targetModels = resolveImageGenActiveModels(
        selectedMode = targetMode,
        generationModels = generationModels,
        upscalerModels = upscalerModels
    )
    return currentSelectedModelPath?.takeIf { path ->
        targetModels.any { it.path == path }
    }
}
