package com.example.llamadroid.sd.dgl

/**
 * SD1.5 / SDXL / SD3 checkpoint pipeline with every optional extra the native path offered: img2img, inpaint
 * mask, ControlNet, custom sigmas, textual inversion, sampling cache; IP-Adapter and SLG are the DGL-only
 * additions. PhotoMaker v2 has its own builder below.
 */

private fun DglScript.sigmasAndSample(base: SdDglImageBase, predictorVar: String, hasInit: Boolean, denoise: Boolean) {
    val sampling = base.sampling
    val extras = base.extras
    if (extras.customSigmas.isNotEmpty()) {
        val list = extras.customSigmas.joinToString(", ", "[", "]") { dglNumber(it) }
        variable("custom_sigmas", list)
    }
    val shift = sampling.flowShift?.let { ", flow_shift = ${dglNumber(it)}" }.orEmpty()
    val schedule = if (extras.customSigmas.isNotEmpty()) {
        "tensor::vector(custom_sigmas, dtype = \"f32\")"
    } else {
        "make_sigmas(guided, latent = base, scheduler = scheduler, steps = steps$shift)"
    }
    if (hasInit) {
        functionOnce("slice_sigmas", SLICE_SIGMAS_FUNCTION)
        line("full_sigmas = $schedule")
        line("sigmas = slice_sigmas_by_strength(full_sigmas, strength)")
    } else {
        line("sigmas = $schedule")
    }
    line("rng = make_rng(rng_type, seed = seed)")
    line("start = add_noise(guided, base, tensor::randn_like(base, rng = rng), sigma = sigmas[0])")
    val eta = sampling.eta?.let { ", eta = ${dglNumber(it)}" }.orEmpty()
    val mask = if (denoise) ", base = base, denoise_mask = denoise_mask" else ""
    val cache = extras.cache?.let { ", cache = ${it.literal()}" }.orEmpty()
    line("latent = sample(start, sigmas, predict = $predictorVar, method = method, rng = rng$eta$mask$cache)")
    line("image = vae_decode(vae, unet_to_vae_latents(vae, latent)${vaeDecodeOptions(base)})")
    line("image::save(output_path, image)")
}

internal fun buildCheckpointImageScript(base: SdDglImageBase, ip: SdDglIpAdapterRequest?, title: String): String {
    val extras = base.extras
    val init = extras.init
    if (extras.maskPath != null && init == null) throw SdDglUnsupportedException(SdDglUnsupportedReason.MISSING_INPUT, "init image for mask")
    val script = DglScript(title)
    script.imageVariables(base)
    init?.let {
        script.string("input_image_path", it.path)
        script.number("strength", it.strength)
    }
    extras.maskPath?.let { script.string("input_mask_path", it) }
    extras.control?.let {
        script.string("control_path", it.modelPath)
        script.string("control_image_path", it.imagePath)
        script.number("control_strength", it.strength)
    }
    ip?.let {
        script.string("vision_encoder_path", it.clipVisionPath)
        script.string("ip_adapter_path", it.adapterPath)
        script.string("input_path", it.imagePath)
        script.number("ip_strength", it.strength)
    }
    val placement = base.placement
    val other = placement.loaderOptions(SdDglModule.OTHER)
    if (init != null || extras.control != null) script.functionOnce("fit_canvas", FIT_CANVAS_FUNCTION)
    val zeroNegative = base.sdxl && base.negativePrompt.isBlank()
    if (zeroNegative) script.function(SDXL_ZERO_FUNCTION)

    script.checkpointLoaders(base)
    if (ip != null) {
        script.line("vision = load_vision_encoder(vision_encoder_path${placement.loaderOptions(SdDglModule.CLIP_VISION, backendOnly = true)})")
        script.line("adapter = ip_adapter::load(ip_adapter_path, family = ${dglString(ip.variant.family)}$other)")
        script.line("reference = image::load(input_path)")
        if (ip.variant.pooled) {
            script.line("embedding = encode_vision(vision, reference, pooled = true)")
            script.line("positive_image = ip_adapter::project(adapter, embedding)")
            script.line("negative_image = ip_adapter::project(adapter, tensor::zeros_like(embedding))")
        } else {
            script.line("embedding = encode_vision(vision, reference)")
            script.line("positive_image = ip_adapter::project(adapter, embedding)")
            script.line("negative_embedding = encode_vision(vision, reference, zero_input = true)")
            script.line("negative_image = ip_adapter::project(adapter, negative_embedding)")
        }
    }
    extras.control?.let {
        script.line("control_model = controlnet::load(control_path${placement.loaderOptions(SdDglModule.OTHER, backendOnly = true)})")
        script.line("control_pixels = image::to_f32(fit_canvas(image::load(control_image_path), width, height, mode = \"nearest\"), channels = 3)")
    }
    val vaeRun = vaeDecodeOptions(base)
    if (init != null) {
        script.line("encode_rng = make_rng(rng_type, seed = seed)")
        script.line("source = fit_canvas(image::load(input_image_path), width, height, mode = \"nearest\")")
        script.line("base = vae_to_unet_latents(vae, vae_encode(vae, image::to_f32(source, channels = 3), rng = encode_rng$vaeRun))")
    } else {
        script.line("base = tensor::zeros(latent_shape(vae, width = width, height = height))")
    }
    if (extras.maskPath != null) {
        script.line("mask_pixels = tensor::threshold(image::to_f32(fit_canvas(tensor::grayscale(image::load(input_mask_path), axis = 0), width, height, mode = \"nearest_exact\")), threshold = 0.5)")
        script.line("base_shape = tensor::shape(base)")
        script.line("mask_scale = [math::floor(width / base_shape[0]), math::floor(height / base_shape[1])]")
        script.line("mask_latent = tensor::max_pool2d(mask_pixels, kernel = mask_scale, stride = mask_scale)")
        script.line("denoise_mask = tensor::max_pool2d(mask_latent, kernel = [3, 3], padding_before = [1, 1], padding_after = [1, 1])")
    }
    script.line("positive_text = encode_prompt(text, prompt, width = width, height = height)")
    script.line("negative_text = encode_prompt(text, negative_prompt, width = width, height = height)")
    var positive = "positive_text"
    var negative = "negative_text"
    if (zeroNegative) {
        script.line("negative_zeroed = sdxl_zero_text(negative_text)")
        negative = "negative_zeroed"
    }
    if (ip != null) {
        script.line("positive_ip = ip_adapter::apply($positive, adapter, positive_image, strength = ip_strength)")
        script.line("negative_ip = ip_adapter::apply($negative, adapter, negative_image, strength = ip_strength)")
        positive = "positive_ip"
        negative = "negative_ip"
    }
    if (extras.control != null) {
        script.line("positive_control = controlnet::apply($positive, control_model, control_pixels, strength = control_strength)")
        script.line("negative_control = controlnet::apply($negative, control_model, control_pixels, strength = control_strength)")
        positive = "positive_control"
        negative = "negative_control"
    }
    val predictor = script.guidance("unet", positive, negative, base.slg)
    script.sigmasAndSample(base, predictor, init != null, extras.maskPath != null)
    script.line(if (ip != null) "return { image = image, latent = latent, image_tokens = positive_image }" else "return { image = image, latent = latent }")
    return script.render()
}

