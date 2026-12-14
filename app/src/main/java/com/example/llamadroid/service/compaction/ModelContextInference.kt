package com.example.llamadroid.service.compaction

private const val MIN_INFERRED_CONTEXT = 2_048L
private const val MAX_INFERRED_CONTEXT = 4_000_000L

/** `65k`, `-128k`, ` 32K`: a number glued to `k`, not part of a longer word or decimal. */
private val sizeToken = Regex("""(?<![A-Za-z0-9.])(\d{1,4})[kK](?![A-Za-z0-9])""")

private fun isPowerOfTwo(n: Long) = n > 0L && (n and (n - 1L)) == 0L

/**
 * Context window named in a model id or name, or null. Power-of-two `n` means `n * 1024`; a
 * `p / 1000 == n` match against a power of two `p` (65k -> 65536, 131k -> 131072) uses `p`;
 * otherwise `n * 1000`. Parameter counts (`9B`, `30b`) never match; results outside 2k..4M are ignored.
 */
internal fun inferNativeHarnessContextWindow(vararg texts: String?): Long? {
    for (text in texts) {
        if (text.isNullOrBlank()) continue
        for (match in sizeToken.findAll(text)) {
            val n = match.groupValues[1].toLong()
            val value = when {
                isPowerOfTwo(n) -> n * 1024L
                else -> (11..22).map { 1L shl it }.firstOrNull { it / 1000L == n } ?: (n * 1000L)
            }
            if (value in MIN_INFERRED_CONTEXT..MAX_INFERRED_CONTEXT) return value
        }
    }
    return null
}
