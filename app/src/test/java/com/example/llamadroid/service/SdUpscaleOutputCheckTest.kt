package com.example.llamadroid.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SdUpscaleOutputCheckTest {
    @Test
    fun logMarkersAreDetected() {
        assertTrue(SdUpscaleOutputCheck.logIndicatesFailure("x\nUnsupported image upscaler weights: foo"))
        assertTrue(SdUpscaleOutputCheck.logIndicatesFailure("sd_upscaler_create failed"))
        assertTrue(SdUpscaleOutputCheck.logIndicatesFailure("error: upscale failed"))
        assertFalse(SdUpscaleOutputCheck.logIndicatesFailure("upscale done, 4x"))
    }

    @Test
    fun sizeComparison() {
        assertTrue(SdUpscaleOutputCheck.isEnlarged(512, 512, 2048, 2048))
        assertFalse(SdUpscaleOutputCheck.isEnlarged(512, 512, 512, 512))
        assertFalse(SdUpscaleOutputCheck.isEnlarged(512, 512, 256, 1024))
        assertFalse(SdUpscaleOutputCheck.isEnlarged(0, 0, 10, 10))
    }

    @Test
    fun `same size is allowed only when pixels changed`() {
        assertTrue(SdUpscaleOutputCheck.isNotShrunk(512, 512, 512, 512))
        assertFalse(SdUpscaleOutputCheck.isNotShrunk(512, 512, 511, 512))
        assertTrue(SdUpscaleOutputCheck.isUnchanged(0.0))
        assertFalse(SdUpscaleOutputCheck.isUnchanged(3.2))
    }
}
