package com.example.llamadroid.harness

import com.example.llamadroid.harness.runtime.HarnessPayload
import com.example.llamadroid.harness.runtime.HarnessPayloadMarker
import com.example.llamadroid.harness.runtime.HarnessRuntimeException
import com.example.llamadroid.harness.runtime.installHarnessPayload
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

/** Marker read, silent-upgrade gate, update success, rollback and crash recovery on temp dirs. */
class HarnessPayloadUpdaterTest {
    private lateinit var root: File
    private lateinit var rootfs: File
    private lateinit var dshHome: File
    private lateinit var archive: File
    private lateinit var payload: HarnessPayload
    private val install get() = File(rootfs, "opt/adt-harness")
    private val oldSha = "a".repeat(64)

    @Before
    fun setUp() {
        root = Files.createTempDirectory("harness-update").toFile()
        rootfs = File(root, "rootfs").apply { mkdirs() }
        dshHome = File(root, "agent_harness/dsh_home").apply { mkdirs() }
        File(dshHome, "sessions.v3").writeText("v3-data")
        archive = createArchive()
        payload = HarnessPayload(
            "0.2.2-rc.5", "9c2670d3bce5275e0d1610272958121af87787bb", "harness/payload.tar.xz",
            sha256(archive), listOf("/opt/adt-harness/bin/dsh"), "/"
        )
        writeOldInstall()
    }

    @After
    fun tearDown() { root.deleteRecursively() }

    private fun updater(source: () -> java.io.InputStream = { archive.inputStream() }) =
        HarnessPayloadUpdater(rootfs, dshHome, payload, source)

    private fun writeOldInstall() {
        File(install, "bin").mkdirs()
        File(install, "bin/dsh").writeText("old-payload")
        File(install, ".adt-harness-payload.json")
            .writeText("""{"version":"0.2.1","commit":"c","archiveSha256":"$oldSha"}""")
    }

    private fun leftovers() = rootfs.listFiles().orEmpty().filter { it.name.startsWith(".adt-harness-previous") }

    @Test
    fun markerReadAndNeedsUpdate() {
        assertEquals("0.2.1", HarnessPayloadMarker.read(install)?.version)
        assertTrue(HarnessPayloadMarker.needsUpdate(rootfs, payload))
        File(install, ".adt-harness-payload.json").writeText("not json")
        assertNull(HarnessPayloadMarker.read(install))
        assertFalse(HarnessPayloadMarker.needsUpdate(rootfs, payload))
        File(install, ".adt-harness-payload.json")
            .writeText("""{"version":"0.2.2-rc.5","archiveSha256":"${payload.archiveSha256}"}""")
        assertFalse(HarnessPayloadMarker.needsUpdate(rootfs, payload))
        assertFalse(HarnessPayloadMarker.needsUpdate(File(root, "empty"), payload))
    }

    @Test
    fun startPathRefusesSilentUpgradeAndFreshInstallStillWorks() {
        val failure = runCatching { installHarnessPayload(rootfs, payload, { archive.inputStream() }) }.exceptionOrNull()
        assertTrue(failure is HarnessRuntimeException)
        assertEquals("HARNESS_UPDATE_REQUIRED", (failure as HarnessRuntimeException).code)
        assertEquals("old-payload", File(install, "bin/dsh").readText())
        val fresh = File(root, "fresh").apply { mkdirs() }
        installHarnessPayload(fresh, payload, { archive.inputStream() })
        assertEquals("new-payload", File(fresh, "opt/adt-harness/bin/dsh").readText())
    }

    @Test
    fun updateSuccessKeepsBackupUntilCommitThenKeepsOneGeneration() {
        val older = File(root, "agent_harness/dsh_home.pre-0.1.0-1.${"b".repeat(8)}").apply { mkdirs() }
        val receipt = "r1"
        updater().begin(receipt, 1234L)
        assertEquals("new-payload", File(install, "bin/dsh").readText())
        assertEquals(payload.archiveSha256, HarnessPayloadMarker.read(install)?.archiveSha256)
        assertEquals("old-payload", File(updater().previousFor(receipt), "bin/dsh").readText())
        val backup = updater().backupFile(receipt)
        assertNotNull(backup)
        backup!!
        assertTrue(backup.name.startsWith("dsh_home.pre-0.2.1-1234."))
        assertEquals("v3-data", File(backup, "sessions.v3").readText())

        updater().commit(receipt)
        assertFalse(updater().previousFor(receipt).exists())
        assertFalse(older.exists())
        assertTrue(backup.isDirectory)
        assertEquals("v3-data", File(dshHome, "sessions.v3").readText())
    }

    @Test
    fun rollbackRestoresPayloadAndDshHome() {
        updater().begin("r2", 1L)
        File(dshHome, "sessions.v3").delete()
        File(dshHome, "sessions.v4").writeText("migrated")
        updater().rollback("r2")
        assertEquals("old-payload", File(install, "bin/dsh").readText())
        assertEquals(oldSha, HarnessPayloadMarker.read(install)?.archiveSha256)
        assertEquals("v3-data", File(dshHome, "sessions.v3").readText())
        assertFalse(File(dshHome, "sessions.v4").exists())
        assertNull(updater().backupFile("r2"))
        assertTrue(leftovers().isEmpty())
        updater().rollback("r2") // idempotent
        assertEquals("old-payload", File(install, "bin/dsh").readText())
    }

