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

/** Memory & large models: context, KV cache, load mode, MoE / lazy loading (file access) and Fit to memory. */
internal fun LazyListScope.llmMemoryItems(settingsRepo: SettingsRepository, effectiveLlmBinary: EffectiveLlamaBinary?) {
    llmSectionHeader("memory", R.string.llm_r42_sec_memory_title, R.string.llm_r42_sec_memory_desc)
    item {
        val ctxSize by settingsRepo.contextSize.collectAsState()
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(stringResource(R.string.llm_context_size), fontWeight = FontWeight.Medium)
                Spacer(modifier = Modifier.height(8.dp))
                DraftIntTextField(
                    value = ctxSize,
                    onValueChange = settingsRepo::setContextSize,
                    valueRange = 128..131072,
                    label = { Text(stringResource(R.string.llm_context_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
        }
    }
    item {
        val kvCacheEnabled by settingsRepo.serverKvCacheEnabled.collectAsState()
        val kvCacheTypeK by settingsRepo.serverKvCacheTypeK.collectAsState()
        val kvCacheTypeV by settingsRepo.serverKvCacheTypeV.collectAsState()
        val kvCacheReuse by settingsRepo.serverKvCacheReuse.collectAsState()
        val llamaKvOffloadMode by settingsRepo.llamaKvOffloadMode.collectAsState()
        val cacheTypes = listOf("f16", "q8_0", "q4_0")
        var showTypeKMenu by remember { mutableStateOf(false) }
        var showTypeVMenu by remember { mutableStateOf(false) }
        var showKvOffloadMenu by remember { mutableStateOf(false) }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.3f)
            )
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("💾 " + stringResource(R.string.kv_cache_title), fontWeight = FontWeight.Bold)
                        Text(
                            stringResource(R.string.kv_cache_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = kvCacheEnabled,
                        onCheckedChange = { settingsRepo.setServerKvCacheEnabled(it) }
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                LlmModeDropdown(
                    label = stringResource(R.string.llm_kv_offload_mode),
                    selected = llamaKvOffloadMode,
                    options = listOf(
                        SettingsRepository.LLAMA_KV_OFFLOAD_AUTO to stringResource(R.string.llm_backend_mode_auto),
                        SettingsRepository.LLAMA_KV_OFFLOAD_ACCELERATOR to stringResource(R.string.llm_kv_offload_accelerator),
                        SettingsRepository.LLAMA_KV_OFFLOAD_CPU to stringResource(R.string.llm_kv_offload_cpu)
                    ),
                    expanded = showKvOffloadMenu,
                    onExpandedChange = { showKvOffloadMenu = it },
                    onSelected = settingsRepo::setLlamaKvOffloadMode
                )
                Text(
                    stringResource(R.string.llm_kv_offload_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                )

                if (kvCacheEnabled) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                    Text(
                        stringResource(R.string.llm_kv_cache_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // Cache Type K
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(stringResource(R.string.llm_kv_cache_type_k), fontWeight = FontWeight.Medium)
                        Box {
                            OutlinedButton(onClick = { showTypeKMenu = true }) {
                                Text(kvCacheTypeK)
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                            }
                            DropdownMenu(
                                expanded = showTypeKMenu,
                                onDismissRequest = { showTypeKMenu = false }
                            ) {
                                cacheTypes.forEach { type ->
                                    DropdownMenuItem(
                                        text = { Text(type) },
                                        onClick = {
                                            settingsRepo.setServerKvCacheTypeK(type)
                                            showTypeKMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Cache Type V
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(stringResource(R.string.llm_kv_cache_type_v), fontWeight = FontWeight.Medium)
                        Box {
                            OutlinedButton(onClick = { showTypeVMenu = true }) {
                                Text(kvCacheTypeV)
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                            }
                            DropdownMenu(
                                expanded = showTypeVMenu,
                                onDismissRequest = { showTypeVMenu = false }
                            ) {
                                cacheTypes.forEach { type ->
                                    DropdownMenuItem(
                                        text = { Text(type) },
                                        onClick = {
                                            settingsRepo.setServerKvCacheTypeV(type)
                                            showTypeVMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Cache Reuse
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(stringResource(R.string.kv_cache_reuse), fontWeight = FontWeight.Medium)
                        Text(
                            if (kvCacheReuse == 0) stringResource(R.string.llm_kv_cache_disabled) else "$kvCacheReuse",
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = kvCacheReuse.toFloat(),
                        onValueChange = { settingsRepo.setServerKvCacheReuse(it.toInt()) },
                        valueRange = 0f..512f,
                        steps = 7  // 0, 64, 128, 192, 256, 320, 384, 448, 512
                    )
                }
            }
        }
    }
    item {
        val llamaLoadMode by settingsRepo.llamaLoadMode.collectAsState()
        var loadModeMenuExpanded by remember { mutableStateOf(false) }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.3f)
            )
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("📥 " + stringResource(R.string.llm_load_mode_title), fontWeight = FontWeight.Bold)
                Text(
                    stringResource(R.string.llm_load_mode_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                LlamaLoadModePicker(
                    selected = llamaLoadMode,
                    expanded = loadModeMenuExpanded,
                    onExpandedChange = { loadModeMenuExpanded = it },
                    onSelected = settingsRepo::setLlamaLoadMode
                )
            }
        }
    }
    item {
        LlmMoeLazySection(
            settingsRepo,
            acceleratorEngine = effectiveLlmBinary == EffectiveLlamaBinary.OPENCL ||
                effectiveLlmBinary == EffectiveLlamaBinary.VULKAN ||
                effectiveLlmBinary == EffectiveLlamaBinary.HEXAGON
        )
    }
    item {
        val extra by settingsRepo.llamaExtra.options.collectAsState()
        val customFlags by settingsRepo.customFlags.collectAsState()
        var fitMenuExpanded by remember { mutableStateOf(false) }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LlmModeDropdown(
                    label = stringResource(R.string.llm_r42_fit_title),
                    selected = extra.fitMode,
                    options = listOf(
                        LlamaExtraOptions.FIT_DEFAULT to stringResource(R.string.llm_r42_fit_default),
                        LlamaExtraOptions.FIT_ON to stringResource(R.string.llm_r42_fit_on),
                        LlamaExtraOptions.FIT_OFF to stringResource(R.string.llm_r42_fit_off)
                    ),
                    expanded = fitMenuExpanded,
                    onExpandedChange = { fitMenuExpanded = it },
                    onSelected = { mode -> settingsRepo.llamaExtra.update { it.copy(fitMode = mode) } }
                )
                Text(
                    stringResource(R.string.llm_r42_fit_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (LlamaExtraArgs.customFlagsContainFit(customFlags)) {
                    Text(
                        stringResource(R.string.llm_r42_fit_custom_flag_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}
