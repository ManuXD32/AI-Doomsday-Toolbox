package com.example.llamadroid.ui.ai

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.saveable.SaveableStateHolder
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import com.example.llamadroid.R
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.data.binary.BinaryRepository
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.data.db.ModelEntity
import com.example.llamadroid.data.db.ModelType
import com.example.llamadroid.data.db.SD_CAPABILITY_IMG2IMG
import com.example.llamadroid.data.db.SD_CAPABILITY_TXT2IMG
import com.example.llamadroid.data.db.parseSdCapabilities
import com.example.llamadroid.data.model.ModelRepository
import com.example.llamadroid.data.model.SdWorkflowOperation
import com.example.llamadroid.data.model.SdWorkflowPreset
import com.example.llamadroid.data.model.SdWorkflowPresetCatalog
import com.example.llamadroid.data.model.SdWorkflowSelection
import com.example.llamadroid.data.model.evaluateSdWorkflowGate
import com.example.llamadroid.data.model.installedSdCuratedModel
import com.example.llamadroid.data.model.verifySdCuratedFilePayloadCached
import com.example.llamadroid.media.buildGeneratedMediaDetailLines
import com.example.llamadroid.onnx.OnnxBackgroundRemovalConfig
import com.example.llamadroid.onnx.OnnxBackgroundRemovalStorage
import com.example.llamadroid.prompt.rewrite.PromptRewriteContext
import com.example.llamadroid.prompt.rewrite.PromptRewriteTarget
import com.example.llamadroid.sd.SdActiveRunComponents
import com.example.llamadroid.sd.SdArtifactInspection
import com.example.llamadroid.sd.SdCacheArchitecture
import com.example.llamadroid.sd.SdComponentRole
import com.example.llamadroid.sd.SdImageDefaults
import com.example.llamadroid.sd.SdImageInputMode
import com.example.llamadroid.sd.SdLoraApplyMode
import com.example.llamadroid.sd.SdLoraSpec
import com.example.llamadroid.sd.SdMainLayout
import com.example.llamadroid.sd.SdModelFamily
import com.example.llamadroid.sd.SdModelFamilySpec
import com.example.llamadroid.sd.SdParamsBackendMode
import com.example.llamadroid.sd.SdParamsBackendPreset
import com.example.llamadroid.sd.SdParamsBackendProfile
import com.example.llamadroid.sd.SdParamsModule
import com.example.llamadroid.sd.SdParamsResidency
import com.example.llamadroid.sd.SdPipelineResolution
import com.example.llamadroid.sd.SdRuntimeBackendMode
import com.example.llamadroid.sd.forArtifact
import com.example.llamadroid.sd.isSdImageMainModel
import com.example.llamadroid.sd.matchesSdFamily
import com.example.llamadroid.sd.paramsModules
import com.example.llamadroid.sd.resolveSdFamilySpec
import com.example.llamadroid.sd.resolveSdParamsBackendProfile
import com.example.llamadroid.sd.resolveSdParamsBackendProfileForArtifacts
import com.example.llamadroid.sd.resolveSdPipeline
import com.example.llamadroid.sd.resolvedSdFamily
import com.example.llamadroid.sd.sdArtifactInspection
import com.example.llamadroid.sd.sdBundleSigmasFor
import com.example.llamadroid.sd.sdInstalledLcmLoraPath
import com.example.llamadroid.sd.sdLoraStackForDefaults
import com.example.llamadroid.sd.toJsonArray
import com.example.llamadroid.sd.toSdLoraSpecs
import com.example.llamadroid.service.*
import com.example.llamadroid.ui.ai.promptrewrite.PromptRewriteRow
import com.example.llamadroid.ui.ai.promptrewrite.sdImageRewriteMode
import com.example.llamadroid.ui.ai.promptrewrite.sdRewriteContext
import com.example.llamadroid.ui.components.AppAdvancedSection
import com.example.llamadroid.ui.components.AppScreenScaffold
import com.example.llamadroid.ui.components.AppScrollableTabRow
import com.example.llamadroid.ui.components.AppStateKind
import com.example.llamadroid.ui.components.AppStatePanel
import com.example.llamadroid.ui.components.AppTaskActionFooter
import com.example.llamadroid.ui.components.DraftLongTextField
import com.example.llamadroid.ui.components.IntSliderWithInput
import com.example.llamadroid.ui.components.SdSchedulerPicker
import com.example.llamadroid.ui.components.SliderWithInput
import com.example.llamadroid.ui.distributed.sd.SdGeneratedMediaParameterLine
import com.example.llamadroid.ui.navigation.Screen
import com.example.llamadroid.ui.settings.SdEngineRow
import com.example.llamadroid.ui.walkthrough.LocalWalkthroughTargets
import com.example.llamadroid.ui.walkthrough.WalkthroughAlertDialog as AlertDialog
import com.example.llamadroid.ui.walkthrough.WalkthroughScrollOwner
import com.example.llamadroid.ui.walkthrough.WalkthroughTargets
import com.example.llamadroid.ui.walkthrough.walkthroughTarget
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
internal fun LazyListScope.imageGenModePaneContent(
    navController: NavController,
    context: Context,
    walkthroughTargets: WalkthroughTargets?,
    settingsRepo: SettingsRepository,
    sdVaeTiling: Boolean,
    sdVaeTileOverlap: Float,
    sdVaeTileSize: String,
    sdVaeRelativeTileSize: String,
    sdMaxCpuRamEnabled: Boolean,
    sdMaxCpuRamGiB: String,
    clipVisionModels: List<ModelEntity>,
    compatibleAdetailerModels: List<ModelEntity>,
    backgroundRemovalModels: List<ModelEntity>,
    selectedMode: Int,
    workflowHashVerificationFinished: Boolean,
    widthState: MutableIntState,
    heightState: MutableIntState,
    controlNetEnabledState: MutableState<Boolean>,
    loraStackState: MutableState<List<SdLoraSpec>>,
    acceleratorPlacement: String?,
    textEncoderPlacementState: MutableState<String>,
    diffusionPlacementState: MutableState<String>,
    vaePlacementExplicitState: MutableState<Boolean>,
    vaePlacementState: MutableState<String>,
    selectedImagePath: String?,
    imageResolution: Pair<Int, Int>?,
    strengthState: MutableFloatState,
    repairStrengthState: MutableFloatState,
    inpaintMaskPath: String?,
    inpaintWorkspace: InpaintWorkspace?,
    pendingAutoMaskPolarity: InpaintAutoMaskPolarity?,
    imagePreparationCount: Int,
    selectedAutoMaskModelPathState: MutableState<String?>,
    inpaintImgCfgScaleState: MutableFloatState,
    adetailerModelPathState: MutableState<String?>,
    adetailerInputModeState: MutableState<ADetailerInputMode>,
    adetailerPromptState: MutableState<String>,
    adetailerNegativePromptState: MutableState<String>,
    adetailerLoraStackState: MutableState<List<SdLoraSpec>>,
    adetailerConfidenceState: MutableFloatState,
    adetailerDenoisingState: MutableFloatState,
    adetailerMaskBlurState: MutableIntState,
    adetailerPaddingState: MutableIntState,
    adetailerMaxDetectionsState: MutableIntState,
    adetailerResizeInputState: MutableState<Boolean>,
    adetailerAdvancedArgsState: MutableState<String>,
    applyWorkflowPreset: (SdWorkflowPreset) -> Unit,
    upscaleFactorState: MutableIntState,
    selectedModelPath: String?,
    modelsForSelectedMode: List<ModelEntity>,
    selectedMainModel: ModelEntity?,
    selectedActiveModel: ModelEntity?,
    selectedInspection: SdArtifactInspection?,
    selectedFamily: SdModelFamily?,
    selectedVariant: String?,
    isQwenImage21: Boolean,
    selectedPipeline: SdPipelineResolution?,
    selectedFamilySpec: SdModelFamilySpec?,
    supportsTxt2Img: Boolean,
    supportsImg2Img: Boolean,
    componentRoles: List<SdComponentRole>,
    requiredComponentRoles: Set<SdComponentRole>,
    compatibleVaeModels: List<ModelEntity>,
    compatibleTaeModels: List<ModelEntity>,
    compatibleClipLModels: List<ModelEntity>,
    compatibleClipGModels: List<ModelEntity>,
    compatibleT5xxlModels: List<ModelEntity>,
    compatibleLlmModels: List<ModelEntity>,
    compatibleLlmVisionModels: List<ModelEntity>,
    compatibleControlNetModels: List<ModelEntity>,
    compatibleLoraModels: List<ModelEntity>,
    compatibleTextualInversionModels: List<ModelEntity>,
    compatiblePhotoMakerModels: List<ModelEntity>,
    compatibleClipVisionModels: List<ModelEntity>,
    compatibleIpAdapterModels: List<ModelEntity>,
    activeSdParamsModules: Set<SdParamsModule>,
    supportsIpAdapter: Boolean,
    supportsLora: Boolean,
    missingRequiredComponents: List<SdComponentRole>,
    imagePicker: ManagedActivityResultLauncher<String, Uri?>,
    referencePicker: ManagedActivityResultLauncher<String, List<Uri>>,
    maskPicker: ManagedActivityResultLauncher<String, Uri?>,
    openInpaintMaskEditor: () -> Unit,
    startAutomaticMask: (InpaintAutoMaskPolarity) -> Unit,
    defaultsState: ImageGenDefaultsState,
    applyBundleDefaults: (SdImageDefaults) -> Unit,
    generationState: SDGenerationState,
    isGenerating: Boolean,
    imageSourceInUse: Boolean,
    imageInputBusy: Boolean,
    imageRewriteContext: PromptRewriteContext,
    imageGenReadiness: ImageGenReadiness,
    requiredDimensionMultiple: Int,
    removeSelectedSourceImage: () -> Unit,
    cacheModeState: MutableState<SdCacheMode?>,
    cacheOptionState: MutableState<String>,
    cfgScaleState: MutableFloatState,
    chromaDisableDitMaskEnabledState: MutableState<Boolean>,
    controlStrengthState: MutableFloatState,
    dglOptionsState: MutableState<SdDglImageOptions>,
    diffusionConvDirectEnabledState: MutableState<Boolean>,
    diffusionFaEnabledState: MutableState<Boolean>,
    errorMessageState: MutableState<String?>,
    flowShiftTextState: MutableState<String>,
    inpaintCanvasTransformState: MutableState<InpaintCanvasTransform>,
    ipAdapterEnabledState: MutableState<Boolean>,
    ipAdapterReferencePathState: MutableState<String?>,
    ipAdapterStrengthState: MutableFloatState,
    loraEnabledState: MutableState<Boolean>,
    loraStrengthState: MutableFloatState,
    manualCommandFlagsState: MutableState<String>,
    mmapEnabledState: MutableState<Boolean>,
    negativePromptState: MutableState<String>,
    promptState: MutableState<String>,
    qwenImageZeroCondTEnabledState: MutableState<Boolean>,
    scmMaskState: MutableState<String>,
    scmPolicyState: MutableState<SdCacheScmPolicy?>,
    sdParamsBackendModeState: MutableState<SdParamsBackendMode>,
    sdParamsBackendSpecState: MutableState<String>,
    sdRuntimeBackendModeState: MutableState<SdRuntimeBackendMode>,
    seedState: MutableLongState,
    selectedClipGPathState: MutableState<String?>,
    selectedClipLPathState: MutableState<String?>,
    selectedClipVisionPathState: MutableState<String?>,
    selectedControlNetPathState: MutableState<String?>,
    selectedGenerationModelPathState: MutableState<String?>,
    selectedIpAdapterPathState: MutableState<String?>,
    selectedLlmPathState: MutableState<String?>,
    selectedLlmVisionPathState: MutableState<String?>,
    selectedLoraApplyModeState: MutableState<SdLoraApplyMode?>,
    selectedLoraPathState: MutableState<String?>,
    selectedPhotoMakerPathState: MutableState<String?>,
    selectedQuantTypeState: MutableState<String>,
    selectedReferenceImagePathsState: MutableState<List<String>>,
    selectedSamplerState: MutableState<SamplingMethod>,
    selectedSchedulerState: MutableState<SdScheduler?>,
    selectedT5xxlPathState: MutableState<String?>,
    selectedTaePathState: MutableState<String?>,
    selectedTextualInversionPathState: MutableState<String?>,
    selectedUpscalerModelPathState: MutableState<String?>,
    selectedVaePathState: MutableState<String?>,
    selectedWorkflowPresetIdState: MutableState<String?>,
    showAdvancedState: MutableState<Boolean>,
    stepsState: MutableIntState,
    textualInversionEnabledState: MutableState<Boolean>,
    threadsState: MutableIntState,
    upscaleRepeatsState: MutableIntState,
    vaeConvDirectEnabledState: MutableState<Boolean>
) {
    var width by widthState
    var height by heightState
    var controlNetEnabled by controlNetEnabledState
    var textEncoderPlacement by textEncoderPlacementState
    var diffusionPlacement by diffusionPlacementState
    var vaePlacementExplicit by vaePlacementExplicitState
    var vaePlacement by vaePlacementState
    var strength by strengthState
    var repairStrength by repairStrengthState
    var selectedAutoMaskModelPath by selectedAutoMaskModelPathState
    var inpaintImgCfgScale by inpaintImgCfgScaleState
    var adetailerModelPath by adetailerModelPathState
    var adetailerInputMode by adetailerInputModeState
    var adetailerPrompt by adetailerPromptState
    var adetailerNegativePrompt by adetailerNegativePromptState
    var adetailerLoraStack by adetailerLoraStackState
    var adetailerConfidence by adetailerConfidenceState
    var adetailerDenoising by adetailerDenoisingState
    var adetailerMaskBlur by adetailerMaskBlurState
    var adetailerPadding by adetailerPaddingState
    var adetailerMaxDetections by adetailerMaxDetectionsState
    var adetailerResizeInput by adetailerResizeInputState
    var adetailerAdvancedArgs by adetailerAdvancedArgsState
    var upscaleFactor by upscaleFactorState
    if (selectedMode == IMAGE_GEN_MODE_ADETAILER) item(key = "adetailer_workflow") {
        ImageGenADetailerWorkflowCard(
            inputMode = adetailerInputMode,
            onInputModeChange = { adetailerInputMode = it },
            supportsExistingImage = supportsImg2Img,
            supportsGeneratedImage = supportsTxt2Img
        )
    }
    // Image input is required for transform, inpaint, upscale, and existing-image ADetailer.
    if (selectedMode in setOf(IMAGE_GEN_MODE_IMG2IMG, IMAGE_GEN_MODE_UPSCALE, IMAGE_GEN_MODE_INPAINT) ||
        (selectedMode == IMAGE_GEN_MODE_ADETAILER && adetailerInputMode == ADetailerInputMode.EXISTING_IMAGE)
    ) item(key = "input") {
        ImageGenInputCard(
            repairStrengthState = repairStrengthState, selectedMode = selectedMode, width = width,
            height = height, selectedImagePath = selectedImagePath, imageResolution = imageResolution,
            strengthState = strengthState, inpaintCanvasTransformState = inpaintCanvasTransformState,
            inpaintWorkspace = inpaintWorkspace, imagePreparationCount = imagePreparationCount,
            upscaleFactor = upscaleFactor, upscaleRepeatsState = upscaleRepeatsState,
            selectedModelPath = selectedModelPath, selectedFamilySpec = selectedFamilySpec,
            imagePicker = imagePicker, stepsState = stepsState, imageSourceInUse = imageSourceInUse,
            imageInputBusy = imageInputBusy, removeSelectedSourceImage = removeSelectedSourceImage
        )
    }
    if (selectedMode == IMAGE_GEN_MODE_INPAINT) item(key = "inpaint_options") {
        ImageGenInpaintOptionsCard(
            maskPath = inpaintMaskPath,
            hasSourceImage = selectedImagePath?.let { File(it).isFile && File(it).canRead() } == true,
            onDrawMask = {
                if (imagePreparationCount == 0) openInpaintMaskEditor()
            },
            onImportMask = {
                if (imagePreparationCount == 0) maskPicker.launch("image/*")
            },
            automaticSelectionModels = backgroundRemovalModels,
            automaticSelectionModelPath = selectedAutoMaskModelPath,
            onAutomaticSelectionModelPathChange = { selectedAutoMaskModelPath = it },
            automaticSelectionRunning = pendingAutoMaskPolarity != null,
            onAutoSelectSubject = {
                if (imagePreparationCount == 0) startAutomaticMask(InpaintAutoMaskPolarity.AUTO_SUBJECT)
            },
            onAutoSelectBackground = {
                if (imagePreparationCount == 0) startAutomaticMask(InpaintAutoMaskPolarity.AUTO_BACKGROUND)
            },
            onInstallAutomaticModel = { navController.navigate(Screen.OnnxModels.route) },
            strength = repairStrength,
            onStrengthChange = { repairStrength = it },
            supportsImgCfgScale = selectedFamilySpec?.supportsImgCfgScale == true,
            imgCfgScale = inpaintImgCfgScale,
            onImgCfgScaleChange = { inpaintImgCfgScale = it }
        )
    }
    if (selectedMode == IMAGE_GEN_MODE_ADETAILER) item(key = "adetailer_options") {
        ImageGenADetailerOptionsCard(
            inputMode = adetailerInputMode,
            detectors = compatibleAdetailerModels,
            detectorPath = adetailerModelPath,
            onDetectorPathChange = { adetailerModelPath = it },
            onInstallDetector = { navController.navigate(Screen.SDModels.createRoute("ADETAILER")) },
            detailPrompt = adetailerPrompt,
            onDetailPromptChange = { adetailerPrompt = it },
            detailNegativePrompt = adetailerNegativePrompt,
            rewriteContext = imageRewriteContext,
            rewriteEnabled = !isGenerating,
            onDetailNegativePromptChange = { adetailerNegativePrompt = it },
            confidence = adetailerConfidence,
            onConfidenceChange = { adetailerConfidence = it },
            denoising = adetailerDenoising,
            onDenoisingChange = { adetailerDenoising = it },
            maskBlur = adetailerMaskBlur,
            onMaskBlurChange = { adetailerMaskBlur = it },
            padding = adetailerPadding,
            onPaddingChange = { adetailerPadding = it },
            maxDetections = adetailerMaxDetections,
            onMaxDetectionsChange = { adetailerMaxDetections = it },
            detailWidth = width,
            detailHeight = height,
            resizeInput = adetailerResizeInput,
            onResizeInputChange = { adetailerResizeInput = it },
            advancedArgs = adetailerAdvancedArgs,
            onAdvancedArgsChange = { adetailerAdvancedArgs = it },
            loraModels = compatibleLoraModels,
            loraStack = adetailerLoraStack,
            onLoraStackChange = { adetailerLoraStack = it }
        )
    }
    if (selectedMode != IMAGE_GEN_MODE_UPSCALE) item(key = "workflow-preset") {
        ImageGenWorkflowPresetCard(
            selectedWorkflowPresetIdState = selectedWorkflowPresetIdState,
            workflowHashVerificationFinished = workflowHashVerificationFinished,
            applyWorkflowPreset = applyWorkflowPreset
        )
    }
    item(key = "model") {
        ImageGenModelCard(
            navController = navController, settingsRepo = settingsRepo, selectedMode = selectedMode,
            selectedGenerationModelPathState = selectedGenerationModelPathState,
            selectedUpscalerModelPathState = selectedUpscalerModelPathState,
            acceleratorPlacement = acceleratorPlacement, textEncoderPlacement = textEncoderPlacement,
            diffusionPlacement = diffusionPlacement, vaePlacementExplicit = vaePlacementExplicit,
            vaePlacement = vaePlacement, upscaleFactorState = upscaleFactorState,
            modelsForSelectedMode = modelsForSelectedMode, selectedActiveModel = selectedActiveModel,
            defaultsState = defaultsState, applyBundleDefaults = applyBundleDefaults, isGenerating = isGenerating
        )
    }

    if (selectedMode != 2) item(key = "prompts-and-parameters") {
        ImageGenPromptsAndParametersCard(
            context = context, walkthroughTargets = walkthroughTargets, settingsRepo = settingsRepo,
            sdMaxCpuRamEnabled = sdMaxCpuRamEnabled, sdMaxCpuRamGiB = sdMaxCpuRamGiB, selectedMode = selectedMode,
            promptState = promptState, negativePromptState = negativePromptState, widthState = widthState,
            heightState = heightState, showAdvancedState = showAdvancedState,
            selectedSchedulerState = selectedSchedulerState, adetailerModelPath = adetailerModelPath,
            threadsState = threadsState, selectedActiveModel = selectedActiveModel,
            activeSdParamsModules = activeSdParamsModules, missingRequiredComponents = missingRequiredComponents,
            stepsState = stepsState, cfgScaleState = cfgScaleState, seedState = seedState,
            selectedSamplerState = selectedSamplerState, sdParamsBackendModeState = sdParamsBackendModeState,
            sdParamsBackendSpecState = sdParamsBackendSpecState,
            sdRuntimeBackendModeState = sdRuntimeBackendModeState, isGenerating = isGenerating,
            imageRewriteContext = imageRewriteContext, requiredDimensionMultiple = requiredDimensionMultiple
        )
    }

    if (isQwenImage21 && selectedMode in setOf(IMAGE_GEN_MODE_IMG2IMG, IMAGE_GEN_MODE_INPAINT)) {
        item(key = "qwen-reference-images") {
            ImageGenQwenReferenceImagesCard(
                context = context, selectedMode = selectedMode, selectedImagePath = selectedImagePath,
                selectedReferenceImagePathsState = selectedReferenceImagePathsState,
                referencePicker = referencePicker, imageInputBusy = imageInputBusy
            )
        }
    }

    if (selectedMode != 2) item(key = "style-adapters-group") {
        ImageGenStyleAdaptersGroup(
            navController = navController, clipVisionModels = clipVisionModels, selectedMode = selectedMode,
            ipAdapterEnabledState = ipAdapterEnabledState,
            selectedIpAdapterPathState = selectedIpAdapterPathState,
            selectedClipVisionPathState = selectedClipVisionPathState,
            ipAdapterReferencePathState = ipAdapterReferencePathState,
            ipAdapterStrengthState = ipAdapterStrengthState, controlNetEnabledState = controlNetEnabledState,
            selectedControlNetPathState = selectedControlNetPathState,
            controlStrengthState = controlStrengthState, loraEnabledState = loraEnabledState,
            selectedLoraPathState = selectedLoraPathState, loraStrengthState = loraStrengthState,
            selectedLoraApplyModeState = selectedLoraApplyModeState, loraStackState = loraStackState,
            textualInversionEnabledState = textualInversionEnabledState,
            selectedTextualInversionPathState = selectedTextualInversionPathState, strength = strength,
            selectedFamilySpec = selectedFamilySpec, compatibleControlNetModels = compatibleControlNetModels,
            compatibleLoraModels = compatibleLoraModels,
            compatibleTextualInversionModels = compatibleTextualInversionModels,
            compatibleClipVisionModels = compatibleClipVisionModels,
            compatibleIpAdapterModels = compatibleIpAdapterModels, supportsIpAdapter = supportsIpAdapter,
            supportsLora = supportsLora, errorMessageState = errorMessageState
        )
    }

    if (selectedModelPath != null && selectedMode != 2 && (selectedInspection != null || componentRoles.isNotEmpty() || sdDglOptionsFamily(selectedFamily))) item(key = "model-components-group") {
        ImageGenModelComponentsGroup(
            navController = navController, context = context, selectedMode = selectedMode,
            selectedVaePathState = selectedVaePathState, selectedTaePathState = selectedTaePathState,
            selectedClipLPathState = selectedClipLPathState, selectedClipGPathState = selectedClipGPathState,
            selectedT5xxlPathState = selectedT5xxlPathState, selectedLlmPathState = selectedLlmPathState,
            selectedLlmVisionPathState = selectedLlmVisionPathState,
            selectedPhotoMakerPathState = selectedPhotoMakerPathState, dglOptionsState = dglOptionsState,
            controlNetEnabled = controlNetEnabled, selectedMainModel = selectedMainModel,
            selectedInspection = selectedInspection, selectedFamily = selectedFamily,
            selectedVariant = selectedVariant, selectedPipeline = selectedPipeline,
            selectedFamilySpec = selectedFamilySpec, componentRoles = componentRoles,
            requiredComponentRoles = requiredComponentRoles, compatibleVaeModels = compatibleVaeModels,
            compatibleTaeModels = compatibleTaeModels, compatibleClipLModels = compatibleClipLModels,
            compatibleClipGModels = compatibleClipGModels, compatibleT5xxlModels = compatibleT5xxlModels,
            compatibleLlmModels = compatibleLlmModels, compatibleLlmVisionModels = compatibleLlmVisionModels,
            compatiblePhotoMakerModels = compatiblePhotoMakerModels,
            missingRequiredComponents = missingRequiredComponents, imageGenReadiness = imageGenReadiness
        )
    }

    item(key = "performance-group") {
        ImageGenPerformanceGroup(
            settingsRepo = settingsRepo, sdVaeTiling = sdVaeTiling, sdVaeTileOverlap = sdVaeTileOverlap,
            sdVaeTileSize = sdVaeTileSize, sdVaeRelativeTileSize = sdVaeRelativeTileSize,
            selectedMode = selectedMode, flowShiftTextState = flowShiftTextState,
            diffusionFaEnabledState = diffusionFaEnabledState,
            diffusionConvDirectEnabledState = diffusionConvDirectEnabledState,
            mmapEnabledState = mmapEnabledState, vaeConvDirectEnabledState = vaeConvDirectEnabledState,
            qwenImageZeroCondTEnabledState = qwenImageZeroCondTEnabledState,
            chromaDisableDitMaskEnabledState = chromaDisableDitMaskEnabledState,
            acceleratorPlacement = acceleratorPlacement, textEncoderPlacementState = textEncoderPlacementState,
            diffusionPlacementState = diffusionPlacementState,
            vaePlacementExplicitState = vaePlacementExplicitState, vaePlacementState = vaePlacementState,
            selectedQuantTypeState = selectedQuantTypeState, selectedModelPath = selectedModelPath,
            selectedPipeline = selectedPipeline, selectedFamilySpec = selectedFamilySpec, stepsState = stepsState,
            cacheModeState = cacheModeState, cacheOptionState = cacheOptionState, scmMaskState = scmMaskState,
            scmPolicyState = scmPolicyState, manualCommandFlagsState = manualCommandFlagsState
        )
    }

    item(key = "run-state") {
        ImageGenRunStateBlock(
            navController = navController, selectedMode = selectedMode, imagePicker = imagePicker,
            openInpaintMaskEditor = openInpaintMaskEditor, isGenerating = isGenerating,
            imageInputBusy = imageInputBusy, imageGenReadiness = imageGenReadiness
        )
    }

    if (generationState is SDGenerationState.Complete) {
        item(key = "complete") { Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer
            ),
            shape = RoundedCornerShape(12.dp)
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    stringResource(R.string.imagegen_success),
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        } }
    }
}
