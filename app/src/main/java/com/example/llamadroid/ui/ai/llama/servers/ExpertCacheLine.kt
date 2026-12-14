package com.example.llamadroid.ui.ai.llama.servers

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.example.llamadroid.R
import com.example.llamadroid.data.repository.UnifiedServer
import com.example.llamadroid.service.LlamaMoeCacheStats
import com.example.llamadroid.service.MoeCacheSummary
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Last expert-cache summary of a managed local server, parsed from the per-session pinned-lines sidecar
 * (outside the bounded log tail; cleared when the session launches again). llama.cpp prints it only
 * at shutdown. Hidden until one exists.
 */
@Composable
fun ExpertCacheLine(server: UnifiedServer, viewModel: ServerRegistryViewModel, modifier: Modifier = Modifier) {
    var summary by remember(server.key) { mutableStateOf<MoeCacheSummary?>(null) }
    LaunchedEffect(server.key, server.status) {
        summary = LlamaMoeCacheStats.parse(viewModel.readPinnedLines(server).moeCache)
        // The summary appears a moment after a stop; check once more.
        delay(RECHECK_MS)
        summary = LlamaMoeCacheStats.parse(viewModel.readPinnedLines(server).moeCache)
    }
    val s = summary ?: return
    if (s.hits == 0L && s.misses == 0L) {
        PinnedDiagText(stringResource(R.string.llm_r43_moe_cache_unused), modifier)
        return
    }
    val rate = String.format(Locale.getDefault(), "%.1f", s.hitRatePercent)
    val head = stringResource(R.string.llm_r42_moe_cache_last, rate, s.hits.toString(), s.misses.toString())
    val text = s.directIoBytes?.let {
        val gb = String.format(Locale.getDefault(), "%.1f", it / 1073741824.0)
        head + " · " + stringResource(R.string.llm_r42_moe_cache_direct, gb)
    } ?: head
    PinnedDiagText(text, modifier)
}

private const val RECHECK_MS = 3_000L

@Composable
internal fun PinnedDiagText(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis
    )
}
