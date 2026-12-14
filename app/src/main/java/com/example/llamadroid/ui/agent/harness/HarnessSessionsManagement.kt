package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.ui.components.AppChromeDefaults
import com.example.llamadroid.ui.components.AppPageHeader
import com.example.llamadroid.ui.components.AppSectionCard
import kotlinx.coroutines.flow.first

@Composable
internal fun HarnessSessionsTab(
    state: NativeHarnessUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            AppSectionCard(shape = AppChromeDefaults.InnerCardShape) {
                AppPageHeader(
                    title = stringResource(R.string.harness_sessions_title),
                    subtitle = stringResource(R.string.harness_sessions_description),
                    trailing = {
                        IconButton(onClick = { onAction(NativeHarnessUiAction.CreateSession) }) {
                            Icon(Icons.Default.Add, stringResource(R.string.harness_new_session))
                        }
                    }
                )
            }
        }
        items(state.sessions, key = { it.id }) { session ->
            HarnessSessionCard(
                session = session,
                deleting = session.id in state.deletingSessionIds,
                deletionFailed = session.id in state.failedSessionDeletionIds,
                onAction = onAction,
            )
        }
        item {
            HarnessWorkspaceCard(state = state, onAction = onAction)
        }
        item {
            HarnessWorkspaceManagerCard(
                state = state.workspaceManager,
                sessions = state.sessions,
                onAction = onAction
            )
        }
        if (state.legacyHistoryAvailable) {
            item {
                AppSectionCard(shape = AppChromeDefaults.InnerCardShape) {
                    Text(
                        stringResource(R.string.harness_legacy_history_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(stringResource(R.string.harness_legacy_history_description))
                    OutlinedButton(
                        onClick = { onAction(NativeHarnessUiAction.OpenLegacyHistory) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.History, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.harness_open_legacy_history))
                    }
                }
            }
        }
    }
}
@Composable
internal fun HarnessSessionCard(
    session: HarnessSessionUiState,
    deleting: Boolean,
    deletionFailed: Boolean,
    onAction: (NativeHarnessUiAction) -> Unit
) {
    var renaming by rememberSaveable(session.id) { mutableStateOf(false) }
    var titleDraft by rememberSaveable(session.id) { mutableStateOf(session.title) }
    AppSectionCard(
        shape = AppChromeDefaults.InnerCardShape,
        containerColor = if (session.isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.62f)
        } else {
            MaterialTheme.colorScheme.surface
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                if (renaming) {
                    OutlinedTextField(
                        value = titleDraft,
                        onValueChange = { titleDraft = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.harness_session_title_label)) },
                        singleLine = true
                    )
                } else {
                    Text(
                        session.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    session.projectFolder,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    stringResource(R.string.harness_session_backend, session.backendLabel),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                session.lastActivityLabel?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (session.unreadCount > 0) {
                Text(
                    stringResource(R.string.harness_unread_count, session.unreadCount),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            HarnessSessionOverflowCardActions(
                session = session,
                deleting = deleting,
                deletionFailed = deletionFailed,
                onAction = onAction,
            )
            if (!renaming) {
                OutlinedButton(
                    onClick = { onAction(NativeHarnessUiAction.SelectSession(session.id)) },
                    enabled = !deleting,
                ) {
                    Text(stringResource(if (session.isSelected) R.string.harness_selected else R.string.harness_open))
                }
            }
        }
        if (deleting) {
            Text(
                stringResource(R.string.harness_session_delete_pending),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
        } else if (deletionFailed) {
            Text(
                stringResource(R.string.harness_session_delete_retry),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (renaming) {
                Button(
                    onClick = {
                        onAction(NativeHarnessUiAction.RenameSession(session.id, titleDraft.trim()))
                        renaming = false
                    },
                    enabled = titleDraft.isNotBlank() && !deleting
                ) {
                    Text(stringResource(R.string.harness_save))
                }
                OutlinedButton(onClick = { renaming = false }, enabled = !deleting) {
                    Text(stringResource(R.string.harness_cancel))
                }
            } else if (session.canRename && !deleting) {
                OutlinedButton(onClick = { renaming = true }) {
                    Text(stringResource(R.string.harness_rename))
                }
            }
            if (session.canFork && !deleting) {
                OutlinedButton(onClick = { onAction(NativeHarnessUiAction.ForkSession(session.id)) }) {
                    Text(stringResource(R.string.harness_fork))
                }
            }
            if (session.canArchive && !deleting) {
                OutlinedButton(onClick = { onAction(NativeHarnessUiAction.ArchiveSession(session.id)) }) {
                    Text(stringResource(R.string.harness_archive))
                }
            }
            if (session.canUnarchive && !deleting) {
                OutlinedButton(onClick = { onAction(NativeHarnessUiAction.UnarchiveSession(session.id)) }) {
                    Text(stringResource(R.string.harness_unarchive))
                }
            }
            OutlinedButton(
                onClick = { onAction(NativeHarnessUiAction.ExportSessionLog(session.id)) },
                enabled = !deleting,
            ) {
                Text(stringResource(R.string.harness_session_export))
            }
        }
    }
}
@Composable
internal fun HarnessWorkspaceCard(
    state: NativeHarnessUiState,
    onAction: (NativeHarnessUiAction) -> Unit
) {
    AppSectionCard(shape = AppChromeDefaults.InnerCardShape) {
        HarnessSectionHeading(
            title = stringResource(R.string.harness_workspace_title),
            icon = Icons.Default.Folder
        )
        HarnessValueLine(stringResource(R.string.harness_workspace_project), state.workspace.projectFolder)
        HarnessValueLine(stringResource(R.string.harness_workspace_backend), state.workspace.backendLabel)
        state.workspace.rootLabel?.let { HarnessValueLine(stringResource(R.string.harness_workspace_root), it) }
        state.workspace.runStatusLabel?.let { HarnessValueLine(stringResource(R.string.harness_workspace_run), it) }
        OutlinedButton(
            onClick = { onAction(NativeHarnessUiAction.OpenWorkspace) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Folder, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.harness_open_workspace))
        }
        OutlinedButton(
            onClick = { onAction(NativeHarnessUiAction.OpenProjectIntegration) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Tune, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.harness_app_tools))
        }
    }
}

@Composable
internal fun HarnessSessionOverflowCardActions(
    session: HarnessSessionUiState,
    deleting: Boolean,
    deletionFailed: Boolean = false,
    onAction: (NativeHarnessUiAction) -> Unit,
) {
    var menuOpen by rememberSaveable(session.id) { mutableStateOf(false) }
    var confirmDelete by rememberSaveable(session.id) { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { menuOpen = true },
            enabled = !deleting || deletionFailed,
            modifier = Modifier.testTag("harness_session_actions_${session.id}"),
        ) { Icon(Icons.Default.MoreVert, stringResource(R.string.harness_session_actions)) }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = {
                    Text(stringResource(if (deletionFailed) R.string.harness_session_delete_retry_action else R.string.harness_session_delete))
                },
                leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) },
                onClick = { menuOpen = false; confirmDelete = true },
            )
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.harness_session_delete_confirm_title)) },
            text = { Text(stringResource(R.string.harness_session_delete_confirm_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onAction(NativeHarnessUiAction.DeleteSession(session.id))
                    },
                    enabled = !deleting || deletionFailed,
                ) {
                    Text(
                        stringResource(if (deletionFailed) R.string.harness_session_delete_retry_action else R.string.harness_session_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.harness_cancel)) } },
        )
    }
}
