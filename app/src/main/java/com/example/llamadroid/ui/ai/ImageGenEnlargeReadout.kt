package com.example.llamadroid.ui.ai

/** Matches 4x / x4 tokens (RealESRGAN-x4plus_anime, 4x-UltraSharp); ignores longer numbers such as x264. */
private val SD_UPSCALE_FACTOR_TOKEN = Regex("(?<!\\d)(\\d)[xX]|[xX](\\d)(?!\\d)")

/** Upscale factor encoded in an upscaler filename (`RealESRGAN_x4plus`, `4x-UltraSharp`), limited to 2, 4 and 8. */
internal fun sdUpscaleFactorFromFilename(filename: String): Int? {
    val match = SD_UPSCALE_FACTOR_TOKEN.find(filename) ?: return null
    val detected = (match.groupValues[1].takeIf { it.isNotBlank() } ?: match.groupValues[2]).toIntOrNull()
    return detected?.takeIf { it in listOf(2, 4, 8) }
}

/** Total scale after [repeats] passes of a [factor]x upscaler. */
internal fun sdEnlargeFinalFactor(factor: Int, repeats: Int): Int {
    var total = 1
    repeat(repeats.coerceAtLeast(1)) { total *= factor.coerceAtLeast(1) }
    return total
}

/** Output size of Enlarge: the original size times the final factor (no intermediate fitting). Null when unknown. */
internal fun sdEnlargeOutputSize(original: Pair<Int, Int>?, factor: Int, repeats: Int): Pair<Int, Int>? {
    val (w, h) = original ?: return null
    val total = sdEnlargeFinalFactor(factor, repeats)
    return w * total to h * total
}

/** Real decoded pixel size of the image file at [path] (bounds only), or null when unreadable. */
internal fun sdDecodeImageBounds(path: String?): Pair<Int, Int>? {
    if (path.isNullOrBlank()) return null
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(path, bounds)
    return if (bounds.outWidth > 0 && bounds.outHeight > 0) bounds.outWidth to bounds.outHeight else null
}

/** Size of the file Enlarge will actually read, re-decoded whenever [path] changes (never a stale or canvas size). */
@androidx.compose.runtime.Composable
internal fun rememberEnlargeSourceSize(path: String?): Pair<Int, Int>? =
    androidx.compose.runtime.produceState<Pair<Int, Int>?>(initialValue = null, path) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { sdDecodeImageBounds(path) }
    }.value
