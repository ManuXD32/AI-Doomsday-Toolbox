package com.example.llamadroid.ui.ai

import com.example.llamadroid.service.SDConfig
import com.example.llamadroid.service.SDMode
import com.example.llamadroid.service.SdCacheScmPolicy
import com.example.llamadroid.service.SdScheduler
import com.example.llamadroid.service.buildSdCommandArgs
import com.example.llamadroid.service.sdEffectiveScheduler
import com.example.llamadroid.ui.navigation.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageGenR33cTest {
    private fun config(steps: Int = 20, scheduler: SdScheduler? = null, overlap: Float = 0.5f, policy: SdCacheScmPolicy? = null) =
        SDConfig(
            mode = SDMode.TXT2IMG,
            modelPath = "/models/sd15.safetensors",
            modelFamily = "checkpoint",
            modelVariant = "sd1",
            prompt = "a clear lake",
            outputPath = "/tmp/out.png",
            steps = steps,
            scheduler = scheduler,
            vaeTiling = true,
            vaeTileOverlap = overlap,
            scmPolicy = policy
        )

    @Test
    fun `effective scheduler drops multi-step schedulers for a single step`() {
        assertNull(sdEffectiveScheduler(1, SdScheduler.KARRAS))
        assertNull(sdEffectiveScheduler(1, SdScheduler.EXPONENTIAL))
        assertNull(sdEffectiveScheduler(1, SdScheduler.GITS))
        assertEquals(SdScheduler.KARRAS, sdEffectiveScheduler(2, SdScheduler.KARRAS))
        assertEquals(SdScheduler.SIMPLE, sdEffectiveScheduler(1, SdScheduler.SIMPLE))
        assertNull(sdEffectiveScheduler(1, null))
    }

    @Test
    fun `single step argv omits scheduler flag for karras`() {
        assertFalse(buildSdCommandArgs(config(steps = 1, scheduler = SdScheduler.KARRAS)).contains("--scheduler"))
        assertTrue(buildSdCommandArgs(config(steps = 4, scheduler = SdScheduler.KARRAS)).contains("--scheduler"))
    }

    @Test
    fun `tile overlap is clamped below one in argv`() {
        val args = buildSdCommandArgs(config(overlap = 1f))
        assertEquals("0.9", args[args.indexOf("--vae-tile-overlap") + 1])
    }

    @Test
    fun `scm policy is never emitted`() {
        assertFalse(buildSdCommandArgs(config(policy = SdCacheScmPolicy.STATIC)).contains("--scm-policy"))
    }

    @Test
    fun `enlarge output is original times final factor`() {
        assertEquals(1000 to 600, sdEnlargeOutputSize(500 to 300, 2, 1))
        assertEquals(2000 to 1200, sdEnlargeOutputSize(500 to 300, 2, 2))
        assertEquals(8, sdEnlargeFinalFactor(2, 3))
        assertNull(sdEnlargeOutputSize(null, 4, 1))
    }

    @Test
    fun `upscale factor is read from the filename`() {
        assertEquals(4, sdUpscaleFactorFromFilename("RealESRGAN_x4plus.pth"))
        assertEquals(2, sdUpscaleFactorFromFilename("2x-AnimeSharp.pth"))
        assertNull(sdUpscaleFactorFromFilename("RealESRGAN_x3.pth"))
        assertNull(sdUpscaleFactorFromFilename("model.pth"))
    }

    @Test
    fun `sd models route keeps the plain route and carries the type`() {
        assertEquals("sd_models", Screen.SDModels.createRoute())
        assertEquals("sd_models?type=ADETAILER", Screen.SDModels.createRoute("ADETAILER"))
        assertThrows(IllegalArgumentException::class.java) { Screen.SDModels.createRoute("a/b") }
        assertEquals(SDModelSelectionType.ADETAILER, sdModelSelectionTypeOrNull("adetailer"))
        assertNull(sdModelSelectionTypeOrNull("nope"))
        assertEquals("DETECTORS", sdModelsDiscoverFolderIdFor(SDModelSelectionType.ADETAILER))
        assertNull(sdModelsDiscoverFolderIdFor(SDModelSelectionType.LORA))
    }

    @Test
    fun `adetailer prompt readiness points at step four`() {
        assertEquals(
            com.example.llamadroid.R.string.imagegen_readiness_prompt_adetailer,
            imageGenReadinessMessageRes(ImageGenReadinessIssue.PROMPT, adetailer = true)
        )
        assertEquals(
            com.example.llamadroid.R.string.imagegen_readiness_prompt,
            imageGenReadinessMessageRes(ImageGenReadinessIssue.PROMPT, adetailer = false)
        )
    }
}
