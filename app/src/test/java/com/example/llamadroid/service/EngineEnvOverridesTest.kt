package com.example.llamadroid.service

import com.example.llamadroid.service.EngineEnvOverrides.Toggle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EngineEnvOverridesTest {
    private val all = Toggle.entries.toSet()

    @Test
    fun vulkanBinaryGetsOnlyVulkanToggles() {
        val env = EngineEnvOverrides.resolve("libsd_snapdragon_vulkan.so", all, false)
        assertEquals("1", env["GGML_VK_DISABLE_FUSION"])
        assertNull(env["GGML_HEXAGON_RT_REPACK"])
        assertEquals(7, env.size)
    }

    @Test
    fun hexagonBinaryGetsOnlyRepackToggle() {
        val env = EngineEnvOverrides.resolve("llama_snapdragon_hexagon", all, true)
        assertEquals(mapOf("GGML_HEXAGON_RT_REPACK" to "0"), env)
    }

    @Test
    fun cpuBinaryGetsNothing() {
        assertEquals(emptyMap<String, String>(), EngineEnvOverrides.resolve("llama_armv9", all, true))
    }

    @Test
    fun adrenoDefaultsApplyToVulkanAndUserOverrides() {
        val defaults = mapOf("GGML_VK_DISABLE_F16" to "1", "X" to "y")
        val none = EngineEnvOverrides.resolve("sd_vulkan", emptySet(), true, defaults)
        assertEquals(defaults, none)
        assertEquals(emptyMap<String, String>(), EngineEnvOverrides.resolve("sd_vulkan", emptySet(), false, defaults))
        assertEquals(emptyMap<String, String>(), EngineEnvOverrides.resolve("llama_hexagon", emptySet(), true, defaults))
    }
}
