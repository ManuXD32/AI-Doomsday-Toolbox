package com.example.llamadroid.service

import com.example.llamadroid.data.model.GgufSplitFiles
import com.example.llamadroid.util.DebugLog
import java.io.File

/**
 * Environment for the llama-server child (R41). Only the names in [ALLOWED] can ever be set, so a
 * profile cannot inject arbitrary variables. [envFor] is pure; [prepare] stages the result for
 * [HexagonLaunchSupport.applyEnvironment] (the single place every engine launch builds its env).
 */
object LlamaChildEnv {
    const val MMAP_ADVICE = "LLAMA_MMAP_ADVICE"
    const val CACHE_DIRECT_IO = "LLAMA_MOE_CACHE_DIRECT_IO"
    const val HEXAGON_PROFILE = "GGML_HEXAGON_PROFILE"
    const val SCHED_DEBUG = "GGML_SCHED_DEBUG"
    const val HEXAGON_VERBOSE = "GGML_HEXAGON_VERBOSE"

    const val HEXAGON_NDEV = "GGML_HEXAGON_DEVICES"

    const val HEXAGON_OPBATCH = "GGML_HEXAGON_OPBATCH"
    const val HEXAGON_OPQUEUE = "GGML_HEXAGON_OPQUEUE"
    const val HEXAGON_OPPOLL = "GGML_HEXAGON_OPPOLL"

    val ALLOWED: Set<String> = setOf(
        MMAP_ADVICE, CACHE_DIRECT_IO, HEXAGON_PROFILE, SCHED_DEBUG, HEXAGON_NDEV,
        HEXAGON_OPBATCH, HEXAGON_OPQUEUE, HEXAGON_OPPOLL, HEXAGON_VERBOSE
    )

    /**
     * The env entries for [options]; "Upstream"/"Auto" values are simply absent. [npuSessions] > 1
     * adds `GGML_HEXAGON_DEVICES`; callers pass 1 for non-Hexagon binaries. [hexExtra] (the typed
     * op batch/queue/poll experiments) is passed only for Hexagon binaries, else null.
     */
    fun envFor(options: LlamaMoeOptions, npuSessions: Int = 1, hexExtra: LlamaExtraOptions? = null): Map<String, String> {
        val o = options.normalized()
        val env = linkedMapOf<String, String>()
        if (o.mmapAdvice != LlamaMoeOptions.ADVICE_UPSTREAM) env[MMAP_ADVICE] = o.mmapAdvice
        if (o.moeCacheMib > 0) {
            when (o.cacheDirectIo) {
                LlamaMoeOptions.DIRECT_IO_ON -> env[CACHE_DIRECT_IO] = "1"
                LlamaMoeOptions.DIRECT_IO_OFF -> env[CACHE_DIRECT_IO] = "0"
            }
        }
        if (npuSessions > 1) env[HEXAGON_NDEV] = npuSessions.coerceAtMost(LlamaExtraOptions.MAX_NPU_SESSIONS).toString()
        if (hexExtra != null && o.npuVerboseLog) env[HEXAGON_VERBOSE] = "1"
        hexExtra?.normalized()?.let { x ->
            x.hexOpBatch?.let { env[HEXAGON_OPBATCH] = it.toString() }
            x.hexOpQueue?.let { env[HEXAGON_OPQUEUE] = it.toString() }
            x.hexOpPoll?.let { env[HEXAGON_OPPOLL] = it.toString() }
        }
        if (o.npuOpProfile) env[HEXAGON_PROFILE] = "1"
        if (o.schedulerDebug) env[SCHED_DEBUG] = "2"
        return env.filterKeys { it in ALLOWED }
    }

    /** Applies [env] to [environment], clearing allowlisted names that [env] does not set. */
    fun applyTo(environment: MutableMap<String, String>, env: Map<String, String>) {
        ALLOWED.forEach { environment.remove(it) }
        env.forEach { (k, v) -> if (k in ALLOWED) environment[k] = v }
    }

    /**
     * Resolves Auto repack for a launch config (the env itself is applied per launch from config.moe by ProcessController): when the CPU-resident
     * weights (model file size, an upper bound) exceed MemAvailable, Auto becomes Off. Returns options for the config.
     */
    fun prepare(options: LlamaMoeOptions, modelPath: String?): LlamaMoeOptions {
        val o = options.normalized()
        if (o.repackMode != LlamaMoeOptions.REPACK_AUTO || modelPath.isNullOrBlank()) return o
        val bytes = runCatching { GgufSplitFiles.totalBytes(modelPath) }.getOrNull()
        val avail = readMemAvailableBytes()
        if (!LlamaMoeOptions.autoRepackDisables(bytes, avail)) return o
        DebugLog.log("LlamaChildEnv: auto repack off, weights $bytes B > MemAvailable $avail B")
        return o.copy(repackMode = LlamaMoeOptions.REPACK_OFF)
    }

    private fun readMemAvailableBytes(): Long? = runCatching {
        File("/proc/meminfo").useLines { lines ->
            lines.firstOrNull { it.startsWith("MemAvailable:") }
                ?.split(Regex("\\s+"))?.getOrNull(1)?.toLongOrNull()?.times(1024L)
        }
    }.getOrNull()
}
