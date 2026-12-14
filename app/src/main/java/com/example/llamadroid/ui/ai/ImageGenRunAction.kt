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

internal fun imageGenGenerateAction(
    context: Context,
    resources: Resources,
    settingsRepo: SettingsRepository,
    startupGuard: AiJobStartupGuard,
    binaryRepo: BinaryRepository,
    batteryGateState: BatteryOptimizationGateState,
    sdVaeTiling: Boolean,
    sdVaeTileOverlap: Float,
    sdVaeTileSize: String,
    sdVaeRelativeTileSize: String,
    sdTensorTypeRules: String,
    scope: CoroutineScope,
    queueRepository: GenerationQueueRepository,
    selectedMode: Int,
    selectedWorkflowPresetIdState: MutableState<String?>,
    workflowBinaryCapabilities: SdBinaryCapabilities?,
    selectedGenerationModelPathState: MutableState<String?>,
    promptState: MutableState<String>,
    negativePromptState: MutableState<String>,
    widthState: MutableIntState,
    heightState: MutableIntState,
    selectedVaePathState: MutableState<String?>,
    selectedTaePathState: MutableState<String?>,
    selectedClipLPathState: MutableState<String?>,
    selectedClipGPathState: MutableState<String?>,
    selectedT5xxlPathState: MutableState<String?>,
    selectedLlmPathState: MutableState<String?>,
    selectedLlmVisionPathState: MutableState<String?>,
    selectedPhotoMakerPathState: MutableState<String?>,
    dglOptionsState: MutableState<SdDglImageOptions>,
    ipAdapterEnabledState: MutableState<Boolean>,
    selectedIpAdapterPathState: MutableState<String?>,
    selectedClipVisionPathState: MutableState<String?>,
    ipAdapterReferencePathState: MutableState<String?>,
    ipAdapterStrengthState: MutableFloatState,
    controlNetEnabledState: MutableState<Boolean>,
    selectedControlNetPathState: MutableState<String?>,
    controlStrengthState: MutableFloatState,
    loraEnabledState: MutableState<Boolean>,
    selectedLoraPathState: MutableState<String?>,
    loraStrengthState: MutableFloatState,
    selectedLoraApplyModeState: MutableState<SdLoraApplyMode?>,
    loraStackState: MutableState<List<SdLoraSpec>>,
    textualInversionEnabledState: MutableState<Boolean>,
    selectedTextualInversionPathState: MutableState<String?>,
    flowShiftTextState: MutableState<String>,
    selectedSchedulerState: MutableState<SdScheduler?>,
    diffusionFaEnabledState: MutableState<Boolean>,
    diffusionConvDirectEnabledState: MutableState<Boolean>,
    mmapEnabledState: MutableState<Boolean>,
    vaeConvDirectEnabledState: MutableState<Boolean>,
    qwenImageZeroCondTEnabledState: MutableState<Boolean>,
    chromaDisableDitMaskEnabledState: MutableState<Boolean>,
    acceleratorPlacement: String?,
    textEncoderPlacementState: MutableState<String>,
    diffusionPlacementState: MutableState<String>,
    vaePlacementExplicitState: MutableState<Boolean>,
    vaePlacementState: MutableState<String>,
    selectedImagePath: String?,
    selectedReferenceImagePathsState: MutableState<List<String>>,
    strengthState: MutableFloatState,
    repairStrengthState: MutableFloatState,
    inpaintMaskPath: String?,
    inpaintWorkspace: InpaintWorkspace?,
    inpaintImgCfgScale: Float,
    adetailerModelPath: String?,
    adetailerInputMode: ADetailerInputMode,
    adetailerPrompt: String,
    adetailerNegativePrompt: String,
    adetailerLoraStack: List<SdLoraSpec>,
    adetailerConfidence: Float,
    adetailerDenoising: Float,
    adetailerMaskBlur: Int,
    adetailerPadding: Int,
    adetailerMaxDetections: Int,
    adetailerResizeInput: Boolean,
    adetailerAdvancedArgs: String,
    workflowInstalledModels: List<ModelEntity>,
    selectedQuantTypeState: MutableState<String>,
    upscaleRepeatsState: MutableIntState,
    threadsState: MutableIntState,
    selectedModelPath: String?,
    selectedMainModel: ModelEntity?,
    selectedFamily: SdModelFamily?,
    selectedVariant: String?,
    selectedPipeline: SdPipelineResolution?,
    selectedFamilySpec: SdModelFamilySpec?,
    localMaxVramCpuGiB: String,
    compatibleClipVisionModels: List<ModelEntity>,
    compatibleIpAdapterModels: List<ModelEntity>,
    supportsIpAdapter: Boolean,
    stepsState: MutableIntState,
    cfgScaleState: MutableFloatState,
    seedState: MutableLongState,
    selectedSamplerState: MutableState<SamplingMethod>,
    cacheModeState: MutableState<SdCacheMode?>,
    cacheOptionState: MutableState<String>,
    scmMaskState: MutableState<String>,
    scmPolicyState: MutableState<SdCacheScmPolicy?>,
    manualCommandFlagsState: MutableState<String>,
    sdParamsBackendModeState: MutableState<SdParamsBackendMode>,
    sdParamsBackendSpecState: MutableState<String>,
    sdRuntimeBackendModeState: MutableState<SdRuntimeBackendMode>,
    effectiveSdMode: SDMode,
    errorMessageState: MutableState<String?>,
    dismissedErrorState: MutableState<String?>,
    outputDir: File,
    imageGenOperation: ImageGenOperation,
    imageGenReadiness: ImageGenReadiness,
    requiredDimensionMultiple: Int
): (Boolean) -> Unit {
    var selectedWorkflowPresetId by selectedWorkflowPresetIdState
    var selectedGenerationModelPath by selectedGenerationModelPathState
    var prompt by promptState
    var negativePrompt by negativePromptState
    var width by widthState
    var height by heightState
    var selectedVaePath by selectedVaePathState
    var selectedTaePath by selectedTaePathState
    var selectedClipLPath by selectedClipLPathState
    var selectedClipGPath by selectedClipGPathState
    var selectedT5xxlPath by selectedT5xxlPathState
    var selectedLlmPath by selectedLlmPathState
    var selectedLlmVisionPath by selectedLlmVisionPathState
    var selectedPhotoMakerPath by selectedPhotoMakerPathState
    var dglOptions by dglOptionsState
    var ipAdapterEnabled by ipAdapterEnabledState
    var selectedIpAdapterPath by selectedIpAdapterPathState
    var selectedClipVisionPath by selectedClipVisionPathState
    var ipAdapterReferencePath by ipAdapterReferencePathState
    var ipAdapterStrength by ipAdapterStrengthState
    var controlNetEnabled by controlNetEnabledState
    var selectedControlNetPath by selectedControlNetPathState
    var controlStrength by controlStrengthState
    var loraEnabled by loraEnabledState
    var selectedLoraPath by selectedLoraPathState
    var loraStrength by loraStrengthState
    var selectedLoraApplyMode by selectedLoraApplyModeState
    var loraStack by loraStackState
    var textualInversionEnabled by textualInversionEnabledState
    var selectedTextualInversionPath by selectedTextualInversionPathState
    var flowShiftText by flowShiftTextState
    var selectedScheduler by selectedSchedulerState
    var diffusionFaEnabled by diffusionFaEnabledState
    var diffusionConvDirectEnabled by diffusionConvDirectEnabledState
    var mmapEnabled by mmapEnabledState
    var vaeConvDirectEnabled by vaeConvDirectEnabledState
    var qwenImageZeroCondTEnabled by qwenImageZeroCondTEnabledState
    var chromaDisableDitMaskEnabled by chromaDisableDitMaskEnabledState
    var textEncoderPlacement by textEncoderPlacementState
    var diffusionPlacement by diffusionPlacementState
    var vaePlacementExplicit by vaePlacementExplicitState
    var vaePlacement by vaePlacementState
    var selectedReferenceImagePaths by selectedReferenceImagePathsState
    var strength by strengthState
    var repairStrength by repairStrengthState
    var selectedQuantType by selectedQuantTypeState
    var upscaleRepeats by upscaleRepeatsState
    var threads by threadsState
    var steps by stepsState
    var cfgScale by cfgScaleState
    var seed by seedState
    var selectedSampler by selectedSamplerState
    var cacheMode by cacheModeState
    var cacheOption by cacheOptionState
    var scmMask by scmMaskState
    var scmPolicy by scmPolicyState
    var manualCommandFlags by manualCommandFlagsState
    var sdParamsBackendMode by sdParamsBackendModeState
    var sdParamsBackendSpec by sdParamsBackendSpecState
    var sdRuntimeBackendMode by sdRuntimeBackendModeState
    var errorMessage by errorMessageState
    var dismissedError by dismissedErrorState
    return generate@{ addToQueue ->
        if (selectedMode != IMAGE_GEN_MODE_UPSCALE &&
            selectedPipeline?.blockingIssues?.isNotEmpty() == true
        ) {
            errorMessage = resources.getString(R.string.imagegen_sd_pipeline_unresolved)
            GenerationDiagnosticsStore.recordBreadcrumb(
                source = IMAGE_GEN_UI_DIAGNOSTIC_SOURCE,
                mode = effectiveSdMode.name,
                event = "ui_pipeline_preflight_failed",
                details = selectedPipeline.blockingIssues.joinToString(",") { it.code.name }
            )
            return@generate
        }
        imageGenImg2ImgBlock(selectedMainModel, selectedLlmVisionPath)?.takeIf { effectiveSdMode == SDMode.IMG2IMG }?.let {
            errorMessage = resources.getString(it.errorRes)
            return@generate
        }
        selectedWorkflowPresetId?.let { presetId ->
            SdWorkflowPresetCatalog.byId(presetId)?.let { preset ->
                val gate = evaluateSdWorkflowGate(
                    preset = preset,
                    installedModels = workflowInstalledModels,
                    binaryCapabilities = workflowBinaryCapabilities,
                    // Hashes are verified in the IO LaunchedEffect above. The gate
                    // only consults the cache, so Generate never hashes multi-GB
                    // checkpoints on the main thread.
                    verifyHashes = true,
                    selection = SdWorkflowSelection(
                        mode = when (selectedMode) {
                            IMAGE_GEN_MODE_INPAINT -> "inpaint"
                            IMAGE_GEN_MODE_ADETAILER -> "adetailer"
                            else -> "other"
                        },
                        modelPath = selectedGenerationModelPath,
                        detectorPath = adetailerModelPath,
                        vaePath = selectedVaePath,
                        maxDetections = adetailerMaxDetections,
                        advancedArgs = adetailerAdvancedArgs
                    )
                )
                if (!gate.ready) {
                    errorMessage = resources.getString(R.string.sd_workflow_gate_missing)
                    return@generate
                }
            }
        }
        val modelPath = selectedModelPath
        val inputImagePath = selectedImagePath
        val effectiveInputImagePath = inputImagePath.takeIf {
            selectedMode != IMAGE_GEN_MODE_ADETAILER ||
                adetailerInputMode == ADetailerInputMode.EXISTING_IMAGE
        }
        val mode = effectiveSdMode
        val effectiveReferenceImagePaths = if (
            selectedFamilySpec?.img2imgInputMode == SdImageInputMode.REFERENCE_IMAGE &&
            mode == SDMode.IMG2IMG
        ) {
            (listOfNotNull(effectiveInputImagePath) + selectedReferenceImagePaths).take(MAX_IMAGE_GEN_REFERENCE_IMAGES)
        } else {
            emptyList()
        }
        val sdBinaryPath = binaryRepo.getSdBinary()?.absolutePath
        if (requiredDimensionMultiple > 8 &&
            !isValidSdImageDimensions(width, height, requiredDimensionMultiple)
        ) {
            errorMessage = resources.getString(
                R.string.imagegen_qwen_dimensions_multiple,
                requiredDimensionMultiple
            )
            return@generate
        }
        val launchIssue = validateSdLaunchInputs(
            mode = mode,
            modelPath = modelPath,
            inputImagePath = effectiveInputImagePath,
            sdBinaryPath = sdBinaryPath,
            referenceImagePaths = effectiveReferenceImagePaths
        )
        if (launchIssue != null) {
            val message = sdLaunchIssueMessage(context, mode, launchIssue)
            errorMessage = message
            GenerationDiagnosticsStore.recordBreadcrumb(
                source = IMAGE_GEN_UI_DIAGNOSTIC_SOURCE,
                mode = mode.name,
                event = "ui_preflight_failed",
                details = "issue=${launchIssue.name}"
            )
            return@generate
        }
        val effectiveIpAdapter = if (
            selectedMode !in setOf(IMAGE_GEN_MODE_UPSCALE, IMAGE_GEN_MODE_INPAINT, IMAGE_GEN_MODE_ADETAILER) &&
            ipAdapterEnabled
        ) {
            try {
                validateSdIpAdapterConfig(
                    config = SdIpAdapterConfig(
                        adapterPath = selectedIpAdapterPath.orEmpty(),
                        clipVisionPath = selectedClipVisionPath.orEmpty(),
                        imagePath = ipAdapterReferencePath.orEmpty(),
                        strength = ipAdapterStrength
                    ),
                    supportsIpAdapter = supportsIpAdapter,
                    adapterCompatible = compatibleIpAdapterModels.any {
                        it.path == selectedIpAdapterPath && com.example.llamadroid.sd.sdIpAdapterComponentMatchesMain(selectedMainModel, it)
                    },
                    clipVisionCompatible = compatibleClipVisionModels.any {
                        it.path == selectedClipVisionPath && com.example.llamadroid.sd.sdIpAdapterComponentMatchesMain(selectedMainModel, it)
                    }
                )
            } catch (error: SdIpAdapterConfigurationException) {
                errorMessage = sdIpAdapterErrorMessage(context, error)
                return@generate
            }
        } else {
            null
        }

        try {
            if (selectedMode == IMAGE_GEN_MODE_INPAINT) {
                validateSdInpaintInputs(
                    sourceImagePath = inputImagePath,
                    maskImagePath = inpaintMaskPath,
                    strength = repairStrength,
                    width = width,
                    height = height
                )
            }
            if (selectedMode == IMAGE_GEN_MODE_ADETAILER) {
                validateSdADetailerConfig(
                    SdADetailerConfig(
                        modelPath = adetailerModelPath.orEmpty(),
                        prompt = adetailerPrompt.ifBlank { prompt },
                        negativePrompt = adetailerNegativePrompt,
                        confidence = adetailerConfidence,
                        denoisingStrength = adetailerDenoising,
                        maskBlur = adetailerMaskBlur,
                        padding = adetailerPadding,
                        maxDetections = adetailerMaxDetections,
                        advancedArgs = adetailerAdvancedArgs,
                        loras = adetailerLoraStack
                    )
                )
            }
        } catch (configurationError: SdADetailerConfigurationException) {
            errorMessage = sdADetailerErrorMessage(context, configurationError)
            return@generate
        } catch (configurationError: IllegalArgumentException) {
            errorMessage = configurationError.message ?: resources.getString(R.string.error_generic)
            return@generate
        }

        if (imageGenReadiness.isReady) {
            errorMessage = null; dismissedError = null

            val subfolder = when (imageGenOperation) {
                ImageGenOperation.ADETAILER_EXISTING, ImageGenOperation.ADETAILER_GENERATED -> "adetailer"
                else -> when (mode) {
                SDMode.TXT2IMG -> "txt2img"
                SDMode.IMG2IMG -> "img2img"
                SDMode.ADETAILER -> "adetailer"
                SDMode.UPSCALE -> "upscaled"
                }
            }

            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val filename = "sd_$timestamp.png"
            val modeOutputDir = File(outputDir, subfolder).apply { mkdirs() }
            val outputFile = File(modeOutputDir, filename)

            val threadCount = if (threads > 0) threads else when (mode) {
                SDMode.TXT2IMG -> settingsRepo.sdTxt2imgThreads.value
                SDMode.IMG2IMG -> settingsRepo.sdImg2imgThreads.value
                SDMode.ADETAILER -> if (adetailerInputMode == ADetailerInputMode.EXISTING_IMAGE) {
                    settingsRepo.sdImg2imgThreads.value
                } else {
                    settingsRepo.sdTxt2imgThreads.value
                }
                SDMode.UPSCALE -> settingsRepo.sdUpscaleThreads.value
            }

            if (mode == SDMode.UPSCALE) {
                val config = SDUpscaleConfig(
                    modelPath = modelPath ?: "",
                    outputPath = outputFile.absolutePath,
                    inputImagePath = inputImagePath ?: "",
                    upscaleRepeats = upscaleRepeats,
                    threads = threadCount,
                    sdParamsBackendSpec = sdParamsBackendSpec,
                    sdParamsBackendMode = sdParamsBackendMode.storedValue,
                    sdRuntimeBackendMode = acceleratorPlacement?.let { com.example.llamadroid.service.SdPlacementPolicy.runtimeBackendArg(it, textEncoderPlacement, diffusionPlacement, vaePlacement, vaePlacementExplicit) } ?: sdRuntimeBackendMode.storedValue,
                    maxVramCpuGiB = localMaxVramCpuGiB,
                    customFlags = manualCommandFlags
                )

                if (addToQueue) {
                    scope.launch {
                        runCatching { queueRepository.add(GenerationQueueSnapshot.upscale(context, config)) }
                            .onSuccess {
                                android.widget.Toast.makeText(context, R.string.generation_queue_added,
                                    android.widget.Toast.LENGTH_SHORT).show()
                            }
                            .onFailure { error ->
                                errorMessage = error.message ?: resources.getString(R.string.generation_queue_add_failed)
                            }
                    }
                } else batteryGateState.runAfterCheck {
                    val launchDetails = buildString {
                        append("model=${File(config.modelPath).name}")
                        append(" input=${File(config.inputImagePath).name}")
                        append(" repeats=${config.upscaleRepeats}")
                        append(" threads=${config.threads}")
                    }
                    GenerationDiagnosticsStore.recordBreadcrumb(
                        source = IMAGE_GEN_UI_DIAGNOSTIC_SOURCE,
                        mode = mode.name,
                        event = "ui_launch_requested",
                        details = launchDetails
                    )
                    runCatching {
                        startupGuard.run("sd_upscale_start") {
                            ContextCompat.startForegroundService(
                                context,
                                StableDiffusionService.createStartUpscaleIntent(context, config)
                            )
                        }
                        GenerationDiagnosticsStore.recordBreadcrumb(
                            source = IMAGE_GEN_UI_DIAGNOSTIC_SOURCE,
                            mode = mode.name,
                            event = "ui_launch_dispatched",
                            details = launchDetails
                        )
                    }.onFailure { error ->
                        GenerationDiagnosticsStore.recordBreadcrumb(
                            source = IMAGE_GEN_UI_DIAGNOSTIC_SOURCE,
                            mode = mode.name,
                            event = "ui_launch_failed",
                            details = "$launchDetails error=${error.javaClass.simpleName}: ${error.message}"
                        )
                        errorMessage = error.message ?: resources.getString(R.string.error_generic)
                    }
                }
            } else {
                val config = SDConfig(
                    mode = mode,
                    modelPath = modelPath ?: "",
                    sigmas = selectedMainModel?.let(::sdBundleSigmasFor).orEmpty(),
                    prompt = if (imageGenOperation == ImageGenOperation.ADETAILER_EXISTING) adetailerPrompt else prompt,
                    negativePrompt = negativePrompt,
                    width = width,
                    height = height,
                    steps = steps,
                    cfgScale = cfgScale,
                    seed = seed,
                    samplingMethod = selectedSampler,
                    scheduler = selectedScheduler,
                    outputPath = outputFile.absolutePath,
                    initImage = effectiveInputImagePath,
                    referenceImages = effectiveReferenceImagePaths,
                    maskImage = if (selectedMode == IMAGE_GEN_MODE_INPAINT) inpaintMaskPath else null,
                    strength = modeStrength(selectedMode, strength, repairStrength),
                    imgCfgScale = if (
                        selectedMode == IMAGE_GEN_MODE_INPAINT &&
                        selectedFamilySpec?.supportsImgCfgScale == true
                    ) inpaintImgCfgScale else null,
                    upscaleModel = null,
                    upscaleRepeats = upscaleRepeats,
                    threads = threadCount,
                    modelLayout = selectedPipeline?.mainLayout,
                    modelFamily = selectedFamily?.storedValue,
                    modelVariant = selectedVariant,
                    vaePath = selectedVaePath,
                    taePath = selectedTaePath,
                    clipLPath = selectedClipLPath,
                    clipGPath = selectedClipGPath,
                    t5xxlPath = selectedT5xxlPath,
                    llmPath = selectedLlmPath,
                    llmVisionPath = selectedLlmVisionPath,
                    controlNetPath = if (controlNetEnabled && selectedMode == IMAGE_GEN_MODE_IMG2IMG) selectedControlNetPath else null,
                    controlImagePath = if (controlNetEnabled && selectedMode == IMAGE_GEN_MODE_IMG2IMG) selectedImagePath else null,
                    controlStrength = controlStrength,
                    loraPath = if (loraEnabled) loraStack.firstOrNull()?.path ?: selectedLoraPath else null,
                    loraStrength = loraStack.firstOrNull()?.strength ?: loraStrength,
                    loraApplyMode = if (loraEnabled) selectedLoraApplyMode else null,
                    loras = if (loraEnabled) loraStack else emptyList(),
                    textualInversionPath = if (textualInversionEnabled) {
                        selectedTextualInversionPath
                    } else {
                        null
                    },
                    photoMakerPath = selectedPhotoMakerPath.takeIf { imageGenPhotoMakerAllowed(selectedMode, controlNetEnabled) },
                    ipAdapter = if (selectedMode in setOf(IMAGE_GEN_MODE_INPAINT, IMAGE_GEN_MODE_ADETAILER)) null else effectiveIpAdapter,
                    adetailer = if (selectedMode == IMAGE_GEN_MODE_ADETAILER) SdADetailerConfig(
                        modelPath = adetailerModelPath.orEmpty(),
                        prompt = adetailerPrompt.ifBlank { prompt },
                        negativePrompt = adetailerNegativePrompt,
                        confidence = adetailerConfidence,
                        denoisingStrength = adetailerDenoising,
                        maskBlur = adetailerMaskBlur,
                        padding = adetailerPadding,
                        maxDetections = adetailerMaxDetections,
                        advancedArgs = adetailerAdvancedArgs,
                        loras = adetailerLoraStack
                    ) else null,
                    adetailerResizeInput = adetailerResizeInput,
                    flowShift = flowShiftText.toFloatOrNull(),
                    diffusionFa = diffusionFaEnabled,
                    diffusionConvDirect = diffusionConvDirectEnabled,
                    mmap = mmapEnabled,
                    vaeConvDirect = vaeConvDirectEnabled,
                    qwenImageZeroCondT = qwenImageZeroCondTEnabled,
                    chromaDisableDitMask = chromaDisableDitMaskEnabled,
                    sdParamsBackendSpec = sdParamsBackendSpec,
                    sdParamsBackendMode = sdParamsBackendMode.storedValue,
                    sdRuntimeBackendMode = acceleratorPlacement?.let { com.example.llamadroid.service.SdPlacementPolicy.runtimeBackendArg(it, textEncoderPlacement, diffusionPlacement, vaePlacement, vaePlacementExplicit) } ?: sdRuntimeBackendMode.storedValue,
                    maxVramCpuGiB = localMaxVramCpuGiB,
                    vaeTiling = sdVaeTiling,
                    vaeTileOverlap = sdVaeTileOverlap,
                    vaeTileSize = sdVaeTileSize,
                    vaeRelativeTileSize = sdVaeRelativeTileSize,
                    tensorTypeRules = sdTensorTypeRules,
                    quantizationType = selectedQuantType,
                    cacheMode = cacheMode,
                    cacheOption = cacheOption,
                    scmMask = scmMask,
                    scmPolicy = scmPolicy,
                    customFlags = manualCommandFlags,
                    operation = imageGenOperation.name,
                    sourceTransform = inpaintWorkspace?.transform?.name,
                    maskProvenance = inpaintWorkspace?.provenance?.name,
                    maskPolarity = if (selectedMode == IMAGE_GEN_MODE_INPAINT) "WHITE_REGENERATES" else null,
                    workflowPresetId = selectedWorkflowPresetId,
                    workflowBundleId = selectedWorkflowPresetId
                        ?.let(SdWorkflowPresetCatalog::byId)
                        ?.bundle
                        ?.id,
                    workflowRevision = selectedWorkflowPresetId
                        ?.let(SdWorkflowPresetCatalog::byId)
                        ?.files
                        ?.joinToString(",") { file -> "${file.id}@${file.revision}" }
                ).withDglOptions(dglOptions, selectedFamily)

                if (addToQueue) {
                    scope.launch {
                        runCatching { queueRepository.add(GenerationQueueSnapshot.image(context, config)) }
                            .onSuccess {
                                android.widget.Toast.makeText(context, R.string.generation_queue_added,
                                    android.widget.Toast.LENGTH_SHORT).show()
                            }
                            .onFailure { error ->
                                errorMessage = error.message ?: resources.getString(R.string.generation_queue_add_failed)
                            }
                    }
                } else batteryGateState.runAfterCheck {
                    val launchDetails = buildSdLaunchBreadcrumbDetails(config)
                    GenerationDiagnosticsStore.recordBreadcrumb(
                        source = IMAGE_GEN_UI_DIAGNOSTIC_SOURCE,
                        mode = mode.name,
                        event = "ui_launch_requested",
                        details = launchDetails
                    )
                    runCatching {
                        startupGuard.run("sd_${mode.name.lowercase()}_start") {
                            ContextCompat.startForegroundService(
                                context,
                                StableDiffusionService.createStartIntent(context, config)
                            )
                        }
                        GenerationDiagnosticsStore.recordBreadcrumb(
                            source = IMAGE_GEN_UI_DIAGNOSTIC_SOURCE,
                            mode = mode.name,
                            event = "ui_launch_dispatched",
                            details = launchDetails
                        )
                    }.onFailure { error ->
                        GenerationDiagnosticsStore.recordBreadcrumb(
                            source = IMAGE_GEN_UI_DIAGNOSTIC_SOURCE,
                            mode = mode.name,
                            event = "ui_launch_failed",
                            details = "$launchDetails error=${error.javaClass.simpleName}: ${error.message}"
                        )
                        errorMessage = error.message ?: resources.getString(R.string.error_generic)
                    }
                }
            }
        }
    }
}

