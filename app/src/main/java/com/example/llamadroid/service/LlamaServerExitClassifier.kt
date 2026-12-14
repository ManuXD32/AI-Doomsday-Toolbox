package com.example.llamadroid.service

import android.content.Context
import com.example.llamadroid.R

/** Pure classification of an unexpected llama-server exit from its code, runtime and log tail. */
object LlamaServerExitClassifier {
    enum class Kind { LOW_MEMORY_KILL, ABORT, SEGFAULT, OTHER_ERROR, UNKNOWN }

    data class Result(val kind: Kind, val exitCode: Int, val elapsedMs: Long, val detail: String?)

    private val abortMarkers = listOf("ggml_assert", "cannot run the operation", "ggml_abort")
    private val errorMarkers = listOf("error", "failed", "fatal", "cannot", "can't", "unable", "exception", "assert", "abort")
    private const val DETAIL_MAX = 220

    /** Java reports signal deaths as 128+signal; some wrappers report the negative signal. */
    private fun signalOf(exitCode: Int): Int = when {
        exitCode > 128 -> exitCode - 128
        exitCode < 0 -> -exitCode
        else -> 0
    }

    fun classify(exitCode: Int, elapsedMs: Long, tail: List<String>): Result {
        val lines = tail.map { it.trim() }.filter { it.isNotEmpty() }
        fun last(markers: List<String>) =
            lines.lastOrNull { l -> markers.any { l.lowercase().contains(it) } }?.take(DETAIL_MAX)
        // The first assert is the root cause; later lines are fallout.
        val firstAbort = lines.firstOrNull { l -> abortMarkers.any { l.lowercase().contains(it) } }?.take(DETAIL_MAX)
        return when (signalOf(exitCode)) {
            9 -> Result(Kind.LOW_MEMORY_KILL, exitCode, elapsedMs, null)
            6 -> Result(Kind.ABORT, exitCode, elapsedMs, firstAbort ?: last(errorMarkers))
            11 -> Result(Kind.SEGFAULT, exitCode, elapsedMs, last(errorMarkers) ?: lines.lastOrNull()?.take(DETAIL_MAX))
            else -> if (exitCode == 0) Result(Kind.UNKNOWN, exitCode, elapsedMs, null)
            else Result(Kind.OTHER_ERROR, exitCode, elapsedMs, last(errorMarkers))
        }
    }

    fun formatElapsed(ms: Long): String {
        val s = (ms.coerceAtLeast(0) / 1000.0)
        return if (s < 60) String.format(java.util.Locale.ROOT, "%.1f s", s)
        else "${(s / 60).toInt()} min ${(s % 60).toInt()} s"
    }

    fun message(context: Context, result: Result): String {
        val elapsed = formatElapsed(result.elapsedMs)
        val detail = result.detail
        return when {
            result.kind == Kind.LOW_MEMORY_KILL ->
                context.getString(R.string.llama_exit_low_memory_kill, elapsed)
            result.kind == Kind.ABORT && detail != null ->
                context.getString(R.string.llama_exit_abort, elapsed, detail)
            result.kind == Kind.SEGFAULT ->
                context.getString(R.string.llama_exit_segfault, elapsed, detail ?: "")
            result.kind == Kind.OTHER_ERROR && detail != null ->
                context.getString(R.string.llama_exit_error_line, result.exitCode, elapsed, detail)
            else -> context.getString(R.string.llama_server_process_exited_unexpectedly, result.exitCode)
        }
    }
}
