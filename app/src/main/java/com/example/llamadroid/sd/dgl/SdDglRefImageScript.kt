package com.example.llamadroid.sd.dgl

/**
 * Qwen-Image-Edit style reference editing. The script prepares reference pixels itself (DGL applies no
 * model-family resize policy), so the options that used to be `--ref-image-args`, `--increase-ref-index`
 * and the forced reference timestep become explicit script choices.
 */
private val REF_IMAGE_HELPERS = """
fn sqrt_step(estimate, index, value) {
    return (estimate + value / estimate) / 2
}

fn positive_sqrt(value) {
    return fold(tensor::to_list(tensor::arange(0, 32)), value + 1.0, process = sqrt_step, value = value)
}

fn fit_reference_area(input, area, factor, mode) {
    shape = tensor::shape(input)
    width = positive_sqrt(area * shape[0] / shape[1])
    rounded = [math::round(width / factor) * factor, math::round(width * shape[1] / shape[0] / factor) * factor]
    size = tensor::maximum(tensor::vector(rounded, dtype = "i64"), tensor::full([2], factor, dtype = "i64"))
    return tensor::interpolate(input, size = size, mode = mode)
}
""".trim()

internal fun buildRefImageEditScript(request: SdDglRefImageEditRequest): String {
    val references = request.referenceImages.filter { it.isNotBlank() }
    if (references.isEmpty()) throw SdDglUnsupportedException(SdDglUnsupportedReason.MISSING_INPUT, "reference image")
    if (references.size > 10) throw SdDglUnsupportedException(SdDglUnsupportedReason.REF_IMAGE_OPTIONS, "more than 10 references")
    require(request.refIndexMode in setOf("fixed", "increase", "decrease")) { "Invalid ref_index_mode" }
    val sampling = request.sampling
    val script = DglScript("Reference image editing")
    script.string("model_path", request.modelPath)
    script.string("text_path", request.textEncoderPath)
    request.clipLPath?.let { script.string("clip_l_path", it) }
    request.t5xxlPath?.let { script.string("t5_path", it) }
    request.visionPath?.let { script.string("vision_path", it) }
    script.string("vae_path", request.vaePath)
    references.forEachIndexed { index, path -> script.string("reference_${index}_path", path) }
    script.string("output_path", request.outputPath)
    script.string("prompt", request.prompt)
    script.string("negative_prompt", request.negativePrompt)
    script.samplingVariables(sampling)
    request.width?.let { script.int("width", it) }
    request.height?.let { script.int("height", it) }
    if (request.resizeBeforeVae) script.function(REF_IMAGE_HELPERS)

    val family = dglString(request.family)
    val modelArgs = request.modelArgs.takeIf { it.isNotBlank() }?.let { ", model_args = ${dglString(it)}" }.orEmpty()
    val placement = request.placement
    script.line("reference_0 = image::load(reference_0_path)")
    if (request.width == null) script.line("width = tensor::shape(reference_0)[1]")
    if (request.height == null) script.line("height = tensor::shape(reference_0)[2]")
    script.line()
    script.loadWithLoras(
        "model",
        "load_dit(model_path, family = $family$modelArgs${placement.loaderOptions(SdDglModule.DIFFUSION)})",
        request.loras,
        "lora"
    )
    val vision = if (request.visionPath != null) ", vision_path = vision_path" else ""
    val split = (if (request.clipLPath != null) ", clip_l_path = clip_l_path" else "") +
        (if (request.t5xxlPath != null) ", t5_path = t5_path" else "")
    script.line("text = load_text_encoder(text_path, family = $family$modelArgs$vision$split${placement.loaderOptions(SdDglModule.TEXT_ENCODER)})")
    script.line("vae = load_vae(vae_path, family = $family$modelArgs${placement.loaderOptions(SdDglModule.VAE)})")
    script.line()
    script.line("encode_rng = make_rng(rng_type, seed = seed)")
    script.line("base = tensor::zeros(latent_shape(vae, width = width, height = height))")
    val latents = mutableListOf<String>()
    val originals = mutableListOf<String>()
    references.indices.forEach { index ->
        if (index > 0) script.line("reference_$index = image::load(reference_${index}_path)")
        script.line("reference_${index}_original = image::to_f32(reference_$index, channels = 3)")
        if (request.resizeBeforeVae) {
            script.line(
                "reference_${index}_pixels = fit_reference_area(reference_${index}_original, " +
                    "math::min(1048576, width * height), 32, mode = \"bilinear\")"
            )
        } else {
            script.line("reference_${index}_pixels = reference_${index}_original")
        }
        script.line("reference_latent_$index = vae_to_dit_latents(vae, vae_encode(vae, reference_${index}_pixels, rng = encode_rng))")
        latents += "reference_latent_$index"
        originals += "reference_${index}_original"
    }
    script.line()
    val media = originals.joinToString(", ", "[", "]")
    val mediaArg = if (request.style == SdDglRefStyle.QWEN) ", media = $media" else ""
    script.line("positive = encode_prompt(text, prompt, width = width, height = height$mediaArg)")
    if (request.style.usesCfg) {
        script.line("negative = encode_prompt(text, negative_prompt, width = width, height = height$mediaArg)")
    }
    val refOptions = ", ref_latents = ${latents.joinToString(", ", "[", "]")}, ref_index_mode = ${dglString(request.refIndexMode)}" +
        if (request.forceRefTimestepZero) ", force_ref_timestep_zero = true" else ""
    val guided = if (request.style.usesCfg) {
        script.line("pos = predictor(model, positive$refOptions)")
        script.line("neg = predictor(model, negative$refOptions)")
        script.line("guided = cfg(pos, neg, scale = cfg_scale)")
        "guided"
    } else {
        script.line("predict = predictor(model, positive$refOptions)")
        "predict"
    }
    val shift = if (request.style == SdDglRefStyle.QWEN) ", flow_shift = ${dglNumber(sampling.flowShift ?: 3.0)}" else ""
    script.line("sigmas = make_sigmas($guided, latent = base, steps = steps, scheduler = scheduler$shift)")
    script.line("rng = make_rng(rng_type, seed = seed)")
    script.line("start = add_noise($guided, base, tensor::randn_like(base, rng = rng), sigma = sigmas[0])")
    val eta = sampling.eta?.let { ", eta = ${dglNumber(it)}" }.orEmpty()
    script.line("latent = sample(start, sigmas, predict = $guided, method = method, rng = rng$eta)")
    script.line("image = vae_decode(vae, dit_to_vae_latents(vae, latent))")
    script.line("image::save(output_path, image)")
    script.line("return {image = image, latent = latent}")
    return script.render()
}
