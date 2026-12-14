package com.example.llamadroid.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.service.EngineEnvOverrides
import com.example.llamadroid.service.EngineEnvOverrides.Toggle

@Composable
fun EngineCompatibilitySection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(EngineEnvOverrides.enabledToggles(context.filesDir)) }
    Card(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.engine_env_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.engine_env_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Toggle.entries.forEach { toggle ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = toggle in enabled,
                        onCheckedChange = { on ->
                            EngineEnvOverrides.setEnabled(context.filesDir, toggle, on)
                            enabled = if (on) enabled + toggle else enabled - toggle
                        }
                    )
                    Text(
                        stringResource(engineEnvLabel(toggle)),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

private fun engineEnvLabel(toggle: Toggle): Int = when (toggle) {
    Toggle.VK_DISABLE_INTEGER_DOT_PRODUCT -> R.string.engine_env_vk_int_dot
    Toggle.VK_DISABLE_MMVQ -> R.string.engine_env_vk_mmvq
    Toggle.VK_DISABLE_F16 -> R.string.engine_env_vk_f16
    Toggle.VK_DISABLE_FUSION -> R.string.engine_env_vk_fusion
    Toggle.VK_DISABLE_MULTI_ADD -> R.string.engine_env_vk_multi_add
    Toggle.VK_DISABLE_GRAPH_OPTIMIZE -> R.string.engine_env_vk_graph_optimize
    Toggle.VK_DISABLE_COOPMAT -> R.string.engine_env_vk_coopmat
    Toggle.HEXAGON_DISABLE_REPACK -> R.string.engine_env_hexagon_repack
}
