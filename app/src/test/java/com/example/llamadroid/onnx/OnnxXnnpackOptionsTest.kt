package com.example.llamadroid.onnx

import com.example.llamadroid.onnx.qnn.QnnCpuRetry
import com.example.llamadroid.onnx.qnn.QnnSampler
import com.example.llamadroid.onnx.qnn.QnnSdOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnnxXnnpackOptionsTest {
    private fun support(xnnpack: Boolean) = OnnxRuntimeFeatureSupport(
        graphOptimizationLevel = true, intraOpThreads = true, interOpThreads = true, executionMode = true,
        memoryPatternOptimization = true, cpuArenaAllocator = true, nnapi = true, xnnpack = xnnpack,
        nnapiCpuDisabled = true, nnapiUseFp16 = true
    )

    @Test
    fun xnnpackIsOffByDefaultAndListedOnlyWhenOn() {
        assertFalse(OnnxRuntimeOptions().xnnpackEnabled)
        assertFalse(OnnxRuntimeOptions().toDisplayLines().any { it.startsWith("xnnpack") })
        assertTrue(OnnxRuntimeOptions(xnnpackEnabled = true).toDisplayLines().contains("xnnpack=on"))
    }

    @Test
    fun switchIsOfferedOnlyWhenRuntimeReportsXnnpack() {
        assertTrue(shouldOfferXnnpackSwitch(support(true)))
        assertFalse(shouldOfferXnnpackSwitch(support(false)))
    }

    @Test
    fun cpuRetryConfigKeepsTheRequestAndDropsTheNpuSampler() {
        val options = QnnSdOptions(
            prompt = "a cat", negativePrompt = "blur", steps = 12, cfgScale = 6f, seed = 42L,
            sampler = QnnSampler.DPMPP_2M
        )
        val config = QnnCpuRetry.cpuRetryConfig("/m/sd15", "sd15", options, "/out.png")
        assertEquals("a cat", config.prompt)
        assertEquals("blur", config.negativePrompt)
        assertEquals(12, config.steps)
        assertEquals(6f, config.cfgScale)
        assertEquals(42L, config.seed)
        assertEquals(512, config.width)
        assertEquals(512, config.height)
        assertEquals(OnnxRuntimeBackend.CPU, config.backend)
        assertEquals(OnnxImageGenMode.TXT2IMG, config.mode)
        assertNull(config.qnnSampler)
        assertEquals("/m/sd15", config.modelPath)
    }
}

class OnnxCpuRetryableTest {
    private fun wrap(f: com.example.llamadroid.onnx.qnn.QnnFailure) =
        IllegalStateException("x", com.example.llamadroid.onnx.qnn.QnnRunException(f))

    @Test
    fun onlyRuntimeAcceleratorFailuresAreRetryable() {
        assertTrue(QnnCpuRetry.isCpuRetryable(wrap(com.example.llamadroid.onnx.qnn.QnnFailure.RUNTIME_LOAD)))
        assertTrue(QnnCpuRetry.isCpuRetryable(wrap(com.example.llamadroid.onnx.qnn.QnnFailure.INFERENCE)))
        assertFalse(QnnCpuRetry.isCpuRetryable(wrap(com.example.llamadroid.onnx.qnn.QnnFailure.BAD_ARGUMENTS)))
        assertFalse(QnnCpuRetry.isCpuRetryable(wrap(com.example.llamadroid.onnx.qnn.QnnFailure.OUTPUT_WRITE)))
        assertFalse(QnnCpuRetry.isCpuRetryable(wrap(com.example.llamadroid.onnx.qnn.QnnFailure.TOKENIZER)))
        assertFalse(QnnCpuRetry.isCpuRetryable(IllegalStateException("plain")))
    }

    @Test
    fun prefsParseBackendDefaultsToCpu() {
        assertEquals(OnnxRuntimeBackend.CPU, OnnxImageGenPrefs.parseBackend(null))
        assertEquals(OnnxRuntimeBackend.CPU, OnnxImageGenPrefs.parseBackend("bogus"))
        assertEquals(OnnxRuntimeBackend.NNAPI, OnnxImageGenPrefs.parseBackend("NNAPI"))
    }
}
