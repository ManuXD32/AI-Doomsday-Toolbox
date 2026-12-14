package com.example.llamadroid.ui.agent.harness

import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.llamadroid.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.Locale
import kotlin.math.roundToInt

/**
 * One monospace line under the composer while a turn runs:
 * "<phase> · <elapsed> · <tok/s>" (the model is already in the top-bar pill). Metadata only; elapsed is shown only for the active
 * request's exact start timestamp and prefill percent only when the provider reported a total.
 */
@Composable
internal fun HarnessWorkingStatsLine(
    state: NativeHarnessUiState,
    modifier: Modifier = Modifier,
    onOpenDetails: () -> Unit = {},
) {
    HarnessRecompositionProbe("stats")
    if (!state.canCancelTurn && !state.isStoppingTurn) return
    val activity = state.generationActivity
    val requestId = activity?.requestId
    val startedAtMs = activity?.startedAtMs
    var nowMs by remember(requestId, startedAtMs) { mutableLongStateOf(System.currentTimeMillis()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, requestId, startedAtMs) {
        if (startedAtMs == null) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                nowMs = System.currentTimeMillis()
                delay(1_000)
            }
        }
    }
    val phase = when {
        state.isStoppingTurn -> stringResource(R.string.harness_stopping_turn)
        activity == null -> stringResource(R.string.harness_generation_working)
        activity.phase.equals("waiting", ignoreCase = true) -> stringResource(R.string.harness_generation_waiting)
        activity.phase.equals("prefill", ignoreCase = true) &&
            activity.known && activity.total != null && activity.processed != null && activity.total > 0 ->
            stringResource(
                R.string.harness_working_prefill_percent,
                (activity.processed.coerceAtLeast(0) * 100L / activity.total).toInt().coerceIn(0, 100),
            )
        activity.phase.equals("prefill", ignoreCase = true) -> stringResource(R.string.harness_generation_prefill)
        activity.phase.equals("generating", ignoreCase = true) -> stringResource(R.string.harness_generation_generating)
        activity.phase.equals("retrying", ignoreCase = true) -> stringResource(R.string.harness_working_retrying)
        else -> stringResource(R.string.harness_generation_working)
    }
    val elapsed = startedAtMs
        ?.takeIf { it > 0L && activity.sessionId != null }
        ?.let { harnessElapsedParts((nowMs - it).coerceAtLeast(0L)) }
        ?.let { String.format(Locale.ROOT, "%d:%02d", it.minutes, it.seconds) }
    val speed = harnessUsageSummary(state).tokensPerSecond
        ?.let { stringResource(R.string.harness_stats_speed, it.roundToInt().toString()) }
    Text(
        text = listOfNotNull(phase, elapsed, speed).joinToString(" · "),
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetails)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("harness_working_stats"),
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
        fontFamily = FontFamily.Monospace,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

internal data class HarnessElapsedParts(val minutes: Long, val seconds: Long)

internal fun harnessElapsedParts(elapsedMs: Long): HarnessElapsedParts {
    val totalSeconds = elapsedMs.coerceAtLeast(0L) / 1_000L
    return HarnessElapsedParts(totalSeconds / 60L, totalSeconds % 60L)
}
