package com.example.llamadroid.service

import android.content.Context
import java.io.File

/** "This session was stopped to free memory for [forName]": the start needed [neededBytes], [availBytes] were free. */
data class RamStopNote(val neededBytes: Long, val availBytes: Long, val forName: String)

/** Diagnostic one-liners of the latest run of a session. */
data class PinnedLines(
    val graphSplits: String?,
    val moeCache: List<String>,
    val ramStop: RamStopNote? = null,
    /** R45 L5: minutes of idleness after which the idle timer stopped the server. */
    val idleStopMinutes: Int? = null
) {
    val isEmpty: Boolean get() = graphSplits == null && moeCache.isEmpty() && ramStop == null && idleStopMinutes == null
}

/**
 * Per-session sidecar that keeps the latest "Graph splits:" line and the `llama_moe_cache:` shutdown
 * lines outside the bounded session log tail (debug output would push them out). Written by the
 * runtime process from [LlamaServerSessionLogStore.appendBatch]; read by the UI process; cleared when
 * a new launch of the session starts. Stateless on purpose: every call goes to the file.
 */
class LlamaSessionPinnedLines(context: Context) {
    private val directory = File(context.applicationContext.filesDir, "llama_server_pinned_lines")

    private fun fileFor(sessionId: String) =
        File(directory, sessionId.replace(Regex("[^A-Za-z0-9._:-]"), "_").take(160).ifBlank { "session" } + ".txt")

    fun capture(sessionId: String, lines: List<String>) {
        val graph = lines.lastOrNull { isGraphLine(it) }
        val moe = lines.filter { isMoeLine(it) }
        if (graph == null && moe.isEmpty()) return
        synchronized(LOCK) {
            val current = readFile(fileFor(sessionId))
            val merged = merge(current, graph, moe)
            writeFile(fileFor(sessionId), merged)
        }
    }

    /** Records why the session was stopped (written by the UI process before/after the stop). */
    fun recordRamStop(sessionId: String, note: RamStopNote) {
        synchronized(LOCK) {
            writeFile(fileFor(sessionId), readFile(fileFor(sessionId)).copy(ramStop = note))
        }
    }

    /** R45 L5: records that the idle timer stopped the session after [minutes] idle minutes. */
    fun recordIdleStop(sessionId: String, minutes: Int) {
        synchronized(LOCK) {
            writeFile(fileFor(sessionId), readFile(fileFor(sessionId)).copy(idleStopMinutes = minutes))
        }
    }

    fun clearRamStop(sessionId: String) {
        synchronized(LOCK) {
            val current = readFile(fileFor(sessionId))
            if (current.ramStop != null) writeFile(fileFor(sessionId), current.copy(ramStop = null))
        }
    }

    fun read(sessionId: String): PinnedLines = synchronized(LOCK) { readFile(fileFor(sessionId)) }

    fun clear(sessionId: String) {
        synchronized(LOCK) { fileFor(sessionId).delete() }
    }

    companion object {
        private val LOCK = Any()
        const val MAX_MOE_LINES = 40
        private const val GRAPH_TAG = "G\t"
        private const val MOE_TAG = "M\t"
        private const val RAM_TAG = "R\t"
        private const val IDLE_TAG = "I\t"

        fun isGraphLine(line: String) = line.contains("Graph splits:")
        fun isMoeLine(line: String) = line.contains("llama_moe_cache:")

        internal fun merge(current: PinnedLines, graph: String?, moe: List<String>): PinnedLines =
            current.copy(graphSplits = graph ?: current.graphSplits, moeCache = (current.moeCache + moe).takeLast(MAX_MOE_LINES))

        internal fun encode(p: PinnedLines): String = buildString {
            p.graphSplits?.let { append(GRAPH_TAG).append(it.replace('\n', ' ')).append('\n') }
            p.moeCache.forEach { append(MOE_TAG).append(it.replace('\n', ' ')).append('\n') }
            p.ramStop?.let {
                val name = it.forName.replace('\n', ' ').replace('\t', ' ')
                append(RAM_TAG).append(it.neededBytes).append('\t').append(it.availBytes).append('\t').append(name).append('\n')
            }
            p.idleStopMinutes?.let { append(IDLE_TAG).append(it).append('\n') }
        }

        internal fun decode(text: String): PinnedLines {
            var graph: String? = null
            var ram: RamStopNote? = null
            var idle: Int? = null
            val moe = ArrayList<String>()
            text.lineSequence().forEach {
                when {
                    it.startsWith(GRAPH_TAG) -> graph = it.removePrefix(GRAPH_TAG)
                    it.startsWith(MOE_TAG) -> moe += it.removePrefix(MOE_TAG)
                    it.startsWith(IDLE_TAG) -> idle = it.removePrefix(IDLE_TAG).trim().toIntOrNull()
                    it.startsWith(RAM_TAG) -> {
                        val parts = it.removePrefix(RAM_TAG).split('\t', limit = 3)
                        val needed = parts.getOrNull(0)?.toLongOrNull()
                        val avail = parts.getOrNull(1)?.toLongOrNull()
                        if (needed != null && avail != null) ram = RamStopNote(needed, avail, parts.getOrElse(2) { "" })
                    }
                }
            }
            return PinnedLines(graph, moe, ram, idle)
        }

        private fun readFile(file: File): PinnedLines =
            runCatching { if (file.isFile) decode(file.readText()) else PinnedLines(null, emptyList()) }
                .getOrDefault(PinnedLines(null, emptyList()))

        private fun writeFile(file: File, p: PinnedLines) {
            runCatching {
                file.parentFile?.mkdirs()
                file.writeText(encode(p))
            }
        }
    }
}

