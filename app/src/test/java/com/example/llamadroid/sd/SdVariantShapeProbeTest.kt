package com.example.llamadroid.sd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SdVariantShapeProbeTest {
    private fun probe(vararg tensors: Pair<String, List<Long>>) =
        SdVariantShapeProbe().also { p -> tensors.forEach { p.observe(it.first, it.second) } }.verdict()

    private val toK = "model.diffusion_model.input_blocks.1.1.transformer_blocks.0.attn2.to_k.weight"

    @Test fun `context width decides sd1 sd2 and sdxl in either axis order`() {
        assertEquals("sd1", probe(toK to listOf(320L, 768L)))
        assertEquals("sd1", probe(toK to listOf(768L, 320L)))
        assertEquals("sd2", probe(toK to listOf(640L, 1024L)))
        assertEquals("sdxl", probe(toK to listOf(640L, 2048L)))
    }

    @Test fun `sdxl markers win and unrelated tensors give no verdict`() {
        assertEquals("sdxl", probe(toK to listOf(320L, 768L), "conditioner.embedders.1.model.ln_final.weight" to listOf(1280L)))
        assertEquals("sdxl", probe("model.diffusion_model.label_emb.0.0.weight" to listOf(1280L, 2816L)))
        assertNull(probe("model.diffusion_model.input_blocks.0.0.weight" to listOf(320L, 4L, 3L, 3L)))
        assertNull(probe("lora_unet.attn2.to_k.lora_down.weight" to listOf(8L, 768L)))
    }
}
