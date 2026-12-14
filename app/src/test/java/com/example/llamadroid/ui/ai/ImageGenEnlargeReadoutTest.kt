package com.example.llamadroid.ui.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImageGenEnlargeReadoutTest {
    @Test
    fun `256 source reads 512 at 2x and 1024 at 4x`() {
        assertEquals(512 to 512, sdEnlargeOutputSize(256 to 256, 2, 1))
        assertEquals(1024 to 1024, sdEnlargeOutputSize(256 to 256, 4, 1))
    }

    @Test
    fun `unreadable file has no decoded bounds`() {
        assertNull(sdDecodeImageBounds(null))
        assertNull(sdDecodeImageBounds(""))
    }

    @Test
    fun `factor is parsed from x4 and 4x filename tokens`() {
        assertEquals(4, sdUpscaleFactorFromFilename("RealESRGAN-x4plus_anime-6B-F16.gguf"))
        assertEquals(4, sdUpscaleFactorFromFilename("4x-UltraSharp.gguf"))
        assertEquals(2, sdUpscaleFactorFromFilename("realesr-animevideov3-x2.gguf"))
        assertNull(sdUpscaleFactorFromFilename("model-x264.gguf"))
    }
}
