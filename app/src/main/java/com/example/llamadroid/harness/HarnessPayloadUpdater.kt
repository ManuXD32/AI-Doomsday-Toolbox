package com.example.llamadroid.harness

import com.example.llamadroid.harness.runtime.HarnessInstalledPayload
import com.example.llamadroid.harness.runtime.HarnessPayload
import com.example.llamadroid.harness.runtime.HarnessPayloadCancellation
import com.example.llamadroid.harness.runtime.HarnessPayloadMarker
import com.example.llamadroid.harness.runtime.installHarnessPayload
import java.io.File
import java.io.InputStream
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes

/**
 * Filesystem half of the one-click Harness update. It is Android-free so tests can drive it with
 * temporary directories. The caller must have quiesced the runtime and owns the journal receipt.
 *
 * Layout, all keyed by the receipt id so a crash can be recovered deterministically:
 *  - previous payload: `<rootfs>/.adt-harness-previous-update-<id>`
 *  - DSH_HOME backup:  `<dsh_home parent>/dsh_home.pre-<version>-<ts>.<id>` (written as `.partial` first)
 */
internal class HarnessPayloadUpdater(
    private val rootfs: File,
    private val dshHome: File,
    private val payload: HarnessPayload,
    private val archiveSource: () -> InputStream,
) {
    private val install get() = File(rootfs, payload.installGuestPath.removePrefix("/"))
    private val backupParent: File get() = dshHome.absoluteFile.parentFile!!

    fun installed(): HarnessInstalledPayload? = HarnessPayloadMarker.read(install)

    fun needsUpdate(): Boolean = HarnessPayloadMarker.needsUpdate(rootfs, payload)

    /** Backs up DSH_HOME and swaps the payload, keeping the old tree. Rolls back by itself on failure. */
    fun begin(
        receiptId: String, now: Long,
        cancellation: HarnessPayloadCancellation = HarnessPayloadCancellation.NONE,
        onPhase: (String) -> Unit = {},
    ) {
        val from = requireNotNull(installed()) { "HARNESS_UPDATE_NOT_NEEDED" }
        try {
            onPhase("UPDATE_BACKUP")
            backupHome(receiptId, from.version, now)
            onPhase("UPDATE_INSTALL")
            installHarnessPayload(
                rootfs, payload, archiveSource, cancellation,
                allowReplace = true, keepPrevious = previousFor(receiptId)
            )
        } catch (error: Throwable) {
            runCatching { rollback(receiptId) }
            throw error
        }
    }

    /** True when the installed payload has a marker and its entrypoint, i.e. the new tree is complete. */
    fun installIsComplete(): Boolean = installed() != null &&
        File(rootfs, payload.command.first().removePrefix("/")).isFile

    /**
     * The new payload ran healthy: drop the previous tree and older DSH_HOME backups. Idempotent and
     * crash safe: the previous tree is renamed to a `.deleting-` name first, so a half-deleted tree
     * is never mistaken for a payload. Nothing happens unless the installed tree is complete, and
     * the current DSH_HOME and the backup of this receipt are never touched.
     */
    fun commit(receiptId: String) {
        val previous = previousFor(receiptId)
        val deleting = deletingFor(receiptId)
        if (!installIsComplete()) {
            // Leave every old tree alone: the previous payload may be the only complete one.
            return
        }
        if (Files.exists(previous.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            if (Files.exists(deleting.toPath(), LinkOption.NOFOLLOW_LINKS)) HarnessInstallationFiles.deleteTree(previous)
            else Files.move(previous.toPath(), deleting.toPath(), StandardCopyOption.ATOMIC_MOVE)
        }
        HarnessInstallationFiles.deleteTree(deleting)
        backupParent.listFiles().orEmpty()
            .filter {
                (it.name.startsWith(BACKUP_PREFIX) && !it.name.endsWith(".$receiptId")) ||
                    it.name.startsWith(ASIDE_PREFIX)
            }
            .forEach { HarnessInstallationFiles.deleteTree(it) }
    }

    /**
     * Idempotent: restores the previous payload and DSH_HOME, whatever step was interrupted. Only for
     * a new version that never ran. The replaced trees are moved aside, never deleted in place, and
     * the previous payload is only restored when it still carries a valid marker.
     */
    fun rollback(receiptId: String) {
        partialFile(receiptId)?.let(HarnessInstallationFiles::deleteTree)
        val previous = previousFor(receiptId)
        if (Files.exists(previous.toPath(), LinkOption.NOFOLLOW_LINKS) && HarnessPayloadMarker.read(previous) != null) {
            val discard = File(rootfs, ".adt-harness-discard-$receiptId")
            HarnessInstallationFiles.deleteTree(discard)
            if (Files.exists(install.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                Files.move(install.toPath(), discard.toPath(), StandardCopyOption.ATOMIC_MOVE)
            }
            Files.move(previous.toPath(), install.toPath(), StandardCopyOption.ATOMIC_MOVE)
            HarnessInstallationFiles.deleteTree(discard)
        }
        val backup = backupFile(receiptId)
        if (backup != null) {
            if (Files.exists(dshHome.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                val aside = File(backupParent, "$ASIDE_PREFIX$receiptId-${System.nanoTime()}")
                Files.move(dshHome.toPath(), aside.toPath(), StandardCopyOption.ATOMIC_MOVE)
            }
            Files.move(backup.toPath(), dshHome.toPath(), StandardCopyOption.ATOMIC_MOVE)
        }
    }

    internal fun previousFor(receiptId: String) = File(rootfs, ".adt-harness-previous-update-$receiptId")

    internal fun deletingFor(receiptId: String) = File(rootfs, ".adt-harness-deleting-$receiptId")

    internal fun backupFile(receiptId: String): File? = backupParent.listFiles().orEmpty()
        .firstOrNull { it.name.startsWith(BACKUP_PREFIX) && it.name.endsWith(".$receiptId") }

    private fun partialFile(receiptId: String): File? = backupParent.listFiles().orEmpty()
        .firstOrNull { it.name.startsWith(BACKUP_PREFIX) && it.name.endsWith(partialSuffix(receiptId)) }

    private fun partialSuffix(receiptId: String) = ".$receiptId.partial"

    private fun backupHome(receiptId: String, version: String, now: Long) {
        if (!dshHome.isDirectory) return
        val safeVersion = version.replace(Regex("[^A-Za-z0-9.-]"), "_").take(40)
        val finalName = "$BACKUP_PREFIX$safeVersion-$now.$receiptId"
        val partial = File(backupParent, "$finalName.partial")
        HarnessInstallationFiles.deleteTree(partial)
        copyTree(dshHome.toPath(), partial.toPath())
        Files.move(partial.toPath(), File(backupParent, finalName).toPath(), StandardCopyOption.ATOMIC_MOVE)
    }

    private fun copyTree(source: Path, target: Path) {
        Files.walkFileTree(source, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.createDirectories(target.resolve(source.relativize(dir).toString()))
                return FileVisitResult.CONTINUE
            }
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                // Symlinks are copied as links, never followed out of DSH_HOME.
                Files.copy(
                    file, target.resolve(source.relativize(file).toString()),
                    LinkOption.NOFOLLOW_LINKS, StandardCopyOption.COPY_ATTRIBUTES
                )
                return FileVisitResult.CONTINUE
            }
        })
    }

    private companion object {
        const val BACKUP_PREFIX = "dsh_home.pre-"
        /** DSH_HOME of a failed update that was set aside before the backup was restored. */
        const val ASIDE_PREFIX = "dsh_home.failed-update-"
    }
}

