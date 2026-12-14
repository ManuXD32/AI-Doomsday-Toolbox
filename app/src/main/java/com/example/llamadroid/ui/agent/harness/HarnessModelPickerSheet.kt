package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.llamadroid.R

/** Bottom sheet host. The body lives in [HarnessModelPickerContent] so shots can render it inline. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HarnessModelPickerSheet(
    state: NativeHarnessUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    onDismiss: () -> Unit,
    onOpenProviderSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier.testTag("harness_model_picker_sheet"),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        contentWindowInsets = { WindowInsets.safeDrawing },
    ) {
        HarnessModelPickerContent(
            state = state,
            onAction = onAction,
            onDismiss = onDismiss,
            onOpenProviderSettings = onOpenProviderSettings,
        )
    }
}

/**
 * Reasoning levels first (they apply at once), then recent models, search and every provider's
 * models. Works without a session: choices become the preferred model/effort for the next one.
 * One LazyColumn keeps the whole sheet scrollable on small phones.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HarnessModelPickerContent(
    state: NativeHarnessUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    onDismiss: () -> Unit,
    onOpenProviderSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val provider = state.provider
    val enabled = harnessModelPickerEnabled(state)
    val sessionId = state.selectedSessionId
    var query by rememberSaveable { mutableStateOf("") }
    var expandedKey by rememberSaveable { mutableStateOf<String?>(null) }
    val efforts = harnessSelectedModelEfforts(provider)
    val recents = harnessPickerRecents(provider.providers, provider.recentModels)
    val sections = harnessPickerSections(provider.providers, provider.selectedProviderId, query)
    val busy = provider.applyingModelKey != null
    val refreshingLabel = stringResource(R.string.harness_refreshing_models)
    LazyColumn(
        modifier = modifier.fillMaxWidth().testTag("harness_model_picker_content"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "header") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.harness_model_picker_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(
                    onClick = { onAction(NativeHarnessUiAction.RefreshModelCatalog) },
                    enabled = enabled && !provider.isCatalogLoading,
                ) {
                    if (provider.isCatalogLoading) {
                        CircularProgressIndicator(
                            Modifier.size(18.dp).semantics {
                                contentDescription = refreshingLabel
                            },
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.harness_refresh_models))
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.harness_close))
                }
            }
        }
        if (!enabled) {
            item(key = "disabled") {
                Text(
                    stringResource(R.string.harness_model_picker_disabled),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.testTag("harness_model_picker_disabled"),
                )
            }
        }
        if (provider.catalogRefreshFailed) {
            item(key = "refreshFailed") {
                Text(
                    stringResource(R.string.harness_model_refresh_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        provider.catalogFailures.take(3).forEachIndexed { index, failure ->
            item(key = "failure:$index") {
                Text(
                    stringResource(R.string.harness_model_catalog_failure, failure.providerName, failure.message),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (efforts.isNotEmpty()) {
            item(key = "reasoning") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PickerLabel(stringResource(R.string.harness_pill_reasoning_header))
                    HarnessEffortSegments(
                        efforts = efforts,
                        selected = provider.selectedReasoningEffort,
                        applying = provider.applyingEffort,
                        enabled = enabled,
                        onSelect = { effort ->
                            onAction(NativeHarnessUiAction.SelectReasoningEffort(effort, sessionId, sessionScoped = true))
                        },
                    )
                    efforts.firstOrNull { it.id == provider.selectedReasoningEffort }?.description
                        ?.takeIf { it.isNotBlank() }?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                }
            }
        }
        if (recents.isNotEmpty()) {
            item(key = "recent") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PickerLabel(stringResource(R.string.harness_model_picker_recent))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.testTag("harness_model_picker_recent"),
                    ) {
                        recents.forEach { row ->
                            FilterChip(
                                selected = provider.selectedProviderId == row.providerId &&
                                    provider.selectedModel == row.modelId,
                                onClick = {
                                    onAction(NativeHarnessUiAction.SelectSessionModel(
                                        row.providerId, row.modelId, sessionId, sessionScoped = true,
                                    ))
                                    onDismiss()
                                },
                                enabled = enabled && !busy,
                                label = {
                                    Text(row.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                                modifier = Modifier.widthIn(max = 240.dp),
                            )
                        }
                    }
                }
            }
        }
        item(key = "search") {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it.take(80) },
                modifier = Modifier.fillMaxWidth().testTag("harness_model_picker_search"),
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                placeholder = { Text(stringResource(R.string.harness_model_picker_search), maxLines = 1) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.harness_model_picker_search_clear))
                        }
                    }
                },
            )
        }
        if (sections.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(
                        if (query.isBlank()) R.string.harness_model_picker_no_models
                        else R.string.harness_model_picker_no_match
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }
        sections.forEach { section ->
            item(key = "provider:${section.provider.id}") {
                HarnessPickerProviderHeader(section.provider, onOpenProviderSettings)
            }
            if (section.rows.isEmpty() && section.provider.configured) {
                item(key = "none:${section.provider.id}") {
                    Text(
                        stringResource(R.string.harness_model_picker_no_models),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            section.rows.forEach { row ->
                val key = harnessModelKey(row.providerId, row.modelId)
                item(key = "model:$key") {
                    HarnessPickerModelRowView(
                        row = row,
                        selected = provider.selectedProviderId == row.providerId &&
                            provider.selectedModel == row.modelId,
                        applying = provider.applyingModelKey == key ||
                            (provider.isPreparingModel && provider.preparingModelId == row.modelId),
                        preparing = provider.isPreparingModel && provider.preparingModelId == row.modelId,
                        enabled = enabled && !busy,
                        expanded = expandedKey == key,
                        onClick = {
                            if (row.needsContext) {
                                expandedKey = if (expandedKey == key) null else key
                            } else {
                                onAction(NativeHarnessUiAction.SelectSessionModel(
                                    row.providerId, row.modelId, sessionId, sessionScoped = true,
                                ))
                                onDismiss()
                            }
                        },
                        onSaveContext = { tokens ->
                            onAction(NativeHarnessUiAction.SaveModelContextAndSelect(
                                row.providerId, row.modelId, tokens, sessionId, sessionScoped = true,
                            ))
                            expandedKey = null
                            onDismiss()
                        },
                    )
                }
            }
        }
        item(key = "manage") {
            TextButton(
                onClick = { onAction(NativeHarnessUiAction.OpenModelManager); onDismiss() },
                modifier = Modifier.testTag("harness_model_picker_manage"),
            ) {
                Text(stringResource(R.string.harness_model_picker_manage), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun PickerLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier = modifier.padding(start = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** "Default" plus every level the model reports; scrolls sideways when there are many. */
