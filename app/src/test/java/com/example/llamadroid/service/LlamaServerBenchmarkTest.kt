package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlamaServerBenchmarkTest {
    @Test
    fun parsesTimings() {
        val t = LlamaBenchParsers.parseTimings(
            """{"content":"1, 2","timings":{"prompt_n":12,"prompt_per_second":45.5,"predicted_n":32,"predicted_per_second":7.25}}"""
        )
        assertNotNull(t)
        assertEquals(12, t!!.promptN)
        assertEquals(32, t.predictedN)
        assertEquals(45.5, t.promptPerSecond, 1e-9)
        assertEquals(7.25, t.predictedPerSecond, 1e-9)
    }

    @Test
    fun rejectsMissingOrBrokenTimings() {
        assertNull(LlamaBenchParsers.parseTimings(null))
        assertNull(LlamaBenchParsers.parseTimings("not json"))
        assertNull(LlamaBenchParsers.parseTimings("""{"content":"x"}"""))
        assertNull(LlamaBenchParsers.parseTimings("""{"timings":{"prompt_n":1}}"""))
    }

    @Test
    fun medianOddEvenEmpty() {
        assertEquals(2.0, LlamaBenchParsers.median(listOf(3.0, 1.0, 2.0))!!, 1e-9)
        assertEquals(2.5, LlamaBenchParsers.median(listOf(4.0, 1.0, 2.0, 3.0))!!, 1e-9)
        assertNull(LlamaBenchParsers.median(emptyList()))
    }

    @Test
    fun deltaHandlesResetAndMissing() {
        assertEquals(50L, LlamaBenchParsers.delta(100L, 150L))
        assertNull(LlamaBenchParsers.delta(150L, 100L))
        assertNull(LlamaBenchParsers.delta(null, 100L))
        assertNull(LlamaBenchParsers.delta(100L, null))
    }

    @Test
    fun fingerprintIsShortAndStable() {
        val a = LlamaBenchParsers.fingerprint("llama-server -m x.gguf")
        assertEquals(8, a.length)
        assertEquals(a, LlamaBenchParsers.fingerprint("llama-server -m x.gguf"))
        assertTrue(a != LlamaBenchParsers.fingerprint("llama-server -m y.gguf"))
    }

    @Test
    fun reportContainsRunsAndMedian() {
        fun run(pp: Double, tg: Double) = BenchRun(BenchTimings(pp, tg, 10, 32), 2L * 1073741824L, null, 5_000)
        val text = LlamaBenchParsers.reportText(
            BenchReportInfo("m.gguf", "llama-server", "abcd1234", "3a4d30417d94"),
            listOf(run(10.0, 1.0), run(30.0, 3.0), run(20.0, 2.0))
        )
        assertTrue(text.contains("Model: m.gguf"))
        assertTrue(text.contains("Argv fingerprint: abcd1234"))
        assertTrue(text.contains("Run 2: pp 30.00 t/s (10 tok), tg 3.00 t/s (32 tok), read 2.00 GB (0.063 GB/token), major faults n/a, elapsed 5.0 s"))
        assertTrue(text.endsWith("Median: pp 20.00 t/s, tg 2.00 t/s"))
    }
}
