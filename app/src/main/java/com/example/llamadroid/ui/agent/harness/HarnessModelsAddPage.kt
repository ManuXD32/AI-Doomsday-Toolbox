package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.ui.components.AppAdvancedSection
import com.example.llamadroid.ui.components.AppSectionCard

private const val CLOUD_CHOICE = "CLOUD"

private fun HarnessProviderKind.titleRes() = when (this) {
    HarnessProviderKind.LLAMA_SWAP -> R.string.harness_models_type_llama_swap
    HarnessProviderKind.LLAMA_CPP -> R.string.harness_models_type_llama_cpp
    HarnessProviderKind.OPENAI -> R.string.harness_models_type_openai
    HarnessProviderKind.ANTHROPIC -> R.string.harness_models_type_anthropic
}

private fun HarnessProviderKind.hintRes() = when (this) {
    HarnessProviderKind.LLAMA_SWAP -> R.string.harness_models_type_llama_swap_hint
    HarnessProviderKind.LLAMA_CPP -> R.string.harness_models_type_llama_cpp_hint
    HarnessProviderKind.OPENAI -> R.string.harness_models_type_openai_hint
    HarnessProviderKind.ANTHROPIC -> R.string.harness_models_type_anthropic_hint
}

private fun HarnessProviderKind.shortRes() = when (this) {
    HarnessProviderKind.LLAMA_SWAP -> R.string.harness_models_kind_llama_swap
    HarnessProviderKind.LLAMA_CPP -> R.string.harness_models_kind_llama_cpp
    HarnessProviderKind.OPENAI -> R.string.harness_models_kind_openai
    HarnessProviderKind.ANTHROPIC -> R.string.harness_models_kind_anthropic
}

private fun protocolLabelRes(protocol: String): Int = when (protocol) {
    "openai-completions" -> R.string.harness_custom_provider_api_openai_completions
    "openai-responses" -> R.string.harness_custom_provider_api_openai_responses
    "anthropic-messages" -> R.string.harness_custom_provider_api_anthropic_messages
    else -> R.string.harness_custom_provider_api_unavailable
}

/**
 * Add-provider flow: pick a type, type the address (and an optional key), tap Connect. The
 * discovery + save + refresh runs behind one [NativeHarnessUiAction.ConnectProvider]; progress and
 * errors are rendered inline from [HarnessProviderUiState.connect].
 */
@Composable
internal fun HarnessModelsAddPage(
    provider: HarnessProviderUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    onOpenProvider: (String) -> Unit,
    modifier: Modifier = Modifier,
    initialUrl: String = "",
    /** False only for renders that must show a ready-made FAILED/DONE state. */
    treatInitialResultAsStale: Boolean = true,
) {
    var choice by rememberSaveable { mutableStateOf(HarnessProviderKind.LLAMA_SWAP.name) }
    var url by rememberSaveable { mutableStateOf(initialUrl) }
    // The secret stays out of the saved-instance Bundle.
    var apiKey by remember { mutableStateOf("") }
    var nameOverride by rememberSaveable { mutableStateOf("") }
    var routeOverride by rememberSaveable { mutableStateOf("") }
    var protocolOverride by rememberSaveable { mutableStateOf("") }
    var contextText by rememberSaveable { mutableStateOf(NATIVE_HARNESS_DEFAULT_CONTEXT_WINDOW.toString()) }
    var cloudQuery by rememberSaveable { mutableStateOf("") }
    var urlTouched by rememberSaveable { mutableStateOf(false) }

    val connect = provider.connect
    // A DONE/FAILED left over from an earlier visit must not navigate or show an error here.
    var stale by remember {
        mutableStateOf(
            treatInitialResultAsStale && (
                connect.phase == HarnessProviderConnectUi.Phase.DONE ||
                    connect.phase == HarnessProviderConnectUi.Phase.FAILED
                )
        )
    }
    LaunchedEffect(Unit) { if (stale) onAction(NativeHarnessUiAction.DismissProviderConnect) }
    LaunchedEffect(connect.phase) {
        if (connect.phase == HarnessProviderConnectUi.Phase.IDLE ||
            connect.phase == HarnessProviderConnectUi.Phase.CONNECTING
        ) stale = false
    }
    val phase = if (stale) HarnessProviderConnectUi.Phase.IDLE else connect.phase
    LaunchedEffect(phase, connect.savedProviderId) {
        val saved = connect.savedProviderId
        if (phase == HarnessProviderConnectUi.Phase.DONE && saved != null) {
            onOpenProvider(saved)
            onAction(NativeHarnessUiAction.DismissProviderConnect)
        }
    }
    val busy = phase == HarnessProviderConnectUi.Phase.CONNECTING ||
        phase == HarnessProviderConnectUi.Phase.SAVING
    val failed = phase == HarnessProviderConnectUi.Phase.FAILED
    fun clearFailure() {
        if (failed) onAction(NativeHarnessUiAction.DismissProviderConnect)
    }

    val protocols = provider.customProviderProtocols.ifEmpty { NATIVE_CUSTOM_PROVIDER_PROTOCOLS }
    val takenRoutes = remember(provider.providers, provider.configs) {
        (provider.providers.map { it.id } + provider.configs.map { it.id }).toSet()
    }
    val kind = HarnessProviderKind.entries.firstOrNull { it.name == choice }
    val kindLabel = kind?.let { stringResource(it.shortRes()) }.orEmpty()
    val request = kind?.let {
        harnessConnectRequest(
            kind = it,
            kindLabel = kindLabel,
            url = url,
            apiKey = apiKey,
            takenRoutes = takenRoutes,
            protocols = protocols,
            nameOverride = nameOverride,
            routeOverride = routeOverride,
            protocolOverride = protocolOverride,
        ).copy(defaultContextWindow = contextText.toLongOrNull()?.takeIf { it > 0L })
    }
    val urlError = request?.let { validateNativeCustomProviderDiscoveryRequest(it) }
    val urlBlank = url.isBlank()
    val showUrlError = (urlTouched || failed) && !urlBlank && urlError != null

    Column(
        modifier = modifier.fillMaxWidth().testTag("harness_models_add"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(R.string.harness_models_add_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        HarnessTypeSelector(
            selectedTitle = kind?.let { stringResource(it.titleRes()) }
                ?: stringResource(R.string.harness_models_type_cloud),
            enabled = !busy,
            options = HarnessProviderKind.entries.map {
                Triple(it.name, stringResource(it.titleRes()), stringResource(it.hintRes()))
            } + Triple(
                CLOUD_CHOICE,
                stringResource(R.string.harness_models_type_cloud),
                stringResource(R.string.harness_models_type_cloud_hint),
            ),
            onSelect = { choice = it; clearFailure() },
        )
        if (kind == null) {
            HarnessCloudChooser(
                provider = provider,
                query = cloudQuery,
                onQueryChange = { cloudQuery = it },
                onOpenProvider = onOpenProvider,
            )
        } else {
            AppSectionCard {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it.take(512); urlTouched = true; clearFailure() },
                    modifier = Modifier.fillMaxWidth().testTag("harness_models_add_url"),
                    label = { Text(stringResource(R.string.harness_models_add_url)) },
                    placeholder = { Text(stringResource(R.string.harness_models_add_url_hint)) },
                    singleLine = true,
                    enabled = !busy,
                    isError = showUrlError || failed,
                    supportingText = {
                        val code = if (failed) connect.errorCode else urlError?.code.takeIf { showUrlError }
                        if (code != null) {
                            Text(
                                stringResource(
                                    localizedHarnessNoticeMessage(code) ?: R.string.harness_provider_discovery_error
                                ),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                OutlinedTextField(
                    value = nameOverride,
                    onValueChange = { nameOverride = it.take(160) },
                    modifier = Modifier.fillMaxWidth().testTag("harness_models_add_name"),
                    label = { Text(stringResource(R.string.harness_custom_provider_display_name)) },
                    singleLine = true,
                    enabled = !busy,
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it.take(16_384); clearFailure() },
                    modifier = Modifier.fillMaxWidth().testTag("harness_models_add_key"),
                    label = { Text(stringResource(R.string.harness_models_add_key)) },
                    supportingText = { Text(stringResource(R.string.harness_models_add_key_hint)) },
                    singleLine = true,
                    enabled = !busy,
                    visualTransformation = PasswordVisualTransformation(),
                )
                if (busy) {
                    Row(
                        modifier = Modifier.testTag("harness_models_add_progress"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(
                            stringResource(
                                if (phase == HarnessProviderConnectUi.Phase.SAVING) R.string.harness_models_add_saving
                                else R.string.harness_models_add_connecting
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                Button(
                    onClick = {
                        urlTouched = true
                        if (request != null && urlError == null) {
                            onAction(NativeHarnessUiAction.ConnectProvider(request))
                        }
                    },
                    enabled = provider.canCreateProvider && !busy && !urlBlank,
                    modifier = Modifier.fillMaxWidth().testTag("harness_models_add_connect"),
                ) {
                    Text(stringResource(R.string.harness_models_add_connect))
                }
                if (failed && connect.errorCode?.startsWith("CUSTOM_PROVIDER_") != true) {
                    Text(
                        stringResource(R.string.harness_models_add_save_anyway_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = {
                            request?.let { onAction(NativeHarnessUiAction.ConnectProvider(it, saveWithoutModels = true)) }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("harness_models_add_save_anyway"),
                    ) {
                        Text(stringResource(R.string.harness_models_add_save_anyway))
                    }
                }
                AppAdvancedSection(
                    title = stringResource(R.string.harness_provider_advanced),
                    modifier = Modifier.testTag("harness_models_add_advanced"),
                    initiallyExpanded = false,
                ) {
                    OutlinedTextField(
                        value = contextText,
                        onValueChange = { contextText = it.filter(Char::isDigit).take(9) },
                        modifier = Modifier.fillMaxWidth().testTag("harness_models_add_context"),
                        label = { Text(stringResource(R.string.harness_models_add_context)) },
                        supportingText = { Text(stringResource(R.string.harness_models_add_context_hint)) },
                        singleLine = true,
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    OutlinedTextField(
                        value = routeOverride,
                        onValueChange = { routeOverride = it.take(96) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.harness_custom_provider_route)) },
                        supportingText = {
                            Text(
                                if (routeOverride.isBlank()) {
                                    stringResource(
                                        R.string.harness_custom_provider_route_generated_hint,
                                        request?.route.orEmpty(),
                                    )
                                } else stringResource(R.string.harness_custom_provider_route_hint)
                            )
                        },
                        singleLine = true,
                        enabled = !busy,
                    )
                    HarnessProtocolPicker(
                        selected = request?.api.orEmpty(),
                        protocols = protocols,
                        enabled = !busy,
                        onSelected = { protocolOverride = it },
                    )
                }
            }
        }
    }
}

/** One compact field: the selected type, with every type and its description inside the menu. */
@Composable
private fun HarnessTypeSelector(
    selectedTitle: String,
    enabled: Boolean,
    options: List<Triple<String, String, String>>,
    onSelect: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = { open = true },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().testTag("harness_models_type"),
        ) {
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                Text(
                    stringResource(R.string.harness_models_add_type),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(selectedTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (id, title, hint) ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                hint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    onClick = { onSelect(id); open = false },
                    modifier = Modifier.testTag("harness_models_type_${id.lowercase()}"),
                )
            }
        }
    }
}

@Composable
private fun HarnessProtocolPicker(
    selected: String,
    protocols: List<String>,
    enabled: Boolean,
    onSelected: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Text(stringResource(R.string.harness_custom_provider_api_protocol), style = MaterialTheme.typography.labelLarge)
    Row {
        OutlinedButton(onClick = { open = true }, enabled = enabled && protocols.isNotEmpty()) {
            Text(
                stringResource(protocolLabelRes(selected)),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            protocols.forEach { protocol ->
                DropdownMenuItem(
                    text = { Text(stringResource(protocolLabelRes(protocol)), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    onClick = { onSelected(protocol); open = false },
                )
            }
        }
    }
}

/** Unconfigured catalog providers; the only place they are listed. */
@Composable
private fun HarnessCloudChooser(
    provider: HarnessProviderUiState,
    query: String,
    onQueryChange: (String) -> Unit,
    onOpenProvider: (String) -> Unit,
) {
    val cloud = remember(provider.providers, provider.configs, provider.connect) {
        harnessModelsSections(provider).cloud
    }
    val visible = remember(cloud, query) {
        if (query.isBlank()) cloud
        else cloud.filter { it.name.contains(query, ignoreCase = true) || it.id.contains(query, ignoreCase = true) }
    }
    AppSectionCard {
        OutlinedTextField(
            value = query,
            onValueChange = { onQueryChange(it.take(96)) },
            modifier = Modifier.fillMaxWidth().testTag("harness_models_cloud_search"),
            label = { Text(stringResource(R.string.harness_models_add_cloud_search)) },
            singleLine = true,
        )
        Text(
            stringResource(R.string.harness_models_add_cloud_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (visible.isEmpty()) {
            Text(stringResource(R.string.harness_models_add_cloud_empty), style = MaterialTheme.typography.bodyMedium)
        }
        visible.forEach { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { onOpenProvider(row.id) }
                    .testTag("harness_models_cloud_${harnessStableDestinationPart(row.id)}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    row.name,
                    modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}
