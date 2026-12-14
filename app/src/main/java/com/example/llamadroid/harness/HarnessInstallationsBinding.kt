package com.example.llamadroid.harness

import android.text.format.Formatter
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.example.llamadroid.R
import com.example.llamadroid.data.db.AgentProotEnvironmentEntity
import com.example.llamadroid.harness.runtime.HarnessRuntimeScope
import com.example.llamadroid.ui.agent.harness.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

internal data class HarnessInstallationsBinding(
    val state: HarnessRuntimeInstallationsUiState,
    val onAction: (HarnessRuntimeInstallationAction) -> Unit,
)

private data class InstallationProjection(
    val projects: List<HarnessRuntimeTransferChoiceUi> = emptyList(),
    val sessions: List<HarnessRuntimeTransferChoiceUi> = emptyList(),
    val settingsCount: Int = 0,
)

@Composable
internal fun rememberHarnessInstallations(manager: HarnessInstallationManager): HarnessInstallationsBinding {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val transfer = remember(manager) { HarnessInstallationTransfer.get(context) }
    val rows by manager.installations.collectAsState()
    val selected by manager.selectedId.collectAsState()
    val operation by manager.operation.collectAsState()
    val revision by manager.contentRevision.collectAsState()
    val payloadStatus by manager.payloadStatus.collectAsState()
    val transferUi by transfer.ui.collectAsState()
    // One process row per runtime: every row reports its own state (several can run at once).
    val processRows by remember(manager) { manager.database.harnessDao().observeRuntimes() }.collectAsState(emptyList())
    val processById = remember(processRows) { processRows.associateBy { it.environmentId } }
    var error by remember { mutableStateOf<String?>(null) }
    val projections by produceState(emptyMap<String, InstallationProjection>(), rows.map { it.id }, revision) {
        coroutineScope {
            rows.forEach { row -> launch {
                val dao = manager.database.harnessDao(row.id)
                combine(dao.observeWorkspaces(), dao.observeSessions(), dao.observeLegacyConversations()) { workspaces, sessions, legacy -> Triple(workspaces, sessions, legacy) }
                    .collect { (workspaces, sessions, legacy) ->
                        val conversations = dao.conversations().associateBy { it.id }
                        val scoped = HarnessRuntimeScope.context(context, row.id)
                        value = value + (row.id to InstallationProjection(
                            projects = workspaces.map { HarnessRuntimeTransferChoiceUi(it.id, it.title, it.guestPath) },
                            sessions = sessions.map { session -> HarnessRuntimeTransferChoiceUi(session.harnessSessionId,
                                conversations[session.conversationId]?.title ?: session.harnessSessionId,
                                workspaces.firstOrNull { it.id == session.workspaceId }?.title) } +
                                legacy.map { HarnessRuntimeTransferChoiceUi("legacy:${it.id}", it.title, it.projectFolder) },
                            settingsCount = scoped.getSharedPreferences("llamadroid_settings", android.content.Context.MODE_PRIVATE)
                                .all.keys.count { it.startsWith("agent_") },
                        ))
                    }
            } }
        }
    }
    val liveStates = setOf("STARTING", "RUNNING", "STOP_REQUESTED", "FORCE_STOPPING")
    fun isLive(id: String) = processById[id]?.state in liveStates
    // An operation only locks the runtime it targets; a null target (e.g. backup of everything) locks all rows.
    fun operationAffects(id: String) = operation.busy && (operation.runtimeId == null || operation.runtimeId == id)
    val transferRunning = transferUi?.phase == HarnessRuntimeTransferPhase.RUNNING
    val busy = operation.busy || transferRunning
    fun ready(row: AgentProotEnvironmentEntity) = row.status !in setOf("INSTALLING", "UPDATING", "DELETING")
    val phaseLabel = stringResource(when (operation.phase) {
        "STOPPING" -> R.string.harness_installation_phase_stopping
        "SCAN", "PREPARING", "READ", "STAGE", "PREPARED" -> R.string.harness_installation_phase_preparing
        "ROOTFS_COPY", "ROOTFS_CHECKSUM" -> R.string.harness_installation_phase_rootfs_check
        "ROOTFS_EXTRACT", "ROOTFS_ACTIVATE" -> R.string.harness_installation_phase_rootfs_extract
        "PAYLOAD_COPY", "PAYLOAD_CHECKSUM" -> R.string.harness_installation_phase_payload_check
        "PAYLOAD_EXTRACT", "PAYLOAD_ACTIVATE" -> R.string.harness_installation_phase_payload_extract
        "VALIDATE" -> R.string.harness_installation_phase_validating
        "UPDATE_BACKUP" -> R.string.harness_installation_phase_update_backup
        "UPDATE_INSTALL" -> R.string.harness_installation_phase_update_install
        "UPDATE_START" -> R.string.harness_installation_phase_update_start
        "UPDATE_CLEANUP" -> R.string.harness_installation_phase_update_cleanup
        "ACTIVATING", "DELETING", "WRITE", "FILES_READY", "COMMITTED" -> R.string.harness_installation_phase_saving
        "COMPLETE" -> R.string.harness_installation_phase_complete
        "CANCELLED" -> R.string.harness_installation_phase_cancelled
        "FAILED" -> R.string.harness_installation_phase_failed
        else -> R.string.harness_installation_working
    })
    val state = HarnessRuntimeInstallationsUiState(
        rows = rows.map { row ->
            val projection = projections[row.id] ?: InstallationProjection()
            val preparing = operation.busy && operation.runtimeId == row.id
            val process = processById[row.id]
            val live = isLive(row.id)
            val rowLocked = operationAffects(row.id) || transferRunning
            HarnessRuntimeInstallationUi(row.id, row.displayName,
                status = if (preparing) HarnessRuntimeStatus.STARTING else if (live) when (process?.state) {
                    "RUNNING" -> HarnessRuntimeStatus.RUNNING
                    "STARTING" -> HarnessRuntimeStatus.STARTING
                    else -> HarnessRuntimeStatus.STOPPING
                } else if (process?.state == "FAILED") HarnessRuntimeStatus.ERROR
                else if (process?.state == "INTERRUPTED") HarnessRuntimeStatus.INTERRUPTED
                else if (!ready(row) || row.status == "BROKEN") HarnessRuntimeStatus.INTERRUPTED else HarnessRuntimeStatus.STOPPED,
                detail = if (row.status == "NOT_INSTALLED") stringResource(R.string.harness_installation_not_installed) else null,
                sizeLabel = Formatter.formatFileSize(context, row.sizeBytes),
                projectCount = projection.projects.size, sessionCount = projection.sessions.size, settingsCount = projection.settingsCount,
                canSelect = !operationAffects(row.id) && !transferRunning && ready(row) && row.status != "BROKEN",
                port = process?.port?.takeIf { process.state == "RUNNING" },
                canStart = !rowLocked && !live && ready(row) && row.status !in setOf("BROKEN", "NOT_INSTALLED"),
                canStop = !rowLocked && process?.state in setOf("STARTING", "RUNNING"),
                canForceStop = live && process?.state != "FORCE_STOPPING",
                canRename = !busy,
                canRecreate = !busy && ready(row), canDelete = !busy && ready(row), canExport = !busy && ready(row),
                statusLabel = phaseLabel.takeIf { preparing },
                installedVersion = payloadStatus[row.id]?.installedVersion,
                needsUpdate = payloadStatus[row.id]?.needsUpdate == true,
                canUpdate = payloadStatus[row.id]?.needsUpdate == true && !busy && !live && ready(row) &&
                    row.status !in setOf("BROKEN", "NOT_INSTALLED"),
            )
        },
        selectedRuntimeId = selected,
        operation = operation.toInstallationOperationUi(phaseLabel),
        transfer = transferUi,
        stoppedRuntimeTargets = rows.filter { ready(it) && it.status != "BROKEN" && !isLive(it.id) }.map {
            HarnessRuntimeTransferTargetUi(it.id, it.displayName)
        },
        exportProjectsByRuntime = projections.mapValues { it.value.projects },
        exportSessionsByRuntime = projections.mapValues { it.value.sessions },
        canCreate = !busy, canImport = !busy, errorCode = error,
    )
    val onAction: (HarnessRuntimeInstallationAction) -> Unit = { action ->
        error = null
        scope.launch {
            try {
                when (action) {
                    is HarnessRuntimeInstallationAction.Create -> manager.create(action.name)
                    is HarnessRuntimeInstallationAction.Select -> manager.select(action.runtimeId)
                    is HarnessRuntimeInstallationAction.Start -> HarnessAppRuntime.forRuntime(context, action.runtimeId).start()
                    is HarnessRuntimeInstallationAction.Stop -> HarnessAppRuntime.forRuntime(context, action.runtimeId).stop()
                    is HarnessRuntimeInstallationAction.ForceStop -> HarnessAppRuntime.forRuntime(context, action.runtimeId).forceStop()
                    is HarnessRuntimeInstallationAction.Rename -> manager.rename(action.runtimeId, action.name)
                    is HarnessRuntimeInstallationAction.Recreate -> manager.recreate(action.runtimeId)
                    is HarnessRuntimeInstallationAction.Delete -> manager.delete(action.runtimeId)
                    is HarnessRuntimeInstallationAction.Update -> manager.update(action.runtimeId)
                    is HarnessRuntimeInstallationAction.BeginExport -> transfer.begin(HarnessRuntimeTransferDirection.EXPORT, action.runtimeId, action.selection)
                    HarnessRuntimeInstallationAction.BeginImport -> transfer.begin(HarnessRuntimeTransferDirection.IMPORT)
                    is HarnessRuntimeInstallationAction.ConsumeTransferRequest -> transfer.consumeOpenRequest(action.token)
                    is HarnessRuntimeInstallationAction.InspectImport -> transfer.inspect(action.sourceUri, action.password, action.destinationRuntimeId)
                    is HarnessRuntimeInstallationAction.Export -> transfer.export(action.request)
                    is HarnessRuntimeInstallationAction.Import -> transfer.importArchive(action.request)
                    HarnessRuntimeInstallationAction.CancelOperation -> transfer.cancel()
                    HarnessRuntimeInstallationAction.RetryOperation -> manager.retry()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                error = failure.message?.takeIf { it.matches(Regex("[A-Z][A-Z0-9_]{2,96}")) } ?: "HARNESS_INSTALLATION_FAILED"
            }
        }
    }
    return HarnessInstallationsBinding(state, onAction)
}

/** A visible terminal result is not an active operation and must not lock its row. */
internal fun HarnessInstallationOperation.toInstallationOperationUi(phaseLabel: String): HarnessRuntimeInstallationOperationUi? =
    takeIf { phase != "IDLE" }?.let {
        HarnessRuntimeInstallationOperationUi(
            kind = runCatching { HarnessRuntimeInstallationOperationKind.valueOf(kind) }
                .getOrDefault(HarnessRuntimeInstallationOperationKind.RECOVER),
            runtimeId = runtimeId, phaseLabel = phaseLabel,
            progressPercent = if (totalBytes > 0) ((completedBytes.toDouble() / totalBytes * 100).coerceIn(0.0, 100.0)).toInt() else null,
            errorCode = errorCode, canCancel = busy && cancellable,
            canRetry = phase in setOf("FAILED", "CANCELLED") && kind in setOf("CREATE", "RECREATE", "DELETE", "IMPORT", "RECOVER", "UPDATE"),
            busy = busy,
        )
    }
