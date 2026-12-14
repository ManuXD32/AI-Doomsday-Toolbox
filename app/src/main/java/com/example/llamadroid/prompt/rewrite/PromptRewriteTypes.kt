package com.example.llamadroid.prompt.rewrite

import com.example.llamadroid.sd.SdModelFamily

enum class PromptRewriteTarget { POSITIVE, NEGATIVE }

enum class PromptRewriteMode {
    TEXT_TO_IMAGE, IMAGE_TO_IMAGE, INPAINT, EDIT, DETAIL, TEXT_TO_VIDEO, IMAGE_TO_VIDEO
}

data class PromptRewriteContext(
    /** Null = unknown, which selects the fallback guide. */
    val family: SdModelFamily?,
    /** "sd1" | "sd2" | "sdxl" ... when known (CHECKPOINT family). */
    val variant: String? = null,
    /** File/display name, used for hints (pony/illustrious/noob/lcm/turbo/lightning/schnell). */
    val modelName: String? = null,
    val mode: PromptRewriteMode,
    /** At or below 1.0 the negative prompt is ignored by the sampler. */
    val cfgScale: Float? = null,
)

data class PromptRewriteGuideInfo(val id: String, val displayName: String, val negativeSupported: Boolean)

sealed interface PromptRewriteState {
    data object Idle : PromptRewriteState
    data class StartingServer(val serverName: String) : PromptRewriteState
    data object Generating : PromptRewriteState
    data class Result(val text: String) : PromptRewriteState
    /** [message] is localized and user-facing. */
    data class Failed(val message: String) : PromptRewriteState
}
