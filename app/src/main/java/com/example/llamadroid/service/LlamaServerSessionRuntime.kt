package com.example.llamadroid.service

import android.content.Context
import com.example.llamadroid.R
import com.example.llamadroid.data.binary.BinaryRepository
import com.example.llamadroid.util.DeviceAcceleration
import com.example.llamadroid.util.DebugLog
import com.example.llamadroid.util.NativeProcessCleanup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap

/** Pure port check shared by launch validation and focused unit tests. */
data class LlamaServerPortCheck(val available: Boolean, val error: String? = null)

fun checkLlamaServerPort(host: String, port: Int): LlamaServerPortCheck = runCatching {
    require(port in 1..65535) { "port must be in 1..65535" }
    ServerSocket().use { socket ->
        socket.reuseAddress = true
        socket.bind(InetSocketAddress(host, port))
    }
    LlamaServerPortCheck(available = true)
}.getOrElse { error ->
    LlamaServerPortCheck(false, "${error.javaClass.simpleName}: ${error.message.orEmpty()}")
}

/**
 * Remove every user/template-supplied port spelling and append exactly one managed --port pair.
 * The returned list retains all other arguments and never mutates model or tool flags.
 */
fun normalizeManagedLlamaServerPortArgs(args: List<String>, port: Int): List<String> {
    require(port in 1..65535) { "port must be in 1..65535" }
    val result = mutableListOf<String>()
    var index = 0
    while (index < args.size) {
        val token = args[index]
        when {
            token == "--port" || token == "-p" -> {
                // A malformed template may leave the value out. Do not consume the next
                // option in that case; the managed pair below still makes the launch valid.
                index += 1
                if (index < args.size && !args[index].startsWith("-")) index += 1
            }
            token.startsWith("--port=") || token.startsWith("-p=") -> index += 1
            // llama.cpp also accepts the compact short spelling, e.g. -p8080. Restrict this
            // removal to digits so unrelated options such as --prompt remain untouched.
            token.matches(Regex("-p\\d+")) -> index += 1
            else -> {
                result += token
                index += 1
            }
        }
    }
    val insertion = result.indexOfFirst { it == "--host" || it == "-H" }
        .takeIf { it >= 0 } ?: result.size
    result.addAll(insertion, listOf("--port", port.toString()))
    return result
}

/** Easy servers keep their loopback and activity probes even after advanced template edits. */
internal fun normalizeEasyLlamaServerArgs(args: List<String>): List<String> {
    val result = mutableListOf<String>()
    var index = 0
    while (index < args.size) {
        val token = args[index++]
        when {
            token == "--host" || token == "-H" ->
                if (index < args.size && !args[index].startsWith("-")) index++
            token.startsWith("--host=") || token.startsWith("-H=") -> Unit
            token in setOf("--slots", "--no-slots", "--metrics", "--no-metrics") -> Unit
            else -> result += token
        }
    }
    return result + listOf("--host", "127.0.0.1", "--slots", "--metrics")
}

/**
 * Owns independent native children keyed by a stable session id. The runtime is deliberately
 * independent of Room: card/preset persistence is supplied by the repository layer, while this
 * class owns only processes, projected status and the durable session log.
 */
class LlamaServerSessionRuntime(private val context: Context) {
    private data class ActiveSession(
        val controller: ProcessController,
        val logBatcher: LlamaServerSessionLogBatcher = LlamaServerSessionLogBatcher(),
        val logLock: Any = Any(),
        var job: Job? = null,
        var logFlushJob: Job? = null,
        @Volatile var stopRequested: Boolean = false
    )

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val mutex = Mutex()
    private val active = ConcurrentHashMap<String, ActiveSession>()
    private val removing = mutableSetOf<String>()
    private val idlePolicies = ConcurrentHashMap<String, LlamaServerIdlePolicy>()
    private val stateStore = LlamaServerSessionStateStore(appContext)
    private val ownerStore = LlamaServerSessionOwnerStore(appContext)
    private val _snapshots = MutableStateFlow(
        stateStore.readAll().associate { snapshot ->
            val owner = ownerStore.get(snapshot.sessionId)
            val ownerAlive = owner?.let {
                NativeProcessCleanup.recordedLlamaOwnerIsAliveSync(
                    rootPid = it.pid,
                    expectedStartTimeTicks = it.processStartTimeTicks,
                    expectedPort = it.port
                )
            } == true
            val normalized = if (ownerAlive && owner != null) {
                snapshot.copy(
                    status = LlamaServerSessionStatus.RUNNING,
                    port = owner.port,
                    pid = owner.pid,
                    error = null
                )
            } else if (snapshot.status in setOf(
                    LlamaServerSessionStatus.STARTING,
                    LlamaServerSessionStatus.LOADING,
                    LlamaServerSessionStatus.RUNNING
                )
            ) {
                snapshot.copy(
                    status = LlamaServerSessionStatus.STOPPED,
                    pid = null,
                    error = "Runtime restarted; start this server again."
                )
            } else snapshot
            if (owner != null && !ownerAlive) ownerStore.delete(snapshot.sessionId)
            normalized.sessionId to normalized
        }
    )
    val snapshots: StateFlow<Map<String, LlamaServerSessionSnapshot>> = _snapshots.asStateFlow()
    private val logs = LlamaServerSessionLogStore(appContext)

