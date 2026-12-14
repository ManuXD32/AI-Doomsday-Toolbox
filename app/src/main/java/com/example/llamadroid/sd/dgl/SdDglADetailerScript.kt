package com.example.llamadroid.sd.dgl

/**
 * ADetailer as a DGL program: detect, build masks, refine each region with a masked img2img pass and paste
 * the feathered result back. Mirrors the upstream `adetailer-*-image.dgl` examples with the detection and
 * sampler settings promoted into a `settings` dict.
 */
private val ADETAILER_HELPERS = """
fn latent_mask(mask, like) {
    shape = tensor::shape(like)
    w = shape[0]
    h = shape[1]
    batch = shape[3]
    resized = tensor::interpolate(image::to_f32(mask), size = [w, h], mode = "nearest")
    return tensor::broadcast_to(resized, [w, h, 1, batch])
}

fn slice_sigmas_by_strength(sigmas, strength) {
    steps = tensor::numel(sigmas) - 1
    retained = math::floor(steps * strength)
    return sigmas[steps - retained:]
}

fn inpaint_patch(image, mask, unet, text, vae, prompt, negative_prompt, seed, settings) {
    pixels = image::to_f32(image)
    encode_rng = make_rng("cuda", seed = seed)
    base = vae_to_unet_latents(vae, vae_encode(vae, pixels, rng = encode_rng))
    latent_region = latent_mask(mask, like = base)
    rng = make_rng("cuda", seed = seed)
    pos = predictor(unet, encode_prompt(text, prompt))
    neg = predictor(unet, encode_prompt(text, negative_prompt))
    guided = cfg(pos, neg, scale = settings.cfg_scale)
    sigmas = slice_sigmas_by_strength(make_sigmas(guided, latent = base, scheduler = settings.scheduler, steps = settings.steps), strength = settings.strength)
    start = add_noise(guided, base, tensor::randn_like(base, rng = rng), sigma = sigmas[0])
    denoise_mask = tensor::max_pool2d(latent_region, kernel = [3, 3], padding_before = [1, 1])
    latent = sample(start, sigmas, predict = guided, method = settings.method, base = base, denoise_mask = denoise_mask, rng = rng)
    return vae_decode(vae, unet_to_vae_latents(vae, latent))
}

fn paste_region(canvas, patch, feather, origin, extent) {
    background = tensor::crop(canvas, axes = [1, 2], start = origin, size = extent)
    foreground = tensor::interpolate(patch, size = extent, axes = [1, 2], mode = "bilinear")
    mask = tensor::crop(feather, axes = [1, 2], start = origin, size = extent)
    weight = tensor::affine(tensor::cast(mask, "f32"), scale = 0.00392156862745098)
    blended = tensor::lerp(background, foreground, weight)
    y = origin[1]
    rows = tensor::crop(canvas, axes = [2], start = [y], size = [extent[1]])
    band = tensor::replace_slice(rows, blended, axis = 1, start = origin[0])
    return tensor::replace_slice(canvas, band, axis = 2, start = y)
}

fn refine_region(canvas, region, unet, text, vae, prompt, negative_prompt, seed, settings) {
    origin = region.box[:2]
    extent = region.box[2:4]
    channels = tensor::shape(canvas)[0]
    last = channels - 1
    rgb = tensor::index_select(canvas, axis = 0, indices = [0, math::min(1, last), math::min(2, last)])
    image_crop = tensor::crop(rgb, axes = [1, 2], start = origin, size = extent)
    mask_crop = tensor::crop(region.mask, axes = [1, 2], start = origin, size = extent)
    image = tensor::interpolate(image_crop, size = settings.size, axes = [1, 2], mode = "bilinear")
    mask = tensor::interpolate(mask_crop, size = settings.size, axes = [1, 2], mode = "nearest_exact")
    region_seed = seed + region.index
    patch = inpaint_patch(image, mask, unet, text, vae, prompt, negative_prompt, region_seed, settings)
    radius = math::ceil(settings.mask_blur * 2.5)
    feather = tensor::gaussian_blur(region.mask, sigma = settings.mask_blur, radius = radius, axes = [1, 2])
    refined = paste_region(rgb, patch, feather, origin, extent)
    alpha = canvas[math::min(3, channels):]
    return tensor::concat([refined, alpha], axis = 0)
}
""".trim()

