package com.example.llamadroid.service

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class SdEnginePlacementTest {
    private val stale = "te=cpu,diffusion=vulkan0,vae=cpu"

    private fun mode(binary: String, requested: String) =
        effectiveSdRuntimeBackendModeForBinary(File("/x/$binary"), requested)

    @Test
    fun openClBinaryNeverGetsVulkanDevice() {
        assertEquals("te=cpu,diffusion=opencl,vae=cpu", mode("libsd_snapdragon_opencl.so", stale))
        assertEquals("te=cpu,diffusion=opencl,vae=opencl", mode("libsd_snapdragon_opencl.so", "auto"))
    }

    @Test
    fun vulkanBinaryKeepsVulkanAndReplacesOpenCl() {
        assertEquals(stale, mode("libsd_snapdragon_vulkan.so", stale))
        assertEquals(stale, mode("libsd_snapdragon_vulkan.so", "te=cpu,diffusion=opencl0,vae=cpu"))
    }

    @Test
    fun npuBinaryUsesItsOwnDevice() {
        assertEquals("te=cpu,diffusion=htp0,vae=cpu", mode("libsd_snapdragon_hexagon.so", stale))
        assertEquals("te=cpu,diffusion=htp0,vae=htp0", mode("libsd_snapdragon_hexagon.so", "auto"))
    }

    @Test
    fun cpuBinaryDropsEveryGpuDevice() {
        assertEquals("te=cpu,diffusion=cpu,vae=cpu", mode("libsd.so", stale))
        assertEquals("te=cpu,diffusion=cpu,vae=cpu", mode("libsd.so", "te=opencl0,diffusion=vulkan0,vae=htp0"))
        assertEquals("auto", mode("libsd.so", "auto"))
    }

    @Test
    fun userChosenCpuPlacementIsKept() {
        assertEquals("te=cpu,diffusion=cpu,vae=cpu", mode("libsd_snapdragon_opencl.so", "te=cpu,diffusion=cpu,vae=cpu"))
    }

    @Test
    fun legacyOpenClTokenIsMigratedForEveryEngine() {
        assertEquals("te=cpu,diffusion=opencl,vae=opencl", mode("libsd_snapdragon_opencl.so", "te=cpu,diffusion=OpenCL0,vae=opencl0"))
        assertEquals("te=cpu,diffusion=opencl,vae=cpu", mode("libsd_snapdragon_opencl.so", "opencl0".let { "te=cpu,diffusion=$it,vae=cpu" }))
        assertEquals("te=cpu,diffusion=cpu,vae=cpu", mode("libsd.so", "te=opencl0,diffusion=opencl0,vae=cpu"))
    }
}
