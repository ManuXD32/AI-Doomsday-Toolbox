package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.harness.HarnessSubagentConfig
import com.example.llamadroid.harness.HarnessToolsMode

/** Models page block: which agent tool set new chats get (Auto / Compact / Full). */
@Composable
internal fun HarnessToolsModeSection(
    mode: HarnessToolsMode,
    onAction: (NativeHarnessUiAction) -> Unit,
    modifier: Modifier = Modifier,
    subagents: HarnessSubagentConfig = HarnessSubagentConfig(),
) {
    Column(
        modifier = modifier.fillMaxWidth().testTag("harness_tools_mode"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.harness_tools_mode_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            stringResource(R.string.harness_tools_mode_description),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HarnessToolsMode.entries.forEach { option ->
            val (title, detail) = when (option) {
                HarnessToolsMode.AUTO -> R.string.harness_tools_mode_auto to R.string.harness_tools_mode_auto_detail
                HarnessToolsMode.COMPACT -> R.string.harness_tools_mode_compact to R.string.harness_tools_mode_compact_detail
                HarnessToolsMode.FULL -> R.string.harness_tools_mode_full to R.string.harness_tools_mode_full_detail
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .selectable(
                        selected = mode == option,
                        role = Role.RadioButton,
                        onClick = { onAction(NativeHarnessUiAction.SetHarnessToolsMode(option)) },
                    )
                    .testTag("harness_tools_mode_${option.storageValue}"),
                verticalAlignment = Alignment.Top,
            ) {
                // 48dp-high radio box centred on the first (title) line.
                RadioButton(selected = mode == option, onClick = null, modifier = Modifier.padding(top = 0.dp))
                Column(modifier = Modifier.weight(1f).padding(start = 8.dp, top = 2.dp, bottom = 2.dp)) {
                    Text(stringResource(title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        stringResource(detail),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Text(
            stringResource(R.string.harness_r31d_subagents_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            stringResource(R.string.harness_r31d_subagents_description),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HarnessSubagentControl(
            config = subagents,
            onChange = { enabled, limit -> onAction(NativeHarnessUiAction.SetSubagents(enabled, limit)) },
        )
    }
}

/** Short hint after the last message of a started chat on a small model; the button sits on its own line. */
@Composable
internal fun HarnessCompactChatHint(
    onAction: (NativeHarnessUiAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().testTag("harness_compact_chat_hint"),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            stringResource(R.string.harness_compact_chat_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(onClick = { onAction(NativeHarnessUiAction.StartCompactChat) }) {
            Text(stringResource(R.string.harness_compact_chat_action), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
