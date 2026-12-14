package com.example.llamadroid.harness

import com.example.llamadroid.harness.client.HarnessStreamUplink
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Ordered, flow-controlled input for one `terminal/attach` stream (DSH 0.2.2).
 *
 * Commands are numbered consecutively from 1 per attachment, are never replayed after a disconnect and
 * stay queued while the carrier's encoded-frame window (`snapshot.inputWindow`) has no room; the server's
 * `ack` frames release the window. All methods are thread-safe.
 */
internal class HarnessTerminalInput(private val uplink: HarnessStreamUplink) {
    /** Carrier window advertised in the snapshot; null means the carrier imposes no limit. */
    data class Window(val maxBytes: Long, val frameOverheadBytes: Int)

    private class Queued(val sequence: Int, val command: JsonObject, val frameBytes: Long)

    private val lock = Any()
    private var window: Window? = null
    private var writableNow = false
    private var sequence = 0
    private var inFlightBytes = 0L
    private var queuedBytes = 0L
    private val inFlight = HashMap<Int, Long>()
    private val queue = ArrayDeque<Queued>()
    private var failure: String? = null

    /** Last refusal reported by the server (`read-only` / `not-running`), for diagnostics. */
    @Volatile var lastRefusal: String? = null
        private set

    val writable: Boolean get() = synchronized(lock) { writableNow }

    /** Applied from every `snapshot` and `state` frame. */
    fun update(window: Window?, writable: Boolean) = synchronized(lock) {
        if (window != null) this.window = window
        writableNow = writable
        flushLocked()
        Unit
    }

    fun write(data: String, typed: Boolean) {
        if (data.isEmpty()) return
        require(data.toByteArray().size <= MAX_INPUT_BYTES) { "TERMINAL_INPUT_TOO_LARGE" }
        enqueue { seq ->
            buildJsonObject {
                put("type", "write"); put("sequence", seq); put("data", data)
                if (typed) put("typed", true)
            }
        }
    }

    /** Silently ignored while this attachment is not the writable controller (as the reference client). */
    fun resize(columns: Int, rows: Int) {
        if (!writable) return
        enqueue { seq -> buildJsonObject { put("type", "resize"); put("sequence", seq); put("cols", columns); put("rows", rows) } }
    }

    /** `{type:'ack', sequence, refusal?}`: releases the window; a refusal is recorded, never replayed. */
    fun acknowledge(sequence: Int, refusal: String?) = synchronized(lock) {
        inFlight.remove(sequence)?.let { inFlightBytes -= it }
        if (refusal != null) lastRefusal = refusal
        flushLocked()
        Unit
    }

    private fun enqueue(build: (Int) -> JsonObject) = synchronized(lock) {
        check(failure == null) { failure ?: "TERMINAL_INPUT_FAILED" }
        check(writableNow) { "TERMINAL_NOT_WRITABLE" }
        val next = sequence + 1
        val command = build(next)
        val overhead = window?.frameOverheadBytes ?: 0
        val bytes = command.toString().toByteArray().size.toLong() + overhead
        window?.let { require(bytes <= it.maxBytes) { "TERMINAL_INPUT_TOO_LARGE" } }
        require(queuedBytes + inFlightBytes + bytes <= MAX_BUFFERED_BYTES) { "TERMINAL_INPUT_BACKPRESSURE" }
        sequence = next
        queue.addLast(Queued(next, command, bytes))
        queuedBytes += bytes
        check(flushLocked()) { "TERMINAL_INPUT_STREAM_CLOSED" }
    }

    /** Sends what the window allows; false once the uplink refused a frame (the stream is gone). */
    private fun flushLocked(): Boolean {
        if (!writableNow) return true
        while (true) {
            val next = queue.firstOrNull() ?: return true
            val limit = window?.maxBytes
            if (limit != null && inFlightBytes + next.frameBytes > limit) return true
            queue.removeFirst()
            queuedBytes -= next.frameBytes
            if (!uplink.send(next.command)) {
                failure = "TERMINAL_INPUT_STREAM_CLOSED"
                queue.clear(); queuedBytes = 0
                return false
            }
            inFlight[next.sequence] = next.frameBytes
            inFlightBytes += next.frameBytes
        }
    }

    companion object {
        const val MAX_INPUT_BYTES = 64 * 1024
        const val MAX_BUFFERED_BYTES = 1024 * 1024L
    }
}
