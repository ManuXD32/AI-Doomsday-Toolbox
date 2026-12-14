package com.example.llamadroid.sd.dgl

private val WAN_FIT_CANVAS = """
fn fit_canvas(input, width, height, mode) {
    shape = tensor::shape(input)
    crop_width = math::min(shape[1], math::floor(shape[2] * width / height))
    crop_height = math::min(shape[2], math::floor(shape[1] * height / width))
    start = [math::floor((shape[1] - crop_width) / 2), math::floor((shape[2] - crop_height) / 2)]
    cropped = tensor::crop(input, axes = [1, 2], start = start, size = [crop_width, crop_height])
    return tensor::interpolate(cropped, size = [width, height], axes = [1, 2], mode = mode)
}
""".trim()

internal fun sampleOptions(extras: SdDglVideoExtras): String =
    (extras.cache?.let { ", cache = ${it.literal()}" }.orEmpty()) +
        (if (extras.extraSampleArgs.isNotBlank()) ", extra_args = ${dglString(extras.extraSampleArgs)}" else "")

private fun predictorOptions(pass: SdDglWanPass): String =
    pass.guidance?.let { ", guidance = ${dglNumber(it)}" }.orEmpty()

/**
 * Wan 2.x video. Without [SdDglWanRequest.highNoiseModelPath] this is the single-model text-to-video program;
 * with it the high-noise expert samples the first steps and hands its latent to the low-noise expert, each
 * with its own cfg/sampler/eta/SLG. Image workflows: first (+ last) frame for the split Wan2.2 A14B layout,
 * Wan 2.1 I2V (CLIP vision) and Wan 2.2 TI2V-5B for single models.
 */
