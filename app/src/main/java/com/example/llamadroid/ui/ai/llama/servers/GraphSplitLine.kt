package com.example.llamadroid.ui.ai.llama.servers

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.example.llamadroid.data.repository.UnifiedServer

/** Latest "Graph splits: ..." diagnostic of the session, read from the pinned-lines sidecar. */
@Composable
fun GraphSplitLine(server: UnifiedServer, viewModel: ServerRegistryViewModel, modifier: Modifier = Modifier) {
    var line by remember(server.key) { mutableStateOf<String?>(null) }
    LaunchedEffect(server.key, server.status) {
        line = viewModel.readPinnedLines(server).graphSplits
        kotlinx.coroutines.delay(GRAPH_RECHECK_MS)
        line = viewModel.readPinnedLines(server).graphSplits
    }
    val text = line?.let { it.substring(it.indexOf("Graph splits:")) } ?: return
    PinnedDiagText(text, modifier)
}

private const val GRAPH_RECHECK_MS = 3_000L
