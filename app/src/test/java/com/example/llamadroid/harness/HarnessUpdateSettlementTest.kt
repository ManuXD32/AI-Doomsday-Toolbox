package com.example.llamadroid.harness

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.data.proot.AgentProotEnvironmentPaths
import com.example.llamadroid.harness.runtime.HarnessEnvironmentPaths
import com.example.llamadroid.harness.runtime.HarnessPayload
import com.example.llamadroid.harness.runtime.HarnessRuntimePaths
import com.example.llamadroid.harness.runtime.HarnessRuntimeScope
import com.example.llamadroid.service.AgentForegroundService
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest

/** Update receipts left by a killed app: never FAILED/Retry, settled by committing, never rolled back. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], shadows = [
    HarnessDirectorySyncShadow::class, HarnessDirectorySyncShadow.CloseBridge::class,
])
class HarnessUpdateSettlementTest {
    @get:Rule val temporary = TemporaryFolder()
    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var manager: HarnessInstallationManager
    private lateinit var files: HarnessInstallationFiles
    private lateinit var payload: HarnessPayload
    private lateinit var archive: File
    private val oldSha = "a".repeat(64)
    @Volatile private var beforeArchive: () -> Unit = {}

    @Before fun setUp() = runBlocking {
        HarnessDirectorySyncShadow.resetCounts()
        val storage = temporary.newFolder("files")
        val cache = temporary.newFolder("cache")
        val databases = temporary.newFolder("databases")
        context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir() = storage
            override fun getCacheDir() = cache
            override fun getDatabasePath(name: String) = File(databases, name)
            override fun startForegroundService(service: Intent): ComponentName =
                ComponentName(packageName, AgentForegroundService::class.java.name)
        }
        archive = createArchive()
        payload = HarnessPayload("0.2.2-rc.5", "9c2670d3bce5275e0d1610272958121af87787bb", "harness/payload.tar.xz", sha256(archive),
            listOf("/opt/adt-harness/bin/dsh"), "/")
        AppDatabase.closeInstance()
        database = AppDatabase.getDatabase(context)
        files = newFiles()
        manager = HarnessInstallationManager(context, database, files)
        manager.ready()
    }

    @After fun tearDown() = runBlocking {
        if (::manager.isInitialized) {
            manager.scope.cancel()
            manager.scope.coroutineContext[Job]?.join()
        }
        AppDatabase.closeInstance()
    }

    private fun newFiles() = HarnessInstallationFiles(context,
        prepareStage = { captured, stageId, progress ->
            progress("ROOTFS_EXTRACT")
            val scoped = HarnessRuntimeScope.context(captured, stageId)
            val root = AgentProotEnvironmentPaths.rootfs(captured, stageId).apply { mkdirs() }
            root.resolve("etc").mkdirs()
            root.resolve("etc/os-release").writeText("ID=debian")
            root.resolve(".adt-environment.json").writeText(JSONObject().put("environmentId", stageId).toString())
            val runtime = HarnessRuntimePaths.runtimeRoot(captured, stageId).apply { mkdirs() }
            HarnessEnvironmentPaths(stageId, root, HarnessRuntimePaths.projects(scoped).apply { mkdirs() },
                HarnessRuntimePaths.harnessHome(scoped).apply { mkdirs() },
                runtime.resolve("tmp").apply { mkdirs() }, runtime.resolve("run").apply { mkdirs() },
                runtime.resolve("resolv.conf"))
        },
        updaterFactory = { ctx, runtimeId ->
            HarnessPayloadUpdater(AgentProotEnvironmentPaths.rootfs(ctx, runtimeId),
                HarnessRuntimePaths.harnessHome(HarnessRuntimeScope.context(ctx, runtimeId)),
                payload, { beforeArchive(); archive.inputStream() })
        })

    private fun rootfs(id: String) = AgentProotEnvironmentPaths.rootfs(context, id)
    private fun dshHome(id: String) = HarnessRuntimePaths.harnessHome(HarnessRuntimeScope.context(context, id))

    /** A runtime whose payload was swapped to [payload] with the old tree parked as the receipt's previous. */
    private suspend fun swapped(modern: Boolean, halfDeletedPrevious: Boolean = false): Pair<String, HarnessInstallationReceipt> {
        val id = manager.create("Updated")
        val updater = files.updater(id)
        val install = File(rootfs(id), "opt/adt-harness").apply { File(this, "bin").mkdirs() }
        File(install, "bin/dsh").writeText("old")
        File(install, ".adt-harness-payload.json").writeText("""{"version":"0.2.1","archiveSha256":"$oldSha"}""")
        dshHome(id).mkdirs()
        File(dshHome(id), "sessions").writeText("old data")
        val base = files.journal.new(id, "UPDATE")
        updater.begin(base.id, 1L)
        if (halfDeletedPrevious) File(updater.previousFor(base.id), "bin/dsh").delete()
        File(dshHome(id), "sessions").writeText("data written by the new version")
        val receipt = base.copy(phase = "FILES_READY", modernUpdate = modern).also(files.journal::write)
        return id to receipt
    }

    @Test fun leftoverSwappedReceiptIsNotFailedAndRetryDoesNotRollBackIt() = runBlocking {
        val (id, receipt) = swapped(modern = false)
        manager.scope.cancel(); AppDatabase.closeInstance(); database = AppDatabase.getDatabase(context)
        files = newFiles()
        manager = HarnessInstallationManager(context, database, files)
        manager.ready()
        assertEquals("IDLE", manager.operation.value.phase)
        manager.requireAvailable(id)
        runCatching { manager.retry() }
        assertEquals("FILES_READY", files.journal.pending().single().phase)
        assertEquals("data written by the new version", File(dshHome(id), "sessions").readText())
        assertEquals("new-payload", File(rootfs(id), "opt/adt-harness/bin/dsh").readText())
        assertTrue(files.updater(id).previousFor(receipt.id).exists())
    }

    @Test fun committedReceiptIsFinishedSilentlyAtLaunch() = runBlocking {
        val (id, receipt) = swapped(modern = true)
        files.journal.write(receipt.copy(phase = "COMMITTED"))
        manager.scope.cancel(); AppDatabase.closeInstance(); database = AppDatabase.getDatabase(context)
        files = newFiles()
        manager = HarnessInstallationManager(context, database, files)
        manager.ready()
        assertEquals("IDLE", manager.operation.value.phase)
        withTimeout(30_000) { while (files.journal.pending().isNotEmpty()) kotlinx.coroutines.delay(20) }
        assertFalse(files.updater(id).previousFor(receipt.id).exists())
        assertEquals("data written by the new version", File(dshHome(id), "sessions").readText())
    }

    @Test fun killBeforeCommittedKeepsThePreviousTreeUntilCommit() = runBlocking {
        val (id, receipt) = swapped(modern = true)
        // Killed while the receipt still says FILES_READY: nothing was deleted yet.
        assertTrue(files.updater(id).previousFor(receipt.id).exists())
        manager.commitUpdate(receipt)
        assertTrue(files.journal.pending().isEmpty())
        assertFalse(files.updater(id).previousFor(receipt.id).exists())
        assertEquals("new-payload", File(rootfs(id), "opt/adt-harness/bin/dsh").readText())
    }

    @Test fun legacyHalfDeletedReceiptIsSettledByDeleteAndNeverRolledBack() = runBlocking {
        val (id, receipt) = swapped(modern = false, halfDeletedPrevious = true)
        manager.delete(id) // must not refuse with HARNESS_OPERATION_INTERRUPTED
        assertNull(database.harnessInstallationDao().getById(id))
        assertTrue(files.journal.pending().isEmpty())
        assertFalse(files.updater(id).previousFor(receipt.id).exists())
    }

    @Test fun legacyReceiptCannotBeRolledBackEvenWhenAskedTo() = runBlocking {
        val (id, receipt) = swapped(modern = false, halfDeletedPrevious = true)
        // Payload still intact, DSH_HOME holds the new version's data: nothing may be restored.
        runCatching { manager.retry() }
        assertEquals("FILES_READY", files.journal.pending().single().phase)
        assertEquals("data written by the new version", File(dshHome(id), "sessions").readText())
        assertEquals("new-payload", File(rootfs(id), "opt/adt-harness/bin/dsh").readText())
        assertEquals(receipt.id, files.journal.pending().single().id)
    }

    @Test fun updateRunsInTheManagerScopeAndFailedStartRollsBack() = runBlocking {
        withTimeout(60_000) {
            val id = manager.create("Fresh")
            val install = File(rootfs(id), "opt/adt-harness").apply { File(this, "bin").mkdirs() }
            File(install, "bin/dsh").writeText("old")
            File(install, ".adt-harness-payload.json").writeText("""{"version":"0.2.1","archiveSha256":"$oldSha"}""")
            dshHome(id).mkdirs()
            File(dshHome(id), "sessions").writeText("old data")
            // The runtime cannot start in a unit test, so verification fails and the update rolls back.
            val failure = runCatching { manager.update(id) }.exceptionOrNull()
            assertEquals("HARNESS_UPDATE_FAILED", failure?.message)
            assertFalse(manager.operation.value.busy)
            assertEquals("FAILED", manager.operation.value.phase)
            assertEquals("old", File(install, "bin/dsh").readText())
            assertEquals("old data", File(dshHome(id), "sessions").readText())
            assertTrue(files.journal.pending().isEmpty())
        }
    }

    private fun restartManager() {
        manager.scope.cancel(); AppDatabase.closeInstance(); database = AppDatabase.getDatabase(context)
        files = newFiles()
        manager = HarnessInstallationManager(context, database, files)
    }

    @Test fun killBetweenFilesReadyAndMarkReadyDoesNotBreakTheRuntime() = runBlocking {
        val (id, _) = swapped(modern = true)
        val dao = database.harnessInstallationDao()
        dao.update(requireNotNull(dao.getById(id)).copy(status = "UPDATING"))
        restartManager()
        manager.ready()
        assertEquals("READY", dao.getById(id)?.status)
        assertEquals("IDLE", manager.operation.value.phase)
        assertEquals("FILES_READY", files.journal.pending().single().phase)
    }

    @Test fun committedReceiptDoesNotBlockStartOrReady() = runBlocking {
        val (id, receipt) = swapped(modern = true)
        files.journal.write(receipt.copy(phase = "COMMITTED"))
        restartManager()
        withTimeout(30_000) { manager.ready() }
        manager.requireAvailable(id)
        manager.withFiles(id) { }
        withTimeout(30_000) { while (files.journal.pending().isNotEmpty()) kotlinx.coroutines.delay(20) }
    }

    @Test fun retryAfterAFailedUpdateVerifiesAgainAndCommits() = runBlocking {
        val (id, receipt) = swapped(modern = true)
        manager.verificationOverride = { true }
        manager.retry()
        assertTrue(files.journal.pending().isEmpty())
        assertFalse(files.updater(id).previousFor(receipt.id).exists())
        assertEquals("COMPLETE", manager.operation.value.phase)
        assertEquals("data written by the new version", File(dshHome(id), "sessions").readText())
    }

    @Test fun cancellingTheCallerOfUpdateStillCompletesIt() = runBlocking {
        withTimeout(60_000) {
            val id = manager.create("Cancel")
            val install = File(rootfs(id), "opt/adt-harness").apply { File(this, "bin").mkdirs() }
            File(install, "bin/dsh").writeText("old")
            File(install, ".adt-harness-payload.json").writeText("""{"version":"0.2.1","archiveSha256":"$oldSha"}""")
            dshHome(id).mkdirs()
            val entered = java.util.concurrent.CountDownLatch(1)
            val release = java.util.concurrent.CountDownLatch(1)
            beforeArchive = { entered.countDown(); release.await() }
            manager.verificationOverride = { true }
            val caller = launch(kotlinx.coroutines.Dispatchers.Default) { manager.update(id) }
            while (entered.count > 0L) kotlinx.coroutines.delay(10)
            caller.cancel()
            caller.join()
            release.countDown()
            while (manager.operation.value.phase != "COMPLETE" || files.journal.pending().isNotEmpty()) kotlinx.coroutines.delay(20)
            assertEquals("new-payload", File(install, "bin/dsh").readText())
            assertFalse(manager.operation.value.busy)
        }
    }

    private fun createArchive(): File {
        val file = File(temporary.newFolder("archive"), "payload.tar.xz")
        val bytes = "new-payload".toByteArray()
        XZCompressorOutputStream(file.outputStream()).use { compressed ->
            TarArchiveOutputStream(compressed).use { tar ->
                tar.putArchiveEntry(TarArchiveEntry("opt/adt-harness/bin/dsh").apply { size = bytes.size.toLong() })
                tar.write(bytes)
                tar.closeArchiveEntry()
                tar.finish()
            }
        }
        return file
    }

    private fun sha256(file: File): String = MessageDigest.getInstance("SHA-256")
        .digest(file.readBytes()).joinToString("") { "%02x".format(it) }
}
