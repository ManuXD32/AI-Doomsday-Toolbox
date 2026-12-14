package com.example.llamadroid.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.example.llamadroid.R
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.data.db.ModelEntity
import com.example.llamadroid.sd.SdComponentCandidate
import com.example.llamadroid.sd.SdVideoComponentRole
import com.example.llamadroid.service.SamplingMethod
import com.example.llamadroid.service.SdBinaryCapabilities
import com.example.llamadroid.service.VideoRuntimeOptions
import com.example.llamadroid.ui.components.AppAdvancedSection
import com.example.llamadroid.ui.components.SdSchedulerPicker
import com.example.llamadroid.ui.components.VideoRuntimeOptionsEditor
import com.example.llamadroid.ui.navigation.Screen
import com.example.llamadroid.ui.settings.SdEngineRow
import com.example.llamadroid.ui.walkthrough.WalkthroughScrollOwner
import com.example.llamadroid.ui.walkthrough.walkthroughTarget
import com.example.llamadroid.prompt.rewrite.PromptRewriteMode
import com.example.llamadroid.prompt.rewrite.PromptRewriteTarget
import com.example.llamadroid.sd.resolvedSdFamily
import com.example.llamadroid.ui.ai.promptrewrite.PromptRewriteRow
import com.example.llamadroid.ui.ai.promptrewrite.sdRewriteContext
import kotlinx.coroutines.launch

/** Derived values and read-only inputs the Create tab needs from [VideoGenScreen]; keeps the tab signature small. */
internal data class VideoGenCreateTabEnv(
    val videoEditorOptions: VideoRuntimeOptions,
    val installedVideoSdModels: List<ModelEntity>,
    val availableVideoModels: List<ModelEntity>,
    val ipAdapterModels: List<ModelEntity>,
    val videoComponentModels: Map<SdVideoComponentRole, List<SdComponentCandidate>>,
    val compatibleVideoLoraModels: List<ModelEntity>,
    val selectedVideoModel: ModelEntity?,
    val acceleratorPlacement: String?,
    val sdMaxCpuRamEnabled: Boolean,
    val sdMaxCpuRamGiB: String,
    val videoBinaryCapabilities: SdBinaryCapabilities?,
    val videoBinaryProbePending: Boolean,
    val videoBinaryProbeUnavailable: Boolean,
    val isBusy: Boolean,
    val isComplete: Boolean,
    val status: String,
    val progress: Float
)

