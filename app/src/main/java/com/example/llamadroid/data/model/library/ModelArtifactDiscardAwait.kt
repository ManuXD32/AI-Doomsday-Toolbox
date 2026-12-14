package com.example.llamadroid.data.model.library

import android.content.Context
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.data.db.PendingModelArtifactEntity
import java.io.File
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

/**
 * Waits for the download service to finish an explicit Discard and then removes the
 * pending-artifact row. Cancel keeps its CANCELLED row (Retry); only Discard deletes it.
 * Saved sources, bundles and provenance edges are never touched.
 */
internal object ModelArtifactDiscardAwait {
    private const val TIMEOUT_MILLIS = 20_000L
    private const val POLL_MILLIS = 50L

    data class Snapshot(
        val artifact: PendingModelArtifactEntity,
        val candidates: List<File>
    )

    suspend fun awaitAndDelete(database: AppDatabase, snapshot: Snapshot, context: Context) {
        await(database, snapshot, context)
        database.modelLibraryDao().deletePendingArtifactById(snapshot.artifact.id)
    }

    private suspend fun await(database: AppDatabase, snapshot: Snapshot, context: Context) {
        try {
            withTimeout(TIMEOUT_MILLIS) {
                while (true) {
                    ModelArtifactDiscardFailures.take(snapshot.artifact.id)?.let { throw it }
                    val current = database.modelLibraryDao().getPendingArtifactById(snapshot.artifact.id)
                    if (current?.status == PendingArtifactStatus.PROMOTED.storedValue ||
                        current?.promotedModelKey != null
                    ) {
                        throw ModelLibraryException(
                            ModelLibraryErrorCode.ARTIFACT_DISCARD_PROMOTED,
                            "The pending artifact became a promoted model before discard completed"
                        )
                    }
                    val candidates = current?.let {
                        ModelArtifactDiscardPolicy.deletionCandidates(context, it)
                    } ?: snapshot.candidates
                    val taskId = current?.downloadTaskId?.trim()?.takeIf { it.isNotBlank() }
                    val task = taskId?.let { database.downloadTaskDao().getById(it) }
                    val taskBelongsToArtifact = task?.pendingArtifactId == current?.id
                    val taskSettled = task == null || !taskBelongsToArtifact
                    val filesGone = candidates.none { it.exists() }
                    if ((current == null || current.status == PendingArtifactStatus.CANCELLED.storedValue) &&
                        taskSettled && filesGone
                    ) {
                        return@withTimeout
                    }
                    delay(POLL_MILLIS)
                }
            }
        } catch (timeout: TimeoutCancellationException) {
            throw ModelLibraryException(
                ModelLibraryErrorCode.ARTIFACT_DISCARD_FAILED,
                "The pending artifact cleanup did not settle",
                cause = timeout
            )
        }
    }
}
