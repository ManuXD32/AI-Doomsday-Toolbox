package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.ui.components.AppChromeDefaults
import com.example.llamadroid.ui.components.AppSectionCard
import java.text.DateFormat
import java.util.Date

@Composable
internal fun HarnessRuntimeTab(
    runtime: HarnessRuntimeUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    modifier: Modifier = Modifier,
    installations: HarnessRuntimeInstallationsUiState? = null,
    onInstallationAction: (HarnessRuntimeInstallationAction) -> Unit = {},
    scrollToEnvironmentsToken: Int = 0,
) {
    val listState = rememberLazyListState()
    // Overflow -> Environments lands on the environments manager below the lifecycle controls.
    LaunchedEffect(scrollToEnvironmentsToken) {
        if (scrollToEnvironmentsToken > 0 && installations != null) listState.animateScrollToItem(1)
    }
    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxWidth()
            .testTag("harness_runtime_tab"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Lifecycle (Start/Stop) stays first; the environments manager follows it.
        item(key = "runtime-lifecycle") {
            HarnessRuntimeEnvironmentCard(
                runtime = runtime,
                installations = installations,
                onAction = onAction,
                onInstallationAction = onInstallationAction,
            )
        }
        if (installations != null) item(key = "runtime-installations") {
            HarnessRuntimeInstallationsHost(
                state = installations,
                onAction = onInstallationAction,
            )
        }
        item(key = "runtime-lan-access") {
            HarnessLanAccessPanel(runtime = runtime)
        }
        item(key = "runtime-diagnostics") {
            HarnessRuntimeDiagnosticsPanel(runtime = runtime, onAction = onAction)
        }
    }
}

@Composable
private fun HarnessLanAccessPanel(runtime: HarnessRuntimeUiState) {
    val context = LocalContext.current
    val manager = remember(context) { com.example.llamadroid.harness.HarnessLanAccessManager.get(context) }
    val access by manager.state.collectAsState()
    val clipboard = LocalClipboardManager.current
    val runtimeReady = runtime.status == HarnessRuntimeStatus.RUNNING
    AppSectionCard(
        modifier = Modifier.testTag("harness_lan_access"),
        shape = AppChromeDefaults.InnerCardShape
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.harness_lan_access_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.harness_lan_access_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = access.enabled,
                enabled = true,
                onCheckedChange = manager::setEnabled,
                modifier = Modifier.testTag("harness_lan_access_toggle")
            )
        }
        when {
            access.running && access.urls.isNotEmpty() -> {
                Text(
                    text = stringResource(R.string.harness_lan_access_running),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 10.dp)
                )
                SelectionContainer {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(top = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        access.urls.forEach { url ->
                            Text(
                                text = url,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.testTag("harness_lan_access_url")
                            )
                        }
                    }
                }
                TextButton(
                    onClick = { clipboard.setText(AnnotatedString(access.urls.first())) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.harness_lan_access_copy_url))
                }
            }
            access.enabled && !runtimeReady -> {
                Text(
                    text = stringResource(R.string.harness_lan_access_waiting_runtime),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }
            access.enabled && access.errorCode != null -> {
                Text(
                    text = stringResource(R.string.harness_lan_access_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }
            else -> {
                Text(
                    text = stringResource(R.string.harness_lan_access_disabled),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }
        }
    }
}

@Composable
internal fun HarnessRuntimeShortcut(
    runtime: HarnessRuntimeUiState,
    onOpenRuntime: () -> Unit,
    modifier: Modifier = Modifier
) {
    val statusLabel = harnessRuntimeStatusLabel(runtime.status)
    val statusColor = harnessRuntimeStatusColor(runtime.status)
    AppSectionCard(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenRuntime)
            .testTag("harness_runtime_shortcut"),
        shape = AppChromeDefaults.InnerCardShape,
        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = harnessRuntimeStatusIcon(runtime.status),
                contentDescription = null,
                tint = statusColor,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.harness_runtime_shortcut, statusLabel),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                runtime.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = stringResource(R.string.harness_runtime_open_tab),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * The Runtime tab's lifecycle block: the focused environment's shared card. Start/Stop/Force stop act on the
 * focused runtime (via [NativeHarnessUiAction]); the overflow menu and Update reuse the installation actions.
 */
@Composable
private fun HarnessRuntimeEnvironmentCard(
    runtime: HarnessRuntimeUiState,
    installations: HarnessRuntimeInstallationsUiState?,
    onAction: (NativeHarnessUiAction) -> Unit,
    onInstallationAction: (HarnessRuntimeInstallationAction) -> Unit,
) {
    val statusLabel = harnessRuntimeStatusLabel(runtime.status)
    val focused = installations?.rows?.firstOrNull { it.id == installations.selectedRuntimeId }
    val defaultName = stringResource(R.string.harness_start_environment_default)
    val row = (focused ?: HarnessRuntimeInstallationUi(
        id = "focused",
        name = runtime.instanceLabel.ifBlank { defaultName },
        canSelect = false,
        canRename = false,
        canRecreate = false,
        canDelete = false,
        canExport = false,
    )).copy(
        status = runtime.status,
        detail = null,
        canStart = runtime.canStart,
        canStop = runtime.canStop,
        canForceStop = runtime.canForceStop,
        statusLabel = runtime.endpointLabel?.let { stringResource(R.string.harness_runtime_endpoint, statusLabel, it) }
            ?: focused?.statusLabel,
    )
    val details = listOfNotNull(
        runtime.connectionLabel,
        runtime.detail?.takeIf { it.isNotBlank() },
        runtime.phaseLabel?.takeIf { it.isNotBlank() },
        runtime.errorCode?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.harness_runtime_error_code, it) },
    )
    val lifecycle: (HarnessEnvironmentAction) -> Unit = { action ->
        when (action) {
            HarnessEnvironmentAction.START -> onAction(NativeHarnessUiAction.StartRuntime)
            HarnessEnvironmentAction.STOP -> onAction(NativeHarnessUiAction.StopRuntime)
            HarnessEnvironmentAction.FORCE_STOP -> onAction(NativeHarnessUiAction.ForceStopRuntime)
            else -> Unit
        }
    }
    val extra: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
        if (runtime.status == HarnessRuntimeStatus.STARTING || runtime.status == HarnessRuntimeStatus.STOPPING) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        details.forEach { detail ->
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    val cardModifier = Modifier.testTag("harness_runtime_header")
    if (focused != null && installations != null) {
        HarnessEnvironmentManagedCard(
            row = row,
            selected = true,
            operation = installations.operation,
            onInstallationAction = onInstallationAction,
            modifier = cardModifier,
            tagSuffix = null,
            onLifecycleAction = lifecycle,
            extraContent = extra,
        )
    } else {
        HarnessEnvironmentCard(
            row = row,
            onAction = lifecycle,
            modifier = cardModifier,
            selected = true,
            showMenu = false,
            exportAvailable = false,
            extraContent = extra,
        )
    }
}

