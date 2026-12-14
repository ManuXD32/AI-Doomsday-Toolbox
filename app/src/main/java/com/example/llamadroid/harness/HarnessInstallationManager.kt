package com.example.llamadroid.harness

import android.annotation.SuppressLint
import android.content.Context
import com.example.llamadroid.R
import com.example.llamadroid.data.db.AgentProotEnvironmentEntity
import com.example.llamadroid.data.db.AgentProotEnvironmentStatus
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.data.db.HarnessInstallationDataLayout
import com.example.llamadroid.data.db.HarnessInstallationPurpose
import com.example.llamadroid.data.proot.AgentProotEnvironmentPaths
import com.example.llamadroid.harness.runtime.AssetHarnessPayloadProvider
import com.example.llamadroid.harness.runtime.HarnessPayloadCancellation
import com.example.llamadroid.harness.runtime.HarnessPayloadMarker
import com.example.llamadroid.harness.runtime.HarnessRuntimeScope
import com.example.llamadroid.service.AgentForegroundService
import com.example.llamadroid.service.HarnessRecoveryTerminalSessionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class HarnessInstallationOperation(
    val kind: String = "",
    val runtimeId: String? = null,
    val phase: String = "IDLE",
    val completedBytes: Long = 0,
    val totalBytes: Long = 0,
    val errorCode: String? = null,
    val cancellable: Boolean = false,
) {
    val busy: Boolean get() = phase !in setOf("IDLE", "COMPLETE", "FAILED", "CANCELLED")
}

/** What a runtime's installed Harness payload looks like compared with the bundled one. */
data class HarnessPayloadStatus(val installedVersion: String? = null, val needsUpdate: Boolean = false)

