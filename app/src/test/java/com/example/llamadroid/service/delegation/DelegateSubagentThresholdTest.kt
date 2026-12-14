package com.example.llamadroid.service.delegation

import com.example.llamadroid.service.OllamaService.ChatMessage
import com.example.llamadroid.service.compaction.TokenEstimator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DelegateSubagentThresholdTest {
    private val estimator = TokenEstimator()

    /** Measured: system prompt plus all tool definitions, always sent with every request. */
    private fun fixedOverhead(): Int =
        estimator.estimateMessages(listOf(ChatMessage(role = "system", content = DelegateSubagentPrompt.systemPrompt()))) +
            estimator.estimateTools(DelegateSubagentToolDefs.all())

    @Test fun fixedPrefixAloneExceededTheOldTwoKTrigger() {
        // A 2048 window with a 512 output reserve compacted at 0.8 * 1536 = 1228 tokens, so every call compacted.
        assertTrue("prefix=${fixedOverhead()}", fixedOverhead() > 1228)
    }

    @Test fun emptyConversationDoesNotTriggerButRoomLeftAfterThePrefixDoes() {
        val fixed = fixedOverhead()
        val ctx = 32_768
        assertFalse(DelegateSubagentCompaction.shouldCompact(0, fixed, ctx, 4096))
        val room = ctx - fixed
        assertTrue(DelegateSubagentCompaction.shouldCompact(room, fixed, ctx, 4096))
    }

    @Test fun reserveNeverExceedsHalfOfTheRoom() {
        // Tiny window: reserve is capped so the trigger still fires instead of being unreachable.
        assertTrue(DelegateSubagentCompaction.shouldCompact(3000, 1000, 4096, 4096))
        assertFalse(DelegateSubagentCompaction.shouldCompact(100, 1000, 4096, 512))
    }
}
