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

/** Performance: threads, batch sizes, flash attention and warmup. */
internal fun LazyListScope.llmPerformanceItems(settingsRepo: SettingsRepository) {
    llmSectionHeader("performance", R.string.llm_r42_sec_performance_title, R.string.llm_r42_sec_performance_desc)
    item {
        val threads by settingsRepo.threads.collectAsState()
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.llm_threads), fontWeight = FontWeight.Medium)
                    Text("$threads", color = MaterialTheme.colorScheme.primary)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Slider(
                    value = threads.toFloat(),
                    onValueChange = { settingsRepo.setThreads(it.toInt()) },
                    valueRange = 1f..8f,
                    steps = 6
                )
            }
        }
    }
    item {
        val serverBatchSize by settingsRepo.serverBatchSize.collectAsState()
        val serverPhysicalBatchSize by settingsRepo.serverPhysicalBatchSize.collectAsState()
        val serverThreadsBatch by settingsRepo.serverThreadsBatch.collectAsState()
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    stringResource(R.string.llm_generated_params_title),
                    fontWeight = FontWeight.Medium
                )
                Text(
                    stringResource(R.string.llm_generated_params_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                DraftIntTextField(
                    value = serverBatchSize,
                    onValueChange = settingsRepo::setServerBatchSize,
                    valueRange = 1..131072,
                    label = { Text(stringResource(R.string.dist_batch_size)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                DraftNullableIntTextField(
                    value = serverPhysicalBatchSize,
                    onValueChange = settingsRepo::setServerPhysicalBatchSize,
                    valueRange = 1..131072,
                    label = { Text(stringResource(R.string.llm_physical_batch_size)) },
                    placeholder = { Text(stringResource(R.string.llm_optional_flag_blank)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                DraftNullableIntTextField(
                    value = serverThreadsBatch,
                    onValueChange = settingsRepo::setServerThreadsBatch,
                    valueRange = 1..131072,
                    label = { Text(stringResource(R.string.llm_threads_batch)) },
                    placeholder = { Text(stringResource(R.string.llm_optional_flag_blank)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                val extra by settingsRepo.llamaExtra.options.collectAsState()
                var warmupMenuExpanded by remember { mutableStateOf(false) }
                LlmModeDropdown(
                    label = stringResource(R.string.llm_r42_warmup_title),
                    selected = if (extra.skipWarmup == true) "skip" else "default",
                    options = listOf(
                        "default" to stringResource(R.string.llm_r42_warmup_default),
                        "skip" to stringResource(R.string.llm_r42_warmup_skip)
                    ),
                    expanded = warmupMenuExpanded,
                    onExpandedChange = { warmupMenuExpanded = it },
                    onSelected = { value -> settingsRepo.llamaExtra.update { it.copy(skipWarmup = if (value == "skip") true else null) } }
                )
                Text(
                    stringResource(R.string.llm_r42_warmup_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    item {
        val flashAttentionEnabled by settingsRepo.flashAttentionEnabled.collectAsState()
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.2f)
            )
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.dist_flash_attention), fontWeight = FontWeight.Bold)
                        Text(
                            stringResource(R.string.dist_flash_attention_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            stringResource(R.string.llm_flash_attention_opencl_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                        )
                    }
                    Switch(
                        checked = flashAttentionEnabled,
                        onCheckedChange = { settingsRepo.setFlashAttentionEnabled(it) }
                    )
                }
            }
        }
    }
}
