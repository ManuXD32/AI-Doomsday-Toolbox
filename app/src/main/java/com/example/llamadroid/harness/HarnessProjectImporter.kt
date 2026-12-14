package com.example.llamadroid.harness

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.llamadroid.data.db.HarnessWorkspaceEntity
import com.example.llamadroid.service.AgentLocalWorkspaceSupport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.util.UUID

enum class HarnessProjectImportPhase { PREPARING, COPYING, EXTRACTING, CLONING, FINALIZING }

data class HarnessProjectImportProgress(
    val phase: HarnessProjectImportPhase = HarnessProjectImportPhase.PREPARING,
    val entries: Int = 0,
    val bytes: Long = 0,
)

sealed interface HarnessProjectImportSource {
    data class Folder(val tree: Uri, val displayName: String) : HarnessProjectImportSource
    data class Zip(val uri: Uri, val displayName: String) : HarnessProjectImportSource
    data class Git(val url: String, val branch: String) : HarnessProjectImportSource
}

/** A project row created by the engine's registrar plus the host directory it must populate. */
class HarnessProjectImportRegistration(val id: String, val root: Path)

/**
 * Staging + publication logic with no Android types so it can be unit tested. Content is built in
 * a staging directory below [projectsRoot], then moved onto the freshly registered (empty) project
 * root. Cancellation or failure removes the staging directory and any registration; an existing
 * project is never merged into or overwritten.
 */
