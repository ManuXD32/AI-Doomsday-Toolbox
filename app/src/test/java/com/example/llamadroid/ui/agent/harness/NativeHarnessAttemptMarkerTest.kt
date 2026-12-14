package com.example.llamadroid.ui.agent.harness

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeHarnessAttemptMarkerTest {
    private fun attempt(seq: Int, stream: List<JsonObject>, usage: Boolean = false) = buildJsonObject {
        put("type", "assistant/attempt")
        put("seq", seq)
        putJsonObject("data") {
            put("turn", 9)
            put("step", 1)
            putJsonArray("stream") { stream.forEach(::add) }
            if (usage) putJsonObject("usage") { put("inputTokens", 5); put("outputTokens", 2) }
        }
    }

    private fun finish(kind: String) = buildJsonObject {
        put("type", "chunk")
        putJsonObject("chunk") {
            put("type", "finish")
            putJsonObject("reason") {
                put("kind", kind)
                if (kind == "error") put("failure", "ADT provider request failed")
            }
        }
    }

    @Test
    fun stoppedAttemptBecomesStoppedMarkerWithoutRawFields() {
        val item = harnessParseEvent(attempt(1, emptyList()))
        assertEquals(HarnessTranscriptMarker.STOPPED, item?.marker)
        assertFalse(item!!.text.contains("turn:"))
    }

    @Test
    fun failedAttemptBecomesInterruptedMarkerAndHidesFailureText() {
        val item = harnessParseEvent(attempt(2, listOf(finish("error"))))
        assertEquals(HarnessTranscriptMarker.INTERRUPTED, item?.marker)
        assertTrue(item!!.text.isEmpty())
    }

    @Test
    fun completedAttemptWithUsageHasNoMarkerOrText() {
        val item = harnessParseEvent(attempt(3, listOf(finish("stop")), usage = true))
        assertNull(item?.marker)
        assertEquals("", item?.text)
    }

    @Test
    fun lifecycleEventsNeverDumpFields() {
        val end = buildJsonObject {
            put("type", "turn/end")
            put("seq", 4)
            putJsonObject("data") {
                put("turn", 3)
                putJsonObject("reason") { put("kind", "error") }
            }
        }
        assertNull(harnessParseEvent(end))
        assertTrue(harnessAttemptMarker(buildJsonObject { put("stream", buildJsonArray { }) }) != null)
    }

    @Test
    fun continueTypesAndSubmitsForBlankComposer() {
        val actions = harnessContinueActions("s1")
        assertEquals(NativeHarnessUiAction.UpdateComposer("Continue", "s1"), actions[0])
        assertEquals(NativeHarnessUiAction.SubmitComposer, actions[1])
    }

    @Test
    fun interruptedMarkerIsHiddenWhenLaterAttemptOfSameTurnCompleted() {
        val failed = harnessParseEvent(attempt(5, listOf(finish("error"))))!!
        val retried = harnessParseEvent(attempt(7, listOf(finish("stop")), usage = true))!!
        assertTrue(harnessRecoveredAttemptTurns(listOf(failed, retried)).contains(9L to 5L))
        assertTrue(harnessRecoveredAttemptTurns(listOf(failed)).isEmpty())
        val entries = nativeHarnessTimelineEntries(listOf(failed, retried), emptyList())
        assertTrue(entries.none { it is NativeHarnessTimelineEntry.Plain && it.item.marker != null })
        val alone = nativeHarnessTimelineEntries(listOf(failed), emptyList())
        assertEquals(1, alone.size)
    }
}
