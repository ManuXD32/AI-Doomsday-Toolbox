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
@Composable
internal fun ImageGenDialogs(
    context: Context,
    resources: Resources,
    selectedMode: Int,
    showInfoDialogState: MutableState<Boolean>,
    selectedFamilySpec: SdModelFamilySpec?,
    componentRoles: List<SdComponentRole>,
    fullscreenImageState: MutableState<File?>,
    pendingDeleteImageState: MutableState<File?>,
    diskImagesState: MutableState<List<File>>
) {
    var showInfoDialog by showInfoDialogState
    var fullscreenImage by fullscreenImageState
    var pendingDeleteImage by pendingDeleteImageState
    var diskImages by diskImagesState
    if (showInfoDialog) {
        GenerationOptionsInfoDialog(
            title = stringResource(R.string.imagegen_help_title),
            sections = buildImageGenerationHelpSections(
                selectedMode = selectedMode,
                cacheArchitecture = selectedFamilySpec?.cacheArchitecture,
                imageInputMode = selectedFamilySpec?.img2imgInputMode,
                hasComponents = componentRoles.isNotEmpty()
            ),
            subtitle = stringResource(R.string.gen_help_powered_by_sdcpp),
            onDismiss = { showInfoDialog = false }
        )
    }

    pendingDeleteImage?.let { file ->
        ImageGenDeleteConfirmDialog(
            file = file,
            onConfirm = {
                if (deleteGeneratedImageWithSidecar(file)) {
                    diskImages = diskImages.filter { it.absolutePath != file.absolutePath }
                    SDModeStateHolder.txt2img.removeImage(file)
                    SDModeStateHolder.img2img.removeImage(file)
                    SDModeStateHolder.upscale.removeImage(file)
                    android.widget.Toast.makeText(context, resources.getString(R.string.imagegen_delete_confirm), android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    android.widget.Toast.makeText(context, resources.getString(R.string.imagegen_delete_fail), android.widget.Toast.LENGTH_SHORT).show()
                }
                pendingDeleteImage = null
                fullscreenImage = null
            },
            onDismiss = { pendingDeleteImage = null }
        )
    }

    // Fullscreen image viewer dialog
    if (fullscreenImage != null) {
        val bitmap by rememberPreviewImageBitmap(fullscreenImage?.absolutePath, maxDimension = 1600)
        val imageMetadata = remember(fullscreenImage?.absolutePath) {
            fullscreenImage?.let { SdGeneratedImageMetadata.fromFile(SdGeneratedImageMetadata.metadataFileForImage(it)) }
        }

        AlertDialog(
            onDismissRequest = { fullscreenImage = null },
            confirmButton = {
                Button(
                    onClick = {
                        // Share the image with error handling
                        fullscreenImage?.let { file ->
                            try {
                                val uri = androidx.core.content.FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    file
                                )
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "image/png"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, resources.getString(R.string.imagegen_share_chooser)))
                            } catch (e: Exception) {
                                android.widget.Toast.makeText(
                                    context,
                                    resources.getString(R.string.imagegen_share_failed, e.message.orEmpty()),
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                ) {
                    Icon(Icons.Default.Share, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.action_share))
                }
            },
            dismissButton = {
                Row {
                    // Delete button
                    TextButton(
                        onClick = {
                            pendingDeleteImage = fullscreenImage
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(resources.getString(R.string.action_delete))
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    // Close button
                    TextButton(onClick = { fullscreenImage = null }) {
                        Text(resources.getString(R.string.action_close))
                    }
                }
            },
            title = {
                Column {
                    Text(resources.getString(R.string.imagegen_generated_title))
                    val actualResolution = fullscreenImage?.absolutePath?.let { readImageFileResolution(it) }
                    val displayResolution = actualResolution ?: bitmap?.let { it.width to it.height }
                    displayResolution?.let {
                        Text(
                            "${it.first} × ${it.second}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState())
                ) {
                    Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f)) {
                    bitmap?.let {
                        Image(
                            bitmap = it,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit
                        )
                    }
                    }
                    imageMetadata?.let { metadata ->
                        Spacer(modifier = Modifier.height(12.dp))
                        val lines = remember(metadata.metadataPath) {
                            buildGeneratedMediaDetailLines(context, File(metadata.outputPath), metadata.mode, metadata.createdAt, null, metadata, null)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            lines.forEach { (label, value) -> SdGeneratedMediaParameterLine(label, value) }
                        }
                    }
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ImageGenScaffold(
    navController: NavController,
    queueRunning: Boolean,
    queuePendingCount: Int,
    selectedMode: Int,
    modeRowState: LazyListState,
    showInfoDialogState: MutableState<Boolean>,
    selectedLlmVisionPathState: MutableState<String?>,
    mainTabStateHolder: SaveableStateHolder,
    mainTabState: MutableIntState,
    adetailerInputMode: ADetailerInputMode,
    selectedMainModel: ModelEntity?,
    supportsTxt2Img: Boolean,
    supportsImg2Img: Boolean,
    componentResetNoticeState: MutableState<String?>,
    switchGenerationMode: (Int) -> Unit,
    txt2imgModeHolder: SDModeStateHolder,
    img2imgModeHolder: SDModeStateHolder,
    adetailerModeHolder: SDModeStateHolder,
    upscaleModeHolder: SDModeStateHolder,
    progress: Float,
    generationStatus: String,
    totalStepsVal: Int,
    currentStepVal: Int,
    isGenerating: Boolean,
    errorMessageState: MutableState<String?>,
    dismissedErrorState: MutableState<String?>,
    imageGenReadiness: ImageGenReadiness,
    generate: (Boolean) -> Unit,
    cancelGeneration: () -> Unit,
    generationModePaneContent: LazyListScope.() -> Unit,
    GalleryPane: @Composable (Modifier) -> Unit
) {
    var showInfoDialog by showInfoDialogState
    var selectedLlmVisionPath by selectedLlmVisionPathState
    var mainTab by mainTabState
    var componentResetNotice by componentResetNoticeState
    var errorMessage by errorMessageState
    var dismissedError by dismissedErrorState
    AppScreenScaffold(
        title = stringResource(R.string.imagegen_title),
        onBack = { navController.popBackStack() },
        actions = {
            GenerationQueueHeaderAction(navController, pendingCount = queuePendingCount)
            GenerationSettingsHeaderAction(navController)
            IconButton(onClick = { showInfoDialog = true }) {
                Icon(Icons.Default.Info, stringResource(R.string.gen_help_open))
            }
        }
    ) { _ ->
    Column(modifier = Modifier.fillMaxSize()) {

        // Main Tab Selector: Generate vs Gallery
        val mainTabs = listOf(
            stringResource(R.string.imagegen_tab_generate),
            stringResource(R.string.imagegen_tab_gallery)
        )
        AppScrollableTabRow(
            selectedTabIndex = mainTab,
            modifier = Modifier.padding(horizontal = 20.dp),
            edgePadding = 12.dp,
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentColor = MaterialTheme.colorScheme.primary
        ) {
            mainTabs.forEachIndexed { index, title ->
                Tab(
                    selected = mainTab == index,
                    onClick = { mainTab = index },
                    text = {
                        Text(
                            title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }

        val formScroll = rememberLazyListState()
        WalkthroughScrollOwner(setOf("image.options")) { target ->
            if (target == "image.options") {
                if (mainTab != 0) mainTab = 0
                // The advanced row is inside the prompt item. Its index is stable
                // relative to the optional readiness notice and input card.
                val imageInputVisible = selectedMode in setOf(
                    IMAGE_GEN_MODE_IMG2IMG,
                    IMAGE_GEN_MODE_UPSCALE,
                    IMAGE_GEN_MODE_INPAINT
                ) || (selectedMode == IMAGE_GEN_MODE_ADETAILER && adetailerInputMode == ADetailerInputMode.EXISTING_IMAGE)
                val optionsIndex = 1 +
                    (if (componentResetNotice != null) 1 else 0) +
                    (if (imageInputVisible) 1 else 0)
                formScroll.animateScrollToItem(optionsIndex)
            }
        }

        mainTabStateHolder.SaveableStateProvider(mainTab) {
            if (mainTab == 0) {
                LazyColumn(
                    state = formScroll,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    componentResetNotice?.let { notice ->
                        item(key = "component-reset-notice") {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer
                                ),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        notice,
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                    TextButton(onClick = { componentResetNotice = null }) {
                                        Text(stringResource(R.string.action_dismiss), maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                    item(key = "mode") {
                        val modes = listOf(
                            IMAGE_GEN_MODE_TXT2IMG to stringResource(R.string.imagegen_task_create),
                            IMAGE_GEN_MODE_IMG2IMG to stringResource(R.string.imagegen_task_transform),
                            IMAGE_GEN_MODE_INPAINT to stringResource(R.string.imagegen_task_repair),
                            IMAGE_GEN_MODE_ADETAILER to stringResource(R.string.imagegen_task_enhance),
                            IMAGE_GEN_MODE_UPSCALE to stringResource(R.string.imagegen_task_enlarge)
                        )
                        LazyRow(
                            state = modeRowState,
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(end = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(modes, key = { it.first }) { (modeIndex, modeLabel) ->
                                val modeEnabled = when (modeIndex) {
                                    IMAGE_GEN_MODE_TXT2IMG -> supportsTxt2Img
                                    IMAGE_GEN_MODE_IMG2IMG, IMAGE_GEN_MODE_INPAINT -> supportsImg2Img
                                    IMAGE_GEN_MODE_ADETAILER -> supportsTxt2Img || supportsImg2Img
                                    else -> true
                                }
                                FilterChip(
                                    selected = selectedMode == modeIndex,
                                    onClick = {
                                        if (modeIndex == IMAGE_GEN_MODE_UPSCALE) {
                                            navController.navigate(Screen.ImageGen.createRoute(modeIndex))
                                        } else {
                                            switchGenerationMode(modeIndex)
                                        }
                                    },
                                    enabled = modeEnabled,
                                    label = {
                                        Text(
                                            modeLabel,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }
                    }
                    item(key = "img2img_block") {
                        imageGenImg2ImgBlock(selectedMainModel, selectedLlmVisionPath)
                            ?.takeIf { selectedMode == IMAGE_GEN_MODE_IMG2IMG }?.let { ImageGenImg2ImgHint(it) }
                    }
                    generationModePaneContent()
                }
            } else {
                key("gallery") {
                    GalleryPane(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                }
            }
        }
        if (mainTab == 0 || isGenerating) {
            AppTaskActionFooter(
                modifier = Modifier
                    .fillMaxWidth()
            ) {
                if (isGenerating) {
                    if (generationStatus.isNotBlank()) {
                        Text(
                            text = generationStatus,
                            modifier = Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = stringResource(
                            R.string.imagegen_step_progress,
                            currentStepVal,
                            totalStepsVal,
                            (progress.coerceIn(0f, 1f) * 100f).toInt()
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.labelMedium
                    )
                    LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    ThermalGuardPausedLine()
                    OutlinedButton(
                        onClick = cancelGeneration,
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
                        onClick = { generate(true) },
                        enabled = imageGenReadiness.isReady,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text(stringResource(R.string.generation_queue_add)) }
                } else {
                    imageGenReadiness.issues.firstOrNull()?.takeIf { !imageGenReadiness.isReady }?.let { issue ->
                        Text(
                            text = stringResource(
                                R.string.ui_redesign_gen_blocked_reason,
                                stringResource(
                                    imageGenReadinessMessageRes(issue, selectedMode == IMAGE_GEN_MODE_ADETAILER)
                                )
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    GenerationStartAndQueueButtons(
                        startLabel = if (selectedMode == 2) stringResource(R.string.imagegen_upscale_btn)
                            else stringResource(R.string.soft_studio_generate),
                        startEnabled = imageGenReadiness.isReady && !queueRunning,
                        addEnabled = imageGenReadiness.isReady,
                        onStart = { generate(false) },
                        onAdd = { generate(true) }, errorMessage = errorMessage,
                        onDismissError = { dismissedError = errorMessage; errorMessage = null; listOf(txt2imgModeHolder, img2imgModeHolder, adetailerModeHolder, upscaleModeHolder).forEach { if (it.state.value is SDGenerationState.Error) it.updateState(SDGenerationState.Idle) } }
                    )
                }
            }
        }
    }
    }
}