internal fun buildWanScript(request: SdDglWanRequest): String {
    val split = request.highNoiseModelPath != null
    val imageWorkflow = request.firstFramePath != null
    val singleImage = imageWorkflow && !split
    if (singleImage && !request.ti2v && (request.visionPath == null || request.lastFramePath != null)) {
        throw SdDglUnsupportedException(SdDglUnsupportedReason.VIDEO_WORKFLOW, "wan single-model image workflow needs CLIP vision and no last frame")
    }
    val ti2v = singleImage && request.ti2v
    val vision = singleImage && !request.ti2v
    if (request.lastFramePath != null && request.firstFramePath == null) {
        throw SdDglUnsupportedException(SdDglUnsupportedReason.MISSING_INPUT, "first frame")
    }
    require(request.frames >= 2) { "Wan needs at least two frames" }
    val sampling = request.sampling
    val low = request.lowPass
    val high = request.highPass ?: low
    val family = dglString(
        when {
            ti2v -> "wan2_2_ti2v"
            imageWorkflow && split -> "wan2_2_i2v"
            else -> "wan2"
        }
    )
    val placement = request.placement
    val script = DglScript(
        when {
            imageWorkflow && request.lastFramePath != null -> "Wan2.2 first and last frame"
            imageWorkflow -> "Wan2.2 image to video"
            split -> "Wan2.2 text to video (high/low noise split)"
            else -> "Wan text to video"
        }
    )
    script.string("model_path", request.modelPath)
    request.highNoiseModelPath?.let { script.string("high_model_path", it) }
    script.string("text_path", request.textEncoderPath)
    script.string("vae_path", request.vaePath)
    request.firstFramePath?.let { script.string("first_frame_path", it) }
    request.lastFramePath?.let { script.string("last_frame_path", it) }
    if (vision) script.string("vision_path", requireNotNull(request.visionPath))
    script.string("output_path", request.outputPath)
    script.string("prompt", request.prompt)
    script.string("negative_prompt", request.negativePrompt)
    script.variable("seed", dglInt(sampling.seed))
    script.string("rng_type", sampling.rngType)
    script.int("width", request.width)
    script.int("height", request.height)
    script.int("frames", request.frames)
    script.int("fps", request.fps)
    script.int("steps", sampling.steps)
    script.number("cfg_scale", low.cfgScale)
    script.string("method", low.method)
    script.string("scheduler", sampling.scheduler)
    if (split) {
        script.number("high_cfg_scale", high.cfgScale)
        script.string("high_method", high.method)
        if (request.highNoiseSteps != null && request.highNoiseSteps >= 0) {
            script.int("high_noise_steps", request.highNoiseSteps)
        } else {
            script.number("moe_boundary", request.moeBoundary ?: 0.875)
        }
    }
    if (imageWorkflow) script.function(WAN_FIT_CANVAS)

    val dit = placement.loaderOptions(SdDglModule.DIFFUSION)
    script.loadWithLoras("model", "load_dit(model_path, family = $family$dit)", request.loras, "lora")
    script.line("text = load_text_encoder(text_path, family = $family, t5_path = text_path${placement.loaderOptions(SdDglModule.TEXT_ENCODER)})")
    script.line("vae = load_vae(vae_path, family = $family${placement.loaderOptions(SdDglModule.VAE)})")
    script.line("${if (ti2v) "video_base" else "base"} = tensor::zeros(latent_shape(vae, width = width, height = height, frames = frames))")
    var concat = ""
    var sampleExtra = ""
    val positiveExpr = "encode_prompt(text, prompt, width = width, height = height)"
    val negativeExpr = "encode_prompt(text, negative_prompt, width = width, height = height)"
    if (ti2v) {
        script.line("rng = make_rng(rng_type, seed = seed)")
        script.line("first_frame_pixels = tensor::unsqueeze(image::to_f32(fit_canvas(image::load(first_frame_path), width, height, mode = \"nearest\"), channels = 3), axis = 2)")
        script.line("video_shape = tensor::shape(video_base)")
        script.line("mask_blank = tensor::full([video_shape[0], video_shape[1], video_shape[2], 1, 1], 1)")
        script.line("first_latent = vae_to_dit_latents(vae, vae_encode(vae, first_frame_pixels, rng = rng))")
        script.line("base = tensor::replace_slice(video_base, first_latent, axis = 2, start = 0)")
        script.line("video_mask = tensor::index_fill(mask_blank, axis = 2, indices = [0], value = 0)")
        sampleExtra = ", base = base, denoise_mask = video_mask, mask_input = true"
    } else if (imageWorkflow) {
        script.line("rng = make_rng(rng_type, seed = seed)")
        script.line("first_frame = image::load(first_frame_path)")
        script.line("first_frame_pixels = tensor::unsqueeze(image::to_f32(fit_canvas(first_frame, width, height, mode = \"nearest\"), channels = 3), axis = 2)")
        script.line("condition_blank = tensor::full([width, height, frames, 3, 1], 0.5)")
        if (request.lastFramePath != null) {
            script.line("last_frame = image::load(last_frame_path)")
            script.line("last_frame_pixels = tensor::unsqueeze(image::to_f32(fit_canvas(last_frame, width, height, mode = \"nearest\"), channels = 3), axis = 2)")
            script.line("condition_first = tensor::replace_slice(condition_blank, first_frame_pixels, axis = 2, start = 0)")
            script.line("condition_pixels = tensor::replace_slice(condition_first, last_frame_pixels, axis = 2, start = frames - 1)")
        } else {
            script.line("condition_pixels = tensor::replace_slice(condition_blank, first_frame_pixels, axis = 2, start = 0)")
        }
        script.line("condition_latent = vae_to_dit_latents(vae, vae_encode(vae, condition_pixels, rng = rng))")
        script.line("condition_shape = tensor::shape(condition_latent)")
        script.line("mask_blank = tensor::zeros([condition_shape[0], condition_shape[1], condition_shape[2], 4, 1])")
        if (request.lastFramePath != null) {
            script.line("first_mask = tensor::index_fill(mask_blank, axis = 2, indices = [0], value = 1)")
            script.line("last_mask = tensor::index_fill(first_mask[:, :, :, 3:4], axis = 2, indices = [condition_shape[2] - 1], value = 1)")
            script.line("image_mask = tensor::replace_slice(first_mask, last_mask, axis = 3, start = 3)")
        } else {
            script.line("image_mask = tensor::index_fill(mask_blank, axis = 2, indices = [0], value = 1)")
        }
        script.line("video_concat = tensor::concat([image_mask, condition_latent], axis = 3)")
        concat = ", concat = video_concat"
        if (vision) {
            script.line("vision = load_vision_encoder(vision_path, family = \"wan2\"${placement.loaderOptions(SdDglModule.CLIP_VISION, backendOnly = true)})")
            script.line("vision_condition = encode_vision(vision, image::to_u8(first_frame_pixels[:, :, 0]))")
        }
    }
    if (split) {
        val highUnpatchedLoader = "load_dit(high_model_path, family = $family$dit)"
        script.loadWithLoras("high_model", highUnpatchedLoader, request.highNoiseLoras, "high_lora")
    }
    if (vision) {
        script.line("positive_text = $positiveExpr")
        script.line("negative_text = $negativeExpr")
        script.line("positive = {crossattn = positive_text.crossattn, vector = vision_condition}")
        script.line("negative = {crossattn = negative_text.crossattn, vector = vision_condition}")
    } else {
        script.line("positive = $positiveExpr")
        script.line("negative = $negativeExpr")
    }
    val extras = request.extras
    val circular = (if (extras.circularX) ", circular_x = true" else "") + (if (extras.circularY) ", circular_y = true" else "")
    val lowPredictor = script.guidanceFor("", "model", low, concat, "cfg_scale", circular)
    val highPredictor = if (split) script.guidanceFor("high_", "high_model", high, concat, "high_cfg_scale", circular) else null
    val shift = ", flow_shift = ${dglNumber(sampling.flowShift ?: 3.0)}"
    if (extras.customSigmas.isNotEmpty()) {
        script.variable("custom_sigmas", extras.customSigmas.joinToString(", ", "[", "]") { dglNumber(it) })
        script.line("sigmas = tensor::vector(custom_sigmas, dtype = \"f32\")")
    } else {
        script.line("sigmas = make_sigmas(guided, latent = base, steps = steps, scheduler = scheduler$shift)")
    }
    if (!imageWorkflow) script.line("rng = make_rng(rng_type, seed = seed)")
    script.line("start = add_noise(guided, base, tensor::randn_like(base, rng = rng), sigma = sigmas[0])")
    val lowEta = low.eta?.let { ", eta = ${dglNumber(it)}" }.orEmpty() + sampleOptions(extras)
    if (highPredictor != null) {
        val highEta = high.eta?.let { ", eta = ${dglNumber(it)}" }.orEmpty() + sampleOptions(extras)
        if (request.highNoiseSteps != null && request.highNoiseSteps >= 0) {
            script.line("split = math::min(high_noise_steps, tensor::numel(sigmas) - 1)")
        } else {
            script.line("split = math::min(tensor::count_nonzero(tensor::threshold(sigmas, threshold = moe_boundary)), tensor::numel(sigmas) - 1)")
        }
        script.line("handoff = sample(start, sigmas[:split + 1], predict = $highPredictor, method = high_method, rng = rng$highEta)")
        script.line("latent = sample(handoff, sigmas[split:], predict = $lowPredictor, method = method, rng = rng$lowEta)")
    } else {
        script.line("latent = sample(start, sigmas, predict = $lowPredictor, method = method, rng = rng$lowEta$sampleExtra)")
    }
    val tiling = request.vaeTiling?.let { ", tiling = ${it.literal()}" }.orEmpty()
    val decodeCircular = (if (extras.circularX) ", circular_x = true" else "") + (if (extras.circularY) ", circular_y = true" else "")
    script.line("output_frames = vae_decode(vae, dit_to_vae_latents(vae, latent)$tiling$decodeCircular)")
    script.line("video::save(output_path, {frames = output_frames, fps_num = fps, fps_den = 1}, audio = {})")
    script.line("return {video = {frames = output_frames, fps_num = fps, fps_den = 1}, latent = latent, audio = {}}")
    return script.render()
}

/** One Wan pass: predictors, CFG and optional SLG. Returns the name of the predictor to sample with. */
private fun DglScript.guidanceFor(
    prefix: String,
    modelVar: String,
    pass: SdDglWanPass,
    concat: String,
    cfgVar: String,
    circular: String = ""
): String {
    val options = predictorOptions(pass) + concat + circular
    line("${prefix}pos = predictor($modelVar, positive$options)")
    line("${prefix}neg = predictor($modelVar, negative$options)")
    line("${prefix}guided = cfg(${prefix}pos, ${prefix}neg, scale = $cfgVar)")
    val slg = pass.slg ?: return "${prefix}guided"
    line("${prefix}skipped = predictor($modelVar, positive$options, skip_layers = ${dglIntList(slg.layers)})")
    line(
        "${prefix}pred = slg(${prefix}guided, ${prefix}pos, ${prefix}skipped, scale = ${dglNumber(slg.scale)}, " +
            "start_step_fraction = ${dglNumber(slg.startFraction)}, stop_step_fraction = ${dglNumber(slg.endFraction)})"
    )
    return "${prefix}pred"
}
