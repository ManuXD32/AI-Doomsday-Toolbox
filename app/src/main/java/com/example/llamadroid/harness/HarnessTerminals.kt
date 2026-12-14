package com.example.llamadroid.harness

import com.example.llamadroid.service.AgentWorkspaceBackendType
import com.example.llamadroid.harness.client.HarnessClient
import com.example.llamadroid.harness.client.HarnessRpcResult
import com.example.llamadroid.harness.client.HarnessStreamUplink
import com.example.llamadroid.service.WorkspaceTerminalUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * One repository for native and original-interface terminals in the shared Harness environment.
 *
 * DSH 0.2.2 transport: `terminal/attach` is one bidirectional stream (output/state/ack downlink, numbered
 * `write`/`resize` uplink, see [HarnessTerminalInput]) and a parallel `terminal/retain` stream keeps the
 * process from idle reclamation while the app holds it open. Public methods are unchanged from alpha2.
 */
class HarnessTerminals(
    private val scope: CoroutineScope,
    private val client: () -> HarnessClient?,
    private val diagnostics: HarnessDiagnostics,
    /** Reattach attempts after a dropped stream (0 disables auto-reattach). */
    private val maxReconnectAttempts: Int = HARNESS_TERMINAL_RECONNECT_ATTEMPTS,
    private val reconnectDelay: (attempt: Int) -> Long = ::harnessTerminalReconnectDelayMs,
    private val resolveBackend: suspend (String) -> AgentWorkspaceBackendType = { AgentWorkspaceBackendType.LOCAL_PROOT }
) {
    private data class Owner(
        val sessionId: String,
        val attachmentId: String,
        val screen: HarnessTerminalBuffer = HarnessTerminalBuffer(),
        val attached: CompletableDeferred<Unit> = CompletableDeferred(),
        var transport: HarnessTermuxTransportAdapter? = null,
        val retained: CompletableDeferred<Unit> = CompletableDeferred(),
        @Volatile var uplink: HarnessStreamUplink = HarnessStreamUplink(),
        @Volatile var input: HarnessTerminalInput = HarnessTerminalInput(uplink),
        /** True from the snapshot of the current attempt until the stream ends. */
        @Volatile var live: Boolean = false,
        /** The server reported the process is no longer running: do not reattach. */
        @Volatile var exited: Boolean = false,
        @Volatile var liveOnce: Boolean = false,
        @Volatile var transcriptDirty: Boolean = false,
        @Volatile var transcriptAt: Long = 0L,
    )
    private val owners = ConcurrentHashMap<String, Owner>()
    private val followers = ConcurrentHashMap<String, Job>()
    private val backends = ConcurrentHashMap<String, AgentWorkspaceBackendType>()
    private val origins = ConcurrentHashMap<String, String>()
    private val mutations = Mutex()
    private data class Reply(val sessionId: String, val id: String, val attachmentId: String, val data: String)
    private val replies = Channel<Reply>(64)
    private val mutableStates = MutableStateFlow<Map<String, List<WorkspaceTerminalUiState>>>(emptyMap())
    val states = mutableStates.asStateFlow()

    init { scope.launch {
        for (reply in replies) {
            val owner = owners[key(reply.sessionId, reply.id)] ?: continue
            if (owner.attachmentId != reply.attachmentId) continue
            try {
                if (!owner.attached.isCompleted || owner.attached.isCancelled) continue
                // Parser replies are protocol traffic, not keystrokes: they must not take agent control.
                owner.input.write(reply.data, typed = false)
            } catch (cancel: CancellationException) { throw cancel } catch (error: Exception) {
                diagnostics.event(reply.sessionId, "terminal_reply", "INTERRUPTED", errorCode = error.javaClass.simpleName)
            }
        }
    } }

    suspend fun refresh(sessionId: String) { refreshInfos(sessionId) }

    private suspend fun refreshInfos(sessionId: String): List<JsonObject> {
        backends[sessionId] = resolveBackend(sessionId)
        val result = rpc("list", buildJsonObject { put("sessionId", sessionId) }) as JsonArray
        val infos = result.take(32).map { it.jsonObject }
        val ids = infos.map { it.required("id") }.toSet()
        infos.forEach { origins[key(sessionId, it.required("id"))] = it["origin"]?.jsonPrimitive?.contentOrNull ?: "user" }
        mutableStates.update { current -> current + (sessionId to infos.map { info ->
            val old = current[sessionId]?.firstOrNull { it.sessionId == info.required("id") }
            // The periodic list never proves the attach stream is alive: only the stream marks it connected.
            info.toState(old, backends.getValue(sessionId), streamLive = old?.isConnected == true && info.required("state") == "running")
        }) }
        owners.filterValues { it.sessionId == sessionId }.keys.filter { it.substringAfter('\u0000') !in ids }.forEach { key ->
            followers.remove(key)?.cancel(); owners.remove(key); origins.remove(key)
        }
        return infos
    }

    /** True when the agent (not the user) created this terminal; viewing it must never take control. */
    fun isAgentOwned(sessionId: String, id: String): Boolean = origins[key(sessionId, id)] == "agent"

    /** Result of [openUserShell]: [created] is true when no user shell existed and a new one was made. */
    data class OpenedShell(val id: String, val created: Boolean)

    /**
     * Opens the project's user shell: the newest running user-created terminal, otherwise a new one
     * (DSH starts it in the project folder). Never selects an agent-created terminal. Does not attach;
     * the visible surface attaches with its own transport.
     */
    suspend fun openUserShell(sessionId: String): OpenedShell {
        pickUserTerminal(refreshInfos(sessionId))?.let { return OpenedShell(it, created = false) }
        return OpenedShell(create(sessionId, attach = false), created = true)
    }

    /** Types `cd` into an attached user shell (waits for the attach). The create request has no cwd field. */
    suspend fun changeDirectory(sessionId: String, id: String, path: String) {
        withTimeout(10_000) { while (owners[key(sessionId, id)] == null) delay(50) }
        send(sessionId, id, harnessShellCd(path), newline = true, typed = true)
    }

    suspend fun shells(sessionId: String): List<JsonObject> =
        (rpc("shells", buildJsonObject { put("agentId", sessionId) }) as JsonArray).take(32).map { it.jsonObject }

    suspend fun create(
        sessionId: String,
        shellPath: String? = null,
        id: String = UUID.randomUUID().toString(),
        attach: Boolean = true,
    ): String = mutations.withLock {
        require(id.isNotBlank() && id.length <= 128)
        rpc("create", buildJsonObject {
            put("agentId", sessionId)
            put("request", buildJsonObject { put("id", id); put("cols", 80); put("rows", 24); shellPath?.let { put("shellPath", it) } })
        })
        refresh(sessionId)
        if (attach) attach(sessionId, id)
        id
    }

    fun attach(
        sessionId: String,
        id: String,
        reconnect: Boolean = false,
        transport: HarnessTermuxTransportAdapter? = null,
    ) {
        val key = key(sessionId, id)
        if (!reconnect && followers[key]?.isActive == true) {
            val owner = owners[key]
            if (transport != null && owner?.transport !== transport) {
                // A recreated Compose surface cannot recover ANSI/alternate-screen state from
                // the flattened compatibility transcript. Re-follow once so DSH sends a snapshot.
                attach(sessionId, id, reconnect = true, transport = transport)
            } else {
                owner?.let { if (transport != null) it.transport = transport }
            }
            return
        }
        followers.remove(key)?.cancel()
        val attachmentId = UUID.randomUUID().toString()
        lateinit var owner: Owner
        owner = Owner(sessionId, attachmentId, HarnessTerminalBuffer { data ->
            // The native emulator owns parser responses when present. Keeping the legacy buffer
            // reply path active as well would write every cursor response to DSH twice.
            if (owner.transport == null) {
                check(replies.trySend(Reply(sessionId, id, attachmentId, data)).isSuccess) {
                    "TERMINAL_REPLY_BUFFER_EXHAUSTED"
                }
            }
        }, transport = transport)
        owners[key] = owner
        followers[key] = scope.launch {
            var attempt = 0
            try {
                while (owners[key] === owner) {
                    owner.live = false
                    try {
                        attachOnce(owner, sessionId, id)
                    } catch (cancel: CancellationException) { throw cancel } catch (failure: Exception) {
                        diagnostics.event(sessionId, "terminal_attach", "INTERRUPTED", errorCode = failure.javaClass.simpleName)
                    }
                    owner.live = false
                    owner.input.update(null, false)
                    if (owners[key] !== owner || owner.exited) break
                    if (owner.liveOnce) attempt = 0
                    if (attempt >= maxReconnectAttempts) break
                    // Visible "Reconnecting" state; input is rejected (not writable) until the next snapshot.
                    update(sessionId, id) { it.copy(isConnected = false, isConnecting = true) }
                    delay(reconnectDelay(attempt))
                    attempt++
                    owner.liveOnce = false
                    owner.uplink = HarnessStreamUplink()
                    owner.input = HarnessTerminalInput(owner.uplink)
                }
            } finally {
                owner.input.update(null, false)
                if (owners[key] === owner) {
                    owner.attached.completeExceptionally(IllegalStateException("TERMINAL_STREAM_ENDED"))
                    update(sessionId, id) { it.copy(isConnected = false, isConnecting = false) }
                }
            }
        }
    }

    private suspend fun attachOnce(owner: Owner, sessionId: String, id: String) {
        val connection = requireNotNull(client()) { "HARNESS_NOT_RUNNING" }
        coroutineScope {
            // The hold must be acknowledged before attaching (as the reference client does); a
            // missing acknowledgement only risks idle reclamation, so it never blocks the attach.
            val hold = launch { holdRetention(connection, sessionId, id, owner) }
            withTimeoutOrNull(RETAIN_ACK_TIMEOUT_MS) { owner.retained.await() }
            try {
                connection.duplexStream("terminal", "attach", attachArgs(sessionId, id), owner.uplink).collect { frame ->
                    val value = frame.jsonObject
                    // One emulator renders: the surface's. The legacy buffer only runs without a surface.
                    val legacy = owner.transport == null
                    when (value.required("type")) {
                        "snapshot" -> {
                            val info = value.getValue("info").jsonObject
                            val cols = info["cols"]?.jsonPrimitive?.intOrNull ?: 80
                            val rows = info["rows"]?.jsonPrimitive?.intOrNull ?: 24
                            if (legacy) owner.screen.snapshot(value.required("screen"), cols, rows)
                            owner.transport?.snapshot(value.required("screen"), cols, rows)
                            owner.input.update(inputWindow(value), value["writable"]?.jsonPrimitive?.booleanOrNull == true)
                            owner.live = true; owner.liveOnce = true
                            updateInfo(sessionId, id, info, live = true); owner.attached.complete(Unit)
                            if (legacy) flushTranscript(owner, sessionId, id, force = true)
                        }
                        "output" -> {
                            val data = value.required("data")
                            if (legacy) {
                                owner.screen.append(data)
                                owner.transcriptDirty = true
                                flushTranscript(owner, sessionId, id, force = false)
                            }
                            owner.transport?.append(data)
                        }
                        "state" -> {
                            val info = value.getValue("info").jsonObject
                            val columns = info["cols"]?.jsonPrimitive?.intOrNull ?: 80
                            val rows = info["rows"]?.jsonPrimitive?.intOrNull ?: 24
                            if (legacy) owner.screen.resize(columns, rows)
                            owner.transport?.resize(columns, rows)
                            owner.input.update(null, value["writable"]?.jsonPrimitive?.booleanOrNull == true)
                            if (info["state"]?.jsonPrimitive?.contentOrNull != "running") owner.exited = true
                            updateInfo(sessionId, id, info, live = !owner.exited)
                        }
                        "ack" -> {
                            val refusal = value["refusal"]?.jsonPrimitive?.contentOrNull
                            owner.input.acknowledge(value["sequence"]?.jsonPrimitive?.intOrNull ?: -1, refusal)
                            if (refusal != null) diagnostics.event(sessionId, "terminal_input", "REFUSED", errorCode = refusal.take(32))
                        }
                    }
                }
            } finally {
                if (owner.transport == null) flushTranscript(owner, sessionId, id, force = true)
            }
            hold.cancel()
        }
    }

    /** Rebuilding the (up to 64 KB) transcript text per frame is wasteful: at most one rebuild per interval. */
    private fun flushTranscript(owner: Owner, sessionId: String, id: String, force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - owner.transcriptAt < TRANSCRIPT_INTERVAL_MS) return
        if (!force && !owner.transcriptDirty) return
        owner.transcriptAt = now; owner.transcriptDirty = false
        update(sessionId, id) { it.copy(transcript = owner.screen.text()) }
    }

    /** `terminal/retain`: keeps the process alive while this owner exists; ends with the owner's job. */
    private suspend fun holdRetention(connection: HarnessClient, sessionId: String, id: String, owner: Owner) {
        try {
            connection.stream("terminal", "retain", buildJsonObject { put("sessionId", sessionId); put("id", id) }).collect { frame ->
                if ((frame as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull == "retained") owner.retained.complete(Unit)
            }
        } catch (cancel: CancellationException) { throw cancel } catch (failure: Exception) {
            diagnostics.event(sessionId, "terminal_retain", "INTERRUPTED", errorCode = failure.javaClass.simpleName)
        } finally { owner.retained.complete(Unit) }
    }

    private fun inputWindow(snapshot: JsonObject): HarnessTerminalInput.Window? {
        val window = snapshot["inputWindow"] as? JsonObject ?: return null
        val maxBytes = window["maxBytes"]?.jsonPrimitive?.longOrNull ?: return null
        val overhead = window["frameOverheadBytes"]?.jsonPrimitive?.intOrNull ?: 0
        return HarnessTerminalInput.Window(maxBytes, overhead)
    }

    /**
     * Queue keyboard input on the attachment's uplink. [typed] marks user keystrokes (an agent-owned
     * terminal passes to the user on the first typed input); terminal-protocol replies pass false.
     */
    suspend fun send(sessionId: String, id: String, input: String, newline: Boolean = true, typed: Boolean = true) {
        require(input.toByteArray().size <= HarnessTerminalInput.MAX_INPUT_BYTES)
        val owner = requireNotNull(owners[key(sessionId, id)]) { "TERMINAL_NOT_ATTACHED" }
        withTimeout(10_000) { owner.attached.await() }
        owner.input.write(input + if (newline) "\r" else "", typed)
        if (newline && input.isNotBlank()) update(owner.sessionId, id) {
            it.copy(commandHistory = (it.commandHistory + input.take(4096)).takeLast(100))
        }
    }

    suspend fun awaitAttached(sessionId: String, id: String) = withTimeout(10_000) { requireNotNull(owners[key(sessionId, id)]).attached.await() }

    suspend fun rename(sessionId: String, id: String, title: String) {
        require(title.isNotBlank() && title.length <= 120)
        rpc("rename", buildJsonObject { put("agentId", sessionId); put("id", id); put("title", title) })
        refresh(sessionId)
    }

    suspend fun resize(sessionId: String, id: String, cols: Int, rows: Int) {
        val owner = requireNotNull(owners[key(sessionId, id)]) { "TERMINAL_NOT_ATTACHED" }
        withTimeout(10_000) { owner.attached.await() }
        owner.input.resize(cols.coerceIn(2, 500), rows.coerceIn(1, 200))
    }

    suspend fun close(sessionId: String, id: String) {
        rpc("close", buildJsonObject { put("agentId", sessionId); put("id", id) })
        followers.remove(key(sessionId, id))?.cancel(); owners.remove(key(sessionId, id))
        refresh(sessionId)
    }

    suspend fun closeAll(sessionId: String): Int {
        refresh(sessionId)
        val ids = states.value[sessionId].orEmpty().map { it.sessionId }
        ids.forEach { close(sessionId, it) }
        return ids.size
    }

    fun clear(sessionId: String, id: String) {
        owners[key(sessionId, id)]?.let { owner ->
            owner.screen.clear()
            owner.transport?.clear()
            update(owner.sessionId, id) { it.copy(transcript = "") }
        }
    }

    fun interrupted() {
        followers.values.forEach { it.cancel() }; followers.clear()
        owners.values.forEach { it.attached.cancel() }; owners.clear()
        mutableStates.update { current -> current.mapValues { (_, values) -> values.map { it.copy(isConnected = false, isConnecting = false) } } }
    }

    private suspend fun rpc(method: String, args: JsonObject): JsonElement = when (val result = requireNotNull(client()).call("terminal", method, args)) {
        is HarnessRpcResult.Success -> result.value
        is HarnessRpcResult.Failure -> error(result.error.code)
    }

    private fun attachArgs(sessionId: String, id: String) = buildJsonObject {
        put("agentId", sessionId); put("id", id)
    }

    private fun updateInfo(sessionId: String, id: String, info: JsonObject, live: Boolean) {
        origins[key(sessionId, id)] = info["origin"]?.jsonPrimitive?.contentOrNull ?: "user"
        update(sessionId, id) { info.toState(it, backends[sessionId] ?: it.backend, live) }
    }

    private fun update(sessionId: String, id: String, transform: (WorkspaceTerminalUiState) -> WorkspaceTerminalUiState) {
        mutableStates.update { current -> current + (sessionId to current[sessionId].orEmpty().map { if (it.sessionId == id) transform(it) else it }) }
    }

    private fun JsonObject.toState(old: WorkspaceTerminalUiState?, backend: AgentWorkspaceBackendType, streamLive: Boolean) = WorkspaceTerminalUiState(
        workspaceRoot = required("cwd"), sessionId = required("id"), displayName = required("title"),
        backend = backend, transcript = old?.transcript.orEmpty(),
        commandHistory = old?.commandHistory.orEmpty(), isConnected = streamLive,
        isConnecting = old?.isConnecting == true && !streamLive && required("state") == "running",
        openedAt = old?.openedAt ?: System.currentTimeMillis(), lastActivityAt = System.currentTimeMillis(),
        exitCode = get("exitCode")?.jsonPrimitive?.intOrNull ?: if (required("state") == "failed") -1 else null
    )

    private fun key(sessionId: String, id: String) = sessionId + '\u0000' + id

    private companion object {
        const val RETAIN_ACK_TIMEOUT_MS = 5_000L
        const val TRANSCRIPT_INTERVAL_MS = 200L
    }

    private fun JsonObject.required(key: String): String = requireNotNull(get(key)?.jsonPrimitive?.contentOrNull)
}

