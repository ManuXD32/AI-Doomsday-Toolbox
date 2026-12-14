package com.example.llamadroid.ui.ai

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.example.llamadroid.R
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.data.SharedFileHolder
import com.example.llamadroid.data.SharedFileTarget
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.data.db.ModelType
import com.example.llamadroid.sd.SdLoraApplyMode
import com.example.llamadroid.sd.SdTaeCheck
import com.example.llamadroid.sd.SdVideoComponentRole
import com.example.llamadroid.sd.SdVideoWorkflow
import com.example.llamadroid.sd.isSdVideoMainModel
import com.example.llamadroid.sd.resolvedSdVideoFamily
import com.example.llamadroid.sd.sdVideoComponentCandidates
import com.example.llamadroid.sd.toSdLoraSpecs
import com.example.llamadroid.sd.validateSdLoras
import com.example.llamadroid.service.GeneratedVideoMetadata
import com.example.llamadroid.service.GenerationQueueRepository
import com.example.llamadroid.service.GenerationQueueRuntime
import com.example.llamadroid.service.GenerationQueueSnapshot
import com.example.llamadroid.service.SamplingMethod
import com.example.llamadroid.service.SdCacheMode
import com.example.llamadroid.service.SdCacheScmPolicy
import com.example.llamadroid.service.SdScheduler
import com.example.llamadroid.service.VideoGenerationConfig
import com.example.llamadroid.service.VideoGenerationMode
import com.example.llamadroid.service.VideoGenerationService
import com.example.llamadroid.service.VideoGenerationState
import com.example.llamadroid.service.VideoGenerationStateHolder
import com.example.llamadroid.service.VideoReuseDraftAdapter
import com.example.llamadroid.service.VideoReuseHandoffStore
import com.example.llamadroid.service.VideoReusePayload
import com.example.llamadroid.service.VideoReuseTarget
import com.example.llamadroid.service.VideoRuntimeOptions
import com.example.llamadroid.service.loadGeneratedVideoMetadata
import com.example.llamadroid.service.parseVideoRuntimeOptions
import com.example.llamadroid.service.resolveVideoReuseSources
import com.example.llamadroid.ui.components.AppScreenScaffold
import com.example.llamadroid.ui.components.AppScrollableTabRow
import com.example.llamadroid.ui.components.AppStateKind
import com.example.llamadroid.ui.components.AppStatePanel
import com.example.llamadroid.ui.components.AppTaskActionFooter
import com.example.llamadroid.ui.components.ImportedVideoImage
import com.example.llamadroid.ui.components.importVideoImage
import com.example.llamadroid.ui.components.videoComponentLabel
import com.example.llamadroid.ui.components.videoGenerationReadiness
import com.example.llamadroid.ui.components.videoInputLabel
import com.example.llamadroid.ui.components.videoLorasForValidation
import com.example.llamadroid.ui.walkthrough.LocalWalkthroughTargets
import com.example.llamadroid.ui.walkthrough.walkthroughTarget
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoGenScreen(navController: NavController, initialTab: String = "create") {
    val context = LocalContext.current
    val resources = LocalResources.current
    val walkthroughTargets = LocalWalkthroughTargets.current
    val scope = rememberCoroutineScope()
    val queueRepository = remember(context) { GenerationQueueRepository(context) }
    val queueRunning by GenerationQueueRuntime.active.collectAsState()
    val queuePendingCount by queueRepository.pendingCountFlow.collectAsState(initial = 0)
    val batteryGateState = rememberBatteryOptimizationGateState()
    val settingsRepo = remember { SettingsRepository(context) }
    val restoredDraft = remember { settingsRepo.videoGenerationDraft() }
    val externalVideoInputPending = remember {
        SharedFileHolder.pendingFile.value?.target == SharedFileTarget.VIDEO_GENERATION
    }
    val keepScreenAwakeDuringGeneration by settingsRepo.keepScreenAwakeDuringGeneration.collectAsState()
    val sdMaxCpuRamEnabled by settingsRepo.sdMaxCpuRamEnabled.collectAsState()
    val sdMaxCpuRamGiB by settingsRepo.sdMaxCpuRamGiB.collectAsState()
    val selectedSdNativeBinary by settingsRepo.stableDiffusionNativeBinarySelection.collectAsState()
    val acceleratorPlacement = com.example.llamadroid.service.SdPlacementPolicy.acceleratorDeviceForSelection(selectedSdNativeBinary)
    // All editable form fields live in one plain holder (MQ-E4-001); see VideoGenFormState.
    val form = remember { VideoGenFormState(restoredDraft, acceleratorPlacement) }
    val videoBinaryRepository = remember { com.example.llamadroid.data.binary.BinaryRepository(context) }
    var videoBinaryCapabilities by remember { mutableStateOf<com.example.llamadroid.service.SdBinaryCapabilities?>(null) }
    var videoBinaryProbePending by remember { mutableStateOf(true) }
    var videoBinaryProbeUnavailable by remember { mutableStateOf(false) }
    var videoBinaryProbeRequest by remember { mutableIntStateOf(0) }
    LaunchedEffect(selectedSdNativeBinary, videoBinaryProbeRequest) {
        videoBinaryProbePending = true
        videoBinaryProbeUnavailable = false
        videoBinaryCapabilities = null
        val capabilities = withContext(Dispatchers.IO) {
            try {
                videoBinaryRepository.getSdBinary()
                    ?.takeIf { it.exists() && it.isFile }
                    ?.let {
                        com.example.llamadroid.service.probeSdBinaryCapabilities(
                            context,
                            it,
                            videoBinaryRepository
                        )
                    }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            }
        }
        videoBinaryCapabilities = capabilities
        videoBinaryProbeUnavailable = capabilities == null
        videoBinaryProbePending = false
    }
    val videoBinaryReady = !videoBinaryProbePending && !videoBinaryProbeUnavailable
    val db = remember { AppDatabase.getDatabase(context) }

    val videoGenModels by db.modelDao().getModelsByTypes(
        listOf(ModelType.SD_DIFFUSION, ModelType.SD_CHECKPOINT)
    )
        .collectAsState(initial = emptyList())
    val vaeModels by db.modelDao().getModelsByType(ModelType.SD_VAE)
        .collectAsState(initial = emptyList())
    val t5xxlModels by db.modelDao().getModelsByType(ModelType.SD_T5XXL)
        .collectAsState(initial = emptyList())
    val taeModels by db.modelDao().getModelsByType(ModelType.SD_TAE)
        .collectAsState(initial = emptyList())
    val llmModels by db.modelDao().getModelsByType(ModelType.LLM)
        .collectAsState(initial = emptyList())
    val llmVisionModels by db.modelDao().getModelsByTypes(listOf(ModelType.VISION_PROJECTOR, ModelType.MMPROJ))
        .collectAsState(initial = emptyList())
    val audioVaeModels by db.modelDao().getModelsByType(ModelType.SD_AUDIO_VAE)
        .collectAsState(initial = emptyList())
    val embeddingsConnectorModels by db.modelDao().getModelsByType(ModelType.SD_EMBEDDINGS_CONNECTORS)
        .collectAsState(initial = emptyList())
    val motionModuleModels by db.modelDao().getModelsByType(ModelType.SD_MOTION_MODULE)
        .collectAsState(initial = emptyList())
    val controlNetModels by db.modelDao().getModelsByType(ModelType.SD_CONTROLNET)
        .collectAsState(initial = emptyList())
    val clipVisionModels by db.modelDao().getModelsByType(ModelType.SD_CLIP_VISION)
        .collectAsState(initial = emptyList())
    val ipAdapterModels by db.modelDao().getModelsByType(ModelType.SD_IP_ADAPTER)
        .collectAsState(initial = emptyList())
    val loraModels by db.modelDao().getModelsByType(ModelType.SD_LORA)
        .collectAsState(initial = emptyList())
    val upscalerModels by db.modelDao().getModelsByType(ModelType.SD_UPSCALER)
        .collectAsState(initial = emptyList())

    val availableVideoModels = remember(videoGenModels) {
        videoGenModels.filter { it.isSdVideoMainModel() }
    }
    val mainTabStateHolder = rememberSaveableStateHolder()
    var mainTab by rememberSaveable(initialTab) {
        mutableIntStateOf(if (initialTab.equals("gallery", ignoreCase = true)) 1 else 0)
    }
    var galleryFilter by remember { mutableIntStateOf(0) }

    val selectedVideoModel = availableVideoModels.firstOrNull { it.path == form.selectedVideoModelPath }
    val installedVideoPool = remember(
        videoGenModels, vaeModels, taeModels, t5xxlModels, llmModels, llmVisionModels, audioVaeModels,
        embeddingsConnectorModels, motionModuleModels, upscalerModels, controlNetModels, clipVisionModels, loraModels
    ) {
        (videoGenModels + vaeModels + taeModels + t5xxlModels + llmModels + llmVisionModels + audioVaeModels +
            embeddingsConnectorModels + motionModuleModels + upscalerModels + controlNetModels +
            clipVisionModels + loraModels).distinctBy { it.path }
    }
    val videoComponentModels = remember(installedVideoPool, selectedVideoModel) {
        SdVideoComponentRole.entries.associateWith {
            sdVideoComponentCandidates(selectedVideoModel, installedVideoPool, it)
        }
    }
    val compatibleVideoLoraModels = remember(videoComponentModels) {
        videoComponentModels[SdVideoComponentRole.LORA].orEmpty().map { it.model }
    }
    val installedVideoSdModels = remember(
        videoGenModels, vaeModels, taeModels, t5xxlModels, llmModels, llmVisionModels,
        audioVaeModels, embeddingsConnectorModels, motionModuleModels, clipVisionModels
    ) {
        (videoGenModels + vaeModels + taeModels + t5xxlModels + llmModels + llmVisionModels +
            audioVaeModels + embeddingsConnectorModels + motionModuleModels + clipVisionModels)
            .distinctBy { it.path }
    }
    LaunchedEffect(acceleratorPlacement) {
        if (form.reuseBackendOverrides == null && acceleratorPlacement != null && form.diffusionPlacement != acceleratorPlacement) {
            form.diffusionPlacement = acceleratorPlacement
        }
    }

    var selectedGalleryVideo by remember { mutableStateOf<GeneratedVideoMetadata?>(null) }
    var showInfoDialog by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { settingsRepo.setVideoGenerationDraft(form.captureDraft()) }
    }

    // Persist edits while the screen remains open, while retaining the disposal write as a
    // final synchronous snapshot for navigation and process teardown.
    LaunchedEffect(settingsRepo) {
        snapshotFlow { form.captureDraft().toString() }
            .distinctUntilChanged()
            .collectLatest { draftJson ->
                delay(VIDEO_DRAFT_PERSIST_DEBOUNCE_MS)
                withContext(Dispatchers.IO) {
                    settingsRepo.setVideoGenerationDraft(org.json.JSONObject(draftJson))
                }
            }
    }

    val outputDir = remember {
        File(context.filesDir, "video_gen_output").apply { mkdirs() }
    }
    var galleryVideos by remember { mutableStateOf<List<GeneratedVideoMetadata>>(emptyList()) }

    val modeStateHolder = remember(form.selectedMode) { VideoGenerationStateHolder.getForModeIndex(form.selectedMode) }
    val generationState by modeStateHolder.state.collectAsState()
    val progress by modeStateHolder.progress.collectAsState()
    val status by modeStateHolder.status.collectAsState()
    val persistedPrompt by modeStateHolder.currentPrompt.collectAsState()

    val isBusy = generationState is VideoGenerationState.Generating ||
        generationState is VideoGenerationState.Converting ||
        generationState is VideoGenerationState.Copying
    GenerationKeepScreenAwakeEffect(enabled = keepScreenAwakeDuringGeneration && isBusy)

    fun reloadGallery() {
        val loaded = loadGeneratedVideoMetadata(outputDir)
        galleryVideos = loaded
        VideoGenerationStateHolder.txt2vid.setVideos(loaded.filter { it.modeEnum == VideoGenerationMode.TXT2VID })
        VideoGenerationStateHolder.img2vid.setVideos(loaded.filter { it.modeEnum == VideoGenerationMode.IMG2VID })
    }

    fun loadImageInput(uri: Uri) {
        scope.launch {
            var imported: ImportedVideoImage? = null
            try {
                imported = importVideoImage(context, uri)
                form.selectedImageUri = uri
                form.imageResolution = imported.width to imported.height
                form.selectedImagePath = imported.file.absolutePath
                form.videoRuntimeOptions = form.videoRuntimeOptions.copy(
                    videoInputs = form.videoRuntimeOptions.videoInputs.copy(initImagePath = imported.file.absolutePath)
                )
            } catch (cancelled: CancellationException) {
                imported?.file?.delete()
                throw cancelled
            } catch (_: Exception) {
                imported?.file?.delete()
                form.errorMessage = resources.getString(R.string.video_input_import_failed)
            }
        }
    }

    LaunchedEffect(Unit) {
        reloadGallery()
        val pendingFile = SharedFileHolder.consumeFor(SharedFileTarget.VIDEO_GENERATION)
        if (pendingFile != null && pendingFile.mimeType.startsWith("image/")) {
            form.selectedMode = 1
            mainTab = 0
            loadImageInput(pendingFile.uri)
        }
    }

    LaunchedEffect(form.selectedMode) {
        if (persistedPrompt.isNotBlank()) {
            form.prompt = persistedPrompt
        }
    }

    LaunchedEffect(form.prompt, form.selectedMode) {
        modeStateHolder.updatePrompt(form.prompt)
    }

    LaunchedEffect(generationState) {
        when (val state = generationState) {
            is VideoGenerationState.Complete -> {
                form.warningMessage = state.warningMessage
                form.errorMessage = null
                reloadGallery()
            }
            is VideoGenerationState.Error -> {
                form.errorMessage = state.message
                form.cpuRetryOffer = state.cpuRetry
            }
            else -> Unit
        }
    }

    // Legacy scalar drafts and the typed editor share one effective prerequisite view. The
    // typed paths win, while old saved fields keep existing drafts launchable after migration.
    val videoEditorOptions = form.videoRuntimeOptions.copy(
        workflow = form.videoRuntimeOptions.workflow ?: if (form.selectedMode == 1) {
            SdVideoWorkflow.IMAGE_TO_VIDEO
        } else {
            SdVideoWorkflow.TEXT_TO_VIDEO
        },
        videoComponents = form.videoRuntimeOptions.videoComponents.copy(
            diffusionModelPath = form.videoRuntimeOptions.videoComponents.diffusionModelPath
                ?: form.selectedVideoModelPath.takeIf {
                    form.videoRuntimeOptions.videoComponents.fullModelPath == null && selectedVideoModel?.type != ModelType.SD_CHECKPOINT
                },
            fullModelPath = form.videoRuntimeOptions.videoComponents.fullModelPath
                ?: form.selectedVideoModelPath.takeIf {
                    form.videoRuntimeOptions.videoComponents.diffusionModelPath == null && selectedVideoModel?.type == ModelType.SD_CHECKPOINT
                },
            vaePath = form.videoRuntimeOptions.videoComponents.vaePath ?: form.selectedVaePath.takeIf { form.useVae },
            t5xxlPath = form.videoRuntimeOptions.videoComponents.t5xxlPath ?: form.selectedT5xxlPath.takeIf { form.useT5xxl }
        ),
        videoInputs = form.videoRuntimeOptions.videoInputs.copy(
            initImagePath = form.videoRuntimeOptions.videoInputs.initImagePath ?: form.selectedImagePath
        )
    )
    val videoReadiness = videoGenerationReadiness(videoEditorOptions)
    val effectiveVideoInputPath = videoEditorOptions.videoInputs.initImagePath
    val videoPathReferences = remember(
        videoEditorOptions,
        form.selectedVideoModelPath,
        form.videoLoras,
        form.videoHighNoiseLoras
    ) {
        videoGenerationPathReferences(
            options = videoEditorOptions,
            selectedModelPath = form.selectedVideoModelPath,
            loras = form.videoLoras,
            highNoiseLoras = form.videoHighNoiseLoras
        )
    }
    val videoPathsAvailable by produceState<Boolean?>(
        initialValue = null,
        videoPathReferences,
        availableVideoModels
    ) {
        value = null
        value = withContext(Dispatchers.IO) {
            videoPathReferences.all(::videoPathReferenceAvailable)
        }
    }

    val videoTaeCheck by produceState<SdTaeCheck?>(null, videoEditorOptions, availableVideoModels) {
        value = null
        value = withContext(Dispatchers.IO) { videoTaePreflight(videoEditorOptions) }
    }

    val generateVideo = generation@ fun(addToQueue: Boolean) {
        val mode = if (form.selectedMode == 1) VideoGenerationMode.IMG2VID else VideoGenerationMode.TXT2VID
        val frames = form.videoFramesText.toIntOrNull()
        val fps = form.fpsText.toIntOrNull()
        val width = form.widthText.toIntOrNull()
        val height = form.heightText.toIntOrNull()
        val steps = form.stepsText.toIntOrNull()
        val cfgScale = form.cfgScaleText.toFloatOrNull()
        val threads = form.threadsText.toIntOrNull()
        val flowShift = if (form.flowShiftEnabled) form.flowShiftText.toFloatOrNull() else null

        val loraError = runCatching { validateSdLoras(videoLorasForValidation(form.videoLoras, form.videoHighNoiseLoras)) }.exceptionOrNull()
        if (loraError != null) {
            form.errorMessage = loraError.message ?: resources.getString(R.string.sd_workflow_gate_missing)
            return@generation
        }

        when {
            form.selectedVideoModelPath == null -> {
                form.errorMessage = resources.getString(R.string.video_gen_error_model_required)
                return
            }
            form.prompt.isBlank() -> {
                form.errorMessage = resources.getString(R.string.video_gen_error_prompt_required)
                return
            }
            !videoReadiness.isSatisfied -> {
                form.errorMessage = when {
                    videoReadiness.unsupportedWorkflow -> resources.getString(
                        R.string.video_controls_profile_unsupported_workflow
                    )
                    videoReadiness.missingComponents.isNotEmpty() -> resources.getString(
                        R.string.video_controls_profile_missing_components,
                        videoReadiness.missingComponents.map { videoComponentLabel(resources, it) }.joinToString()
                    )
                    else -> resources.getString(
                        R.string.video_controls_profile_missing_inputs,
                        videoReadiness.missingInputs.map { videoInputLabel(resources, it) }.joinToString()
                    )
                }
                return
            }
            videoPathsAvailable != true -> {
                form.errorMessage = resources.getString(R.string.video_controls_unavailable_values_hint)
                return
            }
            videoTaeErrorMessage(resources, videoTaeCheck) != null -> {
                form.errorMessage = videoTaeErrorMessage(resources, videoTaeCheck)
                return
            }
            mode == VideoGenerationMode.IMG2VID && effectiveVideoInputPath == null -> {
                form.errorMessage = resources.getString(R.string.video_gen_error_input_image_required)
                return
            }
            form.useVae && form.selectedVaePath == null && form.videoRuntimeOptions.videoComponents.vaePath == null -> {
                form.errorMessage = resources.getString(R.string.video_gen_error_vae_required)
                return
            }
            form.useT5xxl && form.selectedT5xxlPath == null && form.videoRuntimeOptions.videoComponents.t5xxlPath == null -> {
                form.errorMessage = resources.getString(R.string.video_gen_error_t5xxl_required)
                return
            }
            frames == null || frames < 2 -> {
                form.errorMessage = resources.getString(R.string.video_output_requires_two_frames)
                return
            }
            fps == null || fps <= 0 -> {
                form.errorMessage = resources.getString(R.string.video_gen_error_invalid_number, stringResourceSafe(context, R.string.video_gen_fps_label))
                return
            }
            width == null || width <= 0 -> {
                form.errorMessage = resources.getString(R.string.video_gen_error_invalid_number, stringResourceSafe(context, R.string.video_gen_width_label))
                return
            }
            height == null || height <= 0 -> {
                form.errorMessage = resources.getString(R.string.video_gen_error_invalid_number, stringResourceSafe(context, R.string.video_gen_height_label))
                return
            }
            steps == null || steps <= 0 -> {
                form.errorMessage = resources.getString(R.string.video_gen_error_invalid_number, stringResourceSafe(context, R.string.video_gen_steps_label))
                return
            }
            cfgScale == null || !cfgScale.isFinite() || cfgScale <= 0f -> {
                form.errorMessage = resources.getString(R.string.video_gen_error_invalid_number, stringResourceSafe(context, R.string.video_gen_cfg_scale_label))
                return
            }
            threads == null -> {
                form.errorMessage = resources.getString(R.string.video_gen_error_invalid_number, stringResourceSafe(context, R.string.video_gen_threads_label))
                return
            }
            form.flowShiftEnabled && (flowShift == null || !flowShift.isFinite()) -> {
                form.errorMessage = resources.getString(R.string.video_gen_error_invalid_number, stringResourceSafe(context, R.string.video_gen_flow_shift_label))
                return
            }
        }

        val selectedVideoFamily = selectedVideoModel?.resolvedSdVideoFamily()?.first
        if (selectedVideoFamily != null) {
            val incompatibleLoras = (form.videoLoras + form.videoHighNoiseLoras).filter { spec ->
                spec.enabled && compatibleVideoLoraModels.none { model -> model.path == spec.path }
            }
            if (incompatibleLoras.isNotEmpty()) {
                form.errorMessage = resources.getString(
                    R.string.video_controls_lora_missing_or_incompatible,
                    incompatibleLoras.joinToString { it.path.substringAfterLast('/').ifBlank { it.path } }
                )
                return@generation
            }
        }

        form.errorMessage = null
        form.warningMessage = null

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val baseName = "video_$timestamp"
        val modeDir = File(outputDir, mode.folderName).apply { mkdirs() }

        val effectiveVideoOptions = videoEditorOptions

        val config = VideoGenerationConfig(
            mode = mode,
            prompt = form.prompt,
            negativePrompt = form.negativePrompt,
            diffusionModelPath = form.selectedVideoModelPath ?: "",
            outputAviPath = File(modeDir, "$baseName.avi").absolutePath,
            outputMp4Path = File(modeDir, "$baseName.mp4").absolutePath,
            metadataPath = File(modeDir, "$baseName.json").absolutePath,
            initImagePath = if (mode == VideoGenerationMode.IMG2VID) effectiveVideoInputPath else null,
            useVae = form.useVae,
            vaePath = if (form.useVae) form.selectedVaePath else null,
            useT5xxl = form.useT5xxl,
            t5xxlPath = if (form.useT5xxl) form.selectedT5xxlPath else null,
            videoFrames = frames ?: 8,
            fps = fps ?: 5,
            width = width ?: 480,
            height = height ?: 832,
            steps = steps ?: 18,
            cfgScale = cfgScale ?: 6.0f,
            flowShift = flowShift,
            samplingMethod = form.selectedSampler,
            scheduler = form.selectedScheduler,
            cacheMode = form.cacheMode,
            cacheOption = form.cacheOption,
            scmMask = form.scmMask,
            scmPolicy = form.scmPolicy,
            vaeTiling = form.vaeTiling,
            vaeTileSize = form.vaeTileSize,
            diffusionFa = form.diffusionFa,
            diffusionConvDirect = form.diffusionConvDirect,
            vaeConvDirect = form.vaeConvDirect,
            mmap = form.mmap,
            threads = threads ?: -1,
            loras = form.videoLoras,
            highNoiseLoras = form.videoHighNoiseLoras,
            loraApplyMode = form.videoLoraApplyMode,
            sdParamsBackendSpec = form.reuseBackendOverrides?.optString("reuseSdParamsBackendSpec") ?: selectedVideoModel?.sdParamsBackendSpec ?: "auto",
            sdParamsBackendMode = form.reuseBackendOverrides?.optString("reuseSdParamsBackendMode") ?: selectedVideoModel?.sdParamsBackendMode ?: "auto",
            sdRuntimeBackendMode = form.reuseBackendOverrides?.optString("reuseSdRuntimeBackendMode") ?: acceleratorPlacement?.let {
                com.example.llamadroid.service.SdPlacementPolicy.runtimeBackendArg(it, form.textEncoderPlacement, form.diffusionPlacement, form.vaePlacement, form.vaePlacementExplicit)
            } ?: selectedVideoModel?.sdRuntimeBackendMode ?: "auto",
            maxVramCpuGiB = form.reuseBackendOverrides?.optString("reuseMaxVramCpuGiB") ?: if (sdMaxCpuRamEnabled) sdMaxCpuRamGiB else "",
            customFlags = form.manualCommandFlags,
            videoFamily = effectiveVideoOptions.videoFamily,
            videoVariant = effectiveVideoOptions.videoVariant,
            workflow = effectiveVideoOptions.workflow,
            videoComponents = effectiveVideoOptions.videoComponents,
            videoInputs = effectiveVideoOptions.videoInputs,
            useTae = effectiveVideoOptions.useTae,
            seed = effectiveVideoOptions.seed,
            highNoiseSteps = effectiveVideoOptions.highNoiseSteps,
            highNoiseCfgScale = effectiveVideoOptions.highNoiseCfgScale,
            highNoiseSamplingMethod = effectiveVideoOptions.highNoiseSamplingMethod,
            controlStrength = effectiveVideoOptions.controlStrength,
            vaeTileOverlap = effectiveVideoOptions.vaeTileOverlap,
            vaeRelativeTileSize = effectiveVideoOptions.vaeRelativeTileSize,
            hires = effectiveVideoOptions.hires,
            outputFormat = effectiveVideoOptions.outputFormat,
            nativeOutputFormat = effectiveVideoOptions.nativeOutputFormat,
            nativeOutputPath = File(modeDir, "$baseName.${effectiveVideoOptions.nativeOutputFormat.extension}").absolutePath,
            audioCodec = effectiveVideoOptions.audioCodec,
            conversionRecoveryEnabled = effectiveVideoOptions.conversionRecoveryEnabled,
            imgCfgScale = effectiveVideoOptions.imgCfgScale,
            guidance = effectiveVideoOptions.guidance,
            slgScale = effectiveVideoOptions.slgScale,
            skipLayerStart = effectiveVideoOptions.skipLayerStart,
            skipLayerEnd = effectiveVideoOptions.skipLayerEnd,
            skipLayers = effectiveVideoOptions.skipLayers,
            eta = effectiveVideoOptions.eta,
            strength = effectiveVideoOptions.strength,
            highNoiseImgCfgScale = effectiveVideoOptions.highNoiseImgCfgScale,
            highNoiseGuidance = effectiveVideoOptions.highNoiseGuidance,
            highNoiseSlgScale = effectiveVideoOptions.highNoiseSlgScale,
            highNoiseSkipLayerStart = effectiveVideoOptions.highNoiseSkipLayerStart,
            highNoiseSkipLayerEnd = effectiveVideoOptions.highNoiseSkipLayerEnd,
            highNoiseSkipLayers = effectiveVideoOptions.highNoiseSkipLayers,
            highNoiseEta = effectiveVideoOptions.highNoiseEta,
            moeBoundary = effectiveVideoOptions.moeBoundary,
            vaceStrength = effectiveVideoOptions.vaceStrength,
            ipAdapterStrength = effectiveVideoOptions.ipAdapterStrength,
            vaeFormat = effectiveVideoOptions.vaeFormat,
            sigmas = effectiveVideoOptions.sigmas,
            refImageArgs = effectiveVideoOptions.refImageArgs,
            extraSampleArgs = effectiveVideoOptions.extraSampleArgs,
            extraTilingArgs = effectiveVideoOptions.extraTilingArgs,
            increaseRefIndex = effectiveVideoOptions.increaseRefIndex,
            disableAutoResizeRefImage = effectiveVideoOptions.disableAutoResizeRefImage,
            circular = effectiveVideoOptions.circular,
            circularX = effectiveVideoOptions.circularX,
            circularY = effectiveVideoOptions.circularY,
            temporalTiling = effectiveVideoOptions.temporalTiling,
            promptFormat = effectiveVideoOptions.promptFormat,
            lingBotPromptJson = effectiveVideoOptions.lingBotPromptJson
        )

        if (addToQueue) {
            scope.launch {
                runCatching { queueRepository.add(GenerationQueueSnapshot.video(context, config)) }
                    .onSuccess {
                        android.widget.Toast.makeText(context, R.string.generation_queue_added,
                            android.widget.Toast.LENGTH_SHORT).show()
                    }
                    .onFailure { error ->
                        form.errorMessage = error.message ?: resources.getString(R.string.generation_queue_add_failed)
                    }
            }
        } else batteryGateState.runAfterCheck {
            context.startForegroundService(VideoGenerationService.createStartIntent(context, config))
        }
    }

    val cancelVideo: () -> Unit = {
        val mode = if (form.selectedMode == 1) VideoGenerationMode.IMG2VID else VideoGenerationMode.TXT2VID
        context.startService(VideoGenerationService.createCancelIntent(context, mode))
        form.warningMessage = null
    }

    BatteryOptimizationWarningDialog(state = batteryGateState)


    fun applyVideoReuse(payload: VideoReusePayload, verifiedSources: Map<String, String> = emptyMap()) {
        val draft = VideoReuseDraftAdapter.toLocalDraftJson(payload, verifiedSources = verifiedSources)
        fun text(key: String): String = draft.optString(key).takeUnless { it == "null" }.orEmpty()
        fun path(key: String): String? = text(key).takeIf(String::isNotBlank)
        val nextMode = draft.optInt("mode", 0)
        VideoGenerationStateHolder.getForModeIndex(nextMode).updatePrompt(text("prompt"))
        form.selectedMode = nextMode
        form.prompt = text("prompt")
        form.negativePrompt = text("negativePrompt")
        form.selectedVideoModelPath = path("model")
        form.useVae = draft.optBoolean("useVae")
        form.selectedVaePath = path("vae")
        form.useT5xxl = draft.optBoolean("useT5")
        form.selectedT5xxlPath = path("t5")
        form.selectedImageUri = null
        form.selectedImagePath = path("input")
        form.imageResolution = null
        form.videoFramesText = text("frames")
        form.fpsText = text("fps")
        form.widthText = text("width")
        form.heightText = text("height")
        form.stepsText = text("steps")
        form.cfgScaleText = text("cfg")
        form.threadsText = text("threads")
        form.selectedSampler = SamplingMethod.entries.firstOrNull { it.name == text("sampler") } ?: SamplingMethod.EULER
        form.selectedScheduler = SdScheduler.fromCliName(text("scheduler"))
        form.flowShiftEnabled = draft.optBoolean("flowShiftEnabled")
        form.flowShiftText = text("flowShift")
        form.vaeTileSize = text("vaeTileSize")
        form.vaeTiling = draft.optBoolean("vaeTiling")
        form.diffusionFa = draft.optBoolean("diffusionFa")
        form.diffusionConvDirect = draft.optBoolean("diffConv")
        form.vaeConvDirect = draft.optBoolean("vaeConv")
        form.mmap = draft.optBoolean("mmap")
        form.cacheMode = SdCacheMode.fromStoredValue(path("cacheMode"))
        form.cacheOption = text("cacheOption")
        form.scmMask = text("scmMask")
        form.scmPolicy = SdCacheScmPolicy.fromStoredValue(path("scmPolicy"))
        form.manualCommandFlags = text("flags")
        form.videoLoras = draft.optJSONArray("loras")?.toSdLoraSpecs().orEmpty()
        form.videoHighNoiseLoras = draft.optJSONArray("highNoiseLoras")?.toSdLoraSpecs().orEmpty()
        form.videoLoraApplyMode = SdLoraApplyMode.fromStoredValue(path("loraApplyMode"))
        form.videoRuntimeOptions = parseVideoRuntimeOptions(text("videoAdvancedJson")) ?: VideoRuntimeOptions()
        form.textEncoderPlacement = text("tePlacement")
        form.diffusionPlacement = text("diffusionPlacement")
        form.vaePlacementExplicit = draft.optBoolean("vaePlacementExplicit", false)
        form.vaePlacement = com.example.llamadroid.service.SdPlacementPolicy.restoredVaePlacement(text("vaePlacement"), form.vaePlacementExplicit, acceleratorPlacement)
        form.reuseBackendOverrides = draft
        mainTab = 0
        form.errorMessage = null
        form.warningMessage = resources.getString(R.string.video_detail_reuse_warning)
        settingsRepo.setVideoGenerationDraft(form.captureDraft())
    }

    LaunchedEffect(Unit) {
        try {
            val handoff = withContext(Dispatchers.IO) { VideoReuseHandoffStore.peek(context) }
            if (handoff?.target == VideoReuseTarget.LOCAL && externalVideoInputPending) {
                // A new share is a newer explicit intent than an undelivered gallery selection.
                withContext(Dispatchers.IO) { VideoReuseHandoffStore.complete(context, handoff) }
            } else if (handoff?.target == VideoReuseTarget.LOCAL) {
                val result = withContext(Dispatchers.IO) { VideoReuseHandoffStore.readPayload(context, handoff) }
                result?.payload?.let { payload ->
                    applyVideoReuse(payload, resolveVideoReuseSources(context, payload))
                    withContext(Dispatchers.IO) { VideoReuseHandoffStore.complete(context, handoff) }
                } ?: run { form.errorMessage = resources.getString(R.string.video_detail_reuse_failed) }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            form.errorMessage = resources.getString(R.string.video_detail_reuse_failed)
        }
    }

    val filteredGalleryVideos = remember(galleryVideos, galleryFilter) {
        when (galleryFilter) {
            1 -> galleryVideos.filter { it.modeEnum == VideoGenerationMode.TXT2VID }
            2 -> galleryVideos.filter { it.modeEnum == VideoGenerationMode.IMG2VID }
            else -> galleryVideos
        }
    }

    AppScreenScaffold(
        title = stringResource(R.string.video_gen_title),
        onBack = { navController.popBackStack() },
        actions = {
            GenerationQueueHeaderAction(navController, pendingCount = queuePendingCount)
            GenerationSettingsHeaderAction(navController)
            IconButton(onClick = { showInfoDialog = true }) {
                Icon(Icons.Default.Info, contentDescription = stringResource(R.string.gen_help_open))
            }
        }
    ) { _ ->
    Column(modifier = Modifier.fillMaxSize()) {

        AppScrollableTabRow(
            selectedTabIndex = mainTab,
            modifier = Modifier.padding(horizontal = 20.dp),
            edgePadding = 12.dp
        ) {
            listOf(
                stringResource(R.string.video_gen_tab_generate),
                stringResource(R.string.video_gen_tab_gallery)
            ).forEachIndexed { index, label ->
                Tab(
                    selected = mainTab == index,
                    modifier = Modifier.walkthroughTarget(
                        if (index == 0) "video.create_tab" else "video.gallery_tab"
                    ),
                    onClick = {
                        mainTab = index
                        if (index == 0) {
                            walkthroughTargets?.recordEvent("video.create_tab")
                        } else {
                            walkthroughTargets?.recordEvent("video.gallery_tab")
                            walkthroughTargets?.recordEvent("video.gallery")
                        }
                    },
                    text = { Text(label) }
                )
            }
        }

        mainTabStateHolder.SaveableStateProvider(mainTab) {
            if (mainTab == 0) {
                VideoGenCreateTab(
                    form = form,
                    env = VideoGenCreateTabEnv(
                        videoEditorOptions = videoEditorOptions,
                        installedVideoSdModels = installedVideoSdModels,
                        availableVideoModels = availableVideoModels,
                        ipAdapterModels = ipAdapterModels,
                        videoComponentModels = videoComponentModels,
                        compatibleVideoLoraModels = compatibleVideoLoraModels,
                        selectedVideoModel = selectedVideoModel,
                        acceleratorPlacement = acceleratorPlacement,
                        sdMaxCpuRamEnabled = sdMaxCpuRamEnabled,
                        sdMaxCpuRamGiB = sdMaxCpuRamGiB,
                        videoBinaryCapabilities = videoBinaryCapabilities,
                        videoBinaryProbePending = videoBinaryProbePending,
                        videoBinaryProbeUnavailable = videoBinaryProbeUnavailable,
                        isBusy = isBusy,
                        isComplete = generationState is VideoGenerationState.Complete,
                        status = status,
                        progress = progress
                    ),
                    navController = navController,
                    db = db,
                    settingsRepo = settingsRepo,
                    onRetryBinaryProbe = { videoBinaryProbeRequest++ },
                    modifier = Modifier.weight(1f)
                )
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                ) {
                    val filters = listOf(
                        stringResource(R.string.video_gen_gallery_all),
                        stringResource(R.string.video_gen_mode_txt2vid),
                        stringResource(R.string.video_gen_mode_img2vid)
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(filters.size) { index ->
                            FilterChip(selected = galleryFilter == index,
                                onClick = { galleryFilter = index },
                                label = { Text(filters[index], maxLines = 1) },
                                modifier = Modifier.heightIn(min = 48.dp))
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    if (filteredGalleryVideos.isEmpty()) {
                        AppStatePanel(
                            kind = AppStateKind.Empty,
                            title = stringResource(R.string.soft_studio_empty_title),
                            message = if (galleryFilter == 0) {
                                stringResource(R.string.video_gen_gallery_empty)
                            } else {
                                stringResource(R.string.video_gen_gallery_empty_filter, filters[galleryFilter])
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize().walkthroughTarget("video.gallery")
                        ) {
                            items(filteredGalleryVideos, key = { it.preferredArtifactPath }) { video ->
                                VideoGalleryCard(
                                    metadata = video,
                                    onClick = { selectedGalleryVideo = video }
                                )
                            }
                        }
                    }
                }
            }
        }
        if (mainTab == 0 || isBusy) {
            AppTaskActionFooter(
                modifier = Modifier
                    .fillMaxWidth()
            ) {
                if (isBusy) {
                    Text(
                        text = status.ifBlank { stringResource(R.string.video_gen_status_starting) },
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = cancelVideo,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.soft_studio_cancel))
                    }
                    OutlinedButton(
                        onClick = { generateVideo(true) },
                        enabled = form.selectedVideoModelPath != null && form.prompt.isNotBlank() &&
                            videoReadiness.isSatisfied && videoPathsAvailable == true && videoBinaryReady &&
                            (form.selectedMode == 0 || effectiveVideoInputPath != null),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text(stringResource(R.string.generation_queue_add)) }
                } else {
                    val readyToGenerate = form.selectedVideoModelPath != null && form.prompt.isNotBlank() &&
                        videoReadiness.isSatisfied && videoPathsAvailable == true && videoBinaryReady &&
                        (form.selectedMode == 0 || effectiveVideoInputPath != null)
                    GenerationStartAndQueueButtons(
                        startLabel = stringResource(
                            videoGenStartLabelRes(form.selectedMode, form.videoRuntimeOptions.workflow)),
                        startEnabled = readyToGenerate && !queueRunning,
                        addEnabled = readyToGenerate,
                        onStart = { generateVideo(false) },
                        onAdd = { generateVideo(true) },
                        modifier = Modifier.walkthroughTarget("video.generate")
                    )
                }
            }
        }
    }
    }

    selectedGalleryVideo?.let { metadata ->
        VideoGalleryDetail(metadata, navController,
            onDismiss = { selectedGalleryVideo = null },
            onDeleted = { reloadGallery() },
            onReuseLocal = { payload, sources ->
                applyVideoReuse(payload, sources)
                scope.launch(Dispatchers.IO) { VideoReuseHandoffStore.peek(context)?.let { handoff ->
                    if (handoff.target == VideoReuseTarget.LOCAL && handoff.metadataPath == metadata.metadataPath) VideoReuseHandoffStore.complete(context, handoff)
                } }
            },
            localDraftEdited = VideoReuseDraftAdapter.hasMeaningfulLocalDraft(form.captureDraft()))
    }

    if (showInfoDialog) {
        GenerationOptionsInfoDialog(
            title = stringResource(R.string.video_gen_help_title),
            sections = buildVideoGenerationHelpSections(selectedMode = form.selectedMode),
            onDismiss = { showInfoDialog = false }
        )
    }
}