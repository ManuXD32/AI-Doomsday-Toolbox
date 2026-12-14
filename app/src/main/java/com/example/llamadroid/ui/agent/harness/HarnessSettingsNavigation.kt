package com.example.llamadroid.ui.agent.harness

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.ui.components.AppChromeDefaults
import com.example.llamadroid.ui.components.AppSectionCard
import com.example.llamadroid.ui.components.AppStateKind
import com.example.llamadroid.ui.components.AppStatePanel

private const val SETTINGS_ROOT = ""
private const val SETTINGS_MODELS = "models"
private const val SETTINGS_GENERAL = "general"
private const val SETTINGS_ADVANCED = "advanced"
private const val SETTINGS_DOCUMENT = "document"
private const val SETTINGS_CAPABILITIES = "capabilities"
private const val SETTINGS_PERMISSIONS = "permissions"
private const val SETTINGS_PRESETS = "presets"
private const val SETTINGS_WORKSPACE = "workspace"
private const val SETTINGS_SCHEMA_PREFIX = "schema:"
private const val SETTINGS_CAPABILITY_PREFIX = "capability:"
private const val SETTINGS_PROVIDER_PREFIX = "provider:"
private const val SETTINGS_ADD_PROVIDER = "provider:add"

/** One level up inside Settings: the parent page of [destination] (root when already at the top). */
internal fun harnessSettingsParent(destination: String): String = when {
    destination == SETTINGS_ROOT -> SETTINGS_ROOT
    destination == SETTINGS_ADD_PROVIDER -> SETTINGS_MODELS
    destination.startsWith(SETTINGS_PROVIDER_PREFIX) -> SETTINGS_MODELS
    destination.startsWith(SETTINGS_SCHEMA_PREFIX) -> SETTINGS_GENERAL
    destination.startsWith(SETTINGS_CAPABILITY_PREFIX) -> SETTINGS_CAPABILITIES
    destination in setOf(SETTINGS_PERMISSIONS, SETTINGS_PRESETS, SETTINGS_WORKSPACE) -> SETTINGS_ADVANCED
    else -> SETTINGS_ROOT
}

private data class HarnessSettingsEntry(
    val key: String,
    val title: String,
    val description: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val searchText: String = ""
)

internal fun harnessStableDestinationPart(value: String): String = value
    .trim()
    .lowercase()
    .replace(Regex("[^a-z0-9]+"), "-")
    .trim('-')
    .ifBlank { "unnamed" }

private fun harnessSchemaDestination(section: HarnessSchemaSection): String =
    SETTINGS_SCHEMA_PREFIX + harnessStableDestinationPart(
        section.title + ":" + section.fields.map { it.key }.sorted().joinToString("|")
    )

private fun harnessCapabilityDestination(section: HarnessCapabilitySectionUi): String =
    SETTINGS_CAPABILITY_PREFIX + harnessStableDestinationPart(
        section.title + ":" + section.actions.map { it.id }.sorted().joinToString("|")
    )

@Composable
private fun HarnessSettingsLoadPanel(
    load: HarnessManagementLoadUi?,
    onAction: (NativeHarnessUiAction) -> Unit,
    tag: String
) {
    val errorCode = load?.errorCode
    if (load?.isLoading != true && errorCode == null) return
    AppStatePanel(
        kind = if (errorCode == null) AppStateKind.Running else AppStateKind.Error,
        title = stringResource(
            if (errorCode == null) {
                R.string.harness_settings_loading
            } else {
                R.string.harness_settings_load_error
            }
        ),
        message = errorCode?.let {
            stringResource(R.string.harness_settings_load_error_detail, it)
        } ?: stringResource(R.string.harness_settings_loading_description),
        actionLabel = if (errorCode != null) stringResource(R.string.harness_settings_retry) else null,
        onAction = if (errorCode != null) {
            {
                onAction(
                    NativeHarnessUiAction.LoadManagement(
                        HarnessManagementArea.SETTINGS,
                        force = true
                    )
                )
            }
        } else {
            null
        },
        modifier = Modifier.testTag(tag)
    )
}

/**
 * Searchable settings navigator. The menu is the only content composed until
 * the user chooses a destination; namespace and capability lists drill down to
 * one editor at a time so large Harness schemas do not block the first frame.
 */
