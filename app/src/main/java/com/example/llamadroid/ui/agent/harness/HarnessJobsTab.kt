package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.ui.components.AppStateKind
import com.example.llamadroid.ui.components.AppStatePanel
import kotlinx.coroutines.delay

/** Background jobs of the selected chat: label, status, elapsed time, two-press Stop and one live output box. */
@Composable
internal fun HarnessJobsTab(
    state: NativeHarnessUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val jobs = state.extensions.jobs
    val output = state.extensions.jobOutput
    var expandedId by rememberSaveable(state.selectedSessionId) { mutableStateOf<String?>(null) }
    var armedId by remember { mutableStateOf<String?>(null) }
    val currentAction by rememberUpdatedState(onAction)
    val anyRunning = jobs.any { it.isRunning() }
    val now by produceState(System.currentTimeMillis(), anyRunning) {
        while (anyRunning) {
            delay(1_000L)
            value = System.currentTimeMillis()
        }
    }
    // Follow only the expanded job; leaving the tab or collapsing cancels the stream.
    LaunchedEffect(expandedId, state.selectedSessionId) {
        currentAction(NativeHarnessUiAction.FollowJob(expandedId))
    }
    DisposableEffect(Unit) { onDispose { currentAction(NativeHarnessUiAction.FollowJob(null)) } }
    LaunchedEffect(armedId) {
        if (armedId != null) {
            delay(HARNESS_JOB_STOP_CONFIRM_MS)
            armedId = null
        }
    }
    if (jobs.isEmpty()) {
        AppStatePanel(
            kind = AppStateKind.Empty,
            title = stringResource(R.string.harness_jobs_tab_empty_title),
            message = stringResource(R.string.harness_jobs_tab_empty),
            modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("harness_jobs_tab"),
        )
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth().testTag("harness_jobs_tab"),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(jobs, key = { it.id }) { job ->
            val expanded = expandedId == job.id
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = androidx.compose.ui.graphics.Color.Transparent,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth().testTag("harness_job_row"),
            ) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable {
                            expandedId = if (expanded) null else job.id
                        },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(job.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val elapsed = formatJobElapsed(job, now)
                            Text(
                                listOfNotNull(job.statusLabel, elapsed).joinToString(" · "),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (job.canKill) {
                            val armed = armedId == job.id
                            OutlinedButton(
                                onClick = {
                                    val press = pressJobStop(armedId, job.id)
                                    armedId = press.armedJobId
                                    if (press.confirmed) onAction(NativeHarnessUiAction.KillJob(job.id))
                                },
                                modifier = Modifier.testTag("harness_job_stop"),
                            ) {
                                Text(
                                    stringResource(if (armed) R.string.harness_jobs_stop_confirm else R.string.harness_jobs_stop),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = MaterialTheme.colorScheme.outline)
                    }
                    if (expanded) HarnessJobOutputBox(output?.takeIf { it.jobId == job.id })
                }
            }
        }
    }
}

@Composable
private fun HarnessJobOutputBox(output: HarnessJobOutputUi?) {
    val scroll = rememberScrollState()
    var stick by remember { mutableStateOf(true) }
    LaunchedEffect(scroll.isScrollInProgress) {
        if (!scroll.isScrollInProgress) stick = scroll.value >= scroll.maxValue - 24
    }
    LaunchedEffect(scroll.maxValue) {
        if (stick) scroll.scrollTo(scroll.maxValue)
    }
    val text = output?.text.orEmpty()
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).testTag("harness_job_output"),
    ) {
        Column(Modifier.verticalScroll(scroll).padding(8.dp)) {
            when {
                output?.failed == true -> Text(stringResource(R.string.harness_jobs_output_failed), style = MaterialTheme.typography.bodySmall)
                text.isEmpty() -> Text(stringResource(R.string.harness_jobs_output_waiting), style = MaterialTheme.typography.bodySmall)
                else -> Text(text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
            if (output?.finished == true) {
                val summary = listOfNotNull(output.status, output.detail).joinToString(" · ")
                Text(
                    stringResource(R.string.harness_jobs_output_finished, summary),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/** Compact entry used by the details sheet and the Extensions panel: opens the Jobs tab. */
@Composable
internal fun HarnessJobsLinkCard(jobCount: Int, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(onClick = onOpen, modifier = modifier.fillMaxWidth().testTag("harness_jobs_link")) {
        Text(
            if (jobCount > 0) stringResource(R.string.harness_shell_tab_files_count, stringResource(R.string.harness_jobs_title), jobCount)
            else stringResource(R.string.harness_jobs_open_tab),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
