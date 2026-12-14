package com.example.llamadroid.sd

import com.example.llamadroid.service.VideoRuntimeOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoDecoderDefaultsTest {
    private val withVae = SdVideoComponentPaths(vaePath = "/m/vae.safetensors", taePath = "/m/tae.safetensors")
    private val noVae = SdVideoComponentPaths(taePath = "/m/tae.safetensors")

    @Test
    fun staleTaeIsDroppedForWanAndLingBotWithVae() {
        assertFalse(VideoDecoderDefaults.resolveUseTae(SdVideoFamily.LINGBOT_VIDEO, withVae, true, false))
        assertFalse(VideoDecoderDefaults.resolveUseTae(SdVideoFamily.WAN, withVae, true, false))
    }

    @Test
    fun explicitTaeChoiceIsKept() {
        assertTrue(VideoDecoderDefaults.resolveUseTae(SdVideoFamily.LINGBOT_VIDEO, withVae, true, true))
    }

    @Test
    fun withoutVaeOrOtherFamiliesRequestedValueStands() {
        assertTrue(VideoDecoderDefaults.resolveUseTae(SdVideoFamily.WAN, noVae, true, false))
        assertTrue(VideoDecoderDefaults.resolveUseTae(SdVideoFamily.LTX_VIDEO, withVae, true, false))
        assertFalse(VideoDecoderDefaults.resolveUseTae(SdVideoFamily.WAN, withVae, false, true))
    }

    @Test
    fun explicitToggleNeedsSameComponents() {
        assertTrue(VideoDecoderDefaults.isExplicitTaeToggle(false, true, withVae, withVae))
        assertFalse(VideoDecoderDefaults.isExplicitTaeToggle(false, true, noVae, withVae))
        assertFalse(VideoDecoderDefaults.isExplicitTaeToggle(true, true, withVae, withVae))
    }

    @Test
    fun selectingWanModelResetsStaleTae() {
        val stale = VideoRuntimeOptions(useTae = true)
        val selection = VideoModelSelection(
            mainPath = "/m/wan.gguf", family = SdVideoFamily.WAN, variant = null,
            components = withVae, missingRoles = emptyList(), bundleId = null
        )
        assertEquals(false, stale.withSelection(selection).useTae)
    }
}