    init {
        ownerStore.readAll().forEach { owner ->
            if (NativeProcessCleanup.recordedLlamaOwnerIsAliveSync(owner.pid, owner.processStartTimeTicks, owner.port)) {
                val existing = _snapshots.value[owner.sessionId]
                    ?: LlamaServerSessionSnapshot(sessionId = owner.sessionId)
                publish(
                    existing.copy(
                        status = LlamaServerSessionStatus.RUNNING,
                        port = owner.port,
                        pid = owner.pid,
                        error = null
                    )
                )
            } else {
                ownerStore.delete(owner.sessionId)
            }
        }
        _snapshots.value.values
            .filter { it.error == "Runtime restarted; start this server again." }
            .forEach(stateStore::write)
    }

    fun snapshot(sessionId: String): LlamaServerSessionSnapshot? = _snapshots.value[sessionId]

    fun readLogs(sessionId: String): List<String> = logs.read(sessionId)

    suspend fun start(
        sessionId: String,
        profile: LlamaServerLaunchProfile,
        portOverride: Int? = null,
        ensureRunning: Boolean = false
    ): Result<Unit> {
        return try {
            require(sessionId.isNotBlank()) { "sessionId is required" }
            val port = portOverride ?: profile.serverPort
            require(port in 1..65535) { "port must be in 1..65535" }
            require(profile.hasModel()) { "A model is required for this server session." }

            mutex.withLock {
                check(sessionId !in removing) { "The server card is being removed." }
                // Automatic consumers join the existing start; explicit restart keeps its semantics.
                if (ensureRunning && active[sessionId]?.stopRequested == false) return Result.success(Unit)
                val currentOwner = ownerStore.get(sessionId)
                if (ensureRunning && currentOwner != null &&
                    NativeProcessCleanup.recordedLlamaOwnerIsAliveSync(currentOwner.pid,
                        currentOwner.processStartTimeTicks, currentOwner.port)) {
                    if (snapshot(sessionId)?.stopReason == "idle_retry") {
                        val launched = LlamaServerLaunchProfile.decode(currentOwner.launchProfileJson) ?: profile
                        val url = com.example.llamadroid.data.HttpEndpointUrlSupport.fromHostPort(
                            managedLlamaConnectHost(launched.host), currentOwner.port)
                        if (url != null && ManagedLlamaServerHttp.healthy(url)) {
                            snapshot(sessionId)?.let { publish(it.copy(status = LlamaServerSessionStatus.RUNNING,
                                stopReason = null, error = null)) }
                        }
                    }
                    return Result.success(Unit)
                }
                idlePolicies.remove(sessionId)
                active[sessionId]?.let { old ->
                    old.stopRequested = true
                    old.controller.stop()
                    old.logFlushJob?.cancel()
                    flushSessionLogs(sessionId, old)
                    active.remove(sessionId, old)
                    old.job?.cancel()
                }
                ownerStore.get(sessionId)?.let { owner ->
                    if (NativeProcessCleanup.recordedLlamaOwnerIsAliveSync(owner.pid, owner.processStartTimeTicks, owner.port)) {
                        val cleaned = NativeProcessCleanup.cleanupRecordedLlamaProcessTreeSync(
                            reason = "Replacing llama session $sessionId",
                            rootPid = owner.pid,
                            expectedStartTimeTicks = owner.processStartTimeTicks,
                            expectedPort = owner.port
                        )
                        if (cleaned == 0 || !checkLlamaServerPort(profile.host, port).available) {
                            throw IllegalStateException("The previous process for session $sessionId is still running.")
                        }
                    }
                    ownerStore.delete(sessionId)
                }
                val busy = _snapshots.value.values.firstOrNull {
                    it.sessionId != sessionId && it.port == port && it.status in setOf(
                        LlamaServerSessionStatus.STARTING,
                        LlamaServerSessionStatus.LOADING,
                        LlamaServerSessionStatus.RUNNING
                    )
                }
                if (busy != null || !checkLlamaServerPort(profile.host, port).available) {
                    throw IllegalStateException("Port $port is already in use by another server session.")
                }
                publish(
                    LlamaServerSessionSnapshot(
                        sessionId = sessionId,
                        status = LlamaServerSessionStatus.STARTING,
                        port = port,
                        command = null
                    )
                )
                val runtime = ActiveSession(ProcessController())
                active[sessionId] = runtime
                LlamaSessionPinnedLines(appContext).clear(sessionId)
                runtime.logFlushJob = scope.launch {
                    try {
                        while (isActive && !runtime.stopRequested) {
                            kotlinx.coroutines.delay(LOG_FLUSH_INTERVAL_MS)
                            flushSessionLogs(sessionId, runtime)
                        }
                    } finally {
                        flushSessionLogs(sessionId, runtime)
                    }
                }
                runtime.job = scope.launch {
                    launchProcess(sessionId, runtime, profile.copy(serverPort = port))
                }
            }
            Result.success(Unit)
        } catch (error: Throwable) {
            val existing = snapshot(sessionId) ?: LlamaServerSessionSnapshot(sessionId = sessionId)
            publish(
                existing.copy(
                    status = LlamaServerSessionStatus.ERROR,
                    pid = null,
                    error = error.message ?: error.javaClass.simpleName
                )
            )
            Result.failure(error)
        }
    }

