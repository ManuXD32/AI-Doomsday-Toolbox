package com.example.llamadroid.data

import android.content.SharedPreferences
import androidx.core.content.edit
import com.example.llamadroid.service.LlamaMoeOptions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persisted MoE / lazy-table launch options (R38b). Held as one immutable
 * [LlamaMoeOptions] so the per-server draft, saved commands and global settings share it.
 */
class LlamaMoeSettings(private val prefs: SharedPreferences) {
    private val _options = MutableStateFlow(load())
    val options: StateFlow<LlamaMoeOptions> = _options.asStateFlow()

    /** Normalise, persist and publish [value]. */
    fun set(value: LlamaMoeOptions) {
        // The Engram table is bound to one model (see [setEngramTable]); the global value never carries it.
        val normalized = value.copy(engramTablePath = null).normalized()
        prefs.edit {
            putString(KEY_MODE, normalized.moeCpuMode)
            putInt(KEY_LAYERS, normalized.moeCpuLayers)
            putInt(KEY_CACHE, normalized.moeCacheMib)
            if (normalized.moeCacheCpuShare == null) remove(KEY_SHARE) else putFloat(KEY_SHARE, normalized.moeCacheCpuShare)
            putString(KEY_LAZY, normalized.lazyMode)
            putString(KEY_ADVICE, normalized.mmapAdvice)
            putString(KEY_REPACK, normalized.repackMode)
            putString(KEY_DIRECT_IO, normalized.cacheDirectIo)
            putBoolean(KEY_NPU_PROFILE, normalized.npuOpProfile)
            putBoolean(KEY_SCHED_DEBUG, normalized.schedulerDebug)
            putBoolean(KEY_NPU_VERBOSE, normalized.npuVerboseLog)
            remove(KEY_ENGRAM_LEGACY)
        }
        _options.value = normalized
    }

    private val _engramTables = MutableStateFlow(loadTables())
    /** Model key ([modelKey]) -> chosen Engram / PLE table path. */
    val engramTables: StateFlow<Map<String, String>> = _engramTables.asStateFlow()

    fun engramTableFor(modelPath: String?): String? = modelPath?.let { _engramTables.value[modelKey(it)] }

    /** Bind [tablePath] (null = the model's own table) to [modelPath] only. */
    fun setEngramTable(modelPath: String, tablePath: String?) {
        if (modelPath.isBlank()) return
        val next = _engramTables.value.toMutableMap()
        val clean = tablePath?.trim()?.takeIf { it.isNotEmpty() }
        if (clean == null) next.remove(modelKey(modelPath)) else next[modelKey(modelPath)] = clean
        prefs.edit { putString(KEY_ENGRAM_MAP, org.json.JSONObject(next as Map<*, *>).toString()) }
        _engramTables.value = next
    }

    /** Global options plus the table bound to [modelPath]; only this one is passed as `--ple`. */
    fun optionsFor(modelPath: String?): LlamaMoeOptions =
        _options.value.copy(engramTablePath = engramTableFor(modelPath)).normalized()

    private fun loadTables(): Map<String, String> = runCatching {
        val json = org.json.JSONObject(prefs.getString(KEY_ENGRAM_MAP, null) ?: return emptyMap())
        json.keys().asSequence().mapNotNull { key -> json.optString(key).takeIf { it.isNotBlank() }?.let { key to it } }.toMap()
    }.getOrDefault(emptyMap())

    fun update(transform: (LlamaMoeOptions) -> LlamaMoeOptions) = set(transform(_options.value))

    private fun load(): LlamaMoeOptions = LlamaMoeOptions(
        moeCpuMode = prefs.getString(KEY_MODE, null) ?: LlamaMoeOptions.MOE_OFF,
        moeCpuLayers = prefs.getInt(KEY_LAYERS, 0),
        moeCacheMib = prefs.getInt(KEY_CACHE, 0),
        moeCacheCpuShare = if (prefs.contains(KEY_SHARE)) prefs.getFloat(KEY_SHARE, 0f) else null,
        lazyMode = prefs.getString(KEY_LAZY, null) ?: LlamaMoeOptions.LAZY_DEFAULT,
        mmapAdvice = LlamaMoeOptions.normalizeAdvice(prefs.getString(KEY_ADVICE, null)),
        repackMode = prefs.getString(KEY_REPACK, null) ?: LlamaMoeOptions.REPACK_AUTO,
        cacheDirectIo = prefs.getString(KEY_DIRECT_IO, null) ?: LlamaMoeOptions.DIRECT_IO_AUTO,
        npuOpProfile = prefs.getBoolean(KEY_NPU_PROFILE, false),
        schedulerDebug = prefs.getBoolean(KEY_SCHED_DEBUG, false),
        npuVerboseLog = prefs.getBoolean(KEY_NPU_VERBOSE, false)
    ).normalized()

    companion object {
        private const val KEY_MODE = "llama_moe_cpu_mode"
        private const val KEY_LAYERS = "llama_moe_cpu_layers"
        private const val KEY_CACHE = "llama_moe_cache_mib"
        private const val KEY_SHARE = "llama_moe_cache_cpu_share"
        private const val KEY_LAZY = "llama_lazy_mode"
        private const val KEY_ADVICE = "llama_mmap_advice"
        private const val KEY_REPACK = "llama_repack_mode"
        private const val KEY_DIRECT_IO = "llama_moe_cache_direct_io"
        private const val KEY_NPU_PROFILE = "llama_npu_op_profile"
        private const val KEY_SCHED_DEBUG = "llama_sched_debug"
        private const val KEY_NPU_VERBOSE = "llama_npu_verbose_log"
        private const val KEY_ENGRAM_LEGACY = "llama_engram_table_path"
        private const val KEY_ENGRAM_MAP = "llama_engram_tables_by_model"

        /** Stable key for a model file: canonical path when resolvable. */
        fun modelKey(modelPath: String): String =
            runCatching { java.io.File(modelPath).canonicalPath }.getOrDefault(modelPath)
    }
}
