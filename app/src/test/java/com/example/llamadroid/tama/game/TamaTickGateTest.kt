package com.example.llamadroid.tama.game

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TamaTickGateTest {
    @Test
    fun ticksOnlyInForegroundUnlessBackgroundAllowed() {
        assertTrue(TamaTickGate.shouldTick(appForeground = true, tickInBackground = false))
        assertFalse(TamaTickGate.shouldTick(appForeground = false, tickInBackground = false))
        assertTrue(TamaTickGate.shouldTick(appForeground = false, tickInBackground = true))
    }
}
