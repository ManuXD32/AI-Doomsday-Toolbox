package com.example.llamadroid.onnx

import android.content.Context
import androidx.core.content.edit

/**
 * Persisted ONNX image-generation runtime choices shared by the ONNX image screen and Easy mode.
 * Kept out of SettingsRepository on purpose (file size).
 */
object OnnxImageGenPrefs {
    const val PREFS = "onnx_image_gen_prefs"
    const val KEY_BACKEND = "backend"
    const val KEY_XNNPACK = "xnnpack_enabled"

    /** Unknown or missing names map to CPU. */
    fun parseBackend(name: String?): OnnxRuntimeBackend =
        OnnxRuntimeBackend.entries.firstOrNull { it.name == name } ?: OnnxRuntimeBackend.CPU

    fun backend(context: Context): OnnxRuntimeBackend = parseBackend(
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_BACKEND, null)
    )

    fun setBackend(context: Context, backend: OnnxRuntimeBackend) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString(KEY_BACKEND, backend.name) }
    }

    fun xnnpackEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_XNNPACK, false)

    fun setXnnpackEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(KEY_XNNPACK, enabled) }
    }
}
