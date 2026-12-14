package com.example.llamadroid.onnx

import java.io.File

/**
 * Real on-disk size of an installed ONNX bundle. The stored `ModelEntity.sizeBytes` of
 * catalog installs can be the archive size, which differs from the extracted folder the
 * storage overview counts; the Installed card uses this so both agree.
 */
object OnnxInstalledSize {
    /** [path] is the bundle folder (or file); falls back to [storedBytes] when it is gone. */
    fun resolve(path: String?, storedBytes: Long, sizer: (File) -> Long = OnnxImportSupport::recursiveSize): Long {
        if (path.isNullOrBlank()) return storedBytes
        val target = File(path)
        if (!target.exists()) return storedBytes
        return sizer(target).takeIf { it > 0L } ?: storedBytes
    }
}
