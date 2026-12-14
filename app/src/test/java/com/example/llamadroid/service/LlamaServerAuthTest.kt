package com.example.llamadroid.service

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlamaServerAuthTest {
    @After
    fun tearDown() {
        LlamaServerAuth.clear(8080)
        LlamaServerAuth.clear(9090)
    }

    private val base = listOf("llama-server", "--port", "9090")

    @Test
    fun keyAddedOnlyWhenToolsAndNonLoopback() {
        val lan = LlamaServerAuth.withAutoApiKey(base + listOf("--host", "0.0.0.0", "--tools", "all")) { "k$it" }
        assertEquals(listOf("--api-key", "k9090"), lan.takeLast(2))
        assertEquals("Bearer k9090", LlamaServerAuth.headerFor("127.0.0.1", 9090))
        assertNull(LlamaServerAuth.headerFor("192.168.1.5", 9090))

        val loopback = LlamaServerAuth.withAutoApiKey(base + listOf("--host", "127.0.0.1", "--tools", "all")) { "k$it" }
        assertFalse(loopback.contains("--api-key"))
        assertNull(LlamaServerAuth.keyForPort(9090))

        val noTools = base + listOf("--host", "0.0.0.0")
        assertEquals(noTools, LlamaServerAuth.withAutoApiKey(noTools) { "k$it" })
    }

    @Test
    fun existingKeyOrExplicitOptOutIsRespected() {
        val own = base + listOf("--host", "0.0.0.0", "--tools", "all", "--api-key", "mine")
        assertEquals(own, LlamaServerAuth.withAutoApiKey(own) { "x" })
        val optOut = base + listOf("--host", "0.0.0.0", "--tools", "all", "--allow-unauthenticated-tools")
        assertEquals(optOut, LlamaServerAuth.withAutoApiKey(optOut) { "x" })
    }

    @Test
    fun keyIsHex32BytesAndRedactedInCommandStrings() {
        val key = LlamaServerAuth.generateKey()
        assertEquals(64, key.length)
        assertTrue(key.all { it in "0123456789abcdef" })
        val args = listOf("llama-server", "--api-key", key, "--port", "1")
        val text = ProcessController().buildCommandString(args)
        assertFalse(text.contains(key))
        assertTrue(text.contains("--api-key"))
    }
}
