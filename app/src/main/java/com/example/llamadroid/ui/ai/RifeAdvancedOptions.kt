package com.example.llamadroid.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R

/** RIFE quality options: spatial TTA (-x), temporal TTA (-z), UHD (-u) and optional thread spec (-j). */
@Composable
internal fun RifeAdvancedOptions(
    spatialTta: Boolean,
    onSpatialTta: (Boolean) -> Unit,
    temporalTta: Boolean,
    onTemporalTta: (Boolean) -> Unit,
    uhdMode: Boolean,
    onUhdMode: (Boolean) -> Unit,
    threadSpec: String,
    onThreadSpec: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.rife_advanced_title), style = MaterialTheme.typography.labelLarge)
        RifeSwitch(R.string.rife_tta_spatial, R.string.rife_tta_spatial_hint, spatialTta, onSpatialTta)
        RifeSwitch(R.string.rife_tta_temporal, R.string.rife_tta_temporal_hint, temporalTta, onTemporalTta)
        RifeSwitch(R.string.rife_uhd, R.string.rife_uhd_hint, uhdMode, onUhdMode)
        OutlinedTextField(
            value = threadSpec,
            onValueChange = { onThreadSpec(it.filter { c -> c.isDigit() || c == ':' }.take(8)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(R.string.rife_threads_label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingText = { Text(stringResource(R.string.rife_threads_hint)) }
        )
    }
}

@Composable
private fun RifeSwitch(label: Int, hint: Int, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(label))
            Text(
                stringResource(hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = value, onCheckedChange = onChange)
    }
}
