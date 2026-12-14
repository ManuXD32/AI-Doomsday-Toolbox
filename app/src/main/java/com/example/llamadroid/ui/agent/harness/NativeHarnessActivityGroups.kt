package com.example.llamadroid.ui.agent.harness

import androidx.compose.runtime.Immutable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.ui.components.AppStateKind
import com.example.llamadroid.ui.components.AppStatePanel

/** A contiguous set of internal events followed by one visible assistant message. */
@Immutable
internal data class NativeHarnessActivityGroup(
    val id: String,
    val sequence: Long,
    val activities: List<NativeHarnessStructuredTranscriptItem>,
    val assistant: NativeHarnessStructuredTranscriptItem?,
    val activityOrigins: Map<String, String> = emptyMap(),
)

internal sealed interface NativeHarnessStructuredTimelineUnit {
    val sequence: Long

    data class Row(val item: NativeHarnessStructuredTranscriptItem) : NativeHarnessStructuredTimelineUnit {
        override val sequence: Long = item.sequence
    }

    data class Group(val value: NativeHarnessActivityGroup) : NativeHarnessStructuredTimelineUnit {
        override val sequence: Long = value.sequence
    }
}

/**
 * Groups activity by the actual visible assistant messages. A turn can contain
 * several assistant messages, so turnTail is deliberately not used as a
 * boundary. The item IDs supplied by the projection are retained as keys.
 */
internal fun nativeHarnessStructuredTimelineUnits(
    rows: List<NativeHarnessStructuredTranscriptItem>,
): List<NativeHarnessStructuredTimelineUnit> {
    val units = ArrayList<NativeHarnessStructuredTimelineUnit>()
    val activities = ArrayList<NativeHarnessStructuredTranscriptItem>()
    val activityOrigins = LinkedHashMap<String, String>()
    var firstActivitySequence = Long.MAX_VALUE

    fun flush() {
        if (activities.isEmpty()) return
        val first = activities.first()
        units += NativeHarnessStructuredTimelineUnit.Group(
            NativeHarnessActivityGroup(
                id = "activity-${first.id}",
                sequence = firstActivitySequence,
                activities = activities.toList(),
                assistant = null,
                activityOrigins = activityOrigins.toMap(),
            ),
        )
        activities.clear()
        activityOrigins.clear()
        firstActivitySequence = Long.MAX_VALUE
    }

    fun appendActivity(item: NativeHarnessStructuredTranscriptItem, originId: String = item.id) {
        if (activities.isEmpty()) firstActivitySequence = item.sequence
        activities += item
        activityOrigins[item.id] = originId
    }

    rows.sortedWith(compareBy<NativeHarnessStructuredTranscriptItem> { it.sequence }.thenBy { it.id })
        .filterNot { it.isMetadataOnly }
        .forEach { row ->
            val projection = nativeHarnessActivityProjection(row)
            projection.activities.forEach { appendActivity(it, row.id) }
            val visibleAssistant = projection.visibleAssistant
            when {
                visibleAssistant != null && activities.isNotEmpty() -> {
                    units += NativeHarnessStructuredTimelineUnit.Group(
                        NativeHarnessActivityGroup(
                            id = "activity-${activities.first().id}",
                            sequence = firstActivitySequence,
                            activities = activities.toList(),
                            assistant = visibleAssistant,
                            activityOrigins = activityOrigins.toMap(),
                        ),
                    )
                    activities.clear()
                    activityOrigins.clear()
                    firstActivitySequence = Long.MAX_VALUE
                }
                visibleAssistant != null -> units += NativeHarnessStructuredTimelineUnit.Row(visibleAssistant)
                row.role == HarnessTranscriptRole.USER && !row.isSystemReminder -> {
                    flush()
                    units += NativeHarnessStructuredTimelineUnit.Row(row)
                }
                projection.activities.isEmpty() -> appendActivity(row)
            }
        }
    flush()
    return units.sortedWith(compareBy<NativeHarnessStructuredTimelineUnit> { it.sequence }.thenBy {
        when (it) {
            is NativeHarnessStructuredTimelineUnit.Row -> it.item.id
            is NativeHarnessStructuredTimelineUnit.Group -> it.value.id
        }
    })
}

