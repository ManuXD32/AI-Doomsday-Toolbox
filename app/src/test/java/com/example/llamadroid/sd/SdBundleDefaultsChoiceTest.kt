package com.example.llamadroid.sd

import com.example.llamadroid.data.db.ModelEntity
import com.example.llamadroid.data.db.ModelType
import com.example.llamadroid.data.model.SdCuratedBundleCatalog
import com.example.llamadroid.service.SamplingMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SdBundleDefaultsChoiceTest {
    private fun sd15Filename(bundleId: String): String {
        val bundle = SdCuratedBundleCatalog.byId(bundleId)!!
        return bundle.files.first { it.id == "sd15-q4" }.localFilename(bundle.installPrefix)
    }

    private fun entity(filename: String) = ModelEntity(
        filename = filename, path = "/models/$filename", sizeBytes = 1,
        type = ModelType.SD_CHECKPOINT, repoId = "local"
    )

    @Test
    fun `shared sd15 file belongs to every bundle that pins it`() {
        listOf("low-end", "sd15-lcm", "ipa-starter").forEach { installedUnder ->
            val ids = SdCuratedBundleCatalog.bundlesForLocalFilename(sd15Filename(installedUnder)).map { it.id }
            assertTrue("low-end via $installedUnder", "low-end" in ids)
            assertTrue("sd15-lcm via $installedUnder", "sd15-lcm" in ids)
        }
        assertTrue(SdCuratedBundleCatalog.bundlesForLocalFilename("not-curated.gguf").isEmpty())
    }

    @Test
    fun `without an installed lora the shared file keeps the plain sd15 defaults`() {
        val main = entity(sd15Filename("sd15-lcm"))
        assertEquals(25, sdResolveDefaults(main, listOf(main), "sd15-lcm")?.steps)
        assertTrue(sdDefaultsChoices(main, listOf(main)).size < 2)
    }

    @Test
    fun `lcm defaults carry the lora and the sampler`() {
        val d = SdBundleGenerationDefaults.forBundle("sd15-lcm")!!
        assertEquals(4, d.steps)
        assertEquals(1.0f, d.cfg)
        assertEquals(SamplingMethod.LCM, d.sampler)
        assertEquals(SdBundleGenerationDefaults.LCM_LORA_FILE_ID, d.loraFileId)
    }

    @Test
    fun `lora stack gains the lcm lora and drops it again`() {
        val lcm = SdBundleGenerationDefaults.forBundle("sd15-lcm")!!
        val plain = SdBundleGenerationDefaults.forBundle("low-end")!!
        val other = SdLoraSpec("/models/style.safetensors", 0.6f)
        val withLcm = sdLoraStackForDefaults(listOf(other), lcm, "/models/lcm.safetensors")
        assertEquals(listOf("/models/lcm.safetensors", "/models/style.safetensors"), withLcm.map { it.path })
        assertEquals(1.0f, withLcm.first().strength)
        // Re-applying does not duplicate it.
        assertEquals(withLcm, sdLoraStackForDefaults(withLcm, lcm, "/models/lcm.safetensors"))
        assertEquals(listOf(other), sdLoraStackForDefaults(withLcm, plain, "/models/lcm.safetensors"))
        // LoRA not installed: stack untouched.
        assertEquals(listOf(other), sdLoraStackForDefaults(listOf(other), lcm, null))
    }

    @Test
    fun `model switch resets per-model options and keeps seed color and vae tiling`() {
        assertEquals(
            setOf(
                SdSwitchResetField.QUANT_TYPE, SdSwitchResetField.LORA_STACK, SdSwitchResetField.FLOW_SHIFT,
                SdSwitchResetField.CACHE, SdSwitchResetField.SCM, SdSwitchResetField.COMPONENTS
            ),
            SdModelSwitchReset.reset - SdSwitchResetField.MODEL_FLAGS
        )
        assertTrue(listOf("seed", "color", "vaeTiling").all { it in SdModelSwitchReset.kept })
        assertFalse("seed" in SdModelSwitchReset.reset.map { it.name.lowercase() })
    }

    private fun choice(id: String) =
        SdDefaultsChoice(SdCuratedBundleCatalog.byId(id)!!, SdBundleGenerationDefaults.forBundle(id)!!)

    @Test
    fun `lcm chip is preselected only for a file named lcm`() {
        val choices = listOf(choice("low-end"), choice("sd15-lcm")).sortedBy { it.usesLora }
        assertEquals("sd15-lcm", sdPreferredChoice(choices, "SD15-LCM-sd15.gguf", null)?.id)
        assertEquals("low-end", sdPreferredChoice(choices, "Low-End-sd15.gguf", null)?.id)
        // A remembered choice always wins.
        assertEquals("low-end", sdPreferredChoice(choices, "SD15-LCM-sd15.gguf", "low-end")?.id)
    }

    @Test
    fun `sdxs file without a bundle gets the one step defaults`() {
        val main = entity("sdxs-512-dreamshaper-q8_0.gguf")
        val d = sdResolveDefaults(main, listOf(main), null)
        assertEquals(1, d?.steps)
        assertEquals(1.0f, d?.cfg)
        assertEquals(null, sdResolveDefaults(entity("random-model.gguf"), emptyList(), null))
    }
}
