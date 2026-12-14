package com.example.llamadroid.sd.dgl

/**
 * Pure script generator for stable-diffusion.cpp `-M dgl`. One function per feature family; each takes a
 * typed request and returns a complete script. Every string is JSON-escaped and numbers are
 * locale-independent, so request fields can never alter the script structure.
 */
object SdDglScriptBuilder {
    fun ipAdapter(request: SdDglIpAdapterRequest): String = buildIpAdapterScript(request)

    /** PhotoMaker v2 with a user-supplied `.npy` identity embedding; v1 throws [SdDglUnsupportedException]. */
    fun photoMaker(request: SdDglPhotoMakerRequest): String = buildPhotoMakerScript(request)

    fun slgImage(request: SdDglSlgImageRequest): String = buildSlgImageScript(request)

    fun adetailer(request: SdDglADetailerRequest): String = buildADetailerScript(request)

    fun refImageEdit(request: SdDglRefImageEditRequest): String = buildRefImageEditScript(request)

    fun animateDiff(request: SdDglAnimateDiffRequest): String = buildAnimateDiffScript(request)

    /** Wan 2.x video, single model or Wan2.2 high/low-noise split, with optional SLG per pass. */
    fun wan(request: SdDglWanRequest): String = buildWanScript(request)
}

enum class SdDglFeature { IP_ADAPTER, PHOTOMAKER, SLG, ADETAILER, REF_IMAGE, ANIMATEDIFF, WAN }

/**
 * A generation that has to run as a DGL program. [contextArgs] are the process-level flags the DGL context
 * still reads (`-t`, `--mmap`, `--auto-fit`, `--max-vram`, `--rpc-servers`, custom flags, `-v`); backend
 * placement lives in the script loaders instead.
 */
data class SdDglJob(
    val feature: SdDglFeature,
    val script: String,
    val contextArgs: List<String>,
    /** Sampling passes known before the run (Wan split = 2); more are discovered from the master log. */
    val expectedSamplingPasses: Int = 1,
    val outputPath: String
) {
    fun runArgs(scriptPath: String): List<String> = listOf("-M", "dgl", "--script", scriptPath) + contextArgs

    fun checkArgs(scriptPath: String): List<String> = listOf("-M", "dgl", "--script", scriptPath, "--check")

    val scriptFileName: String
        get() = "${feature.name.lowercase()}-${Integer.toHexString(script.hashCode())}.dgl"
}
