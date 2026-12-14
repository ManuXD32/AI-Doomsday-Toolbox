package com.example.llamadroid.service

import com.example.llamadroid.onnx.qnn.QnnSampler
import com.example.llamadroid.onnx.qnn.QnnSdOptions
import org.junit.Assert.assertEquals
import org.junit.Test

class NativeChatQnnImageToolTest {
    @Test
    fun onnxEngineDefaultsToOnnxRuntimeAndRoundTrips() {
        assertEquals(NativeChatOnnxEngine.ONNX_RUNTIME, NativeChatImageToolParams().onnxEngine)
        val qnn = NativeChatImageToolParams(onnxEngine = NativeChatOnnxEngine.QNN)
        assertEquals(NativeChatOnnxEngine.QNN, NativeChatToolConfig.fromParams(qnn.toParamMap()).imageParams.onnxEngine)
    }

    @Test
    fun legacySavedSettingsDecodeToOnnxRuntime() {
        val legacy = NativeChatImageToolParams().toParamMap() - NativeChatToolConfig.KEY_IMAGE_ONNX_ENGINE
        assertEquals(NativeChatOnnxEngine.ONNX_RUNTIME, NativeChatToolConfig.fromParams(legacy).imageParams.onnxEngine)
        val bogus = legacy + (NativeChatToolConfig.KEY_IMAGE_ONNX_ENGINE to "nonsense")
        assertEquals(NativeChatOnnxEngine.ONNX_RUNTIME, NativeChatToolConfig.fromParams(bogus).imageParams.onnxEngine)
    }

    @Test
    fun requestMappingClampsStepsAndCfg() {
        val high = buildChatQnnOptions("p", "", NativeChatImageToolParams(steps = 150, cfgScale = 30f, seed = " 42 "))
        assertEquals(QnnSdOptions.MAX_STEPS, high.steps)
        assertEquals(30f, high.cfgScale, 0f)
        assertEquals(42L, high.seed)
        val low = buildChatQnnOptions("p", "", NativeChatImageToolParams(steps = 0, seed = "abc"))
        assertEquals(QnnSdOptions.MIN_STEPS, low.steps)
        assertEquals(-1L, low.seed)
        assertEquals(512, QnnSdOptions.SIZE)
    }

    @Test
    fun negativePromptAndSamplerMapping() {
        val params = NativeChatImageToolParams(negativePrompt = "saved")
        assertEquals("saved", buildChatQnnOptions("p", "", params).negativePrompt)
        assertEquals("call", buildChatQnnOptions("p", "call", params).negativePrompt)
        assertEquals(QnnSampler.EULER_A, mapChatQnnSampler("euler_a"))
        assertEquals(QnnSampler.EULER, mapChatQnnSampler("EULER"))
        assertEquals(QnnSampler.DPMPP_2M, mapChatQnnSampler("unknown"))
    }
}
