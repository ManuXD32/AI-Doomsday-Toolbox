package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.ui.components.AppChromeDefaults
import com.example.llamadroid.ui.components.AppSectionCard

/** Everything an environment card can offer; [harnessEnvironmentActions] decides which are shown. */
internal enum class HarnessEnvironmentAction {
    START,
    STOP,
    FORCE_STOP,
    UPDATE,
    OPEN,
    RENAME,
    RECREATE,
    EXPORT,
    DELETE,
}

internal data class HarnessEnvironmentActionItem(
    val action: HarnessEnvironmentAction,
    val enabled: Boolean,
    /** True when the action is listed in the overflow menu instead of the button row. */
    val inMenu: Boolean = false,
)

/** Actions that sit in the card's button row (the rest live in the overflow menu). */
internal val HarnessEnvironmentRowActions = setOf(
    HarnessEnvironmentAction.START,
    HarnessEnvironmentAction.STOP,
    HarnessEnvironmentAction.FORCE_STOP,
    HarnessEnvironmentAction.UPDATE,
)

/**
 * Pure decision of which actions a card shows for [row]. Start or Stop is the primary action; Force stop
 * is a button while the runtime is starting, stopping or stuck (error/interrupted) and a menu entry whenever it is not stopped; Update only when the
 * payload is outdated; everything else is in the overflow menu.
 */
internal fun harnessEnvironmentActions(
    row: HarnessRuntimeInstallationUi,
    selected: Boolean,
    rowBusy: Boolean,
    showLifecycle: Boolean = true,
    exportAvailable: Boolean = true,
): List<HarnessEnvironmentActionItem> = buildList {
    if (showLifecycle) {
        if (row.canStop) {
            add(HarnessEnvironmentActionItem(HarnessEnvironmentAction.STOP, true))
        } else if (row.canStart) {
            add(HarnessEnvironmentActionItem(HarnessEnvironmentAction.START, !rowBusy))
        }
        val stuck = row.status == HarnessRuntimeStatus.STARTING ||
            row.status == HarnessRuntimeStatus.STOPPING ||
            row.status == HarnessRuntimeStatus.ERROR ||
            row.status == HarnessRuntimeStatus.INTERRUPTED
        // A hung running runtime must be force-stoppable without Stop first: keep it in the menu then.
        if (row.canForceStop && row.status != HarnessRuntimeStatus.STOPPED) {
            add(HarnessEnvironmentActionItem(HarnessEnvironmentAction.FORCE_STOP, true, inMenu = !stuck))
        }
    }
    if (row.needsUpdate) {
        add(HarnessEnvironmentActionItem(HarnessEnvironmentAction.UPDATE, row.canUpdate && !rowBusy))
    }
    if (!selected) {
        add(HarnessEnvironmentActionItem(HarnessEnvironmentAction.OPEN, row.canSelect && !rowBusy))
    }
    add(HarnessEnvironmentActionItem(HarnessEnvironmentAction.RENAME, row.canRename && !rowBusy))
    add(HarnessEnvironmentActionItem(HarnessEnvironmentAction.RECREATE, row.canRecreate && !rowBusy))
    if (exportAvailable) {
        add(HarnessEnvironmentActionItem(HarnessEnvironmentAction.EXPORT, row.canExport && !rowBusy))
    }
    add(HarnessEnvironmentActionItem(HarnessEnvironmentAction.DELETE, row.canDelete && !rowBusy))
}

private fun environmentTag(name: String, suffix: String?): String =
    if (suffix == null) "harness_$name" else "harness_runtime_${name}_$suffix"

/**
 * The one environment card: name, state, version and update badge, a single action row (Start/Stop,
 * Update, Force stop when stuck) and an overflow menu. Used by the Start screen, the Runtime tab and the
 * Environments page. Labels are single-line with ellipsis so the row fits a 360dp phone.
 */
