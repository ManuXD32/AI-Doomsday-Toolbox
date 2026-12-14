package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Difference
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.testTag
import com.example.llamadroid.R

/**
 * Chat "Details" bottom sheet. The body ([HarnessDetailsContent]) is a separate composable so a
 * screenshot case can render it inline (ModalBottomSheet lives in its own window).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HarnessDetailsSheet(
    state: NativeHarnessUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    onNavigate: (HarnessSurfaceTab) -> Unit,
    onClientCommand: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    /** Opens the shared model picker sheet; null falls back to the in-sheet picker. */
    onOpenModelPicker: (() -> Unit)? = null,
) {
    LaunchedEffect(Unit) {
        onAction(NativeHarnessUiAction.RefreshJobs)
        onAction(NativeHarnessUiAction.RefreshSubagents)
        onAction(NativeHarnessUiAction.RefreshAgentPresets)
        onAction(NativeHarnessUiAction.RefreshPermissionCatalog)
    }
    // Self-hosted picker until the shell hoists it through [onOpenModelPicker].
    var localPicker by remember { mutableStateOf(false) }
    if (localPicker) {
        HarnessModelPickerSheet(
            state = state,
            onAction = onAction,
            onDismiss = { localPicker = false },
            onOpenProviderSettings = { localPicker = false; onNavigate(HarnessSurfaceTab.SETTINGS); onDismiss() },
        )
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        contentWindowInsets = { WindowInsets.safeDrawing }
    ) {
        HarnessDetailsContent(
            state = state,
            onAction = onAction,
            onNavigate = onNavigate,
            onClientCommand = onClientCommand,
            onDismiss = onDismiss,
            onOpenModelPicker = onOpenModelPicker?.let { open -> { onDismiss(); open() } } ?: { localPicker = true },
        )
    }
}

/** Sheet body: context card, model and permission, activity rows and session tools. Scrolls itself. */
@Composable
internal fun HarnessDetailsContent(
    state: NativeHarnessUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    onNavigate: (HarnessSurfaceTab) -> Unit,
    onClientCommand: (String) -> Unit,
    onDismiss: () -> Unit,
    onOpenModelPicker: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navigate: (HarnessSurfaceTab) -> Unit = {
        onNavigate(it)
        onDismiss()
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth().testTag("harness_details_content"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.harness_details_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.harness_close))
                }
            }
        }
        item(key = "context") { HarnessDetailsContextCard(harnessUsageSummary(state)) }
        item(key = "modelHeader") { HarnessDetailsSectionLabel(stringResource(R.string.harness_details_model_permission)) }
        item(key = "model") { HarnessDetailsModelCard(state, onAction, onOpenModelPicker) }
        item(key = "activityHeader") { HarnessDetailsSectionLabel(stringResource(R.string.harness_details_activity)) }
        item(key = "activity") { HarnessDetailsActivityCard(state, onAction, onClientCommand, onDismiss, navigate) }
        item(key = "toolsHeader") { HarnessDetailsSectionLabel(stringResource(R.string.harness_details_session_tools)) }
        item(key = "tools") { HarnessDetailsToolsCard(state, onAction, navigate, onDismiss) }
    }
}

@Composable
private fun HarnessDetailsGroup(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) { Column { content() } }
}

