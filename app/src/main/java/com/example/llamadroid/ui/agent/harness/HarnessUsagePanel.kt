package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import java.util.Locale
import kotlin.math.roundToInt

/** The small set of session-wide numbers shown beside the composer. */
internal data class HarnessUsageSummaryUi(
    val usage: HarnessTokenUsageUi?,
    val contextPressure: HarnessContextPressureUi?,
    val contextBreakdown: HarnessContextBreakdownUi?,
    val sessionStats: HarnessSessionStatsUi?,
) {
    val contextPercent: Int? get() = contextPressure?.occupancyPercent
    val cacheHitPercent: Int? get() = usage?.cacheHitPercent
    val tokensPerSecond: Double? get() = usage?.tokensPerSecond
    val totalTokens: Long? get() = usage?.totalTokens ?: usage?.total
    val hasMetrics: Boolean
        get() = contextPercent != null || cacheHitPercent != null || tokensPerSecond != null ||
            totalTokens != null || usage != null || contextBreakdown != null
}

internal fun harnessUsageSummary(state: NativeHarnessUiState): HarnessUsageSummaryUi {
    val usage = state.tokenUsage?.copy(
        contextPressure = state.contextPressure ?: state.tokenUsage.contextPressure,
        contextBreakdown = state.contextBreakdown ?: state.tokenUsage.contextBreakdown,
        sessionStats = state.sessionStats ?: state.tokenUsage.sessionStats,
    )
    return HarnessUsageSummaryUi(
        usage = usage,
        contextPressure = state.contextPressure ?: usage?.contextPressure,
        contextBreakdown = state.contextBreakdown ?: usage?.contextBreakdown,
        sessionStats = state.sessionStats ?: usage?.sessionStats,
    )
}

/** One segment of the stats line; formatting (plurals, units) is supplied by the caller. */
internal sealed interface HarnessStatsPart {
    data class Turns(val count: Long) : HarnessStatsPart
    data class Steps(val count: Long) : HarnessStatsPart
    data class TtftMs(val ms: Long) : HarnessStatsPart
    data class TokensPerSecond(val value: Int) : HarnessStatsPart
    data class CachePercent(val percent: Int) : HarnessStatsPart
}

/** Known stats only, in display order: turns, steps, TTFT, tok/s, cache. */
internal fun harnessStatsParts(summary: HarnessUsageSummaryUi): List<HarnessStatsPart> = buildList {
    summary.sessionStats?.let { stats ->
        if (stats.turns > 0L) add(HarnessStatsPart.Turns(stats.turns))
        if (stats.steps > 0L) add(HarnessStatsPart.Steps(stats.steps))
        if (stats.ttftMs > 0L) add(HarnessStatsPart.TtftMs(stats.ttftMs))
    }
    summary.tokensPerSecond?.let { add(HarnessStatsPart.TokensPerSecond(it.roundToInt())) }
    summary.cacheHitPercent?.let { add(HarnessStatsPart.CachePercent(it)) }
}

/** "1 turn · 3 steps · TTFT 816ms · 570 tok/s · Cache 44%" with unknown parts omitted. */
internal fun harnessStatsLine(
    summary: HarnessUsageSummaryUi,
    format: (HarnessStatsPart) -> String,
): String = harnessStatsParts(summary).joinToString(" \u00B7 ", transform = format)

/** Compact one-line stats strip under the composer; a tap opens the details sheet. */
@Composable
internal fun HarnessUsageSummaryStrip(
    state: NativeHarnessUiState,
    modifier: Modifier = Modifier,
    onOpenDetails: () -> Unit = {},
) {
    val summary = harnessUsageSummary(state)
    val parts = harnessStatsParts(summary)
    if (parts.isEmpty()) return
    val labels = parts.map { part ->
        when (part) {
            is HarnessStatsPart.Turns -> pluralStringResource(
                R.plurals.harness_stats_turns, part.count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), part.count,
            )
            is HarnessStatsPart.Steps -> pluralStringResource(
                R.plurals.harness_stats_steps, part.count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), part.count,
            )
            is HarnessStatsPart.TtftMs -> stringResource(R.string.harness_stats_ttft, part.ms)
            is HarnessStatsPart.TokensPerSecond -> stringResource(R.string.harness_stats_speed, part.value.toString())
            is HarnessStatsPart.CachePercent -> stringResource(R.string.harness_stats_cache, part.percent)
        }
    }
    Text(
        text = labels.joinToString(" \u00B7 "),
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetails)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("harness_usage_summary"),
        style = MaterialTheme.typography.labelSmall,
        fontFamily = FontFamily.Monospace,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Context/usage breakdown card, hosted by the details sheet. Not scrollable itself. */
