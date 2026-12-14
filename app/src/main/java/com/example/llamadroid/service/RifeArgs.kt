package com.example.llamadroid.service

/** Builds the optional quality flags of librife-ncnn: -x spatial TTA, -z temporal TTA, -u UHD. */
object RifeArgs {
    private val threadSpecRegex = Regex("^\\d+:\\d+:\\d+$")

    fun qualityFlags(config: VideoInterpolationConfig): List<String> = buildList {
        if (config.spatialTta) add("-x")
        if (config.temporalTta) add("-z")
        if (config.uhdMode) add("-u")
    }

    /** Returns [raw] when it is a valid load:proc:save spec, otherwise the default. */
    fun sanitizedThreadSpec(raw: String?, default: String = "1:2:2"): String {
        val trimmed = raw?.trim().orEmpty()
        return if (threadSpecRegex.matches(trimmed) && trimmed.split(":").none { it.toInt() !in 1..32 }) trimmed else default
    }
}