private data class NativeHarnessActivityProjection(
    val visibleAssistant: NativeHarnessStructuredTranscriptItem?,
    val activities: List<NativeHarnessStructuredTranscriptItem>,
)

/**
 * Assistant messages can carry visible text beside reasoning and tool parts.
 * Keep the message row as the assistant result, while projecting every
 * internal part into its own second-level activity row. Synthetic IDs are
 * stable for the source row and part index; [NativeHarnessActivityGroup]
 * retains the source ID so detail requests still address the canonical row.
 */
private fun nativeHarnessActivityProjection(
    row: NativeHarnessStructuredTranscriptItem,
): NativeHarnessActivityProjection {
    if (row.isSystemReminder) {
        return NativeHarnessActivityProjection(
            visibleAssistant = null,
            activities = listOf(row.copy(label = row.sourceSummary, isExpandable = true)),
        )
    }
    if (row.role == HarnessTranscriptRole.USER) {
        return NativeHarnessActivityProjection(visibleAssistant = null, activities = emptyList())
    }
    if (row.role != HarnessTranscriptRole.ASSISTANT) {
        val activity = when (row.role) {
            HarnessTranscriptRole.SYSTEM,
            HarnessTranscriptRole.TOOL,
            HarnessTranscriptRole.THINKING -> row.copy(isExpandable = true)
            else -> row
        }
        return NativeHarnessActivityProjection(visibleAssistant = null, activities = listOf(activity))
    }
    val visible = row.parts.filter { part ->
        when (part) {
            is NativeHarnessStructuredTranscriptPart.Text -> part.value.isNotBlank()
            is NativeHarnessStructuredTranscriptPart.Image,
            is NativeHarnessStructuredTranscriptPart.File -> true
            else -> false
        }
    }
    val internal = row.parts.filterNot { it in visible }
    val activities = internal.mapIndexed { index, part ->
        NativeHarnessStructuredTranscriptItem(
            id = "${row.id}:activity-part-$index",
            sequence = row.sequence,
            role = nativeHarnessActivityRole(part),
            label = nativeHarnessActivityLabel(part),
            parts = listOf(part),
            detailRef = row.detailRef,
            isExpandable = true,
        )
    }
    val assistant = visible.takeIf { it.isNotEmpty() }?.let {
        row.copy(
            parts = it,
            isExpandable = row.detailRef != null,
        )
    }
    return NativeHarnessActivityProjection(assistant, activities)
}

private fun nativeHarnessActivityRole(
    part: NativeHarnessStructuredTranscriptPart,
): HarnessTranscriptRole = when (part) {
    is NativeHarnessStructuredTranscriptPart.Tool -> HarnessTranscriptRole.TOOL
    else -> HarnessTranscriptRole.THINKING
}

private fun nativeHarnessActivityLabel(
    part: NativeHarnessStructuredTranscriptPart,
): String? = when (part) {
    is NativeHarnessStructuredTranscriptPart.Tool -> part.name
    is NativeHarnessStructuredTranscriptPart.Opaque -> part.type
    else -> null
}

internal enum class HarnessActivityGroupKind { TOOLS, THINKING, CONTEXT }

/** Any tool call makes a TOOLS group; otherwise reasoning rows make THINKING; the rest is CONTEXT. */
internal fun harnessActivityGroupKind(group: NativeHarnessActivityGroup): HarnessActivityGroupKind = when {
    group.activities.any { it.role == HarnessTranscriptRole.TOOL } -> HarnessActivityGroupKind.TOOLS
    group.activities.any {
        it.role == HarnessTranscriptRole.THINKING ||
            it.parts.any { part -> part is NativeHarnessStructuredTranscriptPart.Reasoning }
    } -> HarnessActivityGroupKind.THINKING
    else -> HarnessActivityGroupKind.CONTEXT
}