private val ADETAILER_GENERATE_CANVAS_IMG2IMG = """
fn generate_canvas(unet, text, vae, prompt, negative_prompt, seed, gen) {
    source = fit_canvas(image::load(gen.input_path), gen.width, gen.height, mode = "nearest")
    encode_rng = make_rng("cuda", seed = seed)
    base = vae_to_unet_latents(vae, vae_encode(vae, image::to_f32(source, channels = 3), rng = encode_rng))
    rng = make_rng("cuda", seed = seed)
    pos = encode_prompt(text, prompt)
    neg = encode_prompt(text, negative_prompt)
    positive_predictor = predictor(unet, pos)
    negative_predictor = predictor(unet, neg)
    guided = cfg(positive_predictor, negative_predictor, scale = gen.cfg_scale)
    full_sigmas = make_sigmas(guided, latent = base, scheduler = gen.scheduler, steps = gen.steps)
    sigmas = canvas_slice_sigmas(full_sigmas, gen.strength)
    start = add_noise(guided, base, tensor::randn_like(base, rng = rng), sigma = sigmas[0])
    latent = sample(start, sigmas, predict = guided, method = gen.method, rng = rng)
    return vae_decode(vae, unet_to_vae_latents(vae, latent))
}
""".trim()

private val ADETAILER_GENERATE_CANVAS = """
fn generate_canvas(unet, text, vae, prompt, negative_prompt, seed, gen) {
    base = tensor::zeros(latent_shape(vae, width = gen.width, height = gen.height))
    rng = make_rng("cuda", seed = seed)
    pos = encode_prompt(text, prompt)
    neg = encode_prompt(text, negative_prompt)
    positive_predictor = predictor(unet, pos)
    negative_predictor = predictor(unet, neg)
    guided = cfg(positive_predictor, negative_predictor, scale = gen.cfg_scale)
    sigmas = make_sigmas(guided, latent = base, scheduler = gen.scheduler, steps = gen.steps)
    start = add_noise(guided, base, tensor::randn_like(base, rng = rng), sigma = sigmas[0])
    latent = sample(start, sigmas, predict = guided, method = gen.method, rng = rng)
    return vae_decode(vae, unet_to_vae_latents(vae, latent))
}
""".trim()

