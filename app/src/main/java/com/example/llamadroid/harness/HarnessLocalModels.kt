package com.example.llamadroid.harness

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import com.example.llamadroid.R
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.data.model.LITERT_BACKEND_GPU
import com.example.llamadroid.data.model.LiteRtModelEntity
import com.example.llamadroid.data.model.LlamaChatEntity
import com.example.llamadroid.data.model.defaultLiteRtEngineMaxTokens
import com.example.llamadroid.service.ManagedLlamaServerCoordinator
import com.example.llamadroid.service.LlamaServerUsageLease
import com.example.llamadroid.harness.HarnessWorkspaceAccess.Companion.readBounded
import com.example.llamadroid.service.LITERT_PARAM_MAX_OUTPUT_TOKENS
import com.example.llamadroid.service.LITERT_PARAM_MTP_ENABLED
import com.example.llamadroid.service.LITERT_PARAM_ENGINE_OWNER
import com.example.llamadroid.service.AgentTool
import com.example.llamadroid.service.LlamaPromptProcessingProgress
import com.example.llamadroid.service.LlamaServerChatService
import com.example.llamadroid.service.LlamaServerRequestOptions
import com.example.llamadroid.service.LlamaServerSamplingParams
import com.example.llamadroid.service.LlamaSlotAffinityMode
import com.example.llamadroid.service.LlamaSlotOwnerKey
import com.example.llamadroid.service.KvCacheKey
import com.example.llamadroid.service.LlamaServerSessionOwnerStore
import com.example.llamadroid.service.LlamaServerSessionStateStore
import com.example.llamadroid.service.LlamaServerSessionStatus
import com.example.llamadroid.service.ManagedLlamaServerException
import com.example.llamadroid.service.ManagedLlamaServerHttp
import com.example.llamadroid.util.NativeProcessCleanup
import com.example.llamadroid.service.KvSlotOwnerSpec
import com.example.llamadroid.service.NativeChatKvCacheCoordinator
import com.example.llamadroid.service.normalizePhysicalEndpoint
import com.example.llamadroid.service.OllamaService
import com.example.llamadroid.service.LiteRtConversationMessage
import com.example.llamadroid.service.LiteRtConversationOverride
import com.example.llamadroid.service.LiteRtLmChatRequest
import com.example.llamadroid.service.LiteRtLmWorkerClient
import com.example.llamadroid.service.LiteRtToolCallSpec
import com.example.llamadroid.service.LiteRtToolDefinition
import com.example.llamadroid.service.resolveAgentLiteRtContextTokens
import com.example.llamadroid.service.resolveAgentLiteRtMaxOutputTokens
import com.example.llamadroid.service.resolveLiteRtBackend
import com.example.llamadroid.service.resolveLiteRtRequestedOutputTokens
import com.example.llamadroid.service.compactLiteRtToolParameterSchemaJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll

internal fun resolveHarnessLiteRtContextTokens(
    model: LiteRtModelEntity,
    perModelOverride: Int?,
    globalOverride: Int,
): Int {
    val harnessDefault = minOf(
        HARNESS_LITERT_DEFAULT_CONTEXT_TOKENS,
        model.defaultLiteRtEngineMaxTokens()?.takeIf { it > 0 } ?: HARNESS_LITERT_DEFAULT_CONTEXT_TOKENS,
    )
    val selectedOverride = perModelOverride?.takeIf { it > 0 }
        ?: globalOverride.takeIf { it > 0 }
        ?: harnessDefault
    return resolveAgentLiteRtContextTokens(
        savedContextTokens = selectedOverride,
        model = model,
        fallbackContextTokens = HARNESS_LITERT_DEFAULT_CONTEXT_TOKENS,
    )
}

internal const val HARNESS_LITERT_DEFAULT_CONTEXT_TOKENS = 16_384
internal const val HARNESS_LITERT_DEFAULT_OUTPUT_TOKENS = 2_048

internal fun resolveHarnessLiteRtOutputTokens(
    model: LiteRtModelEntity,
    requestedOutputTokens: Int?,
    perModelMaximum: Long?,
    globalMaximum: Int,
    contextTokens: Int,
): Int {
    val requestedOrConfiguredOutput = resolveLiteRtRequestedOutputTokens(
        requestedOutputTokens = requestedOutputTokens,
        perModelMaximum = perModelMaximum,
        globalMaximum = globalMaximum,
    )
    val hasSavedOutputOverride = perModelMaximum?.let { it in 1L..Int.MAX_VALUE.toLong() } == true || globalMaximum > 0
    // The upstream OpenAI-compatible route can supply the generic 8,096-token
    // default even when the app has no saved LiteRT output override. Treat that
    // as a request ceiling and apply Harness's safer automatic default. Smaller
    // request budgets and saved per-model/global values remain effective.
    val configuredOutput = when {
        requestedOrConfiguredOutput == null -> HARNESS_LITERT_DEFAULT_OUTPUT_TOKENS
        !hasSavedOutputOverride -> minOf(requestedOrConfiguredOutput, HARNESS_LITERT_DEFAULT_OUTPUT_TOKENS)
        else -> requestedOrConfiguredOutput
    }
    return resolveAgentLiteRtMaxOutputTokens(
        savedMaxOutputTokens = configuredOutput,
        resolvedContextTokens = contextTokens,
        model = model,
    )
}

