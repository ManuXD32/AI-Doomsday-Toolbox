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

/** Advanced: saved commands/presets ([presets]), command template, custom flags, native tools and log level. */
internal fun LazyListScope.llmAdvancedItems(
    settingsRepo: SettingsRepository,
    loraCount: Int,
    presets: (LazyListScope.() -> Unit)?
) {
    llmSectionHeader("advanced", R.string.llm_r42_sec_advanced_title, R.string.llm_r42_sec_advanced_desc)
    presets?.invoke(this)
    item {
        val customFlags by settingsRepo.customFlags.collectAsState()
        val customCommandTemplate by settingsRepo.customCommandTemplate.collectAsState()
        val llamaNativeToolsEnabled by settingsRepo.llamaNativeToolsEnabled.collectAsState()
        var customFlagsText by remember(customFlags) { mutableStateOf(customFlags) }
        var customCommandTemplateText by remember(customCommandTemplate) { mutableStateOf(customCommandTemplate) }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    stringResource(R.string.command_template_title),
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    stringResource(R.string.command_template_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = customCommandTemplateText,
                    onValueChange = {
                        customCommandTemplateText = it
                        settingsRepo.setCustomCommandTemplate(it)
                    },
                    label = { Text(stringResource(R.string.command_template_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 6,
                    placeholder = { Text(stringResource(R.string.command_template_placeholder)) },
                    supportingText = {
                        Text(stringResource(R.string.command_template_placeholders))
                    }
                )
                if (
                    loraCount > 1 &&
                    customCommandTemplateText
                        .replace("--lora {lora}", "")
                        .contains("{lora}")
                ) {
                    Text(
                        stringResource(R.string.command_template_legacy_lora_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                    Text(stringResource(R.string.dist_advanced_custom_flags), fontWeight = FontWeight.Medium)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                    value = customFlagsText,
                    onValueChange = { 
                        customFlagsText = it 
                        settingsRepo.setCustomFlags(it)
                    },
                    label = { Text(stringResource(R.string.dist_advanced_custom_flags)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3
                    )
                    if (LlamaExtraArgs.customFlagsContainFit(customFlagsText)) {
                        Text(
                            stringResource(R.string.llm_r42_fit_custom_flag_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.llm_native_tools_title),
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                stringResource(R.string.llm_native_tools_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = llamaNativeToolsEnabled,
                            onCheckedChange = settingsRepo::setLlamaNativeToolsEnabled
                        )
                    }
                }
            }
        }
    item {
        val extra by settingsRepo.llamaExtra.options.collectAsState()
        var logMenuExpanded by remember { mutableStateOf(false) }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LlmModeDropdown(
                    label = stringResource(R.string.llm_r42_log_level_title),
                    selected = extra.logLevel?.toString() ?: "default",
                    options = listOf(
                        "default" to stringResource(R.string.llm_r42_log_default),
                        "1" to stringResource(R.string.llm_r42_log_errors),
                        "2" to stringResource(R.string.llm_r42_log_warnings),
                        "3" to stringResource(R.string.llm_r42_log_info),
                        "4" to stringResource(R.string.llm_r43_log_trace),
                        "5" to stringResource(R.string.llm_r42_log_debug)
                    ),
                    expanded = logMenuExpanded,
                    onExpandedChange = { logMenuExpanded = it },
                    onSelected = { value -> settingsRepo.llamaExtra.update { it.copy(logLevel = value.toIntOrNull()) } }
                )
                Text(
                    stringResource(R.string.llm_r42_log_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
