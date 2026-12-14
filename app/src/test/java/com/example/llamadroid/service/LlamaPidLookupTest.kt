package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LlamaPidLookupTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun parsesNulSeparatedCmdline() {
        val args = LlamaPidLookup.parseCmdline("/x/libllama-server.so\u0000--port\u00008080\u0000")
        assertEquals(listOf("/x/libllama-server.so", "--port", "8080"), args)
    }

    @Test
    fun matchesPortBothForms() {
        assertTrue(LlamaPidLookup.matchesPort(listOf("/a/llama-server", "--port", "8080"), 8080))
        assertTrue(LlamaPidLookup.matchesPort(listOf("/a/llama-server", "--port=8080"), 8080))
        assertFalse(LlamaPidLookup.matchesPort(listOf("/a/llama-server", "--port", "8081"), 8080))
        assertFalse(LlamaPidLookup.matchesPort(listOf("/a/other", "--port", "8080"), 8080))
        assertFalse(LlamaPidLookup.matchesPort(emptyList(), 8080))
    }

    @Test
    fun findsPidInFakeProc() {
        fun proc(pid: String, cmd: String) {
            File(tmp.root, pid).mkdirs()
            File(tmp.root, "$pid/cmdline").writeText(cmd)
        }
        proc("10", "/bin/sh\u0000-c\u0000x\u0000")
        proc("42", "/d/llama-server\u0000-m\u0000m.gguf\u0000--port=9000\u0000")
        proc("43", "/d/llama-server\u0000--port\u00009001\u0000")
        proc("self", "llama\u0000--port\u00009000\u0000")
        assertEquals(42, LlamaPidLookup.findPid(9000, tmp.root))
        assertEquals(43, LlamaPidLookup.findPid(9001, tmp.root))
        assertNull(LlamaPidLookup.findPid(9002, tmp.root))
    }

    @Test
    fun benchmarkRequestIgnoresEos() {
        val j = LlamaServerBenchmark.requestJson()
        assertTrue(j.getBoolean("ignore_eos"))
        assertEquals(32, j.getInt("n_predict"))
    }

    @Test
    fun benchmarkPromptsDistinctPerRun() {
        val prompts = (1..LlamaServerBenchmark.RUNS).map { LlamaServerBenchmark.requestJson(it).getString("prompt") }
        assertEquals(prompts.size, prompts.toSet().size)
        assertEquals(false, LlamaServerBenchmark.requestJson(2).getBoolean("cache_prompt"))
        assertEquals(42, LlamaServerBenchmark.requestJson(3).getInt("seed"))
    }
}