@Composable
internal fun HarnessEffortSegments(
    efforts: List<HarnessReasoningEffortUi>,
    selected: String?,
    applying: String?,
    enabled: Boolean,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val segments = listOf<Pair<String?, String>>(null to stringResource(R.string.harness_model_picker_effort_default)) +
        efforts.map { it.id to it.name }
    val shape = RoundedCornerShape(24.dp)
    val scrolls = segments.size > 6
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(3.dp)
            .then(if (scrolls) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
            .testTag("harness_model_picker_effort"),
    ) {
        segments.forEach { (id, label) ->
            val isSelected = id == selected
            val isApplying = applying == (id ?: HARNESS_DEFAULT_EFFORT_TOKEN)
            val itemModifier = if (scrolls) Modifier.widthIn(min = 64.dp) else Modifier.weight(1f)
            Box(
                modifier = itemModifier
                    .heightIn(min = 36.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent)
                    .selectable(
                        selected = isSelected,
                        enabled = enabled && applying == null,
                        role = Role.RadioButton,
                        onClick = { onSelect(id) },
                    )
                    .padding(horizontal = 4.dp)
                    .testTag("harness_effort_${id ?: "default"}"),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isApplying) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        Box(Modifier.size(6.dp))
                    }
                    Text(
                        label,
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                        fontWeight = if (isSelected) androidx.compose.ui.text.font.FontWeight.SemiBold else null,
                        color = if (isSelected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun HarnessPickerProviderHeader(
    provider: HarnessProviderOption,
    onOpenProviderSettings: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            provider.name,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f, fill = false),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            stringResource(
                if (provider.configured) R.string.harness_model_picker_ready
                else R.string.harness_model_picker_needs_key
            ),
            style = MaterialTheme.typography.labelSmall,
            color = if (provider.configured) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("harness_picker_status_${provider.id}"),
        )
        if (!provider.configured) {
            TextButton(
                onClick = onOpenProviderSettings,
                modifier = Modifier.testTag("harness_picker_providers_${provider.id}"),
            ) {
                Text(stringResource(R.string.harness_model_picker_open_providers), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HarnessPickerModelRowView(
    row: HarnessPickerModelRow,
    selected: Boolean,
    applying: Boolean,
    preparing: Boolean,
    enabled: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
    onSaveContext: (Long) -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        shape = shape,
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else Color.Transparent,
        border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().testTag("harness_picker_model_${row.modelId}"),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = enabled, onClick = onClick)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        row.label,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val context = harnessFormatContextWindow(row.contextTokens)
                        if (row.needsContext) {
                            Text(
                                stringResource(R.string.harness_model_picker_context_needed),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                        } else if (context != null) {
                            Text(
                                stringResource(R.string.harness_model_picker_context, context),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (preparing) {
                            Text(
                                stringResource(R.string.harness_model_preparing),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (row.reasoning) PickerBadge(stringResource(R.string.harness_model_picker_badge_reasoning))
                        if (row.managed) PickerBadge(stringResource(R.string.harness_model_picker_badge_managed))
                    }
                }
                when {
                    applying -> {
                        val applyingLabel = stringResource(R.string.harness_model_picker_applying)
                        CircularProgressIndicator(
                            Modifier.size(20.dp).semantics { contentDescription = applyingLabel },
                            strokeWidth = 2.dp,
                        )
                    }
                    selected -> Icon(
                        Icons.Default.Check,
                        contentDescription = stringResource(R.string.harness_model_picker_selected),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            if (expanded) {
                var contextText by rememberSaveable(row.providerId, row.modelId) { mutableStateOf("") }
                val parsed = harnessParseContextInput(contextText)
                Column(
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        stringResource(R.string.harness_model_picker_context_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = contextText,
                        onValueChange = { contextText = it.filter(Char::isDigit).take(12) },
                        modifier = Modifier.fillMaxWidth().testTag("harness_picker_context_field"),
                        singleLine = true,
                        label = { Text(stringResource(R.string.harness_model_picker_context_label), maxLines = 1) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = contextText.isNotEmpty() && parsed == null,
                    )
                    Button(
                        onClick = { parsed?.let(onSaveContext) },
                        enabled = parsed != null && enabled,
                        modifier = Modifier.fillMaxWidth().testTag("harness_picker_context_save"),
                    ) {
                        Text(stringResource(R.string.harness_model_picker_context_save), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerBadge(text: String) {
    Text(
        text,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(horizontal = 6.dp, vertical = 1.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
}
