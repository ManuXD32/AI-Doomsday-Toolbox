package com.example.llamadroid.ui.ai

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ImageGenGalleryPane(
    modifier: Modifier = Modifier,
    galleryFilterState: MutableIntState,
    gallerySourceFilterState: MutableIntState,
    serverImagePathSet: Set<String>,
    fullscreenImageState: MutableState<File?>,
    galleryImages: List<File>,
    recordPaneRendered: (String) -> Unit
) {
    var galleryFilter by galleryFilterState
    var gallerySourceFilter by gallerySourceFilterState
    var fullscreenImage by fullscreenImageState
    LaunchedEffect(Unit) {
        recordPaneRendered("gallery")
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
    ) {
        val filterLabels = listOf(
            stringResource(R.string.imagegen_gallery_all),
            stringResource(R.string.imagegen_mode_txt2img),
            stringResource(R.string.imagegen_mode_img2img),
            stringResource(R.string.imagegen_mode_upscale),
            stringResource(R.string.notes_type_workflow)
        )
        val galleryFilterRowState = rememberLazyListState()
        LaunchedEffect(galleryFilter) {
            galleryFilterRowState.animateScrollToItem(galleryFilter.coerceIn(filterLabels.indices))
        }
        LazyRow(
            state = galleryFilterRowState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(end = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filterLabels.size) { index ->
                FilterChip(
                    selected = galleryFilter == index,
                    onClick = { galleryFilter = index },
                    label = {
                        Text(
                            filterLabels[index],
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        val sourceLabels = listOf(
            stringResource(R.string.ai_servers_gallery_source_all),
            stringResource(R.string.ai_servers_gallery_source_app),
            stringResource(R.string.ai_servers_gallery_source_server)
        )
        val gallerySourceRowState = rememberLazyListState()
        LaunchedEffect(gallerySourceFilter) {
            gallerySourceRowState.animateScrollToItem(gallerySourceFilter.coerceIn(sourceLabels.indices))
        }
        LazyRow(
            state = gallerySourceRowState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(end = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(sourceLabels.size) { index ->
                FilterChip(
                    selected = gallerySourceFilter == index,
                    onClick = { gallerySourceFilter = index },
                    label = {
                        Text(
                            sourceLabels[index],
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        val filteredImages = remember(galleryImages, galleryFilter, gallerySourceFilter, serverImagePathSet) {
            val modeFiltered = when (galleryFilter) {
                1 -> galleryImages.filter { it.parentFile?.name == "txt2img" }
                2 -> galleryImages.filter { it.parentFile?.name == "img2img" }
                3 -> galleryImages.filter { it.parentFile?.name == "upscaled" }
                4 -> galleryImages.filter { it.parentFile?.name == "workflow" }
                else -> galleryImages
            }
            when (gallerySourceFilter) {
                1 -> modeFiltered.filterNot { it.absolutePath in serverImagePathSet }
                2 -> modeFiltered.filter { it.absolutePath in serverImagePathSet }
                else -> modeFiltered
            }
        }

        if (filteredImages.isEmpty()) {
            AppStatePanel(
                kind = AppStateKind.Empty,
                title = stringResource(R.string.soft_studio_empty_title),
                message = if (galleryFilter == 0) {
                    stringResource(R.string.imagegen_gallery_empty)
                } else {
                    stringResource(
                        R.string.imagegen_gallery_empty_filter,
                        filterLabels[galleryFilter]
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(
                    items = filteredImages,
                    key = { it.absolutePath }
                ) { imageFile ->
                    val bitmap by rememberPreviewImageBitmap(imageFile.absolutePath)
                    val typeBadge = when (imageFile.parentFile?.name) {
                        "txt2img" -> Icons.Default.Create
                        "img2img" -> Icons.Default.Refresh
                        "upscaled" -> Icons.Default.KeyboardArrowUp
                        "workflow" -> Icons.Default.AccountTree
                        else -> null
                    }

                    val imageDescription = stringResource(
                        R.string.soft_studio_generated_image_description, imageFile.name
                    )
                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .semantics { contentDescription = imageDescription }
                            .clickable { fullscreenImage = imageFile }
                    ) {
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap!!,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    strokeWidth = 2.dp
                                )
                            }
                        }
                        typeBadge?.let { badgeIcon ->
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(4.dp),
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)
                            ) {
                                Icon(
                                    imageVector = badgeIcon,
                                    contentDescription = null,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
