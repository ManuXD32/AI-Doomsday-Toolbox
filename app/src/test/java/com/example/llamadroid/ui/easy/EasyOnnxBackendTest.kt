package com.example.llamadroid.ui.easy

import com.example.llamadroid.onnx.OnnxRuntimeBackend
import org.junit.Assert.assertEquals
import org.junit.Test

class EasyOnnxBackendTest {
    @Test
    fun savedNnapiIsKeptWhenAvailable() {
        assertEquals(OnnxRuntimeBackend.NNAPI, resolveEasyOnnxBackend(OnnxRuntimeBackend.NNAPI, true))
    }

    @Test
    fun savedNnapiFallsBackToCpuWhenUnavailable() {
        assertEquals(OnnxRuntimeBackend.CPU, resolveEasyOnnxBackend(OnnxRuntimeBackend.NNAPI, false))
    }

    @Test
    fun cpuStaysCpu() {
        assertEquals(OnnxRuntimeBackend.CPU, resolveEasyOnnxBackend(OnnxRuntimeBackend.CPU, true))
    }
}
