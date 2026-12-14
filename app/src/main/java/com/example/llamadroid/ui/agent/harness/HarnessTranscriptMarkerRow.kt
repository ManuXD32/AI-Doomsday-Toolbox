package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R

/** Blank composer only: types "Continue" for the session and submits it so the agent resumes. */
internal fun harnessContinueActions(sessionId: String?): List<NativeHarnessUiAction> = listOf(
    NativeHarnessUiAction.UpdateComposer("Continue", sessionId),
    NativeHarnessUiAction.SubmitComposer,
)

/**
 * Compact transcript marker for a stopped or interrupted assistant attempt. It replaces the raw
 * event fields that used to leak into the chat, and an interrupted attempt offers an explicit
 * Continue action.
 */
@Composable
internal fun HarnessTranscriptMarkerRow(
    marker: HarnessTranscriptMarker,
    sessionId: String?,
    composerHasDraft: Boolean,
    onAction: (NativeHarnessUiAction) -> Unit,
) {
    val interrupted = marker == HarnessTranscriptMarker.INTERRUPTED
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(
                if (interrupted) R.string.harness_marker_interrupted else R.string.harness_marker_stopped,
            ),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelMedium,
            color = if (interrupted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (interrupted && composerHasDraft) {
            Text(
                text = stringResource(R.string.harness_marker_continue_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        } else if (interrupted) {
            TextButton(onClick = { harnessContinueActions(sessionId).forEach(onAction) }) {
                Text(stringResource(R.string.harness_marker_continue), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
