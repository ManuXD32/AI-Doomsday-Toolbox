package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AcceleratorDiagnosticsTest {
    @Test
    fun keepsOpenClLinesAndStderrTail() {
        val stderr = buildString {
            appendLine("aidoom_opencl: failed to load /vendor/lib64/libOpenCL.so: dlopen failed: library not found")
            repeat(30) { appendLine("noise $it") }
            appendLine("  ggml_opencl: platform count 0")
        }
        val out = AcceleratorDiagnostics.details("", stderr)!!.lines()
        assertTrue(out[0].startsWith("aidoom_opencl: failed to load"))
        assertEquals("ggml_opencl: platform count 0", out[1])
        assertFalse(out.contains("noise 9"))
        assertTrue(out.contains("noise 29"))
        assertEquals(2 + 19, out.size)
    }

    @Test
    fun boundedAndNullWhenEmpty() {
        assertNull(AcceleratorDiagnostics.details("", ""))
        assertNull(AcceleratorDiagnostics.details(null, null))
        val many = (1..200).joinToString("\n") { "aidoom_opencl: line $it" }
        assertEquals(AcceleratorDiagnostics.MAX_LINES, AcceleratorDiagnostics.details(null, many)!!.lines().size)
    }

    @Test
    fun debugLinesOnlyLoaderLines() {
        val lines = AcceleratorDiagnostics.debugLines("x\naidoom_opencl: platforms=1", "secret prompt text\nggml_opencl: device Adreno")
        assertEquals(listOf("ggml_opencl: device Adreno", "aidoom_opencl: platforms=1"), lines)
    }
}
