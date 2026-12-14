package com.example.llamadroid.harness

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.ConcurrentHashMap

/** Thrown to controller callbacks that need a screen while none is attached. */
internal const val HARNESS_UI_DETACHED = "HARNESS_UI_DETACHED"

/**
 * Screen-bound operations the controller may ask for (navigation, pickers, dialogs). The route
 * implements this and attaches it for as long as it is composed; the session never keeps a host
 * after [HarnessUiSession.detach]. Methods run on the main thread.
 */
internal interface HarnessUiHost {
    fun openOriginalWebUi()
    fun openChats()
    fun openJournal()
    fun openLegacyHistory()
    fun openWorkspaceBrowser()
    fun openReferencePicker(captured: HarnessSessionScope)
    fun openAttachmentPicker(sessionId: String)
    fun openProjectIntegration(captured: HarnessSessionScope)
    fun showDownloaded(file: HarnessDownloadedFile)
    fun showInlineDocument(request: HarnessInlineDocumentRequest)
    fun showError()

    /** Shows the project chooser; completes [request] with the prepared project or cancels it. */
    fun chooseWorkspace(request: CompletableDeferred<JsonObject>)
}

/** Stream lifecycle the session drives on its controller; implemented by NativeHarnessController. */
interface HarnessUiStreamControl : AutoCloseable {
    /** Cancels the per-session follow/control/jobs streams. State (transcript) is kept. */
    fun pauseStreams()

    /** Re-opens paused streams without clearing the transcript. Idempotent. */
    suspend fun resumeStreams()
}

/** Title-sync repair guards shared by the controller hooks and the project rename dialog. */
internal class HarnessTitleRepairs {
    @Volatile var repairedGroups: MutableSet<String> = ConcurrentHashMap.newKeySet()
        private set
    @Volatile var groupRevisions = HarnessWorkspaceGroupRevisionGuard()
        private set

    /** The in-memory retry guards reset whenever the runtime state changes. */
    fun reset() {
        repairedGroups = ConcurrentHashMap.newKeySet()
        groupRevisions = HarnessWorkspaceGroupRevisionGuard()
    }
}

/**
 * UI state of one Harness installation that must survive the screen: the controller, the selected
 * project, chat and tab. Owned by [HarnessAppRuntime] (through [HarnessUiSessionHolder]) and keyed
 * by the installation's content revision. The screen attaches a [HarnessUiHost] on enter and
 * detaches with the token it received, so an older screen cannot detach a newer one.
 */
