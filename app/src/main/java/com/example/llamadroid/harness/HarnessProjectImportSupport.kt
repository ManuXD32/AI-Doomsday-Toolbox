package com.example.llamadroid.harness

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.apache.commons.compress.archivers.zip.ZipFile
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes

/** Stable, non-sensitive failure code for project imports. The message is never user content. */
class HarnessProjectImportException(val code: String) : Exception(code)

/** Bounds shared by folder, zip and clone imports. They mirror the rootfs archive budget. */
data class HarnessProjectImportLimits(
    val maxEntries: Int = 10_000,
    val maxTotalBytes: Long = 256L * 1024 * 1024,
    val maxFileBytes: Long = 64L * 1024 * 1024,
    val maxDepth: Int = 48,
)

/** Counts entries and bytes and throws once any bound is exceeded. */
class HarnessProjectImportBudget(private val limits: HarnessProjectImportLimits = HarnessProjectImportLimits()) {
    var entries = 0
        private set
    var bytes = 0L
        private set

    fun entry(depth: Int) {
        if (depth > limits.maxDepth) throw HarnessProjectImportException("IMPORT_TOO_DEEP")
        entries++
        if (entries > limits.maxEntries) throw HarnessProjectImportException("IMPORT_TOO_MANY_ENTRIES")
    }

    fun declaredFile(size: Long) {
        if (size > limits.maxFileBytes) throw HarnessProjectImportException("IMPORT_FILE_TOO_LARGE")
    }

    fun addBytes(count: Long, fileBytesSoFar: Long) {
        bytes += count
        if (fileBytesSoFar > limits.maxFileBytes) throw HarnessProjectImportException("IMPORT_FILE_TOO_LARGE")
        if (bytes > limits.maxTotalBytes) throw HarnessProjectImportException("IMPORT_TOO_LARGE")
    }
}

/** Source tree abstraction so Storage Access Framework trees and plain files share one copier. */
interface HarnessProjectImportNode {
    val name: String
    val isDirectory: Boolean
    val isSymlink: Boolean get() = false
    val length: Long
    fun children(): List<HarnessProjectImportNode>
    fun open(): InputStream
}

object HarnessProjectImportRules {
    private val branchPattern = Regex("[A-Za-z0-9._/-]{1,200}")
    private val hostPattern = Regex("[A-Za-z0-9]([A-Za-z0-9.-]{0,251}[A-Za-z0-9])?")

    /** Accepts only a credential-free https URL. Returns the normalized string. */
    fun validateGitUrl(raw: String): String {
        val value = raw.trim()
        if (value.isEmpty() || value.length > 2048) throw HarnessProjectImportException("IMPORT_URL_INVALID")
        if (value.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) throw HarnessProjectImportException("IMPORT_URL_INVALID")
        if (value.startsWith("-")) throw HarnessProjectImportException("IMPORT_URL_INVALID")
        val uri = try { URI(value) } catch (_: Exception) { throw HarnessProjectImportException("IMPORT_URL_INVALID") }
        if (!"https".equals(uri.scheme, ignoreCase = true)) throw HarnessProjectImportException("IMPORT_URL_SCHEME")
        if (uri.rawUserInfo != null || value.substringAfter("://").substringBefore('/').contains('@')) {
            throw HarnessProjectImportException("IMPORT_URL_CREDENTIALS")
        }
        val host = uri.host ?: throw HarnessProjectImportException("IMPORT_URL_INVALID")
        if (!hostPattern.matches(host)) throw HarnessProjectImportException("IMPORT_URL_INVALID")
        if (uri.rawFragment != null) throw HarnessProjectImportException("IMPORT_URL_INVALID")
        return value
    }

    /** Blank means the remote default branch. Names must not look like an option. */
    fun validateBranch(raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        if (value.startsWith("-") || value.startsWith("/") || value.endsWith("/") || value.endsWith(".lock") ||
            value.contains("..") || value.contains("//") || !branchPattern.matches(value)
        ) throw HarnessProjectImportException("IMPORT_BRANCH_INVALID")
        return value
    }

