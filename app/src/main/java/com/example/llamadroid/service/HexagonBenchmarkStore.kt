package com.example.llamadroid.service

import androidx.core.content.edit
import android.content.Context
import android.os.Build
import com.example.llamadroid.BuildConfig
import com.example.llamadroid.LlamaApplication
import com.example.llamadroid.util.DebugLog
import org.json.JSONObject

/** One measured llama-bench result for a backend. [pp] and [tg] are tokens per second. */
data class LlmBackendResult(val backend: String, val pp: Double, val tg: Double)

/** Backend ids stored in the benchmark store. */
object AcceleratorBackend {
    const val CPU = "cpu"
    const val OPENCL = "opencl"
    const val VULKAN = "vulkan"
    const val HEXAGON = "hexagon"
}

/**
 * Stores the accelerator benchmark outcome used by the AUTO binary choice. Results are keyed by a device
 * fingerprint (SoC + app version) and the model key (file name + size), so a new app build or a different
 * model re-opens the question. Until a benchmark exists AUTO never selects the experimental Hexagon (NPU) engine.
 */
object HexagonBenchmarkStore {
    private const val PREFS_NAME = "hexagon_benchmark_store"
    private const val KEY_LLM = "llm_results"
    private const val KEY_SD = "sd_seconds"

    /** Hexagon must beat the best other backend's generation speed by this factor. */
    const val TG_MARGIN = 1.05

    /** Abstraction over the persisted JSON so the rules can be unit tested without Android. */
    interface Backing {
        fun read(key: String): String?
        fun write(key: String, value: String)
    }

    private class PrefsBacking(private val context: Context) : Backing {
        private val prefs get() = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        override fun read(key: String): String? = prefs.getString(key, null)
        override fun write(key: String, value: String) {
            prefs.edit { putString(key, value) }
        }
    }

    @Volatile
    private var backingOverride: Backing? = null

    @Volatile
    private var fingerprintOverride: String? = null

    internal fun setTestHooks(backing: Backing?, fingerprint: String?) {
        backingOverride = backing
        fingerprintOverride = fingerprint
    }

    private fun backing(): Backing? =
        backingOverride ?: runCatching { PrefsBacking(LlamaApplication.instance) }.getOrNull()

    fun deviceFingerprint(): String = fingerprintOverride ?: runCatching {
        val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL.orEmpty() else ""
        "${soc.ifBlank { Build.HARDWARE.orEmpty() }}|${BuildConfig.VERSION_NAME}"
    }.getOrDefault("unknown")

    /** AUTO rule: Hexagon tg > 1.05x the best other backend and pp not worse. False without data. */
    fun autoPrefersHexagon(modelKey: String): Boolean =
        autoPrefersHexagon(results(modelKey))

    internal fun autoPrefersHexagon(results: List<LlmBackendResult>): Boolean {
        val hexagon = results.firstOrNull { it.backend == AcceleratorBackend.HEXAGON } ?: return false
        if (hexagon.tg <= 0.0) return false
        val others = results.filter { it.backend != AcceleratorBackend.HEXAGON && it.tg > 0.0 }
        if (others.isEmpty()) return false
        val bestTg = others.maxOf { it.tg }
        val bestPp = others.maxOf { it.pp }
        return hexagon.tg > bestTg * TG_MARGIN && hexagon.pp >= bestPp
    }

    fun results(modelKey: String): List<LlmBackendResult> {
        val store = backing() ?: return emptyList()
        val root = parse(store.read(KEY_LLM))
        val entry = root.optJSONObject(entryKey(modelKey)) ?: return emptyList()
        return entry.keys().asSequence().mapNotNull { backend ->
            entry.optJSONObject(backend)?.let {
                LlmBackendResult(backend, it.optDouble("pp", 0.0), it.optDouble("tg", 0.0))
            }
        }.toList()
    }

    fun recordLlm(modelKey: String, result: LlmBackendResult) {
        val store = backing() ?: return
        val root = parse(store.read(KEY_LLM))
        val key = entryKey(modelKey)
        val entry = root.optJSONObject(key) ?: JSONObject().also { root.put(key, it) }
        entry.put(result.backend, JSONObject().put("pp", result.pp).put("tg", result.tg))
        store.write(KEY_LLM, root.toString())
        DebugLog.log("HexagonBenchmarkStore: recorded ${result.backend} for $modelKey pp=${result.pp} tg=${result.tg}")
    }

    /** Stable Diffusion seconds per backend; informational only (SD AUTO stays CPU). */
    fun sdSeconds(modelKey: String): Map<String, Double> {
        val store = backing() ?: return emptyMap()
        val entry = parse(store.read(KEY_SD)).optJSONObject(entryKey(modelKey)) ?: return emptyMap()
        return entry.keys().asSequence().associateWith { entry.optDouble(it, 0.0) }
    }

    fun recordSd(modelKey: String, backend: String, seconds: Double) {
        val store = backing() ?: return
        val root = parse(store.read(KEY_SD))
        val key = entryKey(modelKey)
        val entry = root.optJSONObject(key) ?: JSONObject().also { root.put(key, it) }
        entry.put(backend, seconds)
        store.write(KEY_SD, root.toString())
    }

    private fun entryKey(modelKey: String) = "${deviceFingerprint()}#$modelKey"

    private fun parse(text: String?): JSONObject =
        runCatching { JSONObject(text ?: "{}") }.getOrDefault(JSONObject())
}
