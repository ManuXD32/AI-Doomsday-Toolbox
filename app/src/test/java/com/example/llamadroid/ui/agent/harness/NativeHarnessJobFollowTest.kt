package com.example.llamadroid.ui.agent.harness

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeHarnessJobFollowTest {
    private fun frame(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun openedOutputAndStatusFramesBuildTheBox() {
        var out = HarnessJobOutputUi("bash-1")
        out = applyJobFollowFrame(out, frame("""{"type":"opened","job":{"id":"bash-1","status":"running"},"from":0}"""))
        assertTrue(out.opened)
        assertEquals("running", out.status)
        assertEquals(0L, out.next)
        out = applyJobFollowFrame(out, frame("""{"type":"output","chunks":[{"at":1,"text":"hello "},{"at":2,"text":"world","channel":"stderr"}],"next":11}"""))
        assertEquals("hello world", out.text)
        assertEquals(11L, out.next)
        out = applyJobFollowFrame(out, frame("""{"type":"status","job":{"id":"bash-1","status":"killed","detail":"signal: SIGTERM; cancelled by the user"}}"""))
        assertTrue(out.finished)
        assertEquals("killed", out.status)
        assertEquals("signal: SIGTERM; cancelled by the user", out.detail)
    }

    @Test
    fun resumeCursorSurvivesReopenAndKeepsText() {
        var out = HarnessJobOutputUi("j", text = "abc", next = 3)
        out = applyJobFollowFrame(out, frame("""{"type":"opened","job":{"status":"running"},"from":3}"""))
        assertEquals("abc", out.text)
        assertEquals(3L, out.next)
        out = applyJobFollowFrame(out, frame("""{"type":"output","chunks":[{"text":"d"}],"next":4}"""))
        assertEquals("abcd", out.text)
        assertEquals(4L, out.next)
        assertEquals(out, applyJobFollowFrame(out, frame("""{"type":"unknown"}""")))
    }

    @Test
    fun outputIsCappedToTheNewest64KiB() {
        val big = "a".repeat(HARNESS_JOB_OUTPUT_CAP) + "b".repeat(10)
        val out = applyJobFollowFrame(
            HarnessJobOutputUi("j"),
            frame("""{"type":"output","chunks":[{"text":"$big"}],"next":1}"""),
        )
        assertEquals(HARNESS_JOB_OUTPUT_CAP, out.text.length)
        assertTrue(out.text.endsWith("b".repeat(10)))
        assertEquals("xyz", capJobOutput("wxyz", cap = 3))
    }

    @Test
    fun stopNeedsTwoPressesOnTheSameJob() {
        val first = pressJobStop(null, "a")
        assertEquals("a", first.armedJobId)
        assertFalse(first.confirmed)
        val other = pressJobStop("a", "b")
        assertEquals("b", other.armedJobId)
        assertFalse(other.confirmed)
        val second = pressJobStop("a", "a")
        assertNull(second.armedJobId)
        assertTrue(second.confirmed)
        assertEquals(3_000L, HARNESS_JOB_STOP_CONFIRM_MS)
    }

    @Test
    fun jobRowsParseTimesAndElapsedFreezesWhenFinished() {
        val hooks = NativeHarnessJobHooks(canKill = true)
        val running = parseHarnessJob(frame("""{"id":"j","label":"server","status":"running","startedAt":1000}"""), hooks)
        assertTrue(running.isRunning())
        assertTrue(running.canKill)
        assertEquals("1:05", formatJobElapsed(running, 66_000L))
        val done = parseHarnessJob(frame("""{"id":"j","status":"killed","startedAt":1000,"finishedAt":4000}"""), hooks)
        assertFalse(done.isRunning())
        assertFalse(done.canKill)
        assertEquals("0:03", formatJobElapsed(done, 999_999L))
        assertEquals("1:01:01", formatJobElapsed(running.copy(startedAtMillis = 0), 3_661_000L))
        assertNull(formatJobElapsed(running.copy(startedAtMillis = null), 5L))
    }
}
