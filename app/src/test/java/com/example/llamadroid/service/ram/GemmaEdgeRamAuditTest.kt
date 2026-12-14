package com.example.llamadroid.service.ram

import com.example.llamadroid.service.LlamaSessionPinnedLines
import com.example.llamadroid.service.PinnedLines
import com.example.llamadroid.service.RamStopNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Audit of the P11 case: two ~3 GB gemma-4-E2B servers did not "fit" in 8.3 GB. Assumed profile: 3100 MiB file whose
 * per-layer embedding table is 1300 MiB, 35 layers (20 share KV), 1 KV head x 256, window 512, ctx 4096 / 32768.
 */
class GemmaEdgeRamAuditTest {
    private val mib = 1024L * 1024L
    private val shape = LlamaModelShape(
        layers = 35, kvHeads = 1.0, headDimK = 256, headDimV = 256,
        slidingWindow = 512, swaLayerFraction = 0.8, sharedKvLayers = 20
    )
    private val oldShape = shape.copy(sharedKvLayers = 0, swaLayerFraction = 0.5)

    private fun total(ctx: Int, table: Long, s: LlamaModelShape) = LlamaRamEstimator.estimate(
        LlamaRamInputs(modelFileBytes = 3100 * mib, totalContext = ctx, shape = s, pageableTableBytes = table)
    ).totalBytes

    @Test fun beforeAndAfterEstimates() {
        // Before: whole file + unshared KV (+ default 0.5 SWA share) + compute: 3443.5 / 3933.5 MiB.
        assertEquals(3443.5, total(4096, 0, oldShape) / mib.toDouble(), 0.01)
        assertEquals(3933.5, total(32768, 0, oldShape) / mib.toDouble(), 0.01)
        // After: table pageable, 15 KV layers, 80% SWA: about 2080 / 2164 MiB (fractional KV rounding).
        assertEquals(2080.0, total(4096, 1300 * mib, shape) / mib.toDouble(), 2.0)
        assertEquals(2164.0, total(32768, 1300 * mib, shape) / mib.toDouble(), 2.0)
    }

    @Test fun tableStaysResidentWithMlock() {
        val e = LlamaRamEstimator.estimate(
            LlamaRamInputs(modelFileBytes = 3100 * mib, totalContext = 4096, shape = shape, fullyResident = true, pageableTableBytes = 1300 * mib)
        )
        assertEquals(3100 * mib, e.weightsBytes)
        assertEquals(0L, e.pageableWeightBytes)
    }

    @Test fun gemma4DefaultsToTheFourToOneLocalPattern() {
        assertEquals(0.8, GgufModelShapeReader.swaFraction("gemma4", 0), 1e-9)
    }

    @Test fun refuseStopsNothing() {
        val c = LocalModelCandidate("card:1", 100 * mib, true, 1)
        assertTrue(bestEffortStops(5000 * mib, 1000 * mib, false, listOf(c)).isEmpty())
    }

    @Test fun ramStopNoteRoundTripsAndSurvivesCapture() {
        val note = RamStopNote(3_000_000_000L, 2_500_000_000L, "Gemma 4 E2B\tNV")
        val p = PinnedLines("Graph splits: 2", listOf("llama_moe_cache: a"), note)
        val back = LlamaSessionPinnedLines.decode(LlamaSessionPinnedLines.encode(p))
        assertEquals(note.copy(forName = "Gemma 4 E2B NV"), back.ramStop)
        assertEquals("Graph splits: 2", back.graphSplits)
        val merged = LlamaSessionPinnedLines.merge(back, "Graph splits: 3", emptyList())
        assertEquals(back.ramStop, merged.ramStop)
        assertTrue(!PinnedLines(null, emptyList(), note).isEmpty)
    }

    @Test fun recordIsOneLineWithAllParts() {
        val e = LlamaRamEstimator.estimate(LlamaRamInputs(modelFileBytes = 3100 * mib, totalContext = 4096, shape = shape, pageableTableBytes = 1300 * mib))
        val line = RamStopRecord.describe(e, RamSnapshot(4000 * mib, false, 0L), "E2B", listOf("card:1"), 1)
        assertTrue(!line.contains('\n'))
        assertTrue(Regex("estimate 20[78][0-9] MiB").containsMatchIn(line))
        assertTrue(line.contains("margin 768 MiB"))
        assertTrue(line.contains("stopped=card:1"))
    }
}
