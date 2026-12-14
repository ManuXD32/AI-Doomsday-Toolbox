package com.example.llamadroid.service

/** Last expert-cache summary printed by llama-server at shutdown (`llama_moe_cache:` lines). */
data class MoeCacheSummary(
    val hits: Long,
    val misses: Long,
    /** Percent 0..100, recomputed from hits/misses when the logged rate is absent. */
    val hitRatePercent: Double,
    /** Direct I/O bytes read, or null when no direct I/O line was printed. */
    val directIoBytes: Long?
)

/**
 * Pure parser for the shutdown lines of `src/llama-moe-cache.cpp`:
 * `llama_moe_cache: <name>: hits = H, misses = M (C on the CPU), hit rate = R%, uploaded = U MiB`
 * and `llama_moe_cache: direct I/O: X MiB read`. A run prints one hits line per ubatch class; the
 * classes are summed and the hit rate recomputed. Only the LAST run in the lines is kept.
 */
object LlamaMoeCacheStats {
    private val HITS = Regex("""llama_moe_cache: (ubatch\s*[<>]=?\s*\d+): hits = (\d+), misses = (\d+)""")
    private val DIRECT = Regex("""llama_moe_cache: direct I/O: ([0-9.,]+) MiB read""")

    fun parse(lines: List<String>): MoeCacheSummary? {
        var hits = 0L
        var misses = 0L
        var direct: Long? = null
        var seen = false
        var sawDirect = false
        val classes = HashSet<String>()
        for (line in lines) {
            val h = HITS.find(line)
            if (h != null) {
                // A direct-I/O line or a repeated class means a later shutdown block starts.
                val cls = h.groupValues[1].replace(Regex("\\s+"), "")
                if (sawDirect || !classes.add(cls)) {
                    hits = 0; misses = 0; direct = null; sawDirect = false
                    classes.clear(); classes.add(cls)
                }
                hits += h.groupValues[2].toLong()
                misses += h.groupValues[3].toLong()
                seen = true
                continue
            }
            val d = DIRECT.find(line) ?: continue
            direct = ((d.groupValues[1].replace(",", ".").toDoubleOrNull() ?: continue) * 1048576.0).toLong()
            sawDirect = true
            seen = true
        }
        if (!seen) return null
        val total = hits + misses
        return MoeCacheSummary(hits, misses, if (total > 0) 100.0 * hits / total else 0.0, direct)
    }
}