class HarnessProjectImportEngine(
    private val projectsRoot: Path,
    private val existingTitles: suspend () -> Collection<String>,
    private val register: suspend (title: String) -> HarnessProjectImportRegistration,
    private val unregister: suspend (id: String) -> Unit,
    private val gitRunner: HarnessGitRunner,
    private val limits: HarnessProjectImportLimits = HarnessProjectImportLimits(),
) {
    private companion object {
        /** Stage names of imports running in this process (shared across engine instances). */
        val activeStages: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    }

    /** Cancelled/failed before registration leaves nothing; returns the registered project id. */
    suspend fun import(
        baseTitle: String,
        onProgress: (HarnessProjectImportProgress) -> Unit,
        fill: suspend (stage: Path, stageName: String, budget: HarnessProjectImportBudget) -> Path,
    ): String {
        val stageName = UUID.randomUUID().toString()
        val stage = projectsRoot.resolve(HARNESS_IMPORT_STAGING).resolve(stageName)
        activeStages += stageName
        try {
            removeStaleStaging()
            onProgress(HarnessProjectImportProgress())
            Files.createDirectories(stage)
            val content = fill(stage, stageName, HarnessProjectImportBudget(limits))
            currentCoroutineContext().ensureActive()
            onProgress(HarnessProjectImportProgress(HarnessProjectImportPhase.FINALIZING))
            return withContext(NonCancellable) { publish(baseTitle, content) }
        } finally {
            withContext(NonCancellable) { HarnessProjectImportCopier.deleteQuietly(stage) }
            activeStages -= stageName
            runCatching { Files.deleteIfExists(projectsRoot.resolve(HARNESS_IMPORT_STAGING)) }
        }
    }

    /** A killed app leaves staging directories behind; remove any that no running import owns. */
    private fun removeStaleStaging() {
        val base = projectsRoot.resolve(HARNESS_IMPORT_STAGING)
        if (!Files.isDirectory(base, LinkOption.NOFOLLOW_LINKS)) return
        runCatching {
            Files.newDirectoryStream(base).use { it.toList() }.forEach { child ->
                if (child.fileName.toString() !in activeStages) HarnessProjectImportCopier.deleteQuietly(child)
            }
        }
    }

    private suspend fun publish(baseTitle: String, content: Path): String {
        val registration = register(HarnessProjectImportRules.uniqueTitle(baseTitle, existingTitles()))
        var removedEmptyRoot = false
        try {
            // createWorkspace made an empty root; only an empty directory may be replaced.
            val empty = Files.newDirectoryStream(registration.root).use { !it.iterator().hasNext() }
            if (!empty) throw HarnessProjectImportException("IMPORT_TARGET_EXISTS")
            Files.delete(registration.root)
            removedEmptyRoot = true
            HarnessProjectImportCopier.moveIntoPlace(content, registration.root)
        } catch (error: Throwable) {
            runCatching { unregister(registration.id) }
            // Only a root this import emptied-and-removed itself may be cleaned; a root found
            // non-empty is never touched.
            if (removedEmptyRoot) HarnessProjectImportCopier.deleteQuietly(registration.root)
            throw error
        }
        return registration.id
    }

    suspend fun importZip(
        title: String,
        open: () -> InputStream,
        onProgress: (HarnessProjectImportProgress) -> Unit,
    ): String = import(title, onProgress) { stage, _, budget ->
        val archive = stage.resolve("source.zip")
        onProgress(HarnessProjectImportProgress(HarnessProjectImportPhase.COPYING))
        var total = 0L
        open().use { input -> Files.newOutputStream(archive).use { output ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > limits.maxTotalBytes) throw HarnessProjectImportException("IMPORT_TOO_LARGE")
                output.write(buffer, 0, count)
            }
        } }
        val content = stage.resolve("content")
        HarnessProjectImportCopier.extractZip(archive.toFile(), content, budget) { entries, bytes ->
            onProgress(HarnessProjectImportProgress(HarnessProjectImportPhase.EXTRACTING, entries, bytes))
        }
        HarnessProjectImportCopier.flattenSingleRoot(content)
    }

    suspend fun importFolder(
        title: String,
        root: HarnessProjectImportNode,
        onProgress: (HarnessProjectImportProgress) -> Unit,
    ): String = import(title, onProgress) { stage, _, budget ->
        val content = stage.resolve("content")
        HarnessProjectImportCopier.copyTree(root, content, budget) { entries, bytes ->
            onProgress(HarnessProjectImportProgress(HarnessProjectImportPhase.COPYING, entries, bytes))
        }
        content
    }

    suspend fun importGit(
        url: String,
        branch: String,
        onProgress: (HarnessProjectImportProgress) -> Unit,
    ): String {
        val safeUrl = HarnessProjectImportRules.validateGitUrl(url)
        val safeBranch = HarnessProjectImportRules.validateBranch(branch)
        val title = HarnessProjectImportRules.deriveTitle(safeUrl.substringBefore('?'))
        return import(title, onProgress) { stage, stageName, budget ->
            onProgress(HarnessProjectImportProgress(HarnessProjectImportPhase.CLONING))
            val guest = "/workspace/projects/$HARNESS_IMPORT_STAGING/$stageName/content"
            gitRunner.run(stageName, HarnessProjectImportRules.gitCloneArguments(safeUrl, safeBranch, guest))
            val content = stage.resolve("content")
            if (!Files.isDirectory(content, LinkOption.NOFOLLOW_LINKS)) throw HarnessProjectImportException("IMPORT_GIT_FAILED")
            HarnessProjectImportCopier.verifyTreeBounds(content, budget)
            content
        }
    }
}

/** Observable state of the per-runtime import, owned by the runtime scope rather than a dialog. */
data class HarnessProjectImportState(
    val progress: HarnessProjectImportProgress? = null,
    val errorCode: String? = null,
    val imported: HarnessWorkspaceEntity? = null,
)

/** Android entry point: wires the engine to the existing workspace repository and SAF. */
class HarnessProjectImporter private constructor(private val runtime: HarnessAppRuntime) {
    private val context: Context = runtime.applicationContext
    private val mutableState = kotlinx.coroutines.flow.MutableStateFlow(HarnessProjectImportState())
    val state: kotlinx.coroutines.flow.StateFlow<HarnessProjectImportState> = mutableState
    @Volatile private var job: kotlinx.coroutines.Job? = null
    private val engine = HarnessProjectImportEngine(
        projectsRoot = com.example.llamadroid.harness.runtime.HarnessRuntimeScope.projects(context).toPath(),
        existingTitles = { runtime.dao.workspaces().map { it.title } },
        register = { title ->
            val workspace = runtime.workspaces.createWorkspace(title)
            HarnessProjectImportRegistration(
                workspace.id, AgentLocalWorkspaceSupport.rootPathForProject(context, workspace.projectFolder).toPath())
        },
        unregister = { id -> runtime.dao.deleteUnreferencedWorkspace(id) },
        gitRunner = HarnessProotGitRunner(context),
    )

