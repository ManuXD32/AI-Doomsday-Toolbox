package com.example.llamadroid.service

import com.example.llamadroid.sd.SdVideoComponentPaths
import com.example.llamadroid.sd.dgl.SdDglFeature
import com.example.llamadroid.sd.dgl.SdDglRequiredException
import com.example.llamadroid.sd.dgl.SdDglUnsupportedException
import com.example.llamadroid.sd.dgl.SdDglUnsupportedReason
import com.example.llamadroid.sd.dgl.planVideoLaunch
import com.example.llamadroid.sd.dgl.sdVideoDglFeature
import com.example.llamadroid.sd.SdVideoFamily
import com.example.llamadroid.sd.SdVideoFamilyProfiles
import com.example.llamadroid.sd.SdVideoInputs
import com.example.llamadroid.sd.SdVideoOutputFormat
import com.example.llamadroid.sd.SdVideoPromptFormat
import com.example.llamadroid.sd.SdVideoWorkflow
import com.example.llamadroid.sd.SdLoraSpec
import com.example.llamadroid.sd.requiredRolesFor
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private val REMOVED_NATIVE_VIDEO_FLAGS = setOf(
    "--motion-module", "--ip-adapter", "--ip-adapter-image", "--ip-adapter-strength", "--slg-scale",
    "--skip-layers", "--skip-layer-start", "--skip-layer-end", "--high-noise-cfg-scale",
    "--high-noise-sampling-method", "--high-noise-guidance", "--high-noise-img-cfg-scale",
    "--high-noise-slg-scale", "--high-noise-skip-layers", "--high-noise-skip-layer-start",
    "--high-noise-skip-layer-end", "--high-noise-eta", "--increase-ref-index", "--ref-image-args"
)

class VideoCommandBuilderTest {

    @Test
    fun `invalid numbers fail before constructing a local or distributed command`() {
        val invalid = listOf(
            baseConfig().copy(width = 0), baseConfig().copy(fps = -1),
            baseConfig().copy(cfgScale = Float.NaN),
            baseConfig().copy(guidance = Float.POSITIVE_INFINITY),
            baseConfig().copy(highNoiseEta = Float.NEGATIVE_INFINITY),
            baseConfig().copy(hires = com.example.llamadroid.sd.SdVideoHiresConfig(
                enabled = true, denoisingStrength = Float.NaN
            ))
        )
        invalid.forEach { config ->
            listOf(false, true).forEach { distributed ->
                val error = runCatching {
                    buildVideoCommandArgs(config.copy(
                        distributedRuntime = config.distributedRuntime.copy(enabled = distributed)
                    ))
                }.exceptionOrNull()
                assertTrue(error is com.example.llamadroid.sd.SdVideoInputException)
                assertEquals(com.example.llamadroid.sd.SdVideoInputException.Code.INVALID_NUMERIC_VALUE,
                    (error as com.example.llamadroid.sd.SdVideoInputException).code)
            }
        }
    }

    @Test
    fun `inactive hires draft does not block the normal command`() {
        val args = buildVideoCommandArgs(baseConfig().copy(
            hires = com.example.llamadroid.sd.SdVideoHiresConfig(enabled = false, scale = Float.NaN)
        ))
        assertFalse(args.contains("--hires-scale"))
    }

    @Test
    fun `zero hires dimensions and steps preserve native automatic values`() {
        val args = buildVideoCommandArgs(baseConfig().copy(
            hires = com.example.llamadroid.sd.SdVideoHiresConfig(
                enabled = true, width = 0, height = 0, steps = 0, scale = 2f
            )
        ))
        assertEquals("0", args[args.indexOf("--hires-steps") + 1])
    }

    @Test
    fun `builder rejects still image frame count`() {
        val error = runCatching { buildVideoCommandArgs(baseConfig().copy(videoFrames = 1)) }
            .exceptionOrNull()

        assertTrue(error is com.example.llamadroid.sd.SdVideoInputException)
        assertEquals(
            com.example.llamadroid.sd.SdVideoInputException.Code.FRAMES_MUST_BE_VIDEO,
            (error as com.example.llamadroid.sd.SdVideoInputException).code
        )
    }