internal fun buildIpAdapterScript(request: SdDglIpAdapterRequest): String =
    buildCheckpointImageScript(request.base, request, "IP-Adapter (${request.variant.name.lowercase()})")

internal fun buildSlgImageScript(request: SdDglSlgImageRequest): String =
    buildCheckpointImageScript(request.base.copy(slg = request.slg), null, "Skip-layer guidance")

internal fun buildPhotoMakerScript(request: SdDglPhotoMakerRequest): String {
    if (request.version == SdDglPhotoMakerVersion.V1) {
        throw SdDglUnsupportedException(SdDglUnsupportedReason.PHOTOMAKER_V1)
    }
    val embedding = request.idEmbeddingPath?.takeIf { it.isNotBlank() }
        ?: throw SdDglUnsupportedException(SdDglUnsupportedReason.PHOTOMAKER_EMBEDDING_REQUIRED)
    if (request.idImagesDir.isBlank()) {
        throw SdDglUnsupportedException(SdDglUnsupportedReason.PHOTOMAKER_ID_IMAGES_REQUIRED)
    }
    val base = request.base
    if (base.extras.init != null || base.extras.maskPath != null || base.extras.control != null) {
        throw SdDglUnsupportedException(SdDglUnsupportedReason.FEATURE_COMBINATION, "PhotoMaker+img2img/mask/controlnet")
    }
    val script = DglScript("PhotoMaker version 2")
    script.imageVariables(base)
    script.string("model_path", request.photoMakerPath)
    script.string("image_dir", request.idImagesDir)
    script.string("embedding_path", embedding)
    script.number("style_strength", request.styleStrengthPercent)
    val placement = base.placement
    script.loadWithLoras(
        "base_unet",
        "load_unet(weights${placement.loaderOptions(SdDglModule.DIFFUSION)})",
        base.loras,
        "lora"
    )
    script.line("text = ${textEncoderLoader(base)}")
    script.line("vae = ${vaeLoader(base)}")
    script.line("photomaker = photomaker::load(model_path, family = \"sdxl\"${placement.loaderOptions(SdDglModule.PHOTOMAKER, backendOnly = true)})")
    script.line("images = image::load_dir(image_dir)")
    script.line("identity = tensor::load(embedding_path)")
    script.line("photomaker_lora = load_lora(model_path)")
    script.line("unet = apply_lora(base_unet, photomaker_lora)")
    script.line("tokens = photomaker::encode_images(photomaker, images, id_embedding = identity)")
    script.line("conditions = photomaker::encode_prompt(text, prompt, tokens, width = width, height = height)")
    script.line("fused = photomaker::apply(conditions.condition, photomaker, tokens, conditions.mask)")
    script.line("plain_predictor = predictor(unet, conditions.plain)")
    script.line("identity_predictor = predictor(unet, fused)")
    script.line("pos = switch_predictor(plain_predictor, identity_predictor, after_steps = math::floor(steps * style_strength / 100))")
    if (base.sdxl && base.negativePrompt.isBlank()) {
        script.function(SDXL_ZERO_FUNCTION)
        script.line("neg = predictor(unet, sdxl_zero_text(encode_prompt(text, negative_prompt, width = width, height = height)))")
    } else {
        script.line("neg = predictor(unet, encode_prompt(text, negative_prompt, width = width, height = height))")
    }
    script.line("base = tensor::zeros(latent_shape(vae, width = width, height = height))")
    script.line("guided = cfg(pos, neg, scale = cfg_scale)")
    script.sigmasAndSample(base, "guided", hasInit = false, denoise = false)
    script.line("return image")
    return script.render()
}
