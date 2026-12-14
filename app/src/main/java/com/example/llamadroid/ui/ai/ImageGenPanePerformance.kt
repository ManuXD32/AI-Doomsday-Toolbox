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
internal fun ImageGenPerformanceGroup(
    settingsRepo: SettingsRepository,
    sdVaeTiling: Boolean,
    sdVaeTileOverlap: Float,
    sdVaeTileSize: String,
    sdVaeRelativeTileSize: String,
    selectedMode: Int,
    flowShiftTextState: MutableState<String>,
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
    selectedQuantTypeState: MutableState<String>,
    selectedModelPath: String?,
    selectedPipeline: SdPipelineResolution?,
    selectedFamilySpec: SdModelFamilySpec?,
    stepsState: MutableIntState,
    cacheModeState: MutableState<SdCacheMode?>,
    cacheOptionState: MutableState<String>,
    scmMaskState: MutableState<String>,
    scmPolicyState: MutableState<SdCacheScmPolicy?>,
    manualCommandFlagsState: MutableState<String>
) {
    var flowShiftText by flowShiftTextState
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
    var selectedQuantType by selectedQuantTypeState
    var steps by stepsState
    var cacheMode by cacheModeState
    var cacheOption by cacheOptionState
    var scmMask by scmMaskState
    var scmPolicy by scmPolicyState
    var manualCommandFlags by manualCommandFlagsState
    AppAdvancedSection(title = stringResource(R.string.ui_redesign_gen_group_performance)) {
    if (selectedMode != 2 && selectedModelPath != null && selectedPipeline?.mainLayout == SdMainLayout.FULL_MODEL) {
        Spacer(modifier = Modifier.height(12.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    stringResource(R.string.imagegen_quantization_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("none", "f16", "q8_0", "q4_0").forEach { type ->
                        FilterChip(
                            selected = selectedQuantType == (if (type == "none") "" else type),
                            onClick = { selectedQuantType = if (type == "none") "" else type },
                            label = { Text(type.uppercase()) }
                        )
                    }
                }

                if (selectedQuantType.isNotBlank()) {
                    Text(
                        stringResource(R.string.imagegen_quant_desc, selectedQuantType),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
    if (selectedMode != 2 && selectedFamilySpec != null) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    stringResource(R.string.imagegen_runtime_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                )
                Text(
                    stringResource(R.string.imagegen_runtime_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(12.dp))
                LabeledSwitchRow(
                    label = stringResource(R.string.imagegen_vae_tiling),
                    checked = sdVaeTiling,
                    onCheckedChange = { settingsRepo.setSdVaeTiling(it) }
                )

                if (sdVaeTiling) {
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = sdVaeTileSize,
                        onValueChange = { settingsRepo.setSdVaeTileSize(it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.imagegen_tile_size)) },
                        placeholder = { Text("32x32") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        stringResource(
                            R.string.imagegen_tile_overlap_value,
                            String.format(Locale.US, "%.2f", sdVaeTileOverlap)
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Slider(
                        value = sdVaeTileOverlap,
                        onValueChange = { settingsRepo.setSdVaeTileOverlap(it) },
                        valueRange = 0f..0.9f,
                        steps = 8
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = sdVaeRelativeTileSize,
                        onValueChange = { settingsRepo.setSdVaeRelativeTileSize(it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.imagegen_relative_tile_size)) },
                        placeholder = { Text("0.5") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(12.dp)
                    )
                }

                if (selectedFamilySpec.supportsFlowShift) {
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = flowShiftText,
                        onValueChange = { flowShiftText = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.imagegen_flow_shift_label)) },
                        placeholder = { Text("3.0") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(12.dp)
                    )
                }

                if (selectedFamilySpec.supportsDiffusionFa) {
                    Spacer(modifier = Modifier.height(12.dp))
                    LabeledSwitchRow(
                        label = stringResource(R.string.imagegen_diffusion_fa_label),
                        checked = diffusionFaEnabled,
                        onCheckedChange = { diffusionFaEnabled = it }
                    )
                }

                acceleratorPlacement?.let { accelerator ->
                    Spacer(modifier = Modifier.height(12.dp))
                    SdBackendPlacementControls(
                        accelerator = accelerator,
                        textEncoder = textEncoderPlacement,
                        diffusion = diffusionPlacement,
                        vae = vaePlacement,
                        onTextEncoderChange = { textEncoderPlacement = it },
                        onDiffusionChange = { diffusionPlacement = it },
                        onVaeChange = { vaePlacement = it; vaePlacementExplicit = true }
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                LabeledSwitchRow(
                    label = stringResource(R.string.imagegen_diffusion_conv_direct_label),
                    checked = diffusionConvDirectEnabled,
                    onCheckedChange = { diffusionConvDirectEnabled = it }
                )

                if (selectedFamilySpec.supportsMmap) {
                    Spacer(modifier = Modifier.height(12.dp))
                    LabeledSwitchRow(
                        label = stringResource(R.string.imagegen_mmap_label),
                        checked = mmapEnabled,
                        onCheckedChange = { mmapEnabled = it }
                    )
                }

                if (selectedFamilySpec.supportsVaeConvDirect) {
                    Spacer(modifier = Modifier.height(12.dp))
                    LabeledSwitchRow(
                        label = stringResource(R.string.imagegen_vae_conv_direct_label),
                        checked = vaeConvDirectEnabled,
                        onCheckedChange = { vaeConvDirectEnabled = it }
                    )
                }

                if (selectedFamilySpec.supportsQwenImageZeroCondT) {
                    Spacer(modifier = Modifier.height(12.dp))
                    LabeledSwitchRow(
                        label = stringResource(R.string.imagegen_qwen_zero_cond_t_label),
                        checked = qwenImageZeroCondTEnabled,
                        onCheckedChange = { qwenImageZeroCondTEnabled = it }
                    )
                }

                if (selectedFamilySpec.supportsChromaDisableDitMask) {
                    Spacer(modifier = Modifier.height(12.dp))
                    LabeledSwitchRow(
                        label = stringResource(R.string.imagegen_chroma_disable_dit_mask_label),
                        checked = chromaDisableDitMaskEnabled,
                        onCheckedChange = { chromaDisableDitMaskEnabled = it }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
    GenerationCachingCard(
        title = stringResource(R.string.gen_cache_title),
        cacheMode = if (selectedMode == 2) null else cacheMode,
        onCacheModeChange = { cacheMode = it },
        cacheOption = if (selectedMode == 2) "" else cacheOption,
        onCacheOptionChange = { cacheOption = it },
        scmPolicy = if (selectedMode == 2) null else scmPolicy,
        onScmPolicyChange = { scmPolicy = it },
        scmMask = if (selectedMode == 2) "" else scmMask,
        onScmMaskChange = { scmMask = it },
        guidanceFamily = when {
            selectedMode == 2 -> null
            selectedFamilySpec?.cacheArchitecture == SdCacheArchitecture.DIT -> GenerationCacheGuidanceFamily.DIT
            else -> GenerationCacheGuidanceFamily.UNET
        },
        enabled = selectedMode != 2,
        disabledMessage = stringResource(R.string.gen_cache_disabled_for_upscale)
    )
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        stringResource(R.string.sd_manual_flags_label),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Text(
                        stringResource(R.string.sd_manual_flags_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = manualCommandFlags,
                        onValueChange = { manualCommandFlags = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.sd_manual_flags_label)) },
                        placeholder = { Text(stringResource(R.string.sd_manual_flags_hint)) },
                        minLines = 2,
                        shape = RoundedCornerShape(12.dp)
                    )
                }
            }
        }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ImageGenRunStateBlock(
    navController: NavController,
    selectedMode: Int,
    imagePicker: ManagedActivityResultLauncher<String, Uri?>,
    openInpaintMaskEditor: () -> Unit,
    isGenerating: Boolean,
    imageInputBusy: Boolean,
    imageGenReadiness: ImageGenReadiness
) {

    if (!isGenerating) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!imageGenReadiness.isReady) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(R.string.imagegen_readiness_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    imageGenReadiness.issues.forEach { issue ->
                        Text(
                            "• " + stringResource(
                                imageGenReadinessMessageRes(issue, selectedMode == IMAGE_GEN_MODE_ADETAILER)
                            ),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (ImageGenReadinessIssue.SOURCE_IMAGE in imageGenReadiness.issues) {
                            TextButton(
                                onClick = { imagePicker.launch("image/*") },
                                enabled = !imageInputBusy
                            ) {
                                Text(stringResource(R.string.imagegen_fix_choose_image))
                            }
                        }
                        if (ImageGenReadinessIssue.MASK in imageGenReadiness.issues) {
                            TextButton(onClick = openInpaintMaskEditor) {
                                Text(stringResource(R.string.imagegen_inpaint_draw_mask))
                            }
                        }
                        if (ImageGenReadinessIssue.DETECTOR in imageGenReadiness.issues) {
                            TextButton(onClick = { navController.navigate(Screen.SDModels.createRoute("ADETAILER")) }) {
                                Text(stringResource(R.string.imagegen_adetailer_install_detector))
                            }
                        }
                        if (ImageGenReadinessIssue.MODEL in imageGenReadiness.issues ||
                            ImageGenReadinessIssue.REQUIRED_COMPONENTS in imageGenReadiness.issues
                        ) {
                            TextButton(onClick = { navController.navigate(Screen.SDModels.route) }) {
                                Text(stringResource(R.string.imagegen_fix_models))
                            }
                        }
                    }
                }
            }
        }
    }
    }
}
