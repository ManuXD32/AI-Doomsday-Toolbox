package com.example.llamadroid.service

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SdDecodeRetryTest {
    private val argv = listOf(
        "sd-cli", "-M", "vid_gen", "--backend", "te=cpu,diffusion=htp0,vae=htp0",
        "--max-vram", "htp0=3.0", "--max-vram", "cpu=2", "--latent-out", "/c/x.npy", "-o", "out.avi"
    )

    private fun latent(content: String = "x"): File =
        File.createTempFile("latent", ".npy").apply { writeText(content); deleteOnExit() }

    @Test
    fun checkpointOnlyWhenSupportedAndVaeOnAccelerator() {
        val base = argv.filterNot { it == "/c/x.npy" || it == "--latent-out" }
        assertTrue(SdDecodeRetry.shouldCheckpoint(base, true))
        assertFalse(SdDecodeRetry.shouldCheckpoint(base, false))
        assertFalse(SdDecodeRetry.shouldCheckpoint(listOf("--backend", "cpu"), true))
        assertFalse(SdDecodeRetry.shouldCheckpoint(listOf("--backend", "te=cpu,diffusion=htp0,vae=cpu"), true))
        assertFalse(SdDecodeRetry.shouldCheckpoint(listOf("-M", "vid_gen"), true))
        assertTrue(SdDecodeRetry.shouldCheckpoint(listOf("--backend", "vulkan0"), true))
    }

    @Test
    fun retryDecisionTable() {
        val file = latent()
        val ok = listOf("[I] latent checkpoint written: x")
        assertTrue(SdDecodeRetry.shouldRetry(1, false, true, file, ok))
        assertFalse(SdDecodeRetry.shouldRetry(0, false, true, file, ok))
        assertFalse(SdDecodeRetry.shouldRetry(1, true, true, file, ok))
        assertFalse(SdDecodeRetry.shouldRetry(1, false, false, file, ok))
        assertFalse(SdDecodeRetry.shouldRetry(1, false, true, latent(""), ok))
        assertFalse(SdDecodeRetry.shouldRetry(1, false, true, File("/nonexistent/none.npy"), ok))
        assertFalse(SdDecodeRetry.shouldRetry(1, false, true, null, ok))
        assertFalse(SdDecodeRetry.shouldRetry(1, false, true, file, ok + "error: --latent-out unsupported for this entry"))
    }

    @Test
    fun rewriteSwapsFlagsBackendAndDropsAcceleratorBudget() {
        val out = SdDecodeRetry.rewriteForCpuDecode(argv, "/c/x.npy")
        assertFalse("--latent-out" in out)
        assertEquals(listOf("--decode-latent", "/c/x.npy"), out.takeLast(2))
        assertEquals("te=cpu,diffusion=htp0,vae=cpu", out[out.indexOf("--backend") + 1])
        assertFalse(out.contains("htp0=3.0"))
        assertTrue(out.contains("cpu=2"))
        assertEquals(listOf("sd-cli", "-M", "vid_gen"), out.take(3))
        assertTrue(out.containsAll(listOf("-o", "out.avi")))
    }

    @Test
    fun plainBackendExpandsAndVaeFirstEntryReplaced() {
        assertEquals("te=vulkan0,diffusion=vulkan0,vae=cpu", SdDecodeRetry.cpuVaeBackend("vulkan0"))
        assertEquals("cpu", SdDecodeRetry.cpuVaeBackend("cpu"))
        assertEquals("te=cpu,diffusion=opencl0,vae=cpu", SdDecodeRetry.cpuVaeBackend("vae=opencl0,te=cpu,diffusion=opencl0"))
    }

    @Test
    fun vaeDeviceParsing() {
        assertEquals("htp0", SdDecodeRetry.vaeDevice(argv))
        assertNull(SdDecodeRetry.vaeDevice(listOf("-M", "x")))
        assertNull(SdDecodeRetry.vaeDevice(listOf("--backend", "te=cpu,diffusion=htp0")))
    }

    @Test
    fun tileLinesAndEta() {
        val tracker = SdDecodeTileTracker()
        assertNull(tracker.update("[I] sampling 3/4", 0))
        assertFalse(tracker.started)
        val first = tracker.update("[I] vae decode tile 1/5", 1_000)!!
        assertEquals(1, first.done); assertEquals(5, first.total); assertNull(first.etaSeconds)
        assertTrue(tracker.started)
        val third = tracker.update("[I] vae decode tile 3/5", 5_000)!!
        assertEquals(4.0, third.etaSeconds!!, 1e-9) // 2 intervals in 4 s -> 2 s each, 2 tiles left
        assertEquals(0.0, tracker.update("[I] vae decode tile 5/5", 9_000)!!.etaSeconds!!, 1e-9)
        assertEquals(1, SdDecodeTileTracker().update("vae decode tile 1/1", 0)!!.total)
        assertEquals(60.0, SdDecodeTileTracker.decodeEtaSeconds(2, 5, 20_000)!!, 1e-9)
    }

    @Test
    fun checkpointLineDetected() {
        assertTrue(SdDecodeRetry.isCheckpointLine("[I] latent checkpoint written: /data/x.npy"))
        assertFalse(SdDecodeRetry.isCheckpointLine("[I] vae decode tile 1/1"))
    }
}
