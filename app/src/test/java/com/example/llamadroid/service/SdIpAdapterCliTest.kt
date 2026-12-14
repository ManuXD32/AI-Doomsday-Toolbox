package com.example.llamadroid.service

import com.example.llamadroid.sd.dgl.SdDglFeature
import com.example.llamadroid.sd.dgl.SdDglRequiredException
import com.example.llamadroid.sd.dgl.SdDglUnsupportedException
import com.example.llamadroid.sd.dgl.SdDglUnsupportedReason
import com.example.llamadroid.sd.dgl.planSdLaunch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

/** IP-Adapter left the native CLI in stable-diffusion.cpp master-1171; it now runs as a DGL script. */
class SdIpAdapterCliTest {

    @Test
    fun `plain generation stays native when the adapter is absent`() {
        val plan = planSdLaunch(baseConfig(), null, SdBinaryCapabilities.ALLOW_ALL)
        assertEquals(null, plan.dglJob)
        val args = buildSdCommandArgs(baseConfig(), SdBinaryCapabilities.ALLOW_ALL)
        assertFalse(args.contains("--ip-adapter"))
        assertFalse(args.contains("--clip_vision"))
        assertFalse(args.contains("--ip-adapter-image"))
    }

    @Test
    fun `native builder refuses an adapter instead of silently dropping it`() {
        val files = adapterFiles()
        val error = assertThrows(SdDglRequiredException::class.java) {
            buildSdCommandArgs(baseConfig().copy(ipAdapter = files.config(1f)), SdBinaryCapabilities.ALLOW_ALL)
        }
        assertEquals(SdDglFeature.IP_ADAPTER, error.feature)
    }

    @Test
    fun `sd15 sd15 plus and sdxl select the matching script and preserve paths with spaces`() {
        val files = adapterFiles(adapterName = "ip adapter plus.safetensors")
        val expectedFamily = mapOf("sd1" to "sd1", "sdxl" to "sdxl")
        listOf("sd1", "sdxl").forEach { variant ->
            val job = requireNotNull(
                planSdLaunch(
                    baseConfig().copy(modelVariant = variant, ipAdapter = files.config(0.75f)),
                    null,
                    SdBinaryCapabilities.ALLOW_ALL
                ).dglJob
            )
            assertEquals(SdDglFeature.IP_ADAPTER, job.feature)
            assertTrue(job.script.contains("ip_adapter_path = \"${files.adapter.absolutePath}\""))
            assertTrue(job.script.contains("vision_encoder_path = \"${files.clip.absolutePath}\""))
            assertTrue(job.script.contains("input_path = \"${files.image.absolutePath}\""))
            assertTrue(job.script.contains("ip_strength = 0.75"))
            assertTrue(job.script.contains("family = \"${expectedFamily.getValue(variant)}\""))
            // The adapter file name contains "plus": SD1.5 uses the non-pooled embedding path.
            if (variant == "sd1") assertTrue(job.script.contains("zero_input = true"))
        }
    }

    @Test
    fun `controlnet composes with an adapter in one DGL script`() {
        val files = adapterFiles()
        val job = requireNotNull(
            planSdLaunch(
                baseConfig().copy(
                    controlNetPath = "/models/controlnet.safetensors",
                    controlImagePath = "/files/control.png",
                    controlStrength = 0.7f,
                    ipAdapter = files.config(1f)
                ),
                null,
                SdBinaryCapabilities.ALLOW_ALL
            ).dglJob
        )
        assertTrue(job.script.contains("control_path = \"/models/controlnet.safetensors\""))
        assertTrue(job.script.contains("control_strength = 0.7"))
        assertTrue(job.script.contains("controlnet::apply(positive_ip, control_model, control_pixels"))
    }

