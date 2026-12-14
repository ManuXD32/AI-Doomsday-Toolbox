package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HexagonNoHostTest {
    @Test
    fun detectsTheIovaFailureText() {
        assertTrue(HexagonNoHost.isIovaFailure("E ggml-hex: HTP0 possibly out of IOVA space, try --no-host"))
        assertTrue(HexagonNoHost.isIovaFailure("libc++abi: terminating due to fastrpc_mmap failed"))
        assertFalse(HexagonNoHost.isIovaFailure("ggml-hex: HTP0 session opened"))
        assertFalse(HexagonNoHost.isIovaFailure(null))
    }

    @Test
    fun serverArgsOnlyForHexagonAndNotDuplicated() {
        assertEquals(listOf("--no-host"), HexagonNoHost.serverArgs(true, hexagon = true, customFlagsArgs = emptyList()))
        assertTrue(HexagonNoHost.serverArgs(true, hexagon = false, customFlagsArgs = emptyList()).isEmpty())
        assertTrue(HexagonNoHost.serverArgs(false, hexagon = true, customFlagsArgs = emptyList()).isEmpty())
        assertTrue(HexagonNoHost.serverArgs(true, hexagon = true, customFlagsArgs = listOf("--no-host")).isEmpty())
    }

    @Test
    fun benchArgsAndParserOnlyAddNoHostForHexagon() {
        val hex = AcceleratorBenchmarkParser.llamaBenchArgs("/b", "/m", hexagon = true, opencl = false, hexagonNoHost = true)
        assertEquals(listOf("--no-host", "1"), hex.takeLast(2))
        val cpu = AcceleratorBenchmarkParser.llamaBenchArgs("/b", "/m", hexagon = false, opencl = false, hexagonNoHost = true)
        assertFalse("--no-host" in cpu)
        val plain = AcceleratorBenchmarkParser.llamaBenchArgs("/b", "/m", hexagon = true, opencl = false)
        assertFalse("--no-host" in plain)
    }

    @Test
    fun retryHappensOnceForUnexpectedHexagonIovaExit() {
        fun retry(hexagon: Boolean = true, ok: Boolean = false, stopped: Boolean = false, seen: Boolean = true, already: Boolean = false) =
            HexagonNoHost.shouldRetry(hexagon, ok, stopped, seen, already)
        assertTrue(retry())
        assertFalse(retry(already = true))
        assertFalse(retry(hexagon = false))
        assertFalse(retry(ok = true))
        assertFalse(retry(stopped = true))
        assertFalse(retry(seen = false))
    }

    @Test
    fun profileChoiceWinsOverSavedModelChoice() {
        assertEquals(true, HexagonNoHost.resolve(null, true))
        assertEquals(false, HexagonNoHost.resolve(false, true))
        assertEquals(true, HexagonNoHost.resolve(true, null))
        assertEquals(false, HexagonNoHost.resolve(null, null))
    }

    @Test
    fun profileFieldIsAdditiveAndMapsToTheLaunchConfig() {
        val profile = LlamaServerLaunchProfile(modelPath = "/m.gguf")
        assertNull(profile.hexagonNoHost)
        assertFalse(profile.toLlamaConfig().hexagonNoHost)
        assertTrue(profile.copy(hexagonNoHost = true).toLlamaConfig().hexagonNoHost)
        assertEquals(7, LlamaServerLaunchProfile.SCHEMA_VERSION)
    }

    @Test
    fun matchesRealE4bLineAndResultOutput() {
        val line = "E ggml-hex: HTP0 possibly out of IOVA space, try --no-host"
        val result = ProcessRunResult(1, false, false, recentOutput = listOf("x", line))
        assertTrue(HexagonNoHost.resultShowsIova(result))
        assertTrue(HexagonNoHost.resultShowsIova(ProcessRunResult(1, false, false, startupFailureMessage = line)))
        assertFalse(HexagonNoHost.resultShowsIova(ProcessRunResult(1, false, false, recentOutput = listOf("ok"))))
        assertFalse(HexagonNoHost.resultShowsIova(null))
    }

    @Test
    fun retryDecisionUsesResultOutputAndSkipsWhenAlreadyNoHost() {
        assertTrue(HexagonNoHost.shouldRetry(true, false, false, iovaFailureSeen = true, alreadyNoHost = false))
        assertFalse(HexagonNoHost.shouldRetry(true, false, false, iovaFailureSeen = true, alreadyNoHost = true))
        assertFalse(NpuSessionFailureMessage.isIovaFailureWithNoHost("IOVA", noHostApplied = false))
        assertTrue(NpuSessionFailureMessage.isIovaFailureWithNoHost("HTP0 possibly out of IOVA space", noHostApplied = true))
        assertTrue(NpuSessionFailureMessage.isIovaFailureWithNoHost("exited", noHostApplied = true, iovaSeen = true))
        assertFalse(NpuSessionFailureMessage.isIovaFailureWithNoHost("exited", noHostApplied = true))
    }
}
