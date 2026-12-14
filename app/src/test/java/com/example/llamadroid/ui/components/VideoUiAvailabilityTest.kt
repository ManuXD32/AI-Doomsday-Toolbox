package com.example.llamadroid.ui.components

import com.example.llamadroid.sd.SdLoraSpec
import com.example.llamadroid.sd.SdVideoComponentPaths
import com.example.llamadroid.sd.SdVideoFamily
import com.example.llamadroid.sd.SdVideoFamilyProfiles
import com.example.llamadroid.sd.SdVideoHiresConfig
import com.example.llamadroid.sd.SdVideoInputs
import com.example.llamadroid.sd.SdVideoPromptFormat
import com.example.llamadroid.sd.SdVideoWorkflow
import com.example.llamadroid.sd.validateSdLoras
import com.example.llamadroid.service.SdBinaryCapabilities
import com.example.llamadroid.service.VideoRuntimeOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoUiAvailabilityTest {
    @Test
    fun `workflow readiness names all required Wan video to video inputs`() {
        val components = SdVideoComponentPaths(
            diffusionModelPath = "/models/wan.safetensors",
            t5xxlPath = "/models/t5xxl.gguf",
            vaePath = "/models/wan.vae.safetensors"
        )
        val withoutControlVideo = VideoRuntimeOptions(
            videoFamily = SdVideoFamily.WAN,
            workflow = SdVideoWorkflow.VIDEO_TO_VIDEO,
            videoComponents = components,
            videoInputs = SdVideoInputs(initImagePath = "/inputs/start.png")
        )

        val missing = videoGenerationReadiness(withoutControlVideo)

        assertFalse(missing.isSatisfied)
        assertEquals(listOf(com.example.llamadroid.sd.SdVideoInputRole.CONTROL_VIDEO), missing.missingInputs)
        assertTrue(
            videoGenerationReadiness(
                withoutControlVideo.copy(
                    videoInputs = withoutControlVideo.videoInputs.copy(controlVideoPath = "/inputs/control")
                )
            ).isSatisfied
        )
    }

    @Test
    fun `disabled malformed LoRA drafts do not enter launch validation`() {
        val disabledMalformed = SdLoraSpec(path = "", enabled = false)
        val enabled = SdLoraSpec(path = "/models/adapter.safetensors", enabled = true)

        val activeDrafts = videoLorasForValidation(listOf(disabledMalformed), listOf(enabled))
        assertEquals(listOf(enabled), activeDrafts)
        assertEquals(listOf(enabled), validateSdLoras(activeDrafts))
    }

    @Test
    fun `unavailable profile selections are cleared only by explicit reset`() {
        val original = VideoRuntimeOptions(
            videoFamily = SdVideoFamily.HUNYUAN_VIDEO,
            workflow = SdVideoWorkflow.TEXT_TO_VIDEO,
            useTae = true,
            highNoiseSteps = 8,
            highNoiseCfgScale = 2.5f,
            audioCodec = com.example.llamadroid.sd.SdVideoAudioCodec.AAC,
            promptFormat = SdVideoPromptFormat.LINGBOT_CAPTION_JSON,
            hires = SdVideoHiresConfig(enabled = true, scale = 2f)
        )
        val availability = videoUiAvailability(
            profile = SdVideoFamilyProfiles.HUNYUAN_VIDEO,
            binaryCapabilities = SdBinaryCapabilities.ALLOW_ALL
        )

        assertTrue(original.hasUnavailableAdvancedSelections(availability))
        val cleared = original.clearUnavailableAdvancedSelections(availability)

        assertNotEquals(original, cleared)
        assertTrue(original.hires.enabled)
        assertTrue(cleared.hires.enabled.not())
        assertEquals(null, cleared.highNoiseSteps)
        assertEquals(null, cleared.highNoiseCfgScale)
        assertEquals(null, cleared.audioCodec)
        // HunyuanVideo accepts a 32-channel TAE since 0.999998, so the TAE choice is kept.
        assertEquals(true, cleared.useTae)
        assertEquals(SdVideoPromptFormat.PLAIN, cleared.promptFormat)
    }

    @Test
    fun `family without high-noise pass hides the group and reports no engine blocks`() {
        val availability = videoUiAvailability(
            profile = SdVideoFamilyProfiles.LINGBOT_VIDEO,
            binaryCapabilities = SdBinaryCapabilities.ALLOW_ALL
        )
        val defaults = VideoRuntimeOptions()

        assertFalse(availability.highNoiseFamilySupported)
        assertTrue(availability.binaryBlockedControls.isEmpty())
        // High-noise pass controls (8), skip-layer guidance (4) and the reference-index options (3), which no DGL video program uses.
        assertTrue(availability.familyBlockedControls.all { it.requiresHighNoiseProfile || it.requiresSlgFamily || it.dglUnsupported })
        assertEquals(15, availability.familyBlockedControls.size)
        assertTrue(availability.familyBlockedControls.none { defaults.hasSavedValue(it) })
    }

    @Test
    fun `saved high-noise value is reported as family blocked`() {
        val availability = videoUiAvailability(
            profile = SdVideoFamilyProfiles.LINGBOT_VIDEO,
            binaryCapabilities = SdBinaryCapabilities.ALLOW_ALL
        )
        val options = VideoRuntimeOptions(highNoiseGuidance = 3f)

        assertTrue(availability.familyBlockedControls.any { options.hasSavedValue(it) })
        assertTrue(availability.binaryBlockedControls.none { options.hasSavedValue(it) })
    }

    @Test
    fun `controls whose native flag was removed follow the dgl mode`() {
        val withDgl = videoUiAvailability(
            profile = SdVideoFamilyProfiles.WAN,
            binaryCapabilities = SdBinaryCapabilities(
                supportedFlags = setOf("--high-noise-steps", "--vae-tiling", "--hires"),
                supportedModes = setOf("vid_gen", "dgl")
            )
        )
        assertTrue(VideoAdditionalControl.SLG_SCALE !in withDgl.unavailableControls)
        assertTrue(VideoAdditionalControl.HIGH_NOISE_SLG_SCALE !in withDgl.unavailableControls)
        assertTrue(withDgl.isFlagEnabled("--motion-module"))
        assertTrue(withDgl.isFlagEnabled("--ip-adapter"))
        // Removed without a DGL equivalent: still follows the flag in --help.
        assertTrue(VideoAdditionalControl.HIGH_NOISE_IMG_CFG_SCALE in withDgl.unavailableControls)

        val withoutDgl = videoUiAvailability(
            profile = SdVideoFamilyProfiles.WAN,
            binaryCapabilities = SdBinaryCapabilities(setOf("--high-noise-steps"), supportedModes = setOf("vid_gen"))
        )
        assertTrue(VideoAdditionalControl.SLG_SCALE in withoutDgl.binaryBlockedControls)
        assertFalse(withoutDgl.isFlagEnabled("--motion-module"))
    }

    @Test
    fun `skip layer guidance is blocked for families without a DGL script`() {
        val ltx = videoUiAvailability(
            profile = SdVideoFamilyProfiles.LTX_VIDEO,
            binaryCapabilities = SdBinaryCapabilities.ALLOW_ALL
        )
        assertTrue(VideoAdditionalControl.SLG_SCALE in ltx.familyBlockedControls)
        val wan = videoUiAvailability(
            profile = SdVideoFamilyProfiles.WAN,
            binaryCapabilities = SdBinaryCapabilities.ALLOW_ALL
        )
        assertTrue(VideoAdditionalControl.SLG_SCALE !in wan.familyBlockedControls)
    }

    @Test
    fun `binary missing a flag is reported as binary blocked not family blocked`() {
        val availability = videoUiAvailability(
            profile = SdVideoFamilyProfiles.WAN,
            binaryCapabilities = SdBinaryCapabilities(
                supportedFlags = setOf("--guidance"),
                supportedModes = setOf("vid_gen")
            )
        )
        val options = VideoRuntimeOptions(eta = 0.5f)

        assertTrue(availability.highNoiseFamilySupported)
        assertTrue(availability.familyBlockedControls.all { it.dglUnsupported })
        assertTrue(VideoAdditionalControl.ETA in availability.binaryBlockedControls)
        assertTrue(availability.binaryBlockedControls.any { options.hasSavedValue(it) })
        assertTrue(VideoAdditionalControl.GUIDANCE !in availability.binaryBlockedControls)
    }

    @Test
    fun `dgl gate disables hires and control while a dgl option is on and the reverse`() {
        val dgl = videoUiAvailability(
            profile = SdVideoFamilyProfiles.WAN, binaryCapabilities = SdBinaryCapabilities.ALLOW_ALL,
            options = VideoRuntimeOptions(slgScale = 2f)
        )
        assertFalse(dgl.isEnabled(VideoAdditionalControl.VACE_STRENGTH))
        assertFalse(dgl.isFlagEnabled("--control-net"))
        assertFalse(dgl.isFlagEnabled("--ref-image"))
        assertTrue(dgl.isEnabled(VideoAdditionalControl.SLG_SCALE))
        assertTrue(VideoDglGateReason.BLOCKERS_DISABLED in dgl.dglGateReasons)

        val hires = videoUiAvailability(
            profile = SdVideoFamilyProfiles.WAN, binaryCapabilities = SdBinaryCapabilities.ALLOW_ALL,
            options = VideoRuntimeOptions(hires = SdVideoHiresConfig(enabled = true))
        )
        assertFalse(hires.isEnabled(VideoAdditionalControl.SLG_SCALE))
        assertFalse(hires.isEnabled(VideoAdditionalControl.HIGH_NOISE_GUIDANCE))
        assertFalse(hires.isFlagEnabled("--motion-module"))
        assertTrue(VideoDglGateReason.TRIGGERS_DISABLED in hires.dglGateReasons)
    }

    @Test
    fun `dgl gate switches the hires toggle on a hires capable family`() {
        val ltx = SdVideoFamilyProfiles.LTX_VIDEO
        val caps = SdBinaryCapabilities.ALLOW_ALL
        assertTrue(videoUiAvailability(ltx, caps, options = VideoRuntimeOptions()).hiresEnabled)
        val withDgl = videoUiAvailability(
            ltx, caps, options = VideoRuntimeOptions(highNoiseGuidance = 1f)
        )
        assertFalse(withDgl.hiresEnabled)
        val both = videoUiAvailability(
            ltx, caps, options = VideoRuntimeOptions(highNoiseGuidance = 1f, hires = SdVideoHiresConfig(enabled = true))
        )
        assertTrue(both.hiresEnabled)
    }

    @Test
    fun `dgl gate keeps everything editable when both sides are already set and without options`() {
        val both = videoUiAvailability(
            profile = SdVideoFamilyProfiles.WAN, binaryCapabilities = SdBinaryCapabilities.ALLOW_ALL,
            options = VideoRuntimeOptions(slgScale = 2f, hires = SdVideoHiresConfig(enabled = true))
        )
        assertTrue(both.isEnabled(VideoAdditionalControl.SLG_SCALE))
        assertTrue(VideoDglGateReason.CONFLICT in both.dglGateReasons)
        val legacy = videoUiAvailability(profile = SdVideoFamilyProfiles.WAN, binaryCapabilities = SdBinaryCapabilities.ALLOW_ALL)
        assertTrue(legacy.isEnabled(VideoAdditionalControl.HIGH_NOISE_IMG_CFG_SCALE))
        assertTrue(legacy.dglGateReasons.isEmpty())
    }

    @Test
    fun `high noise image cfg is disabled when the binary routes to dgl`() {
        val dgl = videoUiAvailability(
            profile = SdVideoFamilyProfiles.WAN, binaryCapabilities = SdBinaryCapabilities.ALLOW_ALL,
            options = VideoRuntimeOptions()
        )
        assertFalse(dgl.isEnabled(VideoAdditionalControl.HIGH_NOISE_IMG_CFG_SCALE))
        assertTrue(VideoDglGateReason.HIGH_NOISE_IMG_CFG in dgl.dglGateReasons)
    }
}
