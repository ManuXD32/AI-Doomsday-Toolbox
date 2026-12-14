package com.example.llamadroid.service.compaction

import com.example.llamadroid.service.OllamaService.ChatMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/** "When the chat is longer than the context": stored per chat as [param]. */
enum class OverflowPolicy(val param: String) {
    COMPACT("compact"),
    TRIM("trim"),
    ASK("ask");

    companion object {
        fun fromParam(value: Any?): OverflowPolicy =
            entries.firstOrNull { it.param == (value as? String)?.lowercase() } ?: COMPACT
    }
}

/** The user's answer in the Ask flow. */
enum class OverflowChoice { COMPACT, TRIM, CANCEL }

/**
 * Pure "trim oldest messages" step. Keeps the leading system messages and the newest turns that
 * fit; the kept tail always starts at a user message so tool calls stay with their results.
 */
object ConversationTrimmer {
    /** Share of the usable window the trimmed prompt may fill (margin for the chars/4 estimate). */
    const val FIT_RATIO = 0.85
    /** Tighter share used after the server already rejected the prompt. */
    const val OVERFLOW_FIT_RATIO = 0.7

    /** Estimated-prompt share of the usable window above which TRIM/ASK act before sending. */
    const val PROACTIVE_RATIO = 0.95

    fun shouldAct(estimatedPromptTokens: Int, contextTokens: Int, outputReserve: Int): Boolean {
        if (contextTokens <= 0) return false
        val usable = (contextTokens - outputReserve).coerceAtLeast(1)
        return estimatedPromptTokens >= PROACTIVE_RATIO * usable
    }

    /**
     * Index in [messages] where the kept tail starts, or null when nothing can be dropped (no
     * older user turn). [forceDrop] drops at least the oldest user turn even if the estimate fits
     * (used after a server overflow error). If even the newest turn alone does not fit, it is
     * still kept (the caller then surfaces the server error).
     */
    fun keptStart(
        messages: List<ChatMessage>,
        contextTokens: Int,
        outputReserve: Int,
        toolTokens: Int,
        estimator: TokenEstimator,
        forceDrop: Boolean
    ): Int? {
        val firstBody = messages.indexOfFirst { it.role != "system" }.let { if (it < 0) messages.size else it }
        val userIdx = (firstBody until messages.size).filter { messages[it].role == "user" }
        if (userIdx.size < 2) return null
        val ratio = if (forceDrop) OVERFLOW_FIT_RATIO else FIT_RATIO
        val budget = ((contextTokens - outputReserve - toolTokens).coerceAtLeast(1) * ratio).toInt()
        val system = estimator.estimateMessages(messages.subList(0, firstBody))
        var cut = userIdx.last()
        // Newest -> oldest: widen the tail while it still fits.
        for (k in userIdx.size - 2 downTo (if (forceDrop) 1 else 0)) {
            val candidate = userIdx[k]
            if (system + estimator.estimateMessages(messages.subList(candidate, messages.size)) <= budget) cut = candidate
            else break
        }
        return cut.takeIf { it > userIdx.first() }
    }

    /** Exact prompt size from llama-server's "request (8886 tokens) exceeds ..." error, if present. */
    fun promptTokensFromError(message: String?): Int? =
        message?.let { Regex("""\((\d+)\s*tokens?\)""").find(it)?.groupValues?.get(1)?.toIntOrNull() }
}

/**
 * Hand-off between the tool/chat loop (which needs an answer to continue) and the chat screen's
 * dialog. A request nobody answers within [TIMEOUT_MS] counts as [OverflowChoice.CANCEL].
 */
object NativeChatOverflowChoices {
    const val TIMEOUT_MS = 120_000L

    class Request(val chatId: Long, val promptTokens: Int, val contextTokens: Int) {
        internal val answer = CompletableDeferred<OverflowChoice>()
        fun resolve(choice: OverflowChoice) { answer.complete(choice) }
    }

    val pending = MutableStateFlow<Request?>(null)

    suspend fun ask(chatId: Long, promptTokens: Int, contextTokens: Int): OverflowChoice {
        val request = Request(chatId, promptTokens, contextTokens)
        pending.value = request
        return try {
            withTimeoutOrNull(TIMEOUT_MS) { request.answer.await() } ?: OverflowChoice.CANCEL
        } finally {
            request.answer.complete(OverflowChoice.CANCEL)
            pending.compareAndSet(request, null)
        }
    }
}
