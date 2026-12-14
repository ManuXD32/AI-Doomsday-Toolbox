package com.example.llamadroid.util

import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/**
 * Minimal zip extractor for untrusted downloaded archives of flat model folders.
 *
 * Only regular files directly under `<folder>/` are accepted. Entries that escape the
 * destination (zip-slip: `..`, absolute paths, backslashes, nested paths), symlink-like
 * names or unknown model files are rejected, and every expected file must be present
 * with exactly its expected size.
 */
object SafeZipExtractor {
    class UnsafeArchiveException(message: String) : IOException(message)

    /**
     * Extracts [zip] into `<destRoot>/<folder>`. [expectedFiles] maps file name to exact size.
     * Extra files are accepted only when [isAllowedExtra] returns true (e.g. license texts).
     */
    fun extractFolder(
        zip: File,
        destRoot: File,
        folder: String,
        expectedFiles: Map<String, Long>,
        isAllowedExtra: (String) -> Boolean = { it.startsWith("LICENSE") }
    ) {
        val target = File(destRoot, folder)
        val canonicalRoot = destRoot.canonicalFile
        val canonicalTarget = target.canonicalFile
        if (canonicalTarget.parentFile != canonicalRoot) {
            throw UnsafeArchiveException("Unsafe folder name: $folder")
        }
        val seen = HashSet<String>()
        ZipFile(zip).use { zf ->
            val entries = zf.entries().toList()
            // Validate every entry before writing anything.
            for (entry in entries) {
                val name = entry.name
                if (entry.isDirectory) {
                    if (name != "$folder/") throw UnsafeArchiveException("Unexpected directory: $name")
                    continue
                }
                val fileName = flatFileName(name, folder)
                    ?: throw UnsafeArchiveException("Unsafe entry path: $name")
                if (fileName !in expectedFiles && !isAllowedExtra(fileName)) {
                    throw UnsafeArchiveException("Unexpected file: $fileName")
                }
                if (!seen.add(fileName)) throw UnsafeArchiveException("Duplicate entry: $fileName")
            }
            val missing = expectedFiles.keys - seen
            if (missing.isNotEmpty()) throw UnsafeArchiveException("Missing files: ${missing.joinToString()}")

            if (target.exists()) target.deleteRecursively()
            target.mkdirs()
            try {
                for (entry in entries) {
                    if (entry.isDirectory) continue
                    val fileName = flatFileName(entry.name, folder)!!
                    val out = File(target, fileName)
                    if (out.canonicalFile.parentFile != canonicalTarget) {
                        throw UnsafeArchiveException("Unsafe entry path: ${entry.name}")
                    }
                    zf.getInputStream(entry).use { input ->
                        out.outputStream().use { output -> input.copyTo(output) }
                    }
                    expectedFiles[fileName]?.let { expected ->
                        if (out.length() != expected) {
                            throw UnsafeArchiveException("Size mismatch for $fileName: ${out.length()} != $expected")
                        }
                    }
                }
            } catch (t: Throwable) {
                target.deleteRecursively()
                throw t
            }
        }
    }

    /** Returns the bare file name for `<folder>/<file>`, or null when the path is not that shape. */
    internal fun flatFileName(entryName: String, folder: String): String? {
        if (entryName.contains('\\') || entryName.startsWith("/")) return null
        val prefix = "$folder/"
        if (!entryName.startsWith(prefix)) return null
        val rest = entryName.substring(prefix.length)
        if (rest.isEmpty() || rest.contains('/') || rest == "." || rest == "..") return null
        return rest
    }
}