    suspend fun stop(sessionId: String) {
        idlePolicies.remove(sessionId)
        val runtime = mutex.withLock {
            active[sessionId]?.also { it.stopRequested = true }
        }
        runtime?.controller?.stop()
        runtime?.logFlushJob?.cancel()
        runtime?.logFlushJob?.join()
        runtime?.job?.join()
        runtime?.let { flushSessionLogs(sessionId, it) }
        if (runtime == null) {
            ownerStore.get(sessionId)?.let { owner ->
                val ownerAlive = NativeProcessCleanup.recordedLlamaOwnerIsAliveSync(
                    owner.pid,
                    owner.processStartTimeTicks,
                    owner.port
                )
                val cleaned = if (ownerAlive) NativeProcessCleanup.cleanupRecordedLlamaProcessTreeSync(
                        reason = "Stopping llama session $sessionId after service restart",
                        rootPid = owner.pid,
                        expectedStartTimeTicks = owner.processStartTimeTicks,
                        expectedPort = owner.port
                    ) else 0
                val stillOwned = NativeProcessCleanup.recordedLlamaOwnerIsAliveSync(
                    owner.pid,
                    owner.processStartTimeTicks,
                    owner.port
                )
                if (stillOwned || (ownerAlive && cleaned == 0)) {
                    publish(
                        (snapshot(sessionId) ?: LlamaServerSessionSnapshot(sessionId = sessionId)).copy(
                            status = LlamaServerSessionStatus.ERROR,
                            error = "The recorded llama.cpp process could not be stopped safely."
                        )
                    )
                    return
                }
                ownerStore.delete(sessionId)
            }
            val existing = snapshot(sessionId)
            if (existing != null && existing.status != LlamaServerSessionStatus.STOPPED) {
                publish(existing.copy(status = LlamaServerSessionStatus.STOPPED, pid = null))
            }
        }
    }

