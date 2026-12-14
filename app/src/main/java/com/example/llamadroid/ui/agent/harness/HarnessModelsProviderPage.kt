package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.ui.components.AppAdvancedSection
import com.example.llamadroid.ui.components.AppChromeDefaults
import com.example.llamadroid.ui.components.AppSectionCard
import com.example.llamadroid.ui.components.AppStateKind
import com.example.llamadroid.ui.components.AppStatePanel

private const val FILTER_THRESHOLD = 8

/** One provider: connection, key, models (context inline), refresh, advanced, delete. */
@Composable
internal fun HarnessModelsProviderPage(
    provider: HarnessProviderUiState,
    providerId: String,
    selectedSessionId: String?,
    onAction: (NativeHarnessUiAction) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val option = provider.providers.firstOrNull { it.id == providerId }
    val config = provider.configs.firstOrNull { it.id == providerId }
    var deleting by remember(providerId) { mutableStateOf(false) }
    LaunchedEffect(deleting, option, config) {
        if (deleting && option == null && config == null) onBack()
    }
    Column(
        modifier = modifier.fillMaxWidth().testTag("harness_models_provider_${harnessStableDestinationPart(providerId)}"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (option == null && config == null) {
            AppStatePanel(
                kind = AppStateKind.Empty,
                title = stringResource(R.string.harness_models_provider_missing),
            )
        } else {
            val name = option?.name?.takeIf(String::isNotBlank) ?: config?.name ?: providerId
            Text(
                name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (harnessIsLocalProvider(option)) {
                Text(
                    stringResource(R.string.harness_models_local_provider_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (providerId == "adt-llama-server") {
                    OutlinedButton(
                        onClick = { onAction(NativeHarnessUiAction.OpenManagedLocalServers) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.harness_models_manage_local), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                HarnessProviderModelsCard(
                    provider = provider,
                    providerId = providerId,
                    config = config,
                    option = option,
                    selectedSessionId = selectedSessionId,
                    onAction = onAction,
                    local = true,
                )
            } else {
                HarnessProviderModelsCard(
                    provider = provider,
                    providerId = providerId,
                    config = config,
                    option = option,
                    selectedSessionId = selectedSessionId,
                    onAction = onAction,
                    local = false,
                )
                if (config != null) {
                    HarnessProviderConnectionCard(config = config, onAction = onAction)
                    HarnessProviderKeyCard(config = config, onAction = onAction)
                }
                if (config != null) {
                    val connectionKeys = connectionFields(config).map { it.key }.toSet()
                    val advancedFields = config.fields.filter {
                        it.key !in connectionKeys && !isNativeHarnessProviderModelsField(it)
                    }
                    AppAdvancedSection(
                        title = stringResource(R.string.harness_provider_advanced),
                        modifier = Modifier.testTag("harness_provider_advanced_${config.id}"),
                        initiallyExpanded = false,
                    ) {
                        val ids = editableHarnessModels(provider).filter { it.providerId == config.id }.map { it.wireId }
                        if (ids.isNotEmpty()) {
                            Text(
                                stringResource(R.string.harness_models_ids_title),
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Text(
                                ids.joinToString("\n"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        advancedFields.forEach { field ->
                            HarnessProviderFieldControl(field = field, providerId = config.id, onAction = onAction)
                        }
                        Button(
                            onClick = { onAction(NativeHarnessUiAction.SaveProvider(config.id)) },
                            enabled = config.canSave,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.harness_save_provider))
                        }
                    }
                }
                if (config?.canDelete == true || option?.canDelete == true) {
                    var confirm by rememberSaveable(providerId) { mutableStateOf(false) }
                    OutlinedButton(
                        onClick = { confirm = true },
                        modifier = Modifier.fillMaxWidth().testTag("harness_models_delete"),
                    ) {
                        Text(stringResource(R.string.harness_delete_provider), color = MaterialTheme.colorScheme.error)
                    }
                    if (confirm) {
                        AlertDialog(
                            onDismissRequest = { confirm = false },
                            title = { Text(stringResource(R.string.harness_models_delete_title)) },
                            text = { Text(stringResource(R.string.harness_models_delete_message, name)) },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        confirm = false
                                        deleting = true
                                        onAction(NativeHarnessUiAction.DeleteProvider(providerId))
                                    },
                                    modifier = Modifier.testTag("harness_models_delete_confirm"),
                                ) {
                                    Text(stringResource(R.string.harness_models_delete_confirm), color = MaterialTheme.colorScheme.error)
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.harness_cancel)) }
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun connectionFields(config: HarnessProviderConfigUi): List<HarnessSchemaField> =
    config.fields.filter {
        (it.path.lastOrNull() ?: it.key.substringAfterLast('.')).lowercase() in
            setOf("name", "displayname", "baseurl")
    }

@Composable
private fun HarnessProviderConnectionCard(
    config: HarnessProviderConfigUi,
    onAction: (NativeHarnessUiAction) -> Unit,
) {
    AppSectionCard(shape = AppChromeDefaults.InnerCardShape) {
        Text(
            stringResource(R.string.harness_models_connection),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        connectionFields(config).forEach { field ->
            val isUrl = (field.path.lastOrNull() ?: field.key.substringAfterLast('.')).equals("baseUrl", true)
            HarnessProviderFieldControl(
                field = field.copy(
                    label = stringResource(
                        if (isUrl) R.string.harness_models_add_url else R.string.harness_custom_provider_display_name
                    ),
                    description = null,
                ),
                providerId = config.id,
                onAction = onAction,
            )
        }
    }
}

@Composable
private fun HarnessProviderKeyCard(
    config: HarnessProviderConfigUi,
    onAction: (NativeHarnessUiAction) -> Unit,
) {
    var keyDraft by remember(config.id) { mutableStateOf("") }
    LaunchedEffect(config.id, config.credentialConfigured) {
        if (config.credentialConfigured) keyDraft = ""
    }
    val hasKeyField = config.credentialReference != null || config.credentialOptional
    if (!hasKeyField && config.auth.methods.isEmpty() && !config.auth.configured && config.auth.requestId == null) return
    AppSectionCard(shape = AppChromeDefaults.InnerCardShape) {
        HarnessProviderAuthPanel(config, onAction)
        if (hasKeyField) {
            Text(
                stringResource(R.string.harness_models_key_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                stringResource(
                    when {
                        config.credentialConfigured -> R.string.harness_models_key_saved
                        config.credentialOptional -> R.string.harness_models_key_none
                        else -> R.string.harness_models_key_needed
                    }
                ),
                style = MaterialTheme.typography.bodySmall,
                color = if (!config.credentialConfigured && !config.credentialOptional) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = keyDraft,
                onValueChange = { keyDraft = it.take(16_384) },
                modifier = Modifier.fillMaxWidth().testTag("harness_provider_credential_${config.id}"),
                enabled = config.credentialWritable,
                label = { Text(stringResource(R.string.harness_models_key_title)) },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onAction(NativeHarnessUiAction.SetProviderCredential(config.id, keyDraft)) },
                    enabled = config.credentialWritable && keyDraft.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().testTag("harness_models_key_save"),
                ) {
                    Text(stringResource(R.string.harness_save_api_key), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (config.credentialConfigured) {
                    OutlinedButton(
                        onClick = { onAction(NativeHarnessUiAction.UnsetProviderCredential(config.id)) },
                        enabled = config.credentialWritable,
                        modifier = Modifier.fillMaxWidth().testTag("harness_models_key_clear"),
                    ) {
                        Text(stringResource(R.string.harness_clear_api_key), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun HarnessProviderModelsCard(
    provider: HarnessProviderUiState,
    providerId: String,
    config: HarnessProviderConfigUi?,
    option: HarnessProviderOption?,
    selectedSessionId: String?,
    onAction: (NativeHarnessUiAction) -> Unit,
    local: Boolean,
) {
    val models = remember(provider.configs, provider.providers, providerId) {
        editableHarnessModels(provider).filter { it.providerId == providerId }
    }
    var expandedId by rememberSaveable(providerId) { mutableStateOf<String?>(null) }
    var filter by rememberSaveable(providerId) { mutableStateOf("") }
    var lookupKey by remember(providerId) { mutableStateOf("") }
    val discovery = config?.discovery
    val keyNeeded = discovery?.errorCode == "PROVIDER_DISCOVERY_KEY_NEEDED"
    val visible = if (filter.isBlank()) models else models.filter {
        it.displayName.contains(filter, ignoreCase = true) || it.wireId.contains(filter, ignoreCase = true)
    }
    val unknown = if (local) emptyList() else models.filter {
        it.contextWindow == null && !it.wireId.startsWith("llama:")
    }
    val modelsField = harnessModelsField(config)
    var setContextOpen by rememberSaveable(providerId) { mutableStateOf(false) }
    var contextDraft by rememberSaveable(providerId) { mutableStateOf(NATIVE_HARNESS_DEFAULT_CONTEXT_WINDOW.toString()) }
    AppSectionCard(shape = AppChromeDefaults.InnerCardShape) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                if (models.isEmpty()) stringResource(R.string.harness_models_models_title)
                else pluralStringResource(R.plurals.harness_models_count, models.size, models.size),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!local && config != null) {
                TextButton(
                    onClick = { onAction(NativeHarnessUiAction.DiscoverProviderModels(config.id)) },
                    enabled = config.canSave && discovery?.isLoading != true,
                    modifier = Modifier.testTag("harness_models_refresh"),
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(
                            if (discovery?.isLoading == true) R.string.harness_models_refreshing
                            else R.string.harness_models_refresh
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (!local && config != null) {
            if (keyNeeded) {
                Text(
                    stringResource(R.string.harness_models_lookup_key_prompt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = lookupKey,
                    onValueChange = { lookupKey = it.take(16_384) },
                    modifier = Modifier.fillMaxWidth().testTag("harness_models_lookup_key"),
                    label = { Text(stringResource(R.string.harness_models_key_title)) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                )
                Button(
                    onClick = {
                        onAction(NativeHarnessUiAction.DiscoverProviderModels(config.id, lookupKey))
                        lookupKey = ""
                    },
                    enabled = lookupKey.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().testTag("harness_models_lookup"),
                ) {
                    Text(stringResource(R.string.harness_models_lookup))
                }
            } else {
                NativeHarnessProviderDiscoveryPanel(config.id, config.discovery, onAction)
            }
        }
        if (models.isEmpty()) {
            Text(
                stringResource(R.string.harness_models_none),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("harness_models_none"),
            )
        }
        if (unknown.isNotEmpty() && config != null && modelsField != null) {
            OutlinedButton(
                onClick = { setContextOpen = !setContextOpen },
                modifier = Modifier.fillMaxWidth().testTag("harness_models_set_context"),
            ) {
                Text(
                    pluralStringResource(R.plurals.harness_models_set_context, unknown.size, unknown.size),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (setContextOpen) {
                OutlinedTextField(
                    value = contextDraft,
                    onValueChange = { contextDraft = it.filter(Char::isDigit).take(9) },
                    modifier = Modifier.fillMaxWidth().testTag("harness_models_set_context_field"),
                    label = { Text(stringResource(R.string.harness_models_context_field)) },
                    singleLine = true,
                )
                Button(
                    onClick = {
                        contextDraft.toLongOrNull()?.takeIf { it > 0L }
                            ?.let { setNativeHarnessUnknownContexts(modelsField.value, it) }
                            ?.let {
                                onAction(NativeHarnessUiAction.UpdateProviderField(config.id, modelsField.key, it))
                                setContextOpen = false
                            }
                    },
                    enabled = (contextDraft.toLongOrNull() ?: 0L) > 0L,
                    modifier = Modifier.fillMaxWidth().testTag("harness_models_set_context_apply"),
                ) {
                    Text(stringResource(R.string.harness_models_set_context_apply))
                }
            }
        }
        if (models.size > FILTER_THRESHOLD) {
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it.take(96) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.harness_provider_discovery_search)) },
                singleLine = true,
            )
        }
        visible.forEach { model ->
            val expanded = expandedId == model.wireId
            HarnessModelSummaryRow(
                model = model,
                expanded = expanded,
                inUse = provider.selectedProviderId == providerId && provider.selectedModel == model.wireId,
                canUse = model.wireId.startsWith("llama:") ||
                    (option?.let { harnessModelContextKnown(it, model.wireId) } ?: (model.contextWindow != null)),
                showUse = !local,
                onToggle = { expandedId = if (expanded) null else model.wireId },
                onUse = {
                    onAction(
                        NativeHarnessUiAction.SelectSessionModel(
                            providerId, model.wireId, selectedSessionId, sessionScoped = true,
                        )
                    )
                },
            )
            if (expanded) HarnessEditableModelRow(model = model, onAction = onAction)
        }
    }
}

@Composable
private fun HarnessModelSummaryRow(
    model: EditableHarnessModel,
    expanded: Boolean,
    inUse: Boolean,
    canUse: Boolean,
    showUse: Boolean,
    onToggle: () -> Unit,
    onUse: () -> Unit,
) {
    val known = model.contextWindow != null || model.wireId.startsWith("llama:")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClick = onToggle)
            .testTag("harness_models_model_${harnessStableDestinationPart(model.wireId)}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                model.displayName,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (model.contextWindow != null) {
                    stringResource(R.string.harness_models_context_known, harnessFormatContextWindow(model.contextWindow).orEmpty())
                } else if (known) {
                    stringResource(R.string.harness_model_editor_runtime_context)
                } else {
                    stringResource(R.string.harness_models_context_unknown)
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (known) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (showUse) {
            TextButton(
                onClick = onUse,
                enabled = canUse && !inUse,
                modifier = Modifier.testTag("harness_models_use_${harnessStableDestinationPart(model.wireId)}"),
            ) {
                Text(
                    stringResource(if (inUse) R.string.harness_models_in_use else R.string.harness_models_use),
                    maxLines = 1,
                )
            }
        }
        Icon(
            if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = stringResource(R.string.harness_models_edit_model, model.displayName),
        )
    }
}
