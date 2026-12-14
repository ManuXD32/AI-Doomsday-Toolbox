package com.example.llamadroid.ui.ai

import com.example.llamadroid.service.toJsonString
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** MQ-E4-001: the extracted form holder must restore and capture the same draft the screen used to. */
@RunWith(RobolectricTestRunner::class)
class VideoGenFormStateTest {
    private fun representativeDraft(): JSONObject = JSONObject()
        .put("mode", 1).put("model", "/models/wan.gguf").put("prompt", "a fox").put("negativePrompt", "blurry")
        .put("useVae", true).put("vae", "/models/vae.safetensors").put("useT5", true).put("t5", "/models/t5.gguf")
        .put("input", "/files/in.png").put("frames", "12").put("fps", "8").put("width", "512").put("height", "768")
        .put("steps", "20").put("cfg", "5.5").put("threads", "4").put("sampler", "HEUN").put("scheduler", "karras")
        .put("flowShiftEnabled", true).put("flowShift", "3.0").put("vaeTileSize", "32x32").put("vaeTiling", false)
        .put("diffusionFa", false).put("mmap", false).put("cacheMode", "easycache").put("cacheOption", "threshold=0.2")
        .put("scmMask", "1,0").put("scmPolicy", "static").put("diffConv", true).put("vaeConv", true).put("flags", "--foo")
        .put("tePlacement", "cpu").put("diffusionPlacement", "vulkan0").put("vaePlacement", "cpu")
        .put("reuseSdParamsBackendMode", "auto").put("reuseSdParamsBackendSpec", "te=cpu")

    @Test
    fun restoreThenCaptureKeepsScalarKeysAndValues() {
        val draft = representativeDraft()
        val captured = VideoGenFormState(draft, acceleratorPlacement = null).captureDraft()
        for (key in draft.keys()) {
            assertTrue("missing key $key", captured.has(key))
            assertEquals("value of $key", draft.get(key).toString(), captured.get(key).toString())
        }
    }

    @Test
    fun captureIsStableAcrossRestoreRoundTrip() {
        val first = VideoGenFormState(representativeDraft(), null).captureDraft()
        val second = VideoGenFormState(JSONObject(first.toString()), null).captureDraft()
        assertEquals(first.toString(), second.toString())
    }

    @Test
    fun freshInstallHasNoReuseOverridesAndUsesDefaults() {
        val form = VideoGenFormState(null, acceleratorPlacement = "opencl")
        assertNull(form.reuseBackendOverrides)
        assertEquals("8", form.videoFramesText)
        assertEquals("opencl", form.diffusionPlacement)
        assertFalse(form.captureDraft().has("reuseSdParamsBackendMode"))
    }

    private val wanDefaults = VideoScalarDefaults(
        frames = 9, fps = 8, width = 256, height = 160, steps = 12, cfgScaleText = "6", flowShiftText = "3",
        threads = -1, mmap = true, diffusionFa = true, useVae = true,
        sampler = com.example.llamadroid.service.SamplingMethod.EULER, scheduler = null
    )

    @Test
    fun cardWithoutDefaultsRestoresUsersScalarsEvenAfterDraftRoundTrip() {
        val form = VideoGenFormState(representativeDraft(), null)
        form.applyVideoScalarDefaults(wanDefaults)
        assertEquals("9", form.videoFramesText)
        assertEquals("-1", form.threadsText)
        // A second preset card must not overwrite the original snapshot.
        form.applyVideoScalarDefaults(wanDefaults.copy(frames = 5))
        val reopened = VideoGenFormState(JSONObject(form.captureDraft().toString()), null)
        reopened.applyVideoScalarDefaults(null)
        assertEquals("12", reopened.videoFramesText)
        assertEquals("8", reopened.fpsText)
        assertEquals("512", reopened.widthText)
        assertEquals("4", reopened.threadsText)
        assertEquals("5.5", reopened.cfgScaleText)
        assertEquals(com.example.llamadroid.service.SamplingMethod.HEUN, reopened.selectedSampler)
        assertFalse(reopened.mmap)
        assertFalse(reopened.captureDraft().has("scalarSnapshot"))
    }

    @Test
    fun restoredDraftDropsLingBotFormatOfAWanFamily() {
        val stale = com.example.llamadroid.service.VideoRuntimeOptions(
            videoFamily = com.example.llamadroid.sd.SdVideoFamily.WAN,
            workflow = com.example.llamadroid.sd.SdVideoWorkflow.TEXT_TO_VIDEO,
            promptFormat = com.example.llamadroid.sd.SdVideoPromptFormat.LINGBOT_CAPTION_JSON,
            lingBotPromptJson = "{}"
        )
        val draft = representativeDraft().put("videoAdvancedJson", stale.toJsonString())
        val form = VideoGenFormState(draft, null)
        assertEquals(com.example.llamadroid.sd.SdVideoPromptFormat.PLAIN, form.videoRuntimeOptions.promptFormat)
        assertNull(form.videoRuntimeOptions.lingBotPromptJson)
    }

    @Test
    fun oldDraftWithStoredCpuVaeFollowsAccelerator() {
        val form = VideoGenFormState(JSONObject().put("vaePlacement", "cpu"), "htp0")
        assertEquals("htp0", form.vaePlacement)
        assertFalse(form.vaePlacementExplicit)
    }

    @Test
    fun explicitCpuVaeSurvivesRoundTrip() {
        val draft = JSONObject().put("vaePlacement", "cpu").put("vaePlacementExplicit", true)
        val form = VideoGenFormState(draft, "vulkan0")
        assertEquals("cpu", form.vaePlacement)
        val again = VideoGenFormState(JSONObject(form.captureDraft().toString()), "vulkan0")
        assertEquals("cpu", again.vaePlacement)
        assertTrue(again.vaePlacementExplicit)
    }
}
