package com.example.llamadroid.ui.ai.llama.servers

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.example.llamadroid.R
import com.example.llamadroid.data.repository.UnifiedServer
import com.example.llamadroid.service.RamStopNote
import java.util.Locale

/**
 * "Stopped to free memory for X: needs N GB, M GB free" for a server that the RAM step stopped, read from
 * the pinned-lines sidecar (cleared when the session launches again). Hidden when there is none.
 */
@Composable
fun RamStopLine(server: UnifiedServer, viewModel: ServerRegistryViewModel, modifier: Modifier = Modifier) {
    var note by remember(server.key) { mutableStateOf<RamStopNote?>(null) }
    var idleMinutes by remember(server.key) { mutableStateOf<Int?>(null) }
    LaunchedEffect(server.key, server.status) {
        val lines = viewModel.readPinnedLines(server)
        note = lines.ramStop
        idleMinutes = lines.idleStopMinutes
    }
    val n = note
    if (n != null) {
        PinnedDiagText(
            stringResource(R.string.r44_ram_stop_line, n.forName, gbText(n.neededBytes), gbText(n.availBytes)),
            modifier
        )
    }
    val idle = idleMinutes
    if (idle != null && n == null) {
        PinnedDiagText(pluralStringResource(R.plurals.r45_idle_stop_line, idle, idle), modifier)
    }
}

private fun gbText(bytes: Long): String = String.format(Locale.US, "%.1f", bytes / (1024.0 * 1024.0 * 1024.0))
