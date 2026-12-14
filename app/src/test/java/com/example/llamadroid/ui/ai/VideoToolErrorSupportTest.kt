package com.example.llamadroid.ui.ai

import com.example.llamadroid.R
import com.example.llamadroid.sd.SdVideoWorkflow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoToolErrorSupportTest {
    @Test
    fun firstVisibleErrorPrefersFirstNonBlank() {
        assertEquals("a", firstVisibleError(null, "", "a", "b"))
        assertEquals("svc", firstVisibleError(null, "svc"))
        assertNull(firstVisibleError(null, " ", null))
    }

    @Test
    fun startLabelUsesFirstLastWording() {
        assertEquals(R.string.video_gen_generate_first_last, videoGenStartLabelRes(1, SdVideoWorkflow.FIRST_LAST_FRAME))
        assertEquals(R.string.video_gen_generate_txt2vid, videoGenStartLabelRes(0, null))
        assertEquals(R.string.video_gen_generate_img2vid, videoGenStartLabelRes(1, SdVideoWorkflow.IMAGE_TO_VIDEO))
    }

    @Test
    fun modelRequiredHintHiddenWhenRealErrorShown() {
        org.junit.Assert.assertTrue(showModelRequiredHint(false, null))
        org.junit.Assert.assertFalse(showModelRequiredHint(false, "RIFE exit 139"))
        org.junit.Assert.assertFalse(showModelRequiredHint(true, null))
    }
}
