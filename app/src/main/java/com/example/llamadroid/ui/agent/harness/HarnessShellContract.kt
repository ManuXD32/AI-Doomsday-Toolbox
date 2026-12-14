package com.example.llamadroid.ui.agent.harness

/**
 * Shared contract for the reference-style Harness shell (drawer, chat top bar, details sheet).
 * Pure functions only; UI packages build on these so status rules live in one place.
 */
enum class HarnessSessionStatusKind { IDLE, WORKING, NEEDS_YOU, STOPPING }

private const val ATTENTION_PREVIEW_MAX_CHARS = 120

/** Groups attention entries by session; preview uses the newest entry's title, bounded. */
internal fun harnessSessionAttention(entries: List<HarnessAttentionEntry>): Map<String, HarnessSessionAttentionUi> =
    entries.groupBy { it.sessionId }.mapValues { (_, group) ->
        val preview = group.asReversed().firstNotNullOfOrNull { entry ->
            (entry.approval?.title ?: entry.question?.title ?: entry.plan?.title)?.takeIf { it.isNotBlank() }
        }?.take(ATTENTION_PREVIEW_MAX_CHARS)
        HarnessSessionAttentionUi(
            questions = group.count { it.question != null },
            approvals = group.count { it.approval != null },
            plans = group.count { it.plan != null },
            previewTitle = preview,
        )
    }

/** Status of the selected session for the chat title chip. */
internal fun harnessSelectedStatus(state: NativeHarnessUiState): HarnessSessionStatusKind {
    val selected = state.selectedSessionId ?: return HarnessSessionStatusKind.IDLE
    return when {
        state.isStoppingTurn -> HarnessSessionStatusKind.STOPPING
        state.questions.isNotEmpty() || state.approvals.isNotEmpty() || state.plans.isNotEmpty() ||
            (state.sessionAttention[selected]?.total ?: 0) > 0 -> HarnessSessionStatusKind.NEEDS_YOU
        state.canCancelTurn || state.generationActivity != null ||
            state.sessions.firstOrNull { it.id == selected }?.isRunning == true -> HarnessSessionStatusKind.WORKING
        else -> HarnessSessionStatusKind.IDLE
    }
}

/** Status of a drawer row; attention wins over running. */
internal fun harnessRowStatus(
    session: HarnessSessionUiState,
    attention: HarnessSessionAttentionUi?,
): HarnessSessionStatusKind = when {
    (attention?.total ?: 0) > 0 -> HarnessSessionStatusKind.NEEDS_YOU
    session.isRunning -> HarnessSessionStatusKind.WORKING
    else -> HarnessSessionStatusKind.IDLE
}