@Composable
internal fun HarnessSettingsNavigator(
    state: NativeHarnessUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    modifier: Modifier = Modifier,
    openModelToken: Int = 0,
) {
    var destination by rememberSaveable { mutableStateOf(SETTINGS_ROOT) }
    // A positive token means a shortcut (composer model menu, picker "manage models") asked for
    // the Models page.
    LaunchedEffect(openModelToken) {
        if (openModelToken > 0) destination = SETTINGS_MODELS
    }
    // System Back goes up one level inside Settings before the screen handler leaves it.
    BackHandler(enabled = destination != SETTINGS_ROOT) { destination = harnessSettingsParent(destination) }
    var query by rememberSaveable { mutableStateOf("") }
    val stateHolder = rememberSaveableStateHolder()
    val modelsSearchText = remember(state.provider.providers, state.provider.configs, state.provider.selectedModel) {
        (state.provider.selectedModel.orEmpty() + " " +
            state.provider.providers.flatMap { provider ->
                listOf(provider.id, provider.name) + provider.models + provider.modelNames.values
            }.joinToString(" ") + " " +
            state.provider.configs.joinToString(" ") { it.id + " " + it.name }).trim()
    }

    val topEntries = listOf(
        HarnessSettingsEntry(
            SETTINGS_MODELS,
            stringResource(R.string.harness_models_title),
            stringResource(R.string.harness_models_description),
            Icons.Default.Cloud,
            searchText = modelsSearchText
        ),
        HarnessSettingsEntry(
            SETTINGS_GENERAL,
            stringResource(R.string.harness_settings_category_general),
            stringResource(R.string.harness_settings_category_general_description),
            Icons.Default.Tune
        ),
        HarnessSettingsEntry(
            SETTINGS_ADVANCED,
            stringResource(R.string.harness_settings_category_advanced),
            stringResource(R.string.harness_settings_category_advanced_description),
            Icons.Default.Lock
        ),
        HarnessSettingsEntry(
            SETTINGS_DOCUMENT,
            stringResource(R.string.harness_settings_category_document),
            stringResource(R.string.harness_settings_category_document_description),
            Icons.Default.Description
        ),
        HarnessSettingsEntry(
            SETTINGS_CAPABILITIES,
            stringResource(R.string.harness_settings_category_capabilities),
            stringResource(R.string.harness_settings_category_capabilities_description),
            Icons.Default.Tune
        )
    )
    val advancedEntries = listOf(
        HarnessSettingsEntry(
            SETTINGS_PERMISSIONS,
            stringResource(R.string.harness_settings_advanced_permissions),
            stringResource(R.string.harness_settings_advanced_permissions_description),
            Icons.Default.Lock
        ),
        HarnessSettingsEntry(
            SETTINGS_PRESETS,
            stringResource(R.string.harness_settings_advanced_presets),
            stringResource(R.string.harness_settings_advanced_presets_description),
            Icons.Default.Settings
        ),
        HarnessSettingsEntry(
            SETTINGS_WORKSPACE,
            stringResource(R.string.harness_settings_advanced_workspace),
            stringResource(R.string.harness_settings_advanced_workspace_description),
            Icons.Default.Folder
        )
    )
    val namespaceFallback = stringResource(R.string.harness_settings_namespace_description)
    val schemaEntries = remember(state.schemaSections, namespaceFallback) {
        state.schemaSections.map { section ->
            HarnessSettingsEntry(
                key = harnessSchemaDestination(section),
                title = section.title,
                description = section.description ?: namespaceFallback,
                icon = Icons.Default.Tune
            )
        }
    }
    val capabilityFallback = stringResource(R.string.harness_settings_capability_description)
    val capabilityEntries = remember(state.capabilitySections, capabilityFallback) {
        state.capabilitySections.map { section ->
            HarnessSettingsEntry(
                key = harnessCapabilityDestination(section),
                title = section.title,
                description = section.description ?: capabilityFallback,
                icon = Icons.Default.Tune
            )
        }
    }

    if (destination == SETTINGS_ADD_PROVIDER) {
        HarnessAddProviderViewport(
            state = state,
            onAction = onAction,
            onBack = { destination = SETTINGS_MODELS },
            onOpenProvider = { destination = "$SETTINGS_PROVIDER_PREFIX$it" },
            stateHolder = stateHolder,
            modifier = modifier,
        )
        return
    }

    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .testTag("harness_settings_scroll"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        state.notice?.let { notice ->
            item(key = "settings-notice") {
                HarnessNoticeBanner(notice = notice, onAction = onAction)
            }
        }
        if (destination == SETTINGS_ROOT) {
            val settingsLoad = state.managementLoads[HarnessManagementArea.SETTINGS]
            if (settingsLoad?.isLoading == true || settingsLoad?.errorCode != null) {
                item(key = "settings-load-state") {
                    HarnessSettingsLoadPanel(
                        load = settingsLoad,
                        onAction = onAction,
                        tag = "harness_settings_load_state"
                    )
                }
            }
            item(key = "settings-header") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(R.string.harness_settings_menu_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("harness_settings_search"),
                        label = { Text(stringResource(R.string.harness_settings_search)) },
                        singleLine = true
                    )
                }
            }

            val searchEntries = if (query.isBlank()) {
                topEntries
            } else {
                buildList {
                    (topEntries + advancedEntries + schemaEntries + capabilityEntries).forEach { entry ->
                        if (entry.title.contains(query, ignoreCase = true) ||
                            entry.description.contains(query, ignoreCase = true) ||
                            entry.searchText.contains(query, ignoreCase = true)
                        ) add(entry)
                    }
                }
            }
            if (searchEntries.isEmpty()) {
                item(key = "settings-empty-search") {
                    AppStatePanel(
                        kind = AppStateKind.Empty,
                        title = stringResource(R.string.harness_settings_search_empty),
                        message = stringResource(R.string.harness_settings_search_empty_description)
                    )
                }
            } else {
                items(searchEntries, key = { "settings-entry-${it.key}" }) { entry ->
                    HarnessSettingsMenuRow(
                        entry = entry,
                        onClick = { destination = entry.key }
                    )
                }
            }
        } else {
            item(key = "settings-back") {
                TextButton(
                    onClick = {
                        destination = harnessSettingsParent(destination)
                    },
                    modifier = Modifier.testTag("harness_settings_back")
                ) {
                    Icon(Icons.Default.ArrowBack, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(
                            if (destination.startsWith(SETTINGS_PROVIDER_PREFIX)) R.string.harness_models_back
                            else R.string.harness_settings_back
                        )
                    )
                }
            }
            item(key = "settings-load-destination") {
                HarnessSettingsLoadPanel(
                    load = state.managementLoads[HarnessManagementArea.SETTINGS],
                    onAction = onAction,
                    tag = "harness_settings_destination_load_state"
                )
            }
            when (destination) {
                SETTINGS_MODELS -> item(key = SETTINGS_MODELS) {
                    stateHolder.SaveableStateProvider(SETTINGS_MODELS) {
                        HarnessModelsListPage(
                            provider = state.provider,
                            onAction = onAction,
                            onOpenProvider = { providerId ->
                                destination = "$SETTINGS_PROVIDER_PREFIX$providerId"
                            },
                            onAddProvider = { destination = SETTINGS_ADD_PROVIDER },
                            toolsMode = state.agentPresets.toolsMode,
                            subagents = state.subagents,
                        )
                    }
                }
                SETTINGS_GENERAL -> {
                    if (schemaEntries.isEmpty()) {
                        item(key = "settings-general-empty") {
                            HarnessSettingsEmptyDetail(
                                title = stringResource(R.string.harness_settings_general_empty),
                                message = stringResource(R.string.harness_settings_general_empty_description)
                            )
                        }
                    } else {
                        items(schemaEntries, key = { "settings-general-${it.key}" }) { entry ->
                            HarnessSettingsMenuRow(
                                entry = entry,
                                onClick = { destination = entry.key }
                            )
                        }
                    }
                }
                SETTINGS_ADVANCED -> {
                    items(advancedEntries, key = { "settings-advanced-${it.key}" }) { entry ->
                        HarnessSettingsMenuRow(
                            entry = entry,
                            onClick = { destination = entry.key }
                        )
                    }
                }
                SETTINGS_DOCUMENT -> item(key = SETTINGS_DOCUMENT) {
                    AppSectionCard(shape = AppChromeDefaults.InnerCardShape) {
                        Text(
                            stringResource(R.string.harness_settings_category_document),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(stringResource(R.string.harness_settings_category_document_detail))
                        HarnessSettingsDocumentAction(
                            hasDocument = state.settingsHasDocument,
                            onAction = onAction
                        )
                    }
                }
                SETTINGS_CAPABILITIES -> {
                    if (capabilityEntries.isEmpty()) {
                        item(key = "settings-capabilities-empty") {
                            HarnessSettingsEmptyDetail(
                                title = stringResource(R.string.harness_settings_capabilities_empty),
                                message = stringResource(R.string.harness_settings_capabilities_empty_description)
                            )
                        }
                    } else {
                        items(capabilityEntries, key = { "settings-capabilities-${it.key}" }) { entry ->
                            HarnessSettingsMenuRow(
                                entry = entry,
                                onClick = { destination = entry.key }
                            )
                        }
                    }
                }
                SETTINGS_PERMISSIONS -> item(key = SETTINGS_PERMISSIONS) {
                    HarnessPermissionCard(state = state.permission, onAction = onAction)
                }
                SETTINGS_PRESETS -> item(key = SETTINGS_PRESETS) {
                    HarnessAgentPresetCard(
                        state = state.agentPresets,
                        selectedSessionId = state.selectedSessionId,
                        onAction = onAction
                    )
                }
                SETTINGS_WORKSPACE -> item(key = SETTINGS_WORKSPACE) {
                    HarnessWorkspaceCard(state = state, onAction = onAction)
                }
                else -> {
                    val schemaSection = state.schemaSections.firstOrNull {
                        harnessSchemaDestination(it) == destination
                    }
                    val capabilitySection = state.capabilitySections.firstOrNull {
                        harnessCapabilityDestination(it) == destination
                    }
                    if (destination.startsWith(SETTINGS_PROVIDER_PREFIX)) {
                        val providerId = destination.removePrefix(SETTINGS_PROVIDER_PREFIX)
                        item(key = destination) {
                            stateHolder.SaveableStateProvider(destination) {
                                HarnessModelsProviderPage(
                                    provider = state.provider,
                                    providerId = providerId,
                                    selectedSessionId = state.selectedSessionId,
                                    onAction = onAction,
                                    onBack = { destination = SETTINGS_MODELS },
                                )
                            }
                        }
                    } else if (schemaSection != null) {
                        item(key = destination) {
                            stateHolder.SaveableStateProvider(destination) {
                                HarnessSchemaSectionCard(section = schemaSection, onAction = onAction)
                            }
                        }
                    } else if (capabilitySection != null) {
                        item(key = destination) {
                            stateHolder.SaveableStateProvider(destination) {
                                HarnessCapabilitySectionCard(section = capabilitySection, onAction = onAction)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The provider editor is a long form rather than a list of independent settings rows. Keep it
 * on its own bounded viewport so the form's controls, including fields inside the advanced
 * section, share one scroll owner and can be positioned by Compose accessibility actions.
 */
@Composable
private fun HarnessAddProviderViewport(
    state: NativeHarnessUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    onBack: () -> Unit,
    onOpenProvider: (String) -> Unit,
    stateHolder: androidx.compose.runtime.saveable.SaveableStateHolder,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("harness_settings_scroll")
            .padding(vertical = 12.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        state.notice?.let { notice ->
            HarnessNoticeBanner(notice = notice, onAction = onAction)
        }
        TextButton(
            onClick = onBack,
            modifier = Modifier.testTag("harness_settings_back"),
        ) {
            Icon(Icons.Default.ArrowBack, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.harness_models_back))
        }
        HarnessSettingsLoadPanel(
            load = state.managementLoads[HarnessManagementArea.SETTINGS],
            onAction = onAction,
            tag = "harness_settings_destination_load_state",
        )
        stateHolder.SaveableStateProvider(SETTINGS_ADD_PROVIDER) {
            HarnessModelsAddPage(
                provider = state.provider,
                onAction = onAction,
                onOpenProvider = onOpenProvider,
            )
        }
    }
}

@Composable
private fun HarnessSettingsMenuRow(
    entry: HarnessSettingsEntry,
    onClick: () -> Unit
) {
    HarnessSettingsListRow(
        icon = entry.icon,
        title = entry.title,
        description = entry.description,
        onClick = onClick,
        modifier = Modifier.testTag("harness_settings_section_${entry.key.replace(':', '_')}"),
    )
}

@Composable
private fun HarnessSettingsEmptyDetail(
    title: String,
    message: String
) {
    AppStatePanel(kind = AppStateKind.Empty, title = title, message = message)
}
