package com.example.llamadroid.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.example.llamadroid.R
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.service.ThermalGuard
import kotlin.math.roundToInt

/** Run option: pause the native job while the CPU is hot. Shared by Image Gen and Video Gen. */
@Composable
internal fun ThermalGuardToggle() {
    val context = LocalContext.current
    val settings = remember { SettingsRepository(context) }
    val enabled by settings.thermalGuardEnabled.collectAsState()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.thermal_guard_toggle),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = enabled, onCheckedChange = { settings.setThermalGuardEnabled(it) })
    }
    Text(
        stringResource(R.string.thermal_guard_desc),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    ThermalGuardPausedLine()
}

/** "Paused to cool down · N °C"; renders nothing unless the guard has paused the running job. */
@Composable
internal fun ThermalGuardPausedLine() {
    val guard by ThermalGuard.state.collectAsState()
    if (guard.paused) {
        Text(
            stringResource(R.string.thermal_guard_paused, guard.temperatureC?.roundToInt() ?: 0),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
