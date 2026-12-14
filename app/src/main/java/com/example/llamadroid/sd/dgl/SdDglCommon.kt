package com.example.llamadroid.sd.dgl

/** Shared building blocks for the per-feature script builders. */

/** Widening a Float to Double exposes binary noise (0.8f -> 0.800000011920929); go through its decimal text. */
internal fun Float.asDecimal(): Double = toString().toDouble()

internal fun SdDglVaeTiling.literal(): String = buildString {
    append("tiling(")
    val parts = mutableListOf<String>()
    if (tileWidth > 0) parts += "tile_size_w = ${dglInt(tileWidth)}"
    if (tileHeight > 0) parts += "tile_size_h = ${dglInt(tileHeight)}"
    parts += "target_overlap = ${dglNumber(overlap)}"
    if (temporal) parts += "temporal_tiling = true"
    if (extraArgs.isNotBlank()) parts += "extra_args = ${dglString(extraArgs)}"
    append(parts.joinToString(", "))
    append(')')
}

private fun loraStatement(resultVar: String, sourceVar: String, loraVar: String, lora: SdDglLora): String {
    val mode = lora.mode?.let { ", mode = ${dglString(it)}" }.orEmpty()
    return "$resultVar = apply_lora($sourceVar, $loraVar, weight = ${dglNumber(lora.strength)}$mode)"
}

/**
 * Emits `<resultVar> = <loaderExpr>` with each LoRA applied in order. Adapter paths are `var` entries named
 * `<prefix>_<n>_path`, so the escaped literal lives in one place.
 */
internal fun DglScript.loadWithLoras(
    resultVar: String,
    loaderExpr: String,
    loras: List<SdDglLora>,
    prefix: String
) {
    if (loras.isEmpty()) {
        line("$resultVar = $loaderExpr")
        return
    }
    line("${resultVar}_unpatched = $loaderExpr")
    applyLoras(resultVar, "${resultVar}_unpatched", loras, prefix)
}

/** Applies [loras] in order to [sourceVar]; the final binding is [resultVar]. [loras] must not be empty. */
internal fun DglScript.applyLoras(resultVar: String, sourceVar: String, loras: List<SdDglLora>, prefix: String) {
    var current = sourceVar
    loras.forEachIndexed { index, lora ->
        val loraVar = "${prefix}_$index"
        string("${loraVar}_path", lora.path)
        line("$loraVar = load_lora(${loraVar}_path)")
        val next = if (index == loras.lastIndex) resultVar else "${resultVar}_lora_$index"
        line(loraStatement(next, current, loraVar, lora))
        current = next
    }
}

internal fun DglScript.imageVariables(base: SdDglImageBase) {
    string("weights", base.files.weights)
    base.files.vae?.let { string("vae_path", it) }
    base.files.clipL?.let { string("clip_l_path", it) }
    base.files.clipG?.let { string("clip_g_path", it) }
    base.files.t5xxl?.let { string("t5_path", it) }
    base.files.tae?.let { string("tae_path", it) }
    string("output_path", base.outputPath)
    string("prompt", embeddingPrefix(base) + base.prompt)
    string("negative_prompt", base.negativePrompt)
    samplingVariables(base.sampling)
    int("width", base.width)
    int("height", base.height)
}

internal fun DglScript.samplingVariables(sampling: SdDglSampling) {
    variable("seed", dglInt(sampling.seed))
    string("rng_type", sampling.rngType)
    int("steps", sampling.steps)
    number("cfg_scale", sampling.cfgScale)
    string("method", sampling.method)
    string("scheduler", sampling.scheduler)
}

private fun SdDglImageBase.familyOption(): String = family?.let { ", family = ${dglString(it)}" }.orEmpty()

internal fun textEncoderLoader(base: SdDglImageBase): String {
    val files = base.files
    val parts = buildString {
        append(base.familyOption())
        if (files.clipL != null) append(", clip_l_path = clip_l_path")
        if (files.clipG != null) append(", clip_g_path = clip_g_path")
        if (files.t5xxl != null) append(", t5_path = t5_path")
    }
    return "load_text_encoder(weights$parts${base.placement.loaderOptions(SdDglModule.TEXT_ENCODER)})"
}

