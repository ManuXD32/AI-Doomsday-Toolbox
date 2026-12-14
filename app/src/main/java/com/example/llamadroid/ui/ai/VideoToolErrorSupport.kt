package com.example.llamadroid.ui.ai

import com.example.llamadroid.R
import com.example.llamadroid.sd.SdVideoWorkflow

/** Picks the error shown in a video tool footer: a local (start/copy) error wins over service state. */
internal fun firstVisibleError(vararg candidates: String?): String? =
    candidates.firstOrNull { !it.isNullOrBlank() }

/** Start-button label for Video Generation; first-and-last-frame has its own wording. */
internal fun videoGenStartLabelRes(selectedMode: Int, workflow: SdVideoWorkflow?): Int = when {
    workflow == SdVideoWorkflow.FIRST_LAST_FRAME -> R.string.video_gen_generate_first_last
    selectedMode == 0 -> R.string.video_gen_generate_txt2vid
    else -> R.string.video_gen_generate_img2vid
}

/** The "download the model" preflight hint is hidden while a real (newer) error is shown. */
internal fun showModelRequiredHint(modelInstalled: Boolean, error: String?): Boolean =
    !modelInstalled && error.isNullOrBlank()
