package com.example.llamadroid.sd

import com.example.llamadroid.data.db.ModelEntity
import com.example.llamadroid.data.db.ModelType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SdIpAdapterFamilyGateTest {
    private fun entity(
        type: ModelType,
        filename: String,
        repoId: String = "",
        family: String? = null,
        variant: String? = null
    ) = ModelEntity(
        filename = filename,
        path = "/models/$filename",
        sizeBytes = 0L,
        type = type,
        repoId = repoId,
        sdFamily = family,
        sdVariant = variant
    )

    private val sd15Adapter = entity(ModelType.SD_IP_ADAPTER, "ip-adapter_sd15.safetensors", "h94/IP-Adapter")

    @Test
    fun `low-end sd15 gguf with no stored variant is detected as sd1 and accepts the sd15 adapter`() {
        val main = entity(
            ModelType.SD_CHECKPOINT, "Low-End-stable-diffusion-v1-5-Q4_0.gguf",
            repoId = "gpustack/stable-diffusion-v1-5-GGUF", family = "checkpoint"
        )
        assertEquals(SdModelFamily.CHECKPOINT to "sd1", main.resolvedSdFamily())
        assertTrue(resolveSdFamilySpec(SdModelFamily.CHECKPOINT, main.resolvedSdFamily().second).supportsIpAdapter)
        assertTrue(sdIpAdapterComponentMatchesMain(main, sd15Adapter))
    }

    @Test
    fun `sdxl checkpoint rejects the sd15 adapter and accepts the sdxl one`() {
        val main = entity(
            ModelType.SD_CHECKPOINT, "stable-diffusion-xl-1.0-turbo-Q4_0.gguf",
            repoId = "gpustack/stable-diffusion-xl-1.0-turbo-GGUF", family = "checkpoint"
        )
        assertEquals("sdxl", main.resolvedSdFamily().second)
        assertFalse(sdIpAdapterComponentMatchesMain(main, sd15Adapter))
        assertTrue(
            sdIpAdapterComponentMatchesMain(
                main, entity(ModelType.SD_IP_ADAPTER, "ip-adapter_sdxl.safetensors", "h94/IP-Adapter")
            )
        )
    }

    @Test
    fun `explicit sd1 variant and an unknown main both stay permissive where they should`() {
        val main = entity(ModelType.SD_CHECKPOINT, "model.gguf", family = "checkpoint", variant = "sd1")
        assertTrue(sdIpAdapterComponentMatchesMain(main, sd15Adapter))
        assertTrue(sdIpAdapterComponentMatchesMain(null, sd15Adapter))
    }

    @Test
    fun `ip adapter off produces no readiness issue`() {
        val features = com.example.llamadroid.ui.ai.imageGenDglFeatures(
            com.example.llamadroid.ui.ai.ImageGenOperation.CREATE,
            ipAdapterEnabled = false, photoMakerSelected = false, slgEnabled = false
        )
        assertNull(features.firstOrNull { it == com.example.llamadroid.sd.dgl.SdDglFeature.IP_ADAPTER })
    }
}
