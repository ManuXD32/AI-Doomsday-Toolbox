package com.example.llamadroid.util

import com.example.llamadroid.util.AssetDownloadErrors.Kind
import com.example.llamadroid.util.AssetDownloadErrors.failOnStall
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AssetDownloadErrorsTest {
    @Test
    fun `error minus five maps to play store required for both families`() {
        assertEquals(Kind.PLAY_STORE_REQUIRED, AssetDownloadErrors.fromAssetPackCode(-5))
        assertEquals(Kind.PLAY_STORE_REQUIRED, AssetDownloadErrors.fromSplitInstallCode(-5))
    }

    @Test
    fun `common codes map to readable kinds`() {
        assertEquals(Kind.NETWORK, AssetDownloadErrors.fromAssetPackCode(-6))
        assertEquals(Kind.STORAGE, AssetDownloadErrors.fromAssetPackCode(-10))
        assertEquals(Kind.PLAY_STORE_MISSING, AssetDownloadErrors.fromSplitInstallCode(-14))
        assertEquals(Kind.NOT_OWNED, AssetDownloadErrors.fromSplitInstallCode(-15))
        assertEquals(Kind.INTERNAL, AssetDownloadErrors.fromAssetPackCode(-100))
        assertEquals(Kind.UNKNOWN, AssetDownloadErrors.fromAssetPackCode(-999))
    }

    @Test
    fun `stalled pending flow times out`() = runBlocking {
        val upstream = flow<Int> { emit(1); delay(5_000) }
        try {
            upstream.failOnStall(100) { it == null || it == 1 }.toList()
            fail("expected timeout")
        } catch (e: AssetDownloadErrors.StallTimeoutException) {
            assertEquals(100L, e.timeoutMs)
        }
    }

    @Test
    fun `progress past waiting state is not timed out and closed flow completes`() = runBlocking {
        val upstream = flow { emit(1); emit(2); delay(300); emit(3) }
        val out = upstream.failOnStall(100) { it == null || it == 1 }.toList()
        assertEquals(listOf(1, 2, 3), out)
    }

    @Test
    fun `upstream cleanup runs when the stall operator cancels`() = runBlocking {
        var closed = false
        val upstream = callbackFlow<Int> { awaitClose { closed = true } }
        try {
            upstream.failOnStall(50) { true }.toList()
        } catch (_: AssetDownloadErrors.StallTimeoutException) {
        }
        delay(50)
        assertTrue(closed)
    }
}
