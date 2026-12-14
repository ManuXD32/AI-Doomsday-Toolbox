package com.example.llamadroid.ui.models

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.onnx.qnn.QnnFamily
import com.example.llamadroid.onnx.qnn.QnnImportCheck
import com.example.llamadroid.onnx.qnn.QnnImportException
import com.example.llamadroid.onnx.qnn.QnnImportProblem

/** What the user picked for import: a zip file or a folder (SAF URIs). */
internal data class QnnImportSource(val uri: Uri, val isZip: Boolean, val label: String)

/** Localized one-line reason for a failed import (typed problems, never a raw exception text). */
internal fun qnnImportFailureText(context: Context, error: Throwable): String {
    val reason = (error as? QnnImportException)?.check?.let { qnnProblemsText(context, it) }
        ?: context.getString(R.string.qnn_models_import_err_other)
    return context.getString(R.string.qnn_models_import_failed, reason)
}

internal fun qnnProblemsText(context: Context, check: QnnImportCheck): String = check.problems.joinToString("; ") {
    when (it) {
        QnnImportProblem.MISSING_FILES -> context.getString(R.string.qnn_models_import_err_files, check.missingFiles.joinToString(", "))
        QnnImportProblem.NOT_QNN_CONTEXT -> context.getString(R.string.qnn_models_import_err_runtime)
        QnnImportProblem.WRONG_PRECISION -> context.getString(R.string.qnn_models_import_err_precision)
        QnnImportProblem.ARCH_MISMATCH -> context.getString(R.string.qnn_models_import_err_arch)
        QnnImportProblem.QAIRT_TOO_NEW -> context.getString(R.string.qnn_models_import_err_qairt)
        QnnImportProblem.FAMILY_UNKNOWN -> context.getString(R.string.qnn_models_import_err_family)
        QnnImportProblem.CONTROLNET -> context.getString(R.string.qnn_models_import_err_controlnet)
    }
}

/** Import dialog: pick zip/folder, name it, choose a family (used when there is no metadata.json). Scrollable. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QnnImportDialog(
    source: QnnImportSource?,
    name: String,
    family: QnnFamily,
    onName: (String) -> Unit,
    onFamily: (QnnFamily) -> Unit,
    onPickZip: () -> Unit,
    onPickFolder: () -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.qnn_models_import_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(stringResource(R.string.qnn_models_import_desc), style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPickZip) { Text(stringResource(R.string.qnn_models_import_zip), maxLines = 1) }
                    OutlinedButton(onClick = onPickFolder) { Text(stringResource(R.string.qnn_models_import_folder), maxLines = 1) }
                }
                source?.let {
                    Text(
                        stringResource(R.string.qnn_models_import_picked, it.label),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = onName,
                    label = { Text(stringResource(R.string.qnn_models_import_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(stringResource(R.string.qnn_models_import_family), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    QnnFamily.entries.forEach { option ->
                        FilterChip(
                            selected = family == option,
                            onClick = { onFamily(option) },
                            label = { Text(qnnFamilyLabel(option), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }
                Text(
                    stringResource(R.string.qnn_models_import_family_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    stringResource(R.string.qnn_models_import_unverified_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = source != null && name.isNotBlank()) {
                Text(stringResource(R.string.qnn_models_import_confirm))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}
