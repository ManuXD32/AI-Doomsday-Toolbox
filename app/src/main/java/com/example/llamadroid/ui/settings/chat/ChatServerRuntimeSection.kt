package com.example.llamadroid.ui.settings.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.ui.settings.LlmAdvancedToggle
import com.example.llamadroid.ui.settings.LlmModeDropdown
import com.example.llamadroid.ui.settings.SpeculativeRunHistoryCard
import kotlinx.coroutines.launch

/** Max speculative runs rendered in the diagnostics sheet (the DAO list is unbounded). */
internal const val SERVER_DIAGNOSTICS_MAX_RUNS = 50

/**
 * Agent/server behaviour settings that used to live in the obsolete global LLM settings screen. Same
 * [SettingsRepository] keys, so AgentService and HarnessLocalModels keep reading them unchanged.
 */
@Composable
internal fun ChatServerRuntimeSection() {
    val context = LocalContext.current
    val settingsRepo = remember(context) { SettingsRepository(context) }
    val slotAffinity by settingsRepo.agentLlamaSlotAffinityMode.collectAsState()
    val promptCacheDiagnostics by settingsRepo.agentPromptCacheDiagnostics.collectAsState()
    val promptComparison by settingsRepo.agentDeveloperPromptComparison.collectAsState()
    var slotMenuExpanded by remember { mutableStateOf(false) }
    var diagnosticsOpen by remember { mutableStateOf(false) }
    LlmModeDropdown(
        label = stringResource(R.string.llm_slot_affinity),
        selected = slotAffinity,
        options = listOf(
            "automatic" to stringResource(R.string.general_acceleration_mode_auto),
            "enabled" to stringResource(R.string.action_enable),
            "disabled" to stringResource(R.string.action_disable)
        ),
        expanded = slotMenuExpanded,
        onExpandedChange = { slotMenuExpanded = it },
        onSelected = settingsRepo::setAgentLlamaSlotAffinityMode
    )
    LlmAdvancedToggle(
        title = stringResource(R.string.llm_prompt_cache_diagnostics),
        description = stringResource(R.string.llm_prompt_cache_diagnostics_desc),
        checked = promptCacheDiagnostics,
        onCheckedChange = settingsRepo::setAgentPromptCacheDiagnostics
    )
    LlmAdvancedToggle(
        title = stringResource(R.string.llm_developer_prompt_comparison),
        description = stringResource(R.string.llm_developer_prompt_comparison_warning),
        checked = promptComparison,
        onCheckedChange = settingsRepo::setAgentDeveloperPromptComparison
    )
    SectionHint(R.string.chat_agent_diagnostics_hint)
    OutlinedButton(onClick = { diagnosticsOpen = true }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.chat_agent_diagnostics_open), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (diagnosticsOpen) ServerDiagnosticsSheet(onDismiss = { diagnosticsOpen = false })
}

/** Read-only "Server diagnostics" sheet: bounded speculative-run history (rename/save/delete stay on its rows). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ServerDiagnosticsSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val dao = remember(context) { AppDatabase.getDatabase(context).llamaSpeculativeRunDao() }
    val scope = rememberCoroutineScope()
    val runs by dao.observeRuns().collectAsState(initial = emptyList())
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.chat_agent_diagnostics_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(R.string.chat_agent_diagnostics_bounded, SERVER_DIAGNOSTICS_MAX_RUNS),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SpeculativeRunHistoryCard(
                runs = runs.take(SERVER_DIAGNOSTICS_MAX_RUNS),
                onRename = { run, name -> scope.launch { dao.renameRun(run.id, name.takeIf { it.isNotBlank() }) } },
                onToggleSaved = { run -> scope.launch { dao.setSavedForever(run.id, !run.savedForever) } },
                onDelete = { run -> scope.launch { dao.deleteRun(run.id) } }
            )
        }
    }
}
