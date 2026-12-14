package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.ui.components.AppChromeDefaults
import com.example.llamadroid.ui.components.AppScreenScaffold
import com.example.llamadroid.ui.components.AppSectionCard

/**
 * The only screen shown while the Harness runtime is not RUNNING: the selected environment's shared card,
 * operation progress, boot progress or error with Retry/View log, a full-width Start button and links to
 * the environment picker and the Environments page. Nothing starts until the user taps Start.
 */
@Composable
internal fun HarnessStartScreen(
    runtime: HarnessRuntimeUiState,
    installations: HarnessRuntimeInstallationsUiState?,
    onStart: () -> Unit,
    onRetry: () -> Unit,
    onViewLog: () -> Unit,
    onInstallationAction: (HarnessRuntimeInstallationAction) -> Unit,
    onManageEnvironments: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    val rows = installations?.rows.orEmpty()
    val row = rows.firstOrNull { it.id == installations?.selectedRuntimeId } ?: rows.firstOrNull()
    val operation = installations?.operation
    val updating = operation?.kind == HarnessRuntimeInstallationOperationKind.UPDATE && operation.busy
    val updateFailed = operation?.kind == HarnessRuntimeInstallationOperationKind.UPDATE && !operation.busy &&
        operation.errorCode != null
    val updateRequiredError = runtime.errorCode == "HARNESS_UPDATE_REQUIRED"
    val needsUpdate = (row?.needsUpdate == true || updateRequiredError) && !updating
    val canUpdate = row != null && row.canUpdate
    val booting = runtime.status == HarnessRuntimeStatus.STARTING
    val stopping = runtime.status == HarnessRuntimeStatus.STOPPING
    val failed = runtime.status == HarnessRuntimeStatus.ERROR || runtime.status == HarnessRuntimeStatus.INTERRUPTED
    // A failed start caused by an outdated payload is explained by the update notice, not as a crash.
    val showErrorCard = failed && !updateRequiredError
    val noEnvironments = installations != null && rows.isEmpty() && !installations.isLoading
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    var createOpen by rememberSaveable { mutableStateOf(false) }
    val defaultName = stringResource(R.string.harness_start_environment_default)

    AppScreenScaffold(
        title = stringResource(R.string.harness_start_title),
        subtitle = stringResource(R.string.harness_start_subtitle),
        onBack = onBack,
        modifier = modifier,
        bottomBar = {
            val buttonLabel = when {
                updating -> R.string.harness_start_button_updating
                booting -> R.string.harness_start_button_starting
                stopping -> R.string.harness_start_button_stopping
                else -> R.string.harness_start_button
            }
            val enabled = runtime.canStart && !booting && !stopping && !updating && !(needsUpdate && canUpdate)
            Button(
                onClick = onStart,
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .height(52.dp)
                    .testTag("harness_start_button"),
            ) {
                if (booting || stopping || updating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.size(10.dp))
                }
                Text(
                    stringResource(buttonLabel),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .testTag("harness_start_content"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (noEnvironments) {
                HarnessEnvironmentEmptyState(
                    canCreate = installations?.canCreate == true && operation?.busy != true,
                    onCreate = { createOpen = true },
                )
            } else {
                val extra: @Composable ColumnScope.() -> Unit = {
                    StartCardExtras(
                        runtime = runtime,
                        booting = booting,
                        stopping = stopping,
                        updateRequired = updateRequiredError,
                        updateFailed = updateFailed,
                    )
                }
                val cardRow = (row ?: HarnessRuntimeInstallationUi(
                    id = "focused",
                    name = runtime.instanceLabel.ifBlank { defaultName },
                )).copy(status = runtime.status, needsUpdate = needsUpdate, detail = null)
                if (row != null) {
                    HarnessEnvironmentManagedCard(
                        row = cardRow,
                        selected = true,
                        operation = operation,
                        onInstallationAction = onInstallationAction,
                        modifier = Modifier.testTag("harness_start_environment_card"),
                        showLifecycle = false,
                        exportAvailable = false,
                        extraContent = extra,
                    )
                } else {
                    HarnessEnvironmentCard(
                        row = cardRow,
                        onAction = {},
                        modifier = Modifier.testTag("harness_start_environment_card"),
                        selected = true,
                        showLifecycle = false,
                        showMenu = false,
                        exportAvailable = false,
                        extraContent = extra,
                    )
                }
            }
            operation?.let { current ->
                InstallationOperationBanner(
                    operation = current,
                    onAction = onInstallationAction,
                    modifier = Modifier.testTag("harness_start_operation"),
                )
            }
            if (showErrorCard) {
                ErrorCard(runtime = runtime, onRetry = onRetry, onViewLog = onViewLog)
            }
            HarnessBackgroundWarningNotice()
            if (rows.size > 1) {
                OutlinedButton(
                    onClick = { pickerOpen = true },
                    enabled = !booting && !stopping && !updating,
                    modifier = Modifier.fillMaxWidth().testTag("harness_start_switch_environment"),
                ) {
                    Text(stringResource(R.string.harness_environment_switch), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (installations != null) {
                TextButton(
                    onClick = onManageEnvironments,
                    modifier = Modifier.fillMaxWidth().testTag("harness_start_manage_environments"),
                ) {
                    Text(
                        stringResource(R.string.harness_start_manage_environments),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!showErrorCard) {
                TextButton(
                    onClick = onViewLog,
                    modifier = Modifier.fillMaxWidth().testTag("harness_start_view_log"),
                ) {
                    Text(stringResource(R.string.harness_start_view_log), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    if (pickerOpen) {
        HarnessEnvironmentPickerSheet(
            rows = rows,
            selectedId = row?.id,
            enabled = !booting && !stopping && !updating,
            onSelect = { id -> onInstallationAction(HarnessRuntimeInstallationAction.Select(id)) },
            onDismiss = { pickerOpen = false },
        )
    }
    if (createOpen) {
        RuntimeInstallationNameDialog(
            title = stringResource(R.string.harness_installations_create_title),
            description = stringResource(R.string.harness_installations_create_description),
            confirmLabel = stringResource(R.string.harness_installations_create),
            initialName = "",
            onDismiss = { createOpen = false },
            onConfirm = { name ->
                createOpen = false
                onInstallationAction(HarnessRuntimeInstallationAction.Create(name))
            },
        )
    }
}

/** Endpoint, boot progress and update notices shown inside the Start screen's environment card. */
@Composable
private fun ColumnScope.StartCardExtras(
    runtime: HarnessRuntimeUiState,
    booting: Boolean,
    stopping: Boolean,
    updateRequired: Boolean,
    updateFailed: Boolean,
) {
    runtime.endpointLabel?.takeIf { it.isNotBlank() }?.let {
        Text(
            it,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (updateRequired || updateFailed) {
        Text(
            stringResource(
                if (updateFailed) R.string.harness_start_update_failed else R.string.harness_start_update_required_title,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = if (updateFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.testTag("harness_start_update_notice"),
        )
    }
    if (booting || stopping) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        Text(
            runtime.phaseLabel?.takeIf { it.isNotBlank() }
                ?: stringResource(if (booting) R.string.harness_start_booting else R.string.harness_start_stopping),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("harness_start_phase"),
        )
    }
}

@Composable
private fun ErrorCard(runtime: HarnessRuntimeUiState, onRetry: () -> Unit, onViewLog: () -> Unit) {
    val error = MaterialTheme.colorScheme.error
    AppSectionCard(
        modifier = Modifier.testTag("harness_start_error_card"),
        shape = AppChromeDefaults.InnerCardShape,
        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.Warning, null, tint = error, modifier = Modifier.size(22.dp))
                Text(
                    stringResource(
                        if (runtime.status == HarnessRuntimeStatus.INTERRUPTED) {
                            R.string.harness_start_error_interrupted_title
                        } else {
                            R.string.harness_start_error_title
                        },
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
            }
            runtime.detail?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            runtime.errorCode?.takeIf { it.isNotBlank() }?.let {
                Text(
                    stringResource(R.string.harness_start_error_code, it),
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onRetry,
                    enabled = runtime.canStart,
                    modifier = Modifier.weight(1f).testTag("harness_start_retry"),
                ) { Text(stringResource(R.string.harness_start_retry), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                OutlinedButton(
                    onClick = onViewLog,
                    modifier = Modifier.weight(1f).testTag("harness_start_view_log"),
                ) { Text(stringResource(R.string.harness_start_view_log), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}