    @Test
    fun `native video options are emitted only when selected`() {
        val config = baseConfig().copy(
            videoComponents = SdVideoComponentPaths(
                diffusionModelPath = "/models/video.gguf",
                uncondDiffusionModelPath = "/models/uncond.gguf"
            ),
            imgCfgScale = 1.5f,
            guidance = 3.25f,
            eta = 0.1f,
            strength = 0.75f,
            moeBoundary = 0.875f,
            vaceStrength = 0.8f,
            vaeFormat = "wan",
            sigmas = "14.6,7.8,0",
            extraSampleArgs = "base_shift=0.5",
            extraTilingArgs = "temporal_tile_frames=4",
            circular = true,
            circularX = true,
            circularY = true,
            temporalTiling = true
        )

        val args = buildVideoCommandArgs(config)

        assertEquals("/models/uncond.gguf", args[args.indexOf("--uncond-diffusion-model") + 1])
        assertTrue(args.containsAll(listOf(
            "--img-cfg-scale", "--guidance", "--eta", "--strength",
            "--moe-boundary", "--vace-strength", "--vae-format",
            "--sigmas", "--extra-sample-args", "--extra-tiling-args",
            "--temporal-tiling", "--circular", "--circularx", "--circulary"
        )))
        // Removed upstream in master-1171: never emitted by the native builder.
        assertFalse(args.any { it in REMOVED_NATIVE_VIDEO_FLAGS })
    }

    @Test
    fun `features removed from the native CLI are refused natively and routed to DGL`() {
        val features = listOf(
            SdDglFeature.WAN to baseConfig().copy(slgScale = 2.5f, skipLayers = "[7,8,9]"),
            SdDglFeature.ANIMATEDIFF to baseConfig().copy(
                videoComponents = SdVideoComponentPaths(motionModulePath = "/models/mm.safetensors")
            ),
            SdDglFeature.REF_IMAGE to baseConfig().copy(increaseRefIndex = true),
            SdDglFeature.WAN to baseConfig().copy(highNoiseEta = 0.2f)
        )
        features.forEach { (feature, config) ->
            assertEquals(feature, sdVideoDglFeature(config))
            val error = assertThrows(SdDglRequiredException::class.java) { buildVideoCommandArgs(config) }
            assertEquals(feature, error.feature)
        }
        assertEquals(null, sdVideoDglFeature(baseConfig()))
        assertEquals(null, planVideoLaunch(baseConfig()).dglJob)
    }

    @Test
    fun `Wan 2 point 2 per pass guidance builds a split DGL script`() {
        val config = wanSplitConfig().copy(
            seed = 11L,
            highNoiseSteps = 8,
            highNoiseCfgScale = 3.5f,
            highNoiseSamplingMethod = SamplingMethod.DPM2,
            highNoiseEta = 0.2f,
            slgScale = 2.8f,
            skipLayers = "7,8,9",
            highNoiseSkipLayers = "[5,6]",
            highNoiseSlgScale = 1.5f,
            videoFrames = 33,
            fps = 16
        )
        val plan = planVideoLaunch(config, "/bin/sd-cli", SdBinaryCapabilities.ALLOW_ALL)
        val job = requireNotNull(plan.dglJob)
        assertEquals(2, job.expectedSamplingPasses)
        assertTrue(job.script.contains("high_cfg_scale = 3.5"))
        assertTrue(job.script.contains("high_method = \"dpm2\""))
        assertTrue(job.script.contains("skip_layers = [7, 8, 9]"))
        assertTrue(job.script.contains("skip_layers = [5, 6]"))
        assertTrue(job.script.contains("high_noise_steps = 8"))
        assertTrue(job.script.contains("seed = 11"))
        assertTrue(job.script.contains("output_path = \"/tmp/video.avi\""))
        val args = job.runArgs("/tmp/s.dgl")
        assertEquals(listOf("-M", "dgl", "--script", "/tmp/s.dgl"), args.take(4))
        assertFalse(args.any { it in REMOVED_NATIVE_VIDEO_FLAGS })
        assertEquals(listOf("-M", "dgl", "--script", "/tmp/s.dgl", "--check"), job.checkArgs("/tmp/s.dgl"))
    }