/** Provider adapter uses existing catalogs and workers; Harness remains the only agent loop. */
class HarnessLocalModels(
    private val context: Context,
    private val database: AppDatabase,
    /** Runtime that owns this instance; keys the harness KV caches. */
    private val runtimeId: String = com.example.llamadroid.harness.runtime.HarnessRuntimeScope.id(context),
) {
    private val settings: SettingsRepository get() = SettingsRepository(context)
    private val modelCapabilities = HarnessLocalModelCapabilityStore(context)
    private val managedServers = ManagedLlamaServerCoordinator(context, database)
    /** Streaming inference has no wall-clock read deadline; cancellation owns the call. */
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS)
        .addInterceptor(com.example.llamadroid.service.LlamaServerAuth.interceptor).build()
    private val inference = Mutex()
    private val activeRequests = java.util.concurrent.ConcurrentHashMap.newKeySet<Job>()
    /** Runtime-only safety latch; saved per-model choices remain unchanged. */
    private val degradedLiteRtModels = HarnessLiteRtDegradedModeLatch()
    private val mutableGenerationActivity = MutableStateFlow<Map<String, HarnessGenerationActivity>>(emptyMap())
    /** Active request metadata for native waiting/prefill presentation. */
    val generationActivity: StateFlow<Map<String, HarnessGenerationActivity>> =
        mutableGenerationActivity.asStateFlow()
    private val ownership = context.getSharedPreferences("harness_inference_owners", Context.MODE_PRIVATE)
    private val ownershipLock = Any()
    @Volatile private var owner = "harness-${UUID.randomUUID()}"

    fun beginRuntime(generation: String) {
        owner = "harness-$generation"
        // A worker death is evidence for this runtime/session only. Do not carry
        // a degraded profile into a later Harness launch or model replacement.
        degradedLiteRtModels.clear()
    }

    suspend fun releaseOwnedResources(retainActiveRuntime: Boolean = false) {
        val retainedOwner = owner.takeIf { retainActiveRuntime }
        val previous = synchronized(ownershipLock) {
            ownership.getStringSet("owners", emptySet()).orEmpty().filterNot { it == retainedOwner }
        }
        previous.forEach { token ->
            LiteRtLmWorkerClient(context).releaseOwnedEngines(token)
            synchronized(ownershipLock) {
                val remaining = ownership.getStringSet("owners", emptySet()).orEmpty().toMutableSet().apply { remove(token) }
                persistOwners(remaining)
            }
        }
    }

    suspend fun models(): JSONObject {
        val settings = this.settings
        val data = JSONArray()
        database.liteRtModelDao().getAllOnce().filter { File(it.path).exists() }.forEach { model ->
            val wireId = "litert:${model.id}"
            val capabilityOverride = modelCapabilities.get(wireId)
            val advertisedContext = model.defaultLiteRtEngineMaxTokens()
            val modelContextOverride = capabilityOverride?.contextTokens
                ?.takeIf { it in 1L..Int.MAX_VALUE.toLong() }
                ?.toInt()
            val requestedContext = resolveHarnessLiteRtContextTokens(
                model = model,
                perModelOverride = modelContextOverride,
                globalOverride = settings.agentLiteRtContextTokens.value,
            )
            val effectiveOutput = resolveHarnessLiteRtOutputTokens(
                model = model,
                requestedOutputTokens = null,
                perModelMaximum = capabilityOverride?.maxOutputTokens,
                globalMaximum = settings.agentLiteRtMaxOutputTokens.value,
                contextTokens = requestedContext,
            )
            val effectiveBackendLimits = resolveLiteRtBackend(
                model = model,
                requestedBackend = settings.agentLiteRtBackend.value,
                requestedContextTokens = requestedContext,
                requestedOutputTokens = effectiveOutput,
            )
            val effectiveCatalogContext = effectiveBackendLimits.contextTokens
            HarnessModelLabels.register("litert:${model.id}", model.displayName)
            data.put(JSONObject().put("id", "litert:${model.id}").put("object", "model")
                .put("owned_by", "adt-litert").put("name", model.displayName)
                .apply {
                    effectiveCatalogContext.takeIf { modelContextOverride != null || advertisedContext != null }
                        ?.takeIf { it > 0 }
                        ?.let { put("context_length", it) }
                    put("effective_backend_context_length", effectiveCatalogContext)
                    put("effective_backend_max_output_tokens", effectiveBackendLimits.outputTokens)
                    put("effective_backend", effectiveBackendLimits.effectiveBackend)
                    put("requested_backend", effectiveBackendLimits.requestedBackend)
                    put(
                        "gpu_safety_limit_applied",
                        effectiveBackendLimits.effectiveBackend == LITERT_BACKEND_GPU &&
                            effectiveBackendLimits.gpuWouldReduceRequest,
                    )
                    put("auto_chose_cpu_for_capacity", effectiveBackendLimits.autoChoseCpuForCapacity)
                    advertisedContext?.takeIf { it > 0 }?.let { put("advertised_context_length", it) }
                    when {
                        modelContextOverride != null -> put("capabilitySource", "explicit")
                        advertisedContext != null -> put("capabilitySource", "detected")
                    }
                    put("max_output_tokens", effectiveBackendLimits.outputTokens)
                }
                .put("input_modalities", JSONArray().put("text").apply { if (model.supportsVision) put("image"); if (model.supportsAudio) put("audio") }))
        }
        val helperVision = com.example.llamadroid.service.vision.VisionDescriptionService.isConfigured(context)
        managedServers.catalog().forEach { info ->
            val row = info.modelRow(helperVision)
            HarnessModelLabels.register("llama:${info.card.id}", info.card.name)
            modelCapabilities.get("llama:${info.card.id}")?.maxOutputTokens
                ?.takeIf { it in 1L..Int.MAX_VALUE.toLong() }
                ?.let { row.put("max_output_tokens", it) }
            data.put(row)
        }
        val saved = database.ollamaServerDao().getAllServers().first().take(32)
        val endpoints = (listOf("default" to settings.ollamaUrl.value) + saved.map { it.id.toString() to it.url }).distinctBy { it.second.trimEnd('/') }
        val discovered = coroutineScope { endpoints.map { (key, url) -> async(Dispatchers.IO) {
            runCatching {
                client.newBuilder().connectTimeout(3, TimeUnit.SECONDS).readTimeout(3, TimeUnit.SECONDS).build()
                    .newCall(Request.Builder().url(url.trimEnd('/') + "/api/tags").build()).execute().use { response ->
                        check(response.isSuccessful)
                        val tags = JSONObject(requireNotNull(response.body).byteStream().use { String(it.readBounded(1024 * 1024), Charsets.UTF_8) })
                            .optJSONArray("models") ?: JSONArray()
                        tags.objects().take(256).map { item ->
                            val name = item.getString("name")
                            JSONObject().put("id", "ollama:$key:$name").put("object", "model").put("owned_by", "adt-ollama").put("name", name)
                        }
                    }
            }.getOrDefault(emptyList())
        } }.awaitAll().flatten() }
        discovered.forEach { data.put(it) }
        return JSONObject().put("object", "list").put("data", data)
    }

    /** Called only for explicit selection or inference, never by model discovery. */
    suspend fun prepare(modelId: String): JSONObject = coroutineScope {
        val cardId = modelId.removePrefix("llama:").toLongOrNull()
            ?.takeIf { modelId.startsWith("llama:") && it > 0 } ?: error("MANAGED_MODEL_NOT_FOUND")
        val usage = LlamaServerUsageLease(context, "card:$cardId", this)
        try {
            managedServers.prepare(cardId).modelRow(
                com.example.llamadroid.service.vision.VisionDescriptionService.isConfigured(context)
            )
        } finally { usage.close() }
    }

    suspend fun stream(request: JSONObject, emit: suspend (JSONObject) -> Unit) {
        val job = requireNotNull(currentCoroutineContext()[Job])
        activeRequests.add(job)
        val activity = beginGenerationActivity(request)
        val trace = ModelRequestTrace(SystemClock.elapsedRealtime())
        val activityEmit: suspend (JSONObject) -> Unit = { chunk ->
            updateGenerationActivityFromChunk(activity.requestId, chunk)
            trace.noteChunk(chunk)
            emit(chunk)
        }
        try {
        try {
        val id = request.getString("model")
        when {
            id.startsWith("litert:") -> inference.withLock { streamLiteRt(request, id.removePrefix("litert:").toLong(), activityEmit) }
            id.startsWith("llama:") -> coroutineScope {
                val cardId = id.removePrefix("llama:").toLongOrNull()?.takeIf { it > 0 }
                    ?: error("MANAGED_MODEL_NOT_FOUND")
                trace.cardId = cardId
                if (HarnessModelServerStability.rule.isUnstable(cardId)) {
                    throw ManagedLlamaServerException(
                        HarnessProviderErrorCodes.MODEL_SERVER_UNSTABLE,
                        context.getString(R.string.harness_model_failure_unstable_message),
                    )
                }
                val usage = LlamaServerUsageLease(context, "card:$cardId", this)
                try {
                val server = managedServers.prepare(cardId)
                trace.baseUrl = server.baseUrl
                trace.sessionId = server.card.sessionId
                trace.contextTokens = server.contextTokens
                LlamaServerSessionOwnerStore(context).get(server.card.sessionId)?.let {
                    trace.ownerPid = it.pid
                    trace.ownerTicks = it.processStartTimeTicks
                }
                streamLlamaServer(
                    rawRequest = request,
                    baseUrl = server.baseUrl ?: error("MANAGED_MODEL_URL_INVALID"),
                    model = server.profile?.modelPath?.substringAfterLast('/') ?: "default",
                    emit = activityEmit,
                    endpointGeneration = "managed:${server.card.id}:${server.profile?.hashCode()}",
                    activityKey = activity.requestId,
                    managedCard = true,
                    capabilityWireId = id,
                    cardId = cardId,
                    visionCapable = server.hasCardVision(),
                )
                HarnessModelServerStability.rule.recordSuccess(cardId)
                } finally { usage.close() }
            }
            id.startsWith("llama-swap:") -> {
                streamLlamaServer(
                    rawRequest = request,
                    baseUrl = settings.agentLlamaSwapUrl.value,
                    model = id.removePrefix("llama-swap:"),
                    emit = activityEmit,
                    endpointGeneration = "swap:${settings.agentLlamaSwapUrl.value}",
                    activityKey = activity.requestId,
                )
            }
            id.startsWith("ollama:") -> {
                val selected = id.removePrefix("ollama:")
                val serverId = selected.substringBefore(':')
                val base = if (serverId == "default") settings.ollamaUrl.value else
                    requireNotNull(database.ollamaServerDao().getServerById(serverId.toLong())) { "MANAGED_MODEL_NOT_FOUND" }.url
                proxy(request, base.trimEnd('/') + "/v1/chat/completions", selected.substringAfter(':'), activityEmit)
            }
            else -> error("MODEL_NOT_FOUND")
        }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            recordModelFailure(error, request.optString("model"), activity.requestId, trace)
            throw error
        }
        } finally {
            mutableGenerationActivity.update { current -> current - activity.requestId }
            activeRequests.remove(job)
        }
    }

    /** Per-request facts gathered for the failure record; metadata only. */
    private class ModelRequestTrace(val startedElapsedMs: Long) {
        @Volatile var cardId: Long? = null
        @Volatile var baseUrl: String? = null
        @Volatile var sessionId: String? = null
        @Volatile var contextTokens: Int? = null
        @Volatile var ownerPid: Int? = null
        @Volatile var ownerTicks: Long? = null
        private val generated = java.util.concurrent.atomic.AtomicInteger(0)
        val generatedCount: Int get() = generated.get()

        fun noteChunk(chunk: JSONObject) {
            val choices = chunk.optJSONArray("choices") ?: return
            for (index in 0 until choices.length()) {
                val delta = choices.optJSONObject(index)?.optJSONObject("delta") ?: continue
                val hasText = listOf("content", "reasoning_content", "reasoning", "thinking")
                    .any { delta.optString(it).isNotEmpty() }
                if (hasText || (delta.optJSONArray("tool_calls")?.length() ?: 0) > 0) generated.incrementAndGet()
            }
        }
    }

    /**
     * Captures a metadata-only record of a failed request where the exception happens: code,
     * exception class, bounded server body, whether the managed server survived, token counts,
     * elapsed time and free RAM. Never throws.
     */
    private suspend fun recordModelFailure(
        error: Throwable,
        wireModel: String,
        requestId: String,
        trace: ModelRequestTrace,
    ) {
        runCatching {
            val code = harnessProviderModelErrorCode(error)
            val progress = mutableGenerationActivity.value[requestId]
            var alive: Boolean? = null
            var healthy: Boolean? = null
            var restarted = false
            var status: String? = null
            val sessionId = trace.sessionId
            val baseUrl = trace.baseUrl
            if (sessionId != null && baseUrl != null) withContext(Dispatchers.IO) {
                val owner = LlamaServerSessionOwnerStore(context).get(sessionId)
                alive = owner != null && NativeProcessCleanup.recordedLlamaOwnerIsAliveSync(
                    owner.pid, owner.processStartTimeTicks, owner.port)
                val snapshot = LlamaServerSessionStateStore(context).readAll().firstOrNull { it.sessionId == sessionId }
                status = snapshot?.status?.name
                healthy = ManagedLlamaServerHttp.healthy(baseUrl)
                val before = trace.ownerPid
                restarted = (owner != null && before != null &&
                    (owner.pid != before || owner.processStartTimeTicks != trace.ownerTicks)) ||
                    snapshot?.status == LlamaServerSessionStatus.ERROR ||
                    snapshot?.status == LlamaServerSessionStatus.STOPPED
            }
            val memory = android.app.ActivityManager.MemoryInfo()
            (context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)?.getMemoryInfo(memory)
            val record = HarnessModelFailure(
                timestampMs = System.currentTimeMillis(),
                code = code,
                exceptionClass = error.javaClass.simpleName,
                body = HarnessProviderErrorCodes.bodySnippet(error),
                model = wireModel,
                cardId = trace.cardId,
                serverAlive = alive,
                serverHealthy = healthy,
                serverRestarted = restarted,
                serverStatus = status,
                promptTokens = progress?.total,
                promptTokensProcessed = progress?.processed,
                generatedTokens = trace.generatedCount,
                elapsedMs = SystemClock.elapsedRealtime() - trace.startedElapsedMs,
                freeRamBytes = memory.availMem.takeIf { it > 0 },
                lowMemory = memory.lowMemory,
                contextTokens = trace.contextTokens,
            )
            val cardId = trace.cardId
            if (cardId != null && baseUrl != null && (alive == false || restarted) &&
                code != HarnessProviderErrorCodes.CONTEXT_WINDOW_EXCEEDED
            ) HarnessModelServerStability.rule.recordDeath(cardId)
            HarnessModelFailureLog.get(context, runtimeId).record(record)
        }
    }

    private fun beginGenerationActivity(request: JSONObject): HarnessGenerationActivity {
        val requestId = request.optString("requestId").trim().takeIf { SAFE_REQUEST_ID.matches(it) }
            ?: "native-${UUID.randomUUID()}"
        val sessionId = request.optString("sessionId").trim().takeIf { it.isNotEmpty() }
        val attemptId = request.optString("attemptId").trim().takeIf { it.isNotEmpty() }
            ?: "attempt-${UUID.randomUUID()}"
        val startedAtMs = System.currentTimeMillis()
        val startedAtElapsedMs = SystemClock.elapsedRealtime()
        // The bridge normally supplies these fields. Filling them for direct
        // native callers keeps activity and stream metadata correlated too.
        request.put("requestId", requestId)
        request.put("attemptId", attemptId)
        val activity = HarnessGenerationActivity(
            requestId = requestId,
            sessionId = sessionId,
            attemptId = attemptId,
            model = request.optString("model"),
            phase = "waiting",
            startedAtMs = startedAtMs,
            startedAtElapsedMs = startedAtElapsedMs,
            updatedAtMs = startedAtMs,
        )
        mutableGenerationActivity.update { current -> current + (requestId to activity) }
        return activity
    }

    private fun updateGenerationActivity(
        requestId: String,
        progress: LlamaPromptProcessingProgress,
    ) {
        mutableGenerationActivity.update { current ->
            val previous = current[requestId] ?: return@update current
            current + (requestId to previous.copy(
                phase = if (previous.phase == "generating") "generating" else "prefill",
                known = progress.total > 0,
                total = progress.total.takeIf { it > 0 },
                cached = progress.cached.takeIf { it >= 0 },
                processed = progress.processed.takeIf { it >= 0 },
                timeMs = progress.timeMs.takeIf { it >= 0L },
                updatedAtMs = System.currentTimeMillis(),
            ))
        }
    }

    private fun updateGenerationActivityPhase(requestId: String, phase: String) {
        mutableGenerationActivity.update { current ->
            val previous = current[requestId] ?: return@update current
            current + (requestId to previous.copy(
                phase = phase,
                known = false,
                total = null,
                cached = null,
                processed = null,
                timeMs = null,
                updatedAtMs = System.currentTimeMillis(),
            ))
        }
    }

    /**
     * Promote waiting/prefill to generating only when a real model delta is
     * emitted. Role-only, finish, usage, and prompt-progress frames must not
     * make the UI claim that output has started.
     */
    private fun updateGenerationActivityFromChunk(requestId: String, chunk: JSONObject) {
        val choices = chunk.optJSONArray("choices") ?: return
        val hasGenerationDelta = (0 until choices.length()).any { index ->
            val delta = choices.optJSONObject(index)?.optJSONObject("delta") ?: return@any false
            val hasText = listOf("content", "reasoning_content", "reasoning", "thinking").any { key ->
                delta.optString(key).isNotEmpty()
            }
            hasText || (delta.optJSONArray("tool_calls")?.length() ?: 0) > 0
        }
        if (!hasGenerationDelta) return
        mutableGenerationActivity.update { current ->
            val previous = current[requestId] ?: return@update current
            if (previous.phase == "generating") current
            else current + (requestId to previous.copy(
                phase = "generating",
                updatedAtMs = System.currentTimeMillis(),
            ))
        }
    }

    fun cancelOwnedRequests() {
        client.dispatcher.cancelAll()
        activeRequests.toList().forEach { it.cancel() }
    }

    /**
     * Ownership receipts must be durable before an engine is used or released.
     * KTX `edit` discards the Boolean returned by `commit`, so retain the
     * checked synchronous write with this narrow suppression.
     */
    @SuppressLint("UseKtx")
    private fun persistOwners(owners: Set<String>) {
        check(ownership.edit().putStringSet("owners", owners).commit()) { "INFERENCE_RECEIPT_WRITE_FAILED" }
    }

    private suspend fun streamLiteRt(request: JSONObject, modelId: Long, emitFrame: suspend (JSONObject) -> Unit) {
        // The heartbeat runs beside the worker stream; serialize frames so they never interleave.
        val emitLock = Mutex()
        val lastFrameAt = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
        val emit: suspend (JSONObject) -> Unit = { frame ->
            emitLock.withLock { emitFrame(frame) }
            lastFrameAt.set(System.currentTimeMillis())
        }
        var heartbeat: Job? = null
        val settings = this.settings
        val model = requireNotNull(database.liteRtModelDao().getById(modelId)) { "MODEL_NOT_FOUND" }
        // A model that cannot see images gets cached helper descriptions instead of an error.
        val messages = (if (model.supportsVision) request.getJSONArray("messages")
            else rewriteImages(request.getJSONArray("messages"), request.optString("model"), false, null)
                ?: request.getJSONArray("messages")).objects()
        val media = HarnessLiteRtMedia(context, model, client)
        try {
        media.prepare(messages)
        val system = messages.filter { it.optString("role") in setOf("system", "developer") }.joinToString("\n\n") { content(it) }
        val conversation = messages.filter { it.optString("role") !in setOf("system", "developer") }
        val lastUser = conversation.lastOrNull()?.takeIf { it.optString("role") == "user" }
        val initial = if (lastUser == null) conversation else conversation.dropLast(1)
        val definitions = request.optJSONArray("tools")?.objects().orEmpty().mapNotNull { item ->
            val function = item.optJSONObject("function") ?: return@mapNotNull null
            val schema = function.optJSONObject("parameters") ?: JSONObject()
            val properties = schema.optJSONObject("properties") ?: JSONObject()
            val rawParameterSchema = schema.toString()
            val compactParameterSchema = compactLiteRtToolParameterSchemaJson(rawParameterSchema) ?: rawParameterSchema
            LiteRtToolDefinition(function.getString("name"), function.optString("description"),
                properties.keys().asSequence().mapNotNull { key ->
                    properties.optJSONObject(key)?.let { key to it.optString("description", key) }
                }.toMap(),
                schema.optJSONArray("required")?.let { array -> (0 until array.length()).map { array.getString(it) } }.orEmpty(),
                parameterSchemaJson = compactParameterSchema)
        }
        val toolNames = messages.flatMap { it.optJSONArray("tool_calls")?.objects().orEmpty() }
            .associate { it.optString("id") to it.getJSONObject("function").getString("name") }
        val history = initial.map { message ->
            LiteRtConversationMessage(
                role = message.getString("role"), content = content(message),
                imagePath = media.image(message), audioPath = media.audio(message),
                toolName = message.optString("name").takeIf { it.isNotEmpty() } ?: toolNames[message.optString("tool_call_id")],
                toolCalls = message.optJSONArray("tool_calls")?.objects().orEmpty().map { call ->
                    val function = call.getJSONObject("function")
                    val args = JSONObject(function.optString("arguments", "{}"))
                    LiteRtToolCallSpec(function.getString("name"), args.keys().asSequence().associateWith { args.get(it) })
                }
            )
        }
        val wireId = "litert:" + modelId
        val modelOverride = modelCapabilities.get(wireId)
        val modelContextOverride = modelOverride?.contextTokens
            ?.takeIf { it in 1L..Int.MAX_VALUE.toLong() }
            ?.toInt()
        val requestedContextTokens = resolveHarnessLiteRtContextTokens(
            model = model,
            perModelOverride = modelContextOverride,
            globalOverride = settings.agentLiteRtContextTokens.value,
        )
        val outputTokens = resolveHarnessLiteRtOutputTokens(
            model = model,
            requestedOutputTokens = request.optInt("max_completion_tokens", request.optInt("max_tokens", 0)),
            perModelMaximum = modelOverride?.maxOutputTokens,
            globalMaximum = settings.agentLiteRtMaxOutputTokens.value,
            contextTokens = requestedContextTokens,
        )
        val backendResolution = resolveLiteRtBackend(
            model = model,
            requestedBackend = settings.agentLiteRtBackend.value,
            requestedContextTokens = requestedContextTokens,
            requestedOutputTokens = outputTokens,
        )
        val effectiveContextTokens = backendResolution.contextTokens
        val effectiveOutputTokens = backendResolution.outputTokens
        val params = mapOf(
            "temperature" to request.optDouble("temperature", 0.7),
            "enable_thinking" to (modelOverride?.thinkingEnabled ?: settings.agentLiteRtThinkingEnabled.value),
            LITERT_PARAM_MTP_ENABLED to (modelOverride?.mtpEnabled ?: settings.agentLiteRtMtpEnabled.value),
            LITERT_PARAM_ENGINE_OWNER to owner,
            LITERT_PARAM_MAX_OUTPUT_TOKENS to effectiveOutputTokens
        )
        val configuredWorkerRequest = LiteRtLmChatRequest(
            model = model,
            chat = LlamaChatEntity(id = HARNESS_CHAT_OWNER, title = "DeepSeek Harness", systemPrompt = system,
                contextSize = effectiveContextTokens),
            history = emptyList(), backendMode = backendResolution.effectiveBackend, params = params,
            conversationOverride = LiteRtConversationOverride(system, history, lastUser?.let(::content) ?: "Continue using the tool results.",
                userImagePath = lastUser?.let(media::image), userAudioPath = lastUser?.let(media::audio), tools = definitions)
        )
        // Keep request-specific max_completion_tokens out of the degraded-mode
        // identity. Probes may use a small cap while the next real turn uses a
        // larger one under the same saved/model configuration.
        val stableOutputTokens = modelOverride?.maxOutputTokens
            ?.takeIf { it in 1L..Int.MAX_VALUE.toLong() }
            ?.toInt()
            ?: settings.agentLiteRtMaxOutputTokens.value.takeIf { it > 0 }
        val configuredProfile = harnessLiteRtRequestConfiguration(
            configuredWorkerRequest,
            stableOutputTokens = stableOutputTokens,
        )
        val workerRequest = degradedLiteRtModels.requestFor(
            modelId = modelId,
            configuredRequest = configuredWorkerRequest,
            stableOutputTokens = stableOutputTokens,
        )
        // Reject an impossible prompt before sending a start message to the
        // worker. This retains the complete tool list and keeps the provider
        // error distinguishable from a native process death.
        preflightLiteRtHarnessRequest(workerRequest)
        val completionId = "chatcmpl-${UUID.randomUUID()}"
        // CPU/GPU caches live in the same canonical worker. Persist only their owner token
        // so app-process recreation can clean them without saving prompts or model inputs.
        synchronized(ownershipLock) {
            val owners = ownership.getStringSet("owners", emptySet()).orEmpty().toMutableSet()
            owners.add(params.getValue(LITERT_PARAM_ENGINE_OWNER).toString())
            persistOwners(owners)
        }
        val modelName = request.getString("model")
        suspend fun delta(value: JSONObject, finish: String? = null) = emit(JSONObject()
            .put("id", completionId).put("object", "chat.completion.chunk").put("created", System.currentTimeMillis() / 1000)
            .put("model", modelName).put("choices", JSONArray().put(JSONObject().put("index", 0)
                .put("delta", value).put("finish_reason", finish ?: JSONObject.NULL))))
        delta(JSONObject().put("role", "assistant"))
        val worker = LiteRtLmWorkerClient(context)
        var hasVisibleOutput = false
        // Long prefills and buffered tool calls emit nothing for minutes; keep the provider
        // stream alive for the whole request whenever no frame went out for a heartbeat interval.
        val liteRtRequestId = request.optString("requestId").trim().takeIf { it.isNotEmpty() } ?: completionId
        heartbeat = CoroutineScope(currentCoroutineContext() + Job()).launch {
            while (true) {
                val wait = harnessHeartbeatDelayMs(System.currentTimeMillis(), lastFrameAt.get())
                if (wait > 0) { delay(wait); continue }
                emit(harnessWaitingHeartbeatChunk(
                    completionId, modelName, liteRtRequestId,
                    request.optString("sessionId").trim().takeIf { it.isNotEmpty() },
                    request.optString("attemptId").trim().takeIf { it.isNotEmpty() } ?: completionId,
                ))
            }
        }
        val stats = runLiteRtWorkerWithOneBoundedRecovery(
            request = workerRequest,
            hasVisibleOutput = { hasVisibleOutput },
            onRetry = {
                updateGenerationActivityPhase(request.optString("requestId"), "retrying")
            },
            onWorkerCrash = {
                // Keep only metadata needed to identify the model/configuration;
                // prompts, tool arguments, and worker output never enter this map.
                degradedLiteRtModels.recordWorkerCrash(modelId, configuredProfile)
            },
            execute = { attempt ->
                preflightLiteRtHarnessRequest(attempt)
                val onChunk: suspend (String) -> Unit = { chunk ->
                    if (chunk.isNotEmpty()) {
                        hasVisibleOutput = true
                        delta(JSONObject().put("content", chunk))
                    }
                }
                val onThinking: suspend (String) -> Unit = { chunk ->
                    if (chunk.isNotEmpty()) {
                        hasVisibleOutput = true
                        delta(JSONObject().put("reasoning_content", chunk))
                    }
                }
                if (attempt.backendMode == LITERT_BACKEND_GPU) {
                    worker.streamGpuChat(attempt, {}, onChunk, onThinking)
                } else worker.streamCpuChat(attempt, {}, onChunk, onThinking)
            },
        )
        stats.toolCalls.forEachIndexed { index, call ->
            delta(JSONObject().put("tool_calls", JSONArray().put(JSONObject().put("index", index)
                .put("id", call.id ?: "call-${UUID.randomUUID()}").put("type", "function")
                .put("function", JSONObject().put("name", call.name).put("arguments", HarnessLocalToolArguments.normalize(JSONObject(call.arguments).toString()))))))
        }
        delta(JSONObject(), if (stats.toolCalls.isEmpty()) "stop" else "tool_calls")
        emit(JSONObject().put("id", completionId).put("object", "chat.completion.chunk").put("model", modelName)
            .put("choices", JSONArray()).put("usage", JSONObject().put("prompt_tokens", stats.promptTokens)
                .put("completion_tokens", stats.completionTokens).put("total_tokens", stats.promptTokens + stats.completionTokens)))
        } finally { heartbeat?.cancel(); media.close() }
    }

    /**
     * Routes llama.cpp/llama-swap through the existing slot-aware service.
     * That service owns the bounded control probes, prompt-progress parser,
     * single confirmed-ended recovery, and per-request slot cancellation.
     */
    private suspend fun streamLlamaServer(
        rawRequest: JSONObject,
        baseUrl: String,
        model: String,
        emit: suspend (JSONObject) -> Unit,
        endpointGeneration: String,
        activityKey: String,
        /** True for app-managed llama cards; only those can keep a disk KV cache. */
        managedCard: Boolean = false,
        /** Wire id used to look up the saved max-output override for this model. */
        capabilityWireId: String? = null,
        /** Managed card id; keys the harness DeepSeek base cache. */
        cardId: Long? = null,
        /** True when the server can read images (mmproj); other servers get image descriptions as text. */
        visionCapable: Boolean = false,
    ) = coroutineScope {
        // Moves the per-start port and per-project cwd lines out of the system message so the
        // system prompt + tools (and the KV base keyed on them) are identical across sessions.
        val request = HarnessPromptNormalizer.normalizeRequest(rawRequest)
        val completionId = "chatcmpl-${UUID.randomUUID()}"
        val modelName = request.optString("model").ifBlank { model }
        // Keep the correlation tuple on every metadata-only progress frame so
        // native presentation can reject stale frames without retaining input.
        val sessionId = request.optString("sessionId").trim().takeIf { it.isNotEmpty() }
        val requestId = request.optString("requestId").trim().takeIf { it.isNotEmpty() } ?: completionId
        val attemptId = request.optString("attemptId").trim().takeIf { it.isNotEmpty() } ?: completionId
        // Bound the response queue while preserving every frame. The service's
        // suspending callbacks wait for the native bridge to consume frames,
        // so fast servers cannot grow an unbounded response or drop deltas.
        val channel = Channel<JSONObject>(capacity = 64)
        val llamaServer = LlamaServerChatService()
        channel.send(openAiChunk(completionId, modelName, JSONObject().put("role", "assistant")))
        // Slow phones can spend minutes in the KV lease swap or prefill without a
        // progress frame, and tool calls are buffered until the reply ends; the plugin treats
        // "waiting" frames as heartbeats at any point, so they run until the worker finishes.
        val lastFrameAt = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
        val heartbeat = launch {
            while (true) {
                val wait = harnessHeartbeatDelayMs(System.currentTimeMillis(), lastFrameAt.get())
                if (wait > 0) { delay(wait); continue }
                // trySend: never block or fail when the response channel is full or closed.
                channel.trySend(harnessWaitingHeartbeatChunk(completionId, modelName, requestId, sessionId, attemptId))
                lastFrameAt.set(System.currentTimeMillis())
            }
        }
        val imageDir = File(context.cacheDir, "harness_inference/${UUID.randomUUID()}")
        val worker = async(Dispatchers.IO) {
            try {
                val chatMessages = rewriteImages(
                    request.optJSONArray("messages"), request.optString("model"), visionCapable,
                    store = { bytes, mime ->
                        runCatching {
                            imageDir.mkdirs()
                            File(imageDir, "${UUID.randomUUID()}.${mime.substringAfter('/').substringBefore('+').ifBlank { "jpg" }}")
                                .apply { writeBytes(bytes) }.absolutePath
                        }.getOrNull()
                    },
                    cardId = cardId,
                )
                val owner = LlamaSlotOwnerKey(
                    endpointGeneration = "$endpointGeneration|$baseUrl",
                    modelConfiguration = model,
                    conversationId = sessionId ?: "unsaved",
                    agentSessionId = attemptId,
                    // Share one slot pool with chat and subagent requests on the same server.
                    physicalEndpoint = normalizePhysicalEndpoint(baseUrl)
                )
                val requestedToolChoice = parseHarnessToolChoice(request)
                val tools = llamaTools(request).takeUnless { requestedToolChoice == "none" }.orEmpty()
                // A configured max output also caps the request (stops 8k summary requests from
                // overrunning small models); without a request budget the cap is the budget.
                val outputCap = capabilityWireId?.let { modelCapabilities.get(it)?.maxOutputTokens }
                    ?.takeIf { it in 1L..Int.MAX_VALUE.toLong() }?.toInt()
                val requestedMaxTokens = request.optInt("max_completion_tokens", request.optInt("max_tokens", 0))
                    .takeIf { it > 0 }
                val effectiveMaxTokens = when {
                    outputCap == null -> requestedMaxTokens
                    requestedMaxTokens == null -> outputCap
                    else -> minOf(requestedMaxTokens, outputCap)
                }
                suspend fun runChat(kvSlotId: Int?, kvSlotOwner: LlamaSlotOwnerKey?) = llamaServer.chatWithToolsStreaming(
                    baseUrl = baseUrl,
                    messages = llamaMessages(chatMessages),
                    tools = tools,
                    modelLabel = model,
                    thinkingEnabled = request.optBoolean("enable_thinking", true),
                    maxTokens = effectiveMaxTokens,
                    samplingParams = LlamaServerSamplingParams(
                        temperature = request.optDouble("temperature", Double.NaN).toFloatOrNull(),
                        topP = request.optDouble("top_p", Double.NaN).toFloatOrNull(),
                        topK = request.optInt("top_k", 0).takeIf { it > 0 },
                        minP = request.optDouble("min_p", Double.NaN).toFloatOrNull(),
                        seed = request.optInt("seed", Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE }
                    ),
                    requestOptions = LlamaServerRequestOptions(
                        cachePrompt = request.optBoolean("cache_prompt", true),
                        slotId = kvSlotId,
                        returnPromptProgress = true,
                        requireToolCall = requestedToolChoice == "required",
                        toolChoice = requestedToolChoice?.takeUnless { it == "none" },
                        thinkingBudgetTokens = request.optInt("thinking_budget", 0).takeIf { it > 0 },
                        allowRecoveryAfterConfirmedEnd = false,
                        streamReadTimeoutMs = 0
                    ),
                    slotOwner = kvSlotOwner,
                    slotAffinityMode = LlamaSlotAffinityMode.fromValue(settings.agentLlamaSlotAffinityMode.value),
                    onPromptProgressSuspending = { progress ->
                        updateGenerationActivity(activityKey, progress)
                        channel.send(
                            openAiActivityChunk(
                                completionId,
                                modelName,
                                progress,
                                requestId = requestId,
                                sessionId = sessionId,
                                attemptId = attemptId,
                            )
                        )
                    },
                    onChunkSuspending = { content, thinking ->
                        if (!content.isNullOrEmpty()) {
                            channel.send(openAiChunk(completionId, modelName, JSONObject().put("content", content)))
                        }
                        if (!thinking.isNullOrEmpty()) {
                            channel.send(openAiChunk(completionId, modelName, JSONObject().put("reasoning_content", thinking)))
                        }
                    }
                )
                val kvEnabled = managedCard && sessionId != null &&
                    HarnessKvCacheSettings.get(context).enabled.value
                val result = if (kvEnabled && sessionId != null) {
                    // The lease takes the slot lock once per request, so the service must not
                    // take it again (slotOwner = null).
                    NativeChatKvCacheCoordinator(context).withSlot(
                        baseUrl = baseUrl,
                        server = null,
                        spec = KvSlotOwnerSpec(
                            key = KvCacheKey.Harness(runtimeId, sessionId),
                            persist = true,
                            conversationId = "harness:$runtimeId:$sessionId"
                        )
                    ) { lease ->
                        // A matching base restores the processed system prompt + tools for every new
                        // thread or retry, so they skip re-reading the ~10k-token harness prefix.
                        val base = harnessBaseHint(request, baseUrl, cardId, model)
                        lease.request(base) { slotId -> runChat(slotId, if (slotId == null) owner else null) }
                    }
                } else if (managedCard && baseUrl.isNotBlank()) {
                    // KV cache off: still go through the coordinator with a pin-only lease so it saves any
                    // chat holder of the slot before this request borrows it (the slot manager alone
                    // may share a chat's slot without saving it).
                    NativeChatKvCacheCoordinator(context).withSlot(
                        baseUrl = baseUrl,
                        server = null,
                        spec = KvSlotOwnerSpec(
                            key = KvCacheKey.Harness(runtimeId, sessionId ?: requestId),
                            persist = false,
                            conversationId = "harness:$runtimeId:${sessionId ?: requestId}"
                        )
                    ) { lease ->
                        lease.request(null) { slotId -> runChat(slotId, if (slotId == null) owner else null) }
                    }
                } else {
                    runChat(null, owner)
                }
                val response = result.getOrThrow()
                val toolCalls = response.toolCalls ?: response.message.toolCalls.orEmpty()
                toolCalls.forEachIndexed { index, call ->
                    channel.send(
                        openAiChunk(
                            completionId,
                            modelName,
                            JSONObject().put(
                                "tool_calls",
                                JSONArray().put(
                                    JSONObject().put("index", index)
                                        .put("id", call.id ?: "call-${UUID.randomUUID()}")
                                        .put("type", "function")
                                        .put("function", JSONObject().put("name", call.name)
                                            .put("arguments", HarnessLocalToolArguments.normalize(com.example.llamadroid.service.ToolArgumentsJson.canonical(call.rawArgumentsJson, call.arguments))))
                                )
                            )
                        )
                    )
                }
                val finish = response.finishReason ?: if (toolCalls.isEmpty()) "stop" else "tool_calls"
                channel.send(openAiChunk(completionId, modelName, JSONObject(), finish))
                response.usage?.let { usage ->
                    channel.send(
                        JSONObject().put("id", completionId).put("object", "chat.completion.chunk")
                            .put("created", System.currentTimeMillis() / 1000).put("model", modelName)
                            .put("choices", JSONArray()).put("usage", JSONObject().apply {
                                usage.promptTokens?.let { put("prompt_tokens", it) }
                                usage.completionTokens?.let { put("completion_tokens", it) }
                                usage.totalTokens?.let { put("total_tokens", it) }
                                usage.cachedPromptTokens?.let {
                                    put("prompt_tokens_details", JSONObject().put("cached_tokens", it))
                                }
                            })
                    )
                }
            } finally {
                // The directory was created for this request only (see imageDir above).
                imageDir.deleteRecursively()
                heartbeat.cancel()
                channel.close()
            }
        }
        try {
            for (chunk in channel) {
                emit(chunk)
                lastFrameAt.set(System.currentTimeMillis())
            }
            worker.await()
        } finally {
            heartbeat.cancel()
            if (!worker.isCompleted) {
                worker.cancel()
                llamaServer.stopGeneration()
            }
        }
    }

    /**
     * Base-cache hint for the request's leading system message(s) + tools JSON. Also records the
     * prefix metadata (hash, card, model, size estimate; never the text) for the "Prepare
     * caches" UI. Null when the request has no system prefix or the card is unknown.
     */
    private fun harnessBaseHint(request: JSONObject, baseUrl: String, cardId: Long?, model: String): com.example.llamadroid.service.KvBaseHint? {
        if (cardId == null) return null
        val messages = request.optJSONArray("messages")
        val tools = request.optJSONArray("tools")
        val thinking = request.optBoolean("enable_thinking", true)
        val hash = HarnessBaseCacheRegistry.prefixHash(messages, tools, thinking) ?: return null
        runCatching {
            HarnessBaseCacheRegistry.record(
                context,
                HarnessBaseInfo(
                    prefixHash = hash, cardId = cardId, model = model,
                    tokenEstimate = HarnessBaseCacheRegistry.prefixLength(messages, tools) / 4,
                    capturedAt = System.currentTimeMillis(),
                ),
                runtimeId,
            )
            HarnessBaseCacheRegistry.savePrefix(context, runtimeId, cardId, model, messages, tools, thinking)
        }
        // Prefix-only builder: normalized system message(s) + tools + a minimal user turn, never the session's own messages.
        val systemTexts = HarnessBaseCacheRegistry.leadingSystemTextList(messages)
        val builder = HarnessBaseCacheRegistry.prefixSender(
            baseUrl, model, systemTexts, HarnessBaseCacheRegistry.agentTools(tools), thinking
        )
        return HarnessBaseCacheRegistry.hint(cardId, model, hash, builder)
    }

    private fun llamaMessages(messages: JSONArray?): List<OllamaService.ChatMessage> =
        messages?.objects().orEmpty().map { message ->
            val calls = message.optJSONArray("tool_calls")?.objects().orEmpty().mapNotNull { call ->
                val function = call.optJSONObject("function") ?: return@mapNotNull null
                val name = function.optString("name").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val raw = function.optString("arguments", "{}")
                val arguments = runCatching { JSONObject(raw).keys().asSequence().associateWith { key ->
                    JSONObject(raw).opt(key)?.toString().orEmpty()
                } }.getOrDefault(emptyMap())
                OllamaService.ToolCall(name, arguments, call.optString("id").takeIf { it.isNotEmpty() }, raw)
            }
            OllamaService.ChatMessage(
                role = message.optString("role", "user"),
                content = content(message),
                toolCalls = calls.takeIf { it.isNotEmpty() },
                toolCallId = message.optString("tool_call_id").takeIf { it.isNotEmpty() },
                toolName = message.optString("name").takeIf { it.isNotEmpty() },
                imagePath = message.optString(HarnessImageParts.KEY_IMAGE_PATH).takeIf { it.isNotEmpty() },
                imagePaths = message.optJSONArray(HarnessImageParts.KEY_IMAGE_PATHS)?.let { array ->
                    (0 until array.length()).map { array.optString(it) }.filter { it.isNotEmpty() }
                }.orEmpty()
            )
        }

    /**
     * Applies [HarnessImageParts] to a request's messages and records a metadata-only diagnostics line
     * (reason only, never image content) when some image could only get a "could not be described" note.
     */
    private suspend fun rewriteImages(
        messages: JSONArray?,
        wireModel: String,
        visionCapable: Boolean,
        store: ((ByteArray, String) -> String?)?,
        cardId: Long? = null,
    ): JSONArray? {
        if (messages == null) return null
        val result = HarnessImageParts.rewrite(messages, visionCapable, HarnessImageParts.describer(context), store)
        result.unavailableReasons.distinct().forEach { reason ->
            runCatching {
                HarnessModelFailureLog.get(context, runtimeId).record(
                    HarnessModelFailure(
                        timestampMs = System.currentTimeMillis(),
                        code = "IMAGE_DESCRIPTION_UNAVAILABLE",
                        exceptionClass = "VisionImageDescription",
                        body = reason,
                        model = wireModel,
                        cardId = cardId,
                    )
                )
            }
        }
        return result.messages
    }

    private fun llamaTools(request: JSONObject): List<AgentTool> =
        HarnessBaseCacheRegistry.agentTools(request.optJSONArray("tools"))

    /** Preserve the caller's OpenAI tool policy instead of forcing a tool turn. */
    private fun parseHarnessToolChoice(request: JSONObject): String? {
        val raw = request.opt("tool_choice")
        if (raw == null || raw == JSONObject.NULL) return null
        if (raw !is String) error("UNSUPPORTED_TOOL_CHOICE")
        return when (val choice = raw.trim().lowercase(Locale.ROOT)) {
            "auto", "required", "none" -> choice
            else -> error("UNSUPPORTED_TOOL_CHOICE")
        }
    }

    private fun openAiChunk(
        completionId: String,
        model: String,
        delta: JSONObject,
        finish: String? = null
    ): JSONObject = JSONObject().put("id", completionId).put("object", "chat.completion.chunk")
        .put("created", System.currentTimeMillis() / 1000).put("model", model)
        .put("choices", JSONArray().put(JSONObject().put("index", 0).put("delta", delta)
            .put("finish_reason", finish ?: JSONObject.NULL)))

    private fun openAiActivityChunk(
        completionId: String,
        model: String,
        progress: LlamaPromptProcessingProgress,
        requestId: String? = null,
        sessionId: String? = null,
        attemptId: String? = null,
    ): JSONObject = JSONObject().put("id", completionId).put("object", "chat.completion.chunk")
        .put("created", System.currentTimeMillis() / 1000).put("model", model)
        .put("choices", JSONArray()).put(
            "adt",
            harnessPromptProgressActivity(
                phase = "prefill",
                total = progress.total,
                cached = progress.cached,
                processed = progress.processed,
                timeMs = progress.timeMs,
                requestId = requestId,
                sessionId = sessionId,
                attemptId = attemptId,
            )
        )

    private fun Double.toFloatOrNull(): Float? = takeIf { isFinite() }?.toFloat()

    private suspend fun proxy(request: JSONObject, url: String, model: String, emit: suspend (JSONObject) -> Unit) = coroutineScope {
        val body = JSONObject(request.toString()).put("model", model).put("stream", true)
        val call = client.newCall(Request.Builder().url(url).post(body.toString().toRequestBody("application/json".toMediaType())).build())
        val cancellation = launch(start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { call.cancel() }
        }
        try {
            withContext(Dispatchers.IO) {
                call.execute().use { response ->
                    check(response.isSuccessful) { "PROVIDER_HTTP_${response.code}" }
                    val source = requireNotNull(response.body).source()
                    while (true) {
                        if (source.exhausted()) break
                        val line = source.readUtf8LineStrict(1024L * 1024L)
                        if (!line.startsWith("data:")) continue
                        val data = line.removePrefix("data:").trim()
                        if (data == "[DONE]") break
                        if (data.isNotBlank()) emit(JSONObject(data))
                    }
                }
            }
        } finally { cancellation.cancel(); call.cancel() }
    }

    private fun content(message: JSONObject): String = when (val value = message.opt("content")) {
        is String -> value
        is JSONArray -> value.objects().filter { it.optString("type") == "text" }.joinToString("\n") { it.optString("text") }
        else -> ""
    }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
    private companion object {
        const val HARNESS_CHAT_OWNER = -73501L
        val SAFE_REQUEST_ID = Regex("^[A-Za-z0-9_.:-]{1,128}$")
    }
}

