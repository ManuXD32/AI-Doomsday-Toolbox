package com.example.llamadroid.prompt.rewrite

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.example.llamadroid.R
import com.example.llamadroid.data.repository.UnifiedServer
import com.example.llamadroid.data.repository.UnifiedServerKind
import com.example.llamadroid.data.repository.UnifiedServerStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import java.io.IOException

/** Localized failure texts, injected so the session stays free of Android resources in tests. */
internal class RewriteMessages(
    val startFailed: (String) -> String,
    val startTimeout: String,
    val connectionFailed: String,
    val httpError: (Int) -> String,
    val emptyResult: String,
    val unchanged: String,
    val negativeUnsupported: String,
    val emptyInput: String,
) {
    companion object {
        fun from(context: Context): RewriteMessages {
            val app = context.applicationContext
            return RewriteMessages(
                startFailed = { app.getString(R.string.prompt_rewrite_core_start_failed, it) },
                startTimeout = app.getString(R.string.prompt_rewrite_core_start_timeout),
                connectionFailed = app.getString(R.string.prompt_rewrite_core_connection_failed),
                httpError = { app.getString(R.string.prompt_rewrite_core_http_error, it) },
                emptyResult = app.getString(R.string.prompt_rewrite_core_empty_result),
                unchanged = app.getString(R.string.prompt_rewrite_core_unchanged),
                negativeUnsupported = app.getString(R.string.prompt_rewrite_core_negative_unsupported),
                emptyInput = app.getString(R.string.prompt_rewrite_core_empty_input),
            )
        }
    }
}

/**
 * One rewrite conversation with one server. Starts a stopped local server on demand and, in [close],
 * stops it only when this session started it. Remote servers and servers that were already running
 * are never stopped. If nobody calls [close], the server is stopped after [idleStopMs] of inactivity.
 */