private const val HARNESS_TERMINAL_RECONNECT_ATTEMPTS = 12

/** Backoff for terminal reattach: 0.5 s, 1 s, 2 s ... capped at 8 s. */
internal fun harnessTerminalReconnectDelayMs(attempt: Int): Long = (500L shl attempt.coerceIn(0, 4)).coerceAtMost(8_000L)

/** Newest running terminal the user owns; agent-created terminals are never chosen. A missing origin counts as user. */
internal fun pickUserTerminal(infos: List<JsonObject>): String? = infos.lastOrNull { info ->
    (info["origin"]?.jsonPrimitive?.contentOrNull ?: "user") == "user" &&
        info["state"]?.jsonPrimitive?.contentOrNull == "running"
}?.get("id")?.jsonPrimitive?.contentOrNull

/** `cd -- '<path>'` with single quotes escaped; used to open a shell in a chosen folder. */
internal fun harnessShellCd(path: String): String = "cd -- '" + path.replace("'", "'\\''") + "'"

/**
 * Guest path of a folder shown by the project file browser. The browser shows local projects under
 * [AgentLocalWorkspaceSupport.DISPLAY_ROOT], which does not exist inside the Harness environment.
 */
internal fun harnessTerminalGuestPath(displayPath: String): String {
    val root = com.example.llamadroid.service.AgentLocalWorkspaceSupport.DISPLAY_ROOT
    return if (displayPath == root || displayPath.startsWith("$root/")) "/workspace/projects" + displayPath.removePrefix(root)
    else displayPath
}