    @Test
    fun `DGL video routing rejects unsupported combinations with typed errors`() {
        val ref = assertThrows(SdDglUnsupportedException::class.java) {
            planVideoLaunch(wanSplitConfig().copy(increaseRefIndex = true))
        }
        assertEquals(SdDglUnsupportedReason.REF_IMAGE_OPTIONS, ref.reason)
        val vace = assertThrows(SdDglUnsupportedException::class.java) {
            planVideoLaunch(wanSplitConfig().copy(slgScale = 1f, skipLayers = "7", vaceStrength = 0.8f))
        }
        assertEquals(SdDglUnsupportedReason.FEATURE_COMBINATION, vace.reason)
        val preset = assertThrows(SdDglUnsupportedException::class.java) {
            planVideoLaunch(wanSplitConfig().copy(slgScale = 1f, skipLayers = "7", sigmas = "preset-name"))
        }
        assertEquals(SdDglUnsupportedReason.FEATURE_COMBINATION, preset.reason)
        val noDgl = assertThrows(SdUnsupportedModesException::class.java) {
            planVideoLaunch(
                wanSplitConfig().copy(slgScale = 1f, skipLayers = "7"),
                "/bin/sd-cli",
                SdBinaryCapabilities(setOf("-M"), supportedModes = setOf("vid_gen"))
            )
        }
        assertEquals(listOf("dgl"), noDgl.modes)
    }

    @Test
    fun `sigmas cache circular and extra args carry into the DGL script`() {
        val job = requireNotNull(
            planVideoLaunch(
                wanSplitConfig().copy(
                    slgScale = 1f, skipLayers = "7", sigmas = "[1.0, 0.5, 0.0]",
                    cacheMode = SdCacheMode.EASYCACHE, cacheOption = "threshold=0.2",
                    circularX = true, extraSampleArgs = "a=1", vaeTiling = true, extraTilingArgs = "temporal_tile_frames=4"
                )
            ).dglJob
        )
        assertTrue(job.script.contains("custom_sigmas = [1.0, 0.5, 0.0]"))
        assertTrue(job.script.contains("cache(mode = \"easycache\", reuse_threshold = 0.2)"))
        assertTrue(job.script.contains("circular_x = true"))
        assertTrue(job.script.contains("extra_args = \"a=1\""))
        assertTrue(job.script.contains("extra_args = \"temporal_tile_frames=4\""))
    }

    @Test
    fun `random seed is made explicit for native and DGL video launches`() {
        val args = buildVideoCommandArgs(baseConfig().copy(seed = -1L))
        val seed = args[args.indexOf("--seed") + 1].toLong()
        assertTrue(seed >= 0)
        val job = requireNotNull(planVideoLaunch(wanSplitConfig().copy(seed = -1L, slgScale = 1f, skipLayers = "7")).dglJob)
        assertTrue(Regex("(?m)^    seed = \\d+$").containsMatchIn(job.script))
    }

    @Test
    fun `AnimateDiff always runs as a DGL script with its motion module`() {
        val config = baseConfig().copy(
            videoFamily = SdVideoFamily.ANIMATEDIFF,
            workflow = SdVideoWorkflow.TEXT_TO_VIDEO,
            videoComponents = SdVideoComponentPaths(
                fullModelPath = "/models/rv.safetensors",
                diffusionModelPath = "/models/rv.safetensors",
                motionModulePath = "/models/mm_sd15_v3.safetensors"
            ),
            videoFrames = 16,
            fps = 8,
            seed = 4L
        )
        val job = requireNotNull(planVideoLaunch(config).dglJob)
        assertEquals(SdDglFeature.ANIMATEDIFF, job.feature)
        assertTrue(job.script.contains("animatediff::load(model_path"))
        assertTrue(job.script.contains("model_path = \"/models/mm_sd15_v3.safetensors\""))
        assertTrue(job.script.contains("frames = 16"))
    }

