package com.example.llamadroid.ui.ai.llama.servers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.service.LlamaExtraOptions
import com.example.llamadroid.ui.settings.LlmEnginePicker
import com.example.llamadroid.ui.settings.LlmModeDropdown
import com.example.llamadroid.util.CustomBinaryPackageManager
import com.example.llamadroid.util.DeviceAcceleration

/**
 * Per-server engine choice. [inheritEngine] on = follow Settings -> General (the profile stores null); off = the
 * picker, bound to the draft repo's `llmNativeBinarySelection`, is saved with the server and overrides General. The options, experimental
 * confirmation and on-demand CPU-tier install are the shared Settings -> General implementation.
 */
@Composable
internal fun ServerEngineCard(
    draft: SettingsRepository,
    inheritEngine: Boolean,
    onInheritEngineChange: (Boolean) -> Unit,
    hexagonNoHost: Boolean?,
    onHexagonNoHostChange: (Boolean) -> Unit,
    onOpenGeneralSettings: () -> Unit
) {
    val context = LocalContext.current
    val customPackages = remember { CustomBinaryPackageManager(context).listPackages() }
    val globalSelection by remember { SettingsRepository(context).llmNativeBinarySelection }.collectAsState()
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(R.string.srv_engine_card_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                stringResource(R.string.srv_engine_card_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.srv_engine_use_general),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        stringResource(R.string.srv_engine_currently, globalEngineLabel(globalSelection)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = inheritEngine, onCheckedChange = onInheritEngineChange)
            }
            if (!inheritEngine) {
                LlmEnginePicker(
                    context = context,
                    settingsRepo = draft,
                    customPackages = customPackages,
                    onOpenGeneralSettings = onOpenGeneralSettings
                )
            }
            val draftSelection by draft.llmNativeBinarySelection.collectAsState()
            val effectiveSelection = if (inheritEngine) globalSelection else draftSelection
            val npuEngine = effectiveSelection == SettingsRepository.NATIVE_BINARY_LLM_HEXAGON ||
                (effectiveSelection == SettingsRepository.NATIVE_BINARY_AUTO && DeviceAcceleration.hexagonHtpArch() != null)
            if (npuEngine) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.hexagon_nohost_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            stringResource(R.string.hexagon_nohost_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = hexagonNoHost == true, onCheckedChange = onHexagonNoHostChange)
                }
                val extra by draft.llamaExtra.options.collectAsState()
                var sessionsMenuExpanded by remember { mutableStateOf(false) }
                LlmModeDropdown(
                    label = stringResource(R.string.llm_r42_npu_sessions_title),
                    selected = extra.npuSessions.toString(),
                    options = (1..LlamaExtraOptions.MAX_NPU_SESSIONS).map { it.toString() to it.toString() },
                    expanded = sessionsMenuExpanded,
                    onExpandedChange = { sessionsMenuExpanded = it },
                    onSelected = { value -> draft.llamaExtra.update { it.copy(npuSessions = value.toIntOrNull() ?: 1) } }
                )
                Text(
                    stringResource(R.string.llm_r42_npu_sessions_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                NpuExperimentFields(draft.llamaExtra)
            }
        }
    }
}

/** Label of the global engine selection for "Currently: ..."; Auto (or unknown) reads as Auto. */
@Composable
private fun globalEngineLabel(selection: String): String =
    stringResource(serverEngineBadgeLabelRes(selection) ?: R.string.srv_engine_auto)