internal class HarnessUiSession(
    val revision: Long,
    parentScope: CoroutineScope,
    private val pauseDelayMs: Long = DEFAULT_PAUSE_DELAY_MS,
    private val hostDispatcher: CoroutineDispatcher = Dispatchers.Main,
) : AutoCloseable {
    private val job = SupervisorJob(parentScope.coroutineContext[Job])
    /** Scope for the session feeds and the pause timer; cancelled by [close]. */
    val scope: CoroutineScope = CoroutineScope(parentScope.coroutineContext + job)
    private val lock = Any()
    private var host: HarnessUiHost? = null
    private var currentToken = 0L
    private var control: HarnessUiStreamControl? = null
    private var pauseJob: Job? = null
    private var paused = false
    private var pendingWorkspace: CompletableDeferred<JsonObject>? = null
    private var seeded = false
    @Volatile var closed = false
        private set

    val titleRepairs = HarnessTitleRepairs()
    /** Set once by the factory; the route reads it through the `controller` extension. */
    @Volatile var nativeController: com.example.llamadroid.ui.agent.harness.NativeHarnessController? = null

    private val mutableActiveProject = MutableStateFlow<String?>(null)
    /** Canonical workspace id of the open project; never a display name. */
    val activeProjectId: StateFlow<String?> = mutableActiveProject.asStateFlow()
    private val mutableLastTab = MutableStateFlow<String?>(null)
    val lastTab: StateFlow<String?> = mutableLastTab.asStateFlow()
    /** Saved chat id waiting to be reselected after a restore into a fresh session. */
    @Volatile var pendingRestoreSession: String? = null
        private set

    fun setActiveProject(id: String?) { mutableActiveProject.value = id }
    fun setLastTab(name: String?) { mutableLastTab.value = name }

    /**
     * Copies ids saved with the Android instance state, but only into a session that has not been
     * seeded yet (a fresh one after process death). A live session keeps its own values.
     */
    fun seedFromSaved(projectId: String?, sessionId: String?, tab: String?) {
        synchronized(lock) {
            if (seeded) return
            seeded = true
        }
        if (mutableActiveProject.value == null) mutableActiveProject.value = projectId
        if (mutableLastTab.value == null) mutableLastTab.value = tab
        pendingRestoreSession = sessionId
    }

    /** Returns the saved chat to reselect once, or null. */
    fun takeRestoreSession(): String? = pendingRestoreSession.also { pendingRestoreSession = null }

    fun bind(control: HarnessUiStreamControl) {
        synchronized(lock) { this.control = control }
    }

    /** Attaches the screen; returns the token that must be passed to [detach]. */
    fun attach(host: HarnessUiHost): Long {
        val token = synchronized(lock) {
            this.host = host
            ++currentToken
        }
        onScreenStarted()
        return token
    }

    /** Detaches only if [token] is still the newest attach; a stale screen is ignored. */
    fun detach(token: Long): Boolean {
        val request = synchronized(lock) {
            if (token != currentToken || host == null) return false
            host = null
            pendingWorkspace.also { pendingWorkspace = null }
        }
        // The request waits while holding the controller's action lock; free it.
        request?.cancel()
        schedulePause()
        return true
    }

    /** True when the screen with [token] is the attached one. */
    fun isAttached(token: Long): Boolean = synchronized(lock) { host != null && token == currentToken }

    fun onScreenStopped() = schedulePause()

    fun onScreenStarted() {
        val resume = synchronized(lock) {
            pauseJob?.cancel()
            pauseJob = null
            val was = paused
            paused = false
            was
        }
        if (resume) scope.launch { control?.resumeStreams() }
    }

    private fun schedulePause() {
        synchronized(lock) {
            if (closed) return
            pauseJob?.cancel()
            pauseJob = scope.launch {
                delay(pauseDelayMs)
                // Under the lock: a return at this moment either cancels the pause or resumes after it.
                synchronized(lock) {
                    if (!isActive) return@synchronized
                    paused = true
                    control?.pauseStreams()
                }
            }
        }
    }

    /** Runs [block] on the main thread against the attached host, or fails with [HARNESS_UI_DETACHED]. */
    suspend fun <T> onHost(block: (HarnessUiHost) -> T): T = withContext(hostDispatcher) {
        val current = synchronized(lock) { host } ?: throw IllegalStateException(HARNESS_UI_DETACHED)
        block(current)
    }

    /** Asks the attached screen for a project; cancelled when the screen detaches. */
    suspend fun requestWorkspace(): JsonObject {
        val request = CompletableDeferred<JsonObject>()
        synchronized(lock) {
            if (host == null) throw IllegalStateException(HARNESS_UI_DETACHED)
            pendingWorkspace = request
        }
        try {
            onHost { it.chooseWorkspace(request) }
            return request.await()
        } finally {
            synchronized(lock) { if (pendingWorkspace === request) pendingWorkspace = null }
        }
    }

    override fun close() {
        val request: CompletableDeferred<JsonObject>?
        val target: HarnessUiStreamControl?
        synchronized(lock) {
            if (closed) return
            closed = true
            host = null
            request = pendingWorkspace
            pendingWorkspace = null
            target = control
            control = null
            pauseJob?.cancel()
        }
        request?.cancel()
        target?.close()
        job.cancel()
    }

    companion object {
        const val DEFAULT_PAUSE_DELAY_MS = 30_000L
    }
}

/** One live [HarnessUiSession] per installation; a different revision replaces and closes it. */
internal class HarnessUiSessionHolder(private val factory: (Long) -> HarnessUiSession) {
    private var current: HarnessUiSession? = null

    @Synchronized
    fun get(revision: Long): HarnessUiSession {
        current?.let { existing ->
            if (existing.revision == revision && !existing.closed) return existing
            existing.close()
        }
        return factory(revision).also { current = it }
    }

    @Synchronized
    fun close() {
        current?.close()
        current = null
    }
}
