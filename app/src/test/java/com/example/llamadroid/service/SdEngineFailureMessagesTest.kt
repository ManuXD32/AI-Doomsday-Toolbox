package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SdEngineFailureMessagesTest {
    private fun report(exit: Int, output: List<String> = emptyList(), accelerator: Boolean = true) =
        SdNativeFailureClassifier.classify(exit, output, acceleratorBinary = accelerator)

    @Test
    fun sigsegvOnAcceleratorIsEngineCrash() {
        assertEquals(SdEngineFailureKind.ENGINE_CRASH, sdEngineFailureKind(report(139), true))
    }

    @Test
    fun sigsegvOnCpuStaysGeneric() {
        assertEquals(SdEngineFailureKind.GENERIC, sdEngineFailureKind(report(139, accelerator = false), false))
    }

    @Test
    fun modelProblemsOnAcceleratorKeepSpecificWording() {
        val oom = report(1, listOf("std::bad_alloc"))
        assertEquals(SdEngineFailureKind.GENERIC, sdEngineFailureKind(oom, true))
        val killed = report(137)
        assertEquals(SdEngineFailureKind.GENERIC, sdEngineFailureKind(killed, true))
    }

    @Test
    fun engineNameFromBinary() {
        assertEquals(SdEngineName.HEXAGON, sdEngineNameForBinary("libsd_snapdragon_hexagon.so"))
        assertEquals(SdEngineName.OPENCL, sdEngineNameForBinary("libsd_snapdragon_opencl.so"))
        assertEquals(SdEngineName.VULKAN, sdEngineNameForBinary("libsd_snapdragon_vulkan.so"))
        assertNull(sdEngineNameForBinary("libsd_i8mm.so"))
    }
}
