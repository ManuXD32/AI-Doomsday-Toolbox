package com.example.llamadroid.ui.ai

import android.content.Intent
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import com.example.llamadroid.ui.walkthrough.WalkthroughAlertDialog as AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.ui.walkthrough.WalkthroughDialog as Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.example.llamadroid.R
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.data.db.ModelType
import com.example.llamadroid.data.db.ONNX_CAPABILITY_IMG2IMG
import com.example.llamadroid.data.db.onnxCapabilityTokens
import com.example.llamadroid.onnx.OnnxGeneratedImageMetadata
import com.example.llamadroid.onnx.OnnxBackendOverride
import com.example.llamadroid.onnx.OnnxExecutionMode
import com.example.llamadroid.onnx.OnnxGraphOptimizationLevel
import com.example.llamadroid.onnx.OnnxImageGenConfig
import com.example.llamadroid.onnx.OnnxImageGenMode
import com.example.llamadroid.onnx.OnnxImageGenPrefs
import com.example.llamadroid.onnx.OnnxNnapiDevices
import com.example.llamadroid.onnx.OnnxRamProfile
import com.example.llamadroid.onnx.OnnxRuntimeBackend
import com.example.llamadroid.onnx.qnn.QnnGenerationRequest
import com.example.llamadroid.onnx.qnn.toOnnxConfig
import com.example.llamadroid.onnx.qnn.QnnDeviceArch
import com.example.llamadroid.onnx.qnn.qnnModelNameRes
import com.example.llamadroid.onnx.OnnxRuntimeOptions
import com.example.llamadroid.onnx.ONNX_IMAGE_GEN_DEFAULT_STRENGTH
import com.example.llamadroid.onnx.ONNX_IMG2IMG_CANVAS_SIZE
import com.example.llamadroid.onnx.OnnxStorage
import com.example.llamadroid.onnx.computeOnnxImg2ImgEffectiveSteps
import com.example.llamadroid.onnx.detectOnnxRuntimeFeatureSupport
import com.example.llamadroid.onnx.qnn.QnnCpuRetry
import com.example.llamadroid.onnx.shouldOfferXnnpackSwitch
import com.example.llamadroid.onnx.estimateOnnxRamProfile
import com.example.llamadroid.onnx.isOnnxTxt2ImgBundle
import com.example.llamadroid.onnx.normalizeOnnxCanvasSize
import com.example.llamadroid.onnx.resolveOnnxCatalogEntry
import com.example.llamadroid.onnx.toDisplayLines
import com.example.llamadroid.service.AiServerArtifactTypes
import com.example.llamadroid.prompt.rewrite.PromptRewriteTarget
import com.example.llamadroid.service.OnnxImageGenerationService
import com.example.llamadroid.ui.ai.promptrewrite.PromptRewriteRow
import com.example.llamadroid.ui.ai.promptrewrite.onnxRewriteContext
import com.example.llamadroid.service.OnnxImageGenerationState
import com.example.llamadroid.service.OnnxImageGenerationStateStore
import com.example.llamadroid.ui.navigation.Screen
import com.example.llamadroid.ui.components.AppScrollableTabRow
import com.example.llamadroid.ui.walkthrough.LocalWalkthroughTargets
import com.example.llamadroid.ui.walkthrough.WalkthroughScrollOwner
import com.example.llamadroid.ui.walkthrough.walkthroughTarget
import com.example.llamadroid.ui.components.AppStateKind
import com.example.llamadroid.ui.components.AppStatePanel
import com.example.llamadroid.ui.components.AppTaskActionFooter
import com.example.llamadroid.util.FormatUtils
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OnnxImageGenScreen(navController: NavController) {
    val context = LocalContext.current
    val walkthroughTargets = LocalWalkthroughTargets.current
    val resources = LocalResources.current
    val startupGuard = rememberAiJobStartupGuard()
    val db = remember { AppDatabase.getDatabase(context) }
    val settingsRepo = remember { SettingsRepository(context) }
    val keepScreenAwakeDuringGeneration by settingsRepo.keepScreenAwakeDuringGeneration.collectAsState()
    val installedModels by db.modelDao().getModelsByType(ModelType.ONNX_IMAGE_GEN).collectAsState(initial = emptyList())
    val serverImagePaths by db.aiServerDao()
        .observeServerArtifactPathsByType(AiServerArtifactTypes.IMAGE)
        .collectAsState(initial = emptyList())
    val serverImagePathSet = remember(serverImagePaths) { serverImagePaths.toSet() }
    val onnxModels = remember(installedModels) { installedModels.filter { it.isOnnxTxt2ImgBundle() } }
    val holder = remember { OnnxImageGenerationStateStore.txt2img }
    val qnnSupported = remember { QnnDeviceArch.runnerSupported() }
    val qnnSelection = rememberQnnSelection(installedModels)
    val qnnModel = qnnSelection.selected
    var useNpu by rememberSaveable { mutableStateOf(false) }
    val npuActive = qnnSupported && useNpu
    val qnnCpuModel by produceState<com.example.llamadroid.data.db.ModelEntity?>(null, onnxModels) {
        value = withContext(Dispatchers.IO) { QnnCpuRetry.firstCpuModel(onnxModels) }
    }
    val rawGenerationState by holder.state.collectAsState()
    val easyOriginState by holder.easyOrigin.collectAsState()
    // Easy-mode runs share this holder; the advanced screen must not show them.
    val generationState = if (easyOriginState) OnnxImageGenerationState.Idle else rawGenerationState
    val generatedImages by holder.generatedImages.collectAsState()
    val scope = rememberCoroutineScope()

    var mainTab by rememberSaveable { mutableStateOf(0) }
    var selectedModeIndex by rememberSaveable { mutableStateOf(0) }
    var selectedModelId by rememberSaveable { mutableStateOf("") }
    var prompt by rememberSaveable { mutableStateOf("") }
    var negativePrompt by rememberSaveable { mutableStateOf("") }
    var widthText by rememberSaveable { mutableStateOf("512") }
    var heightText by rememberSaveable { mutableStateOf("512") }
    var stepsText by rememberSaveable { mutableStateOf("20") }
    var cfgScaleText by rememberSaveable { mutableStateOf("7.5") }
    var seedText by rememberSaveable { mutableStateOf("") }
    var initImagePath by rememberSaveable { mutableStateOf<String?>(null) }
    var initImageName by rememberSaveable { mutableStateOf("") }
    var strength by rememberSaveable { mutableStateOf(ONNX_IMAGE_GEN_DEFAULT_STRENGTH) }
    var backend by rememberSaveable { mutableStateOf(OnnxImageGenPrefs.backend(context)) }
    var qnnPendingAction by remember { mutableStateOf(0) } // 1 = open model manager, 2 = start run
    val qnnForm = rememberQnnFormState()
    var showAdvancedEssentials by rememberSaveable { mutableStateOf(false) }
    var showExpertPanel by rememberSaveable { mutableStateOf(false) }
    var runtimeThreadCountText by rememberSaveable { mutableStateOf("") }
    var graphOptimizationLevel by rememberSaveable { mutableStateOf(OnnxGraphOptimizationLevel.ALL) }
    var unetBackendOverride by rememberSaveable { mutableStateOf(OnnxBackendOverride.DEFAULT) }
    var vaeDecoderBackendOverride by rememberSaveable { mutableStateOf(OnnxBackendOverride.DEFAULT) }
    var vaeEncoderBackendOverride by rememberSaveable { mutableStateOf(OnnxBackendOverride.DEFAULT) }
    var intraOpThreadsText by rememberSaveable { mutableStateOf("") }
    var interOpThreadsText by rememberSaveable { mutableStateOf("") }
    var executionMode by rememberSaveable { mutableStateOf(OnnxExecutionMode.SEQUENTIAL) }
    var memoryPatternOptimization by rememberSaveable { mutableStateOf(true) }
    var cpuArenaAllocator by rememberSaveable { mutableStateOf(true) }
    var nnapiCpuDisabled by rememberSaveable { mutableStateOf(true) }
    var nnapiUseFp16 by rememberSaveable { mutableStateOf(false) }
    var xnnpackEnabled by rememberSaveable { mutableStateOf(OnnxImageGenPrefs.xnnpackEnabled(context)) }
    var diskImages by remember { mutableStateOf<List<File>>(emptyList()) }
    var showModelMenu by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var fullscreenImage by remember { mutableStateOf<File?>(null) }
    var pendingDeleteImage by remember { mutableStateOf<File?>(null) }
    var galleryFilterIndex by rememberSaveable { mutableStateOf(0) }
    var gallerySourceFilterIndex by rememberSaveable { mutableStateOf(0) }

    val metadataCache = remember { mutableStateMapOf<String, OnnxGeneratedImageMetadata?>() }
    val selectedMode = OnnxImageGenMode.entries[selectedModeIndex.coerceIn(0, OnnxImageGenMode.entries.lastIndex)]
    val selectedModel = onnxModels.firstOrNull { it.filename == selectedModelId } ?: onnxModels.firstOrNull()
    val selectedCatalogEntry = selectedModel?.let(::resolveOnnxCatalogEntry)
    val selectedModelSupportsImg2Img = selectedModel?.onnxCapabilityTokens()?.contains(ONNX_CAPABILITY_IMG2IMG) == true
    val selectedModelDisplayName = remember(selectedModel, selectedCatalogEntry) {
        selectedCatalogEntry?.title ?: selectedModel?.filename
    }
    val selectedModelDisplayLabel = remember(selectedCatalogEntry, selectedModelDisplayName, context) {
        selectedCatalogEntry?.let { entry ->
            "${entry.title} · ${onnxProviderLabel(entry.provider, context)}"
        } ?: selectedModelDisplayName
    }
    val runtimeFeatureSupport = remember { detectOnnxRuntimeFeatureSupport() }
    val galleryImages = remember(generatedImages, diskImages) {
        (generatedImages + diskImages)
            .distinctBy { it.absolutePath }
            .sortedByDescending { it.lastModified() }
    }
    val filteredGalleryImages = remember(
        galleryImages,
        metadataCache,
        galleryFilterIndex,
        gallerySourceFilterIndex,
        serverImagePathSet
    ) {
        val modeFiltered = galleryImages.filter { imageFile ->
            val mode = metadataCache[imageFile.absolutePath]?.mode?.let(OnnxImageGenMode::fromMetadataValue)
                ?: OnnxImageGenMode.TXT2IMG
            when (galleryFilterIndex) {
                1 -> mode == OnnxImageGenMode.TXT2IMG
                2 -> mode == OnnxImageGenMode.IMG2IMG
                else -> true
            }
        }
        when (gallerySourceFilterIndex) {
            1 -> modeFiltered.filterNot { it.absolutePath in serverImagePathSet }
            2 -> modeFiltered.filter { it.absolutePath in serverImagePathSet }
            else -> modeFiltered
        }
    }
    val isBusy = generationState is OnnxImageGenerationState.Preparing ||
        generationState is OnnxImageGenerationState.Generating
    val backendLabel = when (backend) {
        OnnxRuntimeBackend.CPU -> resources.getString(R.string.onnx_image_gen_backend_cpu)
        OnnxRuntimeBackend.NNAPI -> resources.getString(R.string.onnx_image_gen_backend_nnapi)
    }
    val normalizedCanvas = remember(selectedMode, widthText, heightText) {
        if (selectedMode == OnnxImageGenMode.IMG2IMG) {
            normalizeOnnxCanvasSize(ONNX_IMG2IMG_CANVAS_SIZE, ONNX_IMG2IMG_CANVAS_SIZE)
        } else {
            val width = widthText.toIntOrNull()
            val height = heightText.toIntOrNull()
            if (width != null && height != null && width >= 1 && height >= 1) {
                normalizeOnnxCanvasSize(width, height)
            } else {
                null
            }
        }
    }
    val ramProfile = normalizedCanvas?.let {
        estimateOnnxRamProfile(it.normalizedWidth, it.normalizedHeight)
    }
    val effectiveImg2ImgSteps = remember(selectedMode, stepsText, strength) {
        val steps = stepsText.toIntOrNull()
        if (selectedMode == OnnxImageGenMode.IMG2IMG && steps != null && steps > 0) {
            computeOnnxImg2ImgEffectiveSteps(steps, strength)
        } else {
            null
        }
    }

    GenerationKeepScreenAwakeEffect(enabled = keepScreenAwakeDuringGeneration && isBusy)

    val initImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { imageUri ->
        imageUri ?: return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                imageUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        scope.launch {
            val previousPath = initImagePath
            val result = runCatching {
                copyOnnxInitImageToCache(context, imageUri)
            }
            result.onSuccess { imported ->
                deleteManagedOnnxInitImage(previousPath)
                initImagePath = imported.absolutePath
                initImageName = imported.name
            }.onFailure { error ->
                Toast.makeText(
                    context,
                    resources.getString(
                        R.string.onnx_image_gen_init_image_import_failed,
                        error.message ?: resources.getString(R.string.error_generic)
                    ),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    suspend fun refreshGallery() {
        val (files, metadata) = withContext(Dispatchers.IO) {
            val outputDir = OnnxStorage.txt2ImgOutputDir(context).apply { mkdirs() }
            val listed = outputDir.listFiles()
                ?.filter { it.isFile && it.extension.lowercase(Locale.US) in setOf("png", "jpg", "jpeg") }
                ?.sortedByDescending { it.lastModified() }
                ?: emptyList()
            listed to listed.map { it.absolutePath to OnnxStorage.readMetadata(it) }
        }
        diskImages = files
        holder.setImages(files)
        metadata.forEach { (path, meta) -> metadataCache[path] = meta }
    }

    fun parseAndValidateConfig(): OnnxImageGenConfig? {
        formError = null
        val model = selectedModel ?: return null
        val isImg2Img = selectedMode == OnnxImageGenMode.IMG2IMG
        val width = if (isImg2Img) ONNX_IMG2IMG_CANVAS_SIZE else widthText.toIntOrNull()
        val height = if (isImg2Img) ONNX_IMG2IMG_CANVAS_SIZE else heightText.toIntOrNull()
        val steps = stepsText.toIntOrNull()
        val cfgScale = cfgScaleText.toFloatOrNull()
        val normalized = if (width != null && height != null) {
            normalizeOnnxCanvasSize(width, height)
        } else {
            null
        }
        when {
            !isImg2Img && (width == null || width < 64) -> {
                formError = resources.getString(R.string.onnx_image_gen_error_invalid_width)
                return null
            }
            !isImg2Img && (height == null || height < 64) -> {
                formError = resources.getString(R.string.onnx_image_gen_error_invalid_height)
                return null
            }
            steps == null || steps !in 1..150 -> {
                formError = resources.getString(R.string.onnx_image_gen_error_invalid_steps)
                return null
            }
            cfgScale == null || cfgScale <= 0f || cfgScale > 30f -> {
                formError = resources.getString(R.string.onnx_image_gen_error_invalid_cfg)
                return null
            }
            selectedMode == OnnxImageGenMode.IMG2IMG && !selectedModelSupportsImg2Img -> {
                formError = resources.getString(R.string.onnx_image_gen_error_model_no_img2img)
                return null
            }
            selectedMode == OnnxImageGenMode.IMG2IMG && initImagePath.isNullOrBlank() -> {
                formError = resources.getString(R.string.onnx_image_gen_error_missing_init_image)
                return null
            }
        }
        val widthValue = width ?: return null
        val heightValue = height ?: return null
        val stepsValue = steps ?: return null
        val cfgScaleValue = cfgScale ?: return null
        val normalizedCanvasValue = normalized ?: return null
        val outputFile = OnnxStorage.buildOutputFile(context, prefix = selectedMode.storageToken)
        return OnnxImageGenConfig(
            modelPath = model.path,
            modelName = selectedCatalogEntry?.let {
                "${it.title} (${onnxProviderLabel(it.provider, context)})"
            } ?: model.filename,
            mode = selectedMode,
            prompt = prompt.trim(),
            negativePrompt = negativePrompt.trim(),
            width = normalizedCanvasValue.normalizedWidth,
            height = normalizedCanvasValue.normalizedHeight,
            steps = stepsValue,
            cfgScale = cfgScaleValue,
            seed = seedText.toLongOrNull() ?: -1L,
            requestedWidth = widthValue,
            requestedHeight = heightValue,
            initImagePath = initImagePath,
            strength = strength,
            backend = backend,
            runtimeOptions = OnnxRuntimeOptions(
                runtimeThreadCount = runtimeThreadCountText.toIntOrNull(),
                graphOptimizationLevel = graphOptimizationLevel,
                unetBackendOverride = unetBackendOverride,
                vaeDecoderBackendOverride = vaeDecoderBackendOverride,
                vaeEncoderBackendOverride = vaeEncoderBackendOverride,
                intraOpThreads = intraOpThreadsText.toIntOrNull(),
                interOpThreads = interOpThreadsText.toIntOrNull(),
                executionMode = executionMode,
                memoryPatternOptimization = memoryPatternOptimization,
                cpuArenaAllocator = cpuArenaAllocator,
                nnapiCpuDisabled = nnapiCpuDisabled,
                nnapiUseFp16 = nnapiUseFp16,
                xnnpackEnabled = xnnpackEnabled && runtimeFeatureSupport.xnnpack
            ),
            outputPath = outputFile.absolutePath
        )
    }

    fun startGeneration() {
        if (isBusy) return
        val config = parseAndValidateConfig() ?: return
        if (config.prompt.isBlank()) {
            formError = resources.getString(R.string.onnx_image_gen_error_empty_prompt)
            return
        }
        walkthroughTargets?.recordEvent("image.onnx.input")
        holder.easyOrigin.value = false
        holder.updateState(OnnxImageGenerationState.Preparing(resources.getString(R.string.onnx_image_gen_status_preparing)))
        startupGuard.run("onnx_image_generation_start") {
            context.startForegroundService(OnnxImageGenerationService.createStartIntent(context, config))
        }
    }

    fun cancelGeneration() {
        context.startService(OnnxImageGenerationService.createCancelIntent(context))
    }

    fun startNpuGeneration() {
        if (isBusy) return
        formError = null
        val model = qnnModel ?: return
        val options = qnnForm.toOptions()
        when {
            options == null -> formError = resources.getString(R.string.onnx_qnn_error_invalid_options)
            options.prompt.isBlank() -> formError = resources.getString(R.string.onnx_image_gen_error_empty_prompt)
            !QnnLicensePrefs.isAccepted(context) -> qnnPendingAction = 2
            else -> {
                val request = QnnGenerationRequest(
                    modelDir = File(model.path),
                    modelName = resources.getString(model.qnnModelNameRes()),
                    options = options,
                    outputFile = OnnxStorage.buildOutputFile(context, prefix = OnnxImageGenMode.TXT2IMG.storageToken)
                )
                holder.easyOrigin.value = false
                holder.updateState(OnnxImageGenerationState.Preparing(resources.getString(R.string.onnx_qnn_status_preparing)))
                startupGuard.run("onnx_qnn_generation_start") {
                    context.startForegroundService(OnnxImageGenerationService.createStartIntent(context, request.toOnnxConfig()))
                }
            }
        }
    }

    fun retryNpuOnCpu() {
        if (isBusy) return
        formError = null
        val cpuModel = qnnCpuModel ?: return
        val options = qnnForm.toOptions() ?: run {
            formError = resources.getString(R.string.onnx_qnn_error_invalid_options)
            return
        }
        val config = QnnCpuRetry.cpuRetryConfig(
            modelPath = cpuModel.path,
            modelName = cpuModel.filename,
            options = options,
            outputPath = OnnxStorage.buildOutputFile(context, prefix = OnnxImageGenMode.TXT2IMG.storageToken).absolutePath
        )
        holder.easyOrigin.value = false
        holder.updateState(OnnxImageGenerationState.Preparing(resources.getString(R.string.onnx_image_gen_status_preparing)))
        startupGuard.run("onnx_qnn_cpu_retry_start") {
            context.startForegroundService(OnnxImageGenerationService.createStartIntent(context, config))
        }
    }

    fun shareImage(imageFile: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                imageFile
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, resources.getString(R.string.imagegen_share_chooser)))
        }.onFailure { error ->
            Toast.makeText(
                context,
                resources.getString(R.string.onnx_image_gen_share_failed, error.message ?: resources.getString(R.string.error_generic)),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun deleteImage(imageFile: File) {
        scope.launch {
            val deleted = OnnxStorage.deleteImageWithMetadata(imageFile)
            if (deleted) {
                metadataCache.remove(imageFile.absolutePath)
                holder.removeImage(imageFile)
                refreshGallery()
            }
            pendingDeleteImage = null
            if (fullscreenImage?.absolutePath == imageFile.absolutePath) {
                fullscreenImage = null
            }
            Toast.makeText(
                context,
                resources.getString(
                    if (deleted) R.string.imagegen_delete_confirm else R.string.imagegen_delete_fail
                ),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    LaunchedEffect(onnxModels) {
        if (selectedModelId.isBlank() || onnxModels.none { it.filename == selectedModelId }) {
            selectedModelId = onnxModels.firstOrNull()?.filename.orEmpty()
        }
    }

    LaunchedEffect(Unit) {
        refreshGallery()
    }

    LaunchedEffect(generationState) {
        if (generationState is OnnxImageGenerationState.Complete) {
            refreshGallery()
            mainTab = 1
        }
    }

    if (qnnPendingAction != 0) {
        QnnLicenseDialog(
            onAccept = {
                QnnLicensePrefs.accept(context)
                val action = qnnPendingAction
                qnnPendingAction = 0
                if (action == 1) navController.navigate(Screen.QnnModels.route) else startNpuGeneration()
            },
            onDismiss = { qnnPendingAction = 0 }
        )
    }

    WalkthroughScrollOwner(setOf("image.onnx.input")) { target ->
        if (target == "image.onnx.input" && mainTab != 0) mainTab = 0
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, top = 12.dp, end = 20.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { navController.popBackStack() },
                modifier = Modifier.walkthroughTarget("back")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.onnx_image_gen_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    stringResource(R.string.onnx_image_gen_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            com.example.llamadroid.ui.walkthrough.FeatureGuideAction()
            IconButton(onClick = { showInfoDialog = true }) {
                Icon(Icons.Default.Info, contentDescription = stringResource(R.string.gen_help_open))
            }
        }

        AppScrollableTabRow(selectedTabIndex = mainTab, modifier = Modifier.padding(horizontal = 20.dp)) {
            Tab(
                selected = mainTab == 0,
                onClick = { mainTab = 0 },
                text = { Text(stringResource(R.string.onnx_image_gen_tab_generate)) }
            )
            Tab(
                selected = mainTab == 1,
                onClick = { mainTab = 1 },
                text = { Text(stringResource(R.string.onnx_image_gen_tab_gallery)) }
            )
        }

        if (mainTab == 0) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp)
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (qnnSupported) {
                    OnnxEngineSelector(npuSelected = useNpu, enabled = !isBusy, onSelect = { useNpu = it })
                }
                if (npuActive) {
                    OnnxQnnGenerateContent(
                        form = qnnForm,
                        selection = qnnSelection,
                        generationState = generationState,
                        formError = formError,
                        cpuRetryAvailable = qnnCpuModel != null,
                        onRetryOnCpu = ::retryNpuOnCpu,
                        onOpenModels = {
                            if (QnnLicensePrefs.isAccepted(context)) {
                                navController.navigate(Screen.QnnModels.route)
                            } else {
                                qnnPendingAction = 1
                            }
                        }
                    )
                } else if (onnxModels.isEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                stringResource(R.string.onnx_image_gen_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(stringResource(R.string.onnx_image_gen_empty_desc))
                            Spacer(modifier = Modifier.height(12.dp))
                            FilledTonalButton(onClick = { navController.navigate(Screen.OnnxModels.route) }) {
                                Text(stringResource(R.string.onnx_image_gen_open_models))
                            }
                        }
                    }
                } else {
                    OnnxHeroCard(
                        modeLabel = when (selectedMode) {
                            OnnxImageGenMode.TXT2IMG -> stringResource(R.string.imagegen_mode_txt2img)
                            OnnxImageGenMode.IMG2IMG -> stringResource(R.string.imagegen_mode_img2img)
                        },
                        modelName = selectedModelDisplayName ?: stringResource(R.string.onnx_image_gen_model_label),
                        backend = backendLabel,
                        width = normalizedCanvas?.normalizedWidth?.toString() ?: widthText.ifBlank { "512" },
                        height = normalizedCanvas?.normalizedHeight?.toString() ?: heightText.ifBlank { "512" },
                        steps = stepsText.ifBlank { "20" }
                    )

                    OnnxSectionCard(
                        title = stringResource(R.string.onnx_image_gen_mode_section_title),
                        description = stringResource(R.string.onnx_image_gen_mode_section_desc)
                    ) {
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            OnnxImageGenMode.entries.forEachIndexed { index, mode ->
                                SegmentedButton(
                                    selected = selectedMode == mode,
                                    onClick = { selectedModeIndex = index },
                                    shape = androidx.compose.material3.SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = OnnxImageGenMode.entries.size
                                    )
                                ) {
                                    Text(
                                        when (mode) {
                                            OnnxImageGenMode.TXT2IMG -> stringResource(R.string.imagegen_mode_txt2img)
                                            OnnxImageGenMode.IMG2IMG -> stringResource(R.string.imagegen_mode_img2img)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    OnnxSectionCard(
                        title = stringResource(R.string.onnx_image_gen_model_section_title),
                        description = if (selectedMode == OnnxImageGenMode.IMG2IMG) {
                            stringResource(R.string.onnx_image_gen_model_section_desc_img2img)
                        } else {
                            stringResource(R.string.onnx_image_gen_model_section_desc)
                        }
                    ) {
                        FilledTonalButton(
                            onClick = { showModelMenu = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                selectedModelDisplayLabel ?: stringResource(R.string.onnx_image_gen_model_label),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        DropdownMenu(
                            expanded = showModelMenu,
                            onDismissRequest = { showModelMenu = false }
                        ) {
                            onnxModels
                                .sortedBy { (resolveOnnxCatalogEntry(it)?.title ?: it.filename).lowercase(Locale.getDefault()) }
                                .forEach { model ->
                                val catalogEntry = resolveOnnxCatalogEntry(model)
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            catalogEntry?.let {
                                                "${it.title} · ${onnxProviderLabel(it.provider, context)}"
                                            } ?: model.filename
                                        )
                                    },
                                    onClick = {
                                        selectedModelId = model.filename
                                        showModelMenu = false
                                    }
                                )
                            }
                        }
                    }

                    if (selectedMode == OnnxImageGenMode.IMG2IMG) {
                        OnnxSectionCard(
                            title = stringResource(R.string.onnx_image_gen_img2img_section_title),
                            description = stringResource(R.string.onnx_image_gen_img2img_section_desc)
                        ) {
                            if (!selectedModelSupportsImg2Img && selectedModel != null) {
                                Card(
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                                    ),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text(
                                        stringResource(R.string.onnx_image_gen_img2img_unsupported_desc),
                                        modifier = Modifier.padding(14.dp),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                            }
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                                ),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text(
                                        stringResource(R.string.onnx_image_gen_img2img_fixed_canvas_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        stringResource(R.string.onnx_image_gen_img2img_fixed_canvas_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            FilledTonalButton(
                                onClick = { initImagePicker.launch(arrayOf("image/*")) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Image, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    if (initImagePath.isNullOrBlank()) {
                                        stringResource(R.string.imagegen_select_image)
                                    } else {
                                        initImageName.ifBlank { File(initImagePath ?: "").name }
                                    }
                                )
                            }
                            if (!initImagePath.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(12.dp))
                                Card(shape = RoundedCornerShape(14.dp)) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        AsyncImage(
                                            model = File(initImagePath!!),
                                            contentDescription = initImageName,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(1.15f)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                                            contentScale = ContentScale.Fit
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            initImageName.ifBlank { File(initImagePath!!).name },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                stringResource(R.string.onnx_image_gen_strength_title),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Slider(
                                value = strength,
                                onValueChange = { strength = it },
                                valueRange = 0.1f..0.95f
                            )
                            Text(
                                stringResource(
                                    R.string.onnx_image_gen_strength_value,
                                    FormatUtils.Technical.formatDecimal(strength.toDouble(), 2)
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                stringResource(R.string.imagegen_strength_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            effectiveImg2ImgSteps?.let { effectiveSteps ->
                                Spacer(modifier = Modifier.height(12.dp))
                                Card(
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                    ),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            stringResource(
                                                R.string.onnx_image_gen_effective_steps_value,
                                                effectiveSteps,
                                                stepsText.ifBlank { "20" }
                                            ),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            stringResource(R.string.onnx_image_gen_effective_steps_desc),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                stringResource(R.string.onnx_image_gen_strength_guidance_title),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                stringResource(R.string.onnx_image_gen_strength_guidance_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    OnnxSectionCard(
                        title = stringResource(R.string.onnx_image_gen_prompt_section_title),
                        description = stringResource(R.string.onnx_image_gen_prompt_section_desc)
                    ) {
                        OutlinedTextField(
                            value = prompt,
                            onValueChange = {
                                prompt = it
                                holder.updatePrompt(it)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .walkthroughTarget("image.onnx.input"),
                            minLines = 4,
                            label = { Text(stringResource(R.string.onnx_image_gen_prompt_label)) },
                            shape = RoundedCornerShape(14.dp)
                        )
                        PromptRewriteRow(PromptRewriteTarget.POSITIVE, prompt, onnxRewriteContext(selectedModelDisplayName, selectedMode == OnnxImageGenMode.IMG2IMG, cfgScaleText), {
                            prompt = it
                            holder.updatePrompt(it)
                        }, enabled = !isBusy)
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedTextField(
                            value = negativePrompt,
                            onValueChange = { negativePrompt = it },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 3,
                            label = { Text(stringResource(R.string.onnx_image_gen_negative_prompt_label)) },
                            shape = RoundedCornerShape(14.dp)
                        )
                        PromptRewriteRow(PromptRewriteTarget.NEGATIVE, negativePrompt, onnxRewriteContext(selectedModelDisplayName, selectedMode == OnnxImageGenMode.IMG2IMG, cfgScaleText), { negativePrompt = it },
                            positiveForReference = prompt, enabled = !isBusy)
                    }

                    OnnxCollapsibleSectionCard(
                        title = stringResource(R.string.onnx_image_gen_advanced_essentials_title),
                        description = stringResource(R.string.onnx_image_gen_advanced_essentials_desc),
                        expanded = showAdvancedEssentials,
                        onToggle = { showAdvancedEssentials = !showAdvancedEssentials }
                    ) {
                        Text(
                            stringResource(R.string.onnx_image_gen_sdai_defaults_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        if (selectedMode == OnnxImageGenMode.IMG2IMG) {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f)
                                ),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        stringResource(
                                            R.string.onnx_image_gen_normalized_size_value,
                                            ONNX_IMG2IMG_CANVAS_SIZE,
                                            ONNX_IMG2IMG_CANVAS_SIZE
                                        ),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        stringResource(R.string.onnx_image_gen_img2img_size_locked_desc),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        } else {
                            Text(
                                stringResource(R.string.onnx_image_gen_quick_size_title),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(64, 256, 512, 768, 1024).forEach { size ->
                                    OnnxQuickValueChip(
                                        label = "${size} x ${size}",
                                        selected = widthText == size.toString() && heightText == size.toString(),
                                        onClick = {
                                            widthText = size.toString()
                                            heightText = size.toString()
                                        }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                OnnxNumericField(
                                    value = widthText,
                                    onValueChange = { widthText = it.filter { ch -> ch.isDigit() } },
                                    label = stringResource(R.string.onnx_image_gen_width_label),
                                    modifier = Modifier.weight(1f)
                                )
                                OnnxNumericField(
                                    value = heightText,
                                    onValueChange = { heightText = it.filter { ch -> ch.isDigit() } },
                                    label = stringResource(R.string.onnx_image_gen_height_label),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            normalizedCanvas?.let { normalized ->
                                Spacer(modifier = Modifier.height(12.dp))
                                Card(
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f)
                                    ),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            stringResource(
                                                R.string.onnx_image_gen_normalized_size_value,
                                                normalized.normalizedWidth,
                                                normalized.normalizedHeight
                                            ),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            if (normalized.wasAdjusted) {
                                                stringResource(
                                                    R.string.onnx_image_gen_normalized_size_adjusted_desc,
                                                    normalized.requestedWidth,
                                                    normalized.requestedHeight
                                                )
                                            } else {
                                                stringResource(R.string.onnx_image_gen_normalized_size_desc)
                                            },
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            stringResource(R.string.onnx_image_gen_quick_sampling_title),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(15, 20, 28, 35, 50).forEach { stepPreset ->
                                OnnxQuickValueChip(
                                    label = stepPreset.toString(),
                                    selected = stepsText == stepPreset.toString(),
                                    onClick = { stepsText = stepPreset.toString() }
                                )
                            }
                            listOf("6.5", "7.5", "9", "12").forEach { cfgPreset ->
                                OnnxQuickValueChip(
                                    label = "CFG $cfgPreset",
                                    selected = cfgScaleText == cfgPreset,
                                    onClick = { cfgScaleText = cfgPreset }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OnnxNumericField(
                                value = stepsText,
                                onValueChange = { stepsText = it.filter { ch -> ch.isDigit() } },
                                label = stringResource(R.string.onnx_image_gen_steps_label),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = cfgScaleText,
                                onValueChange = { value ->
                                    cfgScaleText = value.filter { ch -> ch.isDigit() || ch == '.' }
                                },
                                modifier = Modifier.weight(1f),
                                label = { Text(stringResource(R.string.onnx_image_gen_cfg_label)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedTextField(
                            value = seedText,
                            onValueChange = { value ->
                                seedText = value.filter { ch -> ch.isDigit() || ch == '-' }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.onnx_image_gen_seed_label)) },
                            placeholder = { Text(stringResource(R.string.onnx_image_gen_seed_placeholder)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            stringResource(R.string.onnx_image_gen_backend_section_title),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            OnnxRuntimeBackend.entries.forEachIndexed { index, option ->
                                SegmentedButton(
                                    selected = backend == option,
                                    onClick = {
                                        backend = option
                                        OnnxImageGenPrefs.setBackend(context, option)
                                    },
                                    shape = androidx.compose.material3.SegmentedButtonDefaults.itemShape(index, OnnxRuntimeBackend.entries.size)
                                ) {
                                    Text(
                                        when (option) {
                                            OnnxRuntimeBackend.CPU -> stringResource(R.string.onnx_image_gen_backend_cpu)
                                            OnnxRuntimeBackend.NNAPI -> stringResource(R.string.onnx_image_gen_backend_nnapi)
                                        }
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        OnnxNumericField(
                            value = runtimeThreadCountText,
                            onValueChange = { runtimeThreadCountText = it.filter { ch -> ch.isDigit() } },
                            label = stringResource(R.string.onnx_image_gen_runtime_threads_label),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            stringResource(R.string.onnx_image_gen_graph_opt_title),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OnnxGraphOptimizationLevel.entries.forEach { option ->
                                OnnxQuickValueChip(
                                    label = option.name,
                                    selected = graphOptimizationLevel == option,
                                    onClick = { graphOptimizationLevel = option }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        OnnxRamProfileCard(
                            ramProfile = ramProfile,
                            normalizedCanvas = normalizedCanvas,
                            backendHint = stringResource(R.string.onnx_image_gen_backend_hint)
                        )
                    }

                    OnnxCollapsibleSectionCard(
                        title = stringResource(R.string.onnx_image_gen_expert_panel_title),
                        description = stringResource(R.string.onnx_image_gen_expert_panel_desc),
                        expanded = showExpertPanel,
                        onToggle = { showExpertPanel = !showExpertPanel }
                    ) {
                        Text(
                            stringResource(R.string.onnx_image_gen_expert_parity_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            stringResource(R.string.onnx_image_gen_component_backends_title),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OnnxBackendOverrideSelector(
                            title = stringResource(R.string.onnx_image_gen_component_backend_unet),
                            selected = unetBackendOverride,
                            onSelected = { unetBackendOverride = it }
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OnnxBackendOverrideSelector(
                            title = stringResource(R.string.onnx_image_gen_component_backend_vae_decoder),
                            selected = vaeDecoderBackendOverride,
                            onSelected = { vaeDecoderBackendOverride = it }
                        )
                        if (selectedMode == OnnxImageGenMode.IMG2IMG) {
                            Spacer(modifier = Modifier.height(12.dp))
                            OnnxBackendOverrideSelector(
                                title = stringResource(R.string.onnx_image_gen_component_backend_vae_encoder),
                                selected = vaeEncoderBackendOverride,
                                onSelected = { vaeEncoderBackendOverride = it }
                            )
                        }
                        if (runtimeFeatureSupport.intraOpThreads || runtimeFeatureSupport.interOpThreads) {
                            Spacer(modifier = Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (runtimeFeatureSupport.intraOpThreads) {
                                    OnnxNumericField(
                                        value = intraOpThreadsText,
                                        onValueChange = { intraOpThreadsText = it.filter { ch -> ch.isDigit() } },
                                        label = stringResource(R.string.onnx_image_gen_intra_threads_label),
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (runtimeFeatureSupport.interOpThreads) {
                                    OnnxNumericField(
                                        value = interOpThreadsText,
                                        onValueChange = { interOpThreadsText = it.filter { ch -> ch.isDigit() } },
                                        label = stringResource(R.string.onnx_image_gen_inter_threads_label),
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                        if (runtimeFeatureSupport.executionMode) {
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                stringResource(R.string.onnx_image_gen_execution_mode_title),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OnnxExecutionMode.entries.forEach { option ->
                                    OnnxQuickValueChip(
                                        label = option.name,
                                        selected = executionMode == option,
                                        onClick = { executionMode = option }
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        OnnxSwitchRow(
                            label = stringResource(R.string.onnx_image_gen_memory_pattern_label),
                            checked = memoryPatternOptimization,
                            onCheckedChange = { memoryPatternOptimization = it },
                            enabled = runtimeFeatureSupport.memoryPatternOptimization
                        )
                        OnnxSwitchRow(
                            label = stringResource(R.string.onnx_image_gen_cpu_arena_label),
                            checked = cpuArenaAllocator,
                            onCheckedChange = { cpuArenaAllocator = it },
                            enabled = runtimeFeatureSupport.cpuArenaAllocator
                        )
                        if (runtimeFeatureSupport.nnapi) {
                            OnnxSwitchRow(
                                label = stringResource(R.string.onnx_image_gen_nnapi_cpu_disabled_label),
                                checked = nnapiCpuDisabled,
                                onCheckedChange = { nnapiCpuDisabled = it },
                                enabled = runtimeFeatureSupport.nnapiCpuDisabled
                            )
                            OnnxSwitchRow(
                                label = stringResource(R.string.onnx_image_gen_nnapi_fp16_label),
                                checked = nnapiUseFp16,
                                onCheckedChange = { nnapiUseFp16 = it },
                                enabled = runtimeFeatureSupport.nnapiUseFp16
                            )
                        }
                        if (shouldOfferXnnpackSwitch(runtimeFeatureSupport)) {
                            OnnxSwitchRow(
                                label = stringResource(R.string.onnx_image_gen_xnnpack_label),
                                checked = xnnpackEnabled,
                                onCheckedChange = {
                                    xnnpackEnabled = it
                                    OnnxImageGenPrefs.setXnnpackEnabled(context, it)
                                },
                                enabled = true
                            )
                            Text(
                                stringResource(R.string.onnx_image_gen_xnnpack_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    when (val state = generationState) {
                        is OnnxImageGenerationState.Preparing -> {
                            OnnxProgressCard(
                                status = state.status,
                                progress = 0f,
                                elapsedMs = state.elapsedMs,
                                etaMs = state.etaMs
                            )
                        }
                        is OnnxImageGenerationState.Generating -> {
                            OnnxProgressCard(
                                status = state.status,
                                progress = state.progress,
                                elapsedMs = state.elapsedMs,
                                etaMs = state.etaMs
                            )
                        }
                        is OnnxImageGenerationState.Complete -> {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                                shape = RoundedCornerShape(18.dp)
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text(
                                        stringResource(R.string.onnx_image_gen_complete),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(File(state.outputPath).name)
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        stringResource(
                                            R.string.onnx_image_gen_mode_value,
                                            metadataLabelForMode(
                                                OnnxStorage.readMetadata(File(state.outputPath))?.mode,
                                                context
                                            )
                                        ),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    state.durationMs?.let { durationMs ->
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            stringResource(
                                                R.string.onnx_image_gen_total_time_value,
                                                formatOnnxDuration(durationMs)
                                            ),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    if (!state.warningMessage.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Text(
                                            OnnxNnapiDevices.localizeWarning(LocalContext.current, state.warningMessage),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                    }
                                }
                            }
                        }
                        is OnnxImageGenerationState.Error -> {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                                shape = RoundedCornerShape(18.dp)
                            ) {
                                Text(
                                    state.message,
                                    modifier = Modifier.padding(16.dp),
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                        OnnxImageGenerationState.Idle -> Unit
                    }

                    formError?.let { message ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                            shape = RoundedCornerShape(18.dp)
                        ) {
                            Text(
                                message,
                                modifier = Modifier.padding(16.dp),
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }

                }
            }
            AppTaskActionFooter(
                modifier = Modifier
                    .fillMaxWidth()
            ) {
                if (isBusy) {
                    when (val runningState = generationState) {
                        is OnnxImageGenerationState.Preparing -> {
                            Text(
                                text = runningState.status,
                                modifier = Modifier.fillMaxWidth(),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        is OnnxImageGenerationState.Generating -> {
                            Text(
                                text = runningState.status,
                                modifier = Modifier.fillMaxWidth(),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LinearProgressIndicator(
                                progress = { runningState.progress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        else -> Unit
                    }
                    FilledTonalButton(
                        onClick = { cancelGeneration() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.soft_studio_cancel))
                    }
                } else {
                    Button(
                        onClick = { if (npuActive) startNpuGeneration() else startGeneration() },
                        enabled = if (npuActive) {
                            qnnModel != null && qnnForm.prompt.value.isNotBlank()
                        } else {
                            selectedModel != null &&
                                prompt.isNotBlank() &&
                                (selectedMode != OnnxImageGenMode.IMG2IMG ||
                                    (selectedModelSupportsImg2Img && !initImagePath.isNullOrBlank()))
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.soft_studio_generate))
                    }
                }
            }
        } else {
            if (galleryImages.isEmpty()) {
                AppStatePanel(
                    kind = AppStateKind.Empty,
                    title = stringResource(R.string.soft_studio_empty_title),
                    message = stringResource(R.string.onnx_image_gen_gallery_empty),
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp)
                ) {
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp)
                    ) {
                        listOf(
                            stringResource(R.string.onnx_image_gen_gallery_filter_all),
                            stringResource(R.string.imagegen_mode_txt2img),
                            stringResource(R.string.imagegen_mode_img2img)
                        ).forEachIndexed { index, label ->
                            SegmentedButton(
                                selected = galleryFilterIndex == index,
                                onClick = { galleryFilterIndex = index },
                                shape = androidx.compose.material3.SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = 3
                                )
                            ) {
                                Text(label)
                            }
                        }
                    }
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    ) {
                        listOf(
                            stringResource(R.string.ai_servers_gallery_source_all),
                            stringResource(R.string.ai_servers_gallery_source_app),
                            stringResource(R.string.ai_servers_gallery_source_server)
                        ).forEachIndexed { index, label ->
                            SegmentedButton(
                                selected = gallerySourceFilterIndex == index,
                                onClick = { gallerySourceFilterIndex = index },
                                shape = androidx.compose.material3.SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = 3
                                )
                            ) {
                                Text(label)
                            }
                        }
                    }
                    if (filteredGalleryImages.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                stringResource(R.string.onnx_image_gen_gallery_empty_filter),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(filteredGalleryImages, key = { it.absolutePath }) { imageFile ->
                                val metadata = metadataCache[imageFile.absolutePath]
                                Card(
                                    modifier = Modifier.clickable { fullscreenImage = imageFile },
                                    shape = RoundedCornerShape(16.dp)
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        AsyncImage(
                                            model = imageFile,
                                            contentDescription = imageFile.name,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(1f)
                                                .clip(RoundedCornerShape(12.dp)),
                                            contentScale = ContentScale.Crop
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            metadata?.modelName ?: imageFile.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            metadataLabelForMode(metadata?.mode, context),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            formatOnnxGalleryTimestamp(metadata?.createdAtEpochMs ?: imageFile.lastModified()),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        metadata?.totalTimeMs?.let { totalTimeMs ->
                                            Text(
                                                stringResource(
                                                    R.string.onnx_image_gen_gallery_card_details,
                                                    metadata.steps,
                                                    formatOnnxDuration(totalTimeMs)
                                                ),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showInfoDialog) {
        GenerationOptionsInfoDialog(
            title = stringResource(R.string.onnx_image_gen_info_title),
            subtitle = stringResource(R.string.onnx_image_gen_info_subtitle),
            sections = buildOnnxImageGenerationHelpSections(),
            onDismiss = { showInfoDialog = false }
        )
    }

    if (fullscreenImage != null) {
        val imageFile = fullscreenImage!!
        val metadata = metadataCache[imageFile.absolutePath] ?: OnnxStorage.readMetadata(imageFile)
        LaunchedEffect(imageFile.absolutePath, metadata) {
            metadataCache[imageFile.absolutePath] = metadata
        }
        OnnxFullscreenImageDialog(
            imageFile = imageFile,
            metadata = metadata,
            onDismiss = { fullscreenImage = null },
            onShare = { shareImage(imageFile) },
            onDelete = { pendingDeleteImage = imageFile }
        )
    }

    pendingDeleteImage?.let { imageFile ->
        AlertDialog(
            onDismissRequest = { pendingDeleteImage = null },
            title = { Text(stringResource(R.string.onnx_image_gen_delete_title)) },
            text = { Text(stringResource(R.string.onnx_image_gen_delete_desc, imageFile.name)) },
            confirmButton = {
                TextButton(onClick = { deleteImage(imageFile) }) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteImage = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
