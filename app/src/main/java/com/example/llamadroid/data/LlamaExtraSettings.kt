package com.example.llamadroid.data

import android.content.SharedPreferences
import androidx.core.content.edit
import com.example.llamadroid.service.LlamaExtraOptions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Persisted R42 launch options (log level, warmup, fit, NPU sessions), mirroring [LlamaMoeSettings]. */
class LlamaExtraSettings(private val prefs: SharedPreferences) {
    private val _options = MutableStateFlow(load())
    val options: StateFlow<LlamaExtraOptions> = _options.asStateFlow()

    /** Normalise, persist and publish [value]. */
    fun set(value: LlamaExtraOptions) {
        val n = value.normalized()
        prefs.edit {
            if (n.logLevel == null) remove(KEY_LOG) else putInt(KEY_LOG, n.logLevel)
            if (n.skipWarmup == null) remove(KEY_SKIP_WARMUP) else putBoolean(KEY_SKIP_WARMUP, n.skipWarmup)
            putString(KEY_FIT, n.fitMode)
            putInt(KEY_NPU_SESSIONS, n.npuSessions)
            putOptInt(KEY_HEX_BATCH, n.hexOpBatch)
            putOptInt(KEY_HEX_QUEUE, n.hexOpQueue)
            putOptInt(KEY_HEX_POLL, n.hexOpPoll)
        }
        _options.value = n
    }

    fun update(transform: (LlamaExtraOptions) -> LlamaExtraOptions) = set(transform(_options.value))

    private fun load(): LlamaExtraOptions = LlamaExtraOptions(
        logLevel = if (prefs.contains(KEY_LOG)) prefs.getInt(KEY_LOG, 0) else null,
        skipWarmup = if (prefs.contains(KEY_SKIP_WARMUP)) prefs.getBoolean(KEY_SKIP_WARMUP, false) else null,
        fitMode = prefs.getString(KEY_FIT, null) ?: LlamaExtraOptions.FIT_DEFAULT,
        npuSessions = prefs.getInt(KEY_NPU_SESSIONS, 1),
        hexOpBatch = optInt(KEY_HEX_BATCH),
        hexOpQueue = optInt(KEY_HEX_QUEUE),
        hexOpPoll = optInt(KEY_HEX_POLL)
    ).normalized()

    private fun optInt(key: String): Int? = if (prefs.contains(key)) prefs.getInt(key, 0) else null

    private fun SharedPreferences.Editor.putOptInt(key: String, value: Int?) {
        if (value == null) remove(key) else putInt(key, value)
    }

    private companion object {
        const val KEY_LOG = "llama_log_level"
        const val KEY_SKIP_WARMUP = "llama_skip_warmup"
        const val KEY_FIT = "llama_fit_mode"
        const val KEY_NPU_SESSIONS = "llama_npu_sessions"
        const val KEY_HEX_BATCH = "llama_hex_op_batch"
        const val KEY_HEX_QUEUE = "llama_hex_op_queue"
        const val KEY_HEX_POLL = "llama_hex_op_poll"
    }
}
