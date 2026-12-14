package com.example.llamadroid.service

import org.junit.Test
import org.junit.Assert.assertEquals

class SdRpcMaxVramWorkaroundTest {
    @Test fun singleRpc() = assertEquals("3.5", sdRpcSafeMaxVramSpec("RPC0=3.5"))
    @Test fun twoRpcUsesLargest() = assertEquals("12", sdRpcSafeMaxVramSpec("RPC0=3.5,RPC1=12"))
    @Test fun cpuPlusRpcDropsCpu() = assertEquals("3.5", sdRpcSafeMaxVramSpec("cpu=8,rpc0=3.5"))
    @Test fun cpuOnlyUnchanged() = assertEquals("cpu=8", sdRpcSafeMaxVramSpec("cpu=8"))
    @Test fun plainUnchanged() = assertEquals("3.5", sdRpcSafeMaxVramSpec("3.5"))
    @Test fun blankUnchanged() = assertEquals("", sdRpcSafeMaxVramSpec(""))
}
