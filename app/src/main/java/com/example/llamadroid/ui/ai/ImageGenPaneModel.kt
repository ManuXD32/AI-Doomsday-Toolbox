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
internal fun ImageGenWorkflowPresetCard(
    selectedWorkflowPresetIdState: MutableState<String?>,
    workflowHashVerificationFinished: Boolean,
    applyWorkflowPreset: (SdWorkflowPreset) -> Unit
) {
    var selectedWorkflowPresetId by selectedWorkflowPresetIdState
    val selectedWorkflowPreset = SdWorkflowPresetCatalog.byId(selectedWorkflowPresetId.orEmpty())
    var workflowExpanded by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                stringResource(R.string.sd_workflow_preset_label),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                stringResource(R.string.sd_workflow_preset_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (selectedWorkflowPreset != null && !workflowHashVerificationFinished) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    stringResource(R.string.sd_workflow_hash_verifying),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            ExposedDropdownMenuBox(
                expanded = workflowExpanded,
                onExpandedChange = { workflowExpanded = !workflowExpanded }
            ) {
                OutlinedTextField(
                    value = selectedWorkflowPreset?.let { stringResource(it.bundle.titleRes) }
                        ?: stringResource(R.string.sd_workflow_preset_none),
                    onValueChange = {},
                    readOnly = true,
                    modifier = Modifier.fillMaxWidth().menuAnchor(),
                    maxLines = 1,
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = workflowExpanded) }
                )
                ExposedDropdownMenu(
                    expanded = workflowExpanded,
                    onDismissRequest = { workflowExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sd_workflow_preset_none)) },
                        onClick = {
                            selectedWorkflowPresetId = null
                            workflowExpanded = false
                        }
                    )
                    SdWorkflowPresetCatalog.presets.forEach { preset ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(preset.bundle.titleRes),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            onClick = {
                                applyWorkflowPreset(preset)
                                workflowExpanded = false
                            }
                        )
                    }
                }
            }
            selectedWorkflowPreset?.let { preset ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    stringResource(preset.bundle.descriptionRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ImageGenModelCard(
    navController: NavController,
    settingsRepo: SettingsRepository,
    selectedMode: Int,
    selectedGenerationModelPathState: MutableState<String?>,
    selectedUpscalerModelPathState: MutableState<String?>,
    acceleratorPlacement: String?,
    textEncoderPlacement: String,
    diffusionPlacement: String,
    vaePlacementExplicit: Boolean,
    vaePlacement: String,
    upscaleFactorState: MutableIntState,
    modelsForSelectedMode: List<ModelEntity>,
    selectedActiveModel: ModelEntity?,
    defaultsState: ImageGenDefaultsState,
    applyBundleDefaults: (SdImageDefaults) -> Unit,
    isGenerating: Boolean
) {
    var selectedGenerationModelPath by selectedGenerationModelPathState
    var selectedUpscalerModelPath by selectedUpscalerModelPathState
    var upscaleFactor by upscaleFactorState
    Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
) {
    Column(modifier = Modifier.padding(16.dp)) {
        Text(
            if (selectedMode == 2) {
                stringResource(R.string.imagegen_component_upscaler)
            } else {
                stringResource(R.string.sd_type_diffusion)
            },
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
        )
        Spacer(modifier = Modifier.height(8.dp))

        val modelsToShow = modelsForSelectedMode

        if (modelsToShow.isEmpty()) {
            Text(
                if (selectedMode == 2) stringResource(R.string.imagegen_no_upscalers_installed) else stringResource(R.string.imagegen_no_models_installed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = { navController.navigate(Screen.SDModels.route) }
            ) {
                Icon(Icons.Default.Add, null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (selectedMode == 2) stringResource(R.string.imagegen_get_upscaler_models) else stringResource(R.string.imagegen_get_sd_models))
            }
        } else {
            var expanded by remember { mutableStateOf(false) }
            ExposedDropdownMenuBox(
                expanded = expanded,
                onExpandedChange = { expanded = !expanded }
            ) {
                OutlinedTextField(
                    value = selectedActiveModel?.filename ?: stringResource(R.string.imagegen_select_model),
                    onValueChange = {},
                    readOnly = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(),
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) }
                )
                ExposedDropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    modelsToShow.forEach { model ->
                        DropdownMenuItem(
                            text = { Text(model.filename) },
                            onClick = {
                                expanded = false

                                if (selectedMode == 2) {
                                    selectedUpscalerModelPath = model.path
                                    sdUpscaleFactorFromFilename(model.filename)?.let { upscaleFactor = it }
                                } else {
                                    selectedGenerationModelPath = model.path
                                }
                            }
                        )
                    }
                }
            }
        }
        SdEngineRow(settingsRepo, Modifier.padding(top = 8.dp), enabled = !isGenerating) { navController.navigate("settings_general") }
        SdPlacementSummary(acceleratorPlacement, textEncoderPlacement, diffusionPlacement, com.example.llamadroid.service.SdPlacementPolicy.restoredVaePlacement(vaePlacement, vaePlacementExplicit, acceleratorPlacement))
        if (selectedMode != 2) ImageGenDefaultsChips(defaultsState, applyBundleDefaults)
    }
}
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ImageGenPromptsAndParametersCard(
    context: Context,
    walkthroughTargets: WalkthroughTargets?,
    settingsRepo: SettingsRepository,
    sdMaxCpuRamEnabled: Boolean,
    sdMaxCpuRamGiB: String,
    selectedMode: Int,
    promptState: MutableState<String>,
    negativePromptState: MutableState<String>,
    widthState: MutableIntState,
    heightState: MutableIntState,
    showAdvancedState: MutableState<Boolean>,
    selectedSchedulerState: MutableState<SdScheduler?>,
    adetailerModelPath: String?,
    threadsState: MutableIntState,
    selectedActiveModel: ModelEntity?,
    activeSdParamsModules: Set<SdParamsModule>,
    missingRequiredComponents: List<SdComponentRole>,
    stepsState: MutableIntState,
    cfgScaleState: MutableFloatState,
    seedState: MutableLongState,
    selectedSamplerState: MutableState<SamplingMethod>,
    sdParamsBackendModeState: MutableState<SdParamsBackendMode>,
    sdParamsBackendSpecState: MutableState<String>,
    sdRuntimeBackendModeState: MutableState<SdRuntimeBackendMode>,
    isGenerating: Boolean,
    imageRewriteContext: PromptRewriteContext,
    requiredDimensionMultiple: Int
) {
    var prompt by promptState
    var negativePrompt by negativePromptState
    var width by widthState
    var height by heightState
    var showAdvanced by showAdvancedState
    var selectedScheduler by selectedSchedulerState
    var threads by threadsState
    var steps by stepsState
    var cfgScale by cfgScaleState
    var seed by seedState
    var selectedSampler by selectedSamplerState
    var sdParamsBackendMode by sdParamsBackendModeState
    var sdParamsBackendSpec by sdParamsBackendSpecState
    var sdRuntimeBackendMode by sdRuntimeBackendModeState
    Spacer(modifier = Modifier.height(12.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                stringResource(R.string.imagegen_prompt_label),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
            )
            Spacer(modifier = Modifier.height(8.dp))
            if (missingRequiredComponents.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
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
                        modifier = Modifier.padding(8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .walkthroughTarget("image.prompt")
                    .height(100.dp),
                placeholder = {
                    val promptContext = when {
                        selectedMode == IMAGE_GEN_MODE_INPAINT -> SdWorkflowPromptContext.INPAINT
                        selectedMode == IMAGE_GEN_MODE_ADETAILER -> sdWorkflowPromptContextForDetector(adetailerModelPath)
                        else -> null
                    }
                    val promptText = promptContext?.let { stringResource(sdWorkflowPromptExample(it).positiveRes) }
                        ?: stringResource(R.string.imagegen_prompt_placeholder)
                    Text(promptText, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f))
                },
                shape = RoundedCornerShape(12.dp)
            )
            PromptRewriteRow(
                target = PromptRewriteTarget.POSITIVE,
                text = prompt,
                context = imageRewriteContext,
                enabled = !isGenerating,
                onReplace = { prompt = it }
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        walkthroughTargets?.recordEvent("image.options")
                        showAdvanced = !showAdvanced; com.example.llamadroid.ui.components.advancedSectionExpandedPref(context, "image_gen_advanced", showAdvanced)
                    }
                    .walkthroughTarget("image.options"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.imagegen_advanced_options),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.weight(1f))
                Icon(
                    if (showAdvanced) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    null,
                    tint = MaterialTheme.colorScheme.primary
                )
            }

            if (showAdvanced) {
                Spacer(modifier = Modifier.height(12.dp))

                Text(stringResource(R.string.imagegen_negative_prompt_label), style = MaterialTheme.typography.bodyMedium)
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedTextField(
                    value = negativePrompt,
                    onValueChange = { negativePrompt = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        val promptContext = when {
                            selectedMode == IMAGE_GEN_MODE_INPAINT -> SdWorkflowPromptContext.INPAINT
                            selectedMode == IMAGE_GEN_MODE_ADETAILER -> sdWorkflowPromptContextForDetector(adetailerModelPath)
                            else -> null
                        }
                        val negativeText = promptContext?.let { stringResource(sdWorkflowPromptExample(it).negativeRes) }
                            ?: stringResource(R.string.imagegen_negative_prompt_placeholder)
                        Text(negativeText, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f))
                    },
                    shape = RoundedCornerShape(12.dp)
                )
                PromptRewriteRow(
                    target = PromptRewriteTarget.NEGATIVE,
                    text = negativePrompt,
                    context = imageRewriteContext,
                    positiveForReference = prompt,
                    enabled = !isGenerating,
                    onReplace = { negativePrompt = it }
                )

                Spacer(modifier = Modifier.height(12.dp))

                ImageGenRangedIntInput(
                    value = width,
                    onValueChange = { width = it },
                    range = 256..1024,
                    label = stringResource(R.string.imagegen_width_label)
                )
                Spacer(modifier = Modifier.height(8.dp))
                ImageGenRangedIntInput(
                    value = height,
                    onValueChange = { height = it },
                    range = 256..1024,
                    label = stringResource(R.string.imagegen_height_label)
                )

                if (requiredDimensionMultiple > 8) {
                    Text(
                        stringResource(
                            R.string.imagegen_qwen_dimensions_multiple,
                            requiredDimensionMultiple
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                IntSliderWithInput(
                    value = steps,
                    onValueChange = { steps = it },
                    valueRange = 1..50,
                    label = stringResource(R.string.imagegen_steps_label)
                )
                Spacer(modifier = Modifier.height(8.dp))
                SliderWithInput(
                    value = cfgScale,
                    onValueChange = { cfgScale = it },
                    valueRange = 1f..20f,
                    label = stringResource(R.string.imagegen_cfg_label),
                    decimalPlaces = 1
                )

                Text(stringResource(R.string.imagegen_sampler_label), style = MaterialTheme.typography.bodyMedium)
                Spacer(modifier = Modifier.height(4.dp))
                var samplerExpanded by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(
                    expanded = samplerExpanded,
                    onExpandedChange = { samplerExpanded = !samplerExpanded }
                ) {
                    OutlinedTextField(
                        value = selectedSampler.cliName,
                        onValueChange = {},
                        readOnly = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(),
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = samplerExpanded) }
                    )
                    ExposedDropdownMenu(
                        expanded = samplerExpanded,
                        onDismissRequest = { samplerExpanded = false }
                    ) {
                        SamplingMethod.entries.forEach { sampler ->
                            DropdownMenuItem(
                                text = { Text(sampler.cliName) },
                                onClick = {
                                    selectedSampler = sampler
                                    samplerExpanded = false
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                SdSchedulerPicker(
                    value = selectedScheduler,
                    onValueChange = { selectedScheduler = it },
                    steps = steps
                )

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DraftLongTextField(
                        value = seed,
                        onValueChange = { seed = it },
                        blankValue = -1L,
                        modifier = Modifier.weight(1f),
                        label = { Text(stringResource(R.string.imagegen_seed_label)) },
                        shape = RoundedCornerShape(12.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    IconButton(onClick = { seed = (0..Int.MAX_VALUE).random().toLong() }) {
                        Icon(Icons.Default.Refresh, stringResource(R.string.imagegen_random_seed))
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                IntSliderWithInput(
                    value = if (threads <= 0) 4 else threads,
                    onValueChange = { threads = it },
                    valueRange = 1..16,
                    label = stringResource(R.string.imagegen_threads_label),
                    steps = 14
                )
                Text(
                    stringResource(R.string.imagegen_threads_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(16.dp))
                LocalSdCliMemoryControls(
                    paramsSpec = sdParamsBackendSpec,
                    activeModules = activeSdParamsModules,
                    runtimeMode = sdRuntimeBackendMode,
                    enabled = selectedActiveModel != null,
                    maxRamEnabled = sdMaxCpuRamEnabled,
                    maxRamGiB = sdMaxCpuRamGiB,
                    onParamsBackendChange = {
                        sdParamsBackendSpec = it
                        sdParamsBackendMode = if (it.equals("disk", ignoreCase = true)) {
                            SdParamsBackendMode.DISK
                        } else {
                            SdParamsBackendMode.AUTO
                        }
                    },
                    onRuntimeBackendChange = { sdRuntimeBackendMode = it },
                    onMaxRamEnabledChange = { settingsRepo.setSdMaxCpuRamEnabled(it) },
                    onMaxRamGiBChange = { settingsRepo.setSdMaxCpuRamGiB(it) }
                )
            }
        }
    }
}