    @Test
    fun `native list and key value options reject malformed values`() {
        val listError = runCatching {
            buildVideoCommandArgs(baseConfig().copy(skipLayers = "7,x"))
        }.exceptionOrNull()
        val keyValueError = runCatching {
            buildVideoCommandArgs(baseConfig().copy(extraSampleArgs = "not-a-pair"))
        }.exceptionOrNull()

        assertTrue(listError is com.example.llamadroid.sd.SdVideoInputException)
        assertTrue(keyValueError is IllegalArgumentException)
    }

    @Test
    fun `LingBot emits TAE seed and caption JSON`() {
        val config = baseConfig().copy(
            prompt = "a paper boat on a quiet lake",
            videoFamily = SdVideoFamily.LINGBOT_VIDEO,
            videoVariant = "dense_1.3b",
            workflow = SdVideoWorkflow.TEXT_TO_VIDEO,
            videoComponents = SdVideoComponentPaths(
                diffusionModelPath = "/models/lingbot.safetensors",
                llmPath = "/models/qwen3-vl.gguf",
                taePath = "/models/taew2_1.safetensors"
            ),
            useTae = true,
            videoFrames = 9,
            fps = 4,
            width = 256,
            height = 144,
            steps = 12,
            cfgScale = 3.0f,
            flowShift = 3.0f,
            seed = 42L,
            threads = 4,
            diffusionFa = false,
            mmap = false
        )

        val args = buildVideoCommandArgs(config)
        val prompt = args[args.indexOf("--prompt") + 1]

        assertEquals("vid_gen", args[args.indexOf("-M") + 1])
        assertEquals("/models/taew2_1.safetensors", args[args.indexOf("--tae") + 1])
        assertFalse(args.contains("--vae"))
        assertEquals("42", args[args.indexOf("--seed") + 1])
        assertTrue(prompt.contains("caption"))
        assertEquals(
            "a paper boat on a quiet lake",
            JSONObject(prompt).getJSONObject("caption").getString("comprehensive_description")
        )
    }

    @Test
    fun `Wan first-last workflow requires clip vision and high-noise controls`() {
        val config = baseConfig().copy(
            videoFamily = SdVideoFamily.WAN,
            workflow = SdVideoWorkflow.FIRST_LAST_FRAME,
            videoComponents = SdVideoComponentPaths(
                diffusionModelPath = "/models/wan-low.gguf",
                highNoiseDiffusionModelPath = "/models/wan-high.gguf",
                t5xxlPath = "/models/umt5.gguf",
                vaePath = "/models/wan-vae.safetensors",
                clipVisionPath = "/models/clip-vision.safetensors"
            ),
            videoInputs = SdVideoInputs(
                initImagePath = "/inputs/start.png",
                endImagePath = "/inputs/end.png"
            ),
            highNoiseSteps = 8,
            flowShift = 3.0f,
            diffusionFa = false,
            mmap = false
        )

        val args = buildVideoCommandArgs(config)

        assertEquals("/models/wan-high.gguf", args[args.indexOf("--high-noise-diffusion-model") + 1])
        assertEquals("8", args[args.indexOf("--high-noise-steps") + 1])
        assertEquals("/inputs/start.png", args[args.indexOf("--init-img") + 1])
        assertEquals("/inputs/end.png", args[args.indexOf("--end-img") + 1])
        assertTrue(args.contains("--clip_vision"))
    }

    @Test
    fun `binary capability gating reports typed decoder and mode requirements`() {
        val config = baseConfig().copy(
            videoFamily = SdVideoFamily.LINGBOT_VIDEO,
            videoComponents = SdVideoComponentPaths(
                diffusionModelPath = "/models/lingbot.safetensors",
                llmPath = "/models/qwen3-vl.gguf",
                taePath = "/models/tae.safetensors"
            ),
            useTae = true,
            diffusionFa = false,
            mmap = false
        )

        val flags = runCatching {
            buildVideoCommandArgs(
                config,
                binaryCapabilities = SdBinaryCapabilities(
                    supportedFlags = emptySet(),
                    supportedModes = emptySet()
                )
            )
        }.exceptionOrNull()

        assertTrue(flags is SdUnsupportedFlagsException)
        assertTrue((flags as SdUnsupportedFlagsException).flags.contains("--tae"))

        val mode = runCatching {
            buildVideoCommandArgs(
                config,
                binaryCapabilities = SdBinaryCapabilities(
                    supportedFlags = setOf("-M", "--diffusion-model", "--llm", "--tae"),
                    supportedModes = emptySet()
                )
            )
        }.exceptionOrNull()
        assertTrue(mode is SdUnsupportedModesException)
        assertTrue((mode as SdUnsupportedModesException).modes.contains("vid_gen"))
    }

