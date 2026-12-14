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
internal fun ImageGenInpaintMaskEditorHost(
    inpaintMaskPath: String?,
    inpaintWorkspace: InpaintWorkspace?,
    showInpaintMaskEditorState: MutableState<Boolean>,
    pendingFullInpaintMaskState: MutableState<InpaintMaskRaster?>,
    commitInpaintMask: (InpaintMaskRaster) -> Unit
) {
    var pendingFullInpaintMask by pendingFullInpaintMaskState
    var showInpaintMaskEditor by showInpaintMaskEditorState
    if (showInpaintMaskEditor) {
        inpaintWorkspace?.let { workspace ->
            InpaintMaskEditorDialog(
                sourcePath = workspace.sourcePath,
                initialMaskPath = inpaintMaskPath ?: workspace.maskPath,
                onDismiss = { showInpaintMaskEditor = false },
                onSave = { raster ->
                    if (raster.isFull()) pendingFullInpaintMask = raster else commitInpaintMask(raster)
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ImageGenAutoMaskEffect(
    context: Context,
    resources: Resources,
    inpaintMaskPathState: MutableState<String?>,
    inpaintWorkspaceState: MutableState<InpaintWorkspace?>,
    showInpaintMaskEditorState: MutableState<Boolean>,
    pendingAutoMaskPolarityState: MutableState<InpaintAutoMaskPolarity?>,
    pendingAutoMaskGenerationState: MutableState<ImageGenSourceSelectionGeneration?>,
    sourceSelectionGenerationState: MutableState<ImageGenSourceSelectionGeneration>,
    backgroundRemovalState: OnnxBackgroundRemovalState,
    beginImagePreparation: (Boolean) -> ImageGenSourceSelectionGeneration,
    finishImagePreparation: () -> Unit,
    isCurrentSelection: (ImageGenSourceSelectionGeneration) -> Boolean
) {
    var inpaintMaskPath by inpaintMaskPathState
    var inpaintWorkspace by inpaintWorkspaceState
    var showInpaintMaskEditor by showInpaintMaskEditorState
    var pendingAutoMaskPolarity by pendingAutoMaskPolarityState
    var pendingAutoMaskGeneration by pendingAutoMaskGenerationState
    var sourceSelectionGeneration by sourceSelectionGenerationState
    LaunchedEffect(backgroundRemovalState, pendingAutoMaskPolarity, pendingAutoMaskGeneration, inpaintWorkspace, sourceSelectionGeneration) {
        val polarity = pendingAutoMaskPolarity ?: return@LaunchedEffect
        val workspace = inpaintWorkspace ?: return@LaunchedEffect
        val generation = pendingAutoMaskGeneration ?: return@LaunchedEffect
        if (!isCurrentSelection(generation)) return@LaunchedEffect
        when (val state = backgroundRemovalState) {
            is OnnxBackgroundRemovalState.Complete -> {
                val outputFile = state.outputPaths.lastOrNull()?.let(::File)
                val maskFile = outputFile
                    ?.let(OnnxBackgroundRemovalStorage::readMetadata)
                    ?.maskPath
                    ?.let(::File)
                    ?.takeIf { it.isFile && it.canRead() }
                beginImagePreparation(false)
                try {
                    val foreground = readForegroundMaskExport(
                        maskFile ?: error(resources.getString(R.string.imagegen_inpaint_auto_mask_missing))
                    )
                    val raster = foregroundMaskToInpaintRaster(
                        foregroundMask = foreground,
                        targetWidth = workspace.canvasWidth,
                        targetHeight = workspace.canvasHeight,
                        polarity = polarity
                    )
                    val savedWorkspace = InpaintWorkspaceManager.saveMask(
                        workspace = workspace,
                        raster = raster,
                        provenance = if (polarity == InpaintAutoMaskPolarity.AUTO_SUBJECT) {
                            InpaintMaskProvenance.AUTO_SUBJECT
                        } else {
                            InpaintMaskProvenance.AUTO_BACKGROUND
                        }
                    )
                    if (!isCurrentSelection(generation) || inpaintWorkspace?.id != workspace.id) {
                        withContext(Dispatchers.IO) { InpaintWorkspaceManager.delete(savedWorkspace) }
                    } else {
                        inpaintWorkspace = savedWorkspace
                        inpaintMaskPath = savedWorkspace.maskPath
                        pendingAutoMaskPolarity = null
                        pendingAutoMaskGeneration = null
                        showInpaintMaskEditor = true
                    }
                } catch (failure: CancellationException) {
                    if (!isCurrentSelection(generation)) {
                        withContext(NonCancellable + Dispatchers.IO) { InpaintWorkspaceManager.delete(workspace) }
                    }
                    throw failure
                } catch (failure: Exception) {
                    if (isCurrentSelection(generation)) {
                        pendingAutoMaskPolarity = null
                        pendingAutoMaskGeneration = null
                        android.widget.Toast.makeText(
                            context,
                            failure.message ?: resources.getString(R.string.error_generic),
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    }
                } finally {
                    finishImagePreparation()
                    outputFile?.let(OnnxBackgroundRemovalStorage::deleteImageWithMetadata)
                }
            }
            is OnnxBackgroundRemovalState.Error -> {
                if (isCurrentSelection(generation)) {
                    pendingAutoMaskPolarity = null
                    pendingAutoMaskGeneration = null
                }
                android.widget.Toast.makeText(context, state.message, android.widget.Toast.LENGTH_LONG).show()
            }
            else -> Unit
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ImageGenSharedImageEffect(
    context: Context,
    selectedModeState: MutableIntState,
    selectedImageUriState: MutableState<Uri?>,
    selectedImagePathState: MutableState<String?>,
    imageResolutionState: MutableState<Pair<Int, Int>?>,
    inpaintMaskPathState: MutableState<String?>,
    inpaintWorkspaceState: MutableState<InpaintWorkspace?>,
    showInpaintMaskEditorState: MutableState<Boolean>,
    pendingFullInpaintMaskState: MutableState<InpaintMaskRaster?>,
    pendingAutoMaskPolarityState: MutableState<InpaintAutoMaskPolarity?>,
    pendingAutoMaskGenerationState: MutableState<ImageGenSourceSelectionGeneration?>,
    imagePreparationScope: CoroutineScope,
    beginImagePreparation: (Boolean) -> ImageGenSourceSelectionGeneration,
    finishImagePreparation: () -> Unit,
    isCurrentSelection: (ImageGenSourceSelectionGeneration) -> Boolean
) {
    var selectedMode by selectedModeState
    var selectedImageUri by selectedImageUriState
    var selectedImagePath by selectedImagePathState
    var imageResolution by imageResolutionState
    var inpaintMaskPath by inpaintMaskPathState
    var inpaintWorkspace by inpaintWorkspaceState
    var showInpaintMaskEditor by showInpaintMaskEditorState
    var pendingFullInpaintMask by pendingFullInpaintMaskState
    var pendingAutoMaskPolarity by pendingAutoMaskPolarityState
    var pendingAutoMaskGeneration by pendingAutoMaskGenerationState
    LaunchedEffect(Unit) {
        val pendingFile = com.example.llamadroid.data.SharedFileHolder.consumeFor(
            com.example.llamadroid.data.SharedFileTarget.IMAGE_GENERATION
        )
        if (pendingFile != null && pendingFile.mimeType.startsWith("image/")) {
            val generation = beginImagePreparation(true)
            try {
                val targetMode = resolveInitialImageGenMode(pendingFile.targetScreen)
                selectedMode = targetMode
                GenerationDiagnosticsStore.recordBreadcrumb(
                    source = IMAGE_GEN_UI_DIAGNOSTIC_SOURCE,
                    mode = when (targetMode) {
                        1 -> SDMode.IMG2IMG.name
                        2 -> SDMode.UPSCALE.name
                        else -> SDMode.TXT2IMG.name
                    },
                    event = "shared_image_prepare_started",
                    details = "targetScreen=${pendingFile.targetScreen}"
                )
                val preparedImage = prepareImageInputForMode(
                    context = context,
                    uri = pendingFile.uri,
                    targetMode = targetMode,
                    tempFileName = "shared_input_image.png"
                )
                if (isCurrentSelection(generation)) {
                    val previousWorkspace = inpaintWorkspace
                    preparedImage?.let {
                        imageResolution = it.resolution
                        selectedImagePath = it.path
                        selectedImageUri = pendingFile.uri
                        inpaintWorkspace = null
                        inpaintMaskPath = null
                        pendingFullInpaintMask = null
                        pendingAutoMaskPolarity = null
                        pendingAutoMaskGeneration = null
                        showInpaintMaskEditor = false
                    }
                    if (previousWorkspace != null) {
                        imagePreparationScope.launch(Dispatchers.IO) {
                            InpaintWorkspaceManager.delete(previousWorkspace)
                        }
                    }
                }
                GenerationDiagnosticsStore.recordBreadcrumb(
                    source = IMAGE_GEN_UI_DIAGNOSTIC_SOURCE,
                    mode = when (targetMode) {
                        1 -> SDMode.IMG2IMG.name
                        2 -> SDMode.UPSCALE.name
                        else -> SDMode.TXT2IMG.name
                    },
                    event = "shared_image_prepare_finished",
                    details = "prepared=${preparedImage != null}"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("ImageGenScreen", "Failed to load shared image: ${e.message}")
            } finally {
                finishImagePreparation()
            }
        }
    }
}
