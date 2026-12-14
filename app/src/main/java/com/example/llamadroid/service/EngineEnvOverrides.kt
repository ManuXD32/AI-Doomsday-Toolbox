package com.example.llamadroid.service

import com.example.llamadroid.util.DebugLog
import java.io.File
import java.util.Locale

/**
 * User-selectable environment toggles for bisecting GPU/NPU engine crashes. Applied only to engines of the
 * matching family (Vulkan toggles -> *vulkan* binaries, Hexagon toggle -> *hexagon* binaries).
 */
object EngineEnvOverrides {
    enum class Family { VULKAN, HEXAGON }

    enum class Toggle(val envName: String, val envValue: String, val family: Family) {
        VK_DISABLE_INTEGER_DOT_PRODUCT("GGML_VK_DISABLE_INTEGER_DOT_PRODUCT", "1", Family.VULKAN),
        VK_DISABLE_MMVQ("GGML_VK_DISABLE_MMVQ", "1", Family.VULKAN),
        VK_DISABLE_F16("GGML_VK_DISABLE_F16", "1", Family.VULKAN),
        VK_DISABLE_FUSION("GGML_VK_DISABLE_FUSION", "1", Family.VULKAN),
        VK_DISABLE_MULTI_ADD("GGML_VK_DISABLE_MULTI_ADD", "1", Family.VULKAN),
        VK_DISABLE_GRAPH_OPTIMIZE("GGML_VK_DISABLE_GRAPH_OPTIMIZE", "1", Family.VULKAN),
        VK_DISABLE_COOPMAT("GGML_VK_DISABLE_COOPMAT", "1", Family.VULKAN),
        HEXAGON_DISABLE_REPACK("GGML_HEXAGON_RT_REPACK", "0", Family.HEXAGON)
    }

    /** Env defaults applied to Vulkan engines on Adreno GPUs when the user has not overridden. Filled after phone bisecting. */
    val adrenoVulkanDefaults: Map<String, String> = emptyMap()

        fun familyOf(binaryName: String): Family? {
        val n = binaryName.lowercase(Locale.US)
        return when {
            "hexagon" in n -> Family.HEXAGON
            "vulkan" in n -> Family.VULKAN
            else -> null
        }
    }

    /** Pure resolution of the env entries to set for [binaryName]. */
    fun resolve(
        binaryName: String,
        enabled: Set<Toggle>,
        isAdreno: Boolean,
        defaults: Map<String, String> = adrenoVulkanDefaults
    ): Map<String, String> {
        val family = familyOf(binaryName) ?: return emptyMap()
        val result = linkedMapOf<String, String>()
        if (family == Family.VULKAN && isAdreno) result.putAll(defaults)
        enabled.filter { it.family == family }.forEach { result[it.envName] = it.envValue }
        return result
    }

    private fun storeFile(filesDir: File) = File(filesDir, "engine_env_overrides.txt")

    fun enabledToggles(filesDir: File): Set<Toggle> {
        val names = runCatching { storeFile(filesDir).readLines().map { it.trim() }.toSet() }.getOrDefault(emptySet())
        return Toggle.entries.filter { it.name in names }.toSet()
    }

    fun setEnabled(filesDir: File, toggle: Toggle, enabled: Boolean) {
        val next = if (enabled) enabledToggles(filesDir) + toggle else enabledToggles(filesDir) - toggle
        runCatching { storeFile(filesDir).writeText(next.joinToString("\n") { it.name }) }
    }

    fun isAdrenoGpu(): Boolean = File("/dev/kgsl-3d0").exists()

    /** Adds the overrides for [binary] to [environment]; returns the applied entries. */
    fun apply(filesDir: File, environment: MutableMap<String, String>, binary: File): Map<String, String> {
        val entries = resolve(binary.name, enabledToggles(filesDir), isAdrenoGpu())
        if (entries.isNotEmpty()) {
            environment.putAll(entries)
            DebugLog.log("EngineEnvOverrides: ${binary.name} env=${entries.entries.joinToString(",") { "${it.key}=${it.value}" }}")
        }
        return entries
    }
}
