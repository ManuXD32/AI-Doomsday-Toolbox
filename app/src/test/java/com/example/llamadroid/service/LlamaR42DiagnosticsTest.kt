package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlamaR42DiagnosticsTest {
    private val up = LlamaMoeOptions(mmapAdvice = "upstream")

    @Test
    fun `moe cache summary sums classes and reads direct io`() {
        val lines = listOf(
            "llama_moe_cache: ubatch <= 8: hits = 900, misses = 100 (20 on the CPU), hit rate = 90.00%, uploaded = 12.50 MiB",
            "llama_moe_cache: ubatch  > 8: hits = 100, misses = 100 (0 on the CPU), hit rate = 50.00%, uploaded = 3.00 MiB",
            "llama_moe_cache: large batches: 40 experts copied from the cache, 8.00 MiB",
            "llama_moe_cache: direct I/O: 2048.00 MiB read"
        )
        val s = LlamaMoeCacheStats.parse(lines)!!
        assertEquals(1000L, s.hits)
        assertEquals(200L, s.misses)
        assertEquals(83.33, s.hitRatePercent, 0.01)
        assertEquals(2048L * 1048576L, s.directIoBytes)
    }

    @Test
    fun `moe cache keeps only the last run and tolerates no stats`() {
        assertNull(LlamaMoeCacheStats.parse(listOf("srv: nothing here")))
        val run1 = "llama_moe_cache: ubatch <= 8: hits = 1, misses = 1 (0 on the CPU), hit rate = 50.00%, uploaded = 1.00 MiB"
        val run2 = "llama_moe_cache: ubatch <= 8: hits = 9, misses = 1 (0 on the CPU), hit rate = 90.00%, uploaded = 1.00 MiB"
        val s = LlamaMoeCacheStats.parse(listOf(run1, "x", run2))!!
        assertEquals(9L, s.hits)
        assertNull(s.directIoBytes)
        assertEquals(90.0, s.hitRatePercent, 0.001)
    }

    @Test
    fun `graph split summary emitted once when the next dump starts`() {
        val g = LlamaGraphSplitSummary()
        val lines = listOf(
            "## SPLIT #0: HTP0 # 1 inputs: [inp_embd (  1K)] ",
            "node #  0 (   GET_ROWS):           inp_embd (  8K) [HTP0     1.wgt] use=1,c=1: tok_embd (500M) [ CPU  1.wgt ]",
            "## SPLIT #1: CPU # 2 inputs: [a (1K)] [b (2K)] ",
            "node #  1 ( MUL_MAT_ID):        ffn_moe-0 (  8K) [CPU      1.wgt] use=1,c=1: x (1K) [CPU ]",
            "node #  2 ( MUL_MAT_ID):        ffn_moe-1 (  8K) [CPU      1.wgt] use=1,c=1:",
            "node #  3 (       ADD):           add-1 (  8K) [CPU      1.wgt] use=1,c=1:",
            "node #  4 (   MUL_MAT):             q-1 (  8K) [HTP0     1.wgt] use=1,c=1:",
            "## SPLIT #2: HTP0 # 1 inputs: [c (1K)] "
        )
        lines.forEach { assertNull(g.observe(it)) }
        val out = g.observe("## SPLIT #0: HTP0 # 1 inputs: ")
        assertEquals("Graph splits: 3 (HTP0 2, CPU 1); CPU ops: MUL_MAT_ID x2, ADD x1", out)
        assertNull(g.observe("## SPLIT #0: HTP0 # 1 inputs: "))
    }

    @Test
    fun `graph split summary reports no CPU ops and ignores output before the first split`() {
        val g = LlamaGraphSplitSummary()
        assertNull(g.observe("node #  0 (   MUL_MAT):  q (  8K) [CPU      1.wgt] use=1,c=1:"))
        g.observe("## SPLIT #0: HTP0 # 0 inputs")
        g.observe("node #  0 (   MUL_MAT):  q (  8K) [HTP0     1.wgt] use=1,c=1:")
        assertEquals("Graph splits: 1 (HTP0 1); CPU ops: none", g.observe("## SPLIT #0: HTP0 # 0 inputs"))
    }

    @Test
    fun `scheduler debug adds lv 5 unless a level is set`() {
        val opts = LlamaExtraOptions()
        assertEquals(listOf("-lv", "5"), LlamaExtraArgs.args(opts, emptyList(), schedulerDebug = true))
        assertTrue(LlamaExtraArgs.args(opts, emptyList(), schedulerDebug = false).isEmpty())
        assertEquals(listOf("-lv", "2"), LlamaExtraArgs.args(opts.copy(logLevel = 2), emptyList(), schedulerDebug = true))
        assertTrue(LlamaExtraArgs.args(opts, listOf("-lv", "1"), schedulerDebug = true).isEmpty())
        assertTrue(LlamaExtraArgs.args(opts, listOf("--verbosity=3"), schedulerDebug = true).isEmpty())
        // Trace (4) stays valid, Debug (5) is accepted, 6 is dropped.
        assertEquals(listOf("-lv", "4"), LlamaExtraArgs.args(LlamaExtraOptions(logLevel = 4), emptyList()))
        assertEquals(listOf("-lv", "5"), LlamaExtraArgs.args(LlamaExtraOptions(logLevel = 5), emptyList()))
        assertTrue(LlamaExtraArgs.args(LlamaExtraOptions(logLevel = 6), emptyList()).isEmpty())
    }

    @Test
    fun `verbose npu log sets hexagon env only for hexagon binaries`() {
        val o = LlamaMoeOptions(mmapAdvice = "upstream", npuVerboseLog = true)
        assertEquals(mapOf("GGML_HEXAGON_VERBOSE" to "1"), LlamaChildEnv.envFor(o, 1, LlamaExtraOptions()))
        assertEquals(emptyMap<String, String>(), LlamaChildEnv.envFor(o))
        assertEquals(emptyMap<String, String>(), LlamaChildEnv.envFor(o.copy(npuVerboseLog = false), 1, LlamaExtraOptions()))
    }

    @Test
    fun `hexagon batching env only when set and only for hexagon`() {
        assertEquals(emptyMap<String, String>(), LlamaChildEnv.envFor(up, 1, LlamaExtraOptions()))
        val x = LlamaExtraOptions(hexOpBatch = 4096, hexOpQueue = 16, hexOpPoll = 0)
        assertEquals(
            mapOf("GGML_HEXAGON_OPBATCH" to "4096", "GGML_HEXAGON_OPQUEUE" to "16", "GGML_HEXAGON_OPPOLL" to "0"),
            LlamaChildEnv.envFor(up, 1, x)
        )
        assertEquals(emptyMap<String, String>(), LlamaChildEnv.envFor(up, 1, null))
        assertEquals(mapOf("GGML_HEXAGON_OPBATCH" to "8"), LlamaChildEnv.envFor(up, 1, LlamaExtraOptions(hexOpBatch = 8)))
        val n = LlamaExtraOptions(hexOpBatch = 0, hexOpQueue = -3, hexOpPoll = -1).normalized()
        assertNull(n.hexOpBatch); assertNull(n.hexOpQueue); assertNull(n.hexOpPoll)
        assertNotNull(LlamaExtraOptions(hexOpPoll = 0).normalized().hexOpPoll)
        val env = mutableMapOf("GGML_HEXAGON_OPBATCH" to "1")
        LlamaChildEnv.applyTo(env, emptyMap())
        assertTrue(env.isEmpty())
    }
}
