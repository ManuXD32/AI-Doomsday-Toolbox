package com.example.llamadroid.service

import com.example.llamadroid.data.SettingsRepository
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LlamaServerStartPolicyTest {
    private val hexagon = File("libllama_server_snapdragon_hexagon.so")
    private val opencl = File("libllama_server_snapdragon_opencl.so")

    @Test
    fun explicitAcceleratorSelectionIsDetected() {
        assertTrue(LlamaServerStartPolicy.isExplicitAccelerator(SettingsRepository.NATIVE_BINARY_LLM_HEXAGON, true))
        assertFalse(LlamaServerStartPolicy.isExplicitAccelerator(SettingsRepository.NATIVE_BINARY_AUTO, true))
        assertFalse(LlamaServerStartPolicy.isExplicitAccelerator(null, true))
        assertFalse(LlamaServerStartPolicy.isExplicitAccelerator(SettingsRepository.NATIVE_BINARY_CPU_DOTPROD, false))
        assertFalse(LlamaServerStartPolicy.isExplicitAccelerator(SettingsRepository.NATIVE_BINARY_LLM_HEXAGON, false))
    }

    @Test
    fun cardWithoutEngineInheritsGlobalNpuAndCardOverridesIt() {
        val npu = SettingsRepository.NATIVE_BINARY_LLM_HEXAGON
        val inherited = LlamaServerStartPolicy.resolveSelection(null, npu)
        assertEquals(npu, inherited)
        // Inherited NPU with a CPU binary resolved must be an explicit error, never a silent CPU run.
        assertTrue(LlamaServerStartPolicy.explicitEngineMissing(inherited, resolvedIsAccelerator = false))
        assertFalse(LlamaServerStartPolicy.explicitEngineMissing(inherited, resolvedIsAccelerator = true))
        val cardCpu = LlamaServerStartPolicy.resolveSelection(SettingsRepository.NATIVE_BINARY_CPU_I8MM, npu)
        assertEquals(SettingsRepository.NATIVE_BINARY_CPU_I8MM, cardCpu)
        assertFalse(LlamaServerStartPolicy.explicitEngineMissing(cardCpu, resolvedIsAccelerator = false))
        assertFalse(LlamaServerStartPolicy.explicitEngineMissing(
            LlamaServerStartPolicy.resolveSelection(null, SettingsRepository.NATIVE_BINARY_AUTO), false))
    }

    @Test
    fun explicitEngineHasNoCpuFallbackAndNoAlternateAccelerator() {
        assertFalse(LlamaServerStartPolicy.allowCpuFallback(explicit = true))
        assertTrue(LlamaServerStartPolicy.allowCpuFallback(explicit = false))
        val explicit = LlamaServerStartPolicy.candidates(hexagon, true, true, { listOf(opencl) }) { true }
        assertEquals(listOf(hexagon), explicit)
        val auto = LlamaServerStartPolicy.candidates(hexagon, true, false, { listOf(opencl, hexagon) }) { true }
        assertEquals(listOf(hexagon, opencl), auto)
    }

    @Test
    fun classifyMatchesLegacyOrder() {
        fun r(ready: Boolean = false, stopped: Boolean = false, unavailable: Boolean = false) =
            ProcessRunResult(1, ready, stopped, acceleratorBackendUnavailable = unavailable)
        val c = LlamaServerStartPolicy.CandidateOutcome.values()
        assertEquals(c[0], LlamaServerStartPolicy.classify(r(unavailable = true), true))
        assertEquals(LlamaServerStartPolicy.CandidateOutcome.STOPPED, LlamaServerStartPolicy.classify(r(stopped = true), true))
        assertEquals(LlamaServerStartPolicy.CandidateOutcome.EXITED_BEFORE_READY, LlamaServerStartPolicy.classify(r(), true))
        assertEquals(LlamaServerStartPolicy.CandidateOutcome.DONE, LlamaServerStartPolicy.classify(r(), false))
        assertEquals(LlamaServerStartPolicy.CandidateOutcome.DONE, LlamaServerStartPolicy.classify(r(ready = true), true))
    }

    @Test
    fun nativeReasonPrefersIovaLineAndIsBounded() {
        val out = listOf("load: ok", "E ggml-hex: some error", "E ggml-hex: HTP0 possibly out of IOVA space, try --no-host")
        assertTrue(LlamaServerStartPolicy.nativeReason(out, "x", "y").contains("out of IOVA space"))
        assertEquals("startup", LlamaServerStartPolicy.nativeReason(emptyList(), "startup", "ex"))
        assertEquals("ex", LlamaServerStartPolicy.nativeReason(emptyList(), null, "ex"))
        val long = "error " + "a".repeat(500)
        assertEquals(LlamaServerStartPolicy.REASON_MAX_CHARS, LlamaServerStartPolicy.nativeReason(listOf(long), null, null).length)
    }

    @Test
    fun engineLabelsAndBackendLogDetection() {
        assertEquals("NPU (Hexagon)", LlamaServerStartPolicy.engineLabel(hexagon))
        assertEquals("GPU (OpenCL)", LlamaServerStartPolicy.engineLabel(opencl))
        assertTrue(LlamaServerStartPolicy.isBackendUnavailableLog("ggml-hex: failed to open session"))
        assertFalse(LlamaServerStartPolicy.isBackendUnavailableLog("all good"))
    }

    @Test
    fun cpuSpeculativeDecisions() {
        val p = LlamaServerStartPolicy
        assertEquals(LlamaServerStartPolicy.CpuSpeculative.DROP, p.cpuSpeculative(LlamaSpeculativeMode.DRAFT_MTP, false, true, true))
        assertEquals(LlamaServerStartPolicy.CpuSpeculative.SKIP_BINARY, p.cpuSpeculative(LlamaSpeculativeMode.DRAFT_DFLASH, true, false, true))
        assertEquals(LlamaServerStartPolicy.CpuSpeculative.KEEP, p.cpuSpeculative(null, false, false, false))
    }
}
