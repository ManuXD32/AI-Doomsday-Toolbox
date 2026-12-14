package com.example.llamadroid.sd.dgl

/**
 * One request per script variant. The map keys are the golden file names
 * (`src/test/resources/sd/dgl/golden/<name>.dgl`); the same scripts are copied to `.tmp/sd-dgl-goldens/`
 * so a host `sd-cli -M dgl --check` run can validate every variant.
 */
object SdDglFixtures {
    private val sampling = SdDglSampling(seed = 42, steps = 20, cfgScale = 7.0, method = "euler_a", scheduler = "karras")
    private val sdxlSampling = sampling.copy(steps = 25, cfgScale = 6.0, method = "dpm++2m")
    private val local = SdDglPlacement(
        backendSpec = "te=cpu,diffusion=vulkan0,vae=cpu",
        paramsBackendSpec = "diffusion=disk,te=cpu",
        explicitAcceleration = true,
        diffusionFlashAttn = true,
        vaeConvDirect = true
    )
    private val distributed = SdDglPlacement(
        backendSpec = "diffusion=rpc0&cpu",
        splitModeSpec = "layer",
        explicitAcceleration = true
    )

    private fun sd15(
        placement: SdDglPlacement = SdDglPlacement(),
        slg: SdDglSlg? = null,
        loras: List<SdDglLora> = emptyList(),
        prompt: String = "a portrait, best quality"
    ) = SdDglImageBase(
        files = SdDglCheckpointFiles(weights = "/models/sd15.safetensors"),
        prompt = prompt,
        negativePrompt = "lowres, bad anatomy",
        width = 512,
        height = 512,
        sampling = sampling,
        outputPath = "/out/result.png",
        loras = loras,
        placement = placement,
        slg = slg
    )

    private val sdxl = SdDglImageBase(
        files = SdDglCheckpointFiles(weights = "/models/sdxl.safetensors", vae = "/models/sdxl_vae.safetensors"),
        prompt = "a portrait",
        negativePrompt = "",
        width = 1024,
        height = 1024,
        sampling = sdxlSampling,
        outputPath = "/out/result.png",
        vaeTiling = SdDglVaeTiling(256, 256, 0.5),
        vaeConvScale = 0.03125
    )

    private fun ip(variant: SdDglIpAdapterVariant, base: SdDglImageBase, adapter: String) = SdDglIpAdapterRequest(
        base = base,
        variant = variant,
        adapterPath = adapter,
        clipVisionPath = "/models/clip_vision_h.safetensors",
        imagePath = "/in/reference.png",
        strength = 0.8
    )

    private val adSettings = SdDglADetailerSettings(
        detectorPath = "/models/face_yolov8n.safetensors",
        detailPrompt = "portrait photo, detailed face",
        detailNegativePrompt = "",
        confidence = 0.3,
        topK = 4,
        padding = 32,
        maskBlur = 4,
        strength = 0.4,
        inpaintWidth = 512,
        inpaintHeight = 512,
        steps = 20,
        cfgScale = 7.0,
        method = "euler_a",
        scheduler = "karras"
    )

    private val animateBase = SdDglAnimateDiffRequest(
        files = SdDglCheckpointFiles(weights = "/models/realisticVision.safetensors"),
        motionModulePath = "/models/mm_sd15_v3.safetensors",
        prompt = "photo of coastline, rocks, storm weather",
        negativePrompt = "",
        width = 384,
        height = 384,
        frames = 16,
        fps = 8,
        sampling = SdDglSampling(42, 20, 8.0, "euler", "discrete"),
        outputPath = "/out/clip.avi",
        placement = SdDglPlacement(paramsBackendSpec = "cpu")
    )

    private val wanSampling = SdDglSampling(
        seed = 42, steps = 18, cfgScale = 3.5, method = "euler", scheduler = "discrete", flowShift = 3.0
    )
    private val wanBase = SdDglWanRequest(
        modelPath = "/models/Wan2.2-T2V-A14B-LowNoise-Q8_0.gguf",
        highNoiseModelPath = "/models/Wan2.2-T2V-A14B-HighNoise-Q8_0.gguf",
        textEncoderPath = "/models/umt5-xxl-encoder-Q8_0.gguf",
        vaePath = "/models/wan_2.1_vae.safetensors",
        prompt = "a lovely cat",
        negativePrompt = "blurry, static",
        width = 832,
        height = 480,
        frames = 33,
        fps = 16,
        sampling = wanSampling,
        outputPath = "/out/wan.avi",
        lowPass = SdDglWanPass(cfgScale = 3.5, method = "euler"),
        highNoiseSteps = 8,
        placement = SdDglPlacement(paramsBackendSpec = "cpu")
    )

