package com.example.llamadroid.ui.ai

import androidx.activity.compose.ManagedActivityResultLauncher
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
internal fun ImageGenQwenReferenceImagesCard(
    context: Context,
    selectedMode: Int,
    selectedImagePath: String?,
    selectedReferenceImagePathsState: MutableState<List<String>>,
    referencePicker: ManagedActivityResultLauncher<String, List<Uri>>,
    imageInputBusy: Boolean
) {
    var selectedReferenceImagePaths by selectedReferenceImagePathsState
    val hasBaseReference = selectedImagePath?.let { File(it).isFile && File(it).canRead() } == true
    val totalReferenceCount = (if (hasBaseReference) 1 else 0) + selectedReferenceImagePaths.size
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.imagegen_reference_images_title),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    pluralStringResource(
                        R.plurals.imagegen_reference_images_count,
                        totalReferenceCount,
                        totalReferenceCount,
                        MAX_IMAGE_GEN_REFERENCE_IMAGES
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                stringResource(R.string.imagegen_reference_images_order_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                stringResource(R.string.imagegen_reference_image_size_limit),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (selectedMode == IMAGE_GEN_MODE_INPAINT) {
                Text(
                    stringResource(R.string.imagegen_qwen_inpaint_mask_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
            OutlinedButton(
                onClick = { referencePicker.launch("image/*") },
                enabled = !imageInputBusy &&
                    selectedReferenceImagePaths.size < MAX_IMAGE_GEN_REFERENCE_IMAGES - 1,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.imagegen_reference_images_add),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            selectedReferenceImagePaths.forEachIndexed { index, path ->
                key(path) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val bitmap by rememberPreviewImageBitmap(path)
                        bitmap?.let { thumbnail ->
                            Image(
                                bitmap = thumbnail,
                                contentDescription = stringResource(
                                    R.string.imagegen_reference_image_description,
                                    index + 2
                                ),
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(6.dp)),
                                contentScale = ContentScale.Crop
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            File(path).name,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        IconButton(
                            enabled = !imageInputBusy && index > 0,
                            onClick = {
                                val reordered = selectedReferenceImagePaths.toMutableList()
                                val moved = reordered.removeAt(index)
                                reordered.add(index - 1, moved)
                                selectedReferenceImagePaths = reordered
                            }
                        ) {
                            Icon(
                                Icons.Default.ArrowUpward,
                                contentDescription = stringResource(R.string.imagegen_reference_image_move_up)
                            )
                        }
                        IconButton(
                            enabled = !imageInputBusy &&
                                index < selectedReferenceImagePaths.lastIndex,
                            onClick = {
                                val reordered = selectedReferenceImagePaths.toMutableList()
                                val moved = reordered.removeAt(index)
                                reordered.add(index + 1, moved)
                                selectedReferenceImagePaths = reordered
                            }
                        ) {
                            Icon(
                                Icons.Default.ArrowDownward,
                                contentDescription = stringResource(R.string.imagegen_reference_image_move_down)
                            )
                        }
                        IconButton(
                            enabled = !imageInputBusy,
                            onClick = {
                                selectedReferenceImagePaths = selectedReferenceImagePaths.filterNot { it == path }
                                ImageGenReferenceStore.deleteOwned(context, path)
                            }
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = stringResource(R.string.imagegen_reference_image_remove)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ImageGenStyleAdaptersGroup(
    navController: NavController,
    clipVisionModels: List<ModelEntity>,
    selectedMode: Int,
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
    strength: Float,
    selectedFamilySpec: SdModelFamilySpec?,
    compatibleControlNetModels: List<ModelEntity>,
    compatibleLoraModels: List<ModelEntity>,
    compatibleTextualInversionModels: List<ModelEntity>,
    compatibleClipVisionModels: List<ModelEntity>,
    compatibleIpAdapterModels: List<ModelEntity>,
    supportsIpAdapter: Boolean,
    supportsLora: Boolean,
    errorMessageState: MutableState<String?>
) {
    var loraStrength by loraStrengthState
    var errorMessage by errorMessageState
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
    var selectedLoraApplyMode by selectedLoraApplyModeState
    var loraStack by loraStackState
    var textualInversionEnabled by textualInversionEnabledState
    var selectedTextualInversionPath by selectedTextualInversionPathState
    AppAdvancedSection(title = stringResource(R.string.ui_redesign_gen_group_style)) {
        if (selectedMode != 2 && (compatibleControlNetModels.isNotEmpty() || supportsLora)) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                stringResource(R.string.imagegen_adapters_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
            )
            Text(
                stringResource(R.string.imagegen_adapters_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (selectedMode == 1 && compatibleControlNetModels.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                LabeledSwitchRow(
                    label = componentRoleLabel(SdComponentRole.CONTROLNET),
                    checked = controlNetEnabled,
                    onCheckedChange = {
                        controlNetEnabled = it
                        if (!it) {
                            selectedControlNetPath = null
                        }
                    }
                )
                if (controlNetEnabled) {
                    Spacer(modifier = Modifier.height(8.dp))
                    SdComponentPickerField(
                        label = componentRoleLabel(SdComponentRole.CONTROLNET),
                        models = compatibleControlNetModels,
                        selectedPath = selectedControlNetPath,
                        onSelectionChange = { selectedControlNetPath = it },
                        allowNone = false,
                        emptyMessage = stringResource(R.string.imagegen_no_controlnet)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SliderWithInput(
                        value = controlStrength,
                        onValueChange = { controlStrength = it },
                        valueRange = 0f..1.5f,
                        label = stringResource(R.string.imagegen_control_strength_label),
                        decimalPlaces = 2
                    )
                }
            }

            if (supportsLora) {
                Spacer(modifier = Modifier.height(12.dp))
                if (compatibleLoraModels.isEmpty()) {
                    // Keep the LoRA affordance visible even before the
                    // first adapter is imported. A switch with no
                    // selectable value would otherwise look broken and
                    // silently leave the run without a LoRA.
                    Text(
                        stringResource(R.string.imagegen_no_lora),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { navController.navigate(Screen.SDModels.route) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.imagegen_manage_lora),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    LabeledSwitchRow(
                        label = componentRoleLabel(SdComponentRole.LORA),
                        checked = loraEnabled,
                        onCheckedChange = {
                            loraEnabled = it
                            if (!it) {
                                selectedLoraPath = null
                                selectedLoraApplyMode = null
                                loraStack = emptyList()
                            } else if (loraStack.isEmpty()) {
                                compatibleLoraModels.firstOrNull()?.let { model ->
                                    selectedLoraPath = model.path
                                    loraStack = listOf(SdLoraSpec(model.path, loraStrength))
                                }
                            }
                        }
                    )
                }
                if (compatibleLoraModels.isNotEmpty() && loraEnabled) {
                    Spacer(modifier = Modifier.height(8.dp))
                    if (loraStack.isEmpty()) {
                        Text(stringResource(R.string.imagegen_lora_none_selected))
                    }
                    loraStack.forEachIndexed { index, item ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            )
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        stringResource(R.string.imagegen_lora_item, index + 1),
                                        style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    IconButton(
                                        onClick = {
                                            if (index > 0) {
                                                val reordered = loraStack.toMutableList()
                                                val moved = reordered.removeAt(index)
                                                reordered.add(index - 1, moved)
                                                loraStack = reordered
                                                selectedLoraPath = reordered.firstOrNull()?.path
                                            }
                                        },
                                        enabled = index > 0
                                    ) {
                                        Icon(
                                            Icons.Default.KeyboardArrowUp,
                                            contentDescription = stringResource(R.string.imagegen_lora_move_up)
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            if (index < loraStack.lastIndex) {
                                                val reordered = loraStack.toMutableList()
                                                val moved = reordered.removeAt(index)
                                                reordered.add(index + 1, moved)
                                                loraStack = reordered
                                                selectedLoraPath = reordered.firstOrNull()?.path
                                            }
                                        },
                                        enabled = index < loraStack.lastIndex
                                    ) {
                                        Icon(
                                            Icons.Default.KeyboardArrowDown,
                                            contentDescription = stringResource(R.string.imagegen_lora_move_down)
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            loraStack = loraStack.filterIndexed { itemIndex, _ -> itemIndex != index }
                                            selectedLoraPath = loraStack.firstOrNull()?.path
                                        }
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.imagegen_lora_remove))
                                    }
                                }
                                SdComponentPickerField(
                                    label = componentRoleLabel(SdComponentRole.LORA),
                                    models = compatibleLoraModels,
                                    selectedPath = item.path,
                                    onSelectionChange = { path ->
                                        path?.let {
                                            loraStack = loraStack.mapIndexed { itemIndex, current ->
                                                if (itemIndex == index) current.copy(path = it) else current
                                            }
                                            if (index == 0) selectedLoraPath = it
                                        }
                                    },
                                    allowNone = false,
                                    emptyMessage = stringResource(R.string.imagegen_no_lora)
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                SliderWithInput(
                                    value = item.strength,
                                    onValueChange = { strengthValue ->
                                        loraStack = loraStack.mapIndexed { itemIndex, current ->
                                            if (itemIndex == index) current.copy(strength = strengthValue) else current
                                        }
                                        if (index == 0) loraStrength = strengthValue
                                    },
                                    valueRange = -4f..4f,
                                    label = stringResource(R.string.imagegen_lora_strength_label),
                                    decimalPlaces = 2
                                )
                            }
                        }
                        if (index < loraStack.lastIndex) Spacer(modifier = Modifier.height(8.dp))
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            compatibleLoraModels.firstOrNull { model -> loraStack.none { it.path == model.path } }?.let { model ->
                                loraStack = loraStack + SdLoraSpec(model.path, 1.0f)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = compatibleLoraModels.any { model -> loraStack.none { it.path == model.path } }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.imagegen_lora_add))
                    }
                    if (selectedFamilySpec?.supportsLoraApplyMode == true) {
                        Spacer(modifier = Modifier.height(12.dp))
                        var loraApplyExpanded by remember { mutableStateOf(false) }
                        ExposedDropdownMenuBox(
                            expanded = loraApplyExpanded,
                            onExpandedChange = { loraApplyExpanded = !loraApplyExpanded }
                        ) {
                            OutlinedTextField(
                                value = selectedLoraApplyMode?.cliName
                                    ?: stringResource(R.string.imagegen_lora_apply_mode_default),
                                onValueChange = {},
                                readOnly = true,
                                modifier = Modifier.fillMaxWidth().menuAnchor(),
                                label = { Text(stringResource(R.string.imagegen_lora_apply_mode_label)) },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = loraApplyExpanded)
                                },
                                shape = RoundedCornerShape(12.dp)
                            )
                            ExposedDropdownMenu(
                                expanded = loraApplyExpanded,
                                onDismissRequest = { loraApplyExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.imagegen_lora_apply_mode_default)) },
                                    onClick = {
                                        selectedLoraApplyMode = null
                                        loraApplyExpanded = false
                                    }
                                )
                                SdLoraApplyMode.entries.forEach { mode ->
                                    DropdownMenuItem(
                                        text = { Text(mode.cliName) },
                                        onClick = {
                                            selectedLoraApplyMode = mode
                                            loraApplyExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (compatibleTextualInversionModels.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                LabeledSwitchRow(
                    label = stringResource(
                        R.string.imagegen_textual_inversion
                    ),
                    checked = textualInversionEnabled,
                    onCheckedChange = {
                        textualInversionEnabled = it
                        if (!it) {
                            selectedTextualInversionPath = null
                        }
                    }
                )
                if (textualInversionEnabled) {
                    Spacer(modifier = Modifier.height(8.dp))
                    SdComponentPickerField(
                        label = stringResource(
                            R.string.imagegen_textual_inversion
                        ),
                        models = compatibleTextualInversionModels,
                        selectedPath = selectedTextualInversionPath,
                        onSelectionChange = {
                            selectedTextualInversionPath = it
                        },
                        allowNone = false,
                        emptyMessage = stringResource(
                            R.string.imagegen_no_textual_inversion
                        )
                    )
                }
            }
        }
    }
        }
        if (selectedMode !in setOf(IMAGE_GEN_MODE_UPSCALE, IMAGE_GEN_MODE_INPAINT, IMAGE_GEN_MODE_ADETAILER)) {
                SdIpAdapterCard(
                    supported = supportsIpAdapter,
                    enabled = ipAdapterEnabled,
                    onEnabledChange = { ipAdapterEnabled = it; if (!it) errorMessage = null },
                    adapterModels = compatibleIpAdapterModels,
                    clipVisionModels = compatibleClipVisionModels,
                    selectedAdapterPath = selectedIpAdapterPath,
                    onAdapterPathChange = { selectedIpAdapterPath = it },
                    selectedClipVisionPath = selectedClipVisionPath,
                    onClipVisionPathChange = { selectedClipVisionPath = it },
                    referenceImagePath = ipAdapterReferencePath,
                    onReferenceImagePathChange = { ipAdapterReferencePath = it },
                    strength = ipAdapterStrength,
                    onStrengthChange = { ipAdapterStrength = it },
                    onClearConfiguration = {
                        ipAdapterEnabled = false
                        selectedIpAdapterPath = null
                        selectedClipVisionPath = null
                        ipAdapterReferencePath = null
                        ipAdapterStrength = SdIpAdapterDraftState.DEFAULT_STRENGTH
                    },
                    onOpenModels = {
                        navController.navigate(Screen.SDModels.route)
                    }
                )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ImageGenModelComponentsGroup(
    navController: NavController,
    context: Context,
    selectedMode: Int,
    selectedVaePathState: MutableState<String?>,
    selectedTaePathState: MutableState<String?>,
    selectedClipLPathState: MutableState<String?>,
    selectedClipGPathState: MutableState<String?>,
    selectedT5xxlPathState: MutableState<String?>,
    selectedLlmPathState: MutableState<String?>,
    selectedLlmVisionPathState: MutableState<String?>,
    selectedPhotoMakerPathState: MutableState<String?>,
    dglOptionsState: MutableState<SdDglImageOptions>,
    controlNetEnabled: Boolean,
    selectedMainModel: ModelEntity?,
    selectedInspection: SdArtifactInspection?,
    selectedFamily: SdModelFamily?,
    selectedVariant: String?,
    selectedPipeline: SdPipelineResolution?,
    selectedFamilySpec: SdModelFamilySpec?,
    componentRoles: List<SdComponentRole>,
    requiredComponentRoles: Set<SdComponentRole>,
    compatibleVaeModels: List<ModelEntity>,
    compatibleTaeModels: List<ModelEntity>,
    compatibleClipLModels: List<ModelEntity>,
    compatibleClipGModels: List<ModelEntity>,
    compatibleT5xxlModels: List<ModelEntity>,
    compatibleLlmModels: List<ModelEntity>,
    compatibleLlmVisionModels: List<ModelEntity>,
    compatiblePhotoMakerModels: List<ModelEntity>,
    missingRequiredComponents: List<SdComponentRole>,
    imageGenReadiness: ImageGenReadiness
) {
    var selectedVaePath by selectedVaePathState
    var selectedTaePath by selectedTaePathState
    var selectedClipLPath by selectedClipLPathState
    var selectedClipGPath by selectedClipGPathState
    var selectedT5xxlPath by selectedT5xxlPathState
    var selectedLlmPath by selectedLlmPathState
    var selectedLlmVisionPath by selectedLlmVisionPathState
    var selectedPhotoMakerPath by selectedPhotoMakerPathState
    var dglOptions by dglOptionsState
    AppAdvancedSection(title = stringResource(R.string.ui_redesign_gen_group_components)) {
        if (selectedInspection != null) {
        SdGenerationInspectionCard(
            inspection = selectedInspection,
            selectedFamily = selectedFamily,
            isManualOverride = selectedMainModel?.let { model ->
                model.sdFamily != null && model.sdFamily != model.sdDetectedFamily
            } == true
        )
        }
        if (componentRoles.isNotEmpty()) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                stringResource(R.string.imagegen_components_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
            )
            Text(
                stringResource(
                    R.string.imagegen_components_desc,
                    selectedFamily?.storedValue ?: stringResource(R.string.imagegen_select_model)
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (missingRequiredComponents.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        stringResource(
                            R.string.imagegen_missing_components_message,
                            missingRequiredComponents.joinToString(", ") {
                                componentRoleLabel(context, it)
                            }
                        ),
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            componentRoles.filter { it != SdComponentRole.PHOTOMAKER || imageGenPhotoMakerAllowed(selectedMode, controlNetEnabled) }.forEachIndexed { index, role ->
                when (role) {
                    SdComponentRole.VAE -> SdComponentPickerField(
                        label = componentRoleLabel(role),
                        models = compatibleVaeModels,
                        selectedPath = selectedVaePath,
                        onSelectionChange = { selectedVaePath = it },
                        allowNone = role !in requiredComponentRoles,
                        emptyMessage = stringResource(R.string.imagegen_no_vae_installed)
                    )
                    SdComponentRole.TAE -> SdComponentPickerField(
                        label = componentRoleLabel(role),
                        models = compatibleTaeModels,
                        selectedPath = selectedTaePath,
                        onSelectionChange = { selectedTaePath = it },
                        allowNone = role !in requiredComponentRoles,
                        emptyMessage = stringResource(R.string.imagegen_no_tae_installed)
                    )
                    SdComponentRole.CLIP_L -> SdComponentPickerField(
                        label = componentRoleLabel(role),
                        models = compatibleClipLModels,
                        selectedPath = selectedClipLPath,
                        onSelectionChange = { selectedClipLPath = it },
                        allowNone = role !in requiredComponentRoles,
                        emptyMessage = stringResource(R.string.imagegen_no_clip_l)
                    )
                    SdComponentRole.CLIP_G -> SdComponentPickerField(
                        label = componentRoleLabel(role),
                        models = compatibleClipGModels,
                        selectedPath = selectedClipGPath,
                        onSelectionChange = { selectedClipGPath = it },
                        allowNone = role !in requiredComponentRoles,
                        emptyMessage = stringResource(R.string.imagegen_no_clip_g)
                    )
                    SdComponentRole.T5XXL -> SdComponentPickerField(
                        label = componentRoleLabel(role),
                        models = compatibleT5xxlModels,
                        selectedPath = selectedT5xxlPath,
                        onSelectionChange = { selectedT5xxlPath = it },
                        allowNone = role !in requiredComponentRoles,
                        emptyMessage = stringResource(R.string.imagegen_no_t5xxl)
                    )
                    SdComponentRole.LLM -> SdComponentPickerField(
                        label = componentRoleLabel(role),
                        models = compatibleLlmModels,
                        selectedPath = selectedLlmPath,
                        onSelectionChange = { selectedLlmPath = it },
                        allowNone = role !in requiredComponentRoles,
                        emptyMessage = stringResource(R.string.imagegen_no_llm)
                    )
                    SdComponentRole.LLM_VISION -> SdComponentPickerField(
                        label = componentRoleLabel(role),
                        models = compatibleLlmVisionModels,
                        selectedPath = selectedLlmVisionPath,
                        onSelectionChange = { selectedLlmVisionPath = it },
                        allowNone = role !in requiredComponentRoles,
                        emptyMessage = stringResource(R.string.imagegen_no_llm_vision)
                    )
                    SdComponentRole.PHOTOMAKER -> SdComponentPickerField(
                        label = componentRoleLabel(role),
                        models = compatiblePhotoMakerModels,
                        selectedPath = selectedPhotoMakerPath,
                        onSelectionChange = { selectedPhotoMakerPath = it },
                        allowNone = role !in requiredComponentRoles,
                        emptyMessage = stringResource(R.string.imagegen_no_photomaker)
                    )
                    else -> Unit
                }
                if (index != componentRoles.lastIndex) {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }

            val anyRequiredRoleMissingModel = selectedFamilySpec?.requiredRoles?.any { role ->
                when (role) {
                    SdComponentRole.VAE -> compatibleVaeModels.isEmpty()
                    SdComponentRole.TAE -> compatibleTaeModels.isEmpty()
                    SdComponentRole.CLIP_L -> compatibleClipLModels.isEmpty()
                    SdComponentRole.CLIP_G -> compatibleClipGModels.isEmpty()
                    SdComponentRole.T5XXL -> compatibleT5xxlModels.isEmpty()
                    SdComponentRole.LLM -> compatibleLlmModels.isEmpty()
                    SdComponentRole.LLM_VISION -> compatibleLlmVisionModels.isEmpty()
                    SdComponentRole.PHOTOMAKER -> compatiblePhotoMakerModels.isEmpty()
                    else -> false
                }
            } == true
            if (anyRequiredRoleMissingModel) {
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(onClick = { navController.navigate(Screen.SDModels.route) }) {
                    Icon(Icons.Default.Add, null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.imagegen_get_family_components))
                }
            }
        }
    }
        }
        SdDglImageOptionsSection(dglOptions, { dglOptions = it }, selectedPhotoMakerPath != null && imageGenPhotoMakerAllowed(selectedMode, controlNetEnabled), selectedFamily, selectedVariant, selectedPipeline?.mainLayout, imageGenReadiness.otherDglFeatureActive)
    }
}
