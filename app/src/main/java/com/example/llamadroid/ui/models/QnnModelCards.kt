package com.example.llamadroid.ui.models

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.onnx.qnn.QnnCatalogEntry
import com.example.llamadroid.onnx.qnn.QnnFamily
import com.example.llamadroid.onnx.qnn.QnnRunnerCapabilities
import com.example.llamadroid.util.FormatUtils

@Composable
internal fun qnnFamilyLabel(family: QnnFamily?): String = when (family) {
    QnnFamily.SD15 -> stringResource(R.string.qnn_models_family_sd15)
    QnnFamily.SD21 -> stringResource(R.string.qnn_models_family_sd21)
    null -> "?"
}

/** Row in the Installed tab: name, family, size, verification state, selection and delete. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QnnInstalledCard(
    name: String,
    family: QnnFamily?,
    sizeBytes: Long,
    valid: Boolean,
    verified: Boolean,
    selected: Boolean,
    usable: Boolean,
    onUse: () -> Unit,
    onDelete: () -> Unit
) {
    Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                qnnFamilyLabel(family) + " · " + FormatUtils.formatFileSize(sizeBytes),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                when {
                    !valid -> StatusChip(stringResource(R.string.qnn_models_invalid), error = true)
                    verified -> StatusChip(stringResource(R.string.qnn_models_verified))
                    else -> StatusChip(stringResource(R.string.qnn_models_unverified))
                }
                if (valid && !usable) StatusChip(stringResource(R.string.qnn_models_needs_engine), error = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (valid && usable) {
                    if (selected) {
                        Text(
                            stringResource(R.string.qnn_models_in_use),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        OutlinedButton(onClick = onUse, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.qnn_models_use), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else {
                    androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                }
                TextButton(onClick = onDelete) { Text(stringResource(R.string.qnn_models_delete), maxLines = 1) }
            }
        }
    }
}

@Composable
private fun StatusChip(label: String, error: Boolean = false) {
    AssistChip(
        onClick = {},
        label = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        colors = androidx.compose.material3.AssistChipDefaults.assistChipColors(
            labelColor = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        )
    )
}

/** Row in the Discover tab for one AI Hub download. [progress] is 0..1, negative when not downloading. */
@Composable
internal fun QnnCatalogCard(
    entry: QnnCatalogEntry,
    installed: Boolean,
    progress: Float,
    onDownload: () -> Unit
) {
    val engineReady = QnnRunnerCapabilities.supports(entry.family)
    Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(entry.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(R.string.qnn_models_chip_line, entry.chipLabel, entry.htpArch, entry.qairt),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val size = FormatUtils.formatFileSize(entry.sizeBytes)
            Text(
                stringResource(if (entry.sizeExact) R.string.qnn_models_size_exact else R.string.qnn_models_size_approx, size),
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                stringResource(R.string.qnn_models_license_line, entry.licenseName),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!engineReady) {
                Text(stringResource(R.string.qnn_models_needs_engine), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
            } else if (entry.htpArch != "v75") {
                Text(stringResource(R.string.qnn_models_arch_untested), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            }
            if (progress >= 0f) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.qnn_models_downloading, (progress * 100).toInt()), style = MaterialTheme.typography.bodySmall)
            }
            Button(
                onClick = onDownload,
                enabled = !installed && progress < 0f,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    stringResource(if (installed) R.string.qnn_models_installed_badge else R.string.qnn_models_download),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