    /** Starts an import in the runtime scope; it survives rotation and dialog dismissal. */
    fun start(source: HarnessProjectImportSource) {
        synchronized(this) {
            if (job?.isActive == true) return
            mutableState.value = HarnessProjectImportState(progress = HarnessProjectImportProgress())
            job = runtime.scope.launch {
                try {
                    val project = import(source) { progress -> mutableState.value = HarnessProjectImportState(progress = progress) }
                    mutableState.value = HarnessProjectImportState(imported = project)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    mutableState.value = HarnessProjectImportState()
                    throw cancelled
                } catch (failure: Exception) {
                    mutableState.value = HarnessProjectImportState(
                        errorCode = (failure as? HarnessProjectImportException)?.code ?: "IMPORT_FAILED")
                }
            }
        }
    }

    /** The only way to stop a running import; cleanup runs non-cancellable in the engine. */
    fun cancel() { job?.cancel() }

    /** Clears a finished result or error after the UI has consumed it. */
    fun consume() { if (job?.isActive != true) mutableState.value = HarnessProjectImportState() }

    private suspend fun import(
        source: HarnessProjectImportSource,
        onProgress: (HarnessProjectImportProgress) -> Unit,
    ): HarnessWorkspaceEntity = withContext(Dispatchers.IO) {
        val id = when (source) {
            is HarnessProjectImportSource.Folder -> {
                val tree = DocumentFile.fromTreeUri(context, source.tree) ?: throw HarnessProjectImportException("IMPORT_SOURCE_UNREADABLE")
                engine.importFolder(HarnessProjectImportRules.deriveTitle(tree.name ?: source.displayName),
                    DocumentNode(context, tree), onProgress)
            }
            is HarnessProjectImportSource.Zip -> engine.importZip(HarnessProjectImportRules.deriveTitle(source.displayName), {
                context.contentResolver.openInputStream(source.uri) ?: throw HarnessProjectImportException("IMPORT_SOURCE_UNREADABLE")
            }, onProgress)
            is HarnessProjectImportSource.Git -> engine.importGit(source.url, source.branch, onProgress)
        }
        requireNotNull(runtime.dao.workspace(id)) { "IMPORT_PROJECT_MISSING" }
    }

    companion object {
        private val instances = java.util.concurrent.ConcurrentHashMap<String, HarnessProjectImporter>()
        fun get(runtime: HarnessAppRuntime): HarnessProjectImporter = instances.getOrPut(runtime.runtimeId) { HarnessProjectImporter(runtime) }
    }
}

private class DocumentNode(private val context: Context, private val document: DocumentFile) : HarnessProjectImportNode {
    override val name: String get() = document.name.orEmpty()
    override val isDirectory: Boolean get() = document.isDirectory
    override val length: Long get() = document.length()
    override fun children(): List<HarnessProjectImportNode> = document.listFiles().map { DocumentNode(context, it) }
    override fun open(): InputStream = context.contentResolver.openInputStream(document.uri)
        ?: throw HarnessProjectImportException("IMPORT_SOURCE_UNREADABLE")
}

/** File-backed source used by tests and any local-folder caller. Symlinks are reported, not followed. */
class HarnessFileImportNode(private val file: File) : HarnessProjectImportNode {
    override val name: String get() = file.name
    override val isDirectory: Boolean get() = Files.isDirectory(file.toPath(), LinkOption.NOFOLLOW_LINKS)
    override val isSymlink: Boolean get() = Files.isSymbolicLink(file.toPath())
    override val length: Long get() = file.length()
    override fun children(): List<HarnessProjectImportNode> = file.listFiles().orEmpty().sortedBy { it.name }.map { HarnessFileImportNode(it) }
    override fun open(): InputStream = file.inputStream()
}
