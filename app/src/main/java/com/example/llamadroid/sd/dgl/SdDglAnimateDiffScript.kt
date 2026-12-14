package com.example.llamadroid.sd.dgl

/** AnimateDiff (SD1.5 motion module) text-to-video and image-to-video, optionally with IP-Adapter and SLG. */
internal fun buildAnimateDiffScript(request: SdDglAnimateDiffRequest): String {
    val img2vid = request.initImagePath != null
    require(request.frames >= 2) { "AnimateDiff needs at least two frames" }
    val sampling = request.sampling
    val script = DglScript(if (img2vid) "AnimateDiff (image to video)" else "AnimateDiff (text to video)")
    script.string("weights", request.files.weights)
    request.files.vae?.let { script.string("vae_path", it) }
    request.files.clipL?.let { script.string("clip_l_path", it) }
    script.string("model_path", request.motionModulePath)
    request.initImagePath?.let { script.string("input_path", it) }
    request.ipAdapter?.let {
        script.string("vision_encoder_path", it.clipVisionPath)
        script.string("ip_adapter_path", it.adapterPath)
        script.string("ip_image_path", it.imagePath)
        script.number("ip_strength", it.strength)
    }
    script.string("output_path", request.outputPath)
    script.string("prompt", request.prompt)
    script.string("negative_prompt", request.negativePrompt)
    script.samplingVariables(sampling)
    script.int("width", request.width)
    script.int("height", request.height)
    script.int("frames", request.frames)
    script.int("fps", request.fps)
    if (img2vid) script.number("strength", request.strength)

    val placement = request.placement
    script.loadWithLoras(
        "base_unet",
        "load_unet(weights${placement.loaderOptions(SdDglModule.DIFFUSION)})",
        request.loras,
        "lora"
    )
    script.line("motion = animatediff::load(model_path${placement.loaderOptions(SdDglModule.OTHER)})")
    script.line("unet = animatediff::apply(base_unet, motion)")
    val clip = if (request.files.clipL != null) ", clip_l_path = clip_l_path" else ""
    script.line("text = load_text_encoder(weights$clip${placement.loaderOptions(SdDglModule.TEXT_ENCODER)})")
    val vaeSource = if (request.files.vae != null) "vae_path" else "weights"
    script.line("vae = load_vae($vaeSource${placement.loaderOptions(SdDglModule.VAE)})")

    var positive = "encode_prompt(text, prompt)"
    var negative = "encode_prompt(text, negative_prompt)"
    request.ipAdapter?.let { ip ->
        val other = placement.loaderOptions(SdDglModule.OTHER)
        script.line("vision = load_vision_encoder(vision_encoder_path${placement.loaderOptions(SdDglModule.CLIP_VISION, backendOnly = true)})")
        script.line("adapter = ip_adapter::load(ip_adapter_path, family = \"sd1\"$other)")
        script.line("reference = image::load(ip_image_path)")
        if (ip.plus) {
            script.line("embedding = encode_vision(vision, reference)")
            script.line("positive_image = ip_adapter::project(adapter, embedding)")
            script.line("negative_image = ip_adapter::project(adapter, encode_vision(vision, reference, zero_input = true))")
        } else {
            script.line("embedding = encode_vision(vision, reference, pooled = true)")
            script.line("positive_image = ip_adapter::project(adapter, embedding)")
            script.line("negative_image = ip_adapter::project(adapter, tensor::zeros_like(embedding))")
        }
        positive = "ip_adapter::apply($positive, adapter, positive_image, strength = ip_strength)"
        negative = "ip_adapter::apply($negative, adapter, negative_image, strength = ip_strength)"
    }

    if (img2vid) {
        script.line("source = tensor::interpolate(image::load(input_path), size = [width, height], axes = [1, 2])")
        script.line("encode_rng = make_rng(rng_type, seed = seed)")
        script.line("encoded = vae_to_unet_latents(vae, vae_encode(vae, image::to_f32(source), rng = encode_rng))")
        script.line("base = tensor::broadcast_to(encoded, latent_shape(vae, width = width, height = height, batch = frames))")
    } else {
        script.line("base = tensor::zeros(latent_shape(vae, width = width, height = height, batch = frames))")
    }
    script.line("rng = make_rng(rng_type, seed = seed)")
    script.line("positive_condition = $positive")
    script.line("negative_condition = $negative")
    val predictor = script.guidance("unet", "positive_condition", "negative_condition", request.slg)
    val extras = request.extras
    val schedule = if (extras.customSigmas.isNotEmpty()) {
        script.variable("custom_sigmas", extras.customSigmas.joinToString(", ", "[", "]") { dglNumber(it) })
        "tensor::vector(custom_sigmas, dtype = \"f32\")"
    } else {
        "make_sigmas(guided, latent = base, scheduler = scheduler, steps = steps)"
    }
    if (img2vid) {
        script.line("full_sigmas = $schedule")
        script.line("retained = math::min(math::floor(steps * strength) + 1, steps)")
        script.line("sigmas = full_sigmas[tensor::numel(full_sigmas) - 1 - retained:]")
    } else {
        script.line("sigmas = $schedule")
    }
    val eta = sampling.eta?.let { ", eta = ${dglNumber(it)}" }.orEmpty()
    script.line("start = add_noise(guided, base, tensor::randn_like(base, rng = rng), sigma = sigmas[0])")
    script.line("latent = sample(start, sigmas, predict = $predictor, method = method, rng = rng$eta${sampleOptions(extras)})")
    val tiling = request.vaeTiling?.let { ", tiling = ${it.literal()}" }.orEmpty()
    script.line("video = vae_decode(vae, unet_to_vae_latents(vae, latent)$tiling)")
    script.line("video::save(output_path, {frames = video, fps_num = fps, fps_den = 1})")
    script.line("return { video = video, latent = latent }")
    return script.render()
}
