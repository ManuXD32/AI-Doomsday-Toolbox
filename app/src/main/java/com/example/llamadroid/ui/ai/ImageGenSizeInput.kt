package com.example.llamadroid.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R

/** True when [text] is a whole number outside [range] (blank or non-numeric text is not flagged). */
internal fun imageGenDimensionOutOfRange(text: String, range: IntRange): Boolean {
    val parsed = text.toIntOrNull() ?: return false
    return parsed !in range
}

/** Value committed when the field loses focus: the parsed text clamped into [range], else [fallback]. */
internal fun imageGenDimensionCommit(text: String, range: IntRange, fallback: Int): Int =
    text.toIntOrNull()?.coerceIn(range.first, range.last) ?: fallback

/**
 * Full-width slider plus number field for image dimensions. The field keeps its own draft so an
 * out-of-range number (64 while typing 640) is shown with an error and the allowed range instead
 * of silently snapping back; in-range values apply live and the draft is clamped on blur.
 */
@Composable
internal fun ImageGenRangedIntInput(
    value: Int,
    onValueChange: (Int) -> Unit,
    range: IntRange,
    label: String,
    modifier: Modifier = Modifier
) {
    var text by remember { mutableStateOf(value.toString()) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(value, focused) {
        if (!focused) text = value.toString()
    }
    val outOfRange = imageGenDimensionOutOfRange(text, range)
    Column(modifier = modifier.fillMaxWidth()) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Slider(
                value = value.coerceIn(range.first, range.last).toFloat(),
                onValueChange = { onValueChange(it.toInt()) },
                valueRange = range.first.toFloat()..range.last.toFloat(),
                modifier = Modifier.weight(1f).padding(top = 12.dp)
            )
            OutlinedTextField(
                value = text,
                onValueChange = { raw ->
                    val digits = raw.filter(Char::isDigit).take(5)
                    text = digits
                    digits.toIntOrNull()?.takeIf { it in range }?.let(onValueChange)
                },
                singleLine = true,
                isError = outOfRange,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                textStyle = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .widthIn(min = 88.dp, max = 128.dp)
                    .onFocusChanged { state ->
                        if (focused && !state.isFocused) {
                            val committed = imageGenDimensionCommit(text, range, value)
                            text = committed.toString()
                            onValueChange(committed)
                        }
                        focused = state.isFocused
                    }
            )
        }
        Text(
            text = stringResource(
                if (outOfRange) R.string.imagegen_dimension_out_of_range else R.string.imagegen_dimension_range,
                range.first,
                range.last
            ),
            style = MaterialTheme.typography.bodySmall,
            color = if (outOfRange) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
