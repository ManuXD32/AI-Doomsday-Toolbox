package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.harness.HarnessAppRuntime
import kotlinx.coroutines.flow.MutableStateFlow

/** Small dismissible notice for a failed background task; separate from the red lifecycle card. */
@Composable
internal fun HarnessBackgroundWarningNotice(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val runtime = remember(context) { runCatching { HarnessAppRuntime.focused(context) }.getOrNull() }
    val flow = remember(runtime) { runtime?.backgroundWarning ?: MutableStateFlow<String?>(null) }
    val code by flow.collectAsState()
    code?.let { HarnessBackgroundWarningRow(it, { runtime?.dismissBackgroundWarning() }, modifier) }
}

@Composable
internal fun HarnessBackgroundWarningRow(code: String, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth().testTag("harness_background_warning"),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.harness_background_warning), style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()) {
                Text(
                    stringResource(R.string.harness_background_warning_code, code),
                    style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.harness_background_warning_dismiss)) }
            }
        }
    }
}