/** The Video Generation "Create" tab: the form LazyColumn. Extracted from [VideoGenScreen] for MQ-E4-001. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoGenCreateTab(
    form: VideoGenFormState,
    env: VideoGenCreateTabEnv,
    navController: NavController,
    db: AppDatabase,
    settingsRepo: SettingsRepository,
    onRetryBinaryProbe: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val videoEditorOptions = env.videoEditorOptions
    val installedVideoSdModels = env.installedVideoSdModels
    val availableVideoModels = env.availableVideoModels
    val ipAdapterModels = env.ipAdapterModels
    val videoComponentModels = env.videoComponentModels
    val compatibleVideoLoraModels = env.compatibleVideoLoraModels
    val selectedVideoModel = env.selectedVideoModel
    val acceleratorPlacement = env.acceleratorPlacement
    val sdMaxCpuRamEnabled = env.sdMaxCpuRamEnabled
    val sdMaxCpuRamGiB = env.sdMaxCpuRamGiB
    val videoBinaryCapabilities = env.videoBinaryCapabilities
    val videoBinaryProbePending = env.videoBinaryProbePending
    val videoBinaryProbeUnavailable = env.videoBinaryProbeUnavailable
    val isBusy = env.isBusy
    val status = env.status
    val progress = env.progress
    val formScroll = rememberLazyListState()
    val videoRewriteContext = remember(selectedVideoModel, form.selectedMode, form.cfgScaleText) {
        val (family, variant) = selectedVideoModel?.resolvedSdFamily() ?: (null to null)
        sdRewriteContext(
            family = family,
            variant = variant,
            modelName = selectedVideoModel?.filename,
            mode = if (form.selectedMode == 1) PromptRewriteMode.IMAGE_TO_VIDEO else PromptRewriteMode.TEXT_TO_VIDEO,
            cfgScale = form.cfgScaleText.toFloatOrNull()
        )
    }
    WalkthroughScrollOwner(setOf("video.prompt", "video.models", "video.profile", "video.inputs", "video.advanced", "video.loras")) { target ->
        val leadingItems = 1 + (if (form.reuseBackendOverrides != null) 1 else 0)
        formScroll.animateScrollToItem(
            when (target) {
                "video.profile" -> 0 // model-picker card
                "video.prompt" -> leadingItems + 1
                else -> leadingItems
            }
        )
    }
    LazyColumn(
        state = formScroll,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        item(key = "model-picker") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                VideoGenModelSection(
                    options = videoEditorOptions,
                    installedModels = installedVideoSdModels,
                    onOptionsChange = form::onVideoOptionsChange,
                    onOpenModelManager = { navController.navigate(Screen.SDModels.route) },
                    onScalarDefaults = form::applyVideoScalarDefaults,
                    modifier = Modifier.padding(16.dp)
                )
                SdEngineRow(
                    settingsRepo,
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    enabled = !isBusy
                ) { navController.navigate("settings_general") }
                SdPlacementSummary(
                    acceleratorPlacement, form.textEncoderPlacement, form.diffusionPlacement,
                    com.example.llamadroid.service.SdPlacementPolicy.restoredVaePlacement(form.vaePlacement, form.vaePlacementExplicit, acceleratorPlacement)
                )
            }
        }

        form.reuseBackendOverrides?.let { overrides ->
            item(key = "reused-device-settings") {
                VideoReuseBackendCard(overrides) { next ->
                    form.reuseBackendOverrides = next
                    if (next == null) {
                        form.textEncoderPlacement = "cpu"
                        form.diffusionPlacement = acceleratorPlacement ?: "cpu"
                        form.vaePlacement = acceleratorPlacement ?: "cpu"
                        form.vaePlacementExplicit = false
                    }
                }
            }
        }
        item(key = "typed-video-options") {
                Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    VideoRuntimeOptionsEditor(
                        options = videoEditorOptions,
                        modifier = Modifier.walkthroughTarget("video.models"),
                        onOptionsChange = form::onVideoOptionsChange,
                        componentModels = videoComponentModels,
                        loraModels = compatibleVideoLoraModels,
                        loras = form.videoLoras,
                        highNoiseLoras = form.videoHighNoiseLoras,
                        onLorasChange = { form.videoLoras = it },
                        onHighNoiseLorasChange = { form.videoHighNoiseLoras = it },
                        loraApplyMode = form.videoLoraApplyMode,
                        onLoraApplyModeChange = { form.videoLoraApplyMode = it },
                        binaryCapabilities = videoBinaryCapabilities,
                        binaryProbePending = videoBinaryProbePending,
                        binaryProbeUnavailable = videoBinaryProbeUnavailable,
                        onRetryBinaryProbe = onRetryBinaryProbe,
                        onOpenBinarySettings = {
                            navController.navigate("settings_imagegen")
                        },
                        uncondDiffusionModels = availableVideoModels,
                        ipAdapterModels = ipAdapterModels
                    )
                }
            }
        }

        item(key = "prompts") { Card(
            modifier = Modifier.fillMaxWidth().walkthroughTarget("video.prompt"),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    stringResource(R.string.video_gen_prompt_label),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = form.prompt,
                    onValueChange = { form.prompt = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 8,
                    trailingIcon = if (form.prompt.isNotEmpty()) {
                        {
                            IconButton(onClick = { form.prompt = "" }, enabled = !isBusy) {
                                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.video_gen_prompt_clear))
                            }
                        }
                    } else null,
                    placeholder = { Text(stringResource(R.string.video_gen_prompt_placeholder)) },
                    shape = RoundedCornerShape(12.dp)
                )
                PromptRewriteRow(
                    target = PromptRewriteTarget.POSITIVE,
                    text = form.prompt,
                    context = videoRewriteContext,
                    enabled = !isBusy,
                    onReplace = { form.prompt = it }
                )
                Spacer(modifier = Modifier.height(12.dp))
                AppAdvancedSection(title = stringResource(R.string.ui_redesign_gen_more_prompt), initiallyExpanded = form.negativePrompt.isNotBlank()) {
                    OutlinedTextField(
                        value = form.negativePrompt,
                        onValueChange = { form.negativePrompt = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.video_gen_negative_prompt_label)) },
                        placeholder = { Text(stringResource(R.string.video_gen_negative_prompt_placeholder)) },
                        shape = RoundedCornerShape(12.dp)
                    )
                    PromptRewriteRow(
                        target = PromptRewriteTarget.NEGATIVE,
                        text = form.negativePrompt,
                        context = videoRewriteContext,
                        positiveForReference = form.prompt,
                        enabled = !isBusy,
                        onReplace = { form.negativePrompt = it }
                    )
                }
            }
        } }

        item(key = "parameters") { Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    stringResource(R.string.video_gen_parameters_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    VideoNumberField(
                        modifier = Modifier.weight(1f),
                        label = stringResource(R.string.video_gen_frames_label),
                        value = form.videoFramesText,
                        onValueChange = { form.videoFramesText = it }
                    )
                    VideoNumberField(
                        modifier = Modifier.weight(1f),
                        label = stringResource(R.string.video_gen_fps_label),
                        value = form.fpsText,
                        onValueChange = { form.fpsText = it }
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    VideoNumberField(
                        modifier = Modifier.weight(1f),
                        label = stringResource(R.string.video_gen_width_label),
                        value = form.widthText,
                        onValueChange = { form.widthText = it }
                    )
                    VideoNumberField(
                        modifier = Modifier.weight(1f),
                        label = stringResource(R.string.video_gen_height_label),
                        value = form.heightText,
                        onValueChange = { form.heightText = it }
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    VideoNumberField(
                        modifier = Modifier.weight(1f),
                        label = stringResource(R.string.video_gen_steps_label),
                        value = form.stepsText,
                        onValueChange = { form.stepsText = it }
                    )
                    VideoTextField(
                        modifier = Modifier.weight(1f),
                        label = stringResource(R.string.video_gen_cfg_scale_label),
                        value = form.cfgScaleText,
                        keyboardType = KeyboardType.Decimal,
                        onValueChange = { form.cfgScaleText = it }
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    VideoTextField(
                        modifier = Modifier.weight(1f),
                        label = stringResource(R.string.video_gen_threads_label),
                        value = form.threadsText,
                        keyboardType = KeyboardType.Number,
                        onValueChange = { form.threadsText = it }
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = form.flowShiftEnabled,
                                onCheckedChange = {
                                    form.flowShiftEnabled = it
                                    if (!it) {
                                        form.flowShiftText = ""
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.video_gen_flow_shift_toggle_label))
                        }
                    }
                }
                if (form.flowShiftEnabled) {
                    Spacer(modifier = Modifier.height(12.dp))
                    VideoTextField(
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.video_gen_flow_shift_label),
                        value = form.flowShiftText,
                        keyboardType = KeyboardType.Decimal,
                        onValueChange = { form.flowShiftText = it }
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    stringResource(R.string.video_gen_sampler_label),
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(4.dp))
                var samplerExpanded by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(
                    expanded = samplerExpanded,
                    onExpandedChange = { samplerExpanded = !samplerExpanded }
                ) {
                    OutlinedTextField(
                        value = form.selectedSampler.cliName,
                        onValueChange = {},
                        readOnly = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(),
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = samplerExpanded)
                        },
                        shape = RoundedCornerShape(12.dp)
                    )
                    ExposedDropdownMenu(
                        expanded = samplerExpanded,
                        onDismissRequest = { samplerExpanded = false }
                    ) {
                        SamplingMethod.entries.forEach { sampler ->
                            DropdownMenuItem(
                                text = { Text(sampler.cliName) },
                                onClick = {
                                    form.selectedSampler = sampler
                                    samplerExpanded = false
                                }
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                SdSchedulerPicker(
                    value = form.selectedScheduler,
                    onValueChange = { form.selectedScheduler = it }
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = form.vaeTiling,
                        onCheckedChange = { form.vaeTiling = it }
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.video_gen_vae_tiling_label))
                }
                if (form.vaeTiling) {
                    Spacer(modifier = Modifier.height(8.dp))
                    VideoTextField(
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.video_gen_vae_tile_size_label),
                        value = form.vaeTileSize,
                        onValueChange = { form.vaeTileSize = it }
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                VideoBooleanOption(stringResource(R.string.video_gen_diffusion_fa_label), form.diffusionFa) { form.diffusionFa = it }
                VideoBooleanOption(stringResource(R.string.video_gen_mmap_label), form.mmap) { form.mmap = it }
                VideoBooleanOption(stringResource(R.string.imagegen_diffusion_conv_direct_label), form.diffusionConvDirect) { form.diffusionConvDirect = it }
                VideoBooleanOption(stringResource(R.string.imagegen_vae_conv_direct_label), form.vaeConvDirect) { form.vaeConvDirect = it }
                acceleratorPlacement?.let { accelerator ->
                    Spacer(modifier = Modifier.height(12.dp))
                    SdBackendPlacementControls(
                        accelerator = accelerator,
                        textEncoder = form.textEncoderPlacement,
                        diffusion = form.diffusionPlacement,
                        vae = form.vaePlacement,
                        onTextEncoderChange = { form.textEncoderPlacement = it },
                        onDiffusionChange = { form.diffusionPlacement = it },
                        onVaeChange = { form.vaePlacement = it; form.vaePlacementExplicit = true }
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                VideoLocalSdCliMemoryControls(
                    selectedModel = selectedVideoModel,
                    maxRamEnabled = sdMaxCpuRamEnabled,
                    maxRamGiB = sdMaxCpuRamGiB,
                    onParamsBackendChange = { mode ->
                        selectedVideoModel?.let { model ->
                            scope.launch {
                                db.modelDao().insertModel(
                                    model.copy(sdParamsBackendMode = mode.storedValue)
                                )
                            }
                        }
                    },
                    onRuntimeBackendChange = { mode ->
                        selectedVideoModel?.let { model ->
                            scope.launch {
                                db.modelDao().insertModel(
                                    model.copy(sdRuntimeBackendMode = mode.storedValue)
                                )
                            }
                        }
                    },
                    onMaxRamEnabledChange = { settingsRepo.setSdMaxCpuRamEnabled(it) },
                    onMaxRamGiBChange = { settingsRepo.setSdMaxCpuRamGiB(it) }
                )
            }
        } }

        item(key = "cache") { GenerationCachingCard(
            title = stringResource(R.string.gen_cache_title),
            cacheMode = form.cacheMode,
            onCacheModeChange = { form.cacheMode = it },
            cacheOption = form.cacheOption,
            onCacheOptionChange = { form.cacheOption = it },
            scmPolicy = form.scmPolicy,
            onScmPolicyChange = { form.scmPolicy = it },
            scmMask = form.scmMask,
            onScmMaskChange = { form.scmMask = it },
            guidanceFamily = GenerationCacheGuidanceFamily.VIDEO_DIT,
            enabled = true,
            disabledMessage = null
        ) }

        item(key = "manual-flags") {
            AppAdvancedSection(title = stringResource(R.string.soft_studio_advanced)) {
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
                            value = form.manualCommandFlags,
                            onValueChange = { form.manualCommandFlags = it },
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

        item(key = "run-state") { if (isBusy) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        stringResource(R.string.video_gen_running_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(status.ifBlank { stringResource(R.string.video_gen_status_starting) })
                    Spacer(modifier = Modifier.height(8.dp))
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    ThermalGuardPausedLine()
                }
            }
        } else {
        } }

        form.warningMessage?.let { warning ->
            item(key = "warning") { Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.75f)
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Warning, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(warning, color = MaterialTheme.colorScheme.onTertiaryContainer)
                }
            } }
        }

        form.errorMessage?.let { error ->
            item(key = "error") { VideoGenErrorCard(error, form.cpuRetryOffer) }
        }

        if (env.isComplete) {
            item(key = "complete") { Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.video_gen_success),
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            } }
        }
    }
}
