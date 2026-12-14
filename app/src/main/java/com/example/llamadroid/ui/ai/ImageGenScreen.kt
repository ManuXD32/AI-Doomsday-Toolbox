package com.example.llamadroid.ui.ai

import com.example.llamadroid.prompt.rewrite.PromptRewriteTarget
import com.example.llamadroid.ui.ai.promptrewrite.PromptRewriteRow
import com.example.llamadroid.ui.ai.promptrewrite.sdImageRewriteMode
import com.example.llamadroid.ui.ai.promptrewrite.sdRewriteContext
import com.example.llamadroid.ui.walkthrough.WalkthroughAlertDialog as AlertDialog
import com.example.llamadroid.ui.walkthrough.LocalWalkthroughTargets
import com.example.llamadroid.ui.walkthrough.WalkthroughScrollOwner
import com.example.llamadroid.ui.walkthrough.walkthroughTarget
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.data.db.ModelEntity
import com.example.llamadroid.data.db.ModelType
import com.example.llamadroid.data.db.SD_CAPABILITY_IMG2IMG
import com.example.llamadroid.data.db.SD_CAPABILITY_TXT2IMG
import com.example.llamadroid.data.db.parseSdCapabilities
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.data.binary.BinaryRepository
import com.example.llamadroid.sd.SdCacheArchitecture
import com.example.llamadroid.sd.SdComponentRole
import com.example.llamadroid.sd.SdImageInputMode
import com.example.llamadroid.sd.SdImageDefaults
import com.example.llamadroid.sd.SdLoraApplyMode
import com.example.llamadroid.sd.SdLoraSpec
import com.example.llamadroid.sd.sdInstalledLcmLoraPath
import com.example.llamadroid.sd.sdLoraStackForDefaults
import com.example.llamadroid.sd.toJsonArray
import com.example.llamadroid.sd.toSdLoraSpecs
import com.example.llamadroid.data.model.SdWorkflowOperation
import com.example.llamadroid.data.model.SdWorkflowPreset
import com.example.llamadroid.data.model.SdWorkflowPresetCatalog
import com.example.llamadroid.data.model.SdWorkflowSelection
import com.example.llamadroid.data.model.installedSdCuratedModel
import com.example.llamadroid.data.model.evaluateSdWorkflowGate
import com.example.llamadroid.data.model.verifySdCuratedFilePayloadCached
import com.example.llamadroid.data.model.ModelRepository
import com.example.llamadroid.sd.SdParamsBackendMode
import com.example.llamadroid.sd.SdActiveRunComponents
import com.example.llamadroid.sd.forArtifact
import com.example.llamadroid.sd.paramsModules
import com.example.llamadroid.sd.resolveSdParamsBackendProfile
import com.example.llamadroid.sd.resolveSdParamsBackendProfileForArtifacts
import com.example.llamadroid.sd.SdRuntimeBackendMode
import com.example.llamadroid.sd.SdMainLayout
import com.example.llamadroid.sd.sdBundleSigmasFor
import com.example.llamadroid.sd.isSdImageMainModel
import com.example.llamadroid.sd.resolveSdFamilySpec
import com.example.llamadroid.sd.resolveSdPipeline
import com.example.llamadroid.sd.resolvedSdFamily
import com.example.llamadroid.sd.sdArtifactInspection
import com.example.llamadroid.service.*
import com.example.llamadroid.onnx.OnnxBackgroundRemovalConfig
import com.example.llamadroid.onnx.OnnxBackgroundRemovalStorage
import com.example.llamadroid.ui.navigation.Screen
import com.example.llamadroid.ui.settings.SdEngineRow
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.example.llamadroid.R
import com.example.llamadroid.ui.components.DraftLongTextField
import com.example.llamadroid.ui.components.SliderWithInput
import com.example.llamadroid.ui.components.IntSliderWithInput
import com.example.llamadroid.ui.components.SdSchedulerPicker
import com.example.llamadroid.ui.components.AppScrollableTabRow
import com.example.llamadroid.ui.components.AppScreenScaffold
import com.example.llamadroid.ui.components.AppAdvancedSection
import com.example.llamadroid.ui.components.AppStateKind
import com.example.llamadroid.ui.components.AppStatePanel
import com.example.llamadroid.ui.components.AppTaskActionFooter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.llamadroid.media.buildGeneratedMediaDetailLines
import com.example.llamadroid.ui.distributed.sd.SdGeneratedMediaParameterLine
import java.io.File
import java.text.SimpleDateFormat
import java.util.*



/** Immutable token used to reject work that completes after the user changes the source selection. */
internal data class ImageGenSourceSelectionGeneration(val value: Long = 0L) {
    fun next(): ImageGenSourceSelectionGeneration = copy(value = value + 1L)

    fun accepts(captured: ImageGenSourceSelectionGeneration): Boolean = this == captured
}

internal fun shouldDeleteImageGenRemovedPrimary(removedPath: String?, promotedPath: String?): Boolean =
    removedPath != null && removedPath != promotedPath

