package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Web
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import android.content.Intent
import android.widget.Toast
import androidx.core.net.toUri
import com.example.llamadroid.R
import com.example.llamadroid.harness.HarnessBrowserUrlResult
import com.example.llamadroid.harness.HarnessLanAccessManager
import kotlinx.coroutines.launch

/** One row of the drawer overflow: single line, ellipsized, closes the menu before acting. */
@Composable
private fun HarnessOverflowItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    DropdownMenuItem(
        text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(icon, contentDescription = null) },
        enabled = enabled,
        onClick = onClick,
        modifier = modifier,
    )
}

/**
 * Returns a callback that ensures the loopback web gateway and opens it in the device browser.
 * Reports a toast when the Harness is not running or no browser can handle the URL.
 */
@Composable
internal fun rememberHarnessOpenInBrowser(): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember(context) { HarnessLanAccessManager.get(context) }
    return {
        scope.launch {
            val messageRes = when (val result = manager.ensureBrowserUrl()) {
                is HarnessBrowserUrlResult.Ready -> {
                    val opened = result.url.isNotEmpty() && runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, result.url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }.isSuccess
                    if (opened) null else R.string.harness_open_in_browser_failed
                }
                HarnessBrowserUrlResult.NotReady -> R.string.harness_open_in_browser_not_ready
                HarnessBrowserUrlResult.Failed -> R.string.harness_open_in_browser_failed
            }
            if (messageRes != null) Toast.makeText(context, messageRes, Toast.LENGTH_LONG).show()
        }
    }
}

/**
 * Single header overflow with four entries: Projects, Models, Settings and Advanced. Advanced swaps
 * the popup content for the rarely used destinations (Runtime and environments, Extensions, System
 * shell, Debian files, Original web UI, App tools, Command history, Export) with a Back row. The popup
 * scrolls on small phones. Chats are listed and managed from the drawer itself.
 */
@Composable
internal fun HarnessSecondaryDestinationMenu(
    onSelected: (HarnessSurfaceTab) -> Unit,
    modifier: Modifier = Modifier,
    onProjects: (() -> Unit)? = null,
    onModels: (() -> Unit)? = null,
    onRecoveryTerminal: (() -> Unit)? = null,
    onRecoveryFileServer: (() -> Unit)? = null,
    onExport: (() -> Unit)? = null,
    onRuntime: (() -> Unit)? = null,
    onAppTools: (() -> Unit)? = null,
    onOpenInBrowser: (() -> Unit)? = null,
    webEnabled: Boolean = true,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    Box(modifier = modifier) {
        IconButton(
            onClick = { advanced = false; expanded = true },
            modifier = Modifier.testTag("harness_secondary_menu"),
        ) {
            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.harness_more_destinations))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (!advanced) {
                if (onProjects != null) {
                    HarnessOverflowItem(
                        stringResource(R.string.harness_projects_title), Icons.Default.Folder,
                        onClick = { expanded = false; onProjects() },
                        modifier = Modifier.testTag("harness_back_to_projects"),
                    )
                }
                HarnessOverflowItem(
                    stringResource(R.string.harness_models_title), Icons.Default.Cloud,
                    onClick = { expanded = false; (onModels ?: { onSelected(HarnessSurfaceTab.SETTINGS) })() },
                    modifier = Modifier.testTag("harness_menu_models"),
                )
                HarnessOverflowItem(
                    stringResource(R.string.harness_tab_settings), Icons.Default.Settings,
                    onClick = { expanded = false; onSelected(HarnessSurfaceTab.SETTINGS) },
                    modifier = Modifier.testTag("harness_menu_settings"),
                )
                if (onOpenInBrowser != null) {
                    HarnessOverflowItem(
                        stringResource(R.string.harness_menu_open_in_browser), Icons.Default.OpenInBrowser,
                        onClick = { expanded = false; onOpenInBrowser() },
                        modifier = Modifier.testTag("harness_menu_open_in_browser"),
                    )
                }
                HarnessOverflowItem(
                    stringResource(R.string.harness_menu_advanced), Icons.Default.Tune,
                    onClick = { advanced = true },
                    modifier = Modifier.testTag("harness_menu_advanced"),
                )
            } else {
                HarnessOverflowItem(
                    stringResource(R.string.harness_menu_advanced_back), Icons.AutoMirrored.Filled.ArrowBack,
                    onClick = { advanced = false },
                    modifier = Modifier.testTag("harness_menu_advanced_back"),
                )
                HarnessOverflowItem(
                    stringResource(R.string.harness_menu_runtime_environments), Icons.Default.Build,
                    onClick = { expanded = false; (onRuntime ?: { onSelected(HarnessSurfaceTab.RUNTIME) })() },
                    modifier = Modifier.testTag("harness_menu_environments"),
                )
                HarnessOverflowItem(
                    stringResource(R.string.harness_tab_extensions), Icons.Default.Extension,
                    onClick = { expanded = false; onSelected(HarnessSurfaceTab.EXTENSIONS) },
                    modifier = Modifier.testTag("harness_menu_extensions"),
                )
                if (onRecoveryTerminal != null) {
                    HarnessOverflowItem(
                        stringResource(R.string.harness_recovery_terminal_menu), Icons.Default.Terminal,
                        onClick = { expanded = false; onRecoveryTerminal() },
                    )
                }
                if (onRecoveryFileServer != null) {
                    HarnessOverflowItem(
                        stringResource(R.string.harness_recovery_debian_files_menu), Icons.Default.Storage,
                        onClick = { expanded = false; onRecoveryFileServer() },
                    )
                }
                HarnessOverflowItem(
                    stringResource(R.string.harness_tab_web), Icons.Default.Web,
                    enabled = webEnabled,
                    onClick = { expanded = false; onSelected(HarnessSurfaceTab.WEB) },
                    modifier = Modifier.testTag("harness_open_web_ui"),
                )
                HarnessOverflowItem(
                    stringResource(R.string.harness_tab_commands), Icons.Default.History,
                    onClick = { expanded = false; onSelected(HarnessSurfaceTab.COMMANDS) },
                    modifier = Modifier.testTag("harness_menu_history"),
                )
                if (onAppTools != null) {
                    HarnessOverflowItem(
                        stringResource(R.string.harness_menu_app_tools), Icons.Default.Tune,
                        onClick = { expanded = false; onAppTools() },
                        modifier = Modifier.testTag(HarnessAppToolsNavigationContract.testTag),
                    )
                }
                if (onExport != null) {
                    HarnessOverflowItem(
                        stringResource(R.string.harness_menu_export), Icons.Default.FileDownload,
                        onClick = { expanded = false; onExport() },
                        modifier = Modifier.testTag("harness_context_runtime_transfer"),
                    )
                }
            }
        }
    }
}

