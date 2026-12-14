package com.example.llamadroid.harness

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HarnessToolsModeTest {
    private val roster = listOf("standard", HARNESS_COMPACT_PRESET_ID)

    @Test
    fun autoPicksCompactOnlyUpToTheLimit() {
        assertEquals(HARNESS_COMPACT_PRESET_ID, resolveHarnessAgentPreset(HarnessToolsMode.AUTO, 32_768L, roster))
        assertEquals(HARNESS_COMPACT_PRESET_ID, resolveHarnessAgentPreset(HarnessToolsMode.AUTO, 4_096L, roster))
        assertNull(resolveHarnessAgentPreset(HarnessToolsMode.AUTO, 32_769L, roster))
        assertNull(resolveHarnessAgentPreset(HarnessToolsMode.AUTO, null, roster))
    }

    @Test
    fun compactAndFullIgnoreTheWindow() {
        assertEquals(HARNESS_COMPACT_PRESET_ID, resolveHarnessAgentPreset(HarnessToolsMode.COMPACT, 1_000_000L, roster))
        assertNull(resolveHarnessAgentPreset(HarnessToolsMode.FULL, 2_048L, roster))
        assertFalse(harnessCompactWanted(HarnessToolsMode.FULL, 2_048L))
        assertTrue(harnessCompactWanted(HarnessToolsMode.COMPACT, null))
    }

    @Test
    fun missingPresetFallsBackToNone() {
        assertNull(resolveHarnessAgentPreset(HarnessToolsMode.COMPACT, 4_096L, listOf("standard")))
        assertNull(resolveHarnessAgentPreset(HarnessToolsMode.AUTO, 4_096L, null))
    }

    @Test
    fun storageValuesRoundTripAndDefaultToAuto() {
        HarnessToolsMode.entries.forEach { assertEquals(it, HarnessToolsMode.fromStorage(it.storageValue)) }
        assertEquals(HarnessToolsMode.AUTO, HarnessToolsMode.fromStorage(null))
        assertEquals(HarnessToolsMode.AUTO, HarnessToolsMode.fromStorage("bogus"))
    }
}
