package com.example.llamadroid.service

import android.content.Context
import android.graphics.BitmapFactory
import com.example.llamadroid.R
import com.example.llamadroid.util.DebugLog
import com.example.llamadroid.util.DeviceAcceleration
import java.io.File

/** M15: detects blank/uniform images that an accelerator engine wrote as a "successful" result. */
object SdOutputSanity {
    private const val TOLERANCE = 2
    private const val UNIFORM_FRACTION = 0.99
    private const val MAX_SIDE = 128

    /** True when more than 99% of [argb] pixels are within +-2 of the mean RGB value (alpha ignored). */
    fun isBlank(argb: IntArray): Boolean {
        if (argb.isEmpty()) return true
        var r = 0L; var g = 0L; var b = 0L
        for (p in argb) {
            r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
        }
        val n = argb.size
        val mr = (r / n).toInt(); val mg = (g / n).toInt(); val mb = (b / n).toInt()
        var near = 0
        for (p in argb) {
            if (kotlin.math.abs(((p shr 16) and 0xFF) - mr) <= TOLERANCE &&
                kotlin.math.abs(((p shr 8) and 0xFF) - mg) <= TOLERANCE &&
                kotlin.math.abs((p and 0xFF) - mb) <= TOLERANCE
            ) near++
        }
        return near.toDouble() / n > UNIFORM_FRACTION
    }

    /** Decodes a downsampled copy of [file]; null when it cannot be decoded (not judged blank). */
    fun isBlankImageFile(file: File): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
        val bmp = BitmapFactory.decodeFile(
            file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return false
        return try {
            val px = IntArray(bmp.width * bmp.height)
            bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            isBlank(px)
        } finally {
            bmp.recycle()
        }
    }
}

/**
 * Throws a retryable accelerator failure (and removes the file) when an accelerator engine saved a blank image.
 * CPU tiers are not judged.
 */
fun sdRejectBlankAcceleratorOutput(context: Context, sdBinary: File, output: File) {
    if (!DeviceAcceleration.isAcceleratorBinary(sdBinary) || !output.isFile) return
    if (!runCatching { SdOutputSanity.isBlankImageFile(output) }.getOrDefault(false)) return
    DebugLog.log("[SdOutputSanity] binary=${sdBinary.name} produced a blank image; rejecting")
    output.delete()
    val engine = sdEngineNameForBinary(sdBinary.name)
    val message = context.getString(
        R.string.sd_engine_error_blank_image,
        engine?.let { context.getString(it.labelRes) } ?: "accelerator"
    )
    throw SdNativeFailureException(
        report = SdFailureReport(
            category = SdFailureCategory.ACCELERATOR_FAILURE,
            exitCode = 0,
            technicalSummary = "blank image output from ${sdBinary.name}"
        ),
        message = message
    )
}
