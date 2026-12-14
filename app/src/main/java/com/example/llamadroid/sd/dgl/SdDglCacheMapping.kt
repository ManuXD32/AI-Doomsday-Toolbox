package com.example.llamadroid.sd.dgl

/**
 * Translates `--cache-mode/--cache-option/--scm-mask` into `cache(...)` arguments, following the key mapping of the
 * stable-diffusion.cpp CLI (`examples/common/common.cpp`): `threshold` is `reuse_threshold` for easycache/ucache and
 * `residual_diff_threshold` otherwise; `warmup` is `spectrum_warmup_steps` for spectrum, else `max_warmup_steps`.
 * `Fn`/`Bn` are accepted and ignored (DGL has no block-level caching). Returns null when no cache is selected.
 */
internal fun sdDglCache(mode: String?, option: String, scmMask: String): SdDglCache? {
    val name = mode?.trim()?.takeIf { it.isNotEmpty() }?.replace('-', '_') ?: return null
    if (name == "disabled") return null
    val options = linkedMapOf<String, String>()
    fun bad(key: String): Nothing = throw SdDglUnsupportedException(SdDglUnsupportedReason.FEATURE_COMBINATION, "cache option $key")
    option.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { token ->
        val key = token.substringBefore('=', "").trim()
        val value = token.substringAfter('=', "").trim()
        if (key.isEmpty() || '=' !in token) bad(token)
        fun num() = value.toDoubleOrNull()?.takeIf(Double::isFinite)?.let(::dglNumber) ?: bad(key)
        fun int() = value.toIntOrNull()?.let(::dglInt) ?: bad(key)
        fun flag() = value.toDoubleOrNull()?.let { dglBool(it != 0.0) } ?: bad(key)
        when (key) {
            "threshold" -> options[if (name == "easycache" || name == "ucache") "reuse_threshold" else "residual_diff_threshold"] = num()
            "start" -> options["start_percent"] = num()
            "end" -> options["end_percent"] = num()
            "decay" -> options["error_decay_rate"] = num()
            "relative" -> options["use_relative_threshold"] = flag()
            "reset" -> options["reset_error_on_compute"] = flag()
            "Fn", "fn", "Bn", "bn" -> if ((value.toIntOrNull() ?: -1) < 0) bad(key)
            "warmup" -> options[if (name == "spectrum") "spectrum_warmup_steps" else "max_warmup_steps"] = int()
            "w" -> options["spectrum_w"] = num()
            "m" -> options["spectrum_m"] = int()
            "lam" -> options["spectrum_lam"] = num()
            "window" -> options["spectrum_window_size"] = int()
            "flex" -> options["spectrum_flex_window"] = num()
            "stop" -> options["spectrum_stop_percent"] = num()
            else -> bad(key)
        }
    }
    return SdDglCache(name, options, scmMask.trim())
}
