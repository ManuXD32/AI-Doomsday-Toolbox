package com.example.llamadroid.service

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream

private const val MAX_PROCESS_OUTPUT_LINE_LENGTH = 16 * 1024

private val ansiControlSequenceRegex =
    Regex("""\u001B\[[0-?]*[ -/]*[@-~]""")

internal const val PROCESS_OUTPUT_QUIET_FLUSH_MS = 400L

/** JVM monotonic clock (works in host tests, unlike SystemClock). */
private fun monotonicMs(): Long = System.nanoTime() / 1_000_000L

internal class ProcessOutputSegmenter {
    internal class Event(val isLog: Boolean, val text: String)

    private val currentLine = StringBuilder()
    private var lastByteAtMs = 0L
    private var flushedText: String? = null

    @Synchronized
    fun feed(chars: CharArray, count: Int, nowMs: Long): List<Event> {
        val events = ArrayList<Event>(2)
        lastByteAtMs = nowMs
        for (index in 0 until count) {
            when (val character = chars[index]) {
                '\r' -> {
                    val text = currentLine.emitSanitized()
                    currentLine.setLength(0)
                    // A segment already delivered by the quiet flush is not repeated.
                    if (text != null && text != flushedText) events += Event(false, text)
                    flushedText = null
                }
                '\n' -> {
                    val text = currentLine.emitSanitized()
                    currentLine.setLength(0)
                    if (text != null) events += Event(true, text)
                    flushedText = null
                }
                else -> if (currentLine.length < MAX_PROCESS_OUTPUT_LINE_LENGTH) currentLine.append(character)
            }
        }
        return events
    }

    /** Delivers the partial segment as progress when no bytes arrived for [quietMs]. */
    @Synchronized
    fun flushIfQuiet(nowMs: Long, quietMs: Long = PROCESS_OUTPUT_QUIET_FLUSH_MS): Event? {
        if (currentLine.isEmpty() || nowMs - lastByteAtMs < quietMs) return null
        val text = currentLine.emitSanitized() ?: return null
        if (text == flushedText) return null
        flushedText = text
        return Event(false, text)
    }

    @Synchronized
    fun finish(): Event? {
        val text = currentLine.emitSanitized()
        currentLine.setLength(0)
        return text?.let { Event(true, it) }
    }
}

internal suspend fun consumeBoundedProcessOutput(
    input: InputStream,
    rawLogOutput: OutputStream? = null,
    onLogLine: suspend (String) -> Unit,
    onProgress: suspend (String) -> Unit
) = withContext(Dispatchers.IO) {
    val segmenter = ProcessOutputSegmenter()
    // The ticker and the reader both deliver events; callers' trackers are not thread-safe.
    val callbackLock = Mutex()
    val ticker = launch {
        while (true) {
            delay(PROCESS_OUTPUT_QUIET_FLUSH_MS / 2)
            segmenter.flushIfQuiet(monotonicMs())?.let { callbackLock.withLock { onProgress(it.text) } }
        }
    }
    try {
        InputStreamReader(input, Charsets.UTF_8).use { reader ->
            val readBuffer = CharArray(4096)
            while (true) {
                val count = reader.read(readBuffer)
                if (count < 0) break

                rawLogOutput?.let { output ->
                    val rawChunk = String(readBuffer, 0, count).toByteArray(Charsets.UTF_8)
                    synchronized(output) {
                        output.write(rawChunk)
                        output.flush()
                    }
                }
                for (event in segmenter.feed(readBuffer, count, monotonicMs())) {
                    callbackLock.withLock { if (event.isLog) onLogLine(event.text) else onProgress(event.text) }
                }
            }
            segmenter.finish()?.let { callbackLock.withLock { onLogLine(it.text) } }
        }
    } finally {
        ticker.cancel()
    }
}

internal fun sanitizeProcessOutputText(text: String): String =
    ansiControlSequenceRegex
        .replace(text, "")
        .trim()
        .take(MAX_PROCESS_OUTPUT_LINE_LENGTH)

private fun StringBuilder.emitSanitized(): String? =
    sanitizeProcessOutputText(toString()).takeIf { it.isNotEmpty() }
