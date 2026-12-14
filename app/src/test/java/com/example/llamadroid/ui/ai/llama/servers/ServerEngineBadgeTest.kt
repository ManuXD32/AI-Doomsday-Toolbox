package com.example.llamadroid.ui.ai.llama.servers

import com.example.llamadroid.R
import com.example.llamadroid.data.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerEngineBadgeTest {
    @Test fun `auto and unset show no badge`() {
        assertNull(serverEngineBadgeLabelRes(null))
        assertNull(serverEngineBadgeLabelRes(""))
        assertNull(serverEngineBadgeLabelRes(SettingsRepository.NATIVE_BINARY_AUTO))
        assertNull(serverEngineBadgeLabelRes("automatic"))
    }

    @Test fun `pinned engines map to their labels`() {
        assertEquals(R.string.srv_engine_cpu, serverEngineBadgeLabelRes(SettingsRepository.NATIVE_BINARY_CPU_AUTO))
        assertEquals(R.string.srv_engine_baseline, serverEngineBadgeLabelRes(SettingsRepository.NATIVE_BINARY_CPU_BASELINE))
        assertEquals(R.string.srv_engine_dotprod, serverEngineBadgeLabelRes(SettingsRepository.NATIVE_BINARY_CPU_DOTPROD))
        assertEquals(R.string.srv_engine_armv9, serverEngineBadgeLabelRes(SettingsRepository.NATIVE_BINARY_CPU_ARMV9))
        assertEquals(R.string.srv_engine_i8mm, serverEngineBadgeLabelRes(SettingsRepository.NATIVE_BINARY_CPU_I8MM))
        assertEquals(R.string.srv_engine_gpu, serverEngineBadgeLabelRes(SettingsRepository.NATIVE_BINARY_LLM_SNAPDRAGON_OPENCL))
        assertEquals(R.string.srv_engine_npu, serverEngineBadgeLabelRes(SettingsRepository.NATIVE_BINARY_LLM_HEXAGON))
        assertEquals(R.string.srv_engine_custom, serverEngineBadgeLabelRes("custom:my-engine"))
    }
}
