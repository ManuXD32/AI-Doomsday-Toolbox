package com.example.llamadroid.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class DeviceAccelerationTest {
    @Test
    fun isAcceleratorBinary_detectsSpecializedPayloads() {
        assertEquals(true, DeviceAcceleration.isAcceleratorBinary(File("libllama_server_snapdragon_opencl.so")))
        assertEquals(true, DeviceAcceleration.isAcceleratorBinary(File("libsd_snapdragon_vulkan.so")))
        assertEquals(false, DeviceAcceleration.isAcceleratorBinary(File("libllama_server_dotprod.so")))
    }

    @Test
    fun optionalModuleLists_includeRetainedGpuPayloads() {
        assertEquals(
            listOf(DeviceAcceleration.MODULE_LLM_SNAPDRAGON_OPENCL),
            DeviceAcceleration.modulesFor(AccelerationWorkload.LLM)
        )
        assertEquals(
            listOf(
                DeviceAcceleration.MODULE_MEDIA_SNAPDRAGON_VULKAN,
                DeviceAcceleration.MODULE_MEDIA_SNAPDRAGON_OPENCL
            ),
            DeviceAcceleration.modulesFor(AccelerationWorkload.STABLE_DIFFUSION)
        )
    }

    @Test
    fun resolveReadinessStatus_separatesInstallAndRuntimeStates() {
        assertEquals(
            AccelerationStatus.UNSUPPORTED,
            DeviceAcceleration.resolveReadinessStatus(
                isCompatible = false,
                installed = false,
                active = false,
                moduleStates = emptyList()
            )
        )
        assertEquals(
            AccelerationStatus.SUPPORTED_NOT_INSTALLED,
            DeviceAcceleration.resolveReadinessStatus(
                isCompatible = true,
                installed = false,
                active = false,
                moduleStates = listOf(
                    AcceleratorModuleState("feature_llm_snapdragon_opencl", AccelerationStatus.SUPPORTED_NOT_INSTALLED)
                )
            )
        )
        assertEquals(
            AccelerationStatus.INSTALLING,
            DeviceAcceleration.resolveReadinessStatus(
                isCompatible = true,
                installed = false,
                active = false,
                moduleStates = listOf(
                    AcceleratorModuleState("feature_llm_snapdragon_opencl", AccelerationStatus.INSTALLING)
                )
            )
        )
        assertEquals(
            AccelerationStatus.CPU_FALLBACK,
            DeviceAcceleration.resolveReadinessStatus(
                isCompatible = true,
                installed = true,
                active = false,
                moduleStates = emptyList()
            )
        )
        assertEquals(
            AccelerationStatus.ACTIVE,
            DeviceAcceleration.resolveReadinessStatus(
                isCompatible = true,
                installed = true,
                active = true,
                moduleStates = emptyList()
            )
        )
    }

    @Test
    fun qnnSd15EngineIsOnlySupportedOnSm8650() {
        assertEquals(true, DeviceAcceleration.isSnapdragonQnnSd15Supported(setOf("sm8650")))
        assertEquals(false, DeviceAcceleration.isSnapdragonQnnSd15Supported(setOf("sm8550")))
        assertEquals(false, DeviceAcceleration.isSnapdragonQnnSd15Supported(emptySet()))
        assertEquals("feature_media_snapdragon_qnn", DeviceAcceleration.MODULE_MEDIA_SNAPDRAGON_QNN)
    }

    @Test
    fun hexagonHtpArchMapsSupportedSocsOnly() {
        assertEquals("v73", DeviceAcceleration.hexagonHtpArch(setOf("sm8550")))
        assertEquals("v75", DeviceAcceleration.hexagonHtpArch(setOf("sm8650")))
        assertEquals("v79", DeviceAcceleration.hexagonHtpArch(setOf("sm8750")))
        assertEquals("v81", DeviceAcceleration.hexagonHtpArch(setOf("sm8850")))
        assertEquals(null, DeviceAcceleration.hexagonHtpArch(setOf("sm8450")))
        assertEquals(null, DeviceAcceleration.hexagonHtpArch(setOf("sm8475")))
        assertEquals(null, DeviceAcceleration.hexagonHtpArch(emptySet()))
    }
}
