package com.example.llamadroid.service.compaction

import com.example.llamadroid.data.model.LlamaServerEntity

/**
 * The context window of a DeepSeek subagent / harness model. Order for every server kind:
 * value entered in the delegation settings, managed server's probed value, the per-slot context the
 * server reports for THAT model, a size token in the model name, the chat's own value when > 0,
 * then [DEFAULT_CONTEXT]. A truthful small value (4096) is kept; 0 is never raised to 2048.
 */
object SubagentContextWindow {
    const val DEFAULT_CONTEXT = 32_768
    private const val MAX_DEFAULT_OUTPUT = 8_192

    fun choose(entered: Int?, managed: Int?, reported: Int?, fromName: Int?, chatContext: Int): Int =
        listOf(entered, managed, reported, fromName, chatContext).firstOrNull { it != null && it > 0 } ?: DEFAULT_CONTEXT

    /** Never blocks on a failed probe: [NativeChatContextWindow.probeServer] returns null instead of throwing. */
    suspend fun resolve(server: LlamaServerEntity, entered: Int?, managed: Int?, chatContext: Int): Int {
        if ((entered ?: 0) > 0) return entered!!
        if ((managed ?: 0) > 0) return managed!!
        val reported = if (server.isLiteRtEngine() || server.isOllamaEngine()) null else NativeChatContextWindow.probeServer(server)
        val fromName = inferNativeHarnessContextWindow(server.modelName)?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()
        return choose(null, null, reported, fromName, chatContext)
    }

    /** Default output budget: a quarter of the window, at least 512 and at most 8192. */
    fun defaultMaxOutput(contextTokens: Int): Int = (contextTokens / 4).coerceIn(512, MAX_DEFAULT_OUTPUT)

    /**
     * Window recorded for "Compact now": [resolved] (chat value, managed or probed) when known, else
     * the model-name token, else [DEFAULT_CONTEXT]. Never 0.
     */
    fun forCompactNow(resolved: Int, fromName: Int?): Int =
        if (resolved > 0) resolved else fromName?.takeIf { it > 0 } ?: DEFAULT_CONTEXT
}
