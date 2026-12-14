package com.example.llamadroid.service

import com.example.llamadroid.data.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SdEngineFallbackTest {
    private val hexagon = SettingsRepository.NATIVE_BINARY_SD_HEXAGON

    @Test
    fun `accelerator selected on non snapdragon reports not snapdragon`() {
        assertEquals(SdCpuFallbackReason.NOT_SNAPDRAGON, sdCpuFallbackReason(hexagon, false, false))
    }

    @Test
    fun `accelerator selected with module missing reports module missing`() {
        assertEquals(SdCpuFallbackReason.MODULE_MISSING, sdCpuFallbackReason(hexagon, true, false))
    }

    @Test
    fun `no message when accelerator resolved or cpu selected`() {
        assertNull(sdCpuFallbackReason(hexagon, true, true))
        assertNull(sdCpuFallbackReason(SettingsRepository.NATIVE_BINARY_AUTO, true, false))
    }

    private fun report(category: SdFailureCategory, exit: Int) =
        SdFailureReport(category, exit, exit.takeIf { it in 129..255 }?.minus(128), null, "x")

    @Test
    fun `native crashes retry on cpu`() {
        assertTrue(sdFailureOffersCpuRetry(report(SdFailureCategory.UNKNOWN_NATIVE_FAILURE, 139)))
        assertTrue(sdFailureOffersCpuRetry(report(SdFailureCategory.NATIVE_ABORT, 134)))
        assertTrue(sdFailureOffersCpuRetry(report(SdFailureCategory.ACCELERATOR_FAILURE, 1)))
    }

    @Test
    fun `config model oom and kill failures do not retry`() {
        assertFalse(sdFailureOffersCpuRetry(report(SdFailureCategory.UNKNOWN_NATIVE_FAILURE, 1)))
        assertFalse(sdFailureOffersCpuRetry(report(SdFailureCategory.OUT_OF_MEMORY, 139)))
        assertFalse(sdFailureOffersCpuRetry(report(SdFailureCategory.PROCESS_KILLED, 137)))
        assertFalse(sdFailureOffersCpuRetry(report(SdFailureCategory.UNSUPPORTED_BINARY_FLAG, 1)))
        assertFalse(sdFailureOffersCpuRetry(report(SdFailureCategory.MISSING_VAE, 1)))
    }
}
