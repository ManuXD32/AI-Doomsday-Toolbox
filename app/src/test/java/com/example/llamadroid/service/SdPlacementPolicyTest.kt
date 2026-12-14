package com.example.llamadroid.service

import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.service.SdPlacementPolicy.DeviceLabel
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SdPlacementPolicyTest {
    private fun mode(binary: String, requested: String) =
        effectiveSdRuntimeBackendModeForBinary(File("/x/$binary"), requested)

    @Test
    fun defaultPlacementPerAcceleratorBinary() {
        assertEquals("te=cpu,diffusion=vulkan0,vae=vulkan0", mode("libsd_snapdragon_vulkan.so", "auto"))
        assertEquals("te=cpu,diffusion=opencl,vae=opencl", mode("libsd_snapdragon_opencl.so", ""))
        assertEquals("te=cpu,diffusion=htp0,vae=htp0", mode("libsd_snapdragon_hexagon.so", "auto"))
    }

    @Test
    fun explicitCpuIsNoLongerOverridden() {
        listOf("libsd_snapdragon_vulkan.so", "libsd_snapdragon_opencl.so", "libsd_snapdragon_hexagon.so")
            .forEach { assertEquals("cpu", mode(it, "cpu")) }
    }

    @Test
    fun explicitComponentsAreSanitizedPerBinary() {
        assertEquals("te=cpu,diffusion=htp0,vae=cpu", mode("libsd_snapdragon_hexagon.so", "te=cpu,diffusion=vulkan0,vae=cpu"))
        assertEquals("te=cpu,diffusion=htp0,vae=htp0", mode("libsd_snapdragon_hexagon.so", "te=cpu,diffusion=htp0,vae=htp0"))
    }

    @Test
    fun selectionMapsToAcceleratorDevice() {
        assertEquals("vulkan0", SdPlacementPolicy.acceleratorDeviceForSelection(SettingsRepository.NATIVE_BINARY_SD_SNAPDRAGON_VULKAN))
        assertEquals("opencl", SdPlacementPolicy.acceleratorDeviceForSelection(SettingsRepository.NATIVE_BINARY_SD_SNAPDRAGON_OPENCL))
        assertEquals("htp0", SdPlacementPolicy.acceleratorDeviceForSelection(SettingsRepository.NATIVE_BINARY_SD_HEXAGON))
        assertEquals(null, SdPlacementPolicy.acceleratorDeviceForSelection("sd_cpu"))
        assertEquals(null, SdPlacementPolicy.acceleratorDeviceForSelection(null))
    }

    @Test
    fun draftVaeIsUserChosenOnlyWhenExplicit() {
        assertEquals("htp0", SdPlacementPolicy.restoredVaePlacement("cpu", explicit = false, device = "htp0"))
        assertEquals("cpu", SdPlacementPolicy.restoredVaePlacement("cpu", explicit = true, device = "htp0"))
        assertEquals("cpu", SdPlacementPolicy.restoredVaePlacement(null, explicit = false, device = null))
        assertEquals(
            "te=cpu,diffusion=htp0,vae=htp0",
            SdPlacementPolicy.runtimeBackendArg("htp0", "cpu", "htp0", "cpu", vaeExplicit = false)
        )
        assertEquals(
            "te=cpu,diffusion=htp0,vae=cpu",
            SdPlacementPolicy.runtimeBackendArg("htp0", "cpu", "htp0", "cpu", vaeExplicit = true)
        )
    }

    @Test
    fun maxVramOnlyForHexagonAcceleratorComponents() {
        val hex = mutableListOf<String>()
        appendLocalSdBackendArgs(hex, "auto", "te=cpu,diffusion=htp0,vae=htp0", "")
        assertEquals(listOf("--max-vram", "htp0=3.0"), hex.drop(hex.indexOf("--max-vram")))
        assertEquals(1, hex.count { it == "--max-vram" })
        val vk = mutableListOf<String>()
        appendLocalSdBackendArgs(vk, "auto", "te=cpu,diffusion=vulkan0,vae=vulkan0", "")
        assertTrue("--max-vram" !in vk)
        val teOnly = mutableListOf<String>()
        appendLocalSdBackendArgs(teOnly, "auto", "te=htp0,diffusion=cpu,vae=cpu", "")
        assertTrue("--max-vram" !in teOnly)
        val unsupported = mutableListOf<String>()
        appendLocalSdBackendArgs(unsupported, "auto", "te=cpu,diffusion=htp0,vae=htp0", "", flagSupported = { it != "--max-vram" })
        assertTrue("--max-vram" !in unsupported)
    }

    @Test
    fun cpuBudgetStillAddedAlongsideDeviceBudget() {
        val args = mutableListOf<String>()
        appendLocalSdBackendArgs(args, "auto", "te=cpu,diffusion=htp0,vae=htp0", "4")
        assertTrue(args.containsAll(listOf("cpu=4", "htp0=3.0")))
    }

    @Test
    fun deviceLabels() {
        assertEquals(DeviceLabel.CPU, SdPlacementPolicy.deviceLabel("cpu"))
        assertEquals(DeviceLabel.GPU_VULKAN, SdPlacementPolicy.deviceLabel("vulkan0"))
        assertEquals(DeviceLabel.GPU_OPENCL, SdPlacementPolicy.deviceLabel("opencl0"))
        assertEquals(DeviceLabel.NPU, SdPlacementPolicy.deviceLabel("htp0"))
    }

    @Test
    fun legacyOpenClTokenIsNormalized() {
        assertEquals("te=cpu,diffusion=opencl,vae=opencl", SdPlacementPolicy.normalizeLegacyDevices("te=cpu,diffusion=OPENCL0,vae=opencl0"))
        assertEquals("opencl", SdPlacementPolicy.normalizeLegacyDevices("opencl0"))
        assertEquals("vulkan0&opencl", SdPlacementPolicy.normalizeLegacyDevices("vulkan0&opencl0"))
        assertEquals("te=cpu,diffusion=vulkan0,vae=htp0", SdPlacementPolicy.normalizeLegacyDevices("te=cpu,diffusion=vulkan0,vae=htp0"))
        assertEquals(null, SdPlacementPolicy.normalizeLegacyDevicesOrNull(null))
        assertEquals("opencl", SdPlacementPolicy.restoredVaePlacement("opencl0", true, "opencl"))
        assertEquals(
            "te=cpu,diffusion=opencl,vae=opencl",
            SdPlacementPolicy.runtimeBackendArg("opencl", "cpu", "opencl0", "opencl0", true)
        )
    }
}
