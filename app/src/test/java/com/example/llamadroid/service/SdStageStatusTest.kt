package com.example.llamadroid.service

import com.example.llamadroid.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class SdStageStatusTest {
    @Test
    fun `stage phases map to stage text and diffusion shows percentage`() {
        assertEquals(R.string.gen_status_loading_model, sdStageStatusResId(SdProgressPhase.LOADING_MODEL, video = true))
        assertEquals(R.string.gen_status_conditioning, sdStageStatusResId(SdProgressPhase.CONDITIONING, video = true))
        assertEquals(R.string.video_gen_status_decoding, sdStageStatusResId(SdProgressPhase.VAE_DECODING, video = true))
        assertEquals(R.string.gen_status_vae_decoding, sdStageStatusResId(SdProgressPhase.VAE_DECODING, video = false))
        assertNull(sdStageStatusResId(SdProgressPhase.DIFFUSION, video = true))
    }

    @Test
    fun `late final bar does not wipe decoding stage`() {
        val tracker = SdProgressTracker(totalStepsHint = 4, startedAtMs = 0L)
        tracker.update("|####| 4/4 - 1.00s/it", 1_000L)
        val decoding = tracker.update("decoding 1 latents", 2_000L)
        assertEquals(SdProgressPhase.VAE_DECODING, decoding?.phase)
        assertNull(tracker.update("|####| 4/4 - 1.00s/it", 2_100L))
    }

    @Test
    fun `engine label and reason are short`() {
        assertEquals("OpenCL", sdAcceleratorEngineLabel(File("libsd_snapdragon_opencl.so")))
        assertEquals("Vulkan", sdAcceleratorEngineLabel(File("libsd_vulkan.so")))
        assertEquals("boom", sdShortFailureReason(RuntimeException("boom\nstack")))
        assertEquals(80, sdShortFailureReason(RuntimeException("x".repeat(500))).length)
    }
}