@Composable
private fun HarnessRuntimeDiagnosticsPanel(
    runtime: HarnessRuntimeUiState,
    onAction: (NativeHarnessUiAction) -> Unit
) {
    val rows = runtime.diagnostics.takeLast(MAX_RUNTIME_DIAGNOSTICS).asReversed()
    AppSectionCard(
        modifier = Modifier.testTag("harness_runtime_diagnostics"),
        shape = AppChromeDefaults.InnerCardShape
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.harness_runtime_diagnostics_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.harness_runtime_diagnostics_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = { onAction(NativeHarnessUiAction.RefreshRuntimeDiagnostics) },
                enabled = !runtime.diagnosticsLoading,
                modifier = Modifier.testTag("harness_runtime_refresh_diagnostics")
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = stringResource(R.string.harness_runtime_refresh_diagnostics)
                )
            }
        }
        if (runtime.diagnosticsLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        }
        runtime.diagnosticsLastUpdatedMs?.let { updatedAt ->
            Text(
                text = stringResource(
                    R.string.harness_runtime_diagnostics_last_updated,
                    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(updatedAt))
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        if (rows.isEmpty() && !runtime.diagnosticsLoading) {
            Text(
                text = stringResource(R.string.harness_runtime_diagnostics_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp)
            )
        } else if (rows.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 8.dp)
            ) {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        rows.forEach { row -> HarnessRuntimeDiagnosticRow(row) }
                    }
                }
            }
        }
        TextButton(onClick = { onAction(NativeHarnessUiAction.OpenRuntimeJournal) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.harness_journal_open))
        }
        TextButton(
            onClick = { onAction(NativeHarnessUiAction.CopyRuntimeDiagnostics) },
            enabled = rows.isNotEmpty() && !runtime.diagnosticsLoading,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("harness_runtime_copy_diagnostics")
        ) {
            Text(stringResource(R.string.harness_runtime_copy_diagnostics))
        }
    }
}

@Composable
private fun HarnessRuntimeDiagnosticRow(row: HarnessRuntimeDiagnosticUi) {
    val timestamp = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(row.timestampMs))
    val state = row.stateLabel?.takeIf { it.isNotBlank() }
    val error = row.errorCode?.takeIf { it.isNotBlank() }
    val timing = row.durationMs?.let { stringResource(R.string.harness_runtime_duration, it) }
    val exit = row.exitCode?.let { stringResource(R.string.harness_runtime_exit_code, it) }
    val metadata = listOfNotNull(state, row.connectionMetadata, error, timing, exit).joinToString(" · ")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("harness_runtime_diagnostic_${row.id}")
    ) {
        Text(
            text = "$timestamp · ${row.eventLabel}",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (metadata.isNotBlank()) {
            Text(
                text = metadata,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private const val MAX_RUNTIME_DIAGNOSTICS = 100

@Composable
private fun harnessRuntimeStatusLabel(status: HarnessRuntimeStatus): String = when (status) {
    HarnessRuntimeStatus.STOPPED -> stringResource(R.string.harness_status_stopped)
    HarnessRuntimeStatus.STARTING -> stringResource(R.string.harness_status_starting)
    HarnessRuntimeStatus.RUNNING -> stringResource(R.string.harness_status_running)
    HarnessRuntimeStatus.STOPPING -> stringResource(R.string.harness_status_stopping)
    HarnessRuntimeStatus.INTERRUPTED -> stringResource(R.string.harness_status_interrupted)
    HarnessRuntimeStatus.ERROR -> stringResource(R.string.harness_status_error)
}

@Composable
private fun harnessRuntimeStatusColor(status: HarnessRuntimeStatus): Color = when (status) {
    HarnessRuntimeStatus.RUNNING -> MaterialTheme.colorScheme.primary
    HarnessRuntimeStatus.STARTING,
    HarnessRuntimeStatus.STOPPING -> MaterialTheme.colorScheme.tertiary
    HarnessRuntimeStatus.ERROR,
    HarnessRuntimeStatus.INTERRUPTED -> MaterialTheme.colorScheme.error
    HarnessRuntimeStatus.STOPPED -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun harnessRuntimeStatusIcon(status: HarnessRuntimeStatus) = when (status) {
    HarnessRuntimeStatus.RUNNING -> Icons.Default.CheckCircle
    HarnessRuntimeStatus.ERROR,
    HarnessRuntimeStatus.INTERRUPTED -> Icons.Default.Close
    else -> Icons.Default.Cloud
}