internal fun imageGenStartAutomaticMaskAction(
    navController: NavController,
    context: Context,
    resources: Resources,
    backgroundRemovalModels: List<ModelEntity>,
    widthState: MutableIntState,
    heightState: MutableIntState,
    selectedImagePathState: MutableState<String?>,
    imageResolutionState: MutableState<Pair<Int, Int>?>,
    inpaintCanvasTransformState: MutableState<InpaintCanvasTransform>,
    inpaintWorkspaceState: MutableState<InpaintWorkspace?>,
    pendingAutoMaskPolarityState: MutableState<InpaintAutoMaskPolarity?>,
    pendingAutoMaskGenerationState: MutableState<ImageGenSourceSelectionGeneration?>,
    selectedAutoMaskModelPathState: MutableState<String?>,
    backgroundRemovalState: OnnxBackgroundRemovalState,
    imagePreparationScope: CoroutineScope,
    beginImagePreparation: (Boolean) -> ImageGenSourceSelectionGeneration,
    finishImagePreparation: () -> Unit,
    isCurrentSelection: (ImageGenSourceSelectionGeneration) -> Boolean
): (InpaintAutoMaskPolarity) -> Unit {
    var width by widthState
    var height by heightState
    var selectedImagePath by selectedImagePathState
    var imageResolution by imageResolutionState
    var inpaintCanvasTransform by inpaintCanvasTransformState
    var inpaintWorkspace by inpaintWorkspaceState
    var pendingAutoMaskPolarity by pendingAutoMaskPolarityState
    var pendingAutoMaskGeneration by pendingAutoMaskGenerationState
    var selectedAutoMaskModelPath by selectedAutoMaskModelPathState
    return { polarity ->
        val model = backgroundRemovalModels.firstOrNull { it.path == selectedAutoMaskModelPath }
        if (model == null) {
            navController.navigate(Screen.OnnxModels.route)
        } else if (backgroundRemovalState !is OnnxBackgroundRemovalState.Running) {
            val generation = beginImagePreparation(false)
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
                    if (!isCurrentSelection(generation) || selectedImagePath != sourcePath) {
                        withContext(Dispatchers.IO) { InpaintWorkspaceManager.delete(workspace) }
                        return@launch
                    }
                    inpaintWorkspace = workspace
                    selectedImagePath = workspace.sourcePath
                    imageResolution = workspace.canvasWidth to workspace.canvasHeight
                    pendingAutoMaskPolarity = polarity
                    pendingAutoMaskGeneration = generation
                    OnnxBackgroundRemovalStateStore.reset()
                    OnnxBackgroundRemovalService.start(
                        context,
                        OnnxBackgroundRemovalConfig(
                            modelPath = model.path,
                            modelName = model.filename,
                            inputPaths = listOf(workspace.sourcePath),
                            inputNames = listOf(File(workspace.sourcePath).name),
                            exportMask = true,
                            resizeBeforeProcessing = false,
                            preserveSourceNames = false
                        )
                    )
                } catch (failure: CancellationException) {
                    createdWorkspace?.let { stale ->
                        withContext(NonCancellable + Dispatchers.IO) { InpaintWorkspaceManager.delete(stale) }
                    }
                    throw failure
                } catch (failure: Exception) {
                    pendingAutoMaskPolarity = null
                    pendingAutoMaskGeneration = null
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
}

internal fun imageGenCommitInpaintMaskAction(
    context: Context,
    resources: Resources,
    inpaintMaskPathState: MutableState<String?>,
    inpaintWorkspaceState: MutableState<InpaintWorkspace?>,
    showInpaintMaskEditorState: MutableState<Boolean>,
    pendingFullInpaintMaskState: MutableState<InpaintMaskRaster?>,
    imagePreparationScope: CoroutineScope,
    beginImagePreparation: (Boolean) -> ImageGenSourceSelectionGeneration,
    finishImagePreparation: () -> Unit,
    isCurrentSelection: (ImageGenSourceSelectionGeneration) -> Boolean
): (InpaintMaskRaster) -> Unit {
    var inpaintMaskPath by inpaintMaskPathState
    var inpaintWorkspace by inpaintWorkspaceState
    var showInpaintMaskEditor by showInpaintMaskEditorState
    var pendingFullInpaintMask by pendingFullInpaintMaskState
    return { raster ->
        val workspace = inpaintWorkspace
        if (workspace != null) {
            val generation = beginImagePreparation(false)
            imagePreparationScope.launch {
                try {
                    val savedWorkspace = InpaintWorkspaceManager.saveMask(
                        workspace = workspace,
                        raster = raster,
                        provenance = InpaintMaskProvenance.DRAWN
                    )
                    if (!isCurrentSelection(generation) || inpaintWorkspace?.id != workspace.id) {
                        withContext(Dispatchers.IO) { InpaintWorkspaceManager.delete(savedWorkspace) }
                        return@launch
                    }
                    inpaintWorkspace = savedWorkspace
                    inpaintMaskPath = savedWorkspace.maskPath
                    showInpaintMaskEditor = false
                    pendingFullInpaintMask = null
                } catch (failure: CancellationException) {
                    if (!isCurrentSelection(generation)) {
                        withContext(Dispatchers.IO) { InpaintWorkspaceManager.delete(workspace) }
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
}

internal fun imageGenOpenInpaintMaskEditorAction(
    context: Context,
    resources: Resources,
    widthState: MutableIntState,
    heightState: MutableIntState,
    selectedImagePathState: MutableState<String?>,
    imageResolutionState: MutableState<Pair<Int, Int>?>,
    inpaintCanvasTransformState: MutableState<InpaintCanvasTransform>,
    inpaintWorkspaceState: MutableState<InpaintWorkspace?>,
    showInpaintMaskEditorState: MutableState<Boolean>,
    imagePreparationScope: CoroutineScope,
    beginImagePreparation: (Boolean) -> ImageGenSourceSelectionGeneration,
    finishImagePreparation: () -> Unit,
    isCurrentSelection: (ImageGenSourceSelectionGeneration) -> Boolean
): () -> Unit {
    var width by widthState
    var height by heightState
    var selectedImagePath by selectedImagePathState
    var imageResolution by imageResolutionState
    var inpaintCanvasTransform by inpaintCanvasTransformState
    var inpaintWorkspace by inpaintWorkspaceState
    var showInpaintMaskEditor by showInpaintMaskEditorState
    return {
        val generation = beginImagePreparation(false)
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
                if (!isCurrentSelection(generation) || selectedImagePath != sourcePath) {
                    withContext(Dispatchers.IO) { InpaintWorkspaceManager.delete(workspace) }
                    return@launch
                }
                inpaintWorkspace = workspace
                selectedImagePath = workspace.sourcePath
                imageResolution = workspace.canvasWidth to workspace.canvasHeight
                showInpaintMaskEditor = true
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
