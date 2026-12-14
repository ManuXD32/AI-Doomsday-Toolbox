package com.example.llamadroid.harness

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import com.example.llamadroid.R
import com.example.llamadroid.harness.client.HarnessRpcResult
import com.example.llamadroid.ui.agent.harness.HarnessInlineTarget
import com.example.llamadroid.ui.agent.harness.HarnessWorkspaceUiState
import com.example.llamadroid.ui.agent.harness.NativeHarnessController
import com.example.llamadroid.ui.agent.harness.NativeHarnessNavigationHooks
import com.example.llamadroid.ui.agent.harness.NativeHarnessOfflineSession
import com.example.llamadroid.ui.agent.harness.NativeHarnessRuntimeCallbacks
import com.example.llamadroid.ui.agent.harness.NativeHarnessSessionProjectionReader
import com.example.llamadroid.ui.agent.harness.NativeHarnessUiAction
import com.example.llamadroid.ui.agent.harness.NativeHarnessWorkspaceHooks
import com.example.llamadroid.ui.agent.harness.nativeHarnessProviderAuthHooks
import com.example.llamadroid.ui.agent.harness.parseHarnessInlineDestination
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** The session's controller; set by [buildHarnessUiSession]. */
internal val HarnessUiSession.controller: NativeHarnessController
    get() = requireNotNull(nativeController) { "HARNESS_UI_SESSION_UNBOUND" }

/**
 * Builds the session and its controller from application-scoped state only. Screen-bound callbacks
 * go through [HarnessUiSession.onHost]; nothing here retains an Activity or a composition lambda.
 */
