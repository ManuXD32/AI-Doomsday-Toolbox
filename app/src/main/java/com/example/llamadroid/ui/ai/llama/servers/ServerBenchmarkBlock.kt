package com.example.llamadroid.ui.ai.llama.servers

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.data.repository.UnifiedServer
import com.example.llamadroid.service.BenchReportInfo
import com.example.llamadroid.service.BenchRun
import com.example.llamadroid.service.LlamaBenchParsers
import com.example.llamadroid.service.LlamaServerBenchmark
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** Benchmark button + result card for a running local llama-server (lives inside the scrolling sheet). */
@Composable
fun ServerBenchmarkBlock(server: UnifiedServer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var job by remember(server.port) { mutableStateOf<Job?>(null) }
    var progress by remember(server.port) { mutableStateOf<Pair<Int, Int>?>(null) }
    var runs by remember(server.port) { mutableStateOf<List<BenchRun>>(emptyList()) }
    var report by remember(server.port) { mutableStateOf<String?>(null) }
    var error by remember(server.port) { mutableStateOf<String?>(null) }
    val running = job?.isActive == true
    val cancelledText = stringResource(R.string.bench_cancelled)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = {
                    error = null
                    report = null
                    runs = emptyList()
                    job = scope.launch {
                        try {
                            val result = LlamaServerBenchmark.run(server.port) { i, n -> progress = i to n }
                            val info = withContext(Dispatchers.IO) {
                                BenchReportInfo(
                                    modelFile = server.modelName,
                                    engine = server.engine,
                                    argvFingerprint = LlamaServerBenchmark.argvFingerprint(server.port),
                                    nativeCommit = LlamaServerBenchmark.nativeCommit(context)
                                )
                            }
                            runs = result
                            report = LlamaBenchParsers.reportText(info, result)
                        } catch (e: CancellationException) {
                            error = cancelledText
                            throw e
                        } catch (e: Exception) {
                            error = e.message ?: e.javaClass.simpleName
                        } finally {
                            progress = null
                        }
                    }
                },
                enabled = !running,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Speed, contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(
                    progress?.let { stringResource(R.string.bench_progress, it.first, it.second) }
                        ?: stringResource(R.string.bench_button),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (running) {
                TextButton(onClick = { job?.cancel() }) { Text(stringResource(R.string.bench_cancel)) }
            }
        }
        error?.let {
            Text(
                stringResource(R.string.bench_failed, it),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
        }
        val text = report
        if (text != null && runs.isNotEmpty()) {
            Surface(
                tonalElevation = 2.dp,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.bench_result_title), style = MaterialTheme.typography.titleSmall)
                    Text(text, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("benchmark", text))
                    }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null)
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.bench_copy))
                    }
                }
            }
        }
    }
}
