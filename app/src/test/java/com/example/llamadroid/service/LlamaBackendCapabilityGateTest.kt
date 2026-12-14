package com.example.llamadroid.service

import com.example.llamadroid.service.LlamaBackendCapabilityGate.Refusal
import com.example.llamadroid.service.ram.GgufMoeSlotReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class LlamaBackendCapabilityGateTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun cfg(
        enabled: Boolean = true, k: String = "f16", v: String = "f16", offload: String = "auto",
        flags: String? = null, cacheMib: Int = 0
    ) = LlamaConfig(
        modelPath = "m.gguf", kvCacheEnabled = enabled, kvCacheTypeK = k, kvCacheTypeV = v,
        kvOffloadMode = offload, customFlags = flags, moe = LlamaMoeOptions(moeCacheMib = cacheMib)
    )

    @Test fun `hexagon refuses q4_0 on K or V with offload on`() {
        assertEquals(Refusal.NpuKvType, LlamaBackendCapabilityGate.check(true, cfg(k = "q4_0")) { null })
        assertEquals(Refusal.NpuKvType, LlamaBackendCapabilityGate.check(true, cfg(v = "q4_0")) { null })
        assertEquals(Refusal.NpuKvType, LlamaBackendCapabilityGate.check(true, cfg(enabled = false, flags = "-ctk q4_0")) { null })
        assertEquals(Refusal.NpuKvType, LlamaBackendCapabilityGate.check(true, cfg(enabled = false, flags = "--cache-type-v=q4_0")) { null })
    }

    @Test fun `q8_0, other binaries and offload off pass`() {
        assertNull(LlamaBackendCapabilityGate.check(true, cfg(k = "q8_0", v = "f16")) { null })
        assertNull(LlamaBackendCapabilityGate.check(false, cfg(k = "q4_0")) { null })
        assertNull(LlamaBackendCapabilityGate.check(true, cfg(k = "q4_0", offload = "cpu")) { null })
        assertNull(LlamaBackendCapabilityGate.check(true, cfg(k = "q4_0", flags = "--no-kv-offload")) { null })
        assertNull(LlamaBackendCapabilityGate.check(true, cfg(enabled = false, k = "q4_0")) { null })
    }

    @Test fun `floor math rounds up and adds zero slots with cpu share`() {
        assertEquals(6, LlamaBackendCapabilityGate.moeCacheFloorMib(2, 1_769_472L, null))
        assertEquals(9, LlamaBackendCapabilityGate.moeCacheFloorMib(2, 1_769_472L, 0.5f)) // (2+2+1) slots
    }

    @Test fun `moe cache below floor is refused, at or above passes, unknown floor passes`() {
        val below = LlamaBackendCapabilityGate.check(false, cfg(cacheMib = 4)) { 6 }
        assertEquals(Refusal.MoeCacheTooSmall(6, 64), below)
        assertNull(LlamaBackendCapabilityGate.check(false, cfg(cacheMib = 6)) { 6 })
        assertNull(LlamaBackendCapabilityGate.check(false, cfg(cacheMib = 4)) { null })
        assertNull(LlamaBackendCapabilityGate.check(false, cfg(cacheMib = 0)) { error("not computed when off") })
    }

    @Test fun `reader derives slot bytes and expert_used_count from a synthetic gguf`() {
        val facts = GgufMoeSlotReader.read(syntheticMoe(type = 12))
        assertNotNull(facts)
        assertEquals(2, facts!!.expertUsed)
        assertEquals(1_769_472L, facts.bytesPerExpertSlot) // 3 tensors x 2048/256*144*512
        assertEquals(6, LlamaBackendCapabilityGate.moeCacheFloorMib(facts.expertUsed, facts.bytesPerExpertSlot, null))
    }

    @Test fun `unknown tensor type means no floor`() {
        assertNull(GgufMoeSlotReader.read(syntheticMoe(type = 250)))
    }

    private fun syntheticMoe(type: Int): java.io.File {
        val out = ByteArrayOutputStream()
        fun u32(v: Int) = out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        fun i64(v: Long) = out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array())
        fun str(v: String) { i64(v.length.toLong()); out.write(v.toByteArray()) }
        val tensors = listOf(
            "blk.0.ffn_gate_exps.weight" to longArrayOf(2048, 512, 8),
            "blk.0.ffn_up_exps.weight" to longArrayOf(2048, 512, 8),
            "blk.0.ffn_down_exps.weight" to longArrayOf(512, 2048, 8),
            "blk.0.attn_q.weight" to longArrayOf(64, 64)
        )
        out.write("GGUF".toByteArray()); u32(3); i64(tensors.size.toLong()); i64(2)
        str("general.architecture"); u32(8); str("qwen4exp")
        str("qwen4exp.expert_used_count"); u32(4); u32(2)
        tensors.forEach { (name, dims) ->
            str(name); u32(dims.size); dims.forEach { i64(it) }; u32(if (dims.size == 3) type else 0); i64(0)
        }
        return tmp.newFile("moe-$type.gguf").also { it.writeBytes(out.toByteArray()) }
    }
}