internal fun buildADetailerScript(request: SdDglADetailerRequest): String {
    val base = request.base
    val ad = request.settings
    val existing = request.inputImagePath != null
    if (base.extras.maskPath != null || base.extras.control != null) {
        throw SdDglUnsupportedException(SdDglUnsupportedReason.FEATURE_COMBINATION, "ADetailer+mask/controlnet")
    }
    val script = DglScript(if (existing) "ADetailer (repair an existing image)" else "ADetailer (repair a generated image)")
    val rng = dglString(base.sampling.rngType)
    script.string("weights", base.files.weights)
    base.files.vae?.let { script.string("vae_path", it) }
    base.files.clipL?.let { script.string("clip_l_path", it) }
    base.files.clipG?.let { script.string("clip_g_path", it) }
    script.string("model_path", ad.detectorPath)
    script.string("output_path", base.outputPath)
    request.inputImagePath?.let { script.string("input_path", it) }
    if (!existing) script.string("prompt", base.prompt)
    script.string("detail_prompt", ad.detailPrompt.ifBlank { base.prompt })
    if (!existing) script.string("negative_prompt", base.negativePrompt)
    script.string("detail_negative_prompt", ad.detailNegativePrompt.ifBlank { base.negativePrompt })
    script.variable("seed", dglInt(base.sampling.seed))
    script.variable(
        "settings",
        "{\n        size = [${ad.inpaintWidth}, ${ad.inpaintHeight}],\n" +
            "        steps = ${dglInt(ad.steps)},\n" +
            "        strength = ${dglNumber(ad.strength)},\n" +
            "        cfg_scale = ${dglNumber(ad.cfgScale)},\n" +
            "        method = ${dglString(ad.method)},\n" +
            "        scheduler = ${dglString(ad.scheduler)},\n" +
            "        mask_blur = ${dglInt(ad.maskBlur)},\n" +
            "        confidence = ${dglNumber(ad.confidence)},\n" +
            "        top_k = ${dglInt(ad.topK)},\n" +
            "        max_detections = ${dglInt(ad.maxDetections)},\n" +
            "        min_ratio = ${dglNumber(ad.minAreaRatio)},\n" +
            "        max_ratio = ${dglNumber(ad.maxAreaRatio)},\n" +
            "        sort_by = ${dglString(ad.sortBy)},\n" +
            "        padding = ${dglInt(ad.padding)}\n    }"
    )
    val canvasInit = base.extras.init
    if (!existing) {
        script.variable(
            "gen",
            "{\n        width = ${dglInt(base.width)},\n        height = ${dglInt(base.height)},\n" +
                (canvasInit?.let { "        input_path = ${dglString(it.path)},\n        strength = ${dglNumber(it.strength)},\n" } ?: "") +
                "        steps = ${dglInt(base.sampling.steps)},\n" +
                "        cfg_scale = ${dglNumber(base.sampling.cfgScale)},\n" +
                "        method = ${dglString(base.sampling.method)},\n" +
                "        scheduler = ${dglString(base.sampling.scheduler)}\n    }"
        )
    }
    script.function(ADETAILER_HELPERS.replace("\"cuda\"", rng))
    if (!existing) {
        if (canvasInit != null) {
            script.functionOnce("fit_canvas", FIT_CANVAS_FUNCTION)
            script.function(SLICE_SIGMAS_FUNCTION.replace("slice_sigmas_by_strength", "canvas_slice_sigmas"))
            script.function(ADETAILER_GENERATE_CANVAS_IMG2IMG.replace("\"cuda\"", rng))
        } else {
            script.function(ADETAILER_GENERATE_CANVAS.replace("\"cuda\"", rng))
        }
    }
    val morph = kotlin.math.abs(ad.dilateErode)
    if (morph > 0) {
        val tool = if (ad.dilateErode > 0) "max_pool2d" else "min_pool2d"
        script.function(
            "fn morph_mask(mask) {\n    return tensor::$tool(mask, kernel = [$morph, $morph], axes = [1, 2], " +
                "padding_before = [${morph / 2}, ${morph / 2}], padding_after = [${(morph - 1) / 2}, ${(morph - 1) / 2}], pad_value = 0)\n}"
        )
    }
    if (ad.xOffset != 0 || ad.yOffset != 0) {
        script.function(
            "fn shift_mask(mask) {\n    return tensor::translate(mask, axes = [1, 2], offset = [${ad.xOffset}, ${-ad.yOffset}], value = 0)\n}"
        )
    }
    if (ad.mergeMasks) script.function("fn merge_mask(merged, mask) {\n    return tensor::maximum(merged, mask)\n}")
    if (ad.invertMask) {
        script.function("fn invert_mask(mask) {\n    return tensor::threshold(mask, threshold = 128, low = 255, high = 0)\n}")
    }

    script.checkpointLoaders(base)
    script.line("detector = load_detector(model_path${base.placement.loaderOptions(SdDglModule.DETECTOR, backendOnly = true)})")
    val detailUnet = if (request.detailLoras.isEmpty()) {
        "unet"
    } else {
        script.applyLoras("detail_unet", "unet", request.detailLoras, "detail_lora")
        "detail_unet"
    }
    if (existing) {
        val resize = request.resizeInputTo?.let { (w, h) ->
            "tensor::interpolate(image::load(input_path), size = [${dglInt(w)}, ${dglInt(h)}], axes = [1, 2])"
        } ?: "image::load(input_path)"
        script.line("image = $resize")
    } else {
        script.line("image = generate_canvas(unet, text, vae, prompt, negative_prompt, seed, gen)")
    }
    val detect = buildString {
        append("detections::detect(detector, image")
        ad.inputSize?.let { append(", input_size = ${dglInt(it)}") }
        append(", confidence = settings.confidence")
        ad.nms?.let { append(", nms = ${dglNumber(it)}") }
        append(", max_detections = settings.max_detections)")
    }
    script.line("detections = $detect")
    script.line(
        "selected = detections::filter(image, detections, top_k = settings.top_k, min_area_ratio = settings.min_ratio, " +
            "max_area_ratio = settings.max_ratio, sort_by = settings.sort_by)"
    )
    var masks = "detections::box_masks(image, selected)"
    fun stage(name: String, expr: String) {
        script.line("$name = $expr")
        masks = name
    }
    if (morph > 0) stage("masks_morphed", "map($masks, process = morph_mask)")
    if (ad.xOffset != 0 || ad.yOffset != 0) stage("masks_shifted", "map($masks, process = shift_mask)")
    if (ad.mergeMasks) {
        script.line("image_shape = tensor::shape(image)")
        script.line("merged_mask = fold($masks, tensor::zeros([1, image_shape[1], image_shape[2]], dtype = \"u8\"), process = merge_mask)")
        stage("masks_merged", "[merged_mask]")
    }
    if (ad.invertMask) stage("masks_inverted", "map($masks, process = invert_mask)")
    script.line("regions = regions::plan_mask_crops($masks, aspect = settings.size, padding = settings.padding)")
    script.line(
        "refined = fold(regions, image, process = refine_region, unet = $detailUnet, text = text, vae = vae,"
    )
    script.line(
        "               prompt = detail_prompt, negative_prompt = detail_negative_prompt, seed = seed, settings = settings)"
    )
    script.line("image::save(output_path, refined)")
    script.line("return { image = refined, detections = selected, regions = regions }")
    return script.render()
}
