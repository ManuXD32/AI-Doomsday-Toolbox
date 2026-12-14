package com.example.llamadroid.ui.ai.llama.servers

import androidx.annotation.StringRes
import com.example.llamadroid.R
import com.example.llamadroid.data.SettingsRepository

/**
 * Label resource for the engine a server pins in its saved profile, or null when the server uses
 * Auto (or has no saved engine), in which case no badge is shown.
 */
@StringRes
internal fun serverEngineBadgeLabelRes(selection: String?): Int? {
    if (selection.isNullOrBlank()) return null
    val normalized = SettingsRepository.normalizeLlmNativeBinarySelection(selection)
    return when {
        normalized == SettingsRepository.NATIVE_BINARY_AUTO -> null
        normalized.startsWith("custom:") -> R.string.srv_engine_custom
        else -> when (normalized) {
            SettingsRepository.NATIVE_BINARY_CPU_AUTO -> R.string.srv_engine_cpu
            SettingsRepository.NATIVE_BINARY_CPU_BASELINE -> R.string.srv_engine_baseline
            SettingsRepository.NATIVE_BINARY_CPU_DOTPROD -> R.string.srv_engine_dotprod
            SettingsRepository.NATIVE_BINARY_CPU_ARMV9 -> R.string.srv_engine_armv9
            SettingsRepository.NATIVE_BINARY_CPU_I8MM -> R.string.srv_engine_i8mm
            SettingsRepository.NATIVE_BINARY_LLM_SNAPDRAGON_OPENCL -> R.string.srv_engine_gpu
            SettingsRepository.NATIVE_BINARY_LLM_HEXAGON -> R.string.srv_engine_npu
            else -> null
        }
    }
}