/** Single catalog and maintenance authority shared by every native/contextual entry point. */
class HarnessInstallationManager internal constructor(
    private val context: Context,
    val database: AppDatabase = AppDatabase.getDatabase(context),
    private val files: HarnessInstallationFiles = HarnessInstallationFiles(context),
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val catalog = database.harnessInstallationDao()
    private val preferences = context.getSharedPreferences(HarnessRuntimeScope.CONTROL_PREFERENCES, Context.MODE_PRIVATE)
    private val selected = MutableStateFlow(
        if (preferences.contains("selected")) preferences.getString("selected", null)
        else HarnessRuntimeScope.LEGACY_RUNTIME_ID
    )
    val selectedId = selected.asStateFlow()
    private val mutableRevision = MutableStateFlow(0L)
    val contentRevision = mutableRevision.asStateFlow()
    val installations = catalog.observeAll().stateIn(scope, SharingStarted.Eagerly, emptyList())
    private val mutablePayloadStatus = MutableStateFlow<Map<String, HarnessPayloadStatus>>(emptyMap())
    /** Installed payload version and update availability per runtime id (read from each rootfs marker). */
    val payloadStatus = mutablePayloadStatus.asStateFlow()
    private val mutableOperation = MutableStateFlow(HarnessInstallationOperation())
    val operation = mutableOperation.asStateFlow()
    private val operations = Mutex()
    @Volatile private var currentJob: Deferred<*>? = null
    // Serialises every update commit (verification, healthy Start hook, settle-before-operation).
    private val commitLock = Mutex()
    // Runtimes whose process reached RUNNING since the update verification began.
    private val ranRunning: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    // KTX edit discards commit's result; adoption must confirm the marker reached storage.
    @SuppressLint("UseKtx")
    private val initialization = scope.async {
        if (catalog.getAll().isEmpty() && !preferences.contains("initialized")) {
            catalog.insert(AgentProotEnvironmentEntity(
                id = HarnessRuntimeScope.LEGACY_RUNTIME_ID,
                displayName = context.getString(R.string.harness_installation_default_name),
                purpose = HarnessInstallationPurpose.HARNESS,
                dataLayout = HarnessInstallationDataLayout.LEGACY,
            ))
        }
        check(preferences.edit().putBoolean("initialized", true).commit())
        if (selected.value?.let { catalog.getById(it) } == null) persistSelection(null)
        // Instances are lazy and each runs recover() on construction: build one for every row that
        // still claims a live process so an orphan left by the previous app process is reconciled.
        runCatching { database.harnessDao().activeRuntimes() }.getOrDefault(emptyList()).forEach { row ->
            runCatching { HarnessAppRuntime.forRuntime(context, row.id) }
        }
        // Recovery remains visible and is retried explicitly. Never hide a partially installed
        // tree behind a normal Start or replay previously queued agent work on startup.
        // A swapped (FILES_READY) or committed update left by a killed app is not an error: the next
        // healthy Start commits it. The unfiltered receipts decide which rows are broken, and a row
        // stranded in UPDATING behind a swapped receipt is a good runtime again.
        val all = try { files.journal.pending() } catch (_: Exception) {
            mutableOperation.value = HarnessInstallationOperation("RECOVER", phase = "FAILED", errorCode = "HARNESS_OPERATION_INVALID")
            return@async
        }
        val pending = all.filterNot { it.kind == "UPDATE" && it.phase in SETTLED_PHASES }
        catalog.getAll().filter { row -> row.status == AgentProotEnvironmentStatus.UPDATING &&
            all.any { it.runtimeId == row.id && it.kind == "UPDATE" && it.phase in SETTLED_PHASES } &&
            pending.none { it.runtimeId == row.id } }
            .forEach { catalog.update(it.copy(status = AgentProotEnvironmentStatus.READY, updatedAt = System.currentTimeMillis())) }
        catalog.getAll().filter { it.status in setOf("INSTALLING", "UPDATING", "DELETING") && all.none { receipt -> receipt.runtimeId == it.id } }
            .forEach { catalog.update(it.copy(status = AgentProotEnvironmentStatus.BROKEN)) }
        pending.firstOrNull()?.let { row ->
            mutableOperation.value = HarnessInstallationOperation(row.kind, row.runtimeId, "FAILED",
                errorCode = row.failureCode ?: "HARNESS_OPERATION_INTERRUPTED")
        }
    }

    init {
        // Finishing a committed update deletes tens of thousands of files: never delay ready() for it.
        scope.launch {
            runCatching {
                ready()
                files.journal.pending().filter { it.kind == "UPDATE" && it.phase == "COMMITTED" }.forEach { commitUpdate(it) }
            }
        }
    }

    init { scope.launch { installations.collect { refreshPayloadStatus(it.map { row -> row.id }) } } }

    suspend fun ready() { initialization.await() }

    /** True once [ready] would return at once, so a returning screen needs no loading frame. */
    val isReady: Boolean get() = initialization.isCompleted && !initialization.isCancelled

    /** Re-reads the payload markers on the IO scope; failures leave the entry as "no update". */
    internal fun refreshPayloadStatus(ids: List<String> = installations.value.map { it.id }) = scope.launch {
        val bundled = runCatching { AssetHarnessPayloadProvider(context).bundledPayload() }.getOrNull()
        mutablePayloadStatus.value = ids.associateWith { id ->
            runCatching {
                val installed = HarnessPayloadMarker.read(File(
                    AgentProotEnvironmentPaths.rootfs(context, id), (bundled?.installGuestPath ?: "/opt/adt-harness").removePrefix("/")))
                HarnessPayloadStatus(installed?.version,
                    bundled != null && installed != null && !installed.archiveSha256.equals(bundled.archiveSha256, ignoreCase = true))
            }.getOrDefault(HarnessPayloadStatus())
        }
    }

    internal suspend fun <T> withFiles(runtimeId: String, action: suspend () -> T): T = lifecycleFor(runtimeId).runMaintenance {
        ready()
        check(!operationBlocks(runtimeId)) { "HARNESS_OPERATION_BUSY" }
        val row = requireNotNull(catalog.getById(runtimeId)) { "HARNESS_RUNTIME_REQUIRED" }
        check(row.status !in setOf("INSTALLING", "UPDATING", "DELETING", "BROKEN")) { "HARNESS_RUNTIME_UNAVAILABLE" }
        check(files.journal.pending().none { it.runtimeId == runtimeId && !it.awaitsUpdateVerification }) { "HARNESS_OPERATION_INTERRUPTED" }
        action()
    }

    /** True while an installation operation affects this runtime (an unscoped one affects all). */
    internal fun operationBlocks(runtimeId: String): Boolean {
        val op = operation.value
        if (!op.busy) return false
        if (op.kind == "CREATE") return op.runtimeId == runtimeId
        return op.runtimeId == null || op.runtimeId == runtimeId
    }

    /** Any available runtime may start; selection is only the UI focus. */
    suspend fun requireAvailable(runtimeId: String) {
        ready()
        val row = requireNotNull(catalog.getById(runtimeId)) { "HARNESS_RUNTIME_REQUIRED" }
        check(row.status !in setOf("INSTALLING", "UPDATING", "DELETING", "BROKEN")) { "HARNESS_RUNTIME_UNAVAILABLE" }
        check(files.journal.pending().none { it.runtimeId == runtimeId && !it.awaitsUpdateVerification }) { "HARNESS_OPERATION_INTERRUPTED" }
    }

    suspend fun create(name: String): String = execute("CREATE", null) {
        val row = newInstallation(name)
        mutableOperation.value = mutableOperation.value.copy(runtimeId = row.id)
        install(row, files.journal.new(row.id, "CREATE"))
        persistSelection(row.id)
        row.id
    }

    internal suspend fun newInstallation(name: String): AgentProotEnvironmentEntity {
        val row = AgentProotEnvironmentEntity(
            id = UUID.randomUUID().toString(), displayName = normalizeName(name),
            purpose = HarnessInstallationPurpose.HARNESS,
            dataLayout = HarnessInstallationDataLayout.SCOPED,
            status = AgentProotEnvironmentStatus.INSTALLING,
        )
        catalog.insert(row)
        return row
    }

    suspend fun rename(id: String, name: String) {
        ready()
        operations.withLock {
            val row = requireNotNull(catalog.getById(id)) { "HARNESS_RUNTIME_REQUIRED" }
            catalog.update(row.copy(displayName = normalizeName(name), updatedAt = System.currentTimeMillis()))
        }
    }

    /** Focus only: never stops or restarts anything. */
    suspend fun select(id: String) {
        ready()
        val row = requireNotNull(catalog.getById(id)) { "HARNESS_RUNTIME_REQUIRED" }
        check(row.status !in setOf("INSTALLING", "UPDATING", "DELETING")) { "HARNESS_RUNTIME_UNAVAILABLE" }
        persistSelection(id)
    }

    suspend fun recreate(id: String) = execute("RECREATE", id) {
        val row = requireNotNull(catalog.getById(id)) { "HARNESS_RUNTIME_REQUIRED" }
        settleLeftoverUpdates(id)
        check(blockingReceipts(id).isEmpty()) { "HARNESS_OPERATION_INTERRUPTED" }
        catalog.update(row.copy(status = AgentProotEnvironmentStatus.UPDATING, updatedAt = System.currentTimeMillis()))
        install(row, files.journal.new(id, "RECREATE"))
        HarnessAppRuntime.discard(id)
    }

    suspend fun delete(id: String) = execute("DELETE", id) {
        val row = requireNotNull(catalog.getById(id)) { "HARNESS_RUNTIME_REQUIRED" }
        settleLeftoverUpdates(id)
        check(blockingReceipts(id).isEmpty()) { "HARNESS_OPERATION_INTERRUPTED" }
        catalog.ensureRuntimeDeletionAllowed(id)
        catalog.update(row.copy(status = AgentProotEnvironmentStatus.DELETING, updatedAt = System.currentTimeMillis()))
        finishDeletion(files.journal.new(id, "DELETE"))
    }

    /** Test seam: replaces "start the runtime and require RUNNING" during update verification. */
    @Volatile internal var verificationOverride: (suspend (String) -> Boolean)? = null

    suspend fun retry() {
        ready()
        // A swapped update that failed verification is verified again (start, then commit); a
        // version that never ran is rolled back there, and nothing else ever restores over it.
        val swapped = files.journal.pending().filter { it.kind == "UPDATE" && it.phase == "FILES_READY" }
        val others = files.journal.pending().any { !(it.kind == "UPDATE" && it.phase == "FILES_READY") }
        if (swapped.isNotEmpty()) scope.async { swapped.forEach { verifyUpdate(it.runtimeId, it) } }.await()
        if (swapped.isEmpty() || others) recover()
    }

    private suspend fun recover() = execute("RECOVER", operation.value.runtimeId) {
        files.journal.pending().forEach { receipt ->
            when (receipt.kind) {
                "DELETE" -> finishDeletion(receipt)
                "CREATE", "RECREATE" -> {
                    val row = requireNotNull(catalog.getById(receipt.runtimeId)) { "HARNESS_RUNTIME_REQUIRED" }
                    mutableOperation.value = mutableOperation.value.copy(runtimeId = row.id)
                    install(row, receipt)
                    if (receipt.kind == "CREATE") persistSelection(row.id)
                }
                "IMPORT" -> HarnessInstallationTransfer.get(context).recover(receipt)
                // An update never resumes. Before the swap finished the new version never ran, so the
                // pre-update state is restored; a swapped one waits for a healthy Start (or the next
                // update/recreate/delete) to commit it, and is never rolled back from here.
                "UPDATE" -> when (receipt.phase) {
                    "COMMITTED" -> commitUpdate(receipt)
                    "FILES_READY" -> Unit
                    else -> rollbackUpdate(receipt)
                }
            }
        }
    }

    /**
     * One-click Harness update: back up DSH_HOME, swap the payload, prove the new one starts, then
     * commit. Everything runs in the manager scope, so leaving the screen never cancels it. A new
     * version that fails to start and never reached RUNNING restores the previous payload and
     * DSH_HOME (HARNESS_UPDATE_FAILED); once it ran, nothing is restored over its data.
     */
    suspend fun update(id: String) { scope.async { updateOwned(id) }.await() }

    private suspend fun updateOwned(id: String) {
        val receipt = execute("UPDATE", id) {
            val row = requireNotNull(catalog.getById(id)) { "HARNESS_RUNTIME_REQUIRED" }
            check(row.status !in setOf("INSTALLING", "UPDATING", "DELETING", "BROKEN")) { "HARNESS_RUNTIME_UNAVAILABLE" }
            // A swapped update left by a killed app (any version) is settled by committing it.
            settleLeftoverUpdates(id)
            check(blockingReceipts(id).isEmpty()) { "HARNESS_OPERATION_INTERRUPTED" }
            val updater = files.updater(id)
            check(updater.needsUpdate()) { "HARNESS_UPDATE_NOT_NEEDED" }
            val started = files.journal.new(id, "UPDATE")
            catalog.update(row.copy(status = AgentProotEnvironmentStatus.UPDATING, updatedAt = System.currentTimeMillis()))
            try {
                val job = currentCoroutineContext()
                updater.begin(started.id, System.currentTimeMillis(), HarnessPayloadCancellation { job.ensureActive() }) { progress(it) }
            } catch (failure: Throwable) {
                withContext(NonCancellable) {
                    files.journal.clear(started)
                    markReady(id, select = false)
                }
                if (failure is CancellationException) throw failure
                throw IllegalStateException("HARNESS_UPDATE_FAILED", failure)
            }
            withContext(NonCancellable) {
                progress("ACTIVATING", cancellable = false)
                files.journal.write(started.copy(phase = "FILES_READY"))
                markReady(id, select = false)
            }
            started.copy(phase = "FILES_READY")
        }
        // Verification starts the runtime, which needs the lifecycle gate the update just released.
        verifyUpdate(id, receipt)
    }

    private suspend fun verifyUpdate(id: String, receipt: HarnessInstallationReceipt) {
        check(operations.tryLock()) { "HARNESS_OPERATION_BUSY" }
        var healthy: Boolean
        try {
            mutableOperation.value = HarnessInstallationOperation("UPDATE", id, "UPDATE_START")
            ranRunning.remove(id)
            val override = verificationOverride
            if (override != null) healthy = override(id)
            else {
                val started = runCatching { HarnessAppRuntime.forRuntime(context, id).start() }
                started.exceptionOrNull()?.let { if (it is CancellationException) throw it }
                val running = database.harnessDao(id).runtime()?.state == "RUNNING"
                healthy = started.isSuccess && running
            }
            if (healthy) {
                mutableOperation.value = HarnessInstallationOperation("UPDATE", id, "UPDATE_CLEANUP")
                commitUpdate(receipt)
                mutableOperation.value = HarnessInstallationOperation("UPDATE", id, "COMPLETE")
                mutableRevision.value += 1
            }
        } catch (cancelled: CancellationException) {
            mutableOperation.value = HarnessInstallationOperation("UPDATE", id, "CANCELLED")
            throw cancelled
        } catch (failure: Exception) {
            mutableOperation.value = HarnessInstallationOperation("UPDATE", id, "FAILED", errorCode = "HARNESS_UPDATE_FAILED")
            throw failure
        } finally {
            operations.unlock()
            refreshPayloadStatus()
        }
        if (healthy) return
        // Restore only a new-format receipt whose version never reached RUNNING; otherwise the
        // receipt stays and the next healthy Start (or update/recreate/delete) commits it.
        if (receipt.modernUpdate && !ranRunning.contains(id)) {
            // execute() quiesces (stops) the half-started runtime before the rollback touches files.
            runCatching { execute("UPDATE", id) { rollbackUpdate(receipt) } }
        }
        mutableOperation.value = HarnessInstallationOperation("UPDATE", id, "FAILED", errorCode = "HARNESS_UPDATE_FAILED")
        throw IllegalStateException("HARNESS_UPDATE_FAILED")
    }

    private suspend fun rollbackUpdate(receipt: HarnessInstallationReceipt) = withContext(NonCancellable) {
        // A swapped (FILES_READY) receipt is only rolled back for a version that never ran.
        check(receipt.phase != "FILES_READY" || receipt.modernUpdate) { "HARNESS_OPERATION_INVALID" }
        mutableOperation.value = mutableOperation.value.copy(runtimeId = receipt.runtimeId)
        progress("ACTIVATING", cancellable = false)
        files.updater(receipt.runtimeId).rollback(receipt.id)
        markReady(receipt.runtimeId, select = false)
        files.journal.clear(receipt)
        refreshSize(receipt.runtimeId)
    }

    /**
     * Commits a swapped update: journal COMMITTED first, then rename-and-delete the previous tree
     * (see [HarnessPayloadUpdater.commit]), then clear the receipt. A failure leaves the COMMITTED
     * receipt, which the next launch finishes silently. Never touches the current DSH_HOME.
     */
    internal suspend fun commitUpdate(receipt: HarnessInstallationReceipt) {
        commitLock.withLock {
            withContext(NonCancellable) {
                val current = files.journal.pending().firstOrNull { it.id == receipt.id }
                if (current != null) {
                    runCatching {
                        val committed = if (current.phase == "COMMITTED") current
                            else current.copy(phase = "COMMITTED").also(files.journal::write)
                        files.updater(current.runtimeId).commit(current.id)
                        files.journal.clear(committed)
                        refreshSize(current.runtimeId)
                    }
                }
            }
        }
    }

    private suspend fun settleLeftoverUpdates(id: String) {
        files.journal.pending()
            .filter { it.runtimeId == id && it.kind == "UPDATE" && it.phase in setOf("FILES_READY", "COMMITTED") }
            .forEach { commitUpdate(it) }
    }

    /** Receipts that still demand recovery; a swapped/committed update is settled, not blocking. */
    private suspend fun blockingReceipts(id: String) = files.journal.pending()
        .filter { it.runtimeId == id && !(it.kind == "UPDATE" && it.phase in setOf("FILES_READY", "COMMITTED")) }

    /** Hook: the runtime reached RUNNING (used to forbid rolling back a version that ran). */
    internal fun noteRuntimeRunning(runtimeId: String) { ranRunning.add(runtimeId) }

    /** Hook: a Start finished authenticated; a swapped update for this runtime is now proven. */
    internal fun onHealthyStart(runtimeId: String) {
        scope.launch {
            runCatching {
                ready()
                // The update flow commits its own receipt after verification.
                if (operationBlocks(runtimeId)) return@runCatching
                files.journal.pending()
                    .filter { it.runtimeId == runtimeId && it.kind == "UPDATE" && it.phase == "FILES_READY" }
                    .forEach { commitUpdate(it) }
                refreshPayloadStatus()
            }
        }
    }

    fun cancel() { if (operation.value.cancellable) currentJob?.cancel() }
    fun clearResult() { if (!operation.value.busy) mutableOperation.value = HarnessInstallationOperation() }

    /** Used by the transfer coordinator, including callers outside Compose. */
    internal suspend fun <T> execute(kind: String, runtimeId: String?, action: suspend () -> T): T {
        ready()
        check(operations.tryLock()) { "HARNESS_OPERATION_BUSY" }
        val work = scope.async {
            try {
                AgentForegroundService.retainHarnessMaintenance(context, context.getString(R.string.harness_installation_working))
                mutableOperation.value = HarnessInstallationOperation(kind, runtimeId, "STOPPING")
                try {
                    runOperation(kind, runtimeId) {
                        mutableOperation.value = mutableOperation.value.copy(phase = "PREPARING", cancellable = true)
                        action()
                    }.also { mutableOperation.value = mutableOperation.value.copy(phase = "COMPLETE", cancellable = false) }
                } catch (cancelled: CancellationException) {
                    mutableOperation.value = mutableOperation.value.copy(phase = "CANCELLED", cancellable = false)
                    throw cancelled
                } catch (failure: Exception) {
                    // Only reviewed error categories and fixed phases enter durable receipts.
                    // A full disk must not replace the original failure with a journal error.
                    runCatching { files.journal.recordFailure(mutableOperation.value.runtimeId, failure, mutableOperation.value.phase) }
                    val code = failure.message?.takeIf { it.matches(Regex("[A-Z][A-Z0-9_]{2,96}")) }
                        ?: harnessLifecycleErrorCode(failure).takeUnless { it == "HARNESS_START_FAILED" }
                        ?: "HARNESS_INSTALLATION_FAILED"
                    mutableOperation.value = mutableOperation.value.copy(phase = "FAILED", errorCode = code, cancellable = false)
                    throw failure
                } finally {
                    AgentForegroundService.releaseRuntime(context)
                    mutableRevision.value += 1
                    refreshPayloadStatus()
                }
            } finally { operations.unlock() }
        }
        currentJob = work
        try { return work.await() } finally { if (currentJob === work && work.isCompleted) currentJob = null }
    }

    internal fun progress(phase: String, completed: Long = 0, total: Long = 0, cancellable: Boolean = true) {
        mutableOperation.value = mutableOperation.value.copy(phase = phase, completedBytes = completed, totalBytes = total, cancellable = cancellable)
    }

    /**
     * Applies the exclusivity [kind] needs: EXPORT_ALL (whole-database backup) quiesces every
     * runtime and then holds the global lock exclusively; CREATE needs nothing; every other kind
     * quiesces only the runtime it affects under that runtime's own gate.
     */
    private suspend fun <T> runOperation(kind: String, runtimeId: String?, action: suspend () -> T): T = when {
        kind == "EXPORT_ALL" -> runGlobalExclusive(action)
        kind == "CREATE" || runtimeId == null -> {
            val extra = if (kind == "RECOVER") pendingReceiptRuntimes() else emptySet()
            globalLock.shared { extra.forEach { quiesce(it) }; action() }
        }
        else -> lifecycleFor(runtimeId).runExclusiveDestructive(
            terminate = { (setOf(runtimeId) + if (kind == "RECOVER") pendingReceiptRuntimes() else emptySet()).forEach { quiesce(it) } },
            action = action,
        )
    }

    private suspend fun pendingReceiptRuntimes(): Set<String> =
        files.journal.pending().map { it.runtimeId }.toSet()

    private suspend fun <T> runGlobalExclusive(action: suspend () -> T): T {
        // Stopping needs the shared lock, so quiesce first and then verify under the exclusive
        // lock; a start that slipped in between sends us around again.
        repeat(3) {
            catalog.getAll().forEach { quiesce(it.id) }
            val outcome = globalLock.exclusive {
                if (database.harnessDao().activeRuntimes().isNotEmpty()) null
                else listOf(action())
            }
            if (outcome != null) return outcome.first()
        }
        throw IllegalStateException("HARNESS_STOP_REQUIRED")
    }

    /** Stops only [runtimeId]: its process, LAN proxy, recovery terminal, SFTP server and worker. */
    private suspend fun quiesce(runtimeId: String) {
        val scoped = database.harnessDao(runtimeId)
        val owner = scoped.runtime()
        if (owner != null && owner.state in setOf("STARTING", "RUNNING", "STOP_REQUESTED", "FORCE_STOPPING")) {
            HarnessAppRuntime.forRuntime(context, runtimeId).stop()
            check(scoped.runtime()?.state == "STOPPED") { "HARNESS_STOP_REQUIRED" }
        }
        HarnessLanAccessManager.stopForMaintenance(runtimeId)
        HarnessRecoveryTerminalSessionManager.closeForMaintenance(runtimeId)
        HarnessRecoveryFileServer.stopForMaintenance(runtimeId)
        HarnessAppRuntime.pauseMaintenanceWorkers(runtimeId)
        check(database.agentProotEnvironmentDao().countActiveRuns(runtimeId) == 0) { "HARNESS_STOP_REQUIRED" }
    }

    private suspend fun install(row: AgentProotEnvironmentEntity, receipt: HarnessInstallationReceipt) {
        val prepared = files.prepareRootfs(receipt) { progress(it) }
        // Commit must finish despite UI cancellation after the atomic replacement begins.
        withContext(NonCancellable) {
            progress("ACTIVATING", cancellable = false)
            val activated = files.activateRootfs(prepared)
            markReady(row.id, select = false)
            files.finish(activated)
            refreshSize(row.id)
        }
    }

    // Deletion recovery requires checking each synchronous preference commit result.
    @SuppressLint("UseKtx")
    private suspend fun finishDeletion(receipt: HarnessInstallationReceipt) = withContext(NonCancellable) {
        progress("DELETING", cancellable = false)
        catalog.ensureRuntimeDeletionAllowed(receipt.runtimeId)
        val staged = files.quarantineDeletion(receipt)
        catalog.deleteRuntimeRecords(receipt.runtimeId)
        check(catalog.getById(receipt.runtimeId) == null) { "HARNESS_RUNTIME_REFERENCED" }
        val scoped = HarnessRuntimeScope.context(context, receipt.runtimeId)
        HarnessRuntimeScope.ownedPreferences.forEach { name ->
            check(HarnessRuntimeScope.preferences(scoped, name).edit().clear().commit())
        }
        if (receipt.runtimeId == HarnessRuntimeScope.LEGACY_RUNTIME_ID) {
            val settings = context.getSharedPreferences("llamadroid_settings", Context.MODE_PRIVATE)
            val editor = settings.edit()
            settings.all.keys.filter { it.startsWith("agent_") }.forEach(editor::remove)
            check(editor.commit())
        }
        HarnessAppRuntime.discard(receipt.runtimeId)
        if (selected.value == receipt.runtimeId) persistSelection(null)
        files.finish(staged)
    }

    internal suspend fun markReady(id: String, select: Boolean = true) {
        check(catalog.markReady(id, System.currentTimeMillis()) == 1) { "HARNESS_RUNTIME_REQUIRED" }
        if (select) persistSelection(id)
    }

    /** Storage presentation must never block or roll back authenticated startup. */
    internal fun refreshSize(id: String) = scope.launch {
        try {
            catalog.updateSize(id, safeRuntimeSize(context, id))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Keep the last estimate if ownership checks, enumeration or the optional write fail.
        }
    }

    // Publish selection only after its synchronous commit succeeds; KTX edit returns Unit.
    @SuppressLint("UseKtx")
    internal fun persistSelection(id: String?) {
        check(preferences.edit().putString("selected", id).commit()) { "HARNESS_SELECTION_FAILED" }
        selected.value = id
    }

    companion object {
        private val SETTLED_PHASES = setOf("FILES_READY", "COMMITTED")
        internal val globalLock = HarnessGlobalLock()
        private val gates = java.util.concurrent.ConcurrentHashMap<String, HarnessLifecycleGate>()
        /** One gate per runtime; all share [globalLock] for whole-database operations. */
        internal fun lifecycleFor(runtimeId: String): HarnessLifecycleGate =
            gates.computeIfAbsent(runtimeId) { HarnessLifecycleGate(globalLock) }
        @SuppressLint("StaticFieldLeak")
        @Volatile private var instance: HarnessInstallationManager? = null
        fun get(context: Context): HarnessInstallationManager = instance ?: synchronized(this) {
            instance ?: HarnessInstallationManager(HarnessRuntimeScope.host(context)).also { instance = it }
        }
        fun capture(context: Context): Context = if (HarnessRuntimeScope.isCaptured(context)) context
            else HarnessRuntimeScope.context(context, get(context).selectedId.value ?: error("HARNESS_RUNTIME_REQUIRED"))
        fun normalizeName(value: String): String = value.trim().also {
            require(it.isNotEmpty() && it.length <= 120 && it.none(Char::isISOControl)) { "HARNESS_RUNTIME_NAME_INVALID" }
        }
        fun safeRuntimeSize(context: Context, id: String): Long {
            val scoped = HarnessRuntimeScope.context(context, id)
            val roots = HarnessInstallationFiles.ownedRoots(scoped) + AgentProotEnvironmentPaths.environmentRoot(context, id)
            return estimateHarnessStorage(roots)
        }
    }
}