class PromptRewriteSession internal constructor(
    private val lifecycle: PromptRewriteServerLifecycle,
    private val catalog: GuideCatalog,
    private val ctx: PromptRewriteContext,
    private val http: RewriteHttp,
    private val messages: RewriteMessages,
    private val scope: CoroutineScope,
    /** True unless another start was already in flight when the session opened. */
    private val mayClaimStart: Boolean = true,
    private val idleStopMs: Long = IDLE_STOP_MS,
    private val startTimeoutMs: Long = START_TIMEOUT_MS,
    private val housekeeping: CoroutineScope = defaultHousekeeping,
    private val log: (String) -> Unit = { Log.i(TAG, it) },
) {
    private val _state = MutableStateFlow<PromptRewriteState>(PromptRewriteState.Idle)
    val state: StateFlow<PromptRewriteState> = _state.asStateFlow()

    private val guide = catalog.resolve(ctx)
    private val lock = Mutex()
    private var job: Job? = null
    private var idleJob: Job? = null
    @Volatile private var startedByUs = false
    @Volatile private var closed = false

    init { armIdleStop() }

    fun rewrite(original: String, target: PromptRewriteTarget, positiveForReference: String? = null) {
        if (closed) return
        job?.cancel()
        armIdleStop()
        job = scope.launch(Dispatchers.IO) {
            val began = System.currentTimeMillis()
            val outcome = try {
                run(original, target, positiveForReference)
            } catch (e: CancellationException) {
                if (e !is TimeoutCancellationException) {
                    if (_state.value !is PromptRewriteState.Result) _state.value = PromptRewriteState.Idle
                    throw e
                }
                PromptRewriteState.Failed(messages.startTimeout)
            } catch (e: IOException) {
                log("guide=${guide.id} target=$target status=io_error class=${e.javaClass.simpleName}")
                PromptRewriteState.Failed(messages.connectionFailed)
            } catch (e: Exception) {
                log("guide=${guide.id} target=$target status=error class=${e.javaClass.simpleName}")
                PromptRewriteState.Failed(messages.connectionFailed)
            }
            _state.value = outcome
            log("guide=${guide.id} target=$target mode=${ctx.mode} status=${outcome.javaClass.simpleName} ms=${System.currentTimeMillis() - began}")
            armIdleStop()
        }
    }

    fun cancel() {
        job?.cancel()
        if (_state.value !is PromptRewriteState.Result) _state.value = PromptRewriteState.Idle
    }

    /** Stops and unloads the server only if this session started it. Safe to call repeatedly. */
    suspend fun close() {
        withContext(NonCancellable) {
            lock.withLock {
                closed = true
                job?.cancel()
                idleJob?.cancel()
                if (startedByUs) {
                    startedByUs = false
                    try {
                        lifecycle.stop()
                        log("guide=${guide.id} server_stop=ok")
                    } catch (e: Exception) {
                        log("guide=${guide.id} server_stop=failed class=${e.javaClass.simpleName}")
                    }
                }
            }
        }
    }

    private fun armIdleStop() {
        if (closed) return
        idleJob?.cancel()
        idleJob = housekeeping.launch {
            delay(idleStopMs)
            close()
        }
    }

    private suspend fun run(
        original: String,
        target: PromptRewriteTarget,
        positiveForReference: String?,
    ): PromptRewriteState {
        if (target == PromptRewriteTarget.NEGATIVE && !catalog.negativeSupported(ctx)) {
            return PromptRewriteState.Failed(messages.negativeUnsupported)
        }
        if (target == PromptRewriteTarget.POSITIVE && original.isBlank()) {
            return PromptRewriteState.Failed(messages.emptyInput)
        }
        ensureServer()?.let { return it }
        _state.value = PromptRewriteState.Generating

        val system = PromptRewriteText.systemPrompt(catalog, guide, target, ctx.mode)
        val user = PromptRewriteText.userMessage(original, target, positiveForReference)
        val url = lifecycle.baseUrl.trimEnd('/') + "/v1/chat/completions"
        var response = http.post(url, PromptRewriteText.requestBody(lifecycle.modelName, system, user, reasoningOff = true))
        if (response.code == 400 || response.code == 422) {
            // Older servers reject the reasoning switches; retry once without them.
            response = http.post(url, PromptRewriteText.requestBody(lifecycle.modelName, system, user, reasoningOff = false))
        }
        if (response.code !in 200..299) return PromptRewriteState.Failed(messages.httpError(response.code))

        val cleaned = PromptRewriteText.parseContent(response.body)?.let(PromptRewriteText::clean).orEmpty()
        if (cleaned.isBlank()) return PromptRewriteState.Failed(messages.emptyResult)
        if (original.isNotBlank() && PromptRewriteText.sameText(cleaned, original)) {
            return PromptRewriteState.Failed(messages.unchanged)
        }
        return PromptRewriteState.Result(cleaned)
    }

    /** Returns a Failed state when the server cannot be brought up, null when it is ready. */
    private suspend fun ensureServer(): PromptRewriteState? {
        if (!lifecycle.managesProcess) return null
        if (lifecycle.isHealthy()) return null
        _state.value = PromptRewriteState.StartingServer(lifecycle.serverName)
        if (mayClaimStart) startedByUs = true // set first so close() cleans up a half-started server
        return try {
            withTimeout(startTimeoutMs) { lifecycle.start() }
            null
        } catch (e: TimeoutCancellationException) {
            log("guide=${guide.id} server_start=timeout")
            PromptRewriteState.Failed(messages.startTimeout)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("guide=${guide.id} server_start=failed class=${e.javaClass.simpleName}")
            PromptRewriteState.Failed(messages.startFailed(e.message?.take(160).orEmpty().ifBlank { e.javaClass.simpleName }))
        }
    }

    internal companion object {
        const val TAG = "PromptRewrite"
        const val IDLE_STOP_MS = 5 * 60_000L
        const val START_TIMEOUT_MS = 180_000L
        private val defaultHousekeeping = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

object PromptRewriteSessions {
    private const val PREFS = "prompt_rewrite"
    private const val KEY_LAST_SERVER = "last_server"

    fun open(
        context: Context,
        server: UnifiedServer,
        ctx: PromptRewriteContext,
        scope: CoroutineScope,
    ): PromptRewriteSession {
        val app = context.applicationContext
        return PromptRewriteSession(
            lifecycle = RegistryServerLifecycle(app, server),
            catalog = PromptRewriteGuides.catalog(app),
            ctx = ctx,
            http = PromptRewriteHttpClient,
            messages = RewriteMessages.from(app),
            scope = scope,
            mayClaimStart = server.status != UnifiedServerStatus.STARTING,
        )
    }

    fun lastServerKey(context: Context): String? =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LAST_SERVER, null)

    fun rememberServer(context: Context, server: UnifiedServer) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit { putString(KEY_LAST_SERVER, serverKey(server)) }
    }

    fun serverKey(server: UnifiedServer): String {
        val id = if (server.kind == UnifiedServerKind.LOCAL_MANAGED) server.cardId ?: server.rowId else server.rowId ?: server.cardId
        return "${server.kind.name}|${id ?: 0}|${server.host}:${server.port}"
    }
}
