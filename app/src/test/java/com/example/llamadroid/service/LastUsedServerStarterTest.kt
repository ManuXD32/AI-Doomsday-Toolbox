package com.example.llamadroid.service

import com.example.llamadroid.data.model.LlamaServerEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LastUsedServerStarterTest {
    @Test
    fun managedCardIsStartableEvenWhenHostIsLan() {
        assertTrue(isLocallyStartableServer(LlamaServerEntity(name = "a", host = "0.0.0.0", port = 8080, managedServerCardId = 3L)))
    }

    @Test
    fun loopbackLlamaServerIsStartable() {
        assertTrue(isLocallyStartableServer(LlamaServerEntity(name = "a", host = "127.0.0.1", port = 8080)))
    }

    @Test
    fun remoteLlamaServerIsNotStartable() {
        assertFalse(isLocallyStartableServer(LlamaServerEntity(name = "a", host = "192.168.1.20", port = 8080)))
    }

    @Test
    fun loopbackOllamaIsNotStartable() {
        assertFalse(isLocallyStartableServer(LlamaServerEntity(name = "a", host = "127.0.0.1", port = 11434, engine = "ollama")))
    }
}
