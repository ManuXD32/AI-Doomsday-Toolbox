package com.example.llamadroid.service

import com.example.llamadroid.data.db.ModelEntity
import com.example.llamadroid.data.db.ModelType
import com.example.llamadroid.sd.SdComponentRole
import com.example.llamadroid.sd.SdLoraApplyMode
import com.example.llamadroid.sd.SdMainLayout
import com.example.llamadroid.sd.SdPipelineIssueCode
import com.example.llamadroid.sd.dgl.SdDglFeature
import com.example.llamadroid.sd.dgl.SdDglRequiredException
import com.example.llamadroid.sd.dgl.SdDglUnsupportedException
import com.example.llamadroid.sd.dgl.SdDglUnsupportedReason
import com.example.llamadroid.sd.dgl.planSdLaunch
import com.example.llamadroid.sd.resolveSdPipeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SdCliSupportTest {

    @get:Rule val temporaryFolder = TemporaryFolder()

    private val baseImageFlags = setOf(
        "-M",
        "-m",
        "-p",
        "-W",
        "-H",
        "--steps",
        "--cfg-scale",
        "--sampling-method",
        "-s",
        "-o"
    )

    @Test
    fun `checkpoint txt2img builds without required components`() {
        val args = buildSdCommandArgs(
            SDConfig(
                mode = SDMode.TXT2IMG,
                modelPath = "/models/sd15.safetensors",
                modelFamily = "checkpoint",
                modelVariant = "sd1",
                prompt = "a tiny cabin",
                outputPath = "/tmp/out.png"
            )
        )

        assertTrue(args.contains("-m"))
        assertTrue(args.contains("/models/sd15.safetensors"))
        assertFalse(args.contains("--diffusion-model"))
    }

    @Test
    fun `diffusion txt2img builds with required family components`() {
        val args = buildSdCommandArgs(
            SDConfig(
                mode = SDMode.TXT2IMG,
                modelPath = "/models/flux1.gguf",
                modelFamily = "flux_1",
                prompt = "a storm over a field",
                outputPath = "/tmp/out.png",
                vaePath = "/models/ae.safetensors",
                clipLPath = "/models/clip_l.safetensors",
                t5xxlPath = "/models/t5xxl.gguf"
            )
        )

        assertTrue(args.contains("--diffusion-model"))
        assertTrue(args.contains("--vae"))
        assertTrue(args.contains("--clip_l"))
        assertTrue(args.contains("--t5xxl"))
    }

    @Test
    fun `family toggles only emit when supported by resolved family`() {
        val args = buildSdCommandArgs(
            SDConfig(
                mode = SDMode.TXT2IMG,
                modelPath = "/models/sd15.safetensors",
                modelFamily = "checkpoint",
                modelVariant = "sd1",
                prompt = "a clear lake",
                outputPath = "/tmp/out.png",
                flowShift = 3.0f,
                diffusionFa = true,
                mmap = true,
                vaeConvDirect = true,
                qwenImageZeroCondT = true,
                chromaDisableDitMask = true
            )
        )

        assertTrue(args.contains("--diffusion-fa"))
        assertTrue(args.contains("--mmap"))
        assertTrue(args.contains("--vae-conv-direct"))
        assertFalse(args.contains("--flow-shift"))
        assertFalse(args.contains("--qwen-image-zero-cond-t"))
        assertFalse(args.contains("--chroma-disable-dit-mask"))
    }

    @Test
    fun `scheduler emits only when selected`() {
        val defaultArgs = buildSdCommandArgs(
            SDConfig(
                mode = SDMode.TXT2IMG,
                modelPath = "/models/sd15.safetensors",
                modelFamily = "checkpoint",
                modelVariant = "sd1",
                prompt = "a clear lake",
                outputPath = "/tmp/out.png"
            )
        )
        val scheduledArgs = buildSdCommandArgs(
            SDConfig(
                mode = SDMode.TXT2IMG,
                modelPath = "/models/sd15.safetensors",
                modelFamily = "checkpoint",
                modelVariant = "sd1",
                prompt = "a clear lake",
                outputPath = "/tmp/out.png",
                scheduler = SdScheduler.KARRAS
            )
        )

        assertFalse(defaultArgs.contains("--scheduler"))
        assertOption(scheduledArgs, "--scheduler", "karras")
    }

    @Test
    fun `sd tool components resolve by family and selected component id`() {
        val vae = temporaryFolder.newFile("ae.safetensors")
        val wrongVae = temporaryFolder.newFile("wrong-vae.safetensors")
        val clipL = temporaryFolder.newFile("clip_l.safetensors")
        val t5xxl = temporaryFolder.newFile("t5xxl.gguf")
        val model = sdModel(
            filename = "flux1.gguf",
            path = "/models/flux1.gguf",
            type = ModelType.SD_DIFFUSION,
            family = "flux_1"
        )
        val components = resolveSdToolComponents(
            supportModels = listOf(
                sdModel(
                    filename = "ae.safetensors",
                    path = vae.absolutePath,
                    type = ModelType.SD_VAE,
                    compatProfiles = "flux_1"
                ),
                sdModel(
                    filename = "wrong-vae.safetensors",
                    path = wrongVae.absolutePath,
                    type = ModelType.SD_VAE,
                    compatProfiles = "checkpoint"
                ),
                sdModel(
                    filename = "clip_l.safetensors",
                    path = clipL.absolutePath,
                    type = ModelType.SD_CLIP_L,
                    compatProfiles = "flux_1"
                ),
                sdModel(
                    filename = "t5xxl.gguf",
                    path = t5xxl.absolutePath,
                    type = ModelType.SD_T5XXL,
                    compatProfiles = "flux_1"
                )
            ),
            sdParams = NativeChatSdImageToolParams(
                vaePath = "ae.safetensors",
                clipLPath = "clip_l.safetensors",
                t5xxlPath = "t5xxl.gguf"
            ),
            model = model
        )

        assertEquals(vae.absolutePath, components.pathForRole(SdComponentRole.VAE))
        assertEquals(clipL.absolutePath, components.pathForRole(SdComponentRole.CLIP_L))
        assertEquals(t5xxl.absolutePath, components.pathForRole(SdComponentRole.T5XXL))
        assertEquals(null, components.taePath)
    }

    @Test
    fun `flux2 img2img uses llm and reference image path`() {
        val args = buildSdCommandArgs(
            SDConfig(
                mode = SDMode.IMG2IMG,
                modelPath = "/models/flux2.gguf",
                modelFamily = "flux_2",
                modelVariant = "dev",
                prompt = "a lighthouse",
                outputPath = "/tmp/out.png",
                initImage = "/tmp/input.png",
                vaePath = "/models/ae.safetensors",
                llmPath = "/models/flux2-llm.gguf"
            )
        )

        assertTrue(args.contains("--diffusion-model"))
        assertTrue(args.contains("--llm"))
        assertTrue(args.contains("-r"))
        assertFalse(args.contains("--strength"))
    }

    @Test
    fun `reference image arguments preserve order and repeat the flag`() {
        val references = listOf("/tmp/source.png", "/tmp/ref-2.png", "/tmp/ref-3.png")
        val args = buildSdCommandArgs(
            SDConfig(
                mode = SDMode.IMG2IMG,
                modelPath = "/models/flux2.gguf",
                modelFamily = "flux_2",
                modelVariant = "dev",
                prompt = "a lighthouse",
                outputPath = "/tmp/out.png",
                initImage = references.first(),
                referenceImages = references,
                vaePath = "/models/ae.safetensors",
                llmPath = "/models/flux2-llm.gguf"
            ),
            binaryCapabilities = SdBinaryCapabilities.ALLOW_ALL
        )

        assertEquals(references, args.windowed(2).filter { it.first() == "-r" }.map { it.last() })
    }

    @Test
    fun `reference image arguments are limited to ten paths`() {
        val references = (1..11).map { "/tmp/ref-$it.png" }
        val failure = runCatching { buildSdCommandArgs(
            SDConfig(
                mode = SDMode.IMG2IMG,
                modelPath = "/models/flux2.gguf",
                modelFamily = "flux_2",
                modelVariant = "dev",
                prompt = "a lighthouse",
                outputPath = "/tmp/out.png",
                initImage = references.first(),
                referenceImages = references,
                vaePath = "/models/ae.safetensors",
                llmPath = "/models/flux2-llm.gguf"
            ),
            binaryCapabilities = SdBinaryCapabilities.ALLOW_ALL
        ) }.exceptionOrNull()
        assertEquals(SdReferenceImageIssue.LIMIT_EXCEEDED, (failure as SdReferenceImageException).issue)
    }

    @Test
    fun `blank reference image path has a typed error`() {
        val failure = runCatching { buildSdCommandArgs(
            SDConfig(
                mode = SDMode.IMG2IMG,
                modelPath = "/models/flux2.gguf",
                modelFamily = "flux_2",
                modelVariant = "dev",
                prompt = "a lighthouse",
                outputPath = "/tmp/out.png",
                initImage = "/tmp/source.png",
                referenceImages = listOf("/tmp/source.png", ""),
                vaePath = "/models/ae.safetensors",
                llmPath = "/models/flux2-llm.gguf"
            ),
            binaryCapabilities = SdBinaryCapabilities.ALLOW_ALL
        ) }.exceptionOrNull()
        assertEquals(SdReferenceImageIssue.BLANK_PATH, (failure as SdReferenceImageException).issue)
    }

    @Test
    fun `qwen image edit 2511 adds zero cond t model arg`() {
        val args = buildSdCommandArgs(
            SDConfig(
                mode = SDMode.IMG2IMG,
                modelPath = "/models/qwen-image-edit.gguf",
                modelFamily = "qwen_image_edit",
                modelVariant = "2511",
                prompt = "change the sky to sunset",
                outputPath = "/tmp/out.png",
                initImage = "/tmp/ref.png",
                llmPath = "/models/qwen2_5_vl.gguf",
                qwenImageZeroCondT = true
            ),
            binaryCapabilities = SdBinaryCapabilities(
                supportedFlags = baseImageFlags + setOf("--diffusion-model", "--llm", "--model-args", "-r")
            )
        )

        assertOption(args, "--model-args", "qwen_image_zero_cond_t=true")
        assertFalse(args.contains("--qwen-image-zero-cond-t"))
        assertTrue(args.contains("-r"))
    }

    @Test
    fun `qwen image edit 2511 retains legacy flag for older advertised binary`() {
        val args = buildSdCommandArgs(
            SDConfig(
                mode = SDMode.IMG2IMG,
                modelPath = "/models/qwen-image-edit.gguf",
                modelFamily = "qwen_image_edit",
                modelVariant = "2511",
                prompt = "change the sky to sunset",
                outputPath = "/tmp/out.png",
                initImage = "/tmp/ref.png",
                llmPath = "/models/qwen2_5_vl.gguf",
                qwenImageZeroCondT = true
            ),
            binaryCapabilities = SdBinaryCapabilities(
                supportedFlags = baseImageFlags + setOf("--diffusion-model", "--llm", "--qwen-image-zero-cond-t", "-r")
            )
        )

        assertTrue(args.contains("--qwen-image-zero-cond-t"))
        assertFalse(args.contains("--model-args"))
    }

    @Test
    fun `chroma disable dit mask uses model args`() {
        val args = buildSdCommandArgs(
            SDConfig(
                mode = SDMode.TXT2IMG,
                modelPath = "/models/chroma.gguf",
                modelFamily = "chroma",
                prompt = "a glowing forest",
                outputPath = "/tmp/out.png",
                vaePath = "/models/chroma-vae.safetensors",
                t5xxlPath = "/models/t5xxl.gguf",
                chromaDisableDitMask = true
            ),
            binaryCapabilities = SdBinaryCapabilities(
                supportedFlags = baseImageFlags + setOf("--diffusion-model", "--vae", "--t5xxl", "--model-args")
            )
        )

        assertOption(args, "--model-args", "chroma_use_dit_mask=false")
        assertFalse(args.contains("--chroma-disable-dit-mask"))
    }

    @Test
    fun `chroma disable dit mask retains legacy flag for older advertised binary`() {
        val args = buildSdCommandArgs(
            SDConfig(
                mode = SDMode.TXT2IMG,
                modelPath = "/models/chroma.gguf",
                modelFamily = "chroma",
                prompt = "a glowing forest",
                outputPath = "/tmp/out.png",
                vaePath = "/models/chroma-vae.safetensors",
                t5xxlPath = "/models/t5xxl.gguf",
                chromaDisableDitMask = true
            ),
            binaryCapabilities = SdBinaryCapabilities(
                supportedFlags = baseImageFlags + setOf("--diffusion-model", "--vae", "--t5xxl", "--chroma-disable-dit-mask")
            )
        )

        assertTrue(args.contains("--chroma-disable-dit-mask"))
        assertFalse(args.contains("--model-args"))
    }

    @Test
    fun `sdxl photomaker v2 runs as a DGL script with the user embedding`() {
        val config = SDConfig(
            mode = SDMode.TXT2IMG,
            modelPath = "/models/sdxl.safetensors",
            modelFamily = "checkpoint",
            modelVariant = "sdxl",
            prompt = "portrait photo",
            outputPath = "/tmp/out.png",
            seed = 3,
            photoMakerPath = "/models/photomaker-v2.safetensors",
            photoMakerIdImagesDir = "/ids",
            photoMakerIdEmbeddingPath = "/ids/id_embeds.npy"
        )
        assertThrows(SdDglRequiredException::class.java) { buildSdCommandArgs(config) }
        val job = requireNotNull(planSdLaunch(config, null, SdBinaryCapabilities.ALLOW_ALL).dglJob)
        assertEquals(SdDglFeature.PHOTOMAKER, job.feature)
        assertTrue(job.script.contains("embedding_path = \"/ids/id_embeds.npy\""))
        assertTrue(job.script.contains("photomaker::encode_images(photomaker, images, id_embedding = identity)"))
        assertTrue(job.script.contains("conv_scale = 0.03125"))
    }

    @Test
    fun `photomaker v1 and a missing embedding are typed unsupported errors`() {
        val config = SDConfig(
            mode = SDMode.TXT2IMG,
            modelPath = "/models/sdxl.safetensors",
            modelFamily = "checkpoint",
            modelVariant = "sdxl",
            prompt = "portrait photo",
            outputPath = "/tmp/out.png",
            seed = 3,
            photoMakerIdImagesDir = "/ids"
        )
        val v1 = assertThrows(SdDglUnsupportedException::class.java) {
            planSdLaunch(config.copy(photoMakerPath = "/models/photomaker-v1.bin"), null)
        }
        assertEquals(SdDglUnsupportedReason.PHOTOMAKER_V1, v1.reason)
        val noEmbedding = assertThrows(SdDglUnsupportedException::class.java) {
            planSdLaunch(config.copy(photoMakerPath = "/models/photomaker-v2.safetensors"), null)
        }
        assertEquals(SdDglUnsupportedReason.PHOTOMAKER_EMBEDDING_REQUIRED, noEmbedding.reason)
    }

    @Test
    fun `missing required components are structured preflight blockers`() {
        val pipeline = resolveSdPipeline(
            SDConfig(
                mode = SDMode.TXT2IMG,
                modelPath = "/models/sd3.gguf",
                modelFamily = "sd3",
                modelLayout = SdMainLayout.STANDALONE_DIFFUSION,
                prompt = "a city",
                outputPath = "/tmp/out.png"
            )
        )

        assertFalse(pipeline.isValid)
        assertTrue(pipeline.blockingIssues.any { it.code == SdPipelineIssueCode.MISSING_VAE })
        assertTrue(pipeline.blockingIssues.count { it.code == SdPipelineIssueCode.MISSING_COMPONENT } >= 3)
    }

    @Test
    fun `capability parsing retains short and long flags plus native modes`() {
        val caps = parseSdBinaryCapabilities(
            """
            Usage: sd -M dgl [options]
            Modes: img_gen, dgl, upscale
              --diffusion-model FILE
              --llm FILE
              --llm_vision FILE
              --clip_g FILE
              --script FILE
              --model-args key=value
              --auto-fit on|off (default: on)
              -r FILE
            """.trimIndent()
        )

        assertTrue(caps.supports("--diffusion-model"))
        assertTrue(caps.supports("--llm"))
        assertTrue(caps.supports("--clip_g"))
        assertTrue(caps.supports("--script"))
        assertTrue(caps.supports("--model-args"))
        assertTrue(caps.supports("--auto-fit"))
        assertTrue(caps.autoFitRequiresValue)
        assertTrue(caps.supports("-r"))
        assertTrue(caps.supportsMode("dgl"))
        assertFalse(caps.supportsMode("adetailer"))
        assertTrue(caps.supportsMode("IMG_GEN"))
        assertFalse(caps.supportsMode("not_a_native_mode"))
    }

    @Test
    fun `capability parsing does not borrow auto fit syntax from the next option`() {
        val caps = parseSdBinaryCapabilities(
            """
              --auto-fit legacy boolean placement
              --type on|off (default: model type)
            """.trimIndent()
        )

        assertTrue(caps.supports("--auto-fit"))
        assertFalse(caps.autoFitRequiresValue)
    }

    @Test
    fun `vae tile size help in image pixels scales stored latent units`() {
        val newHelp = parseSdBinaryCapabilities(
            """
              --vae-tile-size WxH
                  tile size for vae encode and decode in image
                  pixels, format [W]x[H] or [S] (default: 256x256; requires --vae-tiling)
              --vae-relative-tile-size WxH
                  relative tile size for vae encode and decode
            """.trimIndent()
        )
        val oldHelp = parseSdBinaryCapabilities(
            """
              --vae-tile-size X[xY]  tile size for vae tiling in latent units, not image pixels, format [X]x[Y] (default: 32x32)
              --vae-relative-tile-size X[xY]
            """.trimIndent()
        )

        assertTrue(newHelp.vaeTileSizeInImagePixels)
        assertFalse(oldHelp.vaeTileSizeInImagePixels)
        assertEquals("256x192", sdVaeTileSizeForBinary("32x24", newHelp))
        assertEquals("256", sdVaeTileSizeForBinary("32", newHelp))
        assertEquals("32x24", sdVaeTileSizeForBinary("32x24", oldHelp))
        assertEquals("256x192", sdVaeTileSizeForBinary("32x24", null))
        assertEquals("abc", sdVaeTileSizeForBinary("abc", newHelp))
    }

    @Test
    fun `flash attention and conv direct are explicit only for binaries that list the new options`() {
        val newCaps = parseSdBinaryCapabilities(
            """
              -m, --model  -p, --prompt  -o, --output  -s, --seed  -W, --width  -H, --height  -M, --mode img_gen txt2img
              --steps  --cfg-scale  --sampling-method
              --flash-attn on|off|auto
              --conv-direct on|off|auto
              --diffusion-fa  deprecated; use --flash-attn off,diffusion=on
              --diffusion-conv-direct  deprecated
            """.trimIndent()
        )
        val oldCaps = parseSdBinaryCapabilities(
            """
              -m, --model  -p, --prompt  -o, --output  -s, --seed  -W, --width  -H, --height  -M, --mode img_gen txt2img
              --steps  --cfg-scale  --sampling-method
              --diffusion-fa  use flash attention in the diffusion model only
              --diffusion-conv-direct  use ggml_conv2d_direct in the diffusion model
              --vae-conv-direct  use direct convs in the vae model
            """.trimIndent()
        )
        assertTrue(sdUsesModuleAccelerationFlags(newCaps))
        assertFalse(sdUsesModuleAccelerationFlags(oldCaps))
        assertFalse(sdUsesModuleAccelerationFlags(null))

        fun config(fa: Boolean, conv: Boolean, vae: Boolean) = SDConfig(
            mode = SDMode.TXT2IMG,
            modelPath = "/models/sd15.safetensors",
            modelFamily = "checkpoint",
            modelVariant = "sd1",
            prompt = "a clear lake",
            outputPath = "/tmp/out.png",
            diffusionFa = fa,
            diffusionConvDirect = conv,
            vaeConvDirect = vae
        )

        val offArgs = buildSdCommandArgs(config(false, false, false), binaryCapabilities = newCaps)
        assertEquals("off", offArgs[offArgs.indexOf("--flash-attn") + 1])
        assertEquals("off", offArgs[offArgs.indexOf("--conv-direct") + 1])
        assertFalse(offArgs.contains("--diffusion-fa"))

        val onArgs = buildSdCommandArgs(config(true, true, true), binaryCapabilities = newCaps)
        assertEquals("off,diffusion=on", onArgs[onArgs.indexOf("--flash-attn") + 1])
        assertEquals("off,diffusion=on,controlnet=on,vae=on", onArgs[onArgs.indexOf("--conv-direct") + 1])
        assertFalse(onArgs.contains("--vae-conv-direct"))

        val legacy = buildSdCommandArgs(config(false, false, false), binaryCapabilities = oldCaps)
        assertFalse(legacy.contains("--flash-attn"))
        assertFalse(legacy.contains("--conv-direct"))
        val legacyOn = buildSdCommandArgs(config(true, true, true), binaryCapabilities = oldCaps)
        assertTrue(legacyOn.contains("--diffusion-fa"))
        assertTrue(legacyOn.contains("--vae-conv-direct"))
    }

    @Test(expected = SdUnsupportedModesException::class)
    fun `dedicated ADetailer mode requires the dgl mode`() {
        val detector = File.createTempFile("detector", ".safetensors")
        try {
            val header = """{"__metadata__":{"yolov8.variant":"detect"},"model.0.conv.weight":{},"model.22.cv2.0.2.weight":{},"model.22.cv3.0.2.weight":{}}"""
            detector.outputStream().use { output ->
                output.write(
                    ByteBuffer.allocate(Long.SIZE_BYTES)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .putLong(header.toByteArray().size.toLong())
                        .array()
                )
                output.write(header.toByteArray())
                output.write(byteArrayOf(0, 0))
            }
            planSdLaunch(
                SDConfig(
                    mode = SDMode.ADETAILER,
                    modelPath = "/models/sd15.gguf",
                    prompt = "portrait",
                    outputPath = "/tmp/out.png",
                    seed = 1,
                    adetailer = SdADetailerConfig(modelPath = detector.absolutePath)
                ),
                null,
                SdBinaryCapabilities(
                    supportedFlags = baseImageFlags,
                    supportedModes = setOf("img_gen")
                )
            )
        } finally {
            detector.delete()
        }
    }

    @Test
    fun `lora apply mode is included when selected`() {
        val args = buildSdCommandArgs(
            SDConfig(
                mode = SDMode.TXT2IMG,
                modelPath = "/models/base.safetensors",
                modelFamily = "checkpoint",
                prompt = "stylized portrait",
                outputPath = "/tmp/out.png",
                loraPath = "/models/style.safetensors",
                loraStrength = 0.8f,
                loraApplyMode = SdLoraApplyMode.AT_RUNTIME
            )
        )

        assertTrue(args.contains("--lora-apply-mode"))
        assertTrue(args.contains(SdLoraApplyMode.AT_RUNTIME.cliName))
        assertFalse(args.contains("--lora"))
        assertTrue(args.contains("--lora-model-dir"))
        val promptIndex = args.indexOf("-p")
        assertTrue(promptIndex >= 0)
        assertTrue(args[promptIndex + 1].contains("<lora:style:0.8>"))
    }

    @Test
    fun `textual inversion uses embedding directory and prompt token`() {
        val args = buildSdCommandArgs(
            SDConfig(
                mode = SDMode.TXT2IMG,
                modelPath = "/models/base.safetensors",
                modelFamily = "checkpoint",
                prompt = "portrait",
                outputPath = "/tmp/out.png",
                textualInversionPath = "/models/embeddings/charcoal.pt"
            )
        )

        val directoryIndex = args.indexOf("--embd-dir")
        assertTrue(directoryIndex >= 0)
        assertEquals("/models/embeddings", args[directoryIndex + 1])
        val promptIndex = args.indexOf("-p")
        assertTrue(promptIndex >= 0)
        assertEquals("charcoal portrait", args[promptIndex + 1])
    }

    @Test
    fun `upscale mode uses dedicated upscale flags and input image`() {
        val args = buildSdCommandArgs(
            SDConfig(
                mode = SDMode.UPSCALE,
                modelPath = "/models/realesrgan-x4.bin",
                prompt = "",
                outputPath = "/tmp/out.png",
                initImage = "/tmp/input.png",
                upscaleModel = "/models/realesrgan-x4.bin",
                upscaleRepeats = 3,
                threads = 6
            )
        )

        assertTrue(args.contains("-M"))
        assertTrue(args.contains("upscale"))
        assertTrue(args.contains("--upscale-model"))
        assertTrue(args.contains("/models/realesrgan-x4.bin"))
        assertTrue(args.contains("--upscale-repeats"))
        assertTrue(args.contains("3"))
        assertTrue(args.contains("-i"))
        assertTrue(args.contains("/tmp/input.png"))
    }

    @Test
    fun `dedicated upscale builder emits the expected standalone command`() {
        val args = buildSdUpscaleCommandArgs(
            SDUpscaleConfig(
                modelPath = "/models/realesrgan-x4.bin",
                inputImagePath = "/tmp/input.png",
                outputPath = "/tmp/out.png",
                upscaleRepeats = 2,
                threads = 4
            )
        )

        assertTrue(args.contains("-M"))
        assertTrue(args.contains("upscale"))
        assertTrue(args.contains("--upscale-model"))
        assertTrue(args.contains("/models/realesrgan-x4.bin"))
        assertTrue(args.contains("--upscale-repeats"))
        assertTrue(args.contains("2"))
        assertTrue(args.contains("-i"))
        assertTrue(args.contains("/tmp/input.png"))
        assertTrue(args.contains("-t"))
        assertTrue(args.contains("4"))
        assertOption(args, "--auto-fit", "off")
        assertFalse(args.contains("-p"))
    }

    @Test
    fun `local backend defaults do not emit backend flags`() {
        val args = buildSdCommandArgs(
            SDConfig(
                mode = SDMode.TXT2IMG,
                modelPath = "/models/sd15.safetensors",
                modelFamily = "checkpoint",
                prompt = "a quiet pier",
                outputPath = "/tmp/out.png"
            )
        )

        assertFalse(args.contains("--backend"))
        assertFalse(args.contains("--params-backend"))
        assertFalse(args.contains("--max-vram"))
        assertOption(args, "--auto-fit", "off")
    }

    @Test
    fun `local disk params cpu runtime and cpu ram budget emit stable diffusion backend flags`() {
        val args = buildSdCommandArgs(
            SDConfig(
                mode = SDMode.TXT2IMG,
                modelPath = "/models/sd15.safetensors",
                modelFamily = "checkpoint",
                prompt = "a low memory render",
                outputPath = "/tmp/out.png",
                sdParamsBackendMode = "disk",
                sdRuntimeBackendMode = "cpu",
                maxVramCpuGiB = "4"
            )
        )

        assertOption(args, "--params-backend", "disk")
        assertOption(args, "--backend", "cpu")
        assertOption(args, "--max-vram", "cpu=4")
        assertOption(args, "--auto-fit", "off")
        assertFalse(args.windowed(2).any { it == listOf("--backend", "disk") })
    }

    @Test
    fun `local per module params profile is normalized into one upstream flag`() {
        val args = buildSdCommandArgs(
            SDConfig(
                mode = SDMode.TXT2IMG,
                modelPath = "/models/sd3.safetensors",
                modelFamily = "sd3",
                modelLayout = SdMainLayout.STANDALONE_DIFFUSION,
                prompt = "a low memory render",
                outputPath = "/tmp/out.png",
                vaePath = "/models/sd3-vae.safetensors",
                clipLPath = "/models/clip-l.safetensors",
                clipGPath = "/models/clip-g.safetensors",
                t5xxlPath = "/models/t5xxl.gguf",
                sdParamsBackendSpec = "vae=disk,te=disk,diffusion=disk"
            ),
            SdBinaryCapabilities.ALLOW_ALL
        )

        assertOption(args, "--params-backend", "diffusion=disk,te=disk,vae=disk")
    }

    @Test
    fun `cpu ram budget is suppressed for experimental accelerator binaries`() {
        assertEquals(
            "",
            effectiveSdMaxVramCpuGiBForBinary(
                File("/native/libsd_snapdragon_vulkan.so"),
                "8"
            )
        )
        assertEquals(
            "8",
            effectiveSdMaxVramCpuGiBForBinary(
                File("/native/libsd_dotprod.so"),
                "8"
            )
        )
    }

    @Test
    fun `distributed image commands ignore local backend preferences`() {
        val args = buildSdCommandArgs(
            SDConfig(
                mode = SDMode.TXT2IMG,
                modelPath = "/models/sd15.safetensors",
                modelFamily = "checkpoint",
                prompt = "distributed render",
                outputPath = "/tmp/out.png",
                sdParamsBackendMode = "disk",
                sdRuntimeBackendMode = "cpu",
                maxVramCpuGiB = "4",
                distributedRuntime = SdDistributedRuntimeConfig(
                    enabled = true,
                    rpcServers = "127.0.0.1:9090",
                    placementMode = SdDistributedPlacementMode.MANUAL,
                    backendSpec = "RPC,CPU",
                    paramsBackendSpec = "RPC,CPU"
                )
            )
        )

        assertFalse(args.windowed(2).any { it == listOf("--backend", "cpu") })
        assertFalse(args.windowed(2).any { it == listOf("--params-backend", "disk") })
        assertFalse(args.windowed(2).any { it == listOf("--max-vram", "cpu=4") })
        assertTrue(args.contains("--rpc-servers"))
        assertOption(args, "--auto-fit", "off")
    }

    @Test
    fun `local backend flags skip unsupported binary capabilities`() {
        val args = buildSdCommandArgs(
            SDConfig(
                mode = SDMode.TXT2IMG,
                modelPath = "/models/sd15.safetensors",
                modelFamily = "checkpoint",
                prompt = "a small phone",
                outputPath = "/tmp/out.png",
                sdParamsBackendMode = "disk",
                sdRuntimeBackendMode = "cpu",
                maxVramCpuGiB = "3"
            ),
            binaryCapabilities = SdBinaryCapabilities(
                supportedFlags = baseImageFlags + setOf("--max-vram")
            )
        )

        assertFalse(args.contains("--backend"))
        assertFalse(args.contains("--params-backend"))
        assertOption(args, "--max-vram", "cpu=3")
    }

    @Test
    fun `upscale builder emits local backend flags`() {
        val args = buildSdUpscaleCommandArgs(
            SDUpscaleConfig(
                modelPath = "/models/realesrgan-x4.bin",
                inputImagePath = "/tmp/input.png",
                outputPath = "/tmp/out.png",
                sdParamsBackendMode = "disk",
                sdRuntimeBackendMode = "cpu",
                maxVramCpuGiB = "2.5"
            )
        )

        assertOption(args, "--params-backend", "disk")
        assertOption(args, "--backend", "cpu")
        assertOption(args, "--max-vram", "cpu=2.5")
        assertOption(args, "--auto-fit", "off")
        assertFalse(args.windowed(2).any { it == listOf("--backend", "disk") })
    }

    @Test
    fun `distributed upscale commands ignore local backend preferences`() {
        val args = buildSdUpscaleCommandArgs(
            SDUpscaleConfig(
                modelPath = "/models/realesrgan-x4.bin",
                inputImagePath = "/tmp/input.png",
                outputPath = "/tmp/out.png",
                sdParamsBackendMode = "disk",
                sdRuntimeBackendMode = "cpu",
                maxVramCpuGiB = "2.5",
                distributedRuntime = SdDistributedRuntimeConfig(
                    enabled = true,
                    rpcServers = "127.0.0.1:9090",
                    placementMode = SdDistributedPlacementMode.MANUAL,
                    backendSpec = "RPC,CPU",
                    paramsBackendSpec = "RPC,CPU"
                )
            )
        )

        assertFalse(args.windowed(2).any { it == listOf("--backend", "cpu") })
        assertFalse(args.windowed(2).any { it == listOf("--params-backend", "disk") })
        assertFalse(args.windowed(2).any { it == listOf("--max-vram", "cpu=2.5") })
        assertTrue(args.contains("--rpc-servers"))
        assertOption(args, "--auto-fit", "off")
    }

    @Test
    fun `video metadata round trip preserves local backend settings`() {
        val metadata = GeneratedVideoMetadata(
            mode = VideoGenerationMode.TXT2VID.folderName,
            prompt = "animated toolbox",
            diffusionModelPath = "/models/video.gguf",
            diffusionModelName = "video.gguf",
            vaeEnabled = false,
            vaePath = null,
            vaeName = null,
            t5xxlEnabled = false,
            t5xxlPath = null,
            t5xxlName = null,
            initImagePath = null,
            videoFrames = 8,
            fps = 5,
            width = 480,
            height = 832,
            steps = 18,
            cfgScale = 6.0f,
            flowShift = null,
            samplingMethod = SamplingMethod.EULER,
            scheduler = SdScheduler.EXPONENTIAL,
            cacheMode = null,
            cacheOption = "",
            scmMask = "",
            scmPolicy = null,
            threads = -1,
            vaeTiling = true,
            vaeTileSize = "24x24",
            diffusionFa = true,
            mmap = true,
            sdParamsBackendMode = "disk",
            sdRuntimeBackendMode = "cpu",
            maxVramCpuGiB = "6",
            distributedRuntime = SdDistributedRuntimeConfig(),
            createdAt = 123L,
            aviPath = "/tmp/out.avi",
            mp4Path = "/tmp/out.mp4",
            metadataPath = "/tmp/out.json"
        )

        val restored = GeneratedVideoMetadata.fromJson(metadata.toJson())

        assertEquals("disk", restored.sdParamsBackendMode)
        assertEquals("cpu", restored.sdRuntimeBackendMode)
        assertEquals("6", restored.maxVramCpuGiB)
        assertEquals(SdScheduler.EXPONENTIAL, restored.scheduler)
    }

    private fun assertOption(args: List<String>, flag: String, value: String) {
        val index = args.indexOf(flag)
        assertTrue("$flag should be present", index >= 0)
        assertEquals(value, args.getOrNull(index + 1))
    }

    private fun sdModel(
        filename: String,
        path: String,
        type: ModelType,
        family: String? = null,
        compatProfiles: String? = null
    ): ModelEntity = ModelEntity(
        filename = filename,
        path = path,
        sizeBytes = 1024L,
        type = type,
        repoId = "local/test",
        sdFamily = family,
        sdCompatProfiles = compatProfiles
    )
}
