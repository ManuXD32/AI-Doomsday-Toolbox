package com.example.llamadroid.ui.agent.harness

import android.provider.OpenableColumns
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.data.db.HarnessWorkspaceEntity
import com.example.llamadroid.harness.HarnessAppRuntime
import com.example.llamadroid.harness.HarnessProjectImportPhase
import com.example.llamadroid.harness.HarnessProjectImportSource
import com.example.llamadroid.harness.HarnessProjectImporter

/** Maps a stable import code to localized copy; raw exception text is never shown. */
@StringRes
internal fun harnessImportErrorRes(code: String?): Int = when (code) {
    "IMPORT_URL_INVALID" -> R.string.harness_import_error_url
    "IMPORT_URL_SCHEME" -> R.string.harness_import_error_scheme
    "IMPORT_URL_CREDENTIALS" -> R.string.harness_import_error_credentials
    "IMPORT_BRANCH_INVALID" -> R.string.harness_import_error_branch
    "IMPORT_PATH_UNSAFE", "IMPORT_SYMLINK_FORBIDDEN", "IMPORT_SPECIAL_ENTRY", "IMPORT_DUPLICATE_ENTRY" ->
        R.string.harness_import_error_unsafe
    "IMPORT_TOO_LARGE", "IMPORT_FILE_TOO_LARGE", "IMPORT_TOO_MANY_ENTRIES", "IMPORT_TOO_DEEP" ->
        R.string.harness_import_error_limits
    "IMPORT_ZIP_INVALID" -> R.string.harness_import_error_zip
    "IMPORT_SOURCE_UNREADABLE" -> R.string.harness_import_error_source
    "IMPORT_GIT_MISSING" -> R.string.harness_import_error_git_missing
    "IMPORT_GIT_AUTH" -> R.string.harness_import_error_git_auth
    "IMPORT_GIT_BRANCH" -> R.string.harness_import_error_git_branch
    "IMPORT_GIT_NOT_FOUND" -> R.string.harness_import_error_git_not_found
    "IMPORT_GIT_NETWORK" -> R.string.harness_import_error_git_network
    "IMPORT_GIT_TIMEOUT" -> R.string.harness_import_error_git_timeout
    else -> R.string.harness_import_error_generic
}

@StringRes
private fun phaseRes(phase: HarnessProjectImportPhase): Int = when (phase) {
    HarnessProjectImportPhase.PREPARING -> R.string.harness_import_phase_preparing
    HarnessProjectImportPhase.COPYING -> R.string.harness_import_phase_copying
    HarnessProjectImportPhase.EXTRACTING -> R.string.harness_import_phase_extracting
    HarnessProjectImportPhase.CLONING -> R.string.harness_import_phase_cloning
    HarnessProjectImportPhase.FINALIZING -> R.string.harness_import_phase_finalizing
}

/**
 * Folder / zip / git-clone entry points shown inside the "new project" dialog. All of them end in
 * the existing workspace creation path; [onImported] receives the registered project.
 */
@Composable
internal fun HarnessProjectImportSection(runtime: HarnessAppRuntime, onImported: (HarnessWorkspaceEntity) -> Unit) {
    val context = LocalContext.current
    val importer = remember(runtime) { HarnessProjectImporter.get(runtime) }
    val importState by importer.state.collectAsState()
    val progress = importState.progress
    var showClone by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf("") }
    var branch by remember { mutableStateOf("") }
    val errorRes = importState.errorCode?.let { harnessImportErrorRes(it) }
    // The import itself runs in the runtime scope; this only consumes its finished result once.
    LaunchedEffect(importState.imported) {
        importState.imported?.let { project -> importer.consume(); onImported(project) }
    }

    fun start(source: HarnessProjectImportSource) = importer.start(source)

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) start(HarnessProjectImportSource.Folder(uri, uri.lastPathSegment.orEmpty()))
    }
    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull() ?: uri.lastPathSegment.orEmpty()
            start(HarnessProjectImportSource.Zip(uri, name))
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.harness_import_section), style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        TextButton(onClick = { folderPicker.launch(null) }, modifier = Modifier.fillMaxWidth(), enabled = progress == null) {
            Text(stringResource(R.string.harness_import_folder), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TextButton(onClick = { zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
            modifier = Modifier.fillMaxWidth(), enabled = progress == null) {
            Text(stringResource(R.string.harness_import_zip), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TextButton(onClick = { showClone = true }, modifier = Modifier.fillMaxWidth(), enabled = progress == null) {
            Text(stringResource(R.string.harness_import_clone), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

    if (showClone) AlertDialog(
        onDismissRequest = { showClone = false },
        title = { Text(stringResource(R.string.harness_import_clone_title), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(url, { url = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.harness_import_clone_url), maxLines = 1, overflow = TextOverflow.Ellipsis) })
            OutlinedTextField(branch, { branch = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.harness_import_clone_branch), maxLines = 1, overflow = TextOverflow.Ellipsis) })
            Text(stringResource(R.string.harness_import_clone_hint), style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
        } },
        confirmButton = { TextButton(enabled = url.isNotBlank(), onClick = {
            showClone = false
            start(HarnessProjectImportSource.Git(url, branch))
        }) { Text(stringResource(R.string.harness_import_clone_start)) } },
        dismissButton = { TextButton(onClick = { showClone = false }) { Text(stringResource(android.R.string.cancel)) } }
    )

    progress?.let { current ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.harness_import_progress_title), maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(stringResource(phaseRes(current.phase)))
                if (current.entries > 0) Text(stringResource(R.string.harness_import_progress_counts,
                    current.entries, Formatter.formatShortFileSize(context, current.bytes)))
                Text(stringResource(R.string.harness_import_cancel_note), style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
            } },
            confirmButton = { TextButton(onClick = { importer.cancel() }) { Text(stringResource(android.R.string.cancel)) } }
        )
    }

    errorRes?.let { res ->
        AlertDialog(onDismissRequest = { importer.consume() },
            title = { Text(stringResource(R.string.harness_import_error_title)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(stringResource(res)) } },
            confirmButton = { TextButton(onClick = { importer.consume() }) { Text(stringResource(android.R.string.ok)) } })
    }
}
