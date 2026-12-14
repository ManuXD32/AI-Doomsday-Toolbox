package com.example.llamadroid.ui.settings

import com.example.llamadroid.data.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeBinarySelectorSharedTest {

    @Test
    fun nullAndUnknownSavedEngineRenderAsAuto() {
        assertEquals(SettingsRepository.NATIVE_BINARY_AUTO, SettingsRepository.normalizeLlmNativeBinarySelection(null))
        assertEquals(SettingsRepository.NATIVE_BINARY_AUTO, SettingsRepository.normalizeLlmNativeBinarySelection(""))
        assertEquals(SettingsRepository.NATIVE_BINARY_AUTO, SettingsRepository.normalizeLlmNativeBinarySelection("auto"))
    }

    @Test
    fun savedEngineValuesRoundTripThroughNormalization() {
        listOf(
            SettingsRepository.NATIVE_BINARY_CPU_BASELINE,
            SettingsRepository.NATIVE_BINARY_CPU_DOTPROD,
            SettingsRepository.NATIVE_BINARY_CPU_ARMV9,
            SettingsRepository.NATIVE_BINARY_CPU_I8MM,
            SettingsRepository.NATIVE_BINARY_LLM_SNAPDRAGON_OPENCL,
            SettingsRepository.NATIVE_BINARY_LLM_HEXAGON
        ).forEach {
            assertEquals(it, SettingsRepository.normalizeLlmNativeBinarySelection(it))
        }
    }

    @Test
    fun npuAndGpuEnginesNeedTheExperimentalConfirmation() {
        assertTrue(isExperimentalNativeBinarySelection(SettingsRepository.NATIVE_BINARY_LLM_HEXAGON))
        assertTrue(isExperimentalNativeBinarySelection(SettingsRepository.NATIVE_BINARY_LLM_SNAPDRAGON_OPENCL))
        assertFalse(isExperimentalNativeBinarySelection(SettingsRepository.NATIVE_BINARY_CPU_ARMV9))
    }

    @Test
    fun cpuTierCompatibilityIsUnchanged() {
        assertTrue(cpuTierCompatible("baseline", SettingsRepository.NATIVE_BINARY_CPU_BASELINE))
        assertFalse(cpuTierCompatible("baseline", SettingsRepository.NATIVE_BINARY_CPU_DOTPROD))
        assertTrue(cpuTierCompatible("armv9", SettingsRepository.NATIVE_BINARY_CPU_DOTPROD))
        assertFalse(cpuTierCompatible("dotprod", SettingsRepository.NATIVE_BINARY_CPU_ARMV9))
        assertTrue(nativeBinarySelectionForCpuTier("armv9") == SettingsRepository.NATIVE_BINARY_CPU_ARMV9)
    }
}
