package com.example.llamadroid.util

import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.withTimeoutOrNull

/** Pure mapping of Play Asset Delivery / Play Feature Delivery error codes to UI error kinds. */
object AssetDownloadErrors {
    enum class Kind {
        /** Sideloaded / non-Play install: Play refuses the request (error -5). */
        PLAY_STORE_REQUIRED,
        NETWORK,
        STORAGE,
        PLAY_STORE_MISSING,
        NOT_OWNED,
        UNAVAILABLE,
        TIMEOUT,
        INTERNAL,
        UNKNOWN
    }

    /** AssetPackErrorCode values. */
    fun fromAssetPackCode(code: Int): Kind = when (code) {
        -5 -> Kind.PLAY_STORE_REQUIRED
        -6, -12 -> Kind.NETWORK
        -10 -> Kind.STORAGE
        -11 -> Kind.PLAY_STORE_MISSING
        -13 -> Kind.NOT_OWNED
        -1, -2, -3, -4, -7 -> Kind.UNAVAILABLE
        -100 -> Kind.INTERNAL
        else -> Kind.UNKNOWN
    }

    /** SplitInstallErrorCode values. */
    fun fromSplitInstallCode(code: Int): Kind = when (code) {
        -5 -> Kind.PLAY_STORE_REQUIRED
        -6 -> Kind.NETWORK
        -10 -> Kind.STORAGE
        -14 -> Kind.PLAY_STORE_MISSING
        -15 -> Kind.NOT_OWNED
        -1, -2, -3, -4, -7, -8, -9, -11, -12, -13 -> Kind.UNAVAILABLE
        -100 -> Kind.INTERNAL
        else -> Kind.UNKNOWN
    }

    class StallTimeoutException(val timeoutMs: Long) : RuntimeException("No progress for ${timeoutMs}ms")

    /**
     * Throws [StallTimeoutException] when no element arrives within [timeoutMs] while the last
     * element (null before the first one) satisfies [isWaiting]. Downstream progress is unaffected.
     */
    fun <T> Flow<T>.failOnStall(timeoutMs: Long, isWaiting: (T?) -> Boolean): Flow<T> {
        val upstream = this
        return flow {
            coroutineScope {
                val channel: ReceiveChannel<T> = upstream.produceIn(this)
                try {
                    var last: T? = null
                    while (true) {
                        val result = if (isWaiting(last)) {
                            withTimeoutOrNull(timeoutMs) { channel.receiveCatching() }
                                ?: throw StallTimeoutException(timeoutMs)
                        } else {
                            channel.receiveCatching()
                        }
                        if (result.isClosed) {
                            result.exceptionOrNull()?.let { throw it }
                            break
                        }
                        val value = result.getOrThrow()
                        last = value
                        emit(value)
                    }
                } finally {
                    channel.cancel()
                }
            }
        }
    }
}