    /** Runs only in the owning service. Catalog and health reads never renew usage leases. */
    suspend fun stopIdleSessions() {
        for (snapshot in snapshots.value.values.toList()) {
            if (snapshot.status != LlamaServerSessionStatus.RUNNING && snapshot.stopReason != "idle_retry") continue
            val profile = LlamaServerLaunchProfile.decode(ownerStore.get(snapshot.sessionId)?.launchProfileJson) ?: continue
            val timeout = profile.idleStopSeconds?.takeIf { it > 0 } ?: continue
            if (LlamaOcrExclusiveLeaseStore.rejectsSessionCommand(appContext, snapshot.sessionId, null)) continue
            val baseUrl = com.example.llamadroid.data.HttpEndpointUrlSupport.fromHostPort(
                managedLlamaConnectHost(profile.host), snapshot.port ?: profile.serverPort) ?: continue
            val now = android.os.SystemClock.elapsedRealtime()
            val policy = idlePolicies.getOrPut(snapshot.sessionId) {
                LlamaServerIdlePolicy(timeout * 1000L,
                    restoredLlamaIdleActivityAt(snapshot.idleActivityAtElapsedMs, now),
                    snapshot.idleActivityFingerprint)
            }
            val usage = LlamaServerUsageStore(appContext, snapshot.sessionId)
            val shouldStop = policy.shouldStop(now, usage.read(now), ManagedLlamaServerHttp.idleObservation(baseUrl))
            persistIdleCheckpoint(snapshot.sessionId, policy)
            if (!shouldStop) continue
            usage.guardIdleStop {
                val checkedAt = android.os.SystemClock.elapsedRealtime()
                val stillIdle = policy.shouldStop(checkedAt, usage.read(checkedAt), ManagedLlamaServerHttp.idleObservation(baseUrl))
                persistIdleCheckpoint(snapshot.sessionId, policy)
                if (stillIdle) {
                    stop(snapshot.sessionId)
                    val stopped = this.snapshot(snapshot.sessionId)
                    if (stopped?.status == LlamaServerSessionStatus.STOPPED) {
                        // R45 L5: persist why it stopped so the server detail can say "Stopped after N min idle".
                        LlamaSessionPinnedLines(appContext).recordIdleStop(snapshot.sessionId, ((timeout + 59) / 60).coerceAtLeast(1))
                        publish(stopped.copy(stopReason = "idle"))
                    } else if (stopped != null) {
                        // Keep retrying a failed owned cleanup, still checking leases and slots each time.
                        idlePolicies[snapshot.sessionId] = policy
                        publish(stopped.copy(stopReason = "idle_retry",
                            error = appContext.getString(com.example.llamadroid.R.string.managed_llama_idle_retry)))
                    }
                }
            }
        }
    }

    suspend fun clearLogs(sessionId: String) {
        logs.clear(sessionId)
        snapshot(sessionId)?.let { publish(it.copy(logLineCount = 0)) }
    }

    /** Stop the exact child and delete its durable log only when the card/session is removed. */
    suspend fun remove(sessionId: String) {
        mutex.withLock { removing += sessionId }
        try {
            stop(sessionId)
            mutex.withLock { active.remove(sessionId) }
            val owner = ownerStore.get(sessionId)
            val ownerStillAlive = owner?.let {
                NativeProcessCleanup.recordedLlamaOwnerIsAliveSync(it.pid, it.processStartTimeTicks, it.port)
            } == true
            if (!ownerStillAlive) {
                ownerStore.delete(sessionId)
                logs.delete(sessionId)
                stateStore.delete(sessionId)
                _snapshots.update { it - sessionId }
            }
        } finally {
            mutex.withLock { removing -= sessionId }
        }
    }

    fun close() {
        runCatching {
            val sessions = active.entries.toList()
            sessions.forEach { (sessionId, runtime) ->
                runtime.stopRequested = true
                runtime.controller.stop()
                runtime.logFlushJob?.cancel()
                flushSessionLogs(sessionId, runtime)
            }
            scope.coroutineContext.cancelChildren()
            sessions.forEach { (sessionId, runtime) -> flushSessionLogs(sessionId, runtime) }
            active.clear()
        }
    }

