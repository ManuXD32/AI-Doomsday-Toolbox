package com.example.llamadroid.sd.dgl

import com.example.llamadroid.sd.SdMainLayout
import com.example.llamadroid.sd.SdModelFamily
import com.example.llamadroid.sd.SdVideoComponentPaths
import com.example.llamadroid.sd.SdVideoFamily
import com.example.llamadroid.sd.SdVideoHiresConfig
import com.example.llamadroid.sd.SdVideoInputs
import com.example.llamadroid.service.VideoRuntimeOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SdDglGatesTest {
    @Test fun `feature combination needs two or more features`() {
        assertNull(sdDglFeatureCombinationBlock(emptySet()))
        assertNull(sdDglFeatureCombinationBlock(setOf(SdDglFeature.SLG)))
        assertNotNull(sdDglFeatureCombinationBlock(setOf(SdDglFeature.SLG, SdDglFeature.IP_ADAPTER)))
        assertNotNull(sdDglFeatureCombinationBlock(setOf(SdDglFeature.REF_IMAGE, SdDglFeature.PHOTOMAKER)))
    }

    @Test fun `photomaker mode gate blocks init mask and control`() {
        assertFalse(sdDglPhotoMakerModeBlocked(false, false, false))
        assertTrue(sdDglPhotoMakerModeBlocked(true, false, false))
        assertTrue(sdDglPhotoMakerModeBlocked(false, true, false))
        assertTrue(sdDglPhotoMakerModeBlocked(false, false, true))
    }

    @Test fun `photomaker inputs reject v1 and missing id inputs`() {
        assertNull(sdDglPhotoMakerInputBlock(null, null, null))
        assertEquals(SdDglPhotoMakerInputIssue.V1_MODEL, sdDglPhotoMakerInputBlock("/m/photomaker-v1.bin", "e", "d"))
        assertEquals(SdDglPhotoMakerInputIssue.MISSING_EMBEDDING, sdDglPhotoMakerInputBlock("/m/photomaker-v2.safetensors", null, "d"))
        assertEquals(SdDglPhotoMakerInputIssue.MISSING_ID_IMAGES, sdDglPhotoMakerInputBlock("/m/photomaker-v2.safetensors", "e", " "))
        assertNull(sdDglPhotoMakerInputBlock("/m/photomaker-v2.safetensors", "e", "d"))
        assertNull(sdDglPhotoMakerInputBlock("/m/photomaker.safetensors", "e", "d"))
    }

    @Test fun `reference options need a standalone layout and at most ten references`() {
        assertNull(sdDglRefImageBlock(SdMainLayout.STANDALONE_DIFFUSION, 10))
        assertNotNull(sdDglRefImageBlock(SdMainLayout.STANDALONE_DIFFUSION, 11))
        assertNotNull(sdDglRefImageBlock(SdMainLayout.FULL_MODEL, 1))
        assertNull(sdDglRefImageBlock(null, 1))
    }

    @Test fun `named sigma preset models stay blocked from every dgl feature`() {
        // A5: the Qwen turbo preset (`--sigmas qwen-image-2.1-turbo`) is only reachable on Qwen, which has no DGL feature.
        listOf(SdDglFeature.IP_ADAPTER, SdDglFeature.SLG, SdDglFeature.PHOTOMAKER, SdDglFeature.ADETAILER).forEach {
            assertNotNull(sdDglFeatureFamilyBlock(it, SdModelFamily.QWEN_IMAGE, null, SdMainLayout.STANDALONE_DIFFUSION))
        }
    }

    @Test fun `video conflict disables blockers when a dgl option is on`() {
        val conflict = videoDglConflict(VideoRuntimeOptions(slgScale = 2f))
        assertTrue(conflict.triggers)
        assertTrue(conflict.disableBlockers)
        assertFalse(conflict.disableTriggers)
        assertFalse(conflict.inConflict)
    }

    @Test fun `video conflict disables triggers when a blocker is on`() {
        val hires = videoDglConflict(VideoRuntimeOptions(hires = SdVideoHiresConfig(enabled = true)))
        assertEquals(setOf(VideoDglBlocker.HIRES), hires.blockers)
        assertTrue(hires.disableTriggers)
        val all = videoDglConflict(
            VideoRuntimeOptions(
                vaceStrength = 1f,
                videoComponents = SdVideoComponentPaths(controlNetPath = "/c"),
                videoInputs = SdVideoInputs(referenceImages = listOf("/r.png"))
            )
        )
        assertEquals(setOf(VideoDglBlocker.VACE_UNCOND, VideoDglBlocker.CONTROL, VideoDglBlocker.REFERENCE_INPUTS), all.blockers)
    }

    @Test fun `video conflict is reported when both sides are set and animatediff always triggers`() {
        val both = videoDglConflict(VideoRuntimeOptions(slgScale = 2f, hires = SdVideoHiresConfig(enabled = true)))
        assertTrue(both.inConflict)
        assertFalse(both.disableBlockers)
        assertFalse(both.disableTriggers)
        assertTrue(videoDglConflict(VideoRuntimeOptions(videoFamily = SdVideoFamily.ANIMATEDIFF)).triggers)
        assertFalse(videoDglConflict(VideoRuntimeOptions()).triggers)
    }

    @Test fun `high noise image cfg is never a trigger and named sigmas are flagged only with dgl options`() {
        val cfg = videoDglConflict(VideoRuntimeOptions(highNoiseImgCfgScale = 1f))
        assertTrue(cfg.highNoiseImgCfg)
        assertFalse(cfg.triggers)
        assertFalse(videoDglConflict(VideoRuntimeOptions(sigmas = "karras")).namedSigmas)
        assertTrue(videoDglConflict(VideoRuntimeOptions(slgScale = 2f, sigmas = "karras")).namedSigmas)
        assertFalse(videoDglConflict(VideoRuntimeOptions(slgScale = 2f, sigmas = "[1.0, 0.5]")).namedSigmas)
    }
}