/** Interval between metadata-only "waiting" frames while a model has produced no output yet. */
internal const val HARNESS_HEARTBEAT_INTERVAL_MS = 15_000L

/**
 * Milliseconds until the next keep-alive frame is due: 0 (or less) means send now. A frame is due
 * once nothing was sent for [interval]; clock steps backwards never delay more than one interval.
 */
internal fun harnessHeartbeatDelayMs(
    nowMs: Long,
    lastFrameMs: Long,
    interval: Long = HARNESS_HEARTBEAT_INTERVAL_MS,
): Long = (interval - (nowMs - lastFrameMs)).coerceIn(0L, interval)

/** Metadata-only keep-alive frame the provider plugin treats as an activity heartbeat. */
internal fun harnessWaitingHeartbeatChunk(
    completionId: String,
    model: String,
    requestId: String?,
    sessionId: String?,
    attemptId: String?,
): JSONObject = JSONObject().put("id", completionId).put("object", "chat.completion.chunk")
    .put("created", System.currentTimeMillis() / 1000).put("model", model)
    .put("choices", JSONArray()).put(
        "adt",
        JSONObject().put("type", "waiting").apply {
            requestId?.takeIf { it.isNotBlank() }?.let { put("requestId", it) }
            sessionId?.takeIf { it.isNotBlank() }?.let { put("sessionId", it) }
            attemptId?.takeIf { it.isNotBlank() }?.let { put("attemptId", it) }
        }
    )
