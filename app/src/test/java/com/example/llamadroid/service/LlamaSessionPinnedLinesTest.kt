package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlamaSessionPinnedLinesTest {
    private val empty = PinnedLines(null, emptyList())

    @Test fun classifiesLines() {
        assertTrue(LlamaSessionPinnedLines.isGraphLine("I Graph splits: 5 (HTP0 3, CPU 2); CPU ops: none"))
        assertTrue(LlamaSessionPinnedLines.isMoeLine("llama_moe_cache: direct I/O: 3 MiB read"))
        assertTrue(!LlamaSessionPinnedLines.isMoeLine("srv: nothing"))
    }

    @Test fun mergeKeepsLatestGraphAndAppendsMoe() {
        val a = LlamaSessionPinnedLines.merge(empty, "Graph splits: 1", listOf("llama_moe_cache: a"))
        val b = LlamaSessionPinnedLines.merge(a, null, listOf("llama_moe_cache: b"))
        assertEquals("Graph splits: 1", b.graphSplits)
        assertEquals(listOf("llama_moe_cache: a", "llama_moe_cache: b"), b.moeCache)
        assertEquals("Graph splits: 2", LlamaSessionPinnedLines.merge(b, "Graph splits: 2", emptyList()).graphSplits)
    }

    @Test fun moeLinesBounded() {
        val many = (1..100).map { "llama_moe_cache: $it" }
        val m = LlamaSessionPinnedLines.merge(empty, null, many)
        assertEquals(LlamaSessionPinnedLines.MAX_MOE_LINES, m.moeCache.size)
        assertEquals("llama_moe_cache: 100", m.moeCache.last())
    }

    @Test fun encodeDecodeRoundTrip() {
        val p = PinnedLines("Graph splits: 3 (CPU 3)", listOf("llama_moe_cache: x", "llama_moe_cache: y"))
        assertEquals(p, LlamaSessionPinnedLines.decode(LlamaSessionPinnedLines.encode(p)))
        assertNull(LlamaSessionPinnedLines.decode("").graphSplits)
    }

    @Test fun idleStopRoundTrips() {
        val p = PinnedLines(null, emptyList(), null, 10)
        val d = LlamaSessionPinnedLines.decode(LlamaSessionPinnedLines.encode(p))
        assertEquals(10, d.idleStopMinutes)
        assertEquals(false, d.isEmpty)
        assertNull(LlamaSessionPinnedLines.decode("G\tx\n").idleStopMinutes)
    }

    @Test fun zeroLookupsSummary() {
        val s = LlamaMoeCacheStats.parse(listOf("llama_moe_cache: ubatch <= 1: hits = 0, misses = 0 (0 on the CPU), hit rate = 0%"))!!
        assertEquals(0L, s.hits + s.misses)
    }
}
