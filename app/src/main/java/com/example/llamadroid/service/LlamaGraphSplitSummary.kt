package com.example.llamadroid.service

/**
 * Condenses the ggml scheduler graph dump (`GGML_SCHED_DEBUG=2`, printed at DEBUG level, so the
 * launch needs `-lv 4`) into one session-log line, once per server load:
 * `Graph splits: 5 (HTP0 3, CPU 2); CPU ops: MUL_MAT_ID x12, ADD x4`.
 *
 * Feed every server output line to [observe]. A dump is complete when the next one starts (its
 * `## SPLIT #0` line), so the summary of the first dump is returned at that point and never again.
 * Pure and single-threaded: one instance per launched process.
 */
class LlamaGraphSplitSummary {
    private var splitsByBackend = linkedMapOf<String, Int>()
    private val cpuOps = HashMap<String, Int>()
    private var splitCount = 0
    private var nodeCount = 0
    private var done = false

    /** Returns the summary line exactly once, or null. */
    fun observe(line: String): String? {
        if (done) return null
        SPLIT.find(line)?.let { m ->
            val index = m.groupValues[1].toInt()
            var result: String? = null
            if (index == 0 && splitCount > 0 && nodeCount > 0) {
                result = summary()
                done = true
            }
            if (!done) {
                splitCount++
                splitsByBackend.merge(m.groupValues[2], 1, Int::plus)
            }
            return result
        }
        if (splitCount == 0) return null
        NODE.find(line)?.let { m ->
            nodeCount++
            if (m.groupValues[2].trim().startsWith("CPU", ignoreCase = true)) cpuOps.merge(m.groupValues[1], 1, Int::plus)
        }
        return null
    }

    private fun summary(): String {
        val splits = splitsByBackend.entries.joinToString(", ") { "${it.key} ${it.value}" }
        val ops = cpuOps.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(TOP_OPS).joinToString(", ") { "${it.key} x${it.value}" }
        return "Graph splits: $splitCount ($splits); CPU ops: ${ops.ifEmpty { "none" }}"
    }

    private companion object {
        const val TOP_OPS = 6
        /** `## SPLIT #3: HTP0 # 2 inputs: ...` */
        val SPLIT = Regex("""## SPLIT #(\d+): (\S+) # \d+ inputs""")
        /** `node #  3 ( MUL_MAT_ID):  name (  1K) [CPU   1.wgt ] use=1,c=1:` -> op, backend (5 chars). */
        val NODE = Regex("""node #\s*\d+ \(\s*(\S+?)\s*\): .*?\) \[(.{5}) .{8}\] use=""")
    }
}