@Composable
private fun HarnessDetailsSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier = modifier.padding(top = 6.dp, start = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

private fun formatMinutesSeconds(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return if (total >= 60) "%d:%02d".format(total / 60, total % 60) else "%.1fs".format(ms / 1000.0)
}

@Composable
private fun HarnessDetailsContextCard(summary: HarnessUsageSummaryUi, modifier: Modifier = Modifier) {
    val colors = listOf(
        MaterialTheme.colorScheme.onSurfaceVariant,
        MaterialTheme.colorScheme.tertiary,
        MaterialTheme.colorScheme.primary,
    )
    HarnessDetailsGroup(modifier.testTag("harness_context_usage_card")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.Layers, null, Modifier.size(20.dp))
                Text(
                    stringResource(R.string.harness_context_card_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 16.sp),
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                summary.contextPercent?.let {
                    Text(stringResource(R.string.harness_usage_context_percent, it), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
            if (!summary.hasMetrics) {
                Text(stringResource(R.string.harness_context_card_empty), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val breakdown = summary.contextBreakdown
            val parts = breakdown?.let { listOf(it.systemTokens, it.toolsTokens, it.messageTokens) }.orEmpty()
            val total = parts.sumOf { it.coerceAtLeast(0L) }
            Row(
                Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
                    .testTag("harness_context_breakdown_bar"),
            ) {
                if (total > 0L) parts.forEachIndexed { i, t ->
                    if (t > 0L) Box(Modifier.weight(t.toFloat()).fillMaxHeight().background(colors[i]))
                }
            }
            if (total > 0L) {
                val labels = listOf(R.string.harness_pages_context_system, R.string.harness_pages_context_tools, R.string.harness_pages_context_messages)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    labels.forEachIndexed { i, label ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(colors[i]))
                            Text(stringResource(label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }
            val line = buildList {
                summary.usage?.let {
                    add(stringResource(R.string.harness_pages_stats_in_out, formatHarnessTokenCount(it.billedInputTokens), formatHarnessTokenCount(it.outputTokens)))
                }
                summary.sessionStats?.let { st ->
                    if (st.llmMs > 0) add(stringResource(R.string.harness_pages_stats_llm, formatMinutesSeconds(st.llmMs)))
                    if (st.toolMs > 0) add(stringResource(R.string.harness_pages_stats_tools, formatMinutesSeconds(st.toolMs)))
                }
            }.joinToString(" \u00B7 ")
            if (line.isNotBlank()) {
                Text(line, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            summary.cacheHitPercent?.let {
                Text(stringResource(R.string.harness_pages_stats_cache, it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

/** One icon row: title + optional subtitle, optional trailing value, chevron or custom trailing content. */
@Composable
private fun HarnessDetailsRow(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    chevron: Boolean = onClick != null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (value != null) {
            Text(
                value,
                modifier = Modifier.weight(0.9f, fill = false),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        trailing?.invoke()
        if (chevron) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
private fun HarnessDetailsModelCard(
    state: NativeHarnessUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    openModelPicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    val provider = state.provider
    val modelLabel = harnessModelPillParts(provider).toList().filterNotNull()
        .joinToString(" \u00B7 ")
        .ifBlank { stringResource(R.string.harness_details_not_selected) }
    val presets = state.agentPresets
    val selectedPreset = presets.presets.firstOrNull { it.id == presets.selectedPresetId }
    val permission = state.permission
    val selectedPermission = permission.options.firstOrNull { it.value == permission.currentValue }
    var permissionMenu by remember { mutableStateOf(false) }
    var presetMenu by remember { mutableStateOf(false) }
    HarnessDetailsGroup(modifier) {
        HarnessDetailsRow(
            icon = Icons.Outlined.Memory,
            title = stringResource(R.string.harness_details_model),
            subtitle = modelLabel,
            onClick = openModelPicker,
            modifier = Modifier.testTag("harness_details_model_row"),
        )
        if (permission.available || permission.options.isNotEmpty()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Box {
                HarnessDetailsRow(
                    icon = Icons.Outlined.Lock,
                    title = stringResource(R.string.harness_pages_permission),
                    subtitle = selectedPermission?.description,
                    value = selectedPermission?.name ?: permission.currentValue,
                    onClick = if (permission.options.isNotEmpty() && !permission.isLoading) ({ permissionMenu = true }) else null,
                )
                DropdownMenu(expanded = permissionMenu, onDismissRequest = { permissionMenu = false }) {
                    permission.options.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            onClick = {
                                permissionMenu = false
                                onAction(NativeHarnessUiAction.SelectPermissionPreset(option.value))
                            },
                        )
                    }
                }
            }
        }
        if (presets.presets.isNotEmpty()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val sessionId = state.selectedSessionId
            Box {
                HarnessDetailsRow(
                    icon = Icons.Outlined.Person,
                    title = stringResource(R.string.harness_details_preset),
                    subtitle = if (state.transcript.isNotEmpty()) stringResource(R.string.harness_details_preset_locked) else null,
                    value = selectedPreset?.let { it.name ?: it.id },
                    onClick = if (state.transcript.isEmpty() && sessionId != null) ({ presetMenu = true }) else null,
                )
                DropdownMenu(expanded = presetMenu, onDismissRequest = { presetMenu = false }) {
                    presets.presets.forEach { preset ->
                        DropdownMenuItem(
                            text = { Text(preset.name ?: preset.id, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            enabled = preset.broken == null,
                            onClick = {
                                presetMenu = false
                                if (sessionId != null && preset.id != selectedPreset?.id) {
                                    onAction(NativeHarnessUiAction.SelectAgentPreset(sessionId, preset.id))
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HarnessDetailsActivityCard(
    state: NativeHarnessUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    onClientCommand: (String) -> Unit,
    onDismiss: () -> Unit,
    navigate: (HarnessSurfaceTab) -> Unit,
    modifier: Modifier = Modifier
) {
    var goalOpen by remember { mutableStateOf(false) }
    var subagentsOpen by remember { mutableStateOf(false) }
    val pending = state.plans.count { !it.isApproved }
    val jobs = state.extensions.jobs
    val subagents = state.extensions.subagents
    @Composable
    fun expander(open: Boolean) {
        Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.outline)
    }
    HarnessDetailsGroup(modifier) {
        HarnessDetailsRow(
            icon = Icons.Outlined.TrackChanges,
            title = stringResource(R.string.harness_goal_title),
            subtitle = state.goal?.objective?.takeIf { it.isNotBlank() } ?: stringResource(R.string.harness_pages_goal_none),
            onClick = { goalOpen = !goalOpen },
            chevron = false,
            trailing = { expander(goalOpen) },
        )
        if (goalOpen) {
            Box(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp)) { HarnessGoalPanel(goal = state.goal, onAction = onAction) }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        HarnessDetailsRow(
            icon = Icons.Outlined.Map,
            title = stringResource(R.string.harness_details_plan_mode),
            subtitle = stringResource(R.string.harness_details_plan_mode_description),
            trailing = {
                OutlinedButton(
                    onClick = {
                        onClientCommand("plan")
                        onDismiss()
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier.height(34.dp),
                ) {
                    Text(stringResource(R.string.harness_details_start_plan), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
        )
        if (pending > 0) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            HarnessDetailsRow(
                icon = Icons.Outlined.Map,
                title = androidx.compose.ui.res.pluralStringResource(R.plurals.harness_details_pending_plans, pending, pending),
                onClick = { navigate(HarnessSurfaceTab.PLAN) },
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        HarnessDetailsRow(
            icon = Icons.Outlined.Terminal,
            title = stringResource(R.string.harness_jobs_title),
            subtitle = if (jobs.isEmpty()) stringResource(R.string.harness_pages_jobs_none) else stringResource(R.string.harness_pages_jobs_count, jobs.size),
            onClick = { navigate(HarnessSurfaceTab.JOBS) },
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        HarnessDetailsRow(
            icon = Icons.Outlined.Groups,
            title = stringResource(R.string.harness_subagents_title),
            subtitle = if (subagents.activeCount == 0 && subagents.children.isEmpty()) stringResource(R.string.harness_pages_subagents_none)
            else stringResource(R.string.harness_pages_subagents_count, subagents.activeCount),
            onClick = { subagentsOpen = !subagentsOpen },
            chevron = false,
            trailing = { expander(subagentsOpen) },
        )
        if (subagentsOpen) {
            Box(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp)) { HarnessSubagentsCard(subagents, onAction) }
        }
    }
}

@Composable
private fun HarnessDetailsToolsCard(
    state: NativeHarnessUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    navigate: (HarnessSurfaceTab) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val rows = listOf(
        Triple(R.string.harness_details_tool_plan, HarnessSurfaceTab.PLAN, Icons.Outlined.Map),
        Triple(R.string.harness_details_tool_changes, HarnessSurfaceTab.CHANGES, Icons.Outlined.Difference),
        Triple(R.string.harness_details_tool_requests, HarnessSurfaceTab.REQUESTS, Icons.Outlined.Inbox),
        Triple(R.string.harness_details_tool_commands, HarnessSurfaceTab.COMMANDS, Icons.Outlined.Terminal),
        Triple(R.string.harness_details_tool_log, HarnessSurfaceTab.TOOLS, Icons.Outlined.Description),
    )
    HarnessDetailsGroup(modifier) {
        rows.forEach { (label, tab, icon) ->
            HarnessDetailsRow(icon = icon, title = stringResource(label), onClick = { navigate(tab) })
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        val sessionId = state.selectedSessionId
        HarnessDetailsRow(
            icon = Icons.Outlined.FileDownload,
            title = stringResource(R.string.harness_details_tool_export),
            onClick = sessionId?.let {
                {
                    onAction(NativeHarnessUiAction.ExportSessionLog(it))
                    onDismiss()
                }
            },
        )
    }
}
