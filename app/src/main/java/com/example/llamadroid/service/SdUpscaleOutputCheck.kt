package com.example.llamadroid.service

import android.graphics.BitmapFactory
import androidx.core.graphics.get
import java.io.File

/**
 * Guards against sd-cli builds that exit 0 after an upscaler failure and save the unchanged input.
 */
object SdUpscaleOutputCheck {
    private val FAILURE_MARKERS = listOf(
        "unsupported image upscaler weights",
        "sd_upscaler_create failed",
        "upscale failed"
    )

    fun logIndicatesFailure(nativeLog: String): Boolean =
        FAILURE_MARKERS.any { nativeLog.contains(it, ignoreCase = true) }

    /** True when the output is larger than the input in at least one dimension and not smaller in either. */
    fun isEnlarged(inputWidth: Int, inputHeight: Int, outputWidth: Int, outputHeight: Int): Boolean =
        inputWidth > 0 && inputHeight > 0 &&
            outputWidth >= inputWidth && outputHeight >= inputHeight &&
            (outputWidth > inputWidth || outputHeight > inputHeight)

    /** Output must not be smaller than the input. Equal sizes are allowed for 1x restoration models. */
    fun isNotShrunk(inputWidth: Int, inputHeight: Int, outputWidth: Int, outputHeight: Int): Boolean =
        inputWidth > 0 && inputHeight > 0 && outputWidth >= inputWidth && outputHeight >= inputHeight

    /** Mean absolute RGB difference below this means the "result" is the untouched input re-saved. */
    internal const val UNCHANGED_MEAN_DIFF = 0.5

    fun isUnchanged(meanAbsDiff: Double): Boolean = meanAbsDiff < UNCHANGED_MEAN_DIFF

    /** Returns true when the upscale result looks valid. Unreadable bounds fail the check. */
    fun isValid(nativeLog: String, inputPath: String, outputPath: String): Boolean {
        if (logIndicatesFailure(nativeLog)) return false
        val input = bounds(inputPath) ?: return false
        val output = bounds(outputPath) ?: return false
        if (isEnlarged(input.first, input.second, output.first, output.second)) return true
        if (!isNotShrunk(input.first, input.second, output.first, output.second)) return false
        // Same size: valid for a 1x model only if the pixels actually changed.
        val diff = meanAbsDiff(inputPath, outputPath) ?: return false
        return !isUnchanged(diff)
    }

    private fun meanAbsDiff(inputPath: String, outputPath: String): Double? {
        val a = decodeSmall(inputPath) ?: return null
        val b = decodeSmall(outputPath) ?: run { a.recycle(); return null }
        try {
            if (a.width != b.width || a.height != b.height) return null
            var total = 0L
            for (y in 0 until a.height) for (x in 0 until a.width) {
                val p = a[x, y]; val q = b[x, y]
                total += kotlin.math.abs(((p shr 16) and 0xFF) - ((q shr 16) and 0xFF)) +
                    kotlin.math.abs(((p shr 8) and 0xFF) - ((q shr 8) and 0xFF)) +
                    kotlin.math.abs((p and 0xFF) - (q and 0xFF))
            }
            return total.toDouble() / (a.width.toLong() * a.height * 3)
        } finally {
            a.recycle(); b.recycle()
        }
    }

    private fun decodeSmall(path: String): android.graphics.Bitmap? {
        val size = bounds(path) ?: return null
        var sample = 1
        while (maxOf(size.first, size.second) / (sample * 2) >= 256) sample *= 2
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /** Deletes a bogus output and throws [message] when [isValid] fails. */
    fun requireValid(nativeLog: String, inputPath: String, outputPath: String, message: String) {
        if (isValid(nativeLog, inputPath, outputPath)) return
        File(outputPath).takeIf { it.isFile && it.absolutePath != File(inputPath).absolutePath }?.delete()
        throw IllegalStateException(message)
    }

    private fun bounds(path: String): Pair<Int, Int>? {
        if (!File(path).isFile) return null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, options)
        return if (options.outWidth > 0 && options.outHeight > 0) options.outWidth to options.outHeight else null
    }
}
