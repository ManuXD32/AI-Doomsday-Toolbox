package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlamaIdleSleepParserTest {
    @Test fun sleepAndWakeLines() {
        assertEquals(LlamaIdleSleepPhase.SLEEPING,
            LlamaIdleSleepParser.phaseForLine("srv  handle_sleeping_state: server is entering sleeping state"))
        assertEquals(LlamaIdleSleepPhase.WAKING,
            LlamaIdleSleepParser.phaseForLine("srv  handle_sleeping_state: server is exiting sleeping state"))
    }

    @Test fun unrelatedLinesAreIgnored() {
        assertNull(LlamaIdleSleepParser.phaseForLine("srv  load_model: loading model 'x.gguf'"))
        assertNull(LlamaIdleSleepParser.phaseForLine("main: server is listening on http://127.0.0.1:8080"))
    }

    @Test fun wakeReadyLines() {
        assertTrue(LlamaIdleSleepParser.isWakeReady("srv  update_slots: all slots are idle"))
        assertFalse(LlamaIdleSleepParser.isWakeReady("llm_load_tensors: loading"))
    }

    @Test fun statusTextRoundTrip() {
        for (p in LlamaIdleSleepPhase.entries) {
            assertEquals(p, LlamaIdleSleepParser.phaseOfStatusText(LlamaIdleSleepParser.statusTextFor(p)))
        }
        assertNull(LlamaIdleSleepParser.phaseOfStatusText("Loading model..."))
        assertNull(LlamaIdleSleepParser.phaseOfStatusText(null))
    }
}
