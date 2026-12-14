package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NpuSessionFailureMessageTest {
    @Test
    fun matchesHtpOpenFailure() {
        val r = "ggml-hex: HTP1 failed to open session : uri ...&_session=1 error 0x200"
        assertEquals(2, NpuSessionFailureMessage.sessionNumber(r))
    }

    @Test
    fun matchesReserveFailure() {
        assertEquals(3, NpuSessionFailureMessage.sessionNumber("ggml-hex: HTP2 failed to reserve new session"))
    }

    @Test
    fun htpZeroIsNotAMatch() {
        assertNull(NpuSessionFailureMessage.sessionNumber("ggml-hex: HTP0 failed to open session"))
    }

    @Test
    fun genericNeedsMultipleSessions() {
        val r = "failed to open session (new-sess)"
        assertFalse(NpuSessionFailureMessage.isSessionFailure(r, 1))
        assertEquals(2, NpuSessionFailureMessage.sessionNumber(r, 2))
    }

    @Test
    fun unrelatedAndBlankReasons() {
        assertNull(NpuSessionFailureMessage.sessionNumber("out of memory"))
        assertNull(NpuSessionFailureMessage.sessionNumber(null))
    }

    @Test
    fun draftDetectionUsesDraftFileOrMtp() {
        val base = LlamaConfig(modelPath = "/m.gguf")
        assertFalse(NpuSessionFailureMessage.hasDraft(base))
        assertTrue(NpuSessionFailureMessage.hasDraft(base.copy(draftModelPath = "/d.gguf")))
        assertTrue(NpuSessionFailureMessage.hasDraft(base.copy(speculativeMode = LlamaSpeculativeMode.DRAFT_MTP)))
    }
}