/** Minimal version ordering for payload versions such as `0.2.2-rc.5` (a pre-release sorts below its release). */
internal object HarnessVersionOrder {
    private val valid = Regex("[0-9A-Za-z.+-]{1,40}")

    fun isSameOrOlder(candidate: String, bundled: String): Boolean =
        valid.matches(candidate) && compare(candidate, bundled) <= 0

    fun compare(a: String, b: String): Int {
        val (coreA, preA) = split(a)
        val (coreB, preB) = split(b)
        compareTokens(coreA, coreB).let { if (it != 0) return it }
        if (preA.isEmpty() || preB.isEmpty()) return preB.size.compareTo(preA.size)
        return compareTokens(preA, preB)
    }

    private fun split(version: String): Pair<List<String>, List<String>> {
        val core = version.substringBefore('+').substringBefore('-')
        val pre = version.substringBefore('+').substringAfter('-', "")
        return core.split('.').filter { it.isNotEmpty() } to pre.split('.').filter { it.isNotEmpty() }
    }

    private fun compareTokens(a: List<String>, b: List<String>): Int {
        for (index in 0 until maxOf(a.size, b.size)) {
            val left = a.getOrNull(index) ?: return -1
            val right = b.getOrNull(index) ?: return 1
            val numeric = left.toLongOrNull() to right.toLongOrNull()
            val order = if (numeric.first != null && numeric.second != null) numeric.first!!.compareTo(numeric.second!!)
                else left.compareTo(right)
            if (order != 0) return order
        }
        return 0
    }
}
