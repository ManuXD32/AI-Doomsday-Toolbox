package com.example.llamadroid.service.compaction

import com.example.llamadroid.data.model.LlamaServerEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SubagentContextWindowTest {
    private val requested = mutableListOf<String>()
    private val original = NativeChatContextWindow.fetchBody

    @Before fun setUp() {
        NativeChatContextWindow.clearCache()
        requested.clear()
    }

    @After fun tearDown() {
        NativeChatContextWindow.fetchBody = original
        NativeChatContextWindow.clearCache()
    }

    private fun running(vararg models: String) =
        models.joinToString(",", """{"running":[""", "]}") { """{"model":"$it","state":"ready"}""" }

    private fun props(n: Int) = """{"default_generation_settings":{"n_ctx":$n},"total_slots":1}"""

    private fun server(engine: String = LlamaServerEntity.ENGINE_LLAMA_SERVER, model: String? = null) =
        LlamaServerEntity(id = 1, name = "s", host = "10.0.0.2", port = 8080, engine = engine, modelName = model)

    @Test fun remoteLlamaServerWithZeroChatContextUsesReportedSlotContext() = runBlocking {
        NativeChatContextWindow.fetchBody = { url -> requested += url; props(4096) }
        // A truthful small window is kept, never raised to 2048 or more.
        assertEquals(4096, SubagentContextWindow.resolve(server(), null, null, 0))
        assertEquals(listOf("http://10.0.0.2:8080/props"), requested)
    }

    @Test fun llamaSwapKeepsEachModelOnTheSameUrlApart() = runBlocking {
        NativeChatContextWindow.fetchBody = { url ->
            if (url.endsWith("/running")) running("big", "small") else {
                requested += url
                if ("big" in url) props(65536) else props(8192)
            }
        }
        val big = server(LlamaServerEntity.ENGINE_LLAMA_SWAP, "big")
        val small = server(LlamaServerEntity.ENGINE_LLAMA_SWAP, "small")
        assertEquals(65536, SubagentContextWindow.resolve(big, null, null, 0))
        assertEquals(8192, SubagentContextWindow.resolve(small, null, null, 0))
        assertEquals(65536, SubagentContextWindow.resolve(big, null, null, 0))
        assertEquals(
            listOf("http://10.0.0.2:8080/upstream/big/props", "http://10.0.0.2:8080/upstream/small/props"),
            requested
        )
    }

    @Test fun unreachablePropsFallBackToNameThenChatThenDefault() = runBlocking {
        NativeChatContextWindow.fetchBody = { null }
        assertEquals(131_072, SubagentContextWindow.resolve(server(model = "qwen-128k"), null, null, 0))
        assertEquals(12_000, SubagentContextWindow.resolve(server(model = "qwen"), null, null, 12_000))
        assertEquals(SubagentContextWindow.DEFAULT_CONTEXT, SubagentContextWindow.resolve(server(), null, null, 0))
        NativeChatContextWindow.fetchBody = { throw IllegalStateException("boom") }
        assertEquals(SubagentContextWindow.DEFAULT_CONTEXT, SubagentContextWindow.resolve(server(), null, null, 0))
    }

    @Test fun enteredThenManagedWinWithoutProbing() = runBlocking {
        NativeChatContextWindow.fetchBody = { url -> requested += url; props(4096) }
        assertEquals(20_000, SubagentContextWindow.resolve(server(), 20_000, 8192, 100_000))
        assertEquals(8192, SubagentContextWindow.resolve(server(), null, 8192, 100_000))
        assertEquals(emptyList<String>(), requested)
    }

    @Test fun reportedBeatsNameAndChatValue() {
        assertEquals(4096, SubagentContextWindow.choose(null, null, 4096, 131_072, 32_000))
        assertEquals(131_072, SubagentContextWindow.choose(null, null, null, 131_072, 32_000))
        assertEquals(32_000, SubagentContextWindow.choose(0, 0, 0, null, 32_000))
    }

    @Test fun probeIsCachedPerUrlAndModelAndFailuresAreNot() = runBlocking {
        var calls = 0
        NativeChatContextWindow.fetchBody = { calls++; null }
        assertNull(NativeChatContextWindow.probe("http://h:1", "m", true))
        assertNull(NativeChatContextWindow.probe("http://h:1", "m", true))
        assertEquals(2, calls)
        NativeChatContextWindow.fetchBody = { url -> if (url.endsWith("/running")) running("m") else { calls++; props(2222) } }
        assertEquals(2222, NativeChatContextWindow.probe("http://h:1", "m", true))
        assertEquals(2222, NativeChatContextWindow.cached("http://h:1/", "m"))
        assertNull(NativeChatContextWindow.cached("http://h:1", "other"))
    }

    @Test fun modelLlamaSwapHasNotLoadedIsNeverAsked() = runBlocking {
        NativeChatContextWindow.fetchBody = { url -> requested += url; if (url.endsWith("/running")) running("other") else props(8192) }
        assertEquals(65536, SubagentContextWindow.resolve(server(LlamaServerEntity.ENGINE_LLAMA_SWAP, "qwen_64k"), null, null, 0))
        assertTrue(requested.none { "/upstream/" in it })
    }

    @Test fun propsUrlEncodesSwapModelsAndLeavesPlainServersAlone() {
        assertEquals("http://h:1/props", NativeChatContextWindow.propsUrl("http://h:1/", "m", false))
        assertEquals("http://h:1/props", NativeChatContextWindow.propsUrl("http://h:1", null, true))
        assertEquals("http://h:1/upstream/org/my%20model/props", NativeChatContextWindow.propsUrl("http://h:1", "org/my model", true))
    }

    @Test fun compactNowNeverRecordsZero() {
        assertEquals(SubagentContextWindow.DEFAULT_CONTEXT, SubagentContextWindow.forCompactNow(0, null))
        assertEquals(65_536, SubagentContextWindow.forCompactNow(0, 65_536))
        assertEquals(4096, SubagentContextWindow.forCompactNow(4096, 65_536))
    }

    @Test fun defaultOutputIsAQuarterCappedAt8192() {
        assertEquals(1024, SubagentContextWindow.defaultMaxOutput(4096))
        assertEquals(8192, SubagentContextWindow.defaultMaxOutput(32_768))
        assertEquals(8192, SubagentContextWindow.defaultMaxOutput(200_000))
    }
}
