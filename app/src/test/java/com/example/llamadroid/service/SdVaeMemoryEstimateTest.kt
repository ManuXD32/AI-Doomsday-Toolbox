package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SdVaeMemoryEstimateTest {
    @Test
    fun estimateMatchesMeasuredPoint() {
        val mib = SdVaeMemoryEstimate.untiledWanDecodeMib(9, 320, 192)
        assertTrue("got $mib", mib in 3909L..4320L)
    }

    @Test
    fun shouldAutoTileTruthTable() {
        fun t(on: Boolean = false, cpu: Boolean = true, wan: Boolean = true, est: Long = 4000, avail: Long? = 5000) =
            SdVaeMemoryEstimate.shouldAutoTile(on, cpu, wan, est, avail)
        assertTrue(t())
        assertFalse(t(on = true))
        assertFalse(t(cpu = false))
        assertFalse(t(wan = false))
        assertFalse(t(avail = null))
        assertFalse(t(est = 3000, avail = 5000))
        assertFalse(t(est = 3000, avail = 5000))
    }

    @Test
    fun withTilingAppendsOnce() {
        val once = SdVaeMemoryEstimate.withTiling(listOf("sd", "-W", "320"))
        assertEquals(1, once.count { it == "--vae-tiling" })
        assertEquals(once, SdVaeMemoryEstimate.withTiling(once))
    }
}