@Composable
internal fun HarnessContextUsageCard(
    summary: HarnessUsageSummaryUi,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth().testTag("harness_context_usage_card"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.DataUsage, contentDescription = null)
                Text(
                    stringResource(R.string.harness_context_card_title),
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                summary.contextPercent?.let {
                    Text(
                        stringResource(R.string.harness_usage_context_percent, it),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                }
            }
            if (!summary.hasMetrics) {
                Text(
                    stringResource(R.string.harness_context_card_empty),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            summary.contextPressure?.let { pressure ->
                pressure.occupancyPercent?.let { percent ->
                    HarnessUsageDetailRow(
                        stringResource(R.string.harness_usage_context_occupancy),
                        stringResource(
                            R.string.harness_usage_context_used_window,
                            pressure.projectedTokens ?: pressure.pressureTokens ?: 0L,
                            pressure.contextWindow ?: 0L,
                        ) + " ($percent%)",
                    )
                }
                pressure.contextWindow?.let {
                    HarnessUsageDetailRow(stringResource(R.string.harness_usage_context_window), formatHarnessTokenCount(it))
                }
            }
            summary.contextBreakdown?.let { breakdown ->
                HarnessContextBreakdownBar(breakdown)
            }
            summary.usage?.let { usage ->
                HarnessUsageDetailRow(stringResource(R.string.harness_usage_input), formatHarnessTokenCount(usage.inputTokens))
                HarnessUsageDetailRow(stringResource(R.string.harness_usage_prompt_total), formatHarnessTokenCount(usage.billedInputTokens))
                HarnessUsageDetailRow(stringResource(R.string.harness_usage_output), formatHarnessTokenCount(usage.outputTokens))
                HarnessUsageDetailRow(stringResource(R.string.harness_usage_cache_read), formatHarnessTokenCount(usage.cacheReadTokens))
                HarnessUsageDetailRow(stringResource(R.string.harness_usage_cache_write), formatHarnessTokenCount(usage.cacheWriteTokens))
                usage.cacheHitPercent?.let {
                    HarnessUsageDetailRow(stringResource(R.string.harness_usage_cache_hit), "$it%")
                }
                usage.reasoningTokens?.let {
                    HarnessUsageDetailRow(stringResource(R.string.harness_usage_reasoning), formatHarnessTokenCount(it))
                }
                HarnessUsageDetailRow(stringResource(R.string.harness_usage_total), formatHarnessTokenCount(usage.total))
            }
            summary.sessionStats?.let { stats ->
                summary.tokensPerSecond?.let {
                    HarnessUsageDetailRow(
                        stringResource(R.string.harness_usage_speed),
                        stringResource(R.string.harness_usage_speed_compact, it),
                    )
                }
                stats.ttftMs.takeIf { it > 0L }?.let {
                    HarnessUsageDetailRow(stringResource(R.string.harness_usage_stats_ttft_ms), "$it ms")
                }
            }
        }
    }
}

/** Horizontal bar split System / Tools / Messages with a legend underneath. */
@Composable
private fun HarnessContextBreakdownBar(breakdown: HarnessContextBreakdownUi) {
    val parts = listOf(
        Triple(R.string.harness_usage_context_system, breakdown.systemTokens, MaterialTheme.colorScheme.primary),
        Triple(R.string.harness_usage_context_tools, breakdown.toolsTokens, MaterialTheme.colorScheme.tertiary),
        Triple(R.string.harness_usage_context_messages, breakdown.messageTokens, MaterialTheme.colorScheme.secondary),
    )
    val total = parts.sumOf { it.second.coerceAtLeast(0L) }
    if (total > 0L) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .testTag("harness_context_breakdown_bar"),
        ) {
            parts.forEach { (_, tokens, color) ->
                if (tokens > 0L) Box(Modifier.weight(tokens.toFloat()).fillMaxHeight().background(color))
            }
        }
    }
    parts.forEach { (label, tokens, color) ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Text(stringResource(label), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Text(formatHarnessTokenCount(tokens), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun HarnessUsageDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

internal fun formatHarnessTokenCount(value: Long): String = when {
    value >= 1_000_000L -> String.format(Locale.getDefault(), "%.1fM", value / 1_000_000.0)
    value >= 1_000L -> String.format(Locale.getDefault(), "%.1fK", value / 1_000.0)
    else -> value.toString()
}

@Composable
internal fun HarnessTurnUsageRow(usage: HarnessTokenUsageUi) {
    Text(
        stringResource(R.string.harness_usage_turn, usage.total),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
