package com.example.llamadroid.service

/** Idle-sleep phase of a llama-server started with `--sleep-idle-seconds`. */
enum class LlamaIdleSleepPhase { SLEEPING, WAKING }

/**
 * Pure parser for the llama-server idle-sleep log lines. With `--sleep-idle-seconds` the server
 * unloads the model when idle ("server is entering sleeping state") and reloads it on the next
 * request ("server is exiting sleeping state"). The process stays alive and /health stays OK, so
 * these lines must not be treated as a fresh startup.
 *
 * Note: the llama.cpp sources are not vendored in this repo; the wording is taken from
 * tools/server/server-context.cpp (handle_sleeping_state). Matching is case-insensitive and
 * tolerant of the "srv  handle_sleeping_state:" prefix.
 */
object LlamaIdleSleepParser {
    /** Status texts carried by [ServerState.Loading] and persisted in the session snapshot. */
    const val STATUS_SLEEPING = "Sleeping (idle)"
    const val STATUS_WAKING = "Waking up..."

    /** The phase a single log line moves to, or null when the line says nothing about sleep. */
    fun phaseForLine(line: String): LlamaIdleSleepPhase? {
        val l = line.lowercase()
        return when {
            "entering sleeping state" in l -> LlamaIdleSleepPhase.SLEEPING
            "exiting sleeping state" in l -> LlamaIdleSleepPhase.WAKING
            else -> null
        }
    }

    /** True when [line] shows the model finished reloading after a wake. */
    fun isWakeReady(line: String): Boolean {
        val l = line.lowercase()
        return "all slots are idle" in l || "launch_slot_" in l || "processing task" in l
    }

    fun statusTextFor(phase: LlamaIdleSleepPhase): String =
        if (phase == LlamaIdleSleepPhase.SLEEPING) STATUS_SLEEPING else STATUS_WAKING

    fun phaseOfStatusText(text: String?): LlamaIdleSleepPhase? = when (text) {
        STATUS_SLEEPING -> LlamaIdleSleepPhase.SLEEPING
        STATUS_WAKING -> LlamaIdleSleepPhase.WAKING
        else -> null
    }
}
