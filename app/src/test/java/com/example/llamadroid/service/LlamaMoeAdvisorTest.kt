package com.example.llamadroid.service

import com.example.llamadroid.service.ram.GgufExpertBytesReader
import com.example.llamadroid.service.ram.GgufExpertFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class LlamaMoeAdvisorTest {
    private val gib = 1024L * 1024L * 1024L
    private val moe = GgufExpertFacts(expertBytes = 20 * gib, expertCount = 256, expertUsedCount = 8, layers = 40)

    @Test fun adviceOnlyWhenExpertsExceedFreeRam() {
        assertNull(LlamaMoeAdvisor.advise(moe, 20 * gib))
        assertNull(LlamaMoeAdvisor.advise(moe, 32 * gib))
        assertNotNull(LlamaMoeAdvisor.advise(moe, 20 * gib - 1))
    }

    @Test fun denseOrUnknownModelsGetNoAdvice() {
        assertNull(LlamaMoeAdvisor.advise(null, 0L))
        assertNull(LlamaMoeAdvisor.advise(GgufExpertFacts(0L, 0, 0, 32), 0L))
    }

    @Test fun bytesPerTokenIsExpertBytesTimesUsedOverCount() {
        val advice = LlamaMoeAdvisor.advise(moe, 7 * gib)!!
        assertEquals(20 * gib / 32, advice.bytesPerToken)
        assertEquals(7 * gib, advice.freeBytes)
        assertEquals(20 * gib, advice.expertBytes)
        // Missing used-count falls back to the whole expert set (pessimistic).
        assertEquals(20 * gib, LlamaMoeAdvisor.bytesPerToken(moe.copy(expertUsedCount = 0)))
    }

    private fun le(size: Int, fill: (ByteBuffer) -> Unit): ByteArray =
        ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).also(fill).array()

    private fun ByteArrayOutputStream.str(s: String) {
        write(le(8) { it.putLong(s.length.toLong()) }); write(s.toByteArray())
    }

    @Test fun readerSumsOnlyExpertTensorRanges() {
        val out = ByteArrayOutputStream()
        out.write("GGUF".toByteArray())
        out.write(le(4) { it.putInt(3) })
        out.write(le(8) { it.putLong(4) }) // tensors
        out.write(le(8) { it.putLong(3) }) // kv
        for ((k, v) in listOf("qwen.expert_count" to 256, "qwen.expert_used_count" to 8, "qwen.block_count" to 2)) {
            out.str(k); out.write(le(4) { it.putInt(4) }); out.write(le(4) { it.putInt(v) })
        }
        val offsets = listOf("blk.0.attn_q.weight" to 0L, "blk.0.ffn_gate_exps.weight" to 64L,
            "blk.0.ffn_down_shexp.weight" to 192L, "blk.1.ffn_up_exps.weight" to 256L)
        for ((name, off) in offsets) {
            out.str(name); out.write(le(4) { it.putInt(1) }); out.write(le(8) { it.putLong(8) })
            out.write(le(4) { it.putInt(0) }); out.write(le(8) { it.putLong(off) })
        }
        val header = out.size().toLong()
        val dataStart = (header + 31) / 32 * 32
        val length = dataStart + 256 + 100
        val facts = GgufExpertBytesReader.read(ByteArrayInputStream(out.toByteArray()), length)!!
        assertEquals(256, facts.expertCount)
        assertEquals(8, facts.expertUsedCount)
        assertEquals(2, facts.layers)
        assertEquals((192L - 64L) + 100L, facts.expertBytes)
    }
}
