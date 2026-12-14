package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpscaleFrameValidatorTest {
    private val black = IntArray(16) { 0xFF000000.toInt() }
    private val varied = IntArray(16) { i -> (0xFF shl 24) or (i * 16 shl 16) or (i * 10 shl 8) or 40 }

    @Test fun blackFrameIsUniform() = assertTrue(UpscaleFrameValidator.isUniform(black))
    @Test fun variedFrameIsNotUniform() = assertFalse(UpscaleFrameValidator.isUniform(varied))
    @Test fun sampleIndicesDedupe() {
        assertEquals(listOf(0), UpscaleFrameValidator.sampleIndices(1))
        assertEquals(listOf(0, 1), UpscaleFrameValidator.sampleIndices(2))
        assertEquals(listOf(0, 16, 32), UpscaleFrameValidator.sampleIndices(33))
        assertTrue(UpscaleFrameValidator.sampleIndices(0).isEmpty())
    }
    @Test fun judgeFlagsEachFailure() {
        fun j(count: Int = 33, w: Int = 3328, h: Int = 1920, px: IntArray = varied) =
            UpscaleFrameValidator.judge(33, count, "f.jpg", 3328, 1920, w, h, px)
        assertEquals(UpscaleFrameValidator.Verdict.Ok, j())
        assertTrue(j(count = 30) is UpscaleFrameValidator.Verdict.CountMismatch)
        assertTrue(j(w = 1664, h = 960) is UpscaleFrameValidator.Verdict.SizeMismatch)
        assertTrue(j(w = 0, h = 0) is UpscaleFrameValidator.Verdict.Unreadable)
        assertTrue(j(px = black) is UpscaleFrameValidator.Verdict.Blank)
    }
    @Test fun gpuFaultLines() {
        assertTrue(UpscaleFrameValidator.isGpuFaultLine("vkQueueSubmit failed -4"))
        assertTrue(UpscaleFrameValidator.isGpuFaultLine("kgsl: GPU fault detected"))
        assertFalse(UpscaleFrameValidator.isGpuFaultLine("0.00%"))
    }
    @Test fun etaMath() {
        assertNull(UpscaleProgressFormat.etaMillis(10_000, 0, 33))
        assertNull(UpscaleProgressFormat.etaMillis(10_000, 33, 33))
        assertEquals(20_000L, UpscaleProgressFormat.etaMillis(10_000, 1, 3))
        assertEquals("1m 5s", UpscaleProgressFormat.formatEta(65_000))
        assertEquals(42, UpscaleProgressFormat.percent(14, 33))
    }
}