    /**
     * Argument list (never a shell string) for a shallow, hook-free, submodule-free clone.
     * Templates are disabled so no hook scripts are copied into the new repository.
     */
    fun gitCloneArguments(url: String, branch: String?, destinationGuest: String): List<String> {
        val safeUrl = validateGitUrl(url)
        val safeBranch = branch?.let { validateBranch(it) }
        require(destinationGuest.startsWith("/") && !destinationGuest.contains("..")) { "IMPORT_DESTINATION_INVALID" }
        val args = mutableListOf(
            "/usr/bin/git",
            "-c", "core.hooksPath=/dev/null",
            "-c", "core.fsmonitor=false",
            "-c", "credential.helper=",
            "-c", "protocol.allow=never",
            "-c", "protocol.https.allow=always",
            "-c", "http.followRedirects=initial",
            "clone",
            "--depth", "1",
            "--single-branch",
            "--no-tags",
            "--no-recurse-submodules",
            "--template=",
        )
        if (safeBranch != null) args += listOf("--branch", safeBranch)
        args += listOf("--", safeUrl, destinationGuest)
        return args
    }

    /** Display name derived from a file, folder or repository name. */
    fun deriveTitle(source: String): String {
        val last = source.trim().trimEnd('/').substringAfterLast('/').substringAfterLast('\\')
        val stem = last.removeSuffix(".git").removeSuffix(".zip").removeSuffix(".ZIP")
        val clean = stem.filter { !it.isISOControl() }.trim().take(80)
        return clean.ifBlank { "Imported project" }
    }

    /** Returns [base], or the first free "base (n)" so an import never reuses a project name. */
    fun uniqueTitle(base: String, existing: Collection<String>): String {
        val taken = existing.map { it.trim().lowercase() }.toSet()
        if (base.trim().lowercase() !in taken) return base
        var index = 2
        while ("$base ($index)".lowercase() in taken) index++
        return "$base ($index)"
    }

    internal fun safeSegment(name: String): String {
        if (name.isBlank() || name == "." || name == ".." || name.any { it == '/' || it == '\\' || it == '\u0000' }) {
            throw HarnessProjectImportException("IMPORT_PATH_UNSAFE")
        }
        return name
    }

    /** Validates a zip entry name and returns its normalized segments. */
    internal fun safeZipSegments(raw: String): List<String> {
        if (raw.isEmpty() || raw.contains('\u0000') || raw.contains('\\')) throw HarnessProjectImportException("IMPORT_PATH_UNSAFE")
        if (raw.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(raw)) throw HarnessProjectImportException("IMPORT_PATH_UNSAFE")
        val segments = raw.trimEnd('/').split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) throw HarnessProjectImportException("IMPORT_PATH_UNSAFE")
        return segments
    }
}

/** Copy/extract primitives writing only below a caller-owned staging directory. */
object HarnessProjectImportCopier {
    private const val BUFFER = 16 * 1024

    /** Copies [source] children into [destination]; symlinks are rejected, never followed. */
    suspend fun copyTree(
        source: HarnessProjectImportNode,
        destination: Path,
        budget: HarnessProjectImportBudget,
        onProgress: (entries: Int, bytes: Long) -> Unit = { _, _ -> },
    ) {
        Files.createDirectories(destination)
        copyChildren(source, destination, 1, budget, onProgress)
    }

