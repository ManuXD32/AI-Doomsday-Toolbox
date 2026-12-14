package com.example.llamadroid.service

import android.content.Context
import androidx.core.content.edit
import java.io.File

/**
 * `--no-host` handling for the ggml-hexagon (NPU) llama engines (R36 H1).
 *
 * Big models can exhaust the HTP IOVA space when the host buffers are mapped into the DSP
 * (`fastrpc_mmap failed`, "possibly out of IOVA space, try --no-host"). The flag keeps the weights in
 * device-only buffers. It is saved per model key (name + size) and can be forced per server profile.
 */
object HexagonNoHost {
    const val FLAG = "--no-host"
    private const val PREFS = "hexagon_nohost_r36"
    private val FAILURE_MARKERS = listOf("out of iova space", "fastrpc_mmap failed")

    /** True when a llama.cpp/ggml-hexagon output line reports the IOVA mapping failure. */
    fun isIovaFailure(text: String?): Boolean =
        text != null && FAILURE_MARKERS.any { text.contains(it, ignoreCase = true) }

    /** True when the finished run's captured output or startup failure shows the IOVA failure (R44: not only live log lines). */
    fun resultShowsIova(result: ProcessRunResult?): Boolean =
        result != null && (result.recentOutput.any { isIovaFailure(it) } || isIovaFailure(result.startupFailureMessage))

    /** `--no-host` only when requested, the engine is Hexagon and the user's custom flags do not already set it. */
    fun serverArgs(enabled: Boolean, hexagon: Boolean, customFlagsArgs: List<String>): List<String> =
        if (enabled && hexagon && FLAG !in customFlagsArgs) listOf(FLAG) else emptyList()

    /** llama-bench takes a value: `--no-host 1`. */
    fun benchArgs(enabled: Boolean): List<String> = if (enabled) listOf(FLAG, "1") else emptyList()

    /**
     * Retry exactly once for an unexpected Hexagon exit that printed the IOVA failure. A server exit is never a
     * success (pass completedOk = false): the mapping can fail while serving, after readiness (R37). Only a
     * finished llama-bench run counts as completedOk.
     */
    fun shouldRetry(
        hexagon: Boolean,
        completedOk: Boolean,
        stoppedIntentionally: Boolean,
        iovaFailureSeen: Boolean,
        alreadyNoHost: Boolean
    ): Boolean = hexagon && !completedOk && !stoppedIntentionally && iovaFailureSeen && !alreadyNoHost

    /** Profile choice wins; otherwise the choice learned for this model; otherwise off. */
    fun resolve(profileChoice: Boolean?, savedForModel: Boolean?): Boolean = profileChoice ?: savedForModel ?: false

    fun saved(context: Context, modelKey: String): Boolean? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return if (prefs.contains(modelKey)) prefs.getBoolean(modelKey, false) else null
    }

    fun save(context: Context, modelKey: String, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(modelKey, enabled) }
    }

    fun savedFor(context: Context, modelFile: File): Boolean? = saved(context, HexagonLaunchSupport.modelKey(modelFile))
}
