package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.BorderStroke
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R

/** Harness body type: 15sp text / 21sp lines instead of the Material 16sp default. */
@Composable
internal fun HarnessBodyTheme(content: @Composable () -> Unit) {
    val base = MaterialTheme.typography
    val body = base.bodyLarge.copy(fontSize = 15.sp, lineHeight = 21.sp)
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme,
        shapes = MaterialTheme.shapes,
        typography = base.copy(bodyLarge = body, bodyMedium = body),
        content = content,
    )
}

/** User bubble (right aligned, tinted) or plain assistant text; shared by plain and structured rows. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HarnessMessageBody(
    role: HarnessTranscriptRole,
    text: String,
    modifier: Modifier = Modifier,
    skillNames: Set<String> = emptySet(),
) {
    val isUser = role == HarnessTranscriptRole.USER
    HarnessBodyTheme {
        if (isUser) {
            Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                val clipboard = LocalClipboardManager.current
                val context = LocalContext.current
                // Long-press copies the whole message (SelectionContainer would swallow the gesture).
                Surface(
                    modifier = Modifier
                        .fillMaxWidth(0.85f)
                        .clip(RoundedCornerShape(18.dp))
                        .combinedClickable(onClick = {}, onLongClick = {
                            clipboard.setText(AnnotatedString(text))
                            Toast.makeText(context, R.string.harness_transcript_copied, Toast.LENGTH_SHORT).show()
                        }),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                ) {
                    HarnessMarkdownText(
                        text = text,
                        textColor = MaterialTheme.colorScheme.onSurface,
                        userReferences = true,
                        skillNames = skillNames,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        } else {
            SelectionContainer {
                HarnessMarkdownText(
                    text = text,
                    textColor = MaterialTheme.colorScheme.onSurface,
                    modifier = modifier,
                )
            }
        }
    }
}

@Composable
internal fun HarnessTranscriptCard(
    item: HarnessTranscriptItem,
    feedback: HarnessMessageFeedbackUi?,
    onToggle: () -> Unit,
    onAction: (NativeHarnessUiAction) -> Unit,
    sessionId: String? = null,
    composerHasDraft: Boolean = false,
) {
    HarnessRecompositionProbe("row:${item.id}")
    var showDetail by rememberSaveable(item.id) { mutableStateOf(false) }
    val isInternal = item.role == HarnessTranscriptRole.TOOL ||
        item.role == HarnessTranscriptRole.THINKING ||
        item.role == HarnessTranscriptRole.SYSTEM
    val preview = if (item.isExpandable) {
        boundedHarnessMessage(item.text.take(2_000) + "…")
    } else {
        boundedHarnessMessage(item.text)
    }
    if (item.marker != null) {
        HarnessTranscriptMarkerRow(item.marker, sessionId, composerHasDraft, onAction)
    } else if (!isInternal) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (preview.isNotBlank()) HarnessMessageBody(item.role, preview)
            item.usage?.let { HarnessTurnUsageRow(it) }
            if (item.role == HarnessTranscriptRole.ASSISTANT && item.messageId != null && !item.isStreaming) {
                HarnessMessageFeedbackActions(
                    messageId = item.messageId,
                    feedback = feedback,
                    onAction = onAction
                )
            }
        }
    } else {
        val icon = when (item.role) {
            HarnessTranscriptRole.SYSTEM -> Icons.Outlined.Tune
            HarnessTranscriptRole.THINKING -> Icons.Outlined.Psychology
            else -> Icons.Outlined.Terminal
        }
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (item.isExpandable) Modifier.clickable {
                    onToggle()
                    showDetail = true
                } else Modifier),
            shape = RoundedCornerShape(16.dp),
            color = Color.Transparent,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        icon, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = item.label ?: when (item.role) {
                            HarnessTranscriptRole.SYSTEM -> stringResource(R.string.harness_role_system)
                            HarnessTranscriptRole.THINKING -> stringResource(R.string.harness_role_thinking)
                            else -> stringResource(R.string.harness_role_tool)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (item.isStreaming) {
                        Text(
                            text = stringResource(R.string.harness_streaming),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                SelectionContainer {
                    HarnessInlineText(
                        text = preview,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        userReferences = false,
                        fontFamily = FontFamily.Monospace,
                        maxLines = if (item.isExpandable) 6 else Int.MAX_VALUE,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    if (showDetail && item.isExpandable) {
        AlertDialog(
            onDismissRequest = { showDetail = false },
            title = { Text(stringResource(R.string.harness_transcript_detail_title)) },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    SelectionContainer {
                        if (item.role == HarnessTranscriptRole.TOOL || item.role == HarnessTranscriptRole.THINKING) {
                            HarnessInlineText(
                                boundedHarnessMessage(item.text),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontFamily = FontFamily.Monospace,
                            )
                        } else {
                            HarnessMarkdownText(
                                boundedHarnessMessage(item.text),
                                textColor = MaterialTheme.colorScheme.onSurface,
                                userReferences = item.role == HarnessTranscriptRole.USER,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDetail = false }) {
                    Text(stringResource(R.string.harness_close))
                }
            }
        )
    }
}
@Composable
internal fun HarnessMessageFeedbackActions(
    messageId: String,
    feedback: HarnessMessageFeedbackUi?,
    onAction: (NativeHarnessUiAction) -> Unit
) {
    var dialogRatingName by rememberSaveable(messageId) { mutableStateOf<String?>(null) }
    var note by rememberSaveable(messageId) { mutableStateOf("") }
    var category by rememberSaveable(messageId) { mutableStateOf<String?>(null) }
    val dialogRating = dialogRatingName?.let { name -> runCatching { HarnessFeedbackRating.valueOf(name) }.getOrNull() }
    val categories = listOf(
        "task-result" to stringResource(R.string.harness_feedback_category_task_result),
        "instruction-following" to stringResource(R.string.harness_feedback_category_instruction_following),
        "product-interaction" to stringResource(R.string.harness_feedback_category_product_interaction),
        "service-stability" to stringResource(R.string.harness_feedback_category_service_stability),
        "resource-cost" to stringResource(R.string.harness_feedback_category_resource_cost),
        "security-privacy-permission" to stringResource(R.string.harness_feedback_category_security_privacy_permission),
        "other" to stringResource(R.string.harness_feedback_category_other)
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(HarnessFeedbackRating.POSITIVE, HarnessFeedbackRating.NEGATIVE).forEach { rating ->
            val selected = feedback?.rating == rating
            val label = when {
                selected -> stringResource(R.string.harness_feedback_remove)
                rating == HarnessFeedbackRating.POSITIVE -> stringResource(R.string.harness_feedback_like)
                else -> stringResource(R.string.harness_feedback_dislike)
            }
            IconButton(
                onClick = {
                    if (selected) {
                        onAction(NativeHarnessUiAction.RetractMessageFeedback(messageId, rating))
                    } else {
                        dialogRatingName = rating.name
                        note = ""
                        category = null
                    }
                },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = if (rating == HarnessFeedbackRating.POSITIVE) {
                        if (selected) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp
                    } else {
                        if (selected) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown
                    },
                    contentDescription = label,
                    tint = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
    if (dialogRating != null) {
        AlertDialog(
            onDismissRequest = { dialogRatingName = null },
            title = { Text(stringResource(R.string.harness_feedback_dialog_title)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        if (dialogRating == HarnessFeedbackRating.POSITIVE) {
                            stringResource(R.string.harness_feedback_like)
                        } else {
                            stringResource(R.string.harness_feedback_dislike)
                        },
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(stringResource(R.string.harness_feedback_category), style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        categories.forEach { (value, label) ->
                            FilterChip(
                                selected = category == value,
                                onClick = { category = if (category == value) null else value },
                                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text(stringResource(R.string.harness_feedback_details)) },
                        placeholder = { Text(stringResource(R.string.harness_feedback_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 8
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onAction(
                        NativeHarnessUiAction.SubmitMessageFeedback(
                            messageId = messageId,
                            rating = dialogRating,
                            note = note.takeIf { it.isNotBlank() },
                            category = category
                        )
                    )
                    dialogRatingName = null
                }) { Text(stringResource(R.string.harness_feedback_submit)) }
            },
            dismissButton = {
                TextButton(onClick = { dialogRatingName = null }) {
                    Text(stringResource(R.string.harness_cancel))
                }
            }
        )
    }
}