/**
 * Long-press menu of a drawer session row. Pure menu: the owner hosts the rename/delete dialogs so
 * the same actions can also be exposed as accessibility custom actions.
 */
@Composable
internal fun HarnessSessionRowMenu(
    session: HarnessSessionUiState,
    expanded: Boolean,
    onDismiss: () -> Unit,
    deleting: Boolean,
    deletionFailed: Boolean,
    onRename: () -> Unit,
    onFork: () -> Unit,
    onArchive: () -> Unit,
    onUnarchive: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (session.canRename) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.harness_rename), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                onClick = { onDismiss(); onRename() },
                modifier = Modifier.testTag("harness_drawer_row_rename"),
            )
        }
        if (session.canFork) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.harness_fork), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                onClick = { onDismiss(); onFork() },
                modifier = Modifier.testTag("harness_drawer_row_fork"),
            )
        }
        if (session.canArchive) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.harness_archive), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Default.Archive, contentDescription = null) },
                onClick = { onDismiss(); onArchive() },
                modifier = Modifier.testTag("harness_drawer_row_archive"),
            )
        }
        if (session.canUnarchive) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.harness_unarchive), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Default.Unarchive, contentDescription = null) },
                onClick = { onDismiss(); onUnarchive() },
                modifier = Modifier.testTag("harness_drawer_row_unarchive"),
            )
        }
        DropdownMenuItem(
            text = { Text(stringResource(R.string.harness_session_export), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Default.FileDownload, contentDescription = null) },
            onClick = { onDismiss(); onExport() },
            modifier = Modifier.testTag("harness_drawer_row_export"),
        )
        DropdownMenuItem(
            text = {
                Text(
                    stringResource(if (deletionFailed) R.string.harness_session_delete_retry_action else R.string.harness_session_delete),
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            enabled = !deleting || deletionFailed,
            onClick = { onDismiss(); onDelete() },
            modifier = Modifier.testTag("harness_drawer_row_delete"),
        )
    }
}

/** Longest session title the rename field accepts. */
internal const val HARNESS_SESSION_TITLE_MAX = 200

/** What a rename confirms: the trimmed title, or null when it is blank or unchanged. */
internal fun harnessRenameSubmission(initialTitle: String, draft: String): String? =
    draft.trim().takeIf { it.isNotEmpty() && it != initialTitle.trim() }

/** Inline rename dialog for a drawer row; blank or unchanged titles are not submitted. */
@Composable
internal fun HarnessRenameSessionDialog(
    initialTitle: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp) {
            HarnessRenameSessionBody(initialTitle, onDismiss, onConfirm)
        }
    }
}

/** Dialog content on its own so tests can drive it without a window; scrolls on short screens. */
@Composable
internal fun HarnessRenameSessionBody(
    initialTitle: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var title by rememberSaveable { mutableStateOf(initialTitle.take(HARNESS_SESSION_TITLE_MAX)) }
    val submission = harnessRenameSubmission(initialTitle, title)
    Column(
        modifier = modifier.fillMaxWidth().padding(24.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            stringResource(R.string.harness_drawer_rename_title),
            style = MaterialTheme.typography.headlineSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        OutlinedTextField(
            value = title,
            onValueChange = { title = it.take(HARNESS_SESSION_TITLE_MAX) },
            singleLine = true,
            label = { Text(stringResource(R.string.harness_session_title_label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            modifier = Modifier.fillMaxWidth().testTag("harness_drawer_rename_field"),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("harness_drawer_rename_cancel")) {
                Text(stringResource(R.string.harness_cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(
                onClick = { submission?.let(onConfirm) },
                enabled = submission != null,
                modifier = Modifier.testTag("harness_drawer_rename_save"),
            ) { Text(stringResource(R.string.harness_save), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** Delete confirmation shared by the drawer row menu (same copy as the sessions management card). */
@Composable
internal fun HarnessDeleteSessionDialog(
    deletionFailed: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.harness_session_delete_confirm_title)) },
        text = { Text(stringResource(R.string.harness_session_delete_confirm_message)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    stringResource(if (deletionFailed) R.string.harness_session_delete_retry_action else R.string.harness_session_delete),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.harness_cancel)) } },
    )
}
