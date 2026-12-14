package com.example.llamadroid.onnx

import android.content.Context
import com.example.llamadroid.R
import java.io.File

/**
 * Best-effort NNAPI hardware probe. Java has no NNAPI device listing, so we look for the
 * `android.hardware.neuralnetworks` HAL in the vintf manifests. Without it NNAPI only offers Android's
 * `nnapi-reference` CPU device, so "NNAPI" gives no speedup and ONNX Runtime ends up on CPU anyway.
 */
enum class OnnxNnapiHardware { HARDWARE_DRIVER, REFERENCE_ONLY, UNKNOWN }

object OnnxNnapiDevices {
    /** Stable token (not user text); the UI maps it with [localizeWarning]. Format: `token:<component>`. */
    const val NO_DRIVER_TOKEN = "adt:nnapi_no_driver"
    private const val HAL = "android.hardware.neuralnetworks"

    private val manifestFiles = listOf(
        "/vendor/etc/vintf/manifest.xml",
        "/vendor/manifest.xml",
        "/odm/etc/vintf/manifest.xml",
        "/odm/etc/vintf/manifest",
        "/vendor/etc/vintf/manifest"
    )

    /** [manifests] are the readable manifest texts; empty means nothing could be read. */
    fun classify(manifests: List<String>): OnnxNnapiHardware = when {
        manifests.isEmpty() -> OnnxNnapiHardware.UNKNOWN
        manifests.any { it.contains(HAL) } -> OnnxNnapiHardware.HARDWARE_DRIVER
        else -> OnnxNnapiHardware.REFERENCE_ONLY
    }

    val hardware: OnnxNnapiHardware by lazy {
        runCatching { classify(readManifests()) }.getOrDefault(OnnxNnapiHardware.UNKNOWN)
    }

    private fun readManifests(): List<String> {
        val texts = mutableListOf<String>()
        for (path in manifestFiles) {
            val f = File(path)
            if (f.isFile && f.canRead()) runCatching { texts += f.readText() }
            else if (f.isDirectory) f.listFiles()?.filter { it.isFile && it.canRead() }?.forEach { c ->
                runCatching { texts += c.readText() }
            }
        }
        return texts
    }

    /** Warning to attach to a component that resolved to NNAPI, or null when hardware exists/unknown. */
    fun resolvedWarning(hardware: OnnxNnapiHardware, componentLabel: String): String? =
        if (hardware == OnnxNnapiHardware.REFERENCE_ONLY) "$NO_DRIVER_TOKEN:$componentLabel" else null

    /** Replaces [NO_DRIVER_TOKEN] lines in a (possibly newline-joined) warning with localized text. */
    fun localizeWarning(context: Context, warning: String): String =
        warning.lines().joinToString("\n") { line ->
            if (line.startsWith("$NO_DRIVER_TOKEN:")) {
                context.getString(R.string.onnx_nnapi_no_driver_warning, line.removePrefix("$NO_DRIVER_TOKEN:"))
            } else line
        }
}
