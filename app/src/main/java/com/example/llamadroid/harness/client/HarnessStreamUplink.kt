package com.example.llamadroid.harness.client

import kotlinx.serialization.json.JsonElement

/**
 * Client-to-server half of a bidirectional Remote stream (DSH 0.2.2 `RemoteStreamHandle<Out, In>`).
 *
 * The handle is created by the caller, passed to [HarnessClient.duplexStream], and bound to the logical
 * stream while the returned flow is collected. Sends before the stream opens, after it ends, or after the
 * physical socket was replaced return `false`; frames are never replayed on a new connection.
 */
class HarnessStreamUplink {
    private val lock = Any()
    private var sender: ((String) -> Boolean)? = null
    private var streamId: String? = null
    private var halfClosed = false

    /** True while the logical stream is open and the uplink has not been half-closed. */
    val isOpen: Boolean get() = synchronized(lock) { sender != null && !halfClosed }

    /** Send one uplink item. Returns false when the stream is not open or the socket refused the frame. */
    fun send(value: JsonElement): Boolean = synchronized(lock) {
        val send = sender
        val id = streamId
        if (send == null || id == null || halfClosed) false else send(streamUplinkItemJson(id, value))
    }

    /** Half-close the uplink; the downlink keeps running. Idempotent. */
    fun end(): Boolean = synchronized(lock) {
        val send = sender
        val id = streamId
        if (send == null || id == null) return@synchronized false
        if (halfClosed) return@synchronized true
        halfClosed = true
        send(streamUplinkEndJson(id))
    }

    internal fun bind(streamId: String, sender: (String) -> Boolean) = synchronized(lock) {
        check(this.sender == null && !halfClosed) { "Harness uplink is already bound" }
        this.streamId = streamId
        this.sender = sender
    }

    internal fun unbind() = synchronized(lock) {
        sender = null
        streamId = null
    }
}
