package com.example.llamadroid.service.compaction

/**
 * Per-chat compaction settings stored in `LlamaChatEntity.apiParams`. Auto-compaction is on
 * unless the user turned it off; `ChatSettingsState` must carry the fields (its auto-save
 * rebuilds the whole JSON map).
 */
object NativeChatCompactionParams {
    const val KEY_AUTO_COMPACT = "auto_compact_enabled"

    /** What to do when the chat is longer than the context window; see [OverflowPolicy]. */
    const val KEY_OVERFLOW_POLICY = "context_overflow_policy"

    fun autoCompactEnabled(params: Map<String, Any?>): Boolean = when (val value = params[KEY_AUTO_COMPACT]) {
        is Boolean -> value
        is String -> value.toBooleanStrictOrNull() ?: true
        else -> true
    }

    /** Missing/unknown value = [OverflowPolicy.COMPACT], the behaviour before the setting existed. */
    fun overflowPolicy(params: Map<String, Any?>): OverflowPolicy = OverflowPolicy.fromParam(params[KEY_OVERFLOW_POLICY])
}