    private suspend fun copyChildren(
        node: HarnessProjectImportNode,
        destination: Path,
        depth: Int,
        budget: HarnessProjectImportBudget,
        onProgress: (Int, Long) -> Unit,
    ) {
        for (child in node.children()) {
            currentCoroutineContext().ensureActive()
            val name = HarnessProjectImportRules.safeSegment(child.name)
            if (child.isSymlink) throw HarnessProjectImportException("IMPORT_SYMLINK_FORBIDDEN")
            budget.entry(depth)
            val target = destination.resolve(name)
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw HarnessProjectImportException("IMPORT_DUPLICATE_ENTRY")
            if (child.isDirectory) {
                Files.createDirectory(target)
                copyChildren(child, target, depth + 1, budget, onProgress)
            } else {
                budget.declaredFile(child.length)
                var written = 0L
                child.open().use { input -> Files.newOutputStream(target).use { output ->
                    val buffer = ByteArray(BUFFER)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        written += count
                        budget.addBytes(count.toLong(), written)
                        output.write(buffer, 0, count)
                    }
                } }
                onProgress(budget.entries, budget.bytes)
            }
        }
    }

    /**
     * Extracts a seekable zip. Rejects traversal, absolute paths, drive letters, backslashes,
     * symlinks and anything over the bounds; actual bytes are counted, not just declared sizes.
     */
    suspend fun extractZip(
        zipFile: java.io.File,
        destination: Path,
        budget: HarnessProjectImportBudget,
        onProgress: (entries: Int, bytes: Long) -> Unit = { _, _ -> },
    ) {
        Files.createDirectories(destination)
        val root = destination.toAbsolutePath().normalize()
        try {
            ZipFile.builder().setFile(zipFile).get().use { zip ->
                val entries = zip.entries
                while (entries.hasMoreElements()) {
                    currentCoroutineContext().ensureActive()
                    val entry = entries.nextElement()
                    val segments = HarnessProjectImportRules.safeZipSegments(entry.name)
                    if (entry.isUnixSymlink) throw HarnessProjectImportException("IMPORT_SYMLINK_FORBIDDEN")
                    val mode = entry.unixMode and 0xF000
                    if (!entry.isDirectory && mode != 0 && mode != 0x8000) throw HarnessProjectImportException("IMPORT_SPECIAL_ENTRY")
                    budget.entry(segments.size)
                    val target = segments.fold(root) { path, segment -> path.resolve(segment) }.normalize()
                    if (!target.startsWith(root) || target == root) throw HarnessProjectImportException("IMPORT_PATH_UNSAFE")
                    if (entry.isDirectory) {
                        Files.createDirectories(target)
                        continue
                    }
                    if (entry.size >= 0) budget.declaredFile(entry.size)
                    if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw HarnessProjectImportException("IMPORT_DUPLICATE_ENTRY")
                    Files.createDirectories(target.parent)
                    var written = 0L
                    zip.getInputStream(entry).use { input -> Files.newOutputStream(target).use { output ->
                        val buffer = ByteArray(BUFFER)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            written += count
                            budget.addBytes(count.toLong(), written)
                            output.write(buffer, 0, count)
                        }
                    } }
                    onProgress(budget.entries, budget.bytes)
                }
            }
        } catch (error: HarnessProjectImportException) {
            throw error
        } catch (error: java.util.concurrent.CancellationException) {
            throw error
        } catch (_: IOException) {
            throw HarnessProjectImportException("IMPORT_ZIP_INVALID")
        }
    }

    /** Bounds a finished tree (for example a clone) without following links. */
    fun verifyTreeBounds(root: Path, budget: HarnessProjectImportBudget) {
        val rootDepth = root.nameCount
        Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (dir != root) budget.entry(dir.nameCount - rootDepth)
                return FileVisitResult.CONTINUE
            }
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                budget.entry(file.nameCount - rootDepth)
                if (attrs.isRegularFile) { budget.declaredFile(attrs.size()); budget.addBytes(attrs.size(), attrs.size()) }
                return FileVisitResult.CONTINUE
            }
        })
    }

    /** A zip with exactly one top-level directory is promoted so the project is not nested. */
    fun flattenSingleRoot(directory: Path): Path {
        val children = Files.newDirectoryStream(directory).use { it.toList() }
        val only = children.singleOrNull() ?: return directory
        return if (Files.isDirectory(only, LinkOption.NOFOLLOW_LINKS)) only else directory
    }

    /** Recursive no-follow delete; never throws so cleanup can run in finally blocks. */
    fun deleteQuietly(path: Path) {
        runCatching {
            if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
            Files.walkFileTree(path, object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    runCatching { Files.deleteIfExists(file) }
                    return FileVisitResult.CONTINUE
                }
                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = FileVisitResult.CONTINUE
                override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                    runCatching { Files.deleteIfExists(dir) }
                    return FileVisitResult.CONTINUE
                }
            })
        }
    }

    /** Moves [content] to [target] (must not exist, same filesystem) without overwriting. */
    fun moveIntoPlace(content: Path, target: Path) {
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw HarnessProjectImportException("IMPORT_TARGET_EXISTS")
        try {
            Files.move(content, target, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(content, target)
        }
    }
}
