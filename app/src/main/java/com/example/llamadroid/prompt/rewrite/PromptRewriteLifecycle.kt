package com.example.llamadroid.prompt.rewrite

import android.content.Context
import com.example.llamadroid.data.model.LlamaServerEntity
import com.example.llamadroid.data.model.buildLlamaServerBaseUrl
import com.example.llamadroid.data.repository.LlamaServerRegistry
import com.example.llamadroid.data.repository.UnifiedServer
import com.example.llamadroid.data.repository.UnifiedServerKind
import com.example.llamadroid.service.LlamaServerAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Abstraction over start/stop of the chosen server so the session can be tested with a fake. */
internal interface PromptRewriteServerLifecycle {
    val serverName: String
    val baseUrl: String
    /** Sent as `model` when the engine needs it (llama-swap, Ollama); null otherwise. */
    val modelName: String?
    /** False for remote servers, which are never started or stopped. */
    val managesProcess: Boolean
    suspend fun isHealthy(): Boolean
    /** Returns once the server is ready to serve requests. */
    suspend fun start()
    suspend fun stop()
}

internal data class RewriteHttpResponse(val code: Int, val body: String)

internal fun interface RewriteHttp {
    /** POSTs JSON to [url]; throws [IOException] on transport failure. */
    suspend fun post(url: String, body: String): RewriteHttpResponse
}

internal object PromptRewriteHttpClient : RewriteHttp {
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(LlamaServerAuth.interceptor)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .callTimeout(120, TimeUnit.SECONDS)
            .build()
    }

    override suspend fun post(url: String, body: String): RewriteHttpResponse =
        execute(Request.Builder().url(url).post(body.toRequestBody("application/json".toMediaType())).build())

    suspend fun get(url: String, timeoutMs: Long): Int? = try {
        client.newBuilder().callTimeout(timeoutMs, TimeUnit.MILLISECONDS).build().let { c ->
            execute(c, Request.Builder().url(url).get().build()).code
        }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private suspend fun execute(request: Request): RewriteHttpResponse = execute(client, request)

    private suspend fun execute(c: OkHttpClient, request: Request): RewriteHttpResponse =
        suspendCancellableCoroutine { cont ->
            val call = c.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        response.use { RewriteHttpResponse(it.code, it.body?.string().orEmpty()) }
                    } catch (e: IOException) {
                        if (cont.isActive) cont.resumeWithException(e)
                        return
                    }
                    if (cont.isActive) cont.resume(result)
                }
            })
        }
}

/** Real lifecycle backed by [LlamaServerRegistry], the same start/stop path the server screens use. */
internal class RegistryServerLifecycle(
    context: Context,
    private val server: UnifiedServer,
    private val registry: LlamaServerRegistry = LlamaServerRegistry(context.applicationContext),
) : PromptRewriteServerLifecycle {
    override val serverName: String = server.name
    override val baseUrl: String = buildLlamaServerBaseUrl(connectHost(server.host), server.port)
    override val modelName: String? =
        server.modelName?.takeIf { it.isNotBlank() && server.engine != LlamaServerEntity.ENGINE_LLAMA_SERVER }
    override val managesProcess: Boolean = server.kind != UnifiedServerKind.REMOTE

    override suspend fun isHealthy(): Boolean =
        PromptRewriteHttpClient.get(baseUrl.trimEnd('/') + "/health", HEALTH_TIMEOUT_MS) == 200

    override suspend fun start() {
        registry.start(server)
        // The coordinator already waits for readiness; this only covers a slow first /health.
        var waited = 0L
        while (!isHealthy() && waited < READY_GRACE_MS) {
            delay(POLL_MS)
            waited += POLL_MS
        }
    }

    override suspend fun stop() {
        withContext(Dispatchers.IO) { registry.stop(server) }
    }

    private companion object {
        const val HEALTH_TIMEOUT_MS = 3_000L
        const val READY_GRACE_MS = 30_000L
        const val POLL_MS = 1_000L

        fun connectHost(host: String) = if (host.trim() == "0.0.0.0") "127.0.0.1" else host
    }
}
