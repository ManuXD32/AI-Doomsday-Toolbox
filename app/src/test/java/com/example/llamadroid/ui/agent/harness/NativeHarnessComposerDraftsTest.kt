package com.example.llamadroid.ui.agent.harness

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeHarnessComposerDraftsTest {
    private fun state(selected: String?, text: String = "", drafts: Map<String, String> = emptyMap()) =
        NativeHarnessUiState(selectedSessionId = selected, composerText = text, composerDrafts = drafts)

    private fun select(from: NativeHarnessUiState, id: String) =
        from.copy(selectedSessionId = id).reconcileComposerDrafts(from)

    @Test
    fun draftsSurviveSwitchingSessions() {
        val a = state("a", "hello a")
        val b = select(a, "b")
        assertEquals("", b.composerText)
        val typedB = b.withComposerEdit("hello b", "b")
        val backToA = select(typedB, "a")
        assertEquals("hello a", backToA.composerText)
        assertEquals("hello b", select(backToA, "b").composerText)
    }

    @Test
    fun lateFlushFromLeftSessionOnlyUpdatesItsOwnDraft() {
        val b = select(state("a", "typed"), "b")
        val flushed = b.withComposerEdit("typed more", "a")
        assertEquals("", flushed.composerText)
        assertEquals("typed more", select(flushed, "a").composerText)
    }

    @Test
    fun clearedOrSentDraftIsDropped() {
        val b = select(state("a", "draft"), "b")
        val cleared = b.withComposerEdit("", "a")
        assertFalse(cleared.composerDrafts.containsKey("a"))
        val sent = select(state("a", "x"), "b").let { select(it, "a") }.copy(composerText = "").reconcileComposerDrafts(state("a", "x"))
        assertTrue(sent.composerDrafts.isEmpty())
        assertEquals("", select(sent, "b").let { select(it, "a") }.composerText)
    }

    @Test
    fun draftsAreCapped() {
        var s = state("s0", "t")
        repeat(HARNESS_COMPOSER_DRAFT_LIMIT + 10) { i -> s = select(s.copy(composerText = "t$i"), "s${i + 1}") }
        assertTrue(s.composerDrafts.size <= HARNESS_COMPOSER_DRAFT_LIMIT)
    }

    @Test
    fun ackAfterSwitchClearsOnlyTheSubmittedSession() {
        val inB = select(state("a", "send me"), "b").withComposerEdit("typing in b", "b")
        val cleared = inB.withSubmittedComposerCleared("a", "send me")
        assertEquals("typing in b", cleared.composerText)
        assertFalse(cleared.composerDrafts.containsKey("a"))
    }

    @Test
    fun ackKeepsTextTypedAfterSendAndDraftsThatChanged() {
        val typedAfter = state("a", "send me and more")
        assertEquals("send me and more", typedAfter.withSubmittedComposerCleared("a", "send me").composerText)
        assertEquals("", state("a", "send me").withSubmittedComposerCleared("a", "send me").composerText)
        val changedDraft = state("b", "", mapOf("a" to "edited later"))
        assertEquals("edited later", changedDraft.withSubmittedComposerCleared("a", "send me").composerDrafts["a"])
    }

    @Test
    fun textFromTheEmptyScreenMovesIntoTheFirstSession() {
        val empty = state(null, "typed before any session")
        assertEquals("typed before any session", select(empty, "new").composerText)
        val withDraft = state(null, "x", mapOf("new" to "stored"))
        assertEquals("stored", select(withDraft, "new").composerText)
    }

    @Test
    fun transformSettingTextAndSelectionTogetherKeepsTheText() {
        val prev = state("a", "old a", mapOf("b" to "old b"))
        val next = prev.copy(selectedSessionId = "b", composerText = "prompt").reconcileComposerDrafts(prev)
        assertEquals("prompt", next.composerText)
        assertEquals("old a", next.composerDrafts["a"])
        assertFalse(next.composerDrafts.containsKey("b"))
    }
}