    @Test
    fun `img2img mask embeddings sigmas cache and a random seed carry into the adapter script`() {
        val files = adapterFiles()
        val job = requireNotNull(
            planSdLaunch(
                baseConfig().copy(
                    mode = SDMode.IMG2IMG,
                    initImage = "/in/source.png",
                    maskImage = "/in/mask.png",
                    strength = 0.6f,
                    textualInversionPath = "/emb/easy.pt",
                    sigmas = "14.6,7.8,0",
                    cacheMode = SdCacheMode.UCACHE,
                    cacheOption = "threshold=0.25",
                    quantizationType = "q8_0",
                    seed = -1,
                    ipAdapter = files.config(1f)
                ),
                null,
                SdBinaryCapabilities.ALLOW_ALL
            ).dglJob
        )
        val s = job.script
        assertTrue(s.contains("input_image_path = \"/in/source.png\""))
        assertTrue(s.contains("denoise_mask = denoise_mask"))
        assertTrue(s.contains("<embedding:/emb/easy.pt> "))
        assertTrue(s.contains("custom_sigmas = [14.6, 7.8, 0.0]"))
        assertTrue(s.contains("cache = cache(mode = \"ucache\", reuse_threshold = 0.25)"))
        assertTrue(s.contains("wtype = \"q8_0\""))
        assertTrue(Regex("(?m)^    seed = \\d+$").containsMatchIn(s))
    }

    @Test
    fun `binary without dgl mode is reported before launch`() {
        val files = adapterFiles()
        val error = assertThrows(SdUnsupportedModesException::class.java) {
            planSdLaunch(
                baseConfig().copy(ipAdapter = files.config(1f)),
                null,
                SdBinaryCapabilities(setOf("-M", "-m"), supportedModes = setOf("img_gen", "upscale"))
            )
        }
        assertEquals(listOf("dgl"), error.modes)
    }

    @Test
    fun `distributed run puts backend placement in the loaders and keeps rpc flags on the process`() {
        val files = adapterFiles()
        val job = requireNotNull(
            planSdLaunch(
                baseConfig().copy(
                    ipAdapter = files.config(0.8f),
                    distributedRuntime = SdDistributedRuntimeConfig(
                        enabled = true,
                        rpcServers = "127.0.0.1:50052",
                        backendSpec = "diffusion=rpc0&cpu,te=cpu",
                        paramsBackendSpec = "diffusion=disk"
                    ),
                    sdRuntimeBackendMode = "vulkan0",
                    sdParamsBackendMode = "gpu"
                ),
                null,
                SdBinaryCapabilities.ALLOW_ALL
            ).dglJob
        )
        val args = job.runArgs("/tmp/s.dgl")
        assertTrue(args.containsAll(listOf("--rpc-servers", "127.0.0.1:50052")))
        assertFalse(args.contains("--backend"))
        assertFalse(args.contains("--params-backend"))
        assertFalse(args.contains("--split-mode"))
        assertTrue(job.script.contains("backend = \"rpc0&cpu\""))
        assertTrue(job.script.contains("split_mode = \"layer\""))
        assertTrue(job.script.contains("params_backend = \"disk\""))
        assertTrue(job.script.contains("backend = \"cpu\""))
    }

    private class AdapterFiles(val adapter: File, val clip: File, val image: File) {
        fun config(strength: Float) = SdIpAdapterConfig(adapter.absolutePath, clip.absolutePath, image.absolutePath, strength)
    }

    private fun adapterFiles(adapterName: String = "adapter.safetensors"): AdapterFiles {
        val root = createTempDirectory("adt-ip-adapter-cli").toFile()
        return AdapterFiles(
            File(root, adapterName).apply { writeText("adapter") },
            File(root, "clip vision.safetensors").apply { writeText("clip") },
            File(root, "reference image.png").apply { writeText("image") }
        )
    }

    private fun baseConfig(): SDConfig = SDConfig(
        mode = SDMode.TXT2IMG,
        modelPath = "/models/sd15.gguf",
        modelFamily = "checkpoint",
        modelVariant = "sd1",
        prompt = "portrait",
        outputPath = "/output/result.png",
        seed = 5
    )
}