    private suspend fun launchProcess(
        sessionId: String,
        runtime: ActiveSession,
        profile: LlamaServerLaunchProfile
    ) {
        try {
            // R35/R36: same engine resolution as LlamaService. The launcher pins an inherited General engine into
            // the profile; the settings read is only a best-effort fallback for older persisted profiles.
            val selection = LlamaServerStartPolicy.resolveSelection(
                profile.nativeBinarySelection,
                if (profile.nativeBinarySelection == null) {
                    com.example.llamadroid.data.SettingsRepository(appContext).llmNativeBinarySelection.value
                } else null
            )
            val binaryRepo = BinaryRepository(appContext)
            val autoHexagon = runCatching {
                binaryRepo.hexagonLlamaBinaryForAuto(selection, HexagonLaunchSupport.modelKey(File(profile.modelPath)))
            }.getOrNull()?.takeIf { it.exists() }
            val binary = autoHexagon ?: binaryRepo.getExecutable(selection)
                ?: throw IllegalStateException("Binary not found. Please ensure binaries are extracted.")
            val primaryIsAccelerator = DeviceAcceleration.isAcceleratorBinary(binary)
            explicitEngineMissingMessage(appContext, selection, binary)?.let { throw IllegalStateException(it) }
            val explicitEngine = LlamaServerStartPolicy.isExplicitAccelerator(selection, primaryIsAccelerator)
            val hexagonModelKey = HexagonLaunchSupport.modelKey(File(profile.modelPath))
            var config = profile.toLlamaConfig().let { it.copy(moe = LlamaChildEnv.prepare(it.moe, profile.modelPath)) }.also { LlamaEngramPreflight.require(appContext, profile.modelPath, it.moe) }.copy(
                port = profile.serverPort,
                host = profile.host,
                customFlags = profile.customFlags,
                chatTemplateFile = resolvePreservedChatTemplate(
                    appContext, profile.modelPath, profile.reasoningPreserve
                ),
                hexagonNoHost = HexagonNoHost.resolve(profile.hexagonNoHost, HexagonNoHost.saved(appContext, hexagonModelKey))
            ).also { LlamaBackendCapabilityGate.require(appContext, binary, profile.modelPath, it) }
            val runtimeWorkingDir = File(
                appContext.filesDir,
                "llama_server_sessions/${sessionId.replace(Regex("[^A-Za-z0-9._:-]"), "_")}"
            ).apply { mkdirs() }
            var iovaSeen = false
            suspend fun runOn(binary: File, config: LlamaConfig): ProcessRunResult {
                val rawArgs = if (profile.commandTemplate.isNullOrBlank()) {
                    runtime.controller.getCommand(
                        binary.absolutePath,
                        config,
                        runtime.controller.probeBinaryCapabilities(
                            binaryPath = binary.absolutePath,
                            filesDir = appContext.filesDir,
                            workingDirectory = runtimeWorkingDir
                        )
                    )
                } else {
                    runtime.controller.renderCommandTemplate(profile.commandTemplate, binary.absolutePath, config)
                }
                val portArgs = normalizeManagedLlamaServerPortArgs(rawArgs, profile.serverPort)
                val args = if (profile.idleStopSeconds != null) normalizeEasyLlamaServerArgs(portArgs) else portArgs
                val command = runtime.controller.buildCommandString(args)
                if (isCurrent(sessionId, runtime)) {
                    publish(snapshot(sessionId)?.copy(command = command) ?: LlamaServerSessionSnapshot(
                        sessionId = sessionId,
                        status = LlamaServerSessionStatus.STARTING,
                        port = profile.serverPort,
                        command = command
                    ))
                }
                return runtime.controller.start(
                    binaryPath = binary.absolutePath,
                    config = config,
                    filesDir = appContext.filesDir,
                    runtimeWorkingDir = runtimeWorkingDir,
                    customArgs = args,
                    onState = { state ->
                        if (isCurrent(sessionId, runtime)) {
                            if (state is ServerState.Running && ownerStore.get(sessionId) == null) {
                                val pid = runtime.controller.refreshOwnedChildPid(binary.absolutePath, profile.serverPort)
                                NativeProcessCleanup.processStartTimeTicks(pid)?.let { ticks ->
                                    ownerStore.write(LlamaServerSessionOwner(sessionId, pid, ticks,
                                        profile.serverPort, LlamaServerLaunchProfile.encodeForPersistence(profile)))
                                }
                            }
                            publishFromState(sessionId, state, profile.serverPort, runtime.controller.ownedChildPid())
                        }
                    },
                    onClearServerLogs = {},
                    onServerLog = { line ->
                        if (HexagonNoHost.isIovaFailure(line)) iovaSeen = true
                        if (isCurrent(sessionId, runtime)) {
                            synchronized(runtime.logLock) { runtime.logBatcher.append(line) }
                        }
                    },
                    logNativeOutputToDebug = false,
                    reportIdleSleep = true,
                    shouldStop = { runtime.stopRequested },
                    onOwnedProcessStarted = { pid, startTicks ->
                        if (isCurrent(sessionId, runtime) && startTicks != null) {
                            ownerStore.write(
                                LlamaServerSessionOwner(
                                    sessionId = sessionId,
                                    pid = pid,
                                    processStartTimeTicks = startTicks,
                                    port = profile.serverPort,
                                    launchProfileJson = LlamaServerLaunchProfile.encodeForPersistence(profile)
                                )
                            )
                        }
                        if (isCurrent(sessionId, runtime)) {
                            snapshot(sessionId)?.let { publish(it.copy(pid = pid)) }
                        }
                    }
                )
            }
            var result = runOn(binary, config)
            if (HexagonNoHost.shouldRetry(
                    hexagon = HexagonLaunchSupport.isHexagonBinary(binary.absolutePath),
                    completedOk = false,
                    stoppedIntentionally = result.stoppedIntentionally || runtime.stopRequested,
                    iovaFailureSeen = iovaSeen || HexagonNoHost.resultShowsIova(result),
                    alreadyNoHost = config.hexagonNoHost
                ) && isCurrent(sessionId, runtime)
            ) {
                // R36 H1: one automatic --no-host restart after an NPU IOVA mapping failure.
                synchronized(runtime.logLock) {
                    runtime.logBatcher.append(appContext.getString(R.string.hexagon_nohost_retrying))
                }
                HexagonNoHost.save(appContext, hexagonModelKey, true)
                config = config.copy(hexagonNoHost = true)
                iovaSeen = false
                result = runOn(binary, config)
            }
            // R36 H2: an explicit GPU/NPU engine never falls back to CPU silently; Auto falls back with a notice.
            if (primaryIsAccelerator && !result.becameReady && !result.stoppedIntentionally && !runtime.stopRequested) {
                val engine = LlamaServerStartPolicy.engineLabel(binary)
                val reason = LlamaServerStartPolicy.nativeReason(result.recentOutput, result.startupFailureMessage, null)
                DebugLog.log("LlamaServerSessionRuntime[$sessionId]: $engine failed (explicit=$explicitEngine): $reason")
                if (!LlamaServerStartPolicy.allowCpuFallback(explicitEngine)) {
                    throw IllegalStateException(NpuSessionFailureMessage.explicitFailure(appContext, engine, reason, config.extra.npuSessions, config.hexagonNoHost, iovaSeen || HexagonNoHost.resultShowsIova(result), NpuSessionFailureMessage.hasDraft(config)))
                }
                val cpu = binaryRepo.getCpuExecutable()
                if (cpu != null && isCurrent(sessionId, runtime)) {
                    synchronized(runtime.logLock) {
                        runtime.logBatcher.append(appContext.getString(R.string.llm_engine_auto_cpu_notice, engine, reason))
                    }
                    result = runOn(cpu, config.copy(hexagonNoHost = false))
                }
            }
            if (!isCurrent(sessionId, runtime)) return
            val finalSnapshot = snapshot(sessionId)
            if (finalSnapshot?.status != LlamaServerSessionStatus.ERROR) {
                publish(
                    (finalSnapshot ?: LlamaServerSessionSnapshot(sessionId = sessionId))
                        .copy(
                            status = if (result.stoppedIntentionally) LlamaServerSessionStatus.STOPPED
                            else if (result.becameReady) LlamaServerSessionStatus.RUNNING
                            else LlamaServerSessionStatus.ERROR,
                            pid = null,
                            error = result.startupFailureMessage
                        )
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            DebugLog.log("LlamaServerSessionRuntime[$sessionId] failed: ${error.javaClass.simpleName}")
            if (isCurrent(sessionId, runtime)) {
                publish(
                    (snapshot(sessionId) ?: LlamaServerSessionSnapshot(sessionId = sessionId)).copy(
                        status = LlamaServerSessionStatus.ERROR,
                        pid = null,
                        error = error.message ?: error.javaClass.simpleName
                    )
                )
            }
        } finally {
            runtime.logFlushJob?.cancel()
            runtime.logFlushJob?.join()
            flushSessionLogs(sessionId, runtime)
            mutex.withLock {
                // A quick restart can replace this runtime before its cancelled job reaches
                // finally. Only the still-current controller may clear ownership/state; an old
                // job must never erase the replacement session's PID record.
                if (active[sessionId]?.controller === runtime.controller) {
                    ownerStore.delete(sessionId)
                    active.remove(sessionId)
                }
            }
        }
    }

    private fun publishFromState(sessionId: String, state: ServerState, port: Int, pid: Int) {
        val current = snapshot(sessionId) ?: LlamaServerSessionSnapshot(sessionId = sessionId)
        publish(
            current.copy(
                status = if ((state as? ServerState.Loading)?.status == LlamaIdleSleepParser.STATUS_SLEEPING)
                    LlamaServerSessionStatus.RUNNING else state.toLlamaServerSessionStatus(),
                port = (state as? ServerState.Running)?.port ?: current.port ?: port,
                pid = pid.takeIf { it > 0 },
                progress = (state as? ServerState.Loading)?.progress,
                statusText = (state as? ServerState.Loading)?.status,
                error = (state as? ServerState.Error)?.message
            )
        )
    }

    private fun isCurrent(sessionId: String, runtime: ActiveSession): Boolean = active[sessionId] === runtime

    private fun flushSessionLogs(sessionId: String, runtime: ActiveSession) {
        if (!isCurrent(sessionId, runtime)) return
        val batch = synchronized(runtime.logLock) { runtime.logBatcher.drain() }
        if (batch.isNotEmpty()) logs.appendBatch(sessionId, batch)
    }

    fun isIdle(): Boolean = active.isEmpty() && ownerStore.readAll().none {
        NativeProcessCleanup.recordedLlamaOwnerIsAliveSync(it.pid, it.processStartTimeTicks, it.port)
    }

    @Synchronized private fun publish(snapshot: LlamaServerSessionSnapshot) {
        var persisted = snapshot
        if (snapshot.status == LlamaServerSessionStatus.RUNNING) {
            val timeout = LlamaServerLaunchProfile.decode(ownerStore.get(snapshot.sessionId)?.launchProfileJson)
                ?.idleStopSeconds?.takeIf { it > 0 }
            if (timeout != null) {
                val now = android.os.SystemClock.elapsedRealtime()
                val policy = idlePolicies.getOrPut(snapshot.sessionId) {
                    LlamaServerIdlePolicy(timeout * 1000L,
                        restoredLlamaIdleActivityAt(snapshot.idleActivityAtElapsedMs, now),
                        snapshot.idleActivityFingerprint)
                }
                val checkpoint = policy.checkpoint()
                persisted = snapshot.copy(idleActivityAtElapsedMs = checkpoint.activityAtMs,
                    idleActivityFingerprint = checkpoint.fingerprint)
            }
        }
        val updated = persisted.copy(updatedAt = System.currentTimeMillis())
        _snapshots.update { it + (updated.sessionId to updated) }
        stateStore.write(updated)
    }

    @Synchronized private fun persistIdleCheckpoint(sessionId: String, policy: LlamaServerIdlePolicy) {
        val current = snapshot(sessionId) ?: return
        val checkpoint = policy.checkpoint()
        if (current.idleActivityAtElapsedMs != checkpoint.activityAtMs ||
            current.idleActivityFingerprint != checkpoint.fingerprint) {
            publish(current.copy(idleActivityAtElapsedMs = checkpoint.activityAtMs,
                idleActivityFingerprint = checkpoint.fingerprint))
        }
    }

    private companion object {
        const val LOG_FLUSH_INTERVAL_MS = 100L
    }
}

/** R37: message when an explicit GPU/NPU selection resolved to a CPU binary (engine module missing), else null. */
internal fun explicitEngineMissingMessage(context: Context, selection: String?, binary: File): String? =
    if (!LlamaServerStartPolicy.explicitEngineMissing(selection, DeviceAcceleration.isAcceleratorBinary(binary))) null
    else context.getString(
        R.string.llm_engine_failed_explicit,
        LlamaServerStartPolicy.engineLabel(File(selection.orEmpty())),
        context.getString(R.string.llm_engine_module_missing, binary.name)
    )
