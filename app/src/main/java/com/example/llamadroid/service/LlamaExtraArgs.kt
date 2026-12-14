package com.example.llamadroid.service

/**
 * R42 typed llama-server options: log level, warmup, fit-to-memory and NPU sessions. Every default
 * means "emit nothing", so saved servers keep their behaviour. NPU sessions are applied by
 * [LlamaChildEnv] and [HexagonLaunchSupport], not by [LlamaExtraArgs.args].
 */
data class LlamaExtraOptions(
    /** `-lv N` (0..5); null = llama.cpp default. */
    val logLevel: Int? = null,
    /** true emits `--no-warmup`; null/false = default. */
    val skipWarmup: Boolean? = null,
    /** [FIT_DEFAULT] (no flag), [FIT_ON] or [FIT_OFF] -> `--fit on|off` (local servers only). */
    val fitMode: String = FIT_DEFAULT,
    /** Hexagon engine only: number of HTP sessions (1..[MAX_NPU_SESSIONS]). */
    val npuSessions: Int = 1,
    /** Hexagon experiments (env `GGML_HEXAGON_OPBATCH/OPQUEUE/OPPOLL`); null = engine default. */
    val hexOpBatch: Int? = null,
    val hexOpQueue: Int? = null,
    val hexOpPoll: Int? = null
) {
    fun normalized(): LlamaExtraOptions = copy(
        logLevel = logLevel?.takeIf { it in MIN_LOG_LEVEL..MAX_LOG_LEVEL },
        skipWarmup = skipWarmup?.takeIf { it },
        fitMode = fitMode.takeIf { it == FIT_ON || it == FIT_OFF } ?: FIT_DEFAULT,
        npuSessions = npuSessions.coerceIn(1, MAX_NPU_SESSIONS),
        hexOpBatch = hexOpBatch?.takeIf { it in 1..MAX_HEX_VALUE },
        hexOpQueue = hexOpQueue?.takeIf { it in 1..MAX_HEX_VALUE },
        hexOpPoll = hexOpPoll?.takeIf { it in 0..MAX_HEX_VALUE }
    )

    companion object {
        const val FIT_DEFAULT = "default"
        const val FIT_ON = "on"
        const val FIT_OFF = "off"
        const val MIN_LOG_LEVEL = 0
        const val MAX_LOG_LEVEL = 5
        const val MAX_NPU_SESSIONS = 4
        const val MAX_HEX_VALUE = 1_000_000
    }
}

/** Pure argv emission for [LlamaExtraOptions]; flags already in the custom flags win. */
object LlamaExtraArgs {
    private val LOG_FLAGS = setOf("-lv", "--verbosity", "--log-verbosity")
    private val WARMUP_FLAGS = setOf("--no-warmup", "--warmup")
    private val FIT_FLAGS = setOf("--fit", "-fit")

    /** Debug verbosity: ggml prints the scheduler graph dump and HEX_VERBOSE lines only at `-lv 5` (4 is trace). */
    const val DEBUG_LOG_LEVEL = 5
    const val SCHED_DEBUG_LOG_LEVEL = DEBUG_LOG_LEVEL

    /**
     * [customFlagsArgs] are the already filtered custom tokens. Call for local (non-RPC) launches only.
     * [schedulerDebug] (true when Scheduler debug OR Verbose NPU log is on) adds `-lv 5` when no log level (typed or custom) is set, so the graph dump is visible.
     */
    fun args(options: LlamaExtraOptions, customFlagsArgs: List<String>, schedulerDebug: Boolean = false): List<String> {
        val o = options.normalized()
        return buildList {
            val level = o.logLevel ?: SCHED_DEBUG_LOG_LEVEL.takeIf { schedulerDebug }
            level?.let { if (!hasFlag(customFlagsArgs, LOG_FLAGS)) addAll(listOf("-lv", it.toString())) }
            if (o.skipWarmup == true && !hasFlag(customFlagsArgs, WARMUP_FLAGS)) add("--no-warmup")
            if (o.fitMode != LlamaExtraOptions.FIT_DEFAULT && !hasFlag(customFlagsArgs, FIT_FLAGS)) {
                addAll(listOf("--fit", o.fitMode))
            }
        }
    }

    /** True when the raw custom flags text contains `--fit`/`-fit` (which local launches strip). */
    fun customFlagsContainFit(text: String?): Boolean =
        hasFlag(text.orEmpty().trim().split(Regex("\\s+")), FIT_FLAGS)

    /** True when [args] contain any of [flags], also in the `flag=value` form. */
    fun hasFlag(args: List<String>, flags: Set<String>): Boolean =
        args.any { token -> flags.any { flag -> token == flag || token.startsWith("$flag=") } }
}
