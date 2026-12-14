package com.example.llamadroid.data.model.library

import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Carries a discard-cleanup failure from the download service to the awaiting repository call. */
internal object ModelArtifactDiscardFailures {
    private val failures = ConcurrentHashMap<String, ModelLibraryException>()

    fun clear(pendingArtifactId: String) { failures.remove(pendingArtifactId) }

    fun record(pendingArtifactId: String, failure: Throwable) {
        failures[pendingArtifactId] = failure as? ModelLibraryException ?: ModelLibraryException(
            ModelLibraryErrorCode.ARTIFACT_DISCARD_FAILED, "Discard cleanup failed", cause = failure)
    }

    fun take(pendingArtifactId: String): ModelLibraryException? = failures.remove(pendingArtifactId)

    private val managedRootNames = setOf("custom", "custom-repository")

    /**
     * Removes EMPTY directories above each deleted file, stopping before the nearest
     * `custom/` or `custom-repository/` ancestor. Files outside such a root are never pruned.
     * Never deletes a non-empty directory. Throws ARTIFACT_DISCARD_LEFTOVERS if an empty one cannot be removed.
     */
    fun pruneEmptyParents(deleted: List<File>) {
        deleted.mapNotNull { it.parentFile }.distinct().forEach { start ->
            val root = generateSequence(start) { it.parentFile }.firstOrNull { it.name in managedRootNames } ?: return@forEach
            var dir: File? = start
            while (dir != null && dir != root && dir.isDirectory && dir.list()?.isEmpty() == true) {
                if (!dir.delete()) throw ModelLibraryException(
                    ModelLibraryErrorCode.ARTIFACT_DISCARD_LEFTOVERS, "An empty download folder could not be removed")
                dir = dir.parentFile
            }
        }
    }
}
