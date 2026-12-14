package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlamaServerExitClassifierTest {
    @Test fun sigkillIsLowMemory() {
        val r = LlamaServerExitClassifier.classify(137, 12_000, listOf("loading model"))
        assertEquals(LlamaServerExitClassifier.Kind.LOW_MEMORY_KILL, r.kind)
        assertEquals("12.0 s", LlamaServerExitClassifier.formatElapsed(r.elapsedMs))
    }

    @Test fun sigabrtUsesFirstAssert() {
        val r = LlamaServerExitClassifier.classify(
            134, 500, listOf("x", "GGML_ASSERT(a) failed", "GGML_ASSERT(b) failed", "Aborted")
        )
        assertEquals(LlamaServerExitClassifier.Kind.ABORT, r.kind)
        assertEquals("GGML_ASSERT(a) failed", r.detail)
    }

    @Test fun sigsegvIsSegfault() {
        val r = LlamaServerExitClassifier.classify(139, 1, listOf("Segmentation fault error"))
        assertEquals(LlamaServerExitClassifier.Kind.SEGFAULT, r.kind)
    }

    @Test fun otherUsesLastErrorLine() {
        val r = LlamaServerExitClassifier.classify(1, 1, listOf("error: first", "ok", "failed to load model"))
        assertEquals(LlamaServerExitClassifier.Kind.OTHER_ERROR, r.kind)
        assertEquals("failed to load model", r.detail)
    }

    @Test fun otherWithoutErrorLineHasNoDetail() {
        assertNull(LlamaServerExitClassifier.classify(2, 1, listOf("hello")).detail)
    }

    @Test fun elapsedMinutes() {
        assertEquals("2 min 5 s", LlamaServerExitClassifier.formatElapsed(125_000))
    }

    @Test fun stageParserRecordsFirstOccurrence() {
        val s = LlamaStartupStages(1000)
        s.observe("srv load_model: loading model 'x.gguf'", 2000)
        s.observe("load_tensors: offloaded 10/10 layers", 5000)
        s.observe("llama_context: n_ctx = 4096", 6000)
        s.observe("loading model again", 9000)
        s.observe("main: server is listening on http://0.0.0.0:8080", 7000)
        val sum = s.summary()!!
        assertTrue(sum, sum.contains("loading model +1.0 s"))
        assertTrue(sum, sum.contains("weights loaded +4.0 s"))
        assertTrue(sum, sum.contains("context ready +5.0 s"))
        assertTrue(sum, sum.contains("listening +6.0 s"))
        assertNull(LlamaStartupStages(0).summary())
    }
}
