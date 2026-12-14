package com.example.llamadroid.ui.agent.harness

/** Most unselected sessions whose unsent text is kept; the oldest draft is dropped first. */
internal const val HARNESS_COMPOSER_DRAFT_LIMIT = 32

private fun Map<String, String>.withDraft(sessionId: String, text: String): Map<String, String> {
    val without = if (containsKey(sessionId)) this - sessionId else this
    // Blank text is not a draft: a sent or cleared composer leaves nothing behind.
    if (text.isBlank()) return without
    val next = without + (sessionId to text)
    return if (next.size > HARNESS_COMPOSER_DRAFT_LIMIT) next.entries.drop(next.size - HARNESS_COMPOSER_DRAFT_LIMIT)
        .associate { it.key to it.value } else next
}

/**
 * A typed edit. Text for the selected session is the live composer text; text tagged with another
 * session (a flush from a composer that was just left) only updates that session's draft.
 */
internal fun NativeHarnessUiState.withComposerEdit(text: String, sessionId: String?): NativeHarnessUiState {
    val target = sessionId ?: selectedSessionId
    return if (target == selectedSessionId) copy(composerText = text)
    else if (target == null) this
    else copy(composerDrafts = composerDrafts.withDraft(target, text))
}

/**
 * Keeps drafts per session after any state change: switching sessions stores the leaving session's
 * text and loads the arriving session's draft (or an empty composer); a sent or cleared composer
 * leaves no draft behind. Drafts live only in memory and are never written to disk or diagnostics.
 */
internal fun NativeHarnessUiState.reconcileComposerDrafts(previous: NativeHarnessUiState): NativeHarnessUiState {
    val before = previous.selectedSessionId
    val after = selectedSessionId
    if (before == after) {
        return if (composerText != previous.composerText && after != null) {
            // Live text of the selected session is authoritative; it must not also linger as a draft.
            if (composerDrafts.containsKey(after)) copy(composerDrafts = composerDrafts - after) else this
        } else this
    }
    var drafts = composerDrafts
    if (before != null) drafts = drafts.withDraft(before, previous.composerText)
    if (after == null) return copy(composerDrafts = drafts, composerText = "")
    val draft = drafts[after]
    val remaining = if (drafts.containsKey(after)) drafts - after else drafts
    val text = when {
        // The transform set the text together with the selection: that text is deliberate.
        composerText != previous.composerText -> composerText
        // Text typed on the empty screen (no session yet) moves into the first session.
        before == null && draft == null -> composerText
        else -> draft.orEmpty()
    }
    return copy(composerDrafts = remaining, composerText = text)
}

/**
 * Clears the composer after [submittedText] was accepted for [sessionId], touching only that
 * session: live text only if it is still selected and unchanged (text typed after Send survives),
 * otherwise only its stored draft when that still equals what was sent.
 */
internal fun NativeHarnessUiState.withSubmittedComposerCleared(
    sessionId: String?,
    submittedText: String,
): NativeHarnessUiState {
    if (sessionId == null) return this
    if (selectedSessionId == sessionId) {
        return if (composerText == submittedText) copy(composerText = "") else this
    }
    return if (composerDrafts[sessionId] == submittedText) copy(composerDrafts = composerDrafts - sessionId) else this
}