@Composable
internal fun HarnessEnvironmentCard(
    row: HarnessRuntimeInstallationUi,
    onAction: (HarnessEnvironmentAction) -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    rowBusy: Boolean = false,
    showLifecycle: Boolean = true,
    exportAvailable: Boolean = true,
    showMenu: Boolean = true,
    /** Null keeps the screen-level tags (`harness_start`, ...); an id gives `harness_runtime_start_<id>`. */
    tagSuffix: String? = null,
    extraContent: @Composable ColumnScope.() -> Unit = {},
) {
    val statusColor = runtimeInstallationStatusColor(row.status)
    val items = harnessEnvironmentActions(row, selected, rowBusy, showLifecycle, exportAvailable)
    val rowItems = items.filter { it.action in HarnessEnvironmentRowActions && !it.inMenu }
    val menuItems = items.filter { it.action !in HarnessEnvironmentRowActions || it.inMenu }
    var menuOpen by rememberSaveable(row.id) { mutableStateOf(false) }
    AppSectionCard(
        modifier = modifier,
        shape = AppChromeDefaults.InnerCardShape,
        containerColor = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.38f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f)
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(shape = CircleShape, color = statusColor.copy(alpha = 0.15f)) {
                Icon(
                    imageVector = when (row.status) {
                        HarnessRuntimeStatus.RUNNING -> Icons.Default.CheckCircle
                        HarnessRuntimeStatus.ERROR, HarnessRuntimeStatus.INTERRUPTED -> Icons.Default.Warning
                        else -> Icons.Default.Cloud
                    },
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.padding(8.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    row.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    row.statusLabel ?: runtimeInstallationStatusLabel(row.status).let { label ->
                        if (row.status == HarnessRuntimeStatus.RUNNING && row.port != null) {
                            stringResource(R.string.harness_multi_runtime_running_port, row.port)
                        } else {
                            label
                        }
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = statusColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    row.installedVersion?.takeIf { it.isNotBlank() }
                        ?.let { stringResource(R.string.harness_installations_version, it) }
                        ?: stringResource(R.string.harness_start_version_unknown),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (row.needsUpdate) {
                    Text(
                        stringResource(R.string.harness_installations_update_available),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag(environmentTag("update_badge", tagSuffix)),
                    )
                }
            }
            if (showMenu && menuItems.isNotEmpty()) {
                Box {
                    IconButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.testTag(environmentTag("environment_menu", tagSuffix)),
                    ) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = stringResource(R.string.harness_environment_more_actions),
                        )
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        menuItems.forEach { item ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(environmentActionLabel(item.action)),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                enabled = item.enabled,
                                onClick = {
                                    menuOpen = false
                                    onAction(item.action)
                                },
                                modifier = Modifier.testTag(
                                    environmentTag("menu_${item.action.name.lowercase()}", tagSuffix),
                                ),
                            )
                        }
                    }
                }
            }
        }
        row.detail?.takeIf { it.isNotBlank() }?.let { detail ->
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        row.sizeLabel?.takeIf { it.isNotBlank() }?.let { size ->
            Text(
                stringResource(R.string.harness_installations_size, size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        extraContent()
        val mainItems = rowItems.filter { it.action != HarnessEnvironmentAction.FORCE_STOP }
        if (mainItems.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                mainItems.forEach { item ->
                    val label = stringResource(environmentActionLabel(item.action))
                    when (item.action) {
                        HarnessEnvironmentAction.STOP -> OutlinedButton(
                            onClick = { onAction(item.action) },
                            enabled = item.enabled,
                            modifier = Modifier.weight(1f).testTag(environmentTag("stop", tagSuffix)),
                        ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        HarnessEnvironmentAction.UPDATE -> OutlinedButton(
                            onClick = { onAction(item.action) },
                            enabled = item.enabled,
                            modifier = Modifier.weight(1f).testTag(environmentTag("update", tagSuffix)),
                        ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        else -> Button(
                            onClick = { onAction(item.action) },
                            enabled = item.enabled,
                            modifier = Modifier.weight(1f).testTag(environmentTag("start", tagSuffix)),
                        ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
        rowItems.firstOrNull { it.action == HarnessEnvironmentAction.FORCE_STOP }?.let { item ->
            TextButton(
                onClick = { onAction(item.action) },
                enabled = item.enabled,
                modifier = Modifier.fillMaxWidth().testTag(environmentTag("force_stop", tagSuffix)),
            ) {
                Text(
                    stringResource(R.string.harness_multi_runtime_force_stop),
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun environmentActionLabel(action: HarnessEnvironmentAction): Int = when (action) {
    HarnessEnvironmentAction.START -> R.string.harness_multi_runtime_start
    HarnessEnvironmentAction.STOP -> R.string.harness_multi_runtime_stop
    HarnessEnvironmentAction.FORCE_STOP -> R.string.harness_multi_runtime_force_stop
    HarnessEnvironmentAction.UPDATE -> R.string.harness_installations_update
    HarnessEnvironmentAction.OPEN -> R.string.harness_installations_select
    HarnessEnvironmentAction.RENAME -> R.string.harness_installations_rename
    HarnessEnvironmentAction.RECREATE -> R.string.harness_installations_recreate
    HarnessEnvironmentAction.EXPORT -> R.string.harness_installations_export
    HarnessEnvironmentAction.DELETE -> R.string.harness_installations_delete
}

/**
 * [HarnessEnvironmentCard] wired to the installation actions: Rename/Recreate/Delete open the existing
 * confirmation dialogs (hosted here), Export and Open dispatch to the controller. [onLifecycleAction]
 * overrides Start/Stop/Force stop (the Runtime tab sends the focused-runtime actions).
 */
@Composable
internal fun HarnessEnvironmentManagedCard(
    row: HarnessRuntimeInstallationUi,
    onInstallationAction: (HarnessRuntimeInstallationAction) -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    operation: HarnessRuntimeInstallationOperationUi? = null,
    showLifecycle: Boolean = true,
    exportAvailable: Boolean = true,
    tagSuffix: String? = row.id,
    onLifecycleAction: ((HarnessEnvironmentAction) -> Unit)? = null,
    extraContent: @Composable ColumnScope.() -> Unit = {},
) {
    var dialog by rememberSaveable(row.id) { mutableStateOf<HarnessEnvironmentAction?>(null) }
    val rowBusy = operation?.busy == true && (operation.runtimeId == null || operation.runtimeId == row.id)
    HarnessEnvironmentCard(
        row = row,
        modifier = modifier,
        selected = selected,
        rowBusy = rowBusy,
        showLifecycle = showLifecycle,
        exportAvailable = exportAvailable,
        tagSuffix = tagSuffix,
        extraContent = extraContent,
        onAction = { action ->
            when (action) {
                HarnessEnvironmentAction.START,
                HarnessEnvironmentAction.STOP,
                HarnessEnvironmentAction.FORCE_STOP -> {
                    if (onLifecycleAction != null) {
                        onLifecycleAction(action)
                    } else {
                        onInstallationAction(
                            when (action) {
                                HarnessEnvironmentAction.START -> HarnessRuntimeInstallationAction.Start(row.id)
                                HarnessEnvironmentAction.STOP -> HarnessRuntimeInstallationAction.Stop(row.id)
                                else -> HarnessRuntimeInstallationAction.ForceStop(row.id)
                            },
                        )
                    }
                }
                HarnessEnvironmentAction.UPDATE -> onInstallationAction(HarnessRuntimeInstallationAction.Update(row.id))
                HarnessEnvironmentAction.OPEN -> onInstallationAction(HarnessRuntimeInstallationAction.Select(row.id))
                HarnessEnvironmentAction.EXPORT -> onInstallationAction(HarnessRuntimeInstallationAction.BeginExport(row.id))
                HarnessEnvironmentAction.RENAME,
                HarnessEnvironmentAction.RECREATE,
                HarnessEnvironmentAction.DELETE -> dialog = action
            }
        },
    )
    when (dialog) {
        HarnessEnvironmentAction.RENAME -> RuntimeInstallationNameDialog(
            title = stringResource(R.string.harness_installations_rename_title),
            description = stringResource(R.string.harness_installations_rename_description),
            confirmLabel = stringResource(R.string.harness_installations_save),
            initialName = row.name,
            onDismiss = { dialog = null },
            onConfirm = { name ->
                dialog = null
                onInstallationAction(HarnessRuntimeInstallationAction.Rename(row.id, name))
            },
        )
        HarnessEnvironmentAction.RECREATE -> RuntimeInstallationRecreateDialog(
            row = row,
            onDismiss = { dialog = null },
            onConfirm = {
                dialog = null
                onInstallationAction(HarnessRuntimeInstallationAction.Recreate(row.id))
            },
        )
        HarnessEnvironmentAction.DELETE -> RuntimeInstallationDeleteDialog(
            row = row,
            onDismiss = { dialog = null },
            onConfirm = {
                dialog = null
                onInstallationAction(HarnessRuntimeInstallationAction.Delete(row.id))
            },
        )
        else -> Unit
    }
}

/** Shown when no environment exists: the same create dialog the Environments page uses. */
@Composable
internal fun HarnessEnvironmentEmptyState(
    canCreate: Boolean,
    onCreate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AppSectionCard(
        modifier = modifier.testTag("harness_environment_empty"),
        shape = AppChromeDefaults.InnerCardShape,
    ) {
        Text(
            stringResource(R.string.harness_installations_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = onCreate,
            enabled = canCreate,
            modifier = Modifier.fillMaxWidth().testTag("harness_environment_create"),
        ) {
            Text(
                stringResource(R.string.harness_environment_create_empty),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The shared environment picker (Start screen and Environments page): a scrollable bottom sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HarnessEnvironmentPickerSheet(
    rows: List<HarnessRuntimeInstallationUi>,
    selectedId: String?,
    enabled: Boolean,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        HarnessEnvironmentPickerContent(rows, selectedId, enabled, onSelect, onDismiss)
    }
}

/** The sheet body (also rendered inline by the screenshot case `45-environment-picker`). */
@Composable
internal fun HarnessEnvironmentPickerContent(
    rows: List<HarnessRuntimeInstallationUi>,
    selectedId: String?,
    enabled: Boolean,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    Column {
        Text(
            stringResource(R.string.harness_environment_picker_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().testTag("harness_environment_picker"),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(rows, key = { it.id }) { item ->
                val current = item.id == selectedId
                HarnessEnvironmentPickerRow(
                    item = item,
                    current = current,
                    modifier = Modifier
                        .clickable(enabled = enabled && !current && item.canSelect) {
                            onSelect(item.id)
                            onDismiss()
                        }
                        .testTag("harness_environment_pick_${item.id}"),
                )
            }
        }
    }
}

@Composable
private fun HarnessEnvironmentPickerRow(
    item: HarnessRuntimeInstallationUi,
    current: Boolean,
    modifier: Modifier = Modifier,
) {
    AppSectionCard(
        modifier = modifier,
        shape = AppChromeDefaults.InnerCardShape,
        containerColor = if (current) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.38f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f)
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    runtimeInstallationStatusLabel(item.status),
                    style = MaterialTheme.typography.labelMedium,
                    color = runtimeInstallationStatusColor(item.status),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (current) {
                Text(
                    stringResource(R.string.harness_installations_active),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        }
    }
}
