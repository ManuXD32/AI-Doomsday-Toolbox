package com.example.llamadroid.service.compaction

import com.example.llamadroid.service.OllamaService.ChatMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationTrimmerTest {
    private val estimator = TokenEstimator(1.0)

    private fun turns(n: Int, chars: Int = 400): List<ChatMessage> = buildList {
        add(ChatMessage(role = "system", content = "sys"))
        repeat(n) {
            add(ChatMessage(role = "user", content = "u".repeat(chars)))
            add(ChatMessage(role = "assistant", content = "a".repeat(chars)))
        }
    }

    @Test fun policyDefaultsToCompactAndParses() {
        assertEquals(OverflowPolicy.COMPACT, NativeChatCompactionParams.overflowPolicy(emptyMap()))
        assertEquals(OverflowPolicy.TRIM, NativeChatCompactionParams.overflowPolicy(mapOf("context_overflow_policy" to "trim")))
        assertEquals(OverflowPolicy.ASK, NativeChatCompactionParams.overflowPolicy(mapOf("context_overflow_policy" to "ASK")))
        assertEquals(OverflowPolicy.COMPACT, NativeChatCompactionParams.overflowPolicy(mapOf("context_overflow_policy" to "x")))
    }

    @Test fun keepsSystemAndNewestTurnsThatFit() {
        val msgs = turns(20) // ~ 20 * 216 tokens
        val start = ConversationTrimmer.keptStart(msgs, 1000, 100, 0, estimator, false)!!
        assertEquals("user", msgs[start].role)
        val kept = estimator.estimateMessages(msgs.subList(0, 1)) + estimator.estimateMessages(msgs.subList(start, msgs.size))
        assertTrue(kept <= (900 * ConversationTrimmer.FIT_RATIO).toInt())
        assertTrue(start > 1)
    }

    @Test fun nothingToTrimWhenEverythingFits() {
        assertNull(ConversationTrimmer.keptStart(turns(2, 20), 8192, 512, 0, estimator, false))
    }

    @Test fun forceDropRemovesAtLeastOldestTurn() {
        val msgs = turns(3, 20)
        assertEquals(3, ConversationTrimmer.keptStart(msgs, 8192, 512, 0, estimator, true))
    }

    @Test fun singleUserTurnIsNeverDropped() {
        assertNull(ConversationTrimmer.keptStart(turns(1, 50_000), 1000, 100, 0, estimator, true))
    }

    @Test fun newestTurnKeptEvenWhenTooLarge() {
        val msgs = turns(3, 20) + ChatMessage(role = "user", content = "x".repeat(100_000))
        assertEquals(msgs.size - 1, ConversationTrimmer.keptStart(msgs, 1000, 100, 0, estimator, false))
    }

    @Test fun parsesServerPromptTokens() {
        val m = "request (8886 tokens) exceeds the available context size (8192 tokens), try increasing it"
        assertEquals(8886, ConversationTrimmer.promptTokensFromError(m))
        assertNull(ConversationTrimmer.promptTokensFromError("boom"))
        assertTrue(NativeChatTurnDecoratorLogic.isContextOverflowMessage(m))
    }

    @Test fun proactiveThreshold() {
        assertTrue(ConversationTrimmer.shouldAct(8886, 8192, 512))
        assertTrue(!ConversationTrimmer.shouldAct(5000, 8192, 512))
    }
}
