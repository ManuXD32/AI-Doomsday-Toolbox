package com.example.llamadroid.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.data.db.ModelEntity
import com.example.llamadroid.onnx.qnn.QnnModelSelectionPrefs
import com.example.llamadroid.onnx.qnn.QnnRunnerCapabilities
import com.example.llamadroid.onnx.qnn.isInstalledQnnBundle
import com.example.llamadroid.onnx.qnn.qnnFamily

/** Installed QNN models the runner can execute, and which one is chosen (persisted in [QnnModelSelectionPrefs]). */
class QnnSelection(val models: List<ModelEntity>, val selected: ModelEntity?, val select: (ModelEntity) -> Unit)

@Composable
fun rememberQnnSelection(installedModels: List<ModelEntity>): QnnSelection {
    val context = LocalContext.current
    var stored by remember { mutableStateOf(QnnModelSelectionPrefs.get(context)) }
    val usable = remember(installedModels) {
        installedModels.filter { it.isInstalledQnnBundle() && it.qnnFamily()?.let(QnnRunnerCapabilities::supports) == true }
            .sortedBy { it.filename.lowercase() }
    }
    return QnnSelection(usable, QnnModelSelectionPrefs.resolve(usable, stored)) {
        QnnModelSelectionPrefs.set(context, it.filename)
        stored = it.filename
    }
}

/** Chip row choosing the model for the next NPU run; wraps so long names never push controls off screen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QnnModelChips(selection: QnnSelection) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        selection.models.forEach { model ->
            FilterChip(
                selected = model.filename == selection.selected?.filename,
                onClick = { selection.select(model) },
                label = { Text(model.filename, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            )
        }
    }
}