    @Test
    fun `active same basename loras use absolute tokens and one native directory`() {
        val config = baseConfig().copy(
            loras = listOf(
                SdLoraSpec("/models/low/shared.safetensors", strength = 0.5f)
            ),
            highNoiseLoras = listOf(
                SdLoraSpec("/models/high/shared.safetensors", strength = 0.75f)
            )
        )

        val args = buildVideoCommandArgs(config)
        val prompt = args[args.indexOf("--prompt") + 1]

        assertEquals(1, args.count { it == "--lora-model-dir" })
        assertTrue(prompt.indexOf("/models/low/shared.safetensors") >= 0)
        assertTrue(prompt.indexOf("|high_noise|/models/high/shared.safetensors") >= 0)
        assertTrue(
            prompt.indexOf("/models/low/shared.safetensors") <
                prompt.indexOf("|high_noise|/models/high/shared.safetensors")
        )
    }

    @Test
    fun `reference video audio may omit a trailing soundtrack`() {
        val config = baseConfig().copy(
            videoInputs = SdVideoInputs(
                referenceVideos = listOf("/inputs/frames-0", "/inputs/frames-1"),
                referenceVideoAudios = listOf("/inputs/track-0.wav")
            )
        )

        val args = buildVideoCommandArgs(config)

        assertEquals(2, args.count { it == "--ref-video" })
        assertEquals(1, args.count { it == "--ref-video-audio" })
    }

    @Test
    fun `MiniMax references reject first or last keyframes`() {
        val error = runCatching {
            buildVideoCommandArgs(
                baseConfig().copy(
                    videoFamily = SdVideoFamily.MINIMAX_H3,
                    videoComponents = SdVideoComponentPaths(
                        diffusionModelPath = "/models/minimax.gguf",
                        llmPath = "/models/qwen.gguf",
                        vaePath = "/models/video-vae.safetensors"
                    ),
                    videoInputs = SdVideoInputs(
                        initImagePath = "/inputs/start.png",
                        referenceVideos = listOf("/inputs/reference-frames")
                    )
                )
            )
        }.exceptionOrNull()

        assertTrue(error is com.example.llamadroid.sd.SdVideoInputException)
        assertEquals(
            com.example.llamadroid.sd.SdVideoInputException.Code.MINIMAX_REFERENCES_CONFLICT_WITH_KEYFRAMES,
            (error as com.example.llamadroid.sd.SdVideoInputException).code
        )
    }

    @Test
    fun `MiniMax rejects control video frames`() {
        val error = runCatching {
            buildVideoCommandArgs(
                baseConfig().copy(
                    videoFamily = SdVideoFamily.MINIMAX_H3,
                    videoComponents = SdVideoComponentPaths(
                        diffusionModelPath = "/models/minimax.gguf",
                        llmPath = "/models/qwen.gguf",
                        vaePath = "/models/video-vae.safetensors"
                    ),
                    videoInputs = SdVideoInputs(controlVideoPath = "/inputs/control-frames")
                )
            )
        }.exceptionOrNull()

        assertTrue(error is com.example.llamadroid.sd.SdVideoInputException)
        assertEquals(
            com.example.llamadroid.sd.SdVideoInputException.Code.MINIMAX_CONTROL_VIDEO_UNSUPPORTED,
            (error as com.example.llamadroid.sd.SdVideoInputException).code
        )
    }

    @Test
    fun `disabled missing lora is retained in config but absent from command`() {
        val config = baseConfig().copy(
            loras = listOf(SdLoraSpec("/missing/disabled.safetensors", enabled = false))
        )

        val args = buildVideoCommandArgs(config)
        val prompt = args[args.indexOf("--prompt") + 1]

        assertFalse(args.contains("--lora-model-dir"))
        assertFalse(prompt.contains("disabled.safetensors"))
    }

