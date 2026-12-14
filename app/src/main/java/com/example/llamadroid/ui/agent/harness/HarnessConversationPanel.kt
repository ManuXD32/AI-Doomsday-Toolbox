package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect

/** Conversation scrolling follows streamed content until the reader scrolls away. */
@Composable
internal fun HarnessChatTab(
    state: NativeHarnessUiState,
    onAction: (NativeHarnessUiAction) -> Unit,
    modifier: Modifier = Modifier,
    /** Project an empty project's "New chat" button creates the first chat in (explicit id). */
    newChatProjectId: String? = null,
) {
    val listState = rememberLazyListState()
    val scrollScope = rememberCoroutineScope()
    val transcript = remember(state.transcript) { boundedHarnessTranscript(state.transcript) }
    val timelineEntries = remember(transcript, state.structuredTranscript) {
        nativeHarnessTimelineEntries(transcript, state.structuredTranscript)
    }
    var followLatest by rememberSaveable(state.selectedSessionId) { mutableStateOf(true) }
    var autoScrolling by remember { mutableStateOf(false) }
    val nearTail by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull()
            layout.totalItemsCount == 0 || (last != null &&
                last.index == layout.totalItemsCount - 1 &&
                last.offset + last.size <= layout.viewportEndOffset + 24)
        }
    }
    LaunchedEffect(listState, state.selectedSessionId) {
        snapshotFlow { Triple(listState.isScrollInProgress, nearTail, autoScrolling) }
            .collect { (scrolling, atEnd, automatic) ->
                if (scrolling && !automatic) followLatest = atEnd
            }
    }
    val requestKey = remember(state.questions, state.approvals, state.plans) {
        state.questions.map { it.id } + state.approvals.map { it.id } + state.plans.map { it.id }
    }
    val lastStructured = state.structuredTranscript.lastOrNull { !it.isMetadataOnly }
    LaunchedEffect(state.selectedSessionId, transcript.lastOrNull(), lastStructured) {
        if (followLatest) {
            autoScrolling = true
            try {
                withFrameNanos { }
                listState.scrollHarnessToEnd()
            } finally { autoScrolling = false }
        }
    }
    LaunchedEffect(state.selectedSessionId, requestKey) {
        if (requestKey.isNotEmpty()) {
            followLatest = true
            autoScrolling = true
            try {
                withFrameNanos { }
                listState.scrollHarnessToEnd()
            } finally { autoScrolling = false }
        }
    }
    Box(modifier = modifier.fillMaxWidth()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("harness_chat_timeline"),
            contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
        state.notice?.let { notice ->
            item(key = "notice") {
                HarnessNoticeBanner(notice, onAction)
            }
        }
        if (transcript.isEmpty() && state.structuredTranscript.isEmpty()) {
            item(key = "empty") {
                Box(
                    modifier = Modifier
                        .fillParentMaxWidth()
                        .padding(vertical = 56.dp, horizontal = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = stringResource(
                                if (state.selectedSessionId == null) {
                                    R.string.harness_empty_session_message
                                } else {
                                    R.string.harness_empty_message
                                }
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        if (state.selectedSessionId == null && state.runtime.status == HarnessRuntimeStatus.RUNNING) {
                            Button(
                                onClick = {
                                    onAction(
                                        newChatProjectId?.let { NativeHarnessUiAction.CreateSessionIn(it) }
                                            ?: NativeHarnessUiAction.CreateSession,
                                    )
                                },
                                modifier = Modifier.testTag("harness_empty_new_chat"),
                            ) { Text(stringResource(R.string.harness_drawer_new_chat), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
            }
        } else {
            if (state.canLoadOlderMessages) {
                item(key = "load-older-messages") {
                    OutlinedButton(
                        onClick = { onAction(NativeHarnessUiAction.LoadOlderMessages) },
                        enabled = !state.isLoadingOlderMessages,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            stringResource(
                                if (state.isLoadingOlderMessages) {
                                    R.string.harness_loading_older_messages
                                } else {
                                    R.string.harness_load_older_messages
                                }
                            )
                        )
                    }
                }
            }
            harnessTranscriptTimeline(
                sessionKey = state.selectedSessionId,
                transcript = transcript,
                structured = state.structuredTranscript,
                detail = state.structuredDetail,
                feedback = state.messageFeedback,
                onAction = onAction,
                composerHasDraft = state.composerText.isNotBlank(),
                entries = timelineEntries,
                actionHooks = NativeHarnessTranscriptActionHooks(
                    onCopyTurn = { target -> target.sessionId?.let { sessionId ->
                        onAction(NativeHarnessUiAction.CopyTranscriptTurn(
                            sessionId, target.turn.toLong(), target.tailSequence, target.branchSequence,
                        ))
                    } },
                    onBranchTurn = { target -> target.sessionId?.let { sessionId ->
                        target.branchSequence?.let { sequence ->
                            onAction(NativeHarnessUiAction.ForkTranscriptTurn(sessionId, sequence))
                        }
                    } },
                    onCopyMessage = { target -> target.sessionId?.let { sessionId ->
                        onAction(NativeHarnessUiAction.CopyTranscriptMessage(sessionId, target.turn?.toLong(), target.messageSequence))
                    } },
                    isCopying = state.isCopyingTranscript,
                    onCancelCopy = { onAction(NativeHarnessUiAction.CancelTranscriptCopy) },
                ),
            )
        }
        // Approvals and questions are docked above the composer (HarnessDockedRequestPanel).
        items(state.plans, key = { "request-plan-${it.id}" }) { plan ->
            HarnessPlanCard(plan, onAction)
        }
        // After the last message, right above the composer (not above the first user message).
        if (harnessShouldSuggestCompact(state)) {
            item(key = "compact-chat-hint") { HarnessCompactChatHint(onAction, Modifier.padding(horizontal = 4.dp)) }
        }
        }
        if (!nearTail) {
            HarnessScrollToBottomButton(
                onClick = {
                    if (listState.layoutInfo.totalItemsCount > 0) {
                        scrollScope.launch {
                            followLatest = true
                            autoScrolling = true
                            try { listState.scrollHarnessToEnd() }
                            finally { autoScrolling = false }
                        }
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 10.dp),
            )
        }
    }
}

/** Small circular tonal button shown while the reader is away from the newest message. */
@Composable
internal fun HarnessScrollToBottomButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(36.dp).testTag("harness_scroll_to_bottom"),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 2.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                Icons.Filled.ArrowDownward,
                contentDescription = stringResource(R.string.harness_jump_to_latest),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

private suspend fun LazyListState.scrollHarnessToEnd() {
    val count = layoutInfo.totalItemsCount
    if (count == 0) return
    scrollToItem(count - 1)
    val tail = layoutInfo.visibleItemsInfo.lastOrNull() ?: return
    // The final item itself may be taller than the viewport.
    val remaining = (tail.offset + tail.size - layoutInfo.viewportEndOffset).coerceAtLeast(0)
    if (remaining > 0) scrollBy(remaining.toFloat())
}