/**
 * Image Generation Screen using stable-diffusion.cpp
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ImageGenScreen(
    navController: NavController,
    initialMode: Int = 0,
    initialTab: String = "create"
) {
    val context = LocalContext.current
    val walkthroughTargets = LocalWalkthroughTargets.current
    val resources = LocalResources.current
    val settingsRepo = remember { SettingsRepository(context) }
    val restoredDraft = remember { settingsRepo.imageGenerationDraft() }
    val requestedInitialMode = initialMode.takeIf {
        it in IMAGE_GEN_MODE_TXT2IMG..IMAGE_GEN_MODE_ADETAILER
    } ?: IMAGE_GEN_MODE_TXT2IMG
    val restoredInitialMode = restoredDraft?.optInt("mode", IMAGE_GEN_MODE_TXT2IMG)
        ?.takeIf { it in IMAGE_GEN_MODE_TXT2IMG..IMAGE_GEN_MODE_ADETAILER }
        ?: IMAGE_GEN_MODE_TXT2IMG
    val effectiveInitialMode = if (requestedInitialMode != IMAGE_GEN_MODE_TXT2IMG) {
        requestedInitialMode
    } else {
        restoredInitialMode
    }

    // Keep Enlarge inside the canonical Image Generation route, but render its smaller dedicated
    // pane. The monolithic diffusion pane exceeds a Compose runtime/compiler edge case when its
    // upscaler-only branch is entered, while the dedicated pane uses the same service/state model
    // without corrupting the slot table.
    if (effectiveInitialMode == IMAGE_GEN_MODE_UPSCALE) {
        LegacyUpscaleScreen(navController)
        return
    }

    val startupGuard = rememberAiJobStartupGuard()
    val db = remember { AppDatabase.getDatabase(context) }
    val modelRepository = remember { ModelRepository(context, db.modelDao()) }
    val binaryRepo = remember { BinaryRepository(context) }
    val batteryGateState = rememberBatteryOptimizationGateState()
    val keepScreenAwakeDuringGeneration by settingsRepo.keepScreenAwakeDuringGeneration.collectAsState()
    val sdVaeTiling by settingsRepo.sdVaeTiling.collectAsState()
    val sdVaeTileOverlap by settingsRepo.sdVaeTileOverlap.collectAsState()
    val sdVaeTileSize by settingsRepo.sdVaeTileSize.collectAsState()
    val sdVaeRelativeTileSize by settingsRepo.sdVaeRelativeTileSize.collectAsState()
    val sdTensorTypeRules by settingsRepo.sdTensorTypeRules.collectAsState()
    val sdMaxCpuRamEnabled by settingsRepo.sdMaxCpuRamEnabled.collectAsState()
    val sdMaxCpuRamGiB by settingsRepo.sdMaxCpuRamGiB.collectAsState()
    val selectedSdNativeBinary by settingsRepo.stableDiffusionNativeBinarySelection.collectAsState()
    val scope = rememberCoroutineScope()
    val queueRepository = remember(context) { GenerationQueueRepository(context) }
    val queueRunning by GenerationQueueRuntime.active.collectAsState()
    val queuePendingCount by queueRepository.pendingCountFlow.collectAsState(initial = 0)

    // Available SD models - Classic checkpoints (SD1.5/SDXL)
    val sdCheckpoints by db.modelDao().getModelsByType(ModelType.SD_CHECKPOINT)
        .collectAsState(initial = emptyList())

    // Image family main/component models
    val fluxDiffusionModels by db.modelDao().getModelsByType(ModelType.SD_DIFFUSION)
        .collectAsState(initial = emptyList())
    val vaeModels by db.modelDao().getModelsByType(ModelType.SD_VAE)
        .collectAsState(initial = emptyList())
    val clipLModels by db.modelDao().getModelsByType(ModelType.SD_CLIP_L)
        .collectAsState(initial = emptyList())
    val clipGModels by db.modelDao().getModelsByType(ModelType.SD_CLIP_G)
        .collectAsState(initial = emptyList())
    val t5xxlModels by db.modelDao().getModelsByType(ModelType.SD_T5XXL)
        .collectAsState(initial = emptyList())
    val taeModels by db.modelDao().getModelsByType(ModelType.SD_TAE)
        .collectAsState(initial = emptyList())
    val controlNetModels by db.modelDao().getModelsByType(ModelType.SD_CONTROLNET)
        .collectAsState(initial = emptyList())
    val loraModels by db.modelDao().getModelsByType(ModelType.SD_LORA)
        .collectAsState(initial = emptyList())
    val textualInversionModels by db.modelDao()
        .getModelsByType(ModelType.SD_TEXTUAL_INVERSION)
        .collectAsState(initial = emptyList())
    val photoMakerModels by db.modelDao().getModelsByType(ModelType.SD_PHOTOMAKER)
        .collectAsState(initial = emptyList())
    val clipVisionModels by db.modelDao().getModelsByType(ModelType.SD_CLIP_VISION)
        .collectAsState(initial = emptyList())
    val ipAdapterModels by db.modelDao().getModelsByType(ModelType.SD_IP_ADAPTER)
        .collectAsState(initial = emptyList())
    val adetailerModels by db.modelDao().getModelsByType(ModelType.SD_ADETAILER)
        .collectAsState(initial = emptyList())
    val compatibleAdetailerModels = remember(adetailerModels) {
        adetailerModels.filter { model -> isCompatibleSdADetailerDetector(File(model.path)) }
    }
    val backgroundRemovalModels by db.modelDao().getModelsByType(ModelType.ONNX_BACKGROUND_REMOVAL)
        .collectAsState(initial = emptyList())
    val imageSupportModels by db.modelDao().getModelsByTypes(
        listOf(ModelType.LLM, ModelType.SD_LLM, ModelType.VISION_PROJECTOR, ModelType.MMPROJ)
    )
        .collectAsState(initial = emptyList())

    // Available upscaler models
    val upscalerModels by db.modelDao().getModelsByType(ModelType.SD_UPSCALER)
        .collectAsState(initial = emptyList())

    val selectedModeState = remember(initialMode) {
        mutableIntStateOf(effectiveInitialMode)
    }
    var selectedMode by selectedModeState
    val imageGenerationModeOrder = remember {
        listOf(
            IMAGE_GEN_MODE_TXT2IMG,
            IMAGE_GEN_MODE_IMG2IMG,
            IMAGE_GEN_MODE_INPAINT,
            IMAGE_GEN_MODE_ADETAILER,
            IMAGE_GEN_MODE_UPSCALE
        )
    }
    // Start the horizontal mode list at the externally requested item. In particular, this
    // avoids scheduling an initial animated scroll while the Enlarge pane is being subcomposed
    // for the first frame, which can corrupt the nested lazy-list composition on a cold launch.
    // The previous chip stays fully visible so the row never opens with a chip cut at the left edge.
    val modeRowState = rememberLazyListState(
        initialFirstVisibleItemIndex = (imageGenerationModeOrder.indexOf(selectedMode) - 1).coerceAtLeast(0)
    )
    LaunchedEffect(selectedMode) {
        (imageGenerationModeOrder.indexOf(selectedMode) - 1).coerceAtLeast(0)
            .takeIf { imageGenerationModeOrder.indexOf(selectedMode) >= 0 && it != modeRowState.firstVisibleItemIndex }
            ?.let { modeRowState.animateScrollToItem(it) }
    }
    val selectedWorkflowPresetIdState = remember { mutableStateOf(restoredDraft?.optString("workflowPreset").orEmpty().ifBlank { null }) }
    var selectedWorkflowPresetId by selectedWorkflowPresetIdState
    var workflowHashVerificationFinished by remember { mutableStateOf(false) }

    // Capability probing runs off the UI thread so the workflow gate can use the
    // actual installed binary without making the picker or Generate button stall.
    var workflowBinaryCapabilities by remember { mutableStateOf<SdBinaryCapabilities?>(null) }
    LaunchedEffect(selectedSdNativeBinary) {
        workflowBinaryCapabilities = null
        workflowBinaryCapabilities = withContext(Dispatchers.IO) {
            binaryRepo.getSdBinary()?.let { binary ->
                probeSdBinaryCapabilities(context, binary, binaryRepo)
            }
        }
    }

    // Combined model list for selection (checkpoints + FLUX diffusion)
    val allGenerationModels = (sdCheckpoints + fluxDiffusionModels)
        .filter { it.isSdImageMainModel() }
    // UI State
    val selectedGenerationModelPathState = remember { mutableStateOf(restoredDraft?.optString("model").orEmpty().ifBlank { null }) }
    var selectedGenerationModelPath by selectedGenerationModelPathState
    val selectedUpscalerModelPathState = remember { mutableStateOf(restoredDraft?.optString("upscaler").orEmpty().ifBlank { null }) }
    var selectedUpscalerModelPath by selectedUpscalerModelPathState
    val promptState = remember { mutableStateOf(restoredDraft?.optString("prompt").orEmpty()) }
    var prompt by promptState
    val negativePromptState = remember { mutableStateOf(restoredDraft?.optString("negativePrompt").orEmpty()) }
    var negativePrompt by negativePromptState
    val widthState = remember { mutableIntStateOf(restoredDraft?.optInt("width", 512) ?: 512) }
    var width by widthState
    val heightState = remember { mutableIntStateOf(restoredDraft?.optInt("height", 512) ?: 512) }
    var height by heightState
    val showAdvancedState = remember { mutableStateOf((restoredDraft?.optBoolean("advanced", false) ?: false) || com.example.llamadroid.ui.components.advancedSectionExpandedPref(context, "image_gen_advanced")) }
    var showAdvanced by showAdvancedState
    val showInfoDialogState = remember { mutableStateOf(false) }

    // Family component selections
    val selectedVaePathState = remember { mutableStateOf(restoredDraft?.optString("vae").orEmpty().ifBlank { null }) }
    var selectedVaePath by selectedVaePathState
    val selectedTaePathState = remember { mutableStateOf(restoredDraft?.optString("tae").orEmpty().ifBlank { null }) }
    var selectedTaePath by selectedTaePathState
    val selectedClipLPathState = remember { mutableStateOf(restoredDraft?.optString("clipL").orEmpty().ifBlank { null }) }
    var selectedClipLPath by selectedClipLPathState
    val selectedClipGPathState = remember { mutableStateOf(restoredDraft?.optString("clipG").orEmpty().ifBlank { null }) }
    var selectedClipGPath by selectedClipGPathState
    val selectedT5xxlPathState = remember { mutableStateOf(restoredDraft?.optString("t5").orEmpty().ifBlank { null }) }
    var selectedT5xxlPath by selectedT5xxlPathState
    val selectedLlmPathState = remember { mutableStateOf(restoredDraft?.optString("llm").orEmpty().ifBlank { null }) }
    var selectedLlmPath by selectedLlmPathState
    val selectedLlmVisionPathState = remember { mutableStateOf(restoredDraft?.optString("llmVision").orEmpty().ifBlank { null }) }
    var selectedLlmVisionPath by selectedLlmVisionPathState
    val selectedPhotoMakerPathState = remember { mutableStateOf(restoredDraft?.optString("photoMaker").orEmpty().ifBlank { null }) }
    var selectedPhotoMakerPath by selectedPhotoMakerPathState
    val dglOptionsState = remember { mutableStateOf(SdDglImageOptions.fromDraft(restoredDraft)) }
    var dglOptions by dglOptionsState

    val restoredIpAdapterDraft = remember(restoredDraft) {
        restoredDraft
            ?.takeIf { it.has("ipAdapter") }
            ?.readSdIpAdapterDraft()
            ?: settingsRepo.sdIpAdapterLastUsedDraft()?.readSdIpAdapterDraft()
            ?: SdIpAdapterDraftState()
    }
    val ipAdapterEnabledState = remember { mutableStateOf(restoredIpAdapterDraft.enabled) }
    var ipAdapterEnabled by ipAdapterEnabledState
    val selectedIpAdapterPathState = remember { mutableStateOf(restoredIpAdapterDraft.adapterPath) }
    var selectedIpAdapterPath by selectedIpAdapterPathState
    val selectedClipVisionPathState = remember { mutableStateOf(restoredIpAdapterDraft.clipVisionPath) }
    var selectedClipVisionPath by selectedClipVisionPathState
    val ipAdapterReferencePathState = remember {
        mutableStateOf(
            SdIpAdapterReferenceStore.resolveOwnedImagePath(
                context,
                restoredIpAdapterDraft.imagePath
            )
        )
    }
    var ipAdapterReferencePath by ipAdapterReferencePathState
    val ipAdapterStrengthState = remember { mutableFloatStateOf(restoredIpAdapterDraft.strength) }
    var ipAdapterStrength by ipAdapterStrengthState

    // ControlNet settings (optional)
    val controlNetEnabledState = remember { mutableStateOf(restoredDraft?.optBoolean("controlEnabled", false) ?: false) }
    var controlNetEnabled by controlNetEnabledState
    val selectedControlNetPathState = remember { mutableStateOf(restoredDraft?.optString("control").orEmpty().ifBlank { null }) }
    var selectedControlNetPath by selectedControlNetPathState
    val controlStrengthState = remember { mutableFloatStateOf((restoredDraft?.optDouble("controlStrength", 0.9) ?: 0.9).toFloat()) }
    var controlStrength by controlStrengthState

    // LoRA settings (optional)
    val loraEnabledState = remember { mutableStateOf(restoredDraft?.optBoolean("loraEnabled", false) ?: false) }
    var loraEnabled by loraEnabledState
    val selectedLoraPathState = remember { mutableStateOf(restoredDraft?.optString("lora").orEmpty().ifBlank { null }) }
    var selectedLoraPath by selectedLoraPathState
    val loraStrengthState = remember { mutableFloatStateOf((restoredDraft?.optDouble("loraStrength", 1.0) ?: 1.0).toFloat()) }
    var loraStrength by loraStrengthState
    val selectedLoraApplyModeState = remember { mutableStateOf(restoredDraft?.optString("loraApply").orEmpty().let { stored -> SdLoraApplyMode.entries.firstOrNull { it.cliName == stored } }) }
    var selectedLoraApplyMode by selectedLoraApplyModeState
    val restoredLoraStack = remember(restoredDraft) {
        restoredDraft?.optJSONArray("loras")?.toSdLoraSpecs().orEmpty().ifEmpty {
            SdLoraSpec.fromLegacy(
                restoredDraft?.optString("lora").orEmpty().ifBlank { null },
                (restoredDraft?.optDouble("loraStrength", 1.0) ?: 1.0).toFloat()
            )
        }
    }
    val loraStackState = remember(restoredDraft) { mutableStateOf(restoredLoraStack) }
    var loraStack by loraStackState
    val textualInversionEnabledState = remember { mutableStateOf(restoredDraft?.optBoolean("textualEnabled", false) ?: false) }
    var textualInversionEnabled by textualInversionEnabledState
    val selectedTextualInversionPathState = remember {
        mutableStateOf(restoredDraft?.optString("textual").orEmpty().ifBlank { null })
    }
    var selectedTextualInversionPath by selectedTextualInversionPathState
    val flowShiftTextState = remember { mutableStateOf(restoredDraft?.optString("flowShift").orEmpty()) }
    var flowShiftText by flowShiftTextState
    val selectedSchedulerState = remember { mutableStateOf(SdScheduler.fromCliName(restoredDraft?.optString("scheduler"))) }
    var selectedScheduler by selectedSchedulerState
    val diffusionFaEnabledState = remember { mutableStateOf(restoredDraft?.optBoolean("diffusionFa", false) ?: false) }
    var diffusionFaEnabled by diffusionFaEnabledState
    val diffusionConvDirectEnabledState = remember { mutableStateOf(restoredDraft?.optBoolean("diffConv", false) ?: false) }
    var diffusionConvDirectEnabled by diffusionConvDirectEnabledState
    val mmapEnabledState = remember { mutableStateOf(restoredDraft?.optBoolean("mmap", false) ?: false) }
    var mmapEnabled by mmapEnabledState
    val vaeConvDirectEnabledState = remember { mutableStateOf(restoredDraft?.optBoolean("vaeConv", false) ?: false) }
    var vaeConvDirectEnabled by vaeConvDirectEnabledState
    val qwenImageZeroCondTEnabledState = remember { mutableStateOf(restoredDraft?.optBoolean("qwenZero", false) ?: false) }
    var qwenImageZeroCondTEnabled by qwenImageZeroCondTEnabledState
    val chromaDisableDitMaskEnabledState = remember { mutableStateOf(restoredDraft?.optBoolean("chromaMask", false) ?: false) }
    var chromaDisableDitMaskEnabled by chromaDisableDitMaskEnabledState
    val acceleratorPlacement = com.example.llamadroid.service.SdPlacementPolicy.acceleratorDeviceForSelection(selectedSdNativeBinary)
    val textEncoderPlacementState = remember { mutableStateOf(com.example.llamadroid.service.SdPlacementPolicy.normalizeLegacyDevices(restoredDraft?.optString("tePlacement").orEmpty().ifBlank { "cpu" })) }
    var textEncoderPlacement by textEncoderPlacementState
    val diffusionPlacementState = remember { mutableStateOf(com.example.llamadroid.service.SdPlacementPolicy.normalizeLegacyDevices(restoredDraft?.optString("diffusionPlacement").orEmpty().ifBlank { acceleratorPlacement ?: "cpu" })) }
    var diffusionPlacement by diffusionPlacementState
    val vaePlacementExplicitState = remember { mutableStateOf(restoredDraft?.optBoolean("vaePlacementExplicit", false) ?: false) }
    var vaePlacementExplicit by vaePlacementExplicitState
    val vaePlacementState = remember { mutableStateOf(com.example.llamadroid.service.SdPlacementPolicy.restoredVaePlacement(restoredDraft?.optString("vaePlacement"), vaePlacementExplicit, acceleratorPlacement)) }
    var vaePlacement by vaePlacementState
    LaunchedEffect(acceleratorPlacement) {
        if (acceleratorPlacement != null && diffusionPlacement != acceleratorPlacement) {
            diffusionPlacement = acceleratorPlacement
        }
    }

    // Main tab selection: 0 = Generate, 1 = Gallery
    val mainTabStateHolder = rememberSaveableStateHolder()
    val mainTabState = rememberSaveable(initialTab) {
        mutableIntStateOf(if (initialTab.equals("gallery", ignoreCase = true)) 1 else 0)
    }
    var mainTab by mainTabState

    // Gallery filter: 0 = All, 1 = txt2img, 2 = img2img, 3 = upscaled
    val galleryFilterState = remember { mutableIntStateOf(0) }
    val gallerySourceFilterState = remember { mutableIntStateOf(0) }
    val serverImagePaths by db.aiServerDao()
        .observeServerArtifactPathsByType(AiServerArtifactTypes.IMAGE)
        .collectAsState(initial = emptyList())
    val serverImagePathSet = remember(serverImagePaths) { serverImagePaths.toSet() }

    // Image input for img2img/upscale/inpaint and existing-image ADetailer.
    val selectedImageUriState = remember { mutableStateOf<Uri?>(null) }
    var selectedImageUri by selectedImageUriState
    val selectedImagePathState = remember { mutableStateOf(restoredDraft?.optString("input").orEmpty().takeIf { it.isNotBlank() && File(it).canRead() }) }
    var selectedImagePath by selectedImagePathState
    val selectedReferenceImagePathsState = remember(restoredDraft) {
        val references = restoredDraft?.optJSONArray("references")
        mutableStateOf(
            (0 until (references?.length() ?: 0))
                .mapNotNull { index -> references?.optString(index)?.takeIf(String::isNotBlank) }
                .filter { ImageGenReferenceStore.isOwnedReadableFile(context, it) }
                .distinct()
                .take(MAX_IMAGE_GEN_REFERENCE_IMAGES - 1)
        )
    }
    var selectedReferenceImagePaths by selectedReferenceImagePathsState
    val imageResolutionState = remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var imageResolution by imageResolutionState
    LaunchedEffect(selectedImagePath) {
        val path = selectedImagePath ?: return@LaunchedEffect
        if (imageResolution == null) {
            imageResolution = withContext(Dispatchers.IO) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                    bounds.outWidth to bounds.outHeight
                } else null
            }
        }
    }

    // Img2img/inpaint strength
    val strengthState = remember { mutableFloatStateOf((restoredDraft?.optDouble("strength", 0.75) ?: 0.75).toFloat()) }
    var strength by strengthState
    val repairStrengthState = remember { mutableFloatStateOf(restoreRepairStrength(restoredDraft)) }
    var repairStrength by repairStrengthState
    val inpaintCanvasTransformState = remember {
        mutableStateOf(InpaintCanvasTransform.fromStoredValue(restoredDraft?.optString("inpaintTransform")))
    }
    var inpaintCanvasTransform by inpaintCanvasTransformState
    val inpaintMaskPathState = remember { mutableStateOf(restoredDraft?.optString("inpaintMask").orEmpty().takeIf { it.isNotBlank() && File(it).canRead() }) }
    var inpaintMaskPath by inpaintMaskPathState
    val inpaintWorkspaceState = remember {
        mutableStateOf(
            selectedImagePath?.let { source ->
                inpaintMaskPath?.let { mask ->
                    InpaintWorkspaceManager.fromPaths(source, mask, inpaintCanvasTransform)
                }
            }
        )
    }
    var inpaintWorkspace by inpaintWorkspaceState
    val showInpaintMaskEditorState = remember { mutableStateOf(false) }
    var showInpaintMaskEditor by showInpaintMaskEditorState
    val pendingFullInpaintMaskState = remember { mutableStateOf<InpaintMaskRaster?>(null) }
    var pendingFullInpaintMask by pendingFullInpaintMaskState
    val pendingAutoMaskPolarityState = remember { mutableStateOf<InpaintAutoMaskPolarity?>(null) }
    var pendingAutoMaskPolarity by pendingAutoMaskPolarityState
    val pendingAutoMaskGenerationState = remember { mutableStateOf<ImageGenSourceSelectionGeneration?>(null) }
    var pendingAutoMaskGeneration by pendingAutoMaskGenerationState
    val sourceSelectionGenerationState = remember { mutableStateOf(ImageGenSourceSelectionGeneration()) }
    var sourceSelectionGeneration by sourceSelectionGenerationState
    var imagePreparationCount by remember { mutableIntStateOf(0) }
    val selectedAutoMaskModelPathState = remember {
        mutableStateOf(restoredDraft?.optString("inpaintAutoModel").orEmpty().ifBlank { null })
    }
    var selectedAutoMaskModelPath by selectedAutoMaskModelPathState
    val backgroundRemovalState by OnnxBackgroundRemovalStateStore.state.collectAsState()
    LaunchedEffect(backgroundRemovalModels) {
        if (backgroundRemovalModels.none { it.path == selectedAutoMaskModelPath }) {
            selectedAutoMaskModelPath = backgroundRemovalModels.firstOrNull()?.path
        }
    }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            InpaintWorkspaceManager.sweepOrphans(
                context = context,
                referencedWorkspaceIds = setOfNotNull(inpaintWorkspace?.id)
            )
        }
    }
    val inpaintImgCfgScaleState = remember { mutableFloatStateOf((restoredDraft?.optDouble("inpaintImgCfg", 1.5) ?: 1.5).toFloat()) }
    var inpaintImgCfgScale by inpaintImgCfgScaleState
    val adetailerModelPathState = remember { mutableStateOf(restoredDraft?.optString("adModel").orEmpty().ifBlank { null }) }
    var adetailerModelPath by adetailerModelPathState
    val adetailerInputModeState = remember {
        mutableStateOf(ADetailerInputMode.fromStoredValue(restoredDraft?.optString("adInputMode")))
    }
    var adetailerInputMode by adetailerInputModeState
    val adetailerPromptState = remember { mutableStateOf(restoredDraft?.optString("adPrompt").orEmpty()) }
    var adetailerPrompt by adetailerPromptState
    val adetailerNegativePromptState = remember { mutableStateOf(restoredDraft?.optString("adNegativePrompt").orEmpty()) }
    var adetailerNegativePrompt by adetailerNegativePromptState
    val restoredAdetailerLoraStack = remember(restoredDraft) {
        restoredDraft?.optJSONArray("adLoras")?.toSdLoraSpecs().orEmpty()
    }
    val adetailerLoraStackState = remember(restoredDraft) { mutableStateOf(restoredAdetailerLoraStack) }
    var adetailerLoraStack by adetailerLoraStackState
    val adetailerConfidenceState = remember { mutableFloatStateOf((restoredDraft?.optDouble("adConfidence", 0.30) ?: 0.30).toFloat()) }
    var adetailerConfidence by adetailerConfidenceState
    val adetailerDenoisingState = remember { mutableFloatStateOf((restoredDraft?.optDouble("adDenoising", 0.40) ?: 0.40).toFloat()) }
    var adetailerDenoising by adetailerDenoisingState
    val adetailerMaskBlurState = remember { mutableIntStateOf(restoredDraft?.optInt("adMaskBlur", 4) ?: 4) }
    var adetailerMaskBlur by adetailerMaskBlurState
    val adetailerPaddingState = remember { mutableIntStateOf(restoredDraft?.optInt("adPadding", 32) ?: 32) }
    var adetailerPadding by adetailerPaddingState
    val adetailerMaxDetectionsState = remember { mutableIntStateOf(restoredDraft?.optInt("adMaxDetections", 8) ?: 8) }
    var adetailerMaxDetections by adetailerMaxDetectionsState
    val adetailerResizeInputState = remember {
        mutableStateOf(restoredDraft?.optBoolean("adResizeInput", false) ?: false)
    }
    var adetailerResizeInput by adetailerResizeInputState
    val adetailerAdvancedArgsState = remember { mutableStateOf(restoredDraft?.optString("adAdvanced").orEmpty()) }
    var adetailerAdvancedArgs by adetailerAdvancedArgsState

    val workflowInstalledModels = allGenerationModels + vaeModels + compatibleAdetailerModels
    val workflowInstalledModelKey = remember(workflowInstalledModels) {
        workflowInstalledModels.joinToString("|") { model ->
            "${model.path}:${model.sizeBytes}:${File(model.path).lastModified()}"
        }
    }
    LaunchedEffect(selectedWorkflowPresetId, workflowInstalledModelKey) {
        workflowHashVerificationFinished = false
        val preset = selectedWorkflowPresetId?.let(SdWorkflowPresetCatalog::byId)
        if (preset != null) {
            withContext(Dispatchers.IO) {
                preset.files.forEach { file ->
                    file.installedSdCuratedModel(preset.bundle, workflowInstalledModels)
                        ?.let { model ->
                            runCatching {
                                verifySdCuratedFilePayloadCached(file, File(model.path))
                            }
                        }
                }
            }
        }
        workflowHashVerificationFinished = true
    }

    fun applyWorkflowPreset(preset: SdWorkflowPreset) {
        selectedWorkflowPresetId = preset.id
        val installedModels = allGenerationModels + vaeModels + compatibleAdetailerModels
        val installedBase = preset.files.firstOrNull {
            it.modelType == ModelType.SD_CHECKPOINT || it.modelType == ModelType.SD_DIFFUSION
        }?.installedSdCuratedModel(preset.bundle, installedModels)
        val installedDetector = preset.files.firstOrNull { it.modelType == ModelType.SD_ADETAILER }
            ?.installedSdCuratedModel(preset.bundle, installedModels)
        val installedVae = preset.files.firstOrNull { it.modelType == ModelType.SD_VAE }
            ?.installedSdCuratedModel(preset.bundle, installedModels)
        installedBase?.let {
            selectedGenerationModelPath = it.path
        }
        installedDetector?.let {
            adetailerModelPath = it.path
        }
        installedVae?.let {
            selectedVaePath = it.path
        }
        selectedMode = when (preset.operation) {
            SdWorkflowOperation.PRECISION_INPAINTING -> IMAGE_GEN_MODE_INPAINT
            else -> IMAGE_GEN_MODE_ADETAILER
        }
        adetailerMaxDetections = preset.defaultMaxDetections
        adetailerAdvancedArgs = preset.requiredAdvancedArgs
    }

    // Quantization type for --type
    val selectedQuantTypeState = remember { mutableStateOf(restoredDraft?.optString("quant").orEmpty()) }
    var selectedQuantType by selectedQuantTypeState

    // Upscale factor and repeats
    val upscaleFactorState = remember { mutableIntStateOf(restoredDraft?.optInt("upscaleFactor", 2) ?: 2) } // Default 2, will be auto-detected from model
    var upscaleFactor by upscaleFactorState
    val upscaleRepeatsState = remember { mutableIntStateOf(restoredDraft?.optInt("upscaleRepeats", 1) ?: 1) } // User-controlled repeats (1-4)
    var upscaleRepeats by upscaleRepeatsState

    // Threads for generation (user-controlled, -1 = auto)
    val threadsState = remember { mutableIntStateOf(restoredDraft?.optInt("threads", -1) ?: -1) }
    var threads by threadsState

    // E2-008: recompute the factor from the filename whenever the upscaler changes, including draft restore.
    LaunchedEffect(selectedUpscalerModelPath) {
        selectedUpscalerModelPath?.let { sdUpscaleFactorFromFilename(File(it).name) }?.let { upscaleFactor = it }
    }

    // Keep the generation and upscale selections separate so mode switches do not
    // overwrite the last valid choice for the other mode.
    val selectedModelPath = if (selectedMode == 2) {
        selectedUpscalerModelPath
    } else {
        selectedGenerationModelPath
    }
    val modelsForSelectedMode = if (selectedMode == 2) upscalerModels else allGenerationModels
    val selectedMainModel = resolveImageGenSelectedMainModel(
        selectedMode = selectedMode,
        selectedModelPath = selectedGenerationModelPath,
        generationModels = allGenerationModels
    )
    val selectedActiveModel = modelsForSelectedMode.firstOrNull { it.path == selectedModelPath }
    val selectedInspection = selectedMainModel?.sdArtifactInspection()
    // The persisted family is the user's effective selection. Detection is
    // shown separately as evidence and must never silently replace it in the
    // component selectors or launch configuration.
    val selectedFamilyInfo = selectedMainModel?.resolvedSdFamily()
    val selectedFamily = selectedFamilyInfo?.first
    val selectedVariant = selectedFamilyInfo?.second
    val isQwenImage21 = selectedFamily?.storedValue == "qwen_image" && selectedVariant == "2.1"
    val selectedPipeline = selectedMainModel?.let { model ->
        resolveSdPipeline(
            SDConfig(
                modelPath = model.path,
                prompt = "",
                outputPath = "",
                modelFamily = model.sdFamily,
                modelVariant = model.sdVariant,
                modelLayout = model.sdArtifactLayout
                    ?.let(SdMainLayout::fromStoredValue),
                mode = when (selectedMode) {
                    IMAGE_GEN_MODE_IMG2IMG,
                    IMAGE_GEN_MODE_INPAINT -> SDMode.IMG2IMG
                    else -> SDMode.TXT2IMG
                },
                vaePath = selectedVaePath,
                taePath = selectedTaePath,
                clipLPath = selectedClipLPath,
                clipGPath = selectedClipGPath,
                t5xxlPath = selectedT5xxlPath,
                llmPath = selectedLlmPath,
                llmVisionPath = selectedLlmVisionPath,
                photoMakerPath = selectedPhotoMakerPath.takeIf { imageGenPhotoMakerAllowed(selectedMode, controlNetEnabled) }
            ),
            selectedInspection
        )
    }
    val selectedFamilySpec = selectedPipeline?.spec ?: selectedFamily?.let {
        resolveSdFamilySpec(it, selectedVariant)
    }
    val localMaxVramCpuGiB = if (sdMaxCpuRamEnabled) sdMaxCpuRamGiB else ""
    val effectiveCapabilities = run {
        val explicit = selectedMainModel?.sdCapabilities?.parseSdCapabilities().orEmpty()
        when {
            explicit.isNotEmpty() -> explicit
            selectedFamilySpec != null -> selectedFamilySpec.defaultCapabilities.parseSdCapabilities()
            else -> emptySet()
        }
    }
    val supportsTxt2Img = selectedMainModel == null || effectiveCapabilities.contains(SD_CAPABILITY_TXT2IMG)
    val supportsImg2Img = selectedMainModel == null || effectiveCapabilities.contains(SD_CAPABILITY_IMG2IMG)
    val componentRoles = selectedPipeline?.let { pipeline ->
        (pipeline.requiredExternalRoles + pipeline.optionalExternalRoles).toList()
    } ?: selectedFamilySpec?.let { spec ->
        listOf(
            SdComponentRole.VAE,
            SdComponentRole.TAE,
            SdComponentRole.CLIP_L,
            SdComponentRole.CLIP_G,
            SdComponentRole.T5XXL,
            SdComponentRole.LLM,
            SdComponentRole.LLM_VISION,
            SdComponentRole.PHOTOMAKER
        ).filter { it in spec.requiredRoles || it in spec.optionalRoles }
    } ?: emptyList()
    val requiredComponentRoles = selectedPipeline?.requiredExternalRoles
        ?: selectedFamilySpec?.requiredRoles.orEmpty()
    fun candidates(pool: List<ModelEntity>, role: SdComponentRole) =
        imageGenComponentModels(selectedMainModel, pool, role)
    val compatibleVaeModels = candidates(vaeModels, SdComponentRole.VAE)
    val compatibleTaeModels = candidates(taeModels, SdComponentRole.TAE)
    val compatibleClipLModels = candidates(clipLModels, SdComponentRole.CLIP_L)
    val compatibleClipGModels = candidates(clipGModels, SdComponentRole.CLIP_G)
    val compatibleT5xxlModels = candidates(t5xxlModels, SdComponentRole.T5XXL)
    val compatibleLlmModels = candidates(imageSupportModels, SdComponentRole.LLM)
    val compatibleLlmVisionModels = candidates(imageSupportModels, SdComponentRole.LLM_VISION)
    val compatibleControlNetModels = candidates(controlNetModels, SdComponentRole.CONTROLNET)
    val compatibleLoraModels = candidates(loraModels, SdComponentRole.LORA)
    val compatibleTextualInversionModels = filterSdComponents(
        textualInversionModels,
        selectedFamily,
        selectedVariant
    )
    val compatiblePhotoMakerModels = candidates(photoMakerModels, SdComponentRole.PHOTOMAKER)
    val compatibleClipVisionModels = candidates(clipVisionModels, SdComponentRole.CLIP_VISION)
    val compatibleIpAdapterModels = candidates(ipAdapterModels, SdComponentRole.IP_ADAPTER)
    // The run-screen profile is reconstructed from the artifacts that are
    // actually selected. Keep each artifact's own preference scoped to the
    // modules it can own; a VAE must never inherit diffusion/text-encoder
    // assignments merely because it was selected alongside a checkpoint.
    val selectedProfileMainModel = if (selectedMode == IMAGE_GEN_MODE_UPSCALE) {
        selectedActiveModel
    } else {
        selectedMainModel
    }
    val selectedProfileArtifacts = listOf(
        selectedProfileMainModel,
        vaeModels.firstOrNull { it.path == selectedVaePath },
        taeModels.firstOrNull { it.path == selectedTaePath },
        clipLModels.firstOrNull { it.path == selectedClipLPath },
        clipGModels.firstOrNull { it.path == selectedClipGPath },
        t5xxlModels.firstOrNull { it.path == selectedT5xxlPath },
        controlNetModels.firstOrNull { controlNetEnabled && it.path == selectedControlNetPath },
        photoMakerModels.firstOrNull { it.path == selectedPhotoMakerPath },
        clipVisionModels.firstOrNull { ipAdapterEnabled && it.path == selectedClipVisionPath },
        compatibleAdetailerModels.firstOrNull {
            selectedMode == IMAGE_GEN_MODE_ADETAILER && it.path == adetailerModelPath
        }
    )
    val activeSdParamsModules = remember(
        selectedMode,
        selectedProfileMainModel,
        selectedInspection,
        selectedVaePath,
        selectedTaePath,
        selectedClipLPath,
        selectedClipGPath,
        selectedT5xxlPath,
        selectedLlmPath,
        selectedLlmVisionPath,
        selectedPhotoMakerPath,
        controlNetEnabled,
        selectedControlNetPath,
        ipAdapterEnabled,
        selectedIpAdapterPath,
        selectedClipVisionPath,
        adetailerModelPath
    ) {
        val isUpscale = selectedMode == IMAGE_GEN_MODE_UPSCALE
        val inspection = selectedInspection
        val fullModel = selectedProfileMainModel != null && (
            inspection?.artifactLayout == SdMainLayout.FULL_MODEL ||
                SdMainLayout.fromStoredValue(selectedProfileMainModel.sdArtifactLayout) == SdMainLayout.FULL_MODEL
            )
        val bundledTextEncoders = inspection?.let {
            it.containsClipL || it.containsClipG || it.containsT5xxl || it.containsLlm
        } == true || (inspection?.isInspected != true && fullModel)
        val bundledVae = inspection?.containsVae == true || (inspection?.isInspected != true && fullModel)
        SdActiveRunComponents(
            diffusion = !isUpscale && selectedProfileMainModel != null,
            textEncoders = !isUpscale && (
                bundledTextEncoders ||
                    !selectedClipLPath.isNullOrBlank() ||
                    !selectedClipGPath.isNullOrBlank() ||
                    !selectedT5xxlPath.isNullOrBlank() ||
                    !selectedLlmPath.isNullOrBlank() ||
                    !selectedLlmVisionPath.isNullOrBlank()
                ),
            clipVision = !isUpscale && ipAdapterEnabled &&
                (!selectedIpAdapterPath.isNullOrBlank() || !selectedClipVisionPath.isNullOrBlank()),
            vae = !isUpscale && (
                bundledVae || !selectedVaePath.isNullOrBlank() || !selectedTaePath.isNullOrBlank()
                ),
            controlNet = !isUpscale && controlNetEnabled && !selectedControlNetPath.isNullOrBlank(),
            photoMaker = !isUpscale && !selectedPhotoMakerPath.isNullOrBlank(),
            upscaler = isUpscale && selectedProfileMainModel != null,
            detector = !isUpscale && selectedMode == IMAGE_GEN_MODE_ADETAILER &&
                !adetailerModelPath.isNullOrBlank()
        ).paramsModules()
    }
    val profileSelectionIdentity = listOf(
        selectedProfileMainModel,
        selectedVaePath to vaeModels.firstOrNull { it.path == selectedVaePath },
        selectedTaePath to taeModels.firstOrNull { it.path == selectedTaePath },
        selectedClipLPath to clipLModels.firstOrNull { it.path == selectedClipLPath },
        selectedClipGPath to clipGModels.firstOrNull { it.path == selectedClipGPath },
        selectedT5xxlPath to t5xxlModels.firstOrNull { it.path == selectedT5xxlPath },
        selectedControlNetPath to controlNetModels.firstOrNull { it.path == selectedControlNetPath },
        selectedPhotoMakerPath to photoMakerModels.firstOrNull { it.path == selectedPhotoMakerPath },
        selectedClipVisionPath to clipVisionModels.firstOrNull { it.path == selectedClipVisionPath }
    ).joinToString("|") { item ->
        when (item) {
            is ModelEntity -> "${item.path}:${item.sdArtifactLayout.orEmpty()}:loaded"
            is Pair<*, *> -> "${(item.first as? String).orEmpty()}:${(item.second as? ModelEntity)?.path ?: "pending"}"
            else -> "none"
        }
    } + "|controlEnabled=$controlNetEnabled|ipAdapterEnabled=$ipAdapterEnabled" +
        "|detailer=${selectedMode == IMAGE_GEN_MODE_ADETAILER}:${adetailerModelPath.orEmpty()}"
    val supportsIpAdapter = selectedMode != 2 &&
        selectedFamilySpec?.supportsIpAdapter == true
    val supportsLora = selectedMode != 2 &&
        selectedFamilySpec?.optionalRoles?.contains(SdComponentRole.LORA) == true
    val missingRequiredComponents = selectedPipeline?.requiredExternalRoles?.filter { role ->
        when (role) {
            SdComponentRole.VAE -> selectedVaePath.isNullOrBlank()
            SdComponentRole.TAE -> selectedTaePath.isNullOrBlank()
            SdComponentRole.CLIP_L -> selectedClipLPath.isNullOrBlank()
            SdComponentRole.CLIP_G -> selectedClipGPath.isNullOrBlank()
            SdComponentRole.T5XXL -> selectedT5xxlPath.isNullOrBlank()
            SdComponentRole.LLM -> selectedLlmPath.isNullOrBlank()
            SdComponentRole.LLM_VISION -> selectedLlmVisionPath.isNullOrBlank()
            SdComponentRole.PHOTOMAKER -> selectedPhotoMakerPath.isNullOrBlank()
            else -> false
        }
    } ?: selectedFamilySpec?.requiredRoles?.filter { role ->
        when (role) {
            SdComponentRole.VAE -> selectedVaePath.isNullOrBlank()
            SdComponentRole.TAE -> selectedTaePath.isNullOrBlank()
            SdComponentRole.CLIP_L -> selectedClipLPath.isNullOrBlank()
            SdComponentRole.CLIP_G -> selectedClipGPath.isNullOrBlank()
            SdComponentRole.T5XXL -> selectedT5xxlPath.isNullOrBlank()
            SdComponentRole.LLM -> selectedLlmPath.isNullOrBlank()
            SdComponentRole.LLM_VISION -> selectedLlmVisionPath.isNullOrBlank()
            SdComponentRole.PHOTOMAKER -> selectedPhotoMakerPath.isNullOrBlank()
            else -> false
        }
    } ?: emptyList()
    val componentResetNoticeState = remember { mutableStateOf<String?>(null) }
    var componentResetNotice by componentResetNoticeState
    val componentAvailabilityKey = listOf(
        compatibleVaeModels,
        compatibleTaeModels,
        compatibleClipLModels,
        compatibleClipGModels,
        compatibleT5xxlModels,
        compatibleLlmModels,
        compatibleLlmVisionModels,
        compatiblePhotoMakerModels
    ).joinToString("|") { models -> models.joinToString(",") { it.path } }

    // Re-inspect only the selected model. Existing rows from before inspection
    // are upgraded lazily when viewed/selected, never by a startup scan.
    LaunchedEffect(selectedMainModel?.path, selectedMainModel?.sdInspectionVersion) {
        selectedMainModel?.let { model ->
            runCatching { modelRepository.ensureSdArtifactInspection(model) }
        }
    }

    // Family/layout changes can invalidate restored component paths. Clear only
    // incompatible selections and surface exactly what was cleared.
    LaunchedEffect(
        selectedMainModel?.path,
        selectedFamily,
        selectedVariant,
        componentAvailabilityKey
    ) {
        if (selectedMainModel == null || selectedFamily == null) return@LaunchedEffect
        val cleared = mutableListOf<String>()
        fun retain(
            path: String?,
            models: List<ModelEntity>,
            label: String,
            clear: () -> Unit
        ) {
            if (path != null && models.none { it.path == path }) {
                clear()
                cleared += label
            }
        }
        retain(selectedVaePath, compatibleVaeModels, resources.getString(R.string.imagegen_component_vae)) {
            selectedVaePath = null
        }
        retain(selectedTaePath, compatibleTaeModels, resources.getString(R.string.imagegen_component_tae)) {
            selectedTaePath = null
        }
        retain(selectedClipLPath, compatibleClipLModels, resources.getString(R.string.imagegen_component_clip_l)) {
            selectedClipLPath = null
        }
        retain(selectedClipGPath, compatibleClipGModels, resources.getString(R.string.imagegen_component_clip_g)) {
            selectedClipGPath = null
        }
        retain(selectedT5xxlPath, compatibleT5xxlModels, resources.getString(R.string.imagegen_component_t5xxl)) {
            selectedT5xxlPath = null
        }
        retain(selectedLlmPath, compatibleLlmModels, resources.getString(R.string.imagegen_component_llm)) {
            selectedLlmPath = null
        }
        retain(selectedLlmVisionPath, compatibleLlmVisionModels, resources.getString(R.string.imagegen_component_llm_vision)) {
            selectedLlmVisionPath = null
        }
        retain(selectedPhotoMakerPath, compatiblePhotoMakerModels, resources.getString(R.string.imagegen_component_photomaker)) {
            selectedPhotoMakerPath = null
        }
        if (isQwenImage21) {
            if (selectedVaePath.isNullOrBlank()) selectedVaePath = firstMatchPath(selectedMainModel, vaeModels, SdComponentRole.VAE)
            if (selectedLlmPath.isNullOrBlank()) selectedLlmPath = firstMatchPath(selectedMainModel, imageSupportModels, SdComponentRole.LLM)
            if (selectedLlmVisionPath.isNullOrBlank()) {
                selectedLlmVisionPath = firstMatchPath(selectedMainModel, imageSupportModels, SdComponentRole.LLM_VISION)
            }
        }
        if (cleared.isNotEmpty()) {
            componentResetNotice = resources.getString(
                R.string.imagegen_components_cleared,
                cleared.joinToString(", ")
            )
        }
    }

    LaunchedEffect(selectedMainModel?.path, selectedFamily, selectedVariant, compatibleLoraModels) {
        if (!supportsLora || selectedFamily == null || loraStack.isEmpty()) return@LaunchedEffect
        val retained = loraStack.filter { item -> compatibleLoraModels.any { it.path == item.path } }
        if (retained.size != loraStack.size) {
            loraStack = retained
            selectedLoraPath = retained.firstOrNull()?.path
            if (retained.isEmpty()) loraEnabled = false
            componentResetNotice = resources.getString(R.string.imagegen_loras_cleared_incompatible)
        }
    }
    val imagePreparationScope = rememberCoroutineScope()
    val latestSelectedMode by rememberUpdatedState(selectedMode)

    fun beginImagePreparation(replaceSelection: Boolean = false): ImageGenSourceSelectionGeneration {
        if (replaceSelection) sourceSelectionGeneration = sourceSelectionGeneration.next()
        imagePreparationCount += 1
        return sourceSelectionGeneration
    }

    fun finishImagePreparation() {
        imagePreparationCount = (imagePreparationCount - 1).coerceAtLeast(0)
    }

    fun isCurrentSelection(generation: ImageGenSourceSelectionGeneration): Boolean =
        sourceSelectionGeneration.accepts(generation)

    // Check for shared file (from share intent)
    ImageGenSharedImageEffect(
        context = context, selectedModeState = selectedModeState, selectedImageUriState = selectedImageUriState,
        selectedImagePathState = selectedImagePathState, imageResolutionState = imageResolutionState,
        inpaintMaskPathState = inpaintMaskPathState, inpaintWorkspaceState = inpaintWorkspaceState,
        showInpaintMaskEditorState = showInpaintMaskEditorState,
        pendingFullInpaintMaskState = pendingFullInpaintMaskState,
        pendingAutoMaskPolarityState = pendingAutoMaskPolarityState,
        pendingAutoMaskGenerationState = pendingAutoMaskGenerationState,
        imagePreparationScope = imagePreparationScope, beginImagePreparation = ::beginImagePreparation,
        finishImagePreparation = ::finishImagePreparation, isCurrentSelection = ::isCurrentSelection
    )

    // Fullscreen gallery viewer
    val fullscreenImageState = remember { mutableStateOf<File?>(null) }
    val pendingDeleteImageState = remember { mutableStateOf<File?>(null) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = PickImageDocumentContract()
    ) { uri ->
        uri?.let {
            val generation = beginImagePreparation(replaceSelection = true)
            imagePreparationScope.launch {
                val targetMode = latestSelectedMode
                var createdWorkspace: InpaintWorkspace? = null
                try {
                    val prepared: Any = if (targetMode == IMAGE_GEN_MODE_INPAINT) {
                        InpaintWorkspaceManager.create(
                            context = context,
                            sourceUri = it,
                            canvasWidth = width,
                            canvasHeight = height,
                            transform = inpaintCanvasTransform
                        ).also { createdWorkspace = it }
                    } else {
                        prepareImageInputForMode(
                            context = context,
                            uri = it,
                            targetMode = targetMode,
                            tempFileName = "input_image"
                        ) ?: error("Unable to decode image")
                    }
                    if (!isCurrentSelection(generation)) {
                        createdWorkspace?.let { stale ->
                            withContext(Dispatchers.IO) { InpaintWorkspaceManager.delete(stale) }
                        }
                        return@launch
                    }
                    val previousWorkspace = inpaintWorkspace
                    pendingFullInpaintMask = null
                    pendingAutoMaskPolarity = null
                    pendingAutoMaskGeneration = null
                    showInpaintMaskEditor = false
                    if (prepared is InpaintWorkspace) {
                        inpaintWorkspace = prepared
                        inpaintMaskPath = null
                        imageResolution = prepared.canvasWidth to prepared.canvasHeight
                        selectedImagePath = prepared.sourcePath
                        selectedImageUri = it
                    } else {
                        prepared as PreparedImageInput
                        imageResolution = prepared.resolution
                        selectedImagePath = prepared.path
                        selectedImageUri = prepared.uri
                        inpaintWorkspace = null
                        inpaintMaskPath = null
                    }
                    if (previousWorkspace != null && previousWorkspace.id != inpaintWorkspace?.id) {
                        withContext(Dispatchers.IO) { InpaintWorkspaceManager.delete(previousWorkspace) }
                    }
                } catch (failure: CancellationException) {
                    createdWorkspace?.let { stale ->
                        withContext(NonCancellable + Dispatchers.IO) { InpaintWorkspaceManager.delete(stale) }
                    }
                    throw failure
                } catch (failure: Exception) {
                    if (isCurrentSelection(generation)) {
                        android.widget.Toast.makeText(
                            context,
                            imageInputFailureMessage(resources, failure),
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    }
                } finally {
                    finishImagePreparation()
                }
            }
        }
    }

    val referencePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            val generation = beginImagePreparation()
            imagePreparationScope.launch {
                val existingPaths = selectedReferenceImagePaths
                try {
                    val remaining = (MAX_IMAGE_GEN_REFERENCE_IMAGES - 1 - selectedReferenceImagePaths.size)
                        .coerceAtLeast(0)
                    val importedPaths = ImageGenReferenceStore.import(
                        context = context,
                        uris = uris.distinct().take(remaining),
                        existingPaths = existingPaths
                    ).take(MAX_IMAGE_GEN_REFERENCE_IMAGES - 1)
                    if (isCurrentSelection(generation)) {
                        selectedReferenceImagePaths = importedPaths
                    } else {
                        importedPaths.filterNot(existingPaths::contains).forEach { path ->
                            ImageGenReferenceStore.deleteOwned(context, path)
                        }
                    }
                } catch (failure: CancellationException) {
                    throw failure
                } catch (failure: Exception) {
                    if (isCurrentSelection(generation)) {
                        val message = if (failure is ImageGenReferenceTooLargeException) {
                            resources.getString(R.string.imagegen_reference_image_too_large)
                        } else {
                            resources.getString(R.string.imagegen_reference_import_failed)
                        }
                        android.widget.Toast.makeText(
                            context,
                            message,
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    }
                } finally {
                    finishImagePreparation()
                }
            }
        }
    }

    val maskPicker = rememberLauncherForActivityResult(
        contract = PickImageDocumentContract()
    ) { uri ->
        uri?.let {
            val generation = beginImagePreparation()
            val sourcePath = selectedImagePath
            val existingWorkspace = inpaintWorkspace
            imagePreparationScope.launch {
                var createdWorkspace: InpaintWorkspace? = null
                try {
                    val workspace = existingWorkspace ?: sourcePath?.let { selectedSourcePath ->
                        InpaintWorkspaceManager.create(
                            context = context,
                            sourceUri = Uri.fromFile(File(selectedSourcePath)),
                            canvasWidth = width,
                            canvasHeight = height,
                            transform = inpaintCanvasTransform
                        ).also { createdWorkspace = it }
                    } ?: error(resources.getString(R.string.imagegen_inpaint_choose_source_first))
                    val importedWorkspace = InpaintWorkspaceManager.importMask(context, workspace, it)
                    if (!isCurrentSelection(generation) || selectedImagePath != sourcePath) {
                        withContext(Dispatchers.IO) { InpaintWorkspaceManager.delete(importedWorkspace) }
                        return@launch
                    }
                    inpaintWorkspace = importedWorkspace
                    selectedImagePath = importedWorkspace.sourcePath
                    imageResolution = importedWorkspace.canvasWidth to importedWorkspace.canvasHeight
                    inpaintMaskPath = importedWorkspace.maskPath
                } catch (failure: CancellationException) {
                    createdWorkspace?.let { stale ->
                        withContext(NonCancellable + Dispatchers.IO) { InpaintWorkspaceManager.delete(stale) }
                    }
                    throw failure
                } catch (failure: Exception) {
                    if (isCurrentSelection(generation)) {
                        android.widget.Toast.makeText(
                            context,
                            failure.message ?: resources.getString(R.string.error_generic),
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    }
                } finally {
                    finishImagePreparation()
                }
            }
        }
    }

    val openInpaintMaskEditor: () -> Unit = imageGenOpenInpaintMaskEditorAction(
        context = context,
        resources = resources,
        widthState = widthState,
        heightState = heightState,
        selectedImagePathState = selectedImagePathState,
        imageResolutionState = imageResolutionState,
        inpaintCanvasTransformState = inpaintCanvasTransformState,
        inpaintWorkspaceState = inpaintWorkspaceState,
        showInpaintMaskEditorState = showInpaintMaskEditorState,
        imagePreparationScope = imagePreparationScope,
        beginImagePreparation = ::beginImagePreparation,
        finishImagePreparation = ::finishImagePreparation,
        isCurrentSelection = ::isCurrentSelection
    )

    val commitInpaintMask: (InpaintMaskRaster) -> Unit = imageGenCommitInpaintMaskAction(
        context = context,
        resources = resources,
        inpaintMaskPathState = inpaintMaskPathState,
        inpaintWorkspaceState = inpaintWorkspaceState,
        showInpaintMaskEditorState = showInpaintMaskEditorState,
        pendingFullInpaintMaskState = pendingFullInpaintMaskState,
        imagePreparationScope = imagePreparationScope,
        beginImagePreparation = ::beginImagePreparation,
        finishImagePreparation = ::finishImagePreparation,
        isCurrentSelection = ::isCurrentSelection
    )

    val startAutomaticMask: (InpaintAutoMaskPolarity) -> Unit = imageGenStartAutomaticMaskAction(
        navController = navController,
        context = context,
        resources = resources,
        backgroundRemovalModels = backgroundRemovalModels,
        widthState = widthState,
        heightState = heightState,
        selectedImagePathState = selectedImagePathState,
        imageResolutionState = imageResolutionState,
        inpaintCanvasTransformState = inpaintCanvasTransformState,
        inpaintWorkspaceState = inpaintWorkspaceState,
        pendingAutoMaskPolarityState = pendingAutoMaskPolarityState,
        pendingAutoMaskGenerationState = pendingAutoMaskGenerationState,
        selectedAutoMaskModelPathState = selectedAutoMaskModelPathState,
        backgroundRemovalState = backgroundRemovalState,
        imagePreparationScope = imagePreparationScope,
        beginImagePreparation = ::beginImagePreparation,
        finishImagePreparation = ::finishImagePreparation,
        isCurrentSelection = ::isCurrentSelection
    )

    ImageGenAutoMaskEffect(
        context = context, resources = resources, inpaintMaskPathState = inpaintMaskPathState,
        inpaintWorkspaceState = inpaintWorkspaceState, showInpaintMaskEditorState = showInpaintMaskEditorState,
        pendingAutoMaskPolarityState = pendingAutoMaskPolarityState,
        pendingAutoMaskGenerationState = pendingAutoMaskGenerationState,
        sourceSelectionGenerationState = sourceSelectionGenerationState,
        backgroundRemovalState = backgroundRemovalState, beginImagePreparation = ::beginImagePreparation,
        finishImagePreparation = ::finishImagePreparation, isCurrentSelection = ::isCurrentSelection
    )

    ImageGenInpaintMaskEditorHost(
        inpaintMaskPath = inpaintMaskPath, inpaintWorkspace = inpaintWorkspace,
        showInpaintMaskEditorState = showInpaintMaskEditorState, pendingFullInpaintMaskState = pendingFullInpaintMaskState,
        commitInpaintMask = commitInpaintMask
    )

    pendingFullInpaintMask?.let { fullMask ->
        AlertDialog(
            onDismissRequest = { pendingFullInpaintMask = null },
            title = { Text(stringResource(R.string.imagegen_inpaint_full_mask_title)) },
            text = { Text(stringResource(R.string.imagegen_inpaint_full_mask_message)) },
            confirmButton = {
                TextButton(onClick = { commitInpaintMask(fullMask) }) {
                    Text(stringResource(R.string.imagegen_inpaint_full_mask_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingFullInpaintMask = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // Generation parameters
    val stepsState = remember { mutableIntStateOf(restoredDraft?.optInt("steps", 20) ?: 20) }
    var steps by stepsState
    val cfgScaleState = remember { mutableFloatStateOf((restoredDraft?.optDouble("cfg", 7.0) ?: 7.0).toFloat()) }
    var cfgScale by cfgScaleState
    val seedState = remember { mutableLongStateOf(restoredDraft?.optLong("seed", -1L) ?: -1L) }
    var seed by seedState
    val selectedSamplerState = remember { mutableStateOf(SamplingMethod.entries.firstOrNull { it.name == restoredDraft?.optString("sampler") } ?: SamplingMethod.EULER_A) }
    var selectedSampler by selectedSamplerState
    val cacheModeState = remember { mutableStateOf(SdCacheMode.fromStoredValue(restoredDraft?.optString("cacheMode").orEmpty().ifBlank { null })) }
    var cacheMode by cacheModeState
    val cacheOptionState = remember { mutableStateOf(restoredDraft?.optString("cacheOption").orEmpty()) }
    var cacheOption by cacheOptionState
    val scmMaskState = remember { mutableStateOf(restoredDraft?.optString("scmMask").orEmpty()) }
    var scmMask by scmMaskState
    val scmPolicyState = remember { mutableStateOf(SdCacheScmPolicy.fromStoredValue(restoredDraft?.optString("scmPolicy").orEmpty().ifBlank { null })) }
    var scmPolicy by scmPolicyState
    val manualCommandFlagsState = remember { mutableStateOf(restoredDraft?.optString("flags").orEmpty()) }
    var manualCommandFlags by manualCommandFlagsState
    val sdParamsBackendModeState = remember {
        mutableStateOf(
            SdParamsBackendMode.fromStoredValue(restoredDraft?.optString("paramsBackendMode"))
        )
    }
    var sdParamsBackendMode by sdParamsBackendModeState
    val sdParamsBackendSpecState = remember {
        mutableStateOf(
            restoredDraft?.optString("paramsBackendSpec").orEmpty().ifBlank { "auto" }
        )
    }
    var sdParamsBackendSpec by sdParamsBackendSpecState
    val sdRuntimeBackendModeState = remember {
        mutableStateOf(
            SdRuntimeBackendMode.fromStoredValue(restoredDraft?.optString("runtimeBackendMode"))
        )
    }
    var sdRuntimeBackendMode by sdRuntimeBackendModeState

    // Restore only after selected component rows have appeared in their
    // collectors. The identity includes a pending/loaded marker, but not the
    // profile itself, so saving a user's edit cannot immediately overwrite it.
    var restoredProfileSelectionKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(profileSelectionIdentity) {
        if (restoredProfileSelectionKey == profileSelectionIdentity) return@LaunchedEffect
        val restoredProfile = resolveSdParamsBackendProfileForArtifacts(selectedProfileArtifacts)
        sdParamsBackendSpec = restoredProfile.storedValue
        if (restoredProfile.warnings.isNotEmpty()) {
            componentResetNotice = resources.getString(R.string.sd_params_backend_conflict)
        }
        restoredProfileSelectionKey = profileSelectionIdentity
    }

    // Remember each projection on the selected artifact. This is a local
    // convenience profile only; distributed command builders deliberately do
    // not read these rows or inherit the local placement.
    LaunchedEffect(
        sdParamsBackendSpec,
        profileSelectionIdentity,
        restoredProfileSelectionKey,
        selectedProfileMainModel?.path
    ) {
        if (restoredProfileSelectionKey != profileSelectionIdentity) return@LaunchedEffect
        val main = selectedProfileMainModel ?: return@LaunchedEffect
        val normalized = resolveSdParamsBackendProfile(
            sdParamsBackendSpec,
            main.sdParamsBackendMode
        )
        withContext(Dispatchers.IO) {
            selectedProfileArtifacts
                .filterNotNull()
                .distinctBy { it.path }
                .forEach { model ->
                    modelRepository.updateSdParamsBackendSpec(
                        model,
                        normalized.forArtifact(model).storedValue
                    )
                }
        }
    }

    fun currentIpAdapterDraftState(): SdIpAdapterDraftState =
        SdIpAdapterDraftState(
            enabled = ipAdapterEnabled,
            adapterPath = selectedIpAdapterPath,
            clipVisionPath = selectedClipVisionPath,
            imagePath = ipAdapterReferencePath,
            strength = ipAdapterStrength
        ).normalized()

    LaunchedEffect(
        ipAdapterEnabled,
        selectedIpAdapterPath,
        selectedClipVisionPath,
        ipAdapterReferencePath,
        ipAdapterStrength
    ) {
        settingsRepo.setSdIpAdapterLastUsedDraft(
            org.json.JSONObject().putSdIpAdapterDraft(currentIpAdapterDraftState())
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            val imageDraft = org.json.JSONObject().apply {
                put("mode", selectedMode); put("workflowPreset", selectedWorkflowPresetId); put("model", selectedGenerationModelPath); put("upscaler", selectedUpscalerModelPath)
                put("prompt", prompt); put("negativePrompt", negativePrompt); put("advanced", showAdvanced)
                put("vae", selectedVaePath); put("tae", selectedTaePath); put("clipL", selectedClipLPath); put("clipG", selectedClipGPath); put("t5", selectedT5xxlPath); put("llm", selectedLlmPath); put("llmVision", selectedLlmVisionPath); put("photoMaker", selectedPhotoMakerPath)
                put("controlEnabled", controlNetEnabled); put("control", selectedControlNetPath); put("controlStrength", controlStrength)
                put("loraEnabled", loraEnabled); put("lora", loraStack.firstOrNull()?.path ?: selectedLoraPath); put("loraStrength", loraStack.firstOrNull()?.strength ?: loraStrength); put("loraApply", selectedLoraApplyMode?.cliName); put("loras", loraStack.toJsonArray())
                put("textualEnabled", textualInversionEnabled); put("textual", selectedTextualInversionPath); put("flowShift", flowShiftText); put("diffusionFa", diffusionFaEnabled); put("diffConv", diffusionConvDirectEnabled); put("vaeConv", vaeConvDirectEnabled); put("mmap", mmapEnabled); put("qwenZero", qwenImageZeroCondTEnabled); put("chromaMask", chromaDisableDitMaskEnabled)
                put("input", selectedImagePath); put("strength", strength); put(REPAIR_STRENGTH_DRAFT_KEY, repairStrength.toDouble()); put("quant", selectedQuantType); put("upscaleFactor", upscaleFactor); put("upscaleRepeats", upscaleRepeats); put("threads", threads)
                put("references", org.json.JSONArray().apply { selectedReferenceImagePaths.forEach(::put) })
                put("inpaintMask", inpaintMaskPath); put("inpaintTransform", inpaintCanvasTransform.name); put("inpaintImgCfg", inpaintImgCfgScale); put("inpaintAutoModel", selectedAutoMaskModelPath)
                put("adModel", adetailerModelPath); put("adInputMode", adetailerInputMode.name); put("adPrompt", adetailerPrompt); put("adNegativePrompt", adetailerNegativePrompt); put("adLoras", adetailerLoraStack.toJsonArray())
                put("adConfidence", adetailerConfidence); put("adDenoising", adetailerDenoising); put("adMaskBlur", adetailerMaskBlur)
                put("adPadding", adetailerPadding); put("adMaxDetections", adetailerMaxDetections); put("adResizeInput", adetailerResizeInput); put("adAdvanced", adetailerAdvancedArgs)
                put("width", width); put("height", height); put("steps", steps); put("cfg", cfgScale); put("seed", seed); put("sampler", selectedSampler.name); put("scheduler", selectedScheduler?.cliName); put("cacheMode", cacheMode?.cliName); put("cacheOption", cacheOption); put("scmMask", scmMask); put("scmPolicy", scmPolicy?.cliName); put("flags", manualCommandFlags)
                put("paramsBackendMode", sdParamsBackendMode.storedValue); put("runtimeBackendMode", sdRuntimeBackendMode.storedValue)
                put("paramsBackendSpec", sdParamsBackendSpec)
                put("tePlacement", textEncoderPlacement); put("diffusionPlacement", diffusionPlacement); put("vaePlacement", vaePlacement); put("vaePlacementExplicit", vaePlacementExplicit)
                putSdIpAdapterDraft(currentIpAdapterDraftState()); put("dgl", dglOptions.toJson())
            }
            settingsRepo.setImageGenerationDraft(imageDraft)
            settingsRepo.setSdIpAdapterLastUsedDraft(
                org.json.JSONObject().putSdIpAdapterDraft(currentIpAdapterDraftState())
            )
        }
    }

    fun clearDiffusionModeState() {
        selectedVaePath = null
        selectedTaePath = null
        selectedClipLPath = null
        selectedClipGPath = null
        selectedT5xxlPath = null
        selectedLlmPath = null
        selectedLlmVisionPath = null
        selectedPhotoMakerPath = null
        selectedLoraPath = null
        selectedLoraApplyMode = null
        loraStack = emptyList()
        loraEnabled = false
        cacheMode = null
        cacheOption = ""
        scmMask = ""
        scmPolicy = null
        flowShiftText = ""
        qwenImageZeroCondTEnabled = false
        chromaDisableDitMaskEnabled = false
        selectedQuantType = ""
    }

    val defaultsState = rememberImageGenDefaultsState(selectedMainModel, allGenerationModels + loraModels)
    val applyBundleDefaults: (SdImageDefaults) -> Unit = { d ->
        width = d.width; height = d.height; steps = d.steps; cfgScale = d.cfg
        selectedSampler = d.sampler; selectedScheduler = SdScheduler.fromCliName(d.schedulerCliName)
        flowShiftText = d.flowShift?.toString().orEmpty()
        sdLoraStackForDefaults(loraStack, d, sdInstalledLcmLoraPath(loraModels)).let { next ->
            if (next != loraStack) {
                loraStack = next; selectedLoraPath = next.firstOrNull()?.path; loraEnabled = next.isNotEmpty()
            }
        }
    }
    ImageGenBundleDefaultsEffect(selectedGenerationModelPath, defaultsState, onModelSwitch = {
        // E3-003: a real model switch resets the per-model options; seed, color and VAE tiling stay.
        val keepVae = selectedVaePath.takeIf { selectedWorkflowPresetId != null }
        clearDiffusionModeState()
        selectedVaePath = keepVae
        if (isQwenImage21) {
            if (selectedVaePath.isNullOrBlank()) selectedVaePath = firstMatchPath(selectedMainModel, vaeModels, SdComponentRole.VAE)
            if (selectedLlmPath.isNullOrBlank()) selectedLlmPath = firstMatchPath(selectedMainModel, imageSupportModels, SdComponentRole.LLM)
            if (selectedLlmVisionPath.isNullOrBlank()) selectedLlmVisionPath = firstMatchPath(selectedMainModel, imageSupportModels, SdComponentRole.LLM_VISION)
        }
    }, onApply = applyBundleDefaults)

    fun switchGenerationMode(targetMode: Int) {
        if (targetMode == selectedMode) return
        GenerationDiagnosticsStore.recordBreadcrumb(
            source = IMAGE_GEN_UI_DIAGNOSTIC_SOURCE,
            event = "mode_switch_requested",
            details = "from=$selectedMode to=$targetMode"
        )
        selectedMode = targetMode
    }

    val txt2imgModeHolder = remember { SDModeStateHolder.txt2img }
    val img2imgModeHolder = remember { SDModeStateHolder.img2img }
    val adetailerModeHolder = remember { SDModeStateHolder.adetailer }
    val upscaleModeHolder = remember { SDModeStateHolder.upscale }

    val rawTxt2imgGenerationState by txt2imgModeHolder.state.collectAsState()
    val txt2imgEasyOrigin by txt2imgModeHolder.easyOrigin.collectAsState()
    // Easy-mode runs share this holder; the advanced screen must not show them.
    val txt2imgGenerationState = if (txt2imgEasyOrigin) SDGenerationState.Idle else rawTxt2imgGenerationState
    val img2imgGenerationState by img2imgModeHolder.state.collectAsState()
    val adetailerGenerationState by adetailerModeHolder.state.collectAsState()
    val upscaleGenerationState by upscaleModeHolder.state.collectAsState()

    val txt2imgProgress by txt2imgModeHolder.progress.collectAsState()
    val img2imgProgress by img2imgModeHolder.progress.collectAsState()
    val adetailerProgress by adetailerModeHolder.progress.collectAsState()
    val upscaleProgress by upscaleModeHolder.progress.collectAsState()

    val txt2imgStatus by txt2imgModeHolder.status.collectAsState()
    val img2imgStatus by img2imgModeHolder.status.collectAsState()
    val adetailerStatus by adetailerModeHolder.status.collectAsState()
    val upscaleStatus by upscaleModeHolder.status.collectAsState()

    val txt2imgGeneratedImages by txt2imgModeHolder.generatedImages.collectAsState()
    val img2imgGeneratedImages by img2imgModeHolder.generatedImages.collectAsState()
    val adetailerGeneratedImages by adetailerModeHolder.generatedImages.collectAsState()
    val upscaleGeneratedImages by upscaleModeHolder.generatedImages.collectAsState()

    val txt2imgTotalSteps by txt2imgModeHolder.totalSteps.collectAsState()
    val img2imgTotalSteps by img2imgModeHolder.totalSteps.collectAsState()
    val adetailerTotalSteps by adetailerModeHolder.totalSteps.collectAsState()
    val upscaleTotalSteps by upscaleModeHolder.totalSteps.collectAsState()

    val txt2imgCurrentStep by txt2imgModeHolder.currentStep.collectAsState()
    val img2imgCurrentStep by img2imgModeHolder.currentStep.collectAsState()
    val adetailerCurrentStep by adetailerModeHolder.currentStep.collectAsState()
    val upscaleCurrentStep by upscaleModeHolder.currentStep.collectAsState()

    val txt2imgPersistedPrompt by txt2imgModeHolder.currentPrompt.collectAsState()
    val img2imgPersistedPrompt by img2imgModeHolder.currentPrompt.collectAsState()
    val adetailerPersistedPrompt by adetailerModeHolder.currentPrompt.collectAsState()
    val effectiveSdMode = when (selectedMode) {
        IMAGE_GEN_MODE_IMG2IMG, IMAGE_GEN_MODE_INPAINT -> SDMode.IMG2IMG
        IMAGE_GEN_MODE_UPSCALE -> SDMode.UPSCALE
        IMAGE_GEN_MODE_ADETAILER -> if (adetailerInputMode == ADetailerInputMode.EXISTING_IMAGE) {
            SDMode.ADETAILER
        } else {
            SDMode.TXT2IMG
        }
        else -> SDMode.TXT2IMG
    }
    val activeModeHolder = when (selectedMode) {
        1, IMAGE_GEN_MODE_INPAINT -> img2imgModeHolder
        2 -> upscaleModeHolder
        IMAGE_GEN_MODE_ADETAILER -> if (effectiveSdMode == SDMode.ADETAILER) adetailerModeHolder else txt2imgModeHolder
        else -> txt2imgModeHolder
    }
    val generationState = when (selectedMode) {
        1, IMAGE_GEN_MODE_INPAINT -> img2imgGenerationState
        2 -> upscaleGenerationState
        IMAGE_GEN_MODE_ADETAILER -> if (effectiveSdMode == SDMode.ADETAILER) adetailerGenerationState else txt2imgGenerationState
        else -> txt2imgGenerationState
    }
    val progress = when (selectedMode) {
        1, IMAGE_GEN_MODE_INPAINT -> img2imgProgress
        2 -> upscaleProgress
        IMAGE_GEN_MODE_ADETAILER -> if (effectiveSdMode == SDMode.ADETAILER) adetailerProgress else txt2imgProgress
        else -> txt2imgProgress
    }
    val generationStatus = when (selectedMode) {
        1, IMAGE_GEN_MODE_INPAINT -> img2imgStatus
        2 -> upscaleStatus
        IMAGE_GEN_MODE_ADETAILER -> if (effectiveSdMode == SDMode.ADETAILER) adetailerStatus else txt2imgStatus
        else -> txt2imgStatus
    }
    val generatedImages = when (selectedMode) {
        1, IMAGE_GEN_MODE_INPAINT -> img2imgGeneratedImages
        2 -> upscaleGeneratedImages
        IMAGE_GEN_MODE_ADETAILER -> if (effectiveSdMode == SDMode.ADETAILER) adetailerGeneratedImages else txt2imgGeneratedImages
        else -> txt2imgGeneratedImages
    }
    val totalStepsVal = when (selectedMode) {
        1, IMAGE_GEN_MODE_INPAINT -> img2imgTotalSteps
        2 -> upscaleTotalSteps
        IMAGE_GEN_MODE_ADETAILER -> if (effectiveSdMode == SDMode.ADETAILER) adetailerTotalSteps else txt2imgTotalSteps
        else -> txt2imgTotalSteps
    }
    val currentStepVal = when (selectedMode) {
        1, IMAGE_GEN_MODE_INPAINT -> img2imgCurrentStep
        2 -> upscaleCurrentStep
        IMAGE_GEN_MODE_ADETAILER -> if (effectiveSdMode == SDMode.ADETAILER) adetailerCurrentStep else txt2imgCurrentStep
        else -> txt2imgCurrentStep
    }
    LaunchedEffect(selectedMode, adetailerInputMode) {
        val persistedPrompt = when (selectedMode) {
            IMAGE_GEN_MODE_IMG2IMG, IMAGE_GEN_MODE_INPAINT -> img2imgPersistedPrompt
            IMAGE_GEN_MODE_ADETAILER -> if (effectiveSdMode == SDMode.ADETAILER) adetailerPersistedPrompt else txt2imgPersistedPrompt
            else -> txt2imgPersistedPrompt
        }
        if (selectedMode != 2 && persistedPrompt.isNotBlank()) {
            prompt = persistedPrompt
        }
        GenerationDiagnosticsStore.recordBreadcrumb(
            source = IMAGE_GEN_UI_DIAGNOSTIC_SOURCE,
            mode = when (selectedMode) {
                1 -> SDMode.IMG2IMG.name
                2 -> SDMode.UPSCALE.name
                IMAGE_GEN_MODE_ADETAILER -> effectiveSdMode.name
                else -> SDMode.TXT2IMG.name
            },
            event = "mode_entered",
            details = "selectedMode=$selectedMode"
        )
        GenerationDiagnosticsStore.recordBreadcrumb(
            source = IMAGE_GEN_UI_DIAGNOSTIC_SOURCE,
            event = "mode_switch_committed",
            details = "selectedMode=$selectedMode"
        )
    }

    val isGenerating = generationState is SDGenerationState.Generating
    val anyImageGenerationRunning = listOf(
        txt2imgGenerationState,
        img2imgGenerationState,
        adetailerGenerationState,
        upscaleGenerationState
    ).any { it is SDGenerationState.Generating }
    val imageSourceInUse = anyImageGenerationRunning ||
        backgroundRemovalState is OnnxBackgroundRemovalState.Running
    val imageInputBusy = imageSourceInUse || imagePreparationCount > 0
    GenerationKeepScreenAwakeEffect(enabled = keepScreenAwakeDuringGeneration && isGenerating)
    val errorMessageState = remember { mutableStateOf<String?>(null) }
    var errorMessage by errorMessageState
    val dismissedErrorState = remember { mutableStateOf<String?>(null) }
    var dismissedError by dismissedErrorState

    // Update persisted prompt when user types
    LaunchedEffect(prompt, selectedMode) {
        if (selectedMode != 2) {
            activeModeHolder.updatePrompt(prompt)
        }
    }

    LaunchedEffect(allGenerationModels) {
        // Room-backed model flows start with an empty Compose value. Do not erase the
        // restored selection before the first real database emission arrives.
        if (allGenerationModels.isNotEmpty()) {
            selectedGenerationModelPath = selectedGenerationModelPath?.takeIf { selectedPath ->
                allGenerationModels.any { it.path == selectedPath }
            }
        }
    }

    LaunchedEffect(upscalerModels) {
        if (upscalerModels.isNotEmpty()) {
            selectedUpscalerModelPath = selectedUpscalerModelPath?.takeIf { selectedPath ->
                upscalerModels.any { it.path == selectedPath }
            } ?: upscalerModels.firstOrNull()?.path
        }
    }

    // Output directory for generated images
    val outputDir = remember { File(context.filesDir, "sd_output").apply { mkdirs() } }
    val galleryDirs = remember(outputDir) {
        listOf(
            outputDir,
            File(outputDir, "txt2img"),
            File(outputDir, "img2img"),
            File(outputDir, "adetailer"),
            File(outputDir, "upscaled"),
            File(outputDir, "workflow")
        )
    }

    // Local list of images from disk (for gallery)
    val diskImagesState = remember { mutableStateOf<List<File>>(emptyList()) }
    var diskImages by diskImagesState

    // Load existing images from disk (including subfolders)
    LaunchedEffect(Unit) {
        diskImages = withContext(Dispatchers.IO) {
            val allImages = mutableListOf<File>()
            galleryDirs.forEach { dir ->
                dir.listFiles()
                    ?.filter { it.extension.lowercase() in listOf("png", "jpg", "jpeg") }
                    ?.let { allImages.addAll(it) }
            }
            allImages.sortedByDescending { it.lastModified() }
        }
    }

    LaunchedEffect(txt2imgGenerationState, img2imgGenerationState, adetailerGenerationState, upscaleGenerationState, selectedMode, adetailerInputMode) {
        val activeState = when (selectedMode) {
            IMAGE_GEN_MODE_IMG2IMG, IMAGE_GEN_MODE_INPAINT -> img2imgGenerationState
            IMAGE_GEN_MODE_UPSCALE -> upscaleGenerationState
            IMAGE_GEN_MODE_ADETAILER -> if (effectiveSdMode == SDMode.ADETAILER) adetailerGenerationState else txt2imgGenerationState
            else -> txt2imgGenerationState
        }
        when (val state = activeState) {
            is SDGenerationState.Error -> if (state.message != dismissedError) errorMessage = state.message
            is SDGenerationState.Complete -> {
                errorMessage = null
                diskImages = withContext(Dispatchers.IO) {
                    val allImages = mutableListOf<File>()
                    galleryDirs.forEach { dir ->
                        dir.listFiles()
                            ?.filter { it.extension.lowercase() in listOf("png", "jpg", "jpeg") }
                            ?.let { allImages.addAll(it) }
                    }
                    allImages.sortedByDescending { it.lastModified() }
                }
            }
            else -> Unit
        }
    }
    // Show an engine error once, in the footer; a real mode/tab switch clears it (not the first composition, so an
    // error from a job that failed while the user was elsewhere is still shown on return).
    var errorTabSeen by remember { mutableStateOf(false) }
    LaunchedEffect(selectedMode, mainTab) { if (errorTabSeen) { errorMessage?.let { dismissedError = it }; errorMessage = null }; errorTabSeen = true }

    // Combine holder images with disk images for gallery
    val galleryImages = remember(generatedImages, diskImages) {
        (generatedImages + diskImages).distinctBy { it.absolutePath }.sortedByDescending { it.lastModified() }
    }

    val imageGenOperation = resolveImageGenOperation(selectedMode, adetailerInputMode)
    val imageRewriteContext = sdRewriteContext(
        family = selectedFamily,
        variant = selectedVariant,
        modelName = selectedMainModel?.filename,
        mode = sdImageRewriteMode(
            selectedFamily,
            transform = selectedMode == IMAGE_GEN_MODE_IMG2IMG,
            repair = selectedMode == IMAGE_GEN_MODE_INPAINT,
            detail = selectedMode == IMAGE_GEN_MODE_ADETAILER
        ),
        cfgScale = cfgScale
    )
    val imageGenReadiness = resolveImageGenReadiness(
        ImageGenReadinessInput(
            operation = imageGenOperation,
            hasReadableModel = selectedModelPath?.let { File(it).isFile && File(it).canRead() } == true,
            hasPrompt = when (imageGenOperation) {
                ImageGenOperation.ADETAILER_EXISTING -> adetailerPrompt.isNotBlank()
                else -> prompt.isNotBlank()
            },
            hasReadableSourceImage = selectedImagePath?.let { File(it).isFile && File(it).canRead() } == true,
            hasReadableMask = inpaintMaskPath?.let { File(it).isFile && File(it).canRead() } == true,
            hasReadableDetector = adetailerModelPath?.let { isCompatibleSdADetailerDetector(File(it)) } == true,
            supportsTxt2Img = supportsTxt2Img,
            supportsImg2Img = supportsImg2Img,
            hasRequiredComponents = missingRequiredComponents.isEmpty() &&
                selectedPipeline?.blockingIssues?.isEmpty() != false,
            dglGates = ImageGenDglGateInput(ipAdapterEnabled, selectedPhotoMakerPath.takeIf { imageGenPhotoMakerAllowed(selectedMode, controlNetEnabled) }, dglOptions, selectedReferenceImagePaths.size + 1),
            family = selectedFamily, variant = selectedVariant, mainLayout = selectedPipeline?.mainLayout
        )
    )

    val requiredDimensionMultiple = requiredSdImageDimensionMultiple(
        selectedFamily?.storedValue,
        selectedVariant
    )

    // Generate function - handles all modes
    val generate: (Boolean) -> Unit = imageGenGenerateAction(
        context = context, resources = resources, settingsRepo = settingsRepo, startupGuard = startupGuard,
        binaryRepo = binaryRepo, batteryGateState = batteryGateState, sdVaeTiling = sdVaeTiling,
        sdVaeTileOverlap = sdVaeTileOverlap, sdVaeTileSize = sdVaeTileSize,
        sdVaeRelativeTileSize = sdVaeRelativeTileSize, sdTensorTypeRules = sdTensorTypeRules, scope = scope,
        queueRepository = queueRepository, selectedMode = selectedMode,
        selectedWorkflowPresetIdState = selectedWorkflowPresetIdState,
        workflowBinaryCapabilities = workflowBinaryCapabilities,
        selectedGenerationModelPathState = selectedGenerationModelPathState, promptState = promptState,
        negativePromptState = negativePromptState, widthState = widthState, heightState = heightState,
        selectedVaePathState = selectedVaePathState, selectedTaePathState = selectedTaePathState,
        selectedClipLPathState = selectedClipLPathState, selectedClipGPathState = selectedClipGPathState,
        selectedT5xxlPathState = selectedT5xxlPathState, selectedLlmPathState = selectedLlmPathState,
        selectedLlmVisionPathState = selectedLlmVisionPathState,
        selectedPhotoMakerPathState = selectedPhotoMakerPathState, dglOptionsState = dglOptionsState,
        ipAdapterEnabledState = ipAdapterEnabledState, selectedIpAdapterPathState = selectedIpAdapterPathState,
        selectedClipVisionPathState = selectedClipVisionPathState,
        ipAdapterReferencePathState = ipAdapterReferencePathState, ipAdapterStrengthState = ipAdapterStrengthState,
        controlNetEnabledState = controlNetEnabledState, selectedControlNetPathState = selectedControlNetPathState,
        controlStrengthState = controlStrengthState, loraEnabledState = loraEnabledState,
        selectedLoraPathState = selectedLoraPathState, loraStrengthState = loraStrengthState,
        selectedLoraApplyModeState = selectedLoraApplyModeState, loraStackState = loraStackState,
        textualInversionEnabledState = textualInversionEnabledState,
        selectedTextualInversionPathState = selectedTextualInversionPathState,
        flowShiftTextState = flowShiftTextState, selectedSchedulerState = selectedSchedulerState,
        diffusionFaEnabledState = diffusionFaEnabledState,
        diffusionConvDirectEnabledState = diffusionConvDirectEnabledState, mmapEnabledState = mmapEnabledState,
        vaeConvDirectEnabledState = vaeConvDirectEnabledState,
        qwenImageZeroCondTEnabledState = qwenImageZeroCondTEnabledState,
        chromaDisableDitMaskEnabledState = chromaDisableDitMaskEnabledState,
        acceleratorPlacement = acceleratorPlacement, textEncoderPlacementState = textEncoderPlacementState,
        diffusionPlacementState = diffusionPlacementState, vaePlacementExplicitState = vaePlacementExplicitState,
        vaePlacementState = vaePlacementState, selectedImagePath = selectedImagePath,
        selectedReferenceImagePathsState = selectedReferenceImagePathsState, strengthState = strengthState,
        repairStrengthState = repairStrengthState, inpaintMaskPath = inpaintMaskPath,
        inpaintWorkspace = inpaintWorkspace, inpaintImgCfgScale = inpaintImgCfgScale,
        adetailerModelPath = adetailerModelPath, adetailerInputMode = adetailerInputMode,
        adetailerPrompt = adetailerPrompt, adetailerNegativePrompt = adetailerNegativePrompt,
        adetailerLoraStack = adetailerLoraStack, adetailerConfidence = adetailerConfidence,
        adetailerDenoising = adetailerDenoising, adetailerMaskBlur = adetailerMaskBlur,
        adetailerPadding = adetailerPadding, adetailerMaxDetections = adetailerMaxDetections,
        adetailerResizeInput = adetailerResizeInput, adetailerAdvancedArgs = adetailerAdvancedArgs,
        workflowInstalledModels = workflowInstalledModels, selectedQuantTypeState = selectedQuantTypeState,
        upscaleRepeatsState = upscaleRepeatsState, threadsState = threadsState, selectedModelPath = selectedModelPath,
        selectedMainModel = selectedMainModel, selectedFamily = selectedFamily, selectedVariant = selectedVariant,
        selectedPipeline = selectedPipeline, selectedFamilySpec = selectedFamilySpec,
        localMaxVramCpuGiB = localMaxVramCpuGiB, compatibleClipVisionModels = compatibleClipVisionModels,
        compatibleIpAdapterModels = compatibleIpAdapterModels, supportsIpAdapter = supportsIpAdapter,
        stepsState = stepsState, cfgScaleState = cfgScaleState, seedState = seedState,
        selectedSamplerState = selectedSamplerState, cacheModeState = cacheModeState,
        cacheOptionState = cacheOptionState, scmMaskState = scmMaskState, scmPolicyState = scmPolicyState,
        manualCommandFlagsState = manualCommandFlagsState, sdParamsBackendModeState = sdParamsBackendModeState,
        sdParamsBackendSpecState = sdParamsBackendSpecState, sdRuntimeBackendModeState = sdRuntimeBackendModeState,
        effectiveSdMode = effectiveSdMode, errorMessageState = errorMessageState,
        dismissedErrorState = dismissedErrorState, outputDir = outputDir, imageGenOperation = imageGenOperation,
        imageGenReadiness = imageGenReadiness, requiredDimensionMultiple = requiredDimensionMultiple,
       
    )

    // Cancel function - cancels only the current mode's generation
    val cancelGeneration: () -> Unit = {
        val mode = when (selectedMode) {
            IMAGE_GEN_MODE_IMG2IMG, IMAGE_GEN_MODE_INPAINT -> SDMode.IMG2IMG
            IMAGE_GEN_MODE_UPSCALE -> SDMode.UPSCALE
            IMAGE_GEN_MODE_ADETAILER -> SDMode.ADETAILER
            else -> SDMode.TXT2IMG
        }
        context.startService(StableDiffusionService.createCancelModeIntent(context, mode))
    }

    fun recordPaneRendered(paneName: String) {
        GenerationDiagnosticsStore.recordBreadcrumb(
            source = IMAGE_GEN_UI_DIAGNOSTIC_SOURCE,
            mode = when (selectedMode) {
                1 -> SDMode.IMG2IMG.name
                2 -> SDMode.UPSCALE.name
                IMAGE_GEN_MODE_ADETAILER -> SDMode.ADETAILER.name
                else -> SDMode.TXT2IMG.name
            },
            event = "pane_rendered",
            details = "pane=$paneName"
        )
    }

    fun removeSelectedSourceImage() {
        if (imageSourceInUse) return
        sourceSelectionGeneration = sourceSelectionGeneration.next()
        val previousPath = selectedImagePath
        val previousWorkspace = inpaintWorkspace
        val promoteReference = isQwenImage21 &&
            selectedMode in setOf(IMAGE_GEN_MODE_IMG2IMG, IMAGE_GEN_MODE_INPAINT)
        val selection = removePrimaryImageReference(
            primaryPath = previousPath,
            additionalPaths = selectedReferenceImagePaths,
            promoteNext = promoteReference,
            isReadable = { ImageGenReferenceStore.isOwnedReadableFile(context, it) }
        )
        val promotedPath = selection.primaryPath
        selectedReferenceImagePaths = selection.additionalPaths
        selectedImagePath = promotedPath
        selectedImageUri = null
        imageResolution = promotedPath?.let { path ->
            BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { bounds ->
                BitmapFactory.decodeFile(path, bounds)
            }.let { bounds ->
                if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                    bounds.outWidth to bounds.outHeight
                } else null
            }
        }
        inpaintWorkspace = null
        inpaintMaskPath = null
        pendingFullInpaintMask = null
        pendingAutoMaskPolarity = null
        pendingAutoMaskGeneration = null
        showInpaintMaskEditor = false
        imagePreparationScope.launch(Dispatchers.IO) {
            previousWorkspace?.let(InpaintWorkspaceManager::delete)
            if (shouldDeleteImageGenRemovedPrimary(previousPath, promotedPath)) {
                previousPath?.let { ImageGenReferenceStore.deleteOwned(context, it) }
            }
        }
    }

    fun LazyListScope.generationModePaneContent() {
        imageGenModePaneContent(
            navController = navController,
            context = context, walkthroughTargets = walkthroughTargets, settingsRepo = settingsRepo,
            sdVaeTiling = sdVaeTiling, sdVaeTileOverlap = sdVaeTileOverlap, sdVaeTileSize = sdVaeTileSize,
            sdVaeRelativeTileSize = sdVaeRelativeTileSize, sdMaxCpuRamEnabled = sdMaxCpuRamEnabled,
            sdMaxCpuRamGiB = sdMaxCpuRamGiB, clipVisionModels = clipVisionModels,
            compatibleAdetailerModels = compatibleAdetailerModels, backgroundRemovalModels = backgroundRemovalModels,
            selectedMode = selectedMode, workflowHashVerificationFinished = workflowHashVerificationFinished,
            widthState = widthState, heightState = heightState, controlNetEnabledState = controlNetEnabledState,
            loraStackState = loraStackState, acceleratorPlacement = acceleratorPlacement,
            textEncoderPlacementState = textEncoderPlacementState, diffusionPlacementState = diffusionPlacementState,
            vaePlacementExplicitState = vaePlacementExplicitState, vaePlacementState = vaePlacementState,
            selectedImagePath = selectedImagePath, imageResolution = imageResolution, strengthState = strengthState,
            repairStrengthState = repairStrengthState, inpaintMaskPath = inpaintMaskPath,
            inpaintWorkspace = inpaintWorkspace, pendingAutoMaskPolarity = pendingAutoMaskPolarity,
            imagePreparationCount = imagePreparationCount,
            selectedAutoMaskModelPathState = selectedAutoMaskModelPathState,
            inpaintImgCfgScaleState = inpaintImgCfgScaleState, adetailerModelPathState = adetailerModelPathState,
            adetailerInputModeState = adetailerInputModeState, adetailerPromptState = adetailerPromptState,
            adetailerNegativePromptState = adetailerNegativePromptState,
            adetailerLoraStackState = adetailerLoraStackState, adetailerConfidenceState = adetailerConfidenceState,
            adetailerDenoisingState = adetailerDenoisingState, adetailerMaskBlurState = adetailerMaskBlurState,
            adetailerPaddingState = adetailerPaddingState, adetailerMaxDetectionsState = adetailerMaxDetectionsState,
            adetailerResizeInputState = adetailerResizeInputState,
            adetailerAdvancedArgsState = adetailerAdvancedArgsState, applyWorkflowPreset = ::applyWorkflowPreset,
            upscaleFactorState = upscaleFactorState, selectedModelPath = selectedModelPath,
            modelsForSelectedMode = modelsForSelectedMode, selectedMainModel = selectedMainModel,
            selectedActiveModel = selectedActiveModel, selectedInspection = selectedInspection,
            selectedFamily = selectedFamily, selectedVariant = selectedVariant, isQwenImage21 = isQwenImage21,
            selectedPipeline = selectedPipeline, selectedFamilySpec = selectedFamilySpec,
            supportsTxt2Img = supportsTxt2Img, supportsImg2Img = supportsImg2Img, componentRoles = componentRoles,
            requiredComponentRoles = requiredComponentRoles, compatibleVaeModels = compatibleVaeModels,
            compatibleTaeModels = compatibleTaeModels, compatibleClipLModels = compatibleClipLModels,
            compatibleClipGModels = compatibleClipGModels, compatibleT5xxlModels = compatibleT5xxlModels,
            compatibleLlmModels = compatibleLlmModels, compatibleLlmVisionModels = compatibleLlmVisionModels,
            compatibleControlNetModels = compatibleControlNetModels, compatibleLoraModels = compatibleLoraModels,
            compatibleTextualInversionModels = compatibleTextualInversionModels,
            compatiblePhotoMakerModels = compatiblePhotoMakerModels,
            compatibleClipVisionModels = compatibleClipVisionModels,
            compatibleIpAdapterModels = compatibleIpAdapterModels, activeSdParamsModules = activeSdParamsModules,
            supportsIpAdapter = supportsIpAdapter, supportsLora = supportsLora,
            missingRequiredComponents = missingRequiredComponents, imagePicker = imagePicker,
            referencePicker = referencePicker, maskPicker = maskPicker, openInpaintMaskEditor = openInpaintMaskEditor,
            startAutomaticMask = startAutomaticMask, defaultsState = defaultsState,
            applyBundleDefaults = applyBundleDefaults, generationState = generationState, isGenerating = isGenerating,
            imageSourceInUse = imageSourceInUse, imageInputBusy = imageInputBusy,
            imageRewriteContext = imageRewriteContext, imageGenReadiness = imageGenReadiness,
            requiredDimensionMultiple = requiredDimensionMultiple,
            removeSelectedSourceImage = ::removeSelectedSourceImage,
            cacheModeState = cacheModeState,
            cacheOptionState = cacheOptionState,
            cfgScaleState = cfgScaleState,
            chromaDisableDitMaskEnabledState = chromaDisableDitMaskEnabledState,
            controlStrengthState = controlStrengthState,
            dglOptionsState = dglOptionsState,
            diffusionConvDirectEnabledState = diffusionConvDirectEnabledState,
            diffusionFaEnabledState = diffusionFaEnabledState,
            errorMessageState = errorMessageState,
            flowShiftTextState = flowShiftTextState,
            inpaintCanvasTransformState = inpaintCanvasTransformState,
            ipAdapterEnabledState = ipAdapterEnabledState,
            ipAdapterReferencePathState = ipAdapterReferencePathState,
            ipAdapterStrengthState = ipAdapterStrengthState,
            loraEnabledState = loraEnabledState,
            loraStrengthState = loraStrengthState,
            manualCommandFlagsState = manualCommandFlagsState,
            mmapEnabledState = mmapEnabledState,
            negativePromptState = negativePromptState,
            promptState = promptState,
            qwenImageZeroCondTEnabledState = qwenImageZeroCondTEnabledState,
            scmMaskState = scmMaskState,
            scmPolicyState = scmPolicyState,
            sdParamsBackendModeState = sdParamsBackendModeState,
            sdParamsBackendSpecState = sdParamsBackendSpecState,
            sdRuntimeBackendModeState = sdRuntimeBackendModeState,
            seedState = seedState,
            selectedClipGPathState = selectedClipGPathState,
            selectedClipLPathState = selectedClipLPathState,
            selectedClipVisionPathState = selectedClipVisionPathState,
            selectedControlNetPathState = selectedControlNetPathState,
            selectedGenerationModelPathState = selectedGenerationModelPathState,
            selectedIpAdapterPathState = selectedIpAdapterPathState,
            selectedLlmPathState = selectedLlmPathState,
            selectedLlmVisionPathState = selectedLlmVisionPathState,
            selectedLoraApplyModeState = selectedLoraApplyModeState,
            selectedLoraPathState = selectedLoraPathState,
            selectedPhotoMakerPathState = selectedPhotoMakerPathState,
            selectedQuantTypeState = selectedQuantTypeState,
            selectedReferenceImagePathsState = selectedReferenceImagePathsState,
            selectedSamplerState = selectedSamplerState,
            selectedSchedulerState = selectedSchedulerState,
            selectedT5xxlPathState = selectedT5xxlPathState,
            selectedTaePathState = selectedTaePathState,
            selectedTextualInversionPathState = selectedTextualInversionPathState,
            selectedUpscalerModelPathState = selectedUpscalerModelPathState,
            selectedVaePathState = selectedVaePathState,
            selectedWorkflowPresetIdState = selectedWorkflowPresetIdState,
            showAdvancedState = showAdvancedState,
            stepsState = stepsState,
            textualInversionEnabledState = textualInversionEnabledState,
            threadsState = threadsState,
            upscaleRepeatsState = upscaleRepeatsState,
            vaeConvDirectEnabledState = vaeConvDirectEnabledState
        )
    }

    @Composable
    fun GalleryPane(modifier: Modifier = Modifier) {
        ImageGenGalleryPane(
            modifier = modifier, galleryFilterState = galleryFilterState,
            gallerySourceFilterState = gallerySourceFilterState, serverImagePathSet = serverImagePathSet,
            fullscreenImageState = fullscreenImageState, galleryImages = galleryImages,
            recordPaneRendered = ::recordPaneRendered
        )
    }

    BatteryOptimizationWarningDialog(state = batteryGateState)

    LaunchedEffect(mainTab, selectedMode) {
        if (mainTab == 0) {
            recordPaneRendered(
                when (selectedMode) {
                    1 -> "img2img"
                    2 -> "upscale"
                    else -> "txt2img"
                }
            )
        }
    }

    ImageGenScaffold(
        navController = navController,
        queueRunning = queueRunning, queuePendingCount = queuePendingCount, selectedMode = selectedMode,
        modeRowState = modeRowState, showInfoDialogState = showInfoDialogState,
        selectedLlmVisionPathState = selectedLlmVisionPathState, mainTabStateHolder = mainTabStateHolder,
        mainTabState = mainTabState, adetailerInputMode = adetailerInputMode, selectedMainModel = selectedMainModel,
        supportsTxt2Img = supportsTxt2Img, supportsImg2Img = supportsImg2Img,
        componentResetNoticeState = componentResetNoticeState, switchGenerationMode = ::switchGenerationMode,
        txt2imgModeHolder = txt2imgModeHolder, img2imgModeHolder = img2imgModeHolder,
        adetailerModeHolder = adetailerModeHolder, upscaleModeHolder = upscaleModeHolder, progress = progress,
        generationStatus = generationStatus, totalStepsVal = totalStepsVal, currentStepVal = currentStepVal,
        isGenerating = isGenerating, errorMessageState = errorMessageState, dismissedErrorState = dismissedErrorState,
        imageGenReadiness = imageGenReadiness, generate = generate, cancelGeneration = cancelGeneration,
        generationModePaneContent = { generationModePaneContent() },
        GalleryPane = { m -> GalleryPane(m) }
    )

    ImageGenDialogs(
        context = context, resources = resources, selectedMode = selectedMode,
        showInfoDialogState = showInfoDialogState, selectedFamilySpec = selectedFamilySpec,
        componentRoles = componentRoles, fullscreenImageState = fullscreenImageState,
        pendingDeleteImageState = pendingDeleteImageState, diskImagesState = diskImagesState
    )
}
