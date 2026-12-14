package com.example.llamadroid.service

/**
 * Builds the "Details" text of a failed benchmark row: every OpenCL loader / ggml OpenCL line plus the last
 * stderr lines. The lines only carry library paths, dlerror text and platform counts (no user content).
 */
object AcceleratorDiagnostics {
    const val MAX_LINES = 60
    const val TAIL_LINES = 20
    private const val MAX_LINE_CHARS = 400
    private val PREFIXES = listOf("aidoom_opencl:", "ggml_opencl:")

    fun isOpenClLine(line: String): Boolean {
        val trimmed = line.trimStart()
        return PREFIXES.any { trimmed.startsWith(it) }
    }

    /** All OpenCL diagnostic lines found in [text], in order, trimmed and length-capped. */
    fun openClLines(text: String?): List<String> =
        text.orEmpty().lineSequence().map { it.trim() }.filter { isOpenClLine(it) }
            .map { it.take(MAX_LINE_CHARS) }.toList()

    /** Max size of the details text (about 3 KB). */
    const val MAX_DETAIL_CHARS = 3_000

    /** Last [TAIL_LINES] non-empty lines of stdout then stderr (any prefix), trimmed and length-capped. */
    fun tailLines(stdout: String?, stderr: String?): List<String> =
        (stdout.orEmpty().lineSequence() + stderr.orEmpty().lineSequence())
            .map { it.trim() }.filter { it.isNotEmpty() }
            .toList().takeLast(TAIL_LINES).map { it.take(MAX_LINE_CHARS) }

    /** "Exit code 139 (SIGSEGV)", "Exit code 1" or "Killed / timed out" for exit -1. */
    fun describeExit(exit: Int): String = when {
        exit < 0 -> "Process killed or timed out"
        exit > 128 -> "Exit code $exit (${signalName(exit - 128)})"
        else -> "Exit code $exit"
    }

    fun signalName(signal: Int): String = when (signal) {
        1 -> "SIGHUP"
        2 -> "SIGINT"
        4 -> "SIGILL"
        6 -> "SIGABRT"
        7 -> "SIGBUS"
        8 -> "SIGFPE"
        9 -> "SIGKILL"
        11 -> "SIGSEGV"
        13 -> "SIGPIPE"
        15 -> "SIGTERM"
        else -> "signal $signal"
    }

    /** True when an accelerator device was initialised (ggml device line) but the run produced no result. */
    fun crashedAfterInit(stdout: String?, stderr: String?): Boolean =
        AcceleratorBenchmarkParser.hasOpenClDevice(stderr) || AcceleratorBenchmarkParser.hasOpenClDevice(stdout) ||
            listOf(stdout, stderr).any { out ->
                out.orEmpty().lineSequence().any { l ->
                    val t = l.lowercase()
                    ("ggml_hexagon" in t || "ggml-hex:" in t) && ("session" in t || "device" in t || "htp" in t) ||
                        "using vulkan" in t || "ggml_vulkan: found" in t
                }
            }

    /**
     * Exit description, then OpenCL lines, then the last [TAIL_LINES] non-empty stdout/stderr lines not already
     * listed; bounded to [MAX_LINES] lines and [MAX_DETAIL_CHARS] chars.
     */
    fun details(stdout: String?, stderr: String?, exit: Int? = null): String? {
        val cl = (openClLines(stderr) + openClLines(stdout)).distinct()
        val tail = tailLines(stdout, stderr).filterNot { it in cl }
        val all = listOfNotNull(exit?.let { describeExit(it) }) + cl + tail
        if (all.isEmpty()) return null
        val text = all.take(MAX_LINES).joinToString("\n")
        return if (text.length > MAX_DETAIL_CHARS) text.takeLast(MAX_DETAIL_CHARS) else text
    }

    /** Lines safe to put in DebugLog: only the OpenCL loader lines. */
    fun debugLines(stdout: String?, stderr: String?): List<String> =
        (openClLines(stderr) + openClLines(stdout)).distinct().take(MAX_LINES)
}
