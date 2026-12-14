package com.example.llamadroid.ui.ai.llama.servers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.data.LlamaExtraSettings
import com.example.llamadroid.service.LlamaExtraOptions

/** Experimental Hexagon op batching knobs (empty = engine default); shown only for the NPU engine. */
@Composable
fun NpuExperimentFields(extra: LlamaExtraSettings, modifier: Modifier = Modifier) {
    val options by extra.options.collectAsState()
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NpuIntField(R.string.llm_r42_npu_opbatch, options.hexOpBatch) { v -> extra.update { it.copy(hexOpBatch = v) } }
        NpuIntField(R.string.llm_r42_npu_opqueue, options.hexOpQueue) { v -> extra.update { it.copy(hexOpQueue = v) } }
        NpuIntField(R.string.llm_r42_npu_oppoll, options.hexOpPoll) { v -> extra.update { it.copy(hexOpPoll = v) } }
        Text(
            stringResource(R.string.llm_r42_npu_experiment_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun NpuIntField(labelRes: Int, value: Int?, onChange: (Int?) -> Unit) {
    OutlinedTextField(
        value = value?.toString().orEmpty(),
        onValueChange = { text ->
            val digits = text.filter { it.isDigit() }.take(MAX_DIGITS)
            onChange(digits.toIntOrNull()?.takeIf { it <= LlamaExtraOptions.MAX_HEX_VALUE })
        },
        label = { Text(stringResource(labelRes), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth()
    )
}

private const val MAX_DIGITS = 7
