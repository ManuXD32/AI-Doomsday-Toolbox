package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.llamadroid.R
import com.example.llamadroid.harness.HARNESS_SUBAGENT_MAX_LIMIT
import com.example.llamadroid.harness.HARNESS_SUBAGENT_MIN_LIMIT
import com.example.llamadroid.harness.HarnessSubagentConfig

/** Small pill used by the composer's chip row (Plan, Subagents). */
@Composable
internal fun HarnessComposerChip(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingIcon: ImageVector? = null,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = modifier.widthIn(max = 170.dp).testTag(tag),
    ) {
        Row(
            modifier = Modifier.heightIn(min = 32.dp).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (trailingIcon != null) Icon(trailingIcon, contentDescription = null, modifier = Modifier.size(14.dp))
        }
    }
}

/** Switch plus a 1-8 stepper; shared by the composer sheet and the Models page. */
@Composable
internal fun HarnessSubagentControl(
    config: HarnessSubagentConfig,
    onChange: (Boolean, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth().testTag("harness_subagent_control"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(R.string.harness_r31d_subagents_switch),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = config.enabled,
                onCheckedChange = { onChange(it, config.maxActiveSubagents) },
                modifier = Modifier.testTag("harness_subagent_switch"),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(R.string.harness_r31d_subagents_limit),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = { onChange(config.enabled, config.maxActiveSubagents - 1) },
                enabled = config.enabled && config.maxActiveSubagents > HARNESS_SUBAGENT_MIN_LIMIT,
                modifier = Modifier.testTag("harness_subagent_minus"),
            ) { Icon(Icons.Default.Remove, stringResource(R.string.harness_r31d_subagents_less)) }
            Text(config.maxActiveSubagents.toString(), style = MaterialTheme.typography.titleMedium)
            IconButton(
                onClick = { onChange(config.enabled, config.maxActiveSubagents + 1) },
                enabled = config.enabled && config.maxActiveSubagents < HARNESS_SUBAGENT_MAX_LIMIT,
                modifier = Modifier.testTag("harness_subagent_plus"),
            ) { Icon(Icons.Default.Add, stringResource(R.string.harness_r31d_subagents_more)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HarnessSubagentSheet(
    config: HarnessSubagentConfig,
    onChange: (Boolean, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.harness_r31d_subagents_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.harness_r31d_subagents_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HarnessSubagentControl(config, onChange)
        }
    }
}