    @Test
    fun `SVD checkpoint role is retained but generation is blocked by pinned backend`() {
        val profile = SdVideoFamilyProfiles.resolve(SdVideoFamily.SVD)

        assertEquals(com.example.llamadroid.sd.SdVideoMainModelLayout.FULL_MODEL, profile.mainModelLayout)
        assertFalse(profile.nativeWorkflowSupported)

        val error = runCatching {
            buildVideoCommandArgs(
                baseConfig().copy(
                    mode = VideoGenerationMode.IMG2VID,
                    videoFamily = SdVideoFamily.SVD,
                    workflow = SdVideoWorkflow.IMAGE_TO_VIDEO,
                    videoComponents = SdVideoComponentPaths(
                        fullModelPath = "/models/svd.safetensors",
                        vaePath = "/models/svd-vae.safetensors"
                    ),
                    videoInputs = SdVideoInputs(initImagePath = "/inputs/start.png")
                )
            )
        }.exceptionOrNull()

        assertTrue(error is com.example.llamadroid.sd.SdVideoWorkflowException)
        assertEquals(
            com.example.llamadroid.sd.SdVideoWorkflowErrorCode.NATIVE_WORKFLOW_UNSUPPORTED,
            (error as com.example.llamadroid.sd.SdVideoWorkflowException).code
        )
    }

    @Test
    fun `Wan 2 point 2 I2V does not require Wan 2 point 1 clip vision`() {
        val profile = SdVideoFamilyProfiles.resolve(SdVideoFamily.WAN, "2.2_i2v_a14b")
        val result = profile.prerequisites(
            components = SdVideoComponentPaths(
                diffusionModelPath = "/models/wan-low.gguf",
                highNoiseDiffusionModelPath = "/models/wan-high.gguf",
                t5xxlPath = "/models/umt5.gguf",
                vaePath = "/models/wan-vae.safetensors"
            ),
            inputs = SdVideoInputs(initImagePath = "/inputs/start.png"),
            workflow = SdVideoWorkflow.IMAGE_TO_VIDEO
        )

        assertTrue(result.isSatisfied)
    }

    @Test
    fun `Wan 2 point 2 TI2V does not require high noise model`() {
        val profile = SdVideoFamilyProfiles.resolve(SdVideoFamily.WAN, "2.2_ti2v_5b")

        assertFalse(profile.requiredRolesFor(SdVideoWorkflow.TEXT_TO_VIDEO).contains(
            com.example.llamadroid.sd.SdVideoComponentRole.HIGH_NOISE_DIFFUSION_MODEL
        ))
    }

    @Test
    fun `runtime options JSON round trip preserves typed state including null audio`() {
        val original = VideoRuntimeOptions(
            videoFamily = SdVideoFamily.LTX_VIDEO,
            videoVariant = "2.5",
            workflow = SdVideoWorkflow.FIRST_LAST_FRAME,
            videoComponents = SdVideoComponentPaths(
                diffusionModelPath = "/models/ltx.gguf",
                llmPath = "/models/gemma.gguf",
                vaePath = "/models/ltx-vae.safetensors",
                audioVaePath = "/models/ltx-audio-vae.safetensors"
            ),
            videoInputs = SdVideoInputs(
                initImagePath = "/inputs/start.png",
                endImagePath = "/inputs/end.png",
                referenceAudios = listOf("/inputs/voice.wav")
            ),
            useTae = false,
            seed = 99L,
            highNoiseSteps = 4,
            highNoiseCfgScale = 3.0f,
            highNoiseSamplingMethod = SamplingMethod.DPM2,
            controlStrength = 0.6f,
            vaeTileOverlap = 0.25f,
            vaeRelativeTileSize = "0.5",
            hires = com.example.llamadroid.sd.SdVideoHiresConfig(enabled = true, steps = 4, scale = 2f),
            outputFormat = SdVideoOutputFormat.WEBM,
            audioCodec = null,
            imgCfgScale = 1.1f,
            guidance = 2.5f,
            slgScale = 0.7f,
            skipLayerStart = 0.01f,
            skipLayerEnd = 0.2f,
            skipLayers = "[7,8,9]",
            eta = 0.15f,
            strength = 0.8f,
            highNoiseImgCfgScale = 1.2f,
            highNoiseGuidance = 2.0f,
            highNoiseSlgScale = 0.5f,
            highNoiseSkipLayerStart = 0.02f,
            highNoiseSkipLayerEnd = 0.3f,
            highNoiseSkipLayers = "[5,6]",
            highNoiseEta = 0.2f,
            moeBoundary = 0.875f,
            vaceStrength = 0.9f,
            ipAdapterStrength = 0.8f,
            vaeFormat = "wan",
            sigmas = "14.6,7.8,0",
            refImageArgs = "preset=krea2_edit",
            extraSampleArgs = "base_shift=0.5",
            extraTilingArgs = "temporal_tile_frames=4",
            increaseRefIndex = true,
            disableAutoResizeRefImage = true,
            circular = true,
            circularX = true,
            circularY = true,
            temporalTiling = true,
            promptFormat = SdVideoPromptFormat.PLAIN,
            lingBotPromptJson = null
        )

        val restored = parseVideoRuntimeOptions(original.toJsonString())

        assertEquals(original, restored)
    }

