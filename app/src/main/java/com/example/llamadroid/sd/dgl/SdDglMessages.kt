package com.example.llamadroid.sd.dgl

import android.content.Context
import com.example.llamadroid.R
import java.io.File

/** Localized user message for a request that cannot run as a DGL script. */
fun sdDglUnsupportedMessage(context: Context, error: SdDglUnsupportedException): String = when (error.reason) {
    SdDglUnsupportedReason.PHOTOMAKER_V1 -> context.getString(R.string.sd_dgl_error_photomaker_v1)
    SdDglUnsupportedReason.PHOTOMAKER_EMBEDDING_REQUIRED -> context.getString(R.string.sd_dgl_error_photomaker_embedding)
    SdDglUnsupportedReason.PHOTOMAKER_ID_IMAGES_REQUIRED -> context.getString(R.string.sd_dgl_error_photomaker_images)
    SdDglUnsupportedReason.ADETAILER_ADVANCED_ARGS -> context.getString(R.string.sd_dgl_error_adetailer_advanced, error.detail)
    SdDglUnsupportedReason.FAMILY_FEATURE -> context.getString(R.string.sd_dgl_error_family_feature, error.detail)
    SdDglUnsupportedReason.VIDEO_WORKFLOW -> context.getString(R.string.sd_dgl_error_video_workflow, error.detail)
    SdDglUnsupportedReason.REF_IMAGE_OPTIONS -> context.getString(R.string.sd_dgl_error_ref_image_options)
    SdDglUnsupportedReason.MISSING_INPUT -> context.getString(R.string.sd_dgl_error_missing_input, error.detail)
    SdDglUnsupportedReason.FEATURE_COMBINATION -> context.getString(R.string.sd_dgl_error_combination, error.detail)
}

/**
 * Runs `--check` on a prepared DGL plan (no-op for native plans). A rejected script becomes an
 * [IllegalStateException] carrying the CLI output, so the caller's normal error path shows it to the user.
 */
fun runSdDglPreflight(context: Context, plan: SdLaunchPlan?, sdBinary: File, environment: Map<String, String>) {
    if (plan == null || plan.dglJob == null) return
    try {
        SdDglRunner.check(sdBinary, plan, environment)
    } catch (e: SdDglCheckFailedException) {
        throw IllegalStateException(context.getString(R.string.sd_dgl_error_check_failed, e.output.trim()), e)
    }
}
