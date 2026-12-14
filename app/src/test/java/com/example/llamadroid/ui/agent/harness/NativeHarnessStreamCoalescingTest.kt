package com.example.llamadroid.ui.agent.harness

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap

/** U5 gates (a) reducer timing/exactness and (b) transcript ordering for coalesced stream deltas. */
class NativeHarnessStreamCoalescingTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val sessionId = "s1"
    private val flow = MutableStateFlow(NativeHarnessUiState(selectedSessionId = sessionId))
    private val ui = NativeHarnessAssistantStreamUi(ConcurrentHashMap(), scope) { transform -> flow.update(transform) }

    @After fun tearDown() = scope.cancel()

    private fun frame(type: String, revision: Int, index: Int? = null, text: String? = null): JsonObject = buildJsonObject {
        put("type", type)
        put("revision", revision)
        put("attemptId", "attempt-1")
        if (index != null) put("index", index)
        if (text != null) putJsonObject("chunk") {
            put("type", "text-delta")
            put("text", text)
        }
    }

    private suspend fun stream(count: Int, size: Int, firstRevision: Int = 1, firstIndex: Int = 0, label: String = ""): String {
        val expected = StringBuilder()
        repeat(count) { i ->
            val text = (label + i).padEnd(size, 'x').take(size)
            expected.append(text)
            ui.apply(sessionId, frame("chunk", firstRevision + i, firstIndex + i, text))
        }
        return expected.toString()
    }

    private fun streamText(): String? = flow.value.transcript.firstOrNull { it.id == "stream-$sessionId" }?.text

    @Test
    fun assistantStreamEndDoesNotClearCancellableTurn() = runBlocking {
        flow.update { it.copy(canCancelTurn = true) } // turn/start
        ui.apply(sessionId, frame("start", 1))
        ui.apply(sessionId, frame("chunk", 2, 0, "hello"))
        ui.apply(sessionId, frame("end", 3, 1))
        assertTrue(flow.value.canCancelTurn) // tool events follow the stream
        ui.apply(sessionId, frame("start", 4))
        assertTrue(flow.value.canCancelTurn)
        ui.apply(sessionId, frame("end", 5, 0))
        assertTrue(flow.value.canCancelTurn)
        // turn/end is applied by the controller from the event, never by the stream.
        flow.update { it.copy(canCancelTurn = false) }
        ui.apply(sessionId, frame("start", 6))
        assertEquals(false, flow.value.canCancelTurn)
    }

    @Test
    fun twoThousandDeltasAreFastAndTheFinalTextIsExact() = runBlocking {
        ui.apply(sessionId, frame("start", 1))
        val started = System.nanoTime()
        val expected = stream(count = 2_000, size = 20, firstRevision = 2)
        ui.flush(sessionId)
        val coalescedMs = (System.nanoTime() - started) / 1_000_000.0
        // 40,000 chars exceed the 24,000-char render bound: the bounded prefix must be exact.
        assertEquals(boundedHarnessMessage(expected), streamText())
        val baselineMs = oldPerChunkReducerMillis(count = 2_000, size = 20)
        println("U5-GATE-A coalesced=%.1f ms baseline(per-chunk mutate+concat)=%.1f ms".format(coalescedMs, baselineMs))
        assertTrue("2,000 deltas took $coalescedMs ms", coalescedMs < 200.0)
    }

    @Test
    fun belowTheRenderBoundTheTextIsReproducedByteForByte() = runBlocking {
        ui.apply(sessionId, frame("start", 1))
        val expected = stream(count = 1_000, size = 20, firstRevision = 2)
        ui.apply(sessionId, frame("end", 1_002, index = 1_000))
        assertEquals(expected, streamText())
        assertEquals(false, flow.value.transcript.single { it.id == "stream-$sessionId" }.isStreaming)
    }

    @Test
    fun deltasAreCoalescedIntoFewPublishes() = runBlocking {
        var publishes = 0
        val counting = NativeHarnessAssistantStreamUi(ConcurrentHashMap(), scope) { transform -> publishes++; flow.update(transform) }
        counting.apply(sessionId, frame("start", 1))
        repeat(300) { i -> counting.apply(sessionId, frame("chunk", 2 + i, i, "ab")) }
        counting.flush(sessionId)
        println("U5-GATE-A publishes=$publishes for 300 chunks")
        assertTrue("expected coalescing, got $publishes publishes", publishes < 150)
        assertEquals("ab".repeat(300), streamText())
    }

    @Test
    fun toolEventBetweenDeltasKeepsTranscriptOrder() = runBlocking {
        flow.update { it.copy(transcript = listOf(HarnessTranscriptItem("u-1", HarnessTranscriptRole.USER, "go"))) }
        ui.apply(sessionId, frame("start", 1))
        ui.apply(sessionId, frame("chunk", 2, 0, "before "))
        ui.apply(sessionId, frame("chunk", 3, 1, "tool"))
        // The controller flushes before applying any non-stream transcript event.
        ui.flush(sessionId)
        flow.update {
            it.copy(transcript = it.transcript + HarnessTranscriptItem("tool-1", HarnessTranscriptRole.TOOL, "bash ls"))
        }
        ui.apply(sessionId, frame("chunk", 4, 2, " after"))
        ui.flush(sessionId)
        val items = flow.value.transcript
        assertEquals(listOf("u-1", "tool-1", "stream-$sessionId"), items.map { it.id })
        assertEquals("before tool after", items.last().text)
        // The tool row saw the pre-tool text, i.e. the flush landed before the tool event.
        delay(120)
        assertEquals("before tool after", streamText())
    }

    /** Pre-U5 behaviour: one state mutate per chunk with `existing + chunk` string concat. */
    private fun oldPerChunkReducerMillis(count: Int, size: Int): Double {
        val state = MutableStateFlow(NativeHarnessUiState(selectedSessionId = sessionId))
        val started = System.nanoTime()
        repeat(count) { i ->
            val text = i.toString().padEnd(size, 'x')
            state.update { current ->
                val id = "stream-$sessionId"
                val existing = current.transcript.firstOrNull { it.id == id }
                val nextText = existing?.text.orEmpty() + text
                val item = HarnessTranscriptItem(
                    id = id, role = HarnessTranscriptRole.ASSISTANT, text = boundedHarnessMessage(nextText),
                    label = "Harness", isStreaming = true, isExpandable = nextText.length > 2_000,
                    isExpanded = existing?.isExpanded ?: false,
                )
                current.copy(transcript = boundedHarnessTranscript(current.transcript.filterNot { it.id == id } + item), canCancelTurn = true)
            }
        }
        return (System.nanoTime() - started) / 1_000_000.0
    }
}
