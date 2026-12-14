package com.example.llamadroid.data.model.library

import com.example.llamadroid.data.db.ModelLibraryDao
import com.example.llamadroid.data.db.ModelSourceEntity
import com.example.llamadroid.util.DebugLog
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/** Repairs sources saved with a Xet hash instead of the real SHA-256 (no DB migration needed). */
internal object HfChecksumRepair {
    private val client: OkHttpClient by lazy { OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build() }

    /**
     * Called once when the final checksum check failed. Refreshes evidence for an HF source; when the
     * authoritative hash differs from the saved one and the downloaded file matches it, updates the
     * source and returns true. Logs hash prefixes only.
     */
    suspend fun repairIfStale(
        dao: ModelLibraryDao,
        source: ModelSourceEntity?,
        file: File,
        fetch: (String) -> HfSourceEvidence? = { fetchHfEvidenceNoRedirect(client, it, null) }
    ): Boolean {
        if (source == null || !isHuggingFaceHost(source.url)) return false
        val url = source.resolvedDownloadUrl() ?: return false
        val refreshed = withContext(Dispatchers.IO) { runCatching { fetch(url) }.getOrNull() } ?: return false
        val replacement = hfChecksumReplacement(source.expectedSha256, refreshed) ?: return false
        val actual = withContext(Dispatchers.IO) { artifactFileSha256(file) }
        DebugLog.log("ModelSource: HF checksum refresh saved=${source.expectedSha256?.take(12)} " +
            "linked=${replacement.take(12)} file=${actual?.take(12)}")
        if (!replacement.equals(actual, ignoreCase = true)) return false
        dao.upsert(source.copy(
            expectedSha256 = replacement,
            expectedSizeBytes = refreshed.sizeBytes ?: source.expectedSizeBytes,
            revision = refreshed.revision ?: source.revision,
            updatedAt = System.currentTimeMillis()
        ))
        return true
    }
}
