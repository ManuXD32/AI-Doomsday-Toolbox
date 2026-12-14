package com.example.llamadroid.service

import android.graphics.BitmapFactory
import java.io.File

/**
 * R37b WB4: checks the frames written by realsr/realcugan before they are encoded, so a Vulkan
 * (kgsl) fault that still exits 0 and leaves black or wrongly sized frames fails loudly.
 */
object UpscaleFrameValidator {
    sealed interface Verdict {
        data object Ok : Verdict
        data class CountMismatch(val expected: Int, val actual: Int) : Verdict
        data class SizeMismatch(val file: String, val expectedW: Int, val expectedH: Int, val actualW: Int, val actualH: Int) : Verdict
        data class Blank(val file: String) : Verdict
        data class Unreadable(val file: String) : Verdict
    }

    /** Largest luma spread (0..255) still treated as one flat colour. */
    const val FLAT_LUMA_RANGE = 4

    fun sizeMatches(actualW: Int, actualH: Int, expectedW: Int, expectedH: Int): Boolean =
        actualW == expectedW && actualH == expectedH

    /** True when every sampled ARGB pixel has (almost) the same luma, e.g. an all-black frame. */
    fun isUniform(pixels: IntArray): Boolean {
        if (pixels.isEmpty()) return true
        var min = 255
        var max = 0
        for (p in pixels) {
            val luma = (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
            if (luma < min) min = luma
            if (luma > max) max = luma
            if (max - min > FLAT_LUMA_RANGE) return false
        }
        return true
    }

    /** Indices of the first, middle and last frame (deduplicated). */
    fun sampleIndices(count: Int): List<Int> =
        if (count <= 0) emptyList() else listOf(0, count / 2, count - 1).distinct()

    fun judge(
        expectedCount: Int,
        actualCount: Int,
        file: String,
        expectedW: Int,
        expectedH: Int,
        actualW: Int,
        actualH: Int,
        pixels: IntArray
    ): Verdict = when {
        actualCount != expectedCount -> Verdict.CountMismatch(expectedCount, actualCount)
        actualW <= 0 || actualH <= 0 -> Verdict.Unreadable(file)
        !sizeMatches(actualW, actualH, expectedW, expectedH) -> Verdict.SizeMismatch(file, expectedW, expectedH, actualW, actualH)
        isUniform(pixels) -> Verdict.Blank(file)
        else -> Verdict.Ok
    }

    /** Android side: compares sampled output frames against the input frames times [scale]. */
    fun validate(inputDir: File, outputDir: File, scale: Int): Verdict {
        val inputs = inputDir.listFiles { f -> f.extension == "jpg" }?.sortedBy { it.name }.orEmpty()
        val outputs = outputDir.listFiles { f -> f.extension == "jpg" }?.sortedBy { it.name }.orEmpty()
        if (outputs.size != inputs.size) return Verdict.CountMismatch(inputs.size, outputs.size)
        for (index in sampleIndices(outputs.size)) {
            val out = outputs[index]
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(inputs[index].absolutePath, bounds)
            val inW = bounds.outWidth
            val inH = bounds.outHeight
            val outBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(out.absolutePath, outBounds)
            if (outBounds.outWidth <= 0) return Verdict.Unreadable(out.name)
            val sample = BitmapFactory.Options().apply { inSampleSize = 16 }
            val bitmap = BitmapFactory.decodeFile(out.absolutePath, sample) ?: return Verdict.Unreadable(out.name)
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            bitmap.recycle()
            val verdict = judge(
                expectedCount = inputs.size, actualCount = outputs.size, file = out.name,
                expectedW = inW * scale, expectedH = inH * scale,
                actualW = outBounds.outWidth, actualH = outBounds.outHeight, pixels = pixels
            )
            if (verdict != Verdict.Ok) return verdict
        }
        return Verdict.Ok
    }

    /** Log lines the ncnn tools print on a Vulkan device fault (the process can still exit 0). */
    fun isGpuFaultLine(line: String): Boolean {
        val l = line.lowercase()
        return "vkqueuesubmit failed" in l || "vkwaitforfences failed" in l || "device_lost" in l ||
            "device lost" in l || "kgsl" in l && "fault" in l || "gpu fault" in l || "vk_error" in l
    }
}

/** ETA/percent helpers for the Video Upscaler screen. */
object UpscaleProgressFormat {
    fun percent(done: Int, total: Int): Int = if (total <= 0) 0 else (done * 100 / total).coerceIn(0, 100)

    /** Remaining milliseconds, or null until the first frame is finished. */
    fun etaMillis(elapsedMs: Long, done: Int, total: Int): Long? =
        if (done <= 0 || total <= done || elapsedMs <= 0) null else elapsedMs * (total - done) / done

    fun formatEta(ms: Long): String {
        val secs = ms / 1000
        return if (secs >= 3600) "${secs / 3600}h ${(secs % 3600) / 60}m" else "${secs / 60}m ${secs % 60}s"
    }
}