    @Test
    fun failedBeginLeavesTheOldInstallAndData() {
        val failure = runCatching {
            updater({ throw java.io.IOException("archive unavailable") }).begin("r3", 1L)
        }.exceptionOrNull()
        assertTrue(failure is java.io.IOException)
        assertEquals("old-payload", File(install, "bin/dsh").readText())
        assertEquals("v3-data", File(dshHome, "sessions.v3").readText())
        assertTrue(leftovers().isEmpty())
        assertTrue(File(root, "agent_harness").listFiles().orEmpty().none { it.name.startsWith("dsh_home.pre-") })
    }

    @Test
    fun crashAfterSwapBeforeMarkerIsRecoveredByRollback() {
        // Interrupted state: old tree parked, new tree in place without a marker, backup complete.
        val u = updater()
        File(root, "agent_harness/dsh_home.pre-0.2.1-9.r4").apply { mkdirs(); File(this, "sessions.v3").writeText("v3-data") }
        install.renameTo(u.previousFor("r4"))
        File(install, "bin").mkdirs()
        File(install, "bin/dsh").writeText("half-new")
        File(dshHome, "sessions.v3").writeText("changed")
        u.rollback("r4")
        assertEquals("old-payload", File(install, "bin/dsh").readText())
        assertEquals("v3-data", File(dshHome, "sessions.v3").readText())
    }

    @Test
    fun crashDuringBackupDropsThePartialCopyAndTouchesNothingElse() {
        File(root, "agent_harness/dsh_home.pre-0.2.1-9.r5.partial").apply { mkdirs(); File(this, "x").writeText("half") }
        updater().rollback("r5")
        assertFalse(File(root, "agent_harness/dsh_home.pre-0.2.1-9.r5.partial").exists())
        assertEquals("old-payload", File(install, "bin/dsh").readText())
        assertEquals("v3-data", File(dshHome, "sessions.v3").readText())
    }

    @Test
    fun commitCrashedAfterTheRenameFinishesTheDeletionAndKeepsDshHome() {
        updater().begin("r6", 5L)
        // Crash window: COMMITTED journalled, previous already renamed, deletion unfinished.
        assertTrue(updater().previousFor("r6").renameTo(updater().deletingFor("r6")))
        updater().commit("r6")
        assertFalse(updater().deletingFor("r6").exists())
        assertFalse(updater().previousFor("r6").exists())
        assertEquals("new-payload", File(install, "bin/dsh").readText())
        assertEquals("v3-data", File(dshHome, "sessions.v3").readText())
        assertNotNull(updater().backupFile("r6"))
        updater().commit("r6") // idempotent
    }

    @Test
    fun legacyHalfDeletedPreviousTreeIsFinishedWithoutTouchingTheNewInstall() {
        updater().begin("r7", 5L)
        // 1.00028 deleted the previous tree on the main thread and died half way.
        File(updater().previousFor("r7"), "bin/dsh").delete()
        File(dshHome, "sessions.v4").writeText("migrated by the new version")
        updater().commit("r7")
        assertFalse(updater().previousFor("r7").exists())
        assertEquals("new-payload", File(install, "bin/dsh").readText())
        assertEquals("migrated by the new version", File(dshHome, "sessions.v4").readText())
        assertEquals("v3-data", File(dshHome, "sessions.v3").readText())
    }

    @Test
    fun commitLeavesEveryOldTreeAloneWhenTheInstalledTreeIsIncomplete() {
        updater().begin("r8", 5L)
        File(install, "bin/dsh").delete()
        updater().commit("r8")
        assertEquals("old-payload", File(updater().previousFor("r8"), "bin/dsh").readText())
        assertNotNull(updater().backupFile("r8"))
        assertEquals("v3-data", File(dshHome, "sessions.v3").readText())
    }

    @Test
    fun rollbackSetsTheFailedDshHomeAsideInsteadOfDeletingItAndCommitSweepsIt() {
        updater().begin("r9", 5L)
        File(dshHome, "sessions.v4").writeText("written by a failed start")
        updater().rollback("r9")
        val aside = File(root, "agent_harness").listFiles().orEmpty().single { it.name.startsWith("dsh_home.failed-update-") }
        assertEquals("written by a failed start", File(aside, "sessions.v4").readText())
        assertEquals("v3-data", File(dshHome, "sessions.v3").readText())
        updater().begin("r10", 6L)
        updater().commit("r10")
        assertFalse(aside.exists())
    }

    @Test
    fun rollbackNeverReplacesTheInstallWithAnUnmarkedPreviousTree() {
        updater().begin("r11", 5L)
        File(updater().previousFor("r11"), ".adt-harness-payload.json").delete()
        updater().rollback("r11")
        assertEquals("new-payload", File(install, "bin/dsh").readText())
        assertTrue(updater().previousFor("r11").exists())
    }

    @Test
    fun versionOrderAcceptsOlderAndRejectsNewer() {
        val bundled = "0.2.2-rc.5"
        assertTrue(HarnessVersionOrder.isSameOrOlder("0.2.2-rc.5", bundled))
        assertTrue(HarnessVersionOrder.isSameOrOlder("0.2.2-rc.4", bundled))
        assertTrue(HarnessVersionOrder.isSameOrOlder("0.2.1", bundled))
        assertFalse(HarnessVersionOrder.isSameOrOlder("0.2.2", bundled))
        assertFalse(HarnessVersionOrder.isSameOrOlder("0.2.2-rc.10", bundled))
        assertFalse(HarnessVersionOrder.isSameOrOlder("0.3.0", bundled))
        assertFalse(HarnessVersionOrder.isSameOrOlder("../evil", bundled))
    }

    private fun createArchive(): File {
        val file = File(root, "payload.tar.xz")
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