    /** Every golden: name to script text. */
    fun scripts(): Map<String, String> = linkedMapOf(
        "ip_adapter_sd15" to SdDglScriptBuilder.ipAdapter(ip(SdDglIpAdapterVariant.SD15, sd15(), "/models/ip-adapter_sd15.safetensors")),
        "ip_adapter_sd15_plus_lora" to SdDglScriptBuilder.ipAdapter(
            ip(
                SdDglIpAdapterVariant.SD15_PLUS,
                sd15(loras = listOf(SdDglLora("/loras/style.safetensors", 0.7, "immediately"))),
                "/models/ip-adapter-plus_sd15.safetensors"
            )
        ),
        "ip_adapter_sdxl" to SdDglScriptBuilder.ipAdapter(ip(SdDglIpAdapterVariant.SDXL, sdxl, "/models/ip-adapter_sdxl_vit-h.safetensors")),
        "ip_adapter_sd15_local_placement" to SdDglScriptBuilder.ipAdapter(
            ip(SdDglIpAdapterVariant.SD15, sd15(placement = local), "/models/ip-adapter_sd15.safetensors")
        ),
        "ip_adapter_sd15_distributed" to SdDglScriptBuilder.ipAdapter(
            ip(SdDglIpAdapterVariant.SD15, sd15(placement = distributed), "/models/ip-adapter_sd15.safetensors")
        ),
        "photomaker_v2" to SdDglScriptBuilder.photoMaker(
            SdDglPhotoMakerRequest(
                base = sdxl,
                version = SdDglPhotoMakerVersion.V2,
                photoMakerPath = "/models/photomaker-v2.safetensors",
                idImagesDir = "/in/id_photos",
                idEmbeddingPath = "/in/id_embeds.npy",
                styleStrengthPercent = 20.0
            )
        ),
        "slg_image_sd15" to SdDglScriptBuilder.slgImage(
            SdDglSlgImageRequest(sd15(), SdDglSlg(2.5, listOf(7, 8, 9), 0.01, 0.2))
        ),
        "slg_image_sd3" to SdDglScriptBuilder.slgImage(
            SdDglSlgImageRequest(
                SdDglImageBase(
                    files = SdDglCheckpointFiles(
                        weights = "/models/sd3.5_medium.safetensors",
                        clipL = "/models/clip_l.safetensors",
                        clipG = "/models/clip_g.safetensors",
                        t5xxl = "/models/t5xxl_fp16.safetensors"
                    ),
                    prompt = "a lovely cat",
                    negativePrompt = "",
                    width = 1024,
                    height = 1024,
                    sampling = SdDglSampling(42, 30, 4.5, "euler", "discrete"),
                    outputPath = "/out/result.png",
                    family = "sd3"
                ),
                SdDglSlg(2.5, listOf(7, 8, 9))
            )
        ),
        "adetailer_generated" to SdDglScriptBuilder.adetailer(SdDglADetailerRequest(sd15(), adSettings)),
        "adetailer_existing_resized_detail_lora" to SdDglScriptBuilder.adetailer(
            SdDglADetailerRequest(
                base = sd15(),
                settings = adSettings.copy(detailNegativePrompt = "deformed face", steps = 24, method = "dpm++2m"),
                inputImagePath = "/in/input.png",
                resizeInputTo = 768 to 768,
                detailLoras = listOf(SdDglLora("/loras/face.safetensors", 0.6))
            )
        ),
        "ref_image_qwen_increase" to SdDglScriptBuilder.refImageEdit(qwenEdit(listOf("/in/ref0.png"))),
        "ref_image_qwen_two_refs_no_resize_zero_timestep" to SdDglScriptBuilder.refImageEdit(
            qwenEdit(listOf("/in/ref0.png", "/in/ref1.png")).copy(
                refIndexMode = "decrease",
                forceRefTimestepZero = true,
                resizeBeforeVae = false,
                width = 1024,
                height = 768,
                modelArgs = "qwen_image_zero_cond_t=true"
            )
        ),
        "animatediff_txt2vid" to SdDglScriptBuilder.animateDiff(animateBase),
        "animatediff_img2vid_domain_lora" to SdDglScriptBuilder.animateDiff(
            animateBase.copy(
                initImagePath = "/in/init.png",
                strength = 0.75,
                loras = listOf(SdDglLora("/loras/v3_sd15_adapter.safetensors", 1.0)),
                vaeTiling = SdDglVaeTiling(192, 192, 0.5, temporal = true)
            )
        ),
        "animatediff_ip_adapter_slg" to SdDglScriptBuilder.animateDiff(
            animateBase.copy(
                ipAdapter = SdDglAnimateDiffIpAdapter("/models/ip-adapter-plus_sd15.safetensors", "/models/clip_vision_h.safetensors", "/in/ref.png", 0.6, plus = true),
                slg = SdDglSlg(2.0, listOf(6, 7))
            )
        ),
        "wan_t2v_single_slg" to SdDglScriptBuilder.wan(
            wanBase.copy(highNoiseModelPath = null, highNoiseSteps = null, lowPass = SdDglWanPass(6.0, "euler", slg = SdDglSlg(2.8, listOf(7, 8, 9), 0.01, 0.8)))
        ),
        "wan_t2v_split" to SdDglScriptBuilder.wan(wanBase),
        "wan_t2v_split_moe_boundary_lora_slg_per_pass" to SdDglScriptBuilder.wan(
            wanBase.copy(
                highNoiseSteps = null,
                moeBoundary = 0.875,
                lowPass = SdDglWanPass(3.0, "euler", eta = 0.5, slg = SdDglSlg(2.0, listOf(8, 9))),
                highPass = SdDglWanPass(4.0, "dpm++2m", eta = 1.0, slg = SdDglSlg(3.0, listOf(5, 6), 0.05, 0.5)),
                loras = listOf(SdDglLora("/loras/lightx2v_low.safetensors", 1.0)),
                highNoiseLoras = listOf(SdDglLora("/loras/lightx2v_high.safetensors", 1.0)),
                vaeTiling = SdDglVaeTiling(192, 192, 0.5)
            )
        ),
        "wan_i2v_split" to SdDglScriptBuilder.wan(wanBase.copy(firstFramePath = "/in/first.png")),
        "wan_flf2v_split" to SdDglScriptBuilder.wan(wanBase.copy(firstFramePath = "/in/first.png", lastFramePath = "/in/last.png")),
        "ip_adapter_sdxl_controlnet_zero_negative" to SdDglScriptBuilder.ipAdapter(
            ip(
                SdDglIpAdapterVariant.SDXL,
                sdxl.copy(
                    sdxl = true,
                    extras = SdDglImageExtras(control = SdDglControl("/models/OpenPoseXL2.safetensors", "/in/pose.png", 0.9))
                ),
                "/models/ip-adapter_sdxl_vit-h.safetensors"
            )
        ),
        "slg_img2img_inpaint_embedding_sigmas_cache" to SdDglScriptBuilder.slgImage(
            SdDglSlgImageRequest(
                sd15().copy(
                    extras = SdDglImageExtras(
                        init = SdDglInitImage("/in/source.png", 0.6),
                        maskPath = "/in/mask.png",
                        customSigmas = listOf(14.6, 7.8, 3.2, 0.0),
                        embeddingPaths = listOf("/emb/easy>negative.pt"),
                        cache = SdDglCache("ucache", mapOf("reuse_threshold" to "0.25"))
                    ),
                    placement = SdDglPlacement(weightType = "q8_0", tensorTypeRules = "^vae\\.=f16")
                ),
                SdDglSlg(2.5, listOf(7, 8))
            )
        ),
        "slg_tae_decoder" to SdDglScriptBuilder.slgImage(
            SdDglSlgImageRequest(
                sd15().copy(files = SdDglCheckpointFiles("/models/sd15.safetensors", tae = "/models/taesd.safetensors")),
                SdDglSlg(2.5, listOf(7))
            )
        ),
        "adetailer_all_options" to SdDglScriptBuilder.adetailer(
            SdDglADetailerRequest(
                sd15(),
                adSettings.copy(
                    inputSize = 640, nms = 0.5, topK = 2, maxDetections = 8, minAreaRatio = 0.01, maxAreaRatio = 0.8,
                    sortBy = "left_to_right", dilateErode = -3, xOffset = 4, yOffset = -6, mergeMasks = true, invertMask = true
                )
            )
        ),
        "adetailer_generated_img2img" to SdDglScriptBuilder.adetailer(
            SdDglADetailerRequest(
                sd15().copy(extras = SdDglImageExtras(init = SdDglInitImage("/in/source.png", 0.7))),
                adSettings
            )
        ),
        "ref_image_flux_kontext_fixed_index" to SdDglScriptBuilder.refImageEdit(
            qwenEdit(listOf("/in/ref0.png")).copy(
                style = SdDglRefStyle.FLUX_KONTEXT, family = "flux", refIndexMode = "fixed",
                textEncoderPath = "/models/clip_l.safetensors", clipLPath = "/models/clip_l.safetensors",
                t5xxlPath = "/models/t5xxl_fp16.safetensors", visionPath = null
            )
        ),
        "ref_image_flux2_increase_zero_timestep" to SdDglScriptBuilder.refImageEdit(
            qwenEdit(listOf("/in/ref0.png")).copy(
                style = SdDglRefStyle.FLUX2, family = "flux2", forceRefTimestepZero = true, visionPath = null
            )
        ),
        "wan_single_i2v_vision" to SdDglScriptBuilder.wan(
            wanBase.copy(highNoiseModelPath = null, highNoiseSteps = null, firstFramePath = "/in/first.png", visionPath = "/models/clip_vision_h.safetensors")
        ),
        "wan_single_ti2v_slg_circular_sigmas_cache" to SdDglScriptBuilder.wan(
            wanBase.copy(
                highNoiseModelPath = null, highNoiseSteps = null, firstFramePath = "/in/first.png", ti2v = true,
                lowPass = SdDglWanPass(5.0, "euler", slg = SdDglSlg(2.0, listOf(7))),
                extras = SdDglVideoExtras(
                    customSigmas = listOf(1.0, 0.5, 0.0), cache = SdDglCache("easycache", mapOf("reuse_threshold" to "0.2")),
                    circularX = true, extraSampleArgs = "a=1"
                ),
                vaeTiling = SdDglVaeTiling(192, 192, 0.5, extraArgs = "temporal_tile_frames=4")
            )
        ),
        "escaping_nasty_prompt_and_paths" to SdDglScriptBuilder.slgImage(
            SdDglSlgImageRequest(
                sd15(prompt = NASTY_PROMPT).copy(
                    files = SdDglCheckpointFiles(weights = "/models/my \"quoted\" dir\\sd15.safetensors"),
                    negativePrompt = "line1\nline2\ttab\r"
                ),
                SdDglSlg(2.5, listOf(7))
            )
        )
    )

    const val NASTY_PROMPT = "he said \"hi\" \\ back\\slash {brace} # not a comment\nnew line \u0001 ctrl café 中文 😀 var { x = 1 }"

    private fun qwenEdit(refs: List<String>) = SdDglRefImageEditRequest(
        modelPath = "/models/Qwen-Image-Edit-2509-Q4_K_S.gguf",
        textEncoderPath = "/models/Qwen2.5-VL-7B-Instruct-Q8_0.gguf",
        visionPath = "/models/Qwen2.5-VL-7B-Instruct.mmproj-Q8_0.gguf",
        vaePath = "/models/qwen_image_vae.safetensors",
        referenceImages = refs,
        prompt = "change the sign text",
        negativePrompt = "",
        width = null,
        height = null,
        sampling = SdDglSampling(42, 20, 2.5, "euler", "discrete", flowShift = 3.0),
        outputPath = "/out/edit.png",
        placement = SdDglPlacement(paramsBackendSpec = "cpu")
    )
}
