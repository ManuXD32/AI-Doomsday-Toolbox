package com.example.llamadroid.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-wide "an AI job is running" signal for services that expose no state holder of their
 * own (audio generation queue, Whisper). Metadata only: a counter, no job content.
 * Always pair [begin] with [end] in a finally block, or use [track].
 */
object AiJobActivityTracker {
    private val lock = Any()
    private var count = 0
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    fun begin() = synchronized(lock) {
        count++
        _running.value = true
    }

    fun end() = synchronized(lock) {
        if (count > 0) count--
        _running.value = count > 0
    }

    suspend inline fun <T> track(block: () -> T): T {
        begin()
        try {
            return block()
        } finally {
            end()
        }
    }
}
