package com.example.llamadroid.ui.settings

import com.example.llamadroid.data.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SdEnginePickerSharedTest {
    private val options = listOf(
        NativeBinaryOption(SettingsRepository.NATIVE_BINARY_AUTO, "Automatic"),
        NativeBinaryOption(SettingsRepository.NATIVE_BINARY_CPU_ARMV9, "CPU armv9"),
        NativeBinaryOption(SettingsRepository.NATIVE_BINARY_CPU_BASELINE, "CPU baseline"),
        NativeBinaryOption(SettingsRepository.NATIVE_BINARY_SD_HEXAGON, "NPU (Hexagon)", enabled = false)
    )
    private val fmt = "Automatic → %1\$s"

    @Test
    fun automaticShowsResolvedCpuTier() {
        assertEquals(
            "Automatic → CPU armv9",
            sdEngineDisplayLabel(SettingsRepository.NATIVE_BINARY_AUTO, options, "armv9", fmt)
        )
    }

    @Test
    fun automaticFallsBackToPlainLabelWhenTierOptionMissing() {
        assertEquals(
            "Automatic",
            sdEngineDisplayLabel(SettingsRepository.NATIVE_BINARY_AUTO, options, "dotprod", fmt)
        )
    }

    @Test
    fun explicitSelectionUsesItsOwnLabel() {
        assertEquals(
            "NPU (Hexagon)",
            sdEngineDisplayLabel(SettingsRepository.NATIVE_BINARY_SD_HEXAGON, options, "armv9", fmt)
        )
    }

    @Test
    fun unknownSelectionFallsBackToFirstOption() {
        assertEquals("Automatic", sdEngineDisplayLabel("zzz", options, "armv9", fmt))
    }

    @Test
    fun unavailableOptionDetection() {
        assertTrue(sdEngineHasUnavailableOption(options))
        assertFalse(sdEngineHasUnavailableOption(options.filter { it.enabled }))
    }
}
