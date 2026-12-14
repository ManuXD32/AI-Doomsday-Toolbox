package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SdDistributedFailureMessageTest {
    private val rt = SdDistributedRuntimeConfig(enabled = true, rpcServers = "10.0.2.2:50062, 192.168.1.5:50052", maxVramSpec = "RPC0=3.5")

    private fun report(out: List<String>, exit: Int = 1, cat: SdFailureCategory = SdFailureCategory.UNKNOWN_NATIVE_FAILURE, signal: Int? = null) =
        SdFailureReport(cat, exit, signal, null, "", out)

    @Test fun onlyCtxCreateFailed() = assertTrue(isSdDistributedStartFailure(report(listOf("[I] sd_ctx_create failed")), rt))
    @Test fun noOutputAtAll() = assertTrue(isSdDistributedStartFailure(report(emptyList()), rt))
    @Test fun ctxCreateAsErrorLine() = assertTrue(isSdDistributedStartFailure(report(listOf("[E] sd_ctx_create failed")), rt))
    @Test fun otherErrorLineKeepsNativeWording() =
        assertFalse(isSdDistributedStartFailure(report(listOf("[E] diffusion compute failed", "[I] sd_ctx_create failed")), rt))
    @Test fun disabledOrNoRpc() {
        assertFalse(isSdDistributedStartFailure(report(emptyList()), rt.copy(enabled = false)))
        assertFalse(isSdDistributedStartFailure(report(emptyList()), rt.copy(rpcServers = "")))
        assertFalse(isSdDistributedStartFailure(report(emptyList()), null))
    }
    @Test fun signalOrOtherCategoryExcluded() {
        assertFalse(isSdDistributedStartFailure(report(emptyList(), exit = 139, signal = 11), rt))
        assertFalse(isSdDistributedStartFailure(report(emptyList(), cat = SdFailureCategory.OUT_OF_MEMORY), rt))
    }
    @Test fun helperList() = assertEquals("a:1, b:2", sdDistributedHelperList(" a:1 ,b:2,, "))
}
