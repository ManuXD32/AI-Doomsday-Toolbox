package com.example.llamadroid.service

/** Blends one ARGB pixel with the inpaint convention 0 = preserve and 255 = regenerate. */
internal fun compositeInpaintPixel(sourceArgb: Int, generatedArgb: Int, maskValue: Int): Int {
    val amount = maskValue.coerceIn(0, 255)
    if (amount == 0) return sourceArgb
    if (amount == 255) return generatedArgb
    val inverse = 255 - amount

    fun blend(shift: Int): Int {
        val source = sourceArgb ushr shift and 0xff
        val generated = generatedArgb ushr shift and 0xff
        return (source * inverse + generated * amount + 127) / 255
    }

    return (blend(24) shl 24) or
        (blend(16) shl 16) or
        (blend(8) shl 8) or
        blend(0)
}

/** Feather radius in pixels for the inpaint composite edge, scaled to the image size (3..16); none below 32 px. */
internal fun inpaintFeatherRadius(width: Int, height: Int): Int {
    val shortSide = minOf(width, height)
    return if (shortSide < 32) 0 else (shortSide / 80).coerceIn(3, 16)
}

/**
 * Softens the inpaint mask edge with a separable box blur so the regenerated area fades into the preserved pixels
 * instead of leaving a hard rectangular seam. Pixels the user left unmasked (0) stay 0, so the fade only happens
 * inside the repaired area and the original pixels outside it are never altered.
 */
internal fun featherInpaintMask(mask: ByteArray, width: Int, height: Int, radius: Int): ByteArray {
    if (radius <= 0 || width <= 0 || height <= 0) return mask
    val window = radius * 2 + 1
    val horizontal = ByteArray(mask.size)
    for (y in 0 until height) {
        val row = y * width
        var sum = 0
        for (x in -radius..radius) sum += mask[row + x.coerceIn(0, width - 1)].toInt() and 0xff
        for (x in 0 until width) {
            horizontal[row + x] = (sum / window).toByte()
            sum += mask[row + (x + radius + 1).coerceAtMost(width - 1)].toInt() and 0xff
            sum -= mask[row + (x - radius).coerceAtLeast(0)].toInt() and 0xff
        }
    }
    val result = ByteArray(mask.size)
    for (x in 0 until width) {
        var sum = 0
        for (y in -radius..radius) sum += horizontal[y.coerceIn(0, height - 1) * width + x].toInt() and 0xff
        for (y in 0 until height) {
            result[y * width + x] = (sum / window).toByte()
            sum += horizontal[(y + radius + 1).coerceAtMost(height - 1) * width + x].toInt() and 0xff
            sum -= horizontal[(y - radius).coerceAtLeast(0) * width + x].toInt() and 0xff
        }
    }
    for (i in mask.indices) if (mask[i].toInt() == 0) result[i] = 0
    return result
}
