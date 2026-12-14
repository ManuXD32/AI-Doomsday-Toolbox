package com.example.llamadroid.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.data.binary.EffectiveLlamaBinary
import com.example.llamadroid.service.LlamaExtraArgs
import com.example.llamadroid.service.LlamaExtraOptions
import com.example.llamadroid.service.LlamaReasoning

/** Prompt cache (advanced, collapsed by default): slots, cache RAM, checkpoints, reasoning and idle sleep. */
internal fun LazyListScope.llmPromptCacheItems(settingsRepo: SettingsRepository, isUsingOpenClBinary: Boolean) {
    llmSectionHeader("promptcache", R.string.llm_r42_sec_promptcache_title, R.string.llm_r42_sec_promptcache_desc)
    item {
        val customFlags by settingsRepo.customFlags.collectAsState()
        val serverParallel by settingsRepo.serverParallel.collectAsState()
        val serverCacheRam by settingsRepo.serverCacheRam.collectAsState()
        val serverContextCheckpoints by settingsRepo.serverContextCheckpoints.collectAsState()
        val serverCheckpointMinStep by settingsRepo.serverCheckpointMinStep.collectAsState()
        val serverCachePrompt by settingsRepo.serverCachePrompt.collectAsState()
        val serverCacheIdleSlots by settingsRepo.serverCacheIdleSlots.collectAsState()
        val serverKvUnifiedMode by settingsRepo.serverKvUnifiedMode.collectAsState()
        val serverSwaFull by settingsRepo.serverSwaFull.collectAsState()
        val llamaReasoningPreserve by settingsRepo.llamaReasoningPreserve.collectAsState()
        val llamaReasoningMode by settingsRepo.llamaReasoningMode.collectAsState()
        val llamaReasoningEffort by settingsRepo.llamaReasoningEffort.collectAsState()
        val serverSleepIdleSeconds by settingsRepo.serverSleepIdleSeconds.collectAsState()
        val llamaOpenClCpuTargetGpuDraft by settingsRepo.llamaOpenClCpuTargetGpuDraft.collectAsState()
        val ctxSize by settingsRepo.contextSize.collectAsState()
        val parallelContextBreakdown = remember(ctxSize, serverParallel) {
            calculateLlamaParallelContext(ctxSize, serverParallel)
        }
        var promptCacheAdvancedExpanded by rememberSaveable { mutableStateOf(false) }
        var kvUnifiedMenuExpanded by remember { mutableStateOf(false) }
        var reasoningModeMenuExpanded by remember { mutableStateOf(false) }
        var reasoningEffortMenuExpanded by remember { mutableStateOf(false) }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { promptCacheAdvancedExpanded = !promptCacheAdvancedExpanded }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.llm_prompt_cache_advanced_title),
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            stringResource(R.string.llm_prompt_cache_advanced_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        if (promptCacheAdvancedExpanded) Icons.Default.KeyboardArrowUp
                        else Icons.Default.KeyboardArrowDown,
                        contentDescription = null
                    )
                }
                AnimatedVisibility(promptCacheAdvancedExpanded) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DraftNullableIntTextField(
                            value = serverParallel,
                            onValueChange = settingsRepo::setServerParallel,
                            valueRange = 1..512,
                            label = { Text(stringResource(R.string.dist_advanced_parallel)) },
                            placeholder = { Text(stringResource(R.string.llm_optional_flag_blank)) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Text(
                            stringResource(R.string.llm_parallel_slot_explanation),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Max context per sequence: " +
                                "${parallelContextBreakdown.contextPerSequence} tokens",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = buildString {
                                append(parallelContextBreakdown.totalContext)
                                append(" total ÷ ")
                                append(parallelContextBreakdown.parallel)
                                append(
                                    if (parallelContextBreakdown.parallel == 1) {
                                        " sequence"
                                    } else {
                                        " sequences"
                                    }
                                )
                                if (parallelContextBreakdown.remainder > 0) {
                                    append(" · remainder ")
                                    append(parallelContextBreakdown.remainder)
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        DraftNullableIntTextField(
                            value = serverCacheRam,
                            onValueChange = settingsRepo::setServerCacheRam,
                            valueRange = 0..262144,
                            label = { Text(stringResource(R.string.dist_advanced_cache_ram)) },
                            placeholder = { Text(stringResource(R.string.llm_optional_flag_blank)) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        DraftNullableIntTextField(
                            value = serverContextCheckpoints,
                            onValueChange = settingsRepo::setServerContextCheckpoints,
                            valueRange = 0..4096,
                            label = { Text(stringResource(R.string.llm_context_checkpoints)) },
                            placeholder = { Text(stringResource(R.string.llm_optional_flag_blank)) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        DraftNullableIntTextField(
                            value = serverCheckpointMinStep,
                            onValueChange = settingsRepo::setServerCheckpointMinStep,
                            valueRange = 0..1_048_576,
                            label = { Text(stringResource(R.string.llm_checkpoint_min_step)) },
                            placeholder = { Text(stringResource(R.string.llm_optional_flag_blank)) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        LlmAdvancedToggle(
                            title = stringResource(R.string.llm_cache_prompt),
                            description = stringResource(R.string.llm_cache_prompt_desc),
                            checked = serverCachePrompt,
                            onCheckedChange = settingsRepo::setServerCachePrompt
                        )
                        LlmAdvancedToggle(
                            title = stringResource(R.string.llm_cache_idle_slots),
                            description = stringResource(R.string.llm_cache_idle_slots_desc),
                            checked = serverCacheIdleSlots,
                            onCheckedChange = settingsRepo::setServerCacheIdleSlots
                        )
                        LlmModeDropdown(
                            label = stringResource(R.string.llm_kv_unified),
                            selected = serverKvUnifiedMode,
                            options = listOf(
                                "auto" to stringResource(R.string.general_acceleration_mode_auto),
                                "enabled" to stringResource(R.string.action_enable),
                                "disabled" to stringResource(R.string.action_disable)
                            ),
                            expanded = kvUnifiedMenuExpanded,
                            onExpandedChange = { kvUnifiedMenuExpanded = it },
                            onSelected = settingsRepo::setServerKvUnifiedMode
                        )
                        LlmAdvancedToggle(
                            title = stringResource(R.string.llm_swa_full),
                            description = stringResource(R.string.llm_swa_full_warning),
                            checked = serverSwaFull,
                            onCheckedChange = settingsRepo::setServerSwaFull
                        )
                        LlmAdvancedToggle(
                            title = stringResource(R.string.llm_reasoning_preserve),
                            description = stringResource(R.string.llm_reasoning_preserve_desc),
                            checked = llamaReasoningPreserve,
                            onCheckedChange = settingsRepo::setLlamaReasoningPreserve
                        )
                        LlmModeDropdown(
                            label = stringResource(R.string.reasoning_mode_title),
                            selected = llamaReasoningMode,
                            options = LlamaReasoning.SERVER_MODES.map { it to reasoningModeLabel(it) },
                            expanded = reasoningModeMenuExpanded,
                            onExpandedChange = { reasoningModeMenuExpanded = it },
                            onSelected = settingsRepo::setLlamaReasoningMode
                        )
                        Text(
                            stringResource(R.string.reasoning_mode_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LlmModeDropdown(
                            label = stringResource(R.string.reasoning_effort_title),
                            selected = llamaReasoningEffort,
                            options = LlamaReasoning.EFFORTS.map { it to reasoningEffortLabel(it) },
                            expanded = reasoningEffortMenuExpanded,
                            onExpandedChange = { reasoningEffortMenuExpanded = it },
                            onSelected = settingsRepo::setLlamaReasoningEffort
                        )
                        Text(
                            stringResource(R.string.reasoning_effort_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        DraftIntTextField(
                            value = serverSleepIdleSeconds,
                            onValueChange = { settingsRepo.setServerSleepIdleSeconds(it) },
                            valueRange = 0..604_800,
                            label = { Text(stringResource(R.string.llm_sleep_idle_seconds)) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Text(
                            stringResource(R.string.llm_sleep_idle_seconds_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (isUsingOpenClBinary) {
                            HorizontalDivider()
                            LlmAdvancedToggle(
                                title = stringResource(R.string.llm_opencl_cpu_target_gpu_draft_title),
                                description = stringResource(R.string.llm_opencl_cpu_target_gpu_draft_desc),
                                checked = llamaOpenClCpuTargetGpuDraft,
                                onCheckedChange = settingsRepo::setLlamaOpenClCpuTargetGpuDraft
                            )
                        }
                        if (containsManagedLlamaFlag(customFlags)) {
                            Text(
                                stringResource(R.string.llm_managed_flag_warning),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}