internal fun buildHarnessUiSession(runtime: HarnessAppRuntime, revision: Long): HarnessUiSession {
    val session = HarnessUiSession(revision, runtime.scope)
    val context = runtime.applicationContext
    val projectManager = HarnessProjectManagement(context.applicationContext, runtime.database, runtime.workspaces, runtime.files)
    val projectionReader = NativeHarnessSessionProjectionReader()
    val deletionStore = HarnessSessionDeletionStore(context)
    val titleSync = HarnessWorkspaceTitleSyncStore(context)
    val repairs = session.titleRepairs
    fun presentation() = runtime.status.value.toRuntimePresentation(
        context, runtime.errorCode.value, runtime.diagnostics.runtimeEntries.value, runtime.startupInProgress.value,
    )
    fun localLabel() = context.getString(R.string.harness_workspace_local)
    fun sshLabel() = context.getString(R.string.harness_workspace_ssh)
    lateinit var controller: NativeHarnessController
    controller = NativeHarnessController(
        parentScope = runtime.scope,
        clientProvider = { runtime.client },
        sharedAttention = runtime.attention,
        liveCommandOutput = runtime.liveCommandOutput,
        toolsModeStore = object : com.example.llamadroid.ui.agent.harness.NativeHarnessToolsModeStore {
            private val settings = HarnessToolsSettings.get(context)
            override fun read() = settings.mode.value
            override fun write(mode: HarnessToolsMode) = settings.setMode(mode)
        },
        subagentStore = HarnessSubagentSettings.get(context),
        runtime = NativeHarnessRuntimeCallbacks(
            current = { runtime.dao.runtime().toRuntimePresentation(context, runtime.errorCode.value, runtime.diagnostics.runtimeEntries.value, runtime.startupInProgress.value) },
            start = { runtime.start(); runtime.dao.runtime().toRuntimePresentation(context, runtime.errorCode.value, runtime.diagnostics.runtimeEntries.value, runtime.startupInProgress.value) },
            stop = { runtime.stop(); runtime.dao.runtime().toRuntimePresentation(context, runtime.errorCode.value, runtime.diagnostics.runtimeEntries.value, runtime.startupInProgress.value) },
            forceStop = { runtime.forceStop(); runtime.dao.runtime().toRuntimePresentation(context, runtime.errorCode.value, runtime.diagnostics.runtimeEntries.value, runtime.startupInProgress.value) }
        ),
        workspace = NativeHarnessWorkspaceHooks(
            isSessionRemoved = { id, cwd -> deletionStore.read(id)?.removed == true || projectManager.isSessionRemoved(id, cwd) },
            reconcileWorkspaceGroup = reconcile@{ group ->
                if (!repairs.groupRevisions.accept(group.workspaceId, group.updatedAt)) return@reconcile
                val pendingTitle = withContext(Dispatchers.IO) {
                    titleSync.pending(group.workspaceId, group.path)?.title
                }
                val mapped = withContext(Dispatchers.IO) {
                    runtime.workspaces.reconcileHarnessWorkspace(
                        group.workspaceId, group.path,
                        if (pendingTitle == null) group.title else null,
                    )
                }
                if (mapped?.harnessWorkspaceId != group.workspaceId || pendingTitle == null) {
                    return@reconcile
                }
                if (pendingTitle == group.title.trim()) {
                    withContext(Dispatchers.IO) {
                        runtime.workspaces.reconcileHarnessWorkspace(
                            group.workspaceId, group.path, group.title,
                        )
                        titleSync.clear(group.workspaceId)
                    }
                    repairs.repairedGroups.remove(group.workspaceId)
                    return@reconcile
                }
                val client = runtime.client
                if (client == null || !repairs.repairedGroups.add(group.workspaceId)) return@reconcile
                val result = client.call("workspace", "rename", buildJsonObject {
                    putJsonObject("request") {
                        put("workspaceId", group.workspaceId)
                        put("title", pendingTitle)
                    }
                })
                if (result is HarnessRpcResult.Failure) repairs.repairedGroups.remove(group.workspaceId)
            },
            resolveSession = resolveSession@{ id, title, cwd, archived ->
                if (deletionStore.read(id)?.removed == true || projectManager.isSessionRemoved(id, cwd)) return@resolveSession null
                if (cwd != null) {
                    val dao = runtime.dao
                    val sessionAlreadyIndexed = dao.session(id) != null
                    val isNewManagedProject = isManagedProjectGuestPath(cwd.trim())
                    val cwdMatchesRegisteredWorkspace = !sessionAlreadyIndexed &&
                        !isNewManagedProject && cwd.trim().startsWith('/') &&
                        dao.workspaces().any { workspace ->
                            harnessSessionPathMatchesProject(cwd, workspace.guestPath, exact = false)
                        }
                    if (!shouldImportHarnessSessionWorkspace(
                            sessionAlreadyIndexed = sessionAlreadyIndexed,
                            cwdMatchesRegisteredWorkspace = cwdMatchesRegisteredWorkspace,
                            cwd = cwd,
                        )
                    ) {
                        return@resolveSession null
                    }
                    runtime.workspaces.importSession(id, title, cwd, archived = archived)
                }
                if (runtime.dao.session(id) != null) {
                    val mapped = runtime.workspaces.scope(id)
                    HarnessWorkspaceUiState(mapped.workspace.projectFolder,
                        if (mapped.workspace.backend == "REMOTE_SSH") sshLabel() else localLabel(),
                        rootLabel = mapped.workspace.guestPath, previewAvailable = true)
                } else null
            },
            readSessionProjection = { sessionId ->
                projectionReader.read(runtime.client, sessionId)
            },
            invalidateSessionProjection = { projectionReader.invalidate() },
            readOfflineSessions = {
                runtime.dao.observeSessions().first().mapNotNull { session ->
                    if (deletionStore.read(session.harnessSessionId)?.removed == true || projectManager.isSessionRemoved(session.harnessSessionId)) return@mapNotNull null
                    val workspace = runtime.dao.workspace(session.workspaceId) ?: return@mapNotNull null
                    val conversation = runtime.database.agentChatDao().getConversation(session.conversationId)
                        ?: return@mapNotNull null
                    NativeHarnessOfflineSession(
                        sessionId = session.harnessSessionId,
                        title = conversation.title.ifBlank { workspace.title },
                        cwd = workspace.guestPath,
                        archived = session.archived
                    )
                }
            },
            createSessionArgs = { projectId ->
                // An explicit id wins: the active project may not have caught up with a new project.
                val selected = (projectId ?: session.activeProjectId.value)?.let { runtime.dao.workspace(it) }
                if (selected != null) prepareHarnessProject(runtime, selected)
                else session.requestWorkspace()
            },
            openWorkspace = { session.onHost { it.openWorkspaceBrowser() } },
            openLegacyHistory = { session.onHost { it.openLegacyHistory() } }
        ),
        prepareLocalModel = { wireId ->
            withContext(Dispatchers.IO) {
                Json.parseToJsonElement(runtime.models.prepare(wireId).toString()).jsonObject
            }
        },
        localModelCatalog = {
            runCatching {
                runtime.localModelCapabilities.apply(
                    Json.parseToJsonElement(runtime.models.models().toString()).jsonObject
                )
            }.getOrNull()
        },
        updateLocalModelCapability = { wireId, contextTokens, maxOutputTokens, mtpEnabled, thinkingEnabled ->
            runtime.updateLocalModelCapability(wireId, contextTokens, maxOutputTokens, mtpEnabled, thinkingEnabled)
        },
        navigation = NativeHarnessNavigationHooks(
            openOriginalWebUi = { session.onHost { it.openOriginalWebUi() } },
            openManagedLocalServers = { session.onHost { it.openChats() } }
        ),
        providerAuth = nativeHarnessProviderAuthHooks({ runtime.client }, context),
        handleExternalAction = { action -> handleHarnessExternalAction(runtime, session, context, action) { controller } },
        deliverAttachment = { _, _, value ->
            val download = decodeHarnessAttachment(context, value)
            session.onHost { it.showDownloaded(download) }
        },
        deliverCopiedText = { sessionId, text ->
            withContext(Dispatchers.Main) {
                if (controller.state.value.selectedSessionId == sessionId) {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText(context.getString(R.string.harness_turn_copy), text))
                    if (android.os.Build.VERSION.SDK_INT < 33) {
                        android.widget.Toast.makeText(context, R.string.harness_transcript_copied, android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
        },
        onDiagnostic = { sessionId, event, status, errorClass ->
            runtime.diagnostics.event(sessionId, event, status, errorCode = errorClass)
        }
    )
    session.nativeController = controller
    session.bind(controller)
    // Seed the status immediately so the first frame never starts from STOPPED, then keep the feeds
    // (runtime, endpoint, legacy history, deletions) running for the lifetime of the session.
    controller.setRuntimeState(presentation())
    controller.setOriginalWebUiState(runtime.endpoint.value.toWebUiPresentation())
    session.scope.launch {
        combine(runtime.status, runtime.errorCode, runtime.diagnostics.runtimeEntries, runtime.startupInProgress) { _, _, _, _ ->
            presentation()
        }.collect { next ->
            controller.setRuntimeState(next)
        }
    }
    session.scope.launch {
        var lastState: String? = null
        runtime.status.collect { status ->
            if (lastState != null && lastState != status?.state) repairs.reset()
            lastState = status?.state
        }
    }
    session.scope.launch {
        runtime.endpoint.collect { endpoint ->
            controller.setOriginalWebUiState(endpoint.toWebUiPresentation())
            controller.onEndpointChanged()
        }
    }
    session.scope.launch {
        runtime.dao.observeLegacyConversations().collect { controller.setLegacyHistoryAvailable(it.isNotEmpty()) }
    }
    session.scope.launch {
        runtime.sessionDeletion.pending.collect { pending ->
            controller.setDeletingSessions(
                pending.mapTo(mutableSetOf()) { it.sessionId },
                pending.filter { it.error }.mapTo(mutableSetOf()) { it.sessionId },
            )
        }
    }
    return session
}

/** Re-derives the runtime presentation with [context] strings, for example after a locale change. */
internal fun HarnessUiSession.refreshRuntimePresentation(runtime: HarnessAppRuntime, context: Context) {
    controller.setRuntimeState(runtime.status.value.toRuntimePresentation(
        context, runtime.errorCode.value, runtime.diagnostics.runtimeEntries.value, runtime.startupInProgress.value,
    ))
}

private suspend fun handleHarnessExternalAction(
    runtime: HarnessAppRuntime,
    session: HarnessUiSession,
    context: Context,
    action: NativeHarnessUiAction,
    controller: () -> NativeHarnessController,
) {
    when (action) {
        is NativeHarnessUiAction.DeleteSession -> runtime.sessionDeletion.request(action.sessionId)
        NativeHarnessUiAction.RefreshRuntimeDiagnostics -> {
            withContext(Dispatchers.IO) { runtime.diagnostics.loadRuntimeJournal() }
            controller().setRuntimeState(runtime.dao.runtime().toRuntimePresentation(
                context, runtime.errorCode.value, runtime.diagnostics.runtimeEntries.value, runtime.startupInProgress.value
            ))
        }
        NativeHarnessUiAction.OpenRuntimeJournal -> session.onHost { it.openJournal() }
        NativeHarnessUiAction.CopyRuntimeDiagnostics -> {
            val metadata = "appVersion=${com.example.llamadroid.BuildConfig.VERSION_NAME} " +
                "androidApi=${android.os.Build.VERSION.SDK_INT} " +
                "abi=${android.os.Build.SUPPORTED_ABIS.firstOrNull().orEmpty()}\n" +
                runtimeDiagnosticsText(runtime.diagnostics.runtimeEntries.value.takeLast(200))
            withContext(Dispatchers.Main) {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText(
                    context.getString(R.string.harness_runtime_diagnostics_title), metadata
                ))
            }
        }
        is NativeHarnessUiAction.OpenTranscriptLink -> {
            val capturedClient = requireNotNull(runtime.client)
            val fileScope = action.workspaceSessionId ?: action.sessionId
            when (val target = action.target) {
                is HarnessInlineTarget.External -> withContext(Dispatchers.Main) {
                    require(parseHarnessInlineDestination(target.url) == target)
                    context.startActivity(Intent(Intent.ACTION_VIEW, target.url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                else -> {
                    val file = when (target) {
                        is HarnessInlineTarget.File -> target
                        is HarnessInlineTarget.Skill -> HarnessInlineTarget.File(
                            HarnessInlineDocumentReader(capturedClient, fileScope).skillPath(target.name),
                        )
                        is HarnessInlineTarget.External -> error("INLINE_LINK_INVALID")
                    }
                    session.onHost { host ->
                        if (controller().state.value.selectedSessionId == action.sessionId && runtime.client === capturedClient) {
                            host.showInlineDocument(HarnessInlineDocumentRequest(fileScope, file.path, file.line ?: 1, action.sessionId))
                        }
                        Unit
                    }
                }
            }
        }
        NativeHarnessUiAction.OpenReferencePicker -> {
            val selected = requireNotNull(controller().state.value.selectedSessionId)
            val captured = runtime.workspaces.scope(selected)
            session.onHost { it.openReferencePicker(captured) }
        }
        NativeHarnessUiAction.OpenAttachmentPicker -> {
            val selected = requireNotNull(controller().state.value.selectedSessionId)
            session.onHost { it.openAttachmentPicker(selected) }
        }
        NativeHarnessUiAction.OpenProjectIntegration -> {
            val selected = requireNotNull(controller().state.value.selectedSessionId)
            val captured = runtime.workspaces.scope(selected)
            session.onHost { it.openProjectIntegration(captured) }
        }
        is NativeHarnessUiAction.ExportSessionLog -> {
            try {
                val currentEndpoint = requireNotNull(runtime.endpoint.value)
                val file = downloadHarnessFile(
                    context,
                    currentEndpoint,
                    buildHarnessSessionLogExportUrl(currentEndpoint, action.sessionId)
                )
                session.onHost { it.showDownloaded(file) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                runCatching { session.onHost { it.showError() } }
            }
        }
        else -> error("HARNESS_ACTION_NOT_CONNECTED")
    }
}
