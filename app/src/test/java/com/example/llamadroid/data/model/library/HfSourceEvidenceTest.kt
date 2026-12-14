package com.example.llamadroid.data.model.library

import java.io.File
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HfSourceEvidenceTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val real = "3805de49" + "a".repeat(56)
    private val xet = "b1981c2a" + "c".repeat(56)
    private val commit = "d".repeat(40)

    private fun response(url: String, code: Int, headers: Map<String, String>, prior: Response? = null): Response {
        val builder = Response.Builder().request(Request.Builder().url(url).build())
            .protocol(Protocol.HTTP_1_1).code(code).message("m").priorResponse(prior)
        headers.forEach { (k, v) -> builder.header(k, v) }
        return builder.build()
    }

    @Test
    fun xetRedirectUsesLinkedEtagFromEarliestResponse() {
        val hf = response("https://huggingface.co/a/b/resolve/main/f.gguf", 302, mapOf(
            "X-Linked-Etag" to "\"$real\"", "X-Linked-Size" to "1234", "X-Xet-Hash" to xet, "X-Repo-Commit" to commit))
        val cdn = response("https://us.aws.cdn.hf.co/xet-bridge-us/$xet", 206, mapOf("ETag" to "\"$xet\""), prior = hf)
        val evidence = HfSourceEvidence.fromResponse(cdn)
        assertEquals(real, evidence.sha256)
        assertTrue(evidence.sha256FromLinkedEtag)
        assertEquals(1234L, evidence.sizeBytes)
        assertEquals(commit, evidence.revision)
    }

    @Test
    fun xetCdnAloneNeverYieldsAChecksum() {
        val cdn = response("https://cdn.hf.co/x", 206, mapOf("ETag" to "\"$xet\"", "X-Xet-Hash" to xet))
        assertNull(HfSourceEvidence.fromResponse(cdn).sha256)
    }

    @Test
    fun lfsS3StyleChainKeepsLinkedEtag() {
        val hf = response("https://huggingface.co/a/b/resolve/main/f.bin", 302, mapOf("X-Linked-Etag" to "\"$real\""))
        val s3 = response("https://cdn-lfs.huggingface.co/f", 200, mapOf("ETag" to "\"${"e".repeat(32)}\""), prior = hf)
        assertEquals(real, HfSourceEvidence.fromResponse(s3).sha256)
    }

    @Test
    fun plainEtagAcceptedOnlyWithoutRedirect() {
        val direct = response("https://example.com/f", 200, mapOf("ETag" to "\"$real\""))
        assertEquals(real, HfSourceEvidence.fromResponse(direct).sha256)
        assertFalse(HfSourceEvidence.fromResponse(direct).sha256FromLinkedEtag)
        val redirect = response("https://example.com/a", 302, emptyMap())
        val after = response("https://other.example/f", 200, mapOf("ETag" to "\"$real\""), prior = redirect)
        assertNull(HfSourceEvidence.fromResponse(after).sha256)
    }

    @Test
    fun replacementOnlyForDifferentLinkedHash() {
        val linked = HfSourceEvidence(real, 1L, null, true)
        assertEquals(real, hfChecksumReplacement(xet, linked))
        assertNull(hfChecksumReplacement(real.uppercase(), linked))
        assertNull(hfChecksumReplacement(xet, HfSourceEvidence(real, 1L, null, false)))
        assertTrue(isHuggingFaceHost("https://huggingface.co/a/b"))
        assertFalse(isHuggingFaceHost("https://evilhuggingface.co/a"))
    }

    @Test
    fun pruneRemovesEmptyParentsUpToRootOnly() {
        val root = File(temporary.newFolder("model-library"), "llm/custom").apply { mkdirs() }
        val leaf = File(root, "custom_1/sub/deep").apply { mkdirs() }
        val file = File(leaf, "m.gguf")
        ModelArtifactDiscardFailures.pruneEmptyParents(listOf(file))
        assertFalse(File(root, "custom_1").exists())
        assertTrue(root.isDirectory)
        val kept = File(root, "custom_2/x").apply { mkdirs() }
        File(root, "custom_2/keep.txt").writeText("x")
        ModelArtifactDiscardFailures.pruneEmptyParents(listOf(File(kept, "m.gguf")))
        assertFalse(kept.exists())
        assertTrue(File(root, "custom_2/keep.txt").isFile)
    }

    @Test
    fun pruneIgnoresPathsOutsideManagedRoots() {
        val dir = File(temporary.newFolder("elsewhere"), "empty").apply { mkdirs() }
        ModelArtifactDiscardFailures.pruneEmptyParents(listOf(File(dir, "m.gguf")))
        assertTrue(dir.isDirectory)
    }
}
