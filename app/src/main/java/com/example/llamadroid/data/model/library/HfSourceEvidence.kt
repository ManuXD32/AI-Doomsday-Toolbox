package com.example.llamadroid.data.model.library

import java.util.Locale
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Checksum/size/revision evidence for a Hugging Face (or plain HTTPS) file URL.
 *
 * Xet-backed repos redirect from huggingface.co to a CDN whose final `ETag` is the
 * Xet hash, not the file SHA-256. The real SHA-256 is only advertised as
 * `X-Linked-Etag` on the EARLIEST response of the redirect chain, so evidence is
 * read from the whole chain rather than from the final response.
 */
internal data class HfSourceEvidence(
    val sha256: String?,
    val sizeBytes: Long?,
    val revision: String?,
    /** True when [sha256] came from `X-Linked-Etag` (authoritative), not a plain ETag. */
    val sha256FromLinkedEtag: Boolean
) {
    companion object {
        private val sha256Pattern = Regex("[a-f0-9]{64}")
        private val commitPattern = Regex("[a-fA-F0-9]{40}")

        fun normalizeEtag(raw: String?): String? = raw?.trim()?.removePrefix("W/")?.trim('"')
            ?.lowercase(Locale.US)?.takeIf { sha256Pattern.matches(it) }

        /** Walks `priorResponse` links; the earliest response carrying a header wins. */
        fun fromResponse(response: Response): HfSourceEvidence {
            val chain = generateSequence(response) { it.priorResponse }.toList().asReversed()
            fun earliest(name: String): String? = chain.firstNotNullOfOrNull { it.header(name) }
            val linked = normalizeEtag(earliest("X-Linked-Etag"))
            val xetHash = chain.firstNotNullOfOrNull { it.header("X-Xet-Hash") }?.trim('"')?.lowercase(Locale.US)
            val redirected = chain.size > 1
            val plain = if (linked == null && !redirected && xetHash == null) {
                normalizeEtag(response.header("ETag"))?.takeIf { it != xetHash }
            } else null
            return HfSourceEvidence(
                sha256 = linked ?: plain,
                sizeBytes = earliest("X-Linked-Size")?.trim()?.toLongOrNull()?.takeIf { it >= 0 },
                revision = earliest("X-Repo-Commit")?.takeIf { commitPattern.matches(it) },
                sha256FromLinkedEtag = linked != null
            )
        }
    }
}

internal fun isHuggingFaceHost(url: String): Boolean {
    val host = runCatching { java.net.URI(url).host }.getOrNull()?.lowercase(Locale.US) ?: return false
    return host == "huggingface.co" || host == "hf.co" || host.endsWith(".huggingface.co")
}

/**
 * Decides whether freshly fetched evidence should replace the saved hash.
 * Returns the replacement SHA-256, or null when the saved value should stay.
 */
internal fun hfChecksumReplacement(savedSha256: String?, refreshed: HfSourceEvidence): String? =
    refreshed.sha256?.takeIf {
        refreshed.sha256FromLinkedEtag && !it.equals(savedSha256?.trim(), ignoreCase = true)
    }

/** Ranged GET of one byte without following redirects, so the HF-origin headers are visible. */
internal fun fetchHfEvidenceNoRedirect(client: OkHttpClient, url: String, token: String?): HfSourceEvidence? {
    val noRedirect = client.newBuilder().followRedirects(false).followSslRedirects(false).build()
    val request = Request.Builder().url(url).header("Range", "bytes=0-0")
        .apply { token?.let { header("Authorization", "Bearer $it") } }.get().build()
    return noRedirect.newCall(request).execute().use { HfSourceEvidence.fromResponse(it) }
}
