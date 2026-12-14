package com.example.llamadroid.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.annotation.StringRes
import androidx.core.content.edit
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.data.db.ModelEntity
import com.example.llamadroid.data.db.ModelType
import com.example.llamadroid.service.AcceleratorBackend
import com.example.llamadroid.service.AcceleratorBenchRow
import com.example.llamadroid.service.AcceleratorBenchState
import com.example.llamadroid.service.AcceleratorBenchmarkRunner
import com.example.llamadroid.service.AcceleratorDiagnostics
import com.example.llamadroid.service.HexagonBenchmarkStore
import com.example.llamadroid.service.HexagonLaunchSupport
import com.example.llamadroid.util.DeviceAcceleration
import com.example.llamadroid.util.DynamicFeatureManager
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

private const val PREF_LAST_LLM = "last_llm_model_path"
private const val PREF_LAST_SD = "last_sd_model_path"

/** Settings entry: opens the accelerator benchmark dialog. */
@Composable
internal fun AcceleratorBenchmarkEntry(context: Context) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.accel_bench_open), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (open) AcceleratorBenchmarkDialog(context) { open = false }
}

@Composable
private fun AcceleratorBenchmarkDialog(context: Context, onDismiss: () -> Unit) {
    val db = remember { AppDatabase.getDatabase(context) }
    val llmModels by db.modelDao().getModelsByType(ModelType.LLM).collectAsState(initial = emptyList())
    val sdModels by db.modelDao().getModelsByType(ModelType.SD_CHECKPOINT).collectAsState(initial = emptyList())
    val runner = remember { AcceleratorBenchmarkRunner(context) }
    val scope = rememberCoroutineScope()
    val benchPrefs = remember { context.getSharedPreferences("accelerator_benchmark_ui", Context.MODE_PRIVATE) }
    var llmModel by remember { mutableStateOf<ModelEntity?>(null) }
    var sdModel by remember { mutableStateOf<ModelEntity?>(null) }
    val llmRows = remember { mutableStateListOf<AcceleratorBenchRow>() }
    val sdRows = remember { mutableStateListOf<AcceleratorBenchRow>() }
    var running by remember { mutableStateOf(false) }
    var storeVersion by remember { mutableStateOf(0) }
    val selectedLlm = llmModel
        ?: llmModels.firstOrNull { it.path == benchPrefs.getString(PREF_LAST_LLM, null) }
        ?: llmModels.firstOrNull()
    val selectedSd = sdModel
        ?: sdModels.firstOrNull { it.path == benchPrefs.getString(PREF_LAST_SD, null) }
        ?: sdModels.firstOrNull()
    val hexagonInstalled = DynamicFeatureManager.isModuleInstalled(context, DeviceAcceleration.MODULE_LLM_SNAPDRAGON_HEXAGON) &&
        DynamicFeatureManager.isModuleInstalled(context, DeviceAcceleration.MODULE_MEDIA_SNAPDRAGON_HEXAGON)

    fun update(rows: MutableList<AcceleratorBenchRow>, row: AcceleratorBenchRow) {
        val index = rows.indexOfFirst { it.backend == row.backend }
        if (index >= 0) rows[index] = row else rows.add(row)
        storeVersion++
    }

    AlertDialog(
        onDismissRequest = { if (!running) onDismiss() },
        title = { Text(stringResource(R.string.accel_bench_title), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(stringResource(R.string.accel_bench_intro), style = MaterialTheme.typography.bodySmall)
                if (!hexagonInstalled) {
                    OutlinedButton(
                        onClick = {
                            DynamicFeatureManager.installModule(context, DeviceAcceleration.MODULE_LLM_SNAPDRAGON_HEXAGON)
                            DynamicFeatureManager.installModule(context, DeviceAcceleration.MODULE_MEDIA_SNAPDRAGON_HEXAGON)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.accel_bench_install_npu), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }

                Text(stringResource(R.string.accel_bench_llm_section), style = MaterialTheme.typography.titleSmall)
                BenchModelPicker(llmModels, selectedLlm, R.string.accel_bench_no_llm_models, !running) { llmModel = it; benchPrefs.edit { putString(PREF_LAST_LLM, it.path) } }
                Button(
                    enabled = selectedLlm != null && !running,
                    onClick = {
                        val file = File(selectedLlm!!.path)
                        llmRows.clear()
                        running = true
                        scope.launch {
                            try { runner.runLlm(file) { update(llmRows, it) } } finally { running = false }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.accel_bench_run_llm), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                llmRows.forEach { BenchRowView(it, sd = false) }
                if (storeVersion >= 0 && selectedLlm != null && llmRows.any { it.state == AcceleratorBenchState.DONE }) {
                    val prefers = HexagonBenchmarkStore.autoPrefersHexagon(HexagonLaunchSupport.modelKey(File(selectedLlm.path)))
                    Text(
                        stringResource(if (prefers) R.string.accel_bench_auto_yes else R.string.accel_bench_auto_no),
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                Text(stringResource(R.string.accel_bench_sd_section), style = MaterialTheme.typography.titleSmall)
                BenchModelPicker(sdModels, selectedSd, R.string.accel_bench_no_sd_models, !running) { sdModel = it; benchPrefs.edit { putString(PREF_LAST_SD, it.path) } }
                Button(
                    enabled = selectedSd != null && !running,
                    onClick = {
                        val file = File(selectedSd!!.path)
                        sdRows.clear()
                        running = true
                        scope.launch {
                            try { runner.runSd(file) { update(sdRows, it) } } finally { running = false }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.accel_bench_run_sd), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                sdRows.forEach { BenchRowView(it, sd = true) }

                Text(stringResource(R.string.accel_bench_auto_rule), style = MaterialTheme.typography.labelSmall)
                Text(stringResource(R.string.accel_bench_quant_note), style = MaterialTheme.typography.labelSmall)
            }
        },
        confirmButton = {
            if (running) {
                TextButton(onClick = { runner.cancel() }) { Text(stringResource(R.string.accel_bench_cancel)) }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.accel_bench_close)) }
            }
        }
    )
}

@Composable
private fun BenchModelPicker(
    models: List<ModelEntity>,
    selected: ModelEntity?,
    @StringRes emptyRes: Int,
    enabled: Boolean,
    onSelect: (ModelEntity) -> Unit
) {
    if (models.isEmpty()) {
        Text(stringResource(emptyRes), style = MaterialTheme.typography.bodySmall)
        return
    }
    var expanded by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Text(selected?.filename.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        models.forEach { model ->
            DropdownMenuItem(
                text = { Text(model.filename, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                onClick = { onSelect(model); expanded = false }
            )
        }
    }
}

@Composable
private fun BenchRowView(row: AcceleratorBenchRow, sd: Boolean) {
    val name = stringResource(
        when (row.backend) {
            AcceleratorBackend.OPENCL -> R.string.accel_bench_backend_opencl
            AcceleratorBackend.VULKAN -> R.string.accel_bench_backend_vulkan
            AcceleratorBackend.HEXAGON -> R.string.accel_bench_backend_hexagon
            else -> R.string.accel_bench_backend_cpu
        }
    )
    val text = when (row.state) {
        AcceleratorBenchState.PENDING -> stringResource(R.string.accel_bench_state_pending)
        AcceleratorBenchState.RUNNING -> stringResource(R.string.accel_bench_state_running)
        AcceleratorBenchState.NOT_INSTALLED -> stringResource(R.string.accel_bench_state_not_installed)
        AcceleratorBenchState.UNSUPPORTED -> stringResource(R.string.accel_bench_state_unsupported)
        AcceleratorBenchState.CANCELLED -> stringResource(R.string.accel_bench_state_cancelled)
        AcceleratorBenchState.OPENCL_UNAVAILABLE -> stringResource(R.string.accel_bench_state_opencl_unavailable)
        AcceleratorBenchState.CRASHED_AFTER_INIT -> stringResource(
            R.string.accel_bench_state_crashed_after_init, row.detail.orEmpty()
        )
        AcceleratorBenchState.FAILED -> row.detail?.let { stringResource(R.string.accel_bench_state_failed_detail, it) }
            ?: stringResource(R.string.accel_bench_state_failed)
        AcceleratorBenchState.DONE -> if (sd) {
            stringResource(R.string.accel_bench_result_sd, String.format(Locale.US, "%.1f", row.seconds))
        } else {
            stringResource(
                R.string.accel_bench_result_llm,
                String.format(Locale.US, "%.1f", row.pp), String.format(Locale.US, "%.1f", row.tg)
            )
        }
    }
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(name, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(0.38f), maxLines = 2)
            Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(0.62f), maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
        val diagnostics = row.diagnostics
        if (!diagnostics.isNullOrBlank() &&
            (row.state == AcceleratorBenchState.FAILED || row.state == AcceleratorBenchState.OPENCL_UNAVAILABLE ||
                row.state == AcceleratorBenchState.CRASHED_AFTER_INIT)
        ) {
            BenchDetails(diagnostics)
        }
    }
}

/** "Details" expander: selectable, bounded and scrollable engine output with a Copy button. */
@Composable
private fun BenchDetails(diagnostics: String) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val clipLabel = stringResource(R.string.accel_bench_details)
    TextButton(onClick = { expanded = !expanded }) {
        Text(
            stringResource(if (expanded) R.string.accel_bench_details_hide else R.string.accel_bench_details),
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
    if (expanded) {
        val lines = diagnostics.lines().take(AcceleratorDiagnostics.MAX_LINES).joinToString("\n")
        SelectionContainer {
            Text(
                lines,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 240.dp).verticalScroll(rememberScrollState())
            )
        }
        TextButton(onClick = {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText(clipLabel, lines))
        }) { Text(stringResource(R.string.accel_bench_details_copy), maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}