/** Loads `unet`, `text` and `vae` from a checkpoint (plus optional separate VAE/CLIP/T5 files). */
internal fun DglScript.checkpointLoaders(base: SdDglImageBase) {
    loadWithLoras(
        "unet",
        "load_unet(weights${base.familyOption()}${base.placement.loaderOptions(SdDglModule.DIFFUSION)})",
        base.loras,
        "lora"
    )
    line("text = ${textEncoderLoader(base)}")
    line("vae = ${vaeLoader(base)}")
}

/** `<embedding:path>` markers (`>` and `\\` escaped) that replace the former trigger-word prefix. */
internal fun embeddingPrefix(base: SdDglImageBase): String =
    base.extras.embeddingPaths.joinToString("") { path ->
        "<embedding:" + path.replace("\\", "\\\\").replace(">", "\\>") + "> "
    }

internal const val FIT_CANVAS_FUNCTION = """
fn fit_canvas(input, width, height, mode) {
    shape = tensor::shape(input)
    crop_width = math::min(shape[1], math::floor(shape[2] * width / height))
    crop_height = math::min(shape[2], math::floor(shape[1] * height / width))
    start = [math::floor((shape[1] - crop_width) / 2), math::floor((shape[2] - crop_height) / 2)]
    cropped = tensor::crop(input, axes = [1, 2], start = start, size = [crop_width, crop_height])
    return tensor::interpolate(cropped, size = [width, height], axes = [1, 2], mode = mode)
}
"""

internal const val SLICE_SIGMAS_FUNCTION = """
fn slice_sigmas_by_strength(sigmas, strength) {
    steps = tensor::numel(sigmas) - 1
    retained = math::min(math::floor(steps * strength) + 1, steps)
    return sigmas[steps - retained:]
}
"""

internal const val SDXL_ZERO_FUNCTION = """
fn sdxl_zero_text(cond) {
    zeroed = zero_out(cond, fields = ["crossattn"])
    pooled_zeros = tensor::zeros_like(cond.vector[:1280])
    adm = tensor::replace_slice(cond.vector, pooled_zeros, axis = 0, start = 0)
    return {crossattn = zeroed.crossattn, vector = adm}
}
"""

/** `cache(mode = ..., ...)` literal for `sample(cache = ...)`. */
internal fun SdDglCache.literal(): String {
    val parts = mutableListOf("mode = ${dglString(mode)}")
    options.forEach { (name, value) -> parts += "$name = $value" }
    if (scmMask.isNotBlank()) parts += "scm_mask = ${dglString(scmMask)}"
    return "cache(${parts.joinToString(", ")})"
}

internal fun vaeLoader(base: SdDglImageBase): String {
    base.files.tae?.let { return "load_tae(tae_path${base.placement.loaderOptions(SdDglModule.VAE)})" }
    val source = if (base.files.vae != null) "vae_path" else "weights"
    val scale = base.vaeConvScale?.let { ", conv_scale = ${dglNumber(it)}" }.orEmpty()
    return "load_vae($source${base.familyOption()}$scale${base.placement.loaderOptions(SdDglModule.VAE)})"
}

internal fun vaeDecodeOptions(base: SdDglImageBase): String =
    base.vaeTiling?.let { ", tiling = ${it.literal()}" }.orEmpty()

/**
 * Predictor pair plus guidance. With [slg] the skipped-layer branch is added and the SLG-wrapped `pred` is
 * returned, otherwise `guided`. The return value is the name of the predictor to sample with.
 */
internal fun DglScript.guidance(
    unetVar: String,
    positiveCondition: String,
    negativeCondition: String,
    slg: SdDglSlg?,
    cfgVar: String = "cfg_scale",
    predictorOptions: String = ""
): String {
    line("pos = predictor($unetVar, $positiveCondition$predictorOptions)")
    line("neg = predictor($unetVar, $negativeCondition$predictorOptions)")
    line("guided = cfg(pos, neg, scale = $cfgVar)")
    if (slg == null) return "guided"
    line("skipped = predictor($unetVar, $positiveCondition$predictorOptions, skip_layers = ${dglIntList(slg.layers)})")
    line(
        "pred = slg(guided, pos, skipped, scale = ${dglNumber(slg.scale)}, " +
            "start_step_fraction = ${dglNumber(slg.startFraction)}, stop_step_fraction = ${dglNumber(slg.endFraction)})"
    )
    return "pred"
}