    @Test
    fun `input prerequisite alternatives accept one MiniMax reference kind`() {
        val profile = SdVideoFamilyProfiles.MINIMAX_H3
        val result = profile.prerequisites(
            components = SdVideoComponentPaths(
                diffusionModelPath = "/models/minimax.gguf",
                llmPath = "/models/qwen.gguf",
                vaePath = "/models/video-vae.safetensors"
            ),
            inputs = SdVideoInputs(referenceVideos = listOf("/inputs/reference.mp4")),
            workflow = SdVideoWorkflow.REFERENCE_TO_AUDIO_VIDEO
        )

        assertTrue(result.isSatisfied)
    }

    @Test
    fun `LTX 2 point 5 profile does not require embedding connectors`() {
        val profile = SdVideoFamilyProfiles.resolve(SdVideoFamily.LTX_VIDEO, "2.5")

        assertFalse(profile.requiredRolesFor(SdVideoWorkflow.TEXT_TO_VIDEO).contains(
            com.example.llamadroid.sd.SdVideoComponentRole.EMBEDDINGS_CONNECTORS
        ))
    }

    private fun wanSplitConfig(): VideoGenerationConfig = baseConfig().copy(
        videoFamily = SdVideoFamily.WAN,
        workflow = SdVideoWorkflow.TEXT_TO_VIDEO,
        videoComponents = SdVideoComponentPaths(
            diffusionModelPath = "/models/wan-low.gguf",
            highNoiseDiffusionModelPath = "/models/wan-high.gguf",
            t5xxlPath = "/models/umt5.gguf",
            vaePath = "/models/wan-vae.safetensors"
        )
    )

    @Test
    fun staleLingBotFormatOnWanFamilyStaysPlainPrompt() {
        val config = wanSplitConfig().copy(
            promptFormat = SdVideoPromptFormat.LINGBOT_CAPTION_JSON,
            lingBotPromptJson = "{\"caption\":{}}"
        )
        assertEquals("test prompt", config.resolvedVideoPrompt())
        assertEquals("test prompt", buildVideoPrompt(config))
        val args = buildVideoCommandArgs(config.copy(negativePrompt = "blur"))
        assertEquals("test prompt", args[args.indexOf("--prompt") + 1])
        assertEquals("blur", args[args.indexOf("-n") + 1])
    }

    private fun baseConfig(): VideoGenerationConfig = VideoGenerationConfig(
        mode = VideoGenerationMode.TXT2VID,
        prompt = "test prompt",
        diffusionModelPath = "/models/video.gguf",
        outputAviPath = "/tmp/video.avi",
        outputMp4Path = "/tmp/video.mp4",
        metadataPath = "/tmp/video.json",
        samplingMethod = SamplingMethod.EULER,
        cacheMode = null,
        diffusionFa = true,
        mmap = true
    )
}
