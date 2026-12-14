package com.example.llamadroid.ui.ai.llama.servers

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.example.llamadroid.R
import com.example.llamadroid.service.LlamaProcessTelemetry
import java.util.Locale

/** One-line live process telemetry of a running local llama-server (hidden when no sample exists). */
@Composable
fun LlamaTelemetryLine(port: Int, modifier: Modifier = Modifier) {
    val flow = remember(port) { LlamaProcessTelemetry.observe(port) }
    val sample: com.example.llamadroid.service.LlamaProcTelemetry? by flow.collectAsState(initial = null)
    val t = sample ?: return
    fun gb(b: Long) = String.format(Locale.getDefault(), "%.1f", b / 1073741824.0)
    val parts = listOfNotNull(
        t.readMBps?.let { stringResource(R.string.llama_telemetry_read, String.format(Locale.getDefault(), "%.0f", it)) },
        t.faultsPerSec?.let { stringResource(R.string.llama_telemetry_faults, String.format(Locale.getDefault(), "%.0f", it)) },
        t.rssBytes?.let { stringResource(R.string.llama_telemetry_rss, gb(it)) },
        t.swapBytes?.let { stringResource(R.string.llama_telemetry_swap, gb(it)) },
        t.freeRamBytes?.let { stringResource(R.string.llama_telemetry_free, gb(it)) }
    )
    if (parts.isEmpty()) return
    Text(
        parts.joinToString(" · "),
        modifier = modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis
    )
}
