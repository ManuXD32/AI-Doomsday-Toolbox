package com.example.llamadroid.service.compaction

import com.example.llamadroid.service.asLlamaHttp
import com.example.llamadroid.data.model.LlamaChatEntity
import com.example.llamadroid.data.model.LlamaServerEntity
import com.example.llamadroid.service.parseKvServerProps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * The context window a native chat really has. Chats created from the New chat sheet store
 * `contextSize = 0` ("use the server's"); without resolving it the context ring has no window
 * and compaction never triggers. Order: the chat's own positive value, the managed card's probed
 * per-slot context, then llama-server's `/props` per-slot `n_ctx` (cached briefly per endpoint).
 */
object NativeChatContextWindow {
    private const val CACHE_MS = 10 * 60_000L
    private data class Cached(val tokens: Int, val at: Long)
    private val probed = ConcurrentHashMap<String, Cached>()

    /** Pure choice between the known sources; 0 when none is known. */
    fun choose(chatContext: Int, managedContext: Int?, probedContext: Int?): Int = when {
        chatContext > 0 && managedContext != null && managedContext > 0 -> minOf(chatContext, managedContext)
        chatContext > 0 -> chatContext
        managedContext != null && managedContext > 0 -> managedContext
        probedContext != null && probedContext > 0 -> probedContext
        else -> 0
    }

    /** Resolves the window for a llama-server chat; other engines keep the chat's own value. */
    suspend fun resolve(server: LlamaServerEntity, chat: LlamaChatEntity, managedContext: Int?): Int {
        if (server.isLiteRtEngine() || server.isOllamaEngine()) return chat.contextSize.coerceAtLeast(0)
        val direct = choose(chat.contextSize, managedContext, null)
        if (direct > 0) return direct
        // A model llama-swap has not loaded yet cannot be asked: its name often carries the size ("_65k").
        return choose(0, null, probeServer(server) ?: inferNativeHarnessContextWindow(server.modelName)?.toInt())
    }

    /** Per-slot context the server reports for its own model (llama-swap: that model's upstream). */
    suspend fun probeServer(server: LlamaServerEntity): Int? =
        probe(server.baseUrl(), server.modelName, server.isLlamaSwapEngine())

    /** Last probed per-slot context for [baseUrl] (and [modelId]), without network I/O. */
    fun cached(baseUrl: String, modelId: String? = null): Int? = probed[cacheKey(baseUrl, modelId)]?.tokens

    private fun cacheKey(baseUrl: String, modelId: String?): String =
        baseUrl.trimEnd('/') + "|" + modelId?.trim().orEmpty()

    /** `/props` URL: llama-swap serves several models, so a named one is asked through `/upstream/<model>/props`. */
    internal fun propsUrl(baseUrl: String, modelId: String?, llamaSwap: Boolean): String {
        val key = baseUrl.trimEnd('/')
        val model = modelId?.trim().orEmpty()
        if (!llamaSwap || model.isEmpty()) return "$key/props"
        val encoded = model.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        return "$key/upstream/$encoded/props"
    }

    /** True when llama-swap's `/running` reply lists [modelId] as ready. */
    internal fun isRunning(body: String?, modelId: String): Boolean = runCatching {
        val rows = org.json.JSONObject(body.orEmpty()).optJSONArray("running") ?: return false
        (0 until rows.length()).any { i ->
            val row = rows.optJSONObject(i) ?: return@any false
            row.optString("model") == modelId.trim() && row.optString("state", "ready") == "ready"
        }
    }.getOrDefault(false)

    /** Test seam: returns the response body for [url], or null on any failure. Short timeout, never throws. */
    internal var fetchBody: suspend (String) -> String? = { url ->
        withContext(Dispatchers.IO) {
            runCatching {
                val conn = URL(url).openConnection().asLlamaHttp()
                try {
                    conn.connectTimeout = 3_000
                    conn.readTimeout = 3_000
                    if (conn.responseCode in 200..299) conn.inputStream.bufferedReader().use { it.readText() } else null
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
        }
    }

    internal fun clearCache() = probed.clear()

    /** Cached for [CACHE_MS] per base URL + model id; a failed probe returns null and is not cached. */
    internal suspend fun probe(baseUrl: String, modelId: String? = null, llamaSwap: Boolean = false): Int? {
        val key = cacheKey(baseUrl, modelId)
        probed[key]?.takeIf { System.currentTimeMillis() - it.at < CACHE_MS }?.let { return it.tokens }
        // Asking llama-swap for a model's props LOADS that model and can unload the one in use, so only a
        // model it already runs is asked (opening a chat runs this too, for the context gauge).
        if (llamaSwap && !modelId.isNullOrBlank() &&
            !isRunning(runCatching { fetchBody(baseUrl.trimEnd('/') + "/running") }.getOrNull(), modelId)
        ) return null
        val tokens = runCatching { fetchBody(propsUrl(baseUrl, modelId, llamaSwap)) }.getOrNull()
            ?.let { parseKvServerProps(it)?.slotNCtx }
            ?.takeIf { it > 0 } ?: return null
        probed[key] = Cached(tokens, System.currentTimeMillis())
        return tokens
    }
}
