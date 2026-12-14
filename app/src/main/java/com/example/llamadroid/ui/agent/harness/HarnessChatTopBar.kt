package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.ui.components.AppChromeDefaults

/**
 * Test-only hook: when provided, the top bar and the drawer content report each composition pass
 * ("top-bar" / "drawer") so recomposition gates can count them. Null (default) costs nothing.
 */
internal val LocalHarnessRecompositionProbe = staticCompositionLocalOf<((String) -> Unit)?> { null }

/** Inline on purpose: the probe must run in the caller's scope to see the caller's recompositions. */
@Suppress("NOTHING_TO_INLINE")
@Composable
internal inline fun HarnessRecompositionProbe(key: String) {
    LocalHarnessRecompositionProbe.current?.let { probe -> SideEffect { probe(key) } }
}

/**
 * Reference-style chat header: hamburger, model pill slot, Plan and Details actions on the first
 * row; session title plus status chip on the second. It takes only small value inputs (not the
 * whole Harness state) so streaming updates skip it.
 */
@Composable
internal fun HarnessChatTopBar(
    sessionTitle: String?,
    planCount: Int,
    status: HarnessSessionStatusKind,
    onOpenDrawer: () -> Unit,
    onOpenPlan: () -> Unit,
    onOpenDetails: () -> Unit,
    modifier: Modifier = Modifier,
    modelPill: @Composable () -> Unit = {},
) {
    LocalHarnessRecompositionProbe.current?.let { probe -> SideEffect { probe("top-bar") } }
    val title = sessionTitle?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.harness_shell_untitled_session)
    Column(
        modifier = modifier
            .windowInsetsPadding(WindowInsets.statusBars)
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .testTag("harness_chat_top_bar"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(onClick = onOpenDrawer, modifier = Modifier.size(40.dp).testTag("harness_drawer_button")) {
                Icon(Icons.Outlined.Menu, contentDescription = stringResource(R.string.harness_shell_open_drawer))
            }
            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) { modelPill() }
            IconButton(onClick = onOpenPlan, modifier = Modifier.size(40.dp).testTag("harness_top_plan_button")) {
                BadgedBox(
                    badge = {
                        if (planCount > 0) {
                            Badge { Text(if (planCount > 9) "9+" else planCount.toString()) }
                        }
                    },
                ) {
                    Icon(
                        Icons.Outlined.Checklist,
                        contentDescription = if (planCount > 0) {
                            stringResource(R.string.harness_shell_plan_with_count, planCount)
                        } else stringResource(R.string.harness_shell_plan),
                    )
                }
            }
            IconButton(onClick = onOpenDetails, modifier = Modifier.size(40.dp).testTag("harness_details_button")) {
                Icon(Icons.Outlined.Info, contentDescription = stringResource(R.string.harness_shell_details))
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f).testTag("harness_chat_title"),
                style = MaterialTheme.typography.titleMedium,
                fontSize = 20.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            HarnessStatusChip(status)
        }
    }
}

@Composable
internal fun HarnessStatusChip(
    status: HarnessSessionStatusKind,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val (label, container, content) = when (status) {
        HarnessSessionStatusKind.IDLE ->
            Triple(R.string.harness_shell_status_idle, colors.surfaceVariant, colors.onSurfaceVariant)
        HarnessSessionStatusKind.WORKING ->
            Triple(R.string.harness_shell_status_working, colors.primary.copy(alpha = 0.12f), colors.primary)
        HarnessSessionStatusKind.NEEDS_YOU ->
            Triple(R.string.harness_shell_status_needs_you, colors.tertiaryContainer, colors.onTertiaryContainer)
        HarnessSessionStatusKind.STOPPING ->
            Triple(R.string.harness_shell_status_stopping, colors.surfaceVariant, colors.onSurfaceVariant)
    }
    Surface(
        modifier = modifier.testTag("harness_status_chip"),
        shape = AppChromeDefaults.CompactShape,
        color = container,
        contentColor = content,
    ) {
        Text(
            text = stringResource(label),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