/** Sum of known row durations; null when no row reports one. */
internal fun harnessActivityGroupDurationMs(group: NativeHarnessActivityGroup): Long? =
    group.activities.mapNotNull { it.timeMs }.takeIf { it.isNotEmpty() }?.sum()

/** "816ms", "1.9s", "1m 05s". */
internal fun harnessActivityDurationLabel(durationMs: Long): String {
    val ms = durationMs.coerceAtLeast(0L)
    return when {
        ms < 1_000L -> "${ms}ms"
        ms < 60_000L -> "${ms / 100 / 10}.${ms / 100 % 10}s"
        else -> "${ms / 60_000}m ${"%02d".format(ms / 1_000 % 60)}s"
    }
}

@Composable
internal fun HarnessActivityGroupCard(
    group: NativeHarnessActivityGroup,
    sessionKey: String?,
    detail: HarnessStructuredTranscriptDetailUiState,
    feedback: Map<String, HarnessMessageFeedbackUi>,
    onAction: (NativeHarnessUiAction) -> Unit,
    actionHooks: NativeHarnessTranscriptActionHooks,
) {
    val stateKey = "${sessionKey.orEmpty()}:${group.id}"
    var expanded by rememberSaveable(stateKey) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val kind = harnessActivityGroupKind(group)
        val toolCount = group.activities.count { it.role == HarnessTranscriptRole.TOOL }
        val durationMs = harnessActivityGroupDurationMs(group)
        val title = when (kind) {
            HarnessActivityGroupKind.TOOLS -> pluralStringResource(
                R.plurals.harness_activity_tools_header, toolCount, toolCount,
            )
            HarnessActivityGroupKind.THINKING -> stringResource(
                R.string.harness_activity_thinking_header, group.activities.size,
            )
            HarnessActivityGroupKind.CONTEXT -> stringResource(
                R.string.harness_activity_context_header, group.activities.size,
            )
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = Color.Transparent,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { expanded = !expanded }
                        .padding(horizontal = 12.dp, vertical = 11.dp)
                        .testTag("harness_activity_group_header"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        when (kind) {
                            HarnessActivityGroupKind.TOOLS -> Icons.Outlined.Build
                            HarnessActivityGroupKind.THINKING -> Icons.Outlined.Psychology
                            HarnessActivityGroupKind.CONTEXT -> Icons.Outlined.Layers
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        title,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (durationMs != null && durationMs > 0L) {
                        Text(
                            harnessActivityDurationLabel(durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    Icon(
                        if (expanded) Icons.Default.ExpandMore else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = stringResource(
                            if (expanded) R.string.harness_activity_group_hide else R.string.harness_activity_group_show,
                        ),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (expanded) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                    ) {
                        items(group.activities, key = { "activity-${it.id}" }) { item ->
                            val originId = group.activityOrigins[item.id] ?: item.id
                            val activityDetail = detail
                                .takeIf { it.itemId == originId }
                                ?.copy(itemId = item.id)
                            val activityAction: (NativeHarnessUiAction) -> Unit = { action ->
                                onAction(
                                    if (action is NativeHarnessUiAction.LoadTranscriptDetail) {
                                        action.copy(itemId = originId)
                                    } else {
                                        action
                                    },
                                )
                            }
                            HarnessActivityRow(
                                item = item,
                                detail = activityDetail ?: detail,
                                feedback = feedback,
                                onAction = activityAction,
                                actionHooks = actionHooks,
                                sessionId = sessionKey,
                            )
                        }
                    }
                }
            }
        }
        group.assistant?.let { assistant ->
            NativeHarnessStructuredRow(
                item = assistant,
                detail = detail,
                feedback = feedback,
                onAction = onAction,
                actionHooks = actionHooks,
                sessionId = sessionKey,
            )
        }
    }
}

/** One compact line inside an expanded group: icon, name, mono argument preview, duration, chevron. */
@Composable
private fun HarnessActivityRow(
    item: NativeHarnessStructuredTranscriptItem,
    detail: HarnessStructuredTranscriptDetailUiState,
    feedback: Map<String, HarnessMessageFeedbackUi>,
    onAction: (NativeHarnessUiAction) -> Unit,
    actionHooks: NativeHarnessTranscriptActionHooks,
    sessionId: String?,
) {
    var open by rememberSaveable(item.id) { mutableStateOf(false) }
    val tool = item.parts.firstNotNullOfOrNull { it as? NativeHarnessStructuredTranscriptPart.Tool }
    val name = tool?.name ?: item.label ?: when (item.role) {
        HarnessTranscriptRole.THINKING -> stringResource(R.string.harness_role_thinking)
        HarnessTranscriptRole.SYSTEM -> stringResource(R.string.harness_role_system)
        HarnessTranscriptRole.USER -> stringResource(R.string.harness_r31_system_note)
        else -> stringResource(R.string.harness_role_tool)
    }
    val preview = tool?.arguments?.replace('\n', ' ')?.trim()?.take(80).orEmpty()
    val icon = when {
        tool != null -> Icons.Outlined.Build
        item.role == HarnessTranscriptRole.THINKING -> Icons.Outlined.Psychology
        else -> Icons.Outlined.Layers
    }
    val failed = tool?.status == NativeHarnessStructuredToolStatus.ERROR
    val running = tool?.status == NativeHarnessStructuredToolStatus.RUNNING
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { open = !open }
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                icon, contentDescription = null,
                tint = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Text(
                name,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                preview,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val trailing = when {
                failed -> stringResource(R.string.harness_v2_activity_error)
                running -> stringResource(R.string.harness_v2_activity_running)
                item.timeMs != null && item.timeMs > 0L -> harnessActivityDurationLabel(item.timeMs)
                else -> null
            }
            trailing?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Icon(
                if (open) Icons.Default.ExpandMore else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
        if (open) {
            Box(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                NativeHarnessStructuredRow(
                    item = item,
                    detail = detail,
                    feedback = feedback,
                    onAction = onAction,
                    actionHooks = actionHooks,
                    sessionId = sessionId,
                )
            }
        }
    }
}

@Composable
internal fun HarnessToolsTab(
    state: NativeHarnessUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val toolRows = state.structuredTranscript
        .filterNot { it.isMetadataOnly }
        .filter {
            it.role == HarnessTranscriptRole.TOOL ||
                it.role == HarnessTranscriptRole.THINKING ||
                it.retry != null ||
                it.compaction != null ||
                it.parts.any { part -> part is NativeHarnessStructuredTranscriptPart.Opaque }
        }
        .takeLast(200)
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        state.notice?.let { notice ->
            item(key = "tools-notice") { HarnessNoticeBanner(notice, onAction) }
        }
        if (toolRows.isEmpty()) {
            item(key = "tools-empty") {
                AppStatePanel(
                    kind = AppStateKind.Empty,
                    title = stringResource(R.string.harness_tools_empty_title),
                    message = stringResource(R.string.harness_tools_empty_description),
                )
            }
        } else {
            items(toolRows, key = { "tool-${it.id}" }) { item ->
                NativeHarnessStructuredTranscriptCard(
                    item = item,
                    onAction = onAction,
                    sessionId = state.selectedSessionId,
                    detail = state.structuredDetail.page.takeIf { state.structuredDetail.itemId == item.id },
                    detailLoading = state.structuredDetail.itemId == item.id && state.structuredDetail.isLoading,
                    detailGeneration = state.structuredDetail.generation,
                    onRequestDetail = { itemId, page ->
                        onAction(NativeHarnessUiAction.LoadTranscriptDetail(itemId, page))
                    },
                )
            }
        }
    }
}
