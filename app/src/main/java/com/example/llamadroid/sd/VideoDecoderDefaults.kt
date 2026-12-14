package com.example.llamadroid.sd

/**
 * Decoder defaulting for video runs. Wan and LingBot pad the TAE temporal memory with zeros
 * (tae.hpp), which corrupts the first frames, so the installed full VAE is the default; the TAE
 * stays available only as an explicit user choice.
 */
object VideoDecoderDefaults {
    private val vaePreferredFamilies = setOf(SdVideoFamily.WAN, SdVideoFamily.LINGBOT_VIDEO)

    fun prefersVae(family: SdVideoFamily?, components: SdVideoComponentPaths): Boolean =
        family in vaePreferredFamilies && !components.vaePath.isNullOrBlank()

    /**
     * [requested] is the stored/current TAE flag; [explicit] is true only when the user switched
     * the TAE on by hand. Stale saved or carried-over flags never override the VAE default.
     */
    fun resolveUseTae(
        family: SdVideoFamily?,
        components: SdVideoComponentPaths,
        requested: Boolean,
        explicit: Boolean
    ): Boolean = when {
        !requested -> false
        explicit -> true
        prefersVae(family, components) -> false
        else -> true
    }

    /** True when an options change is the user turning the TAE on without changing the model. */
    fun isExplicitTaeToggle(
        previousUseTae: Boolean,
        nextUseTae: Boolean,
        previousComponents: SdVideoComponentPaths,
        nextComponents: SdVideoComponentPaths
    ): Boolean = nextUseTae && !previousUseTae && previousComponents == nextComponents
}
