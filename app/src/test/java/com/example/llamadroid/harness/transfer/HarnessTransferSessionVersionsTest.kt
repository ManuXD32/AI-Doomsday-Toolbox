package com.example.llamadroid.harness.transfer

import com.github.luben.zstd.ZstdInputStream
import com.github.luben.zstd.ZstdOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Session log generations v3 and v4 (dsh 0.2.x writes v4 and migrates v3 on open). */
class HarnessTransferSessionVersionsTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val digest = "a".repeat(64)

    private fun frame(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZstdOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        return out.toByteArray()
    }

    private fun log(version: Int, extraHeader: JSONObject.() -> Unit = {}): ByteArray {
        val out = ByteArrayOutputStream()
        val header = JSONObject().put("type", "session").put("version", version).put("id", "s1")
            .put("createdAt", 1).put("isSeeded", false).put("delegationDepth", 0).put("cwd", "/w/p")
        header.extraHeader()
        out.write(frame(header.toString() + "\n"))
        // user/message stores the message directly as `data`.
        val user = JSONObject().put("type", "user/message").put("seq", 0).put("time", 1).put("data", JSONObject()
            .put("role", "user").put("source", JSONObject().put("kind", "user"))
            .put("content", JSONArray().put(JSONObject().put("type", "image")
                .put("attachment", JSONObject().put("attachmentId", "sha256:$digest")))))
        val cwd = JSONObject().put("type", "working-directory/change").put("seq", 1).put("time", 2)
            .put("data", JSONObject().put("cwd", "/w/p/sub"))
        val job = JSONObject().put("type", "job/registered").put("seq", 2).put("time", 3)
            .put("data", JSONObject().put("jobId", "j").put("owner", "s1").put("kind", "x")
                .put("label", "l").put("startedAt", 3))
        out.write(frame(user.toString() + "\n" + cwd.toString() + "\n" + job.toString() + "\n"))
        return out.toByteArray()
    }

    private fun decode(bytes: ByteArray): List<JSONObject> {
        val text = ZstdInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }.toString(Charsets.UTF_8)
        return text.trim().split('\n').map { JSONObject(it) }
    }

    @Test
    fun acceptsV3AndV4HeadersAndMatchesFileName() {
        for (version in listOf(3, 4)) {
            val header = HarnessTransferSessionCodec.validate(ByteArrayInputStream(log(version)))
            assertEquals(version, header.version)
            val path = "dsh_home/sessions/--w-p--/s1/${HarnessTransferSessionCodec.sessionLogName(version)}"
            assertTrue(HarnessTransferSessionCodec.isSessionPath(path))
            HarnessTransferSessionCodec.sessionDescriptor(ByteArrayInputStream(log(version)), path, "--w-p--")
        }
        try {
            HarnessTransferSessionCodec.sessionDescriptor(
                ByteArrayInputStream(log(4)), "dsh_home/sessions/--w-p--/s1/session.v3.jsonl.zstd", "--w-p--",
            )
            fail("file name must match the header version")
        } catch (expected: IllegalArgumentException) {
            assertEquals("TRANSFER_SESSION_PATH_INVALID", expected.message)
        }
        assertFalse(HarnessTransferSessionCodec.isSessionPath("dsh_home/sessions/a/b/session.v2.jsonl.zstd"))
    }

    @Test
    fun rejectsUnknownVersionAndV4ExtraHeaderKeys() {
        for (bad in listOf(log(5), log(4) { put("system", "retired") })) {
            try {
                HarnessTransferSessionCodec.validate(ByteArrayInputStream(bad))
                fail("expected rejection")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message!!.startsWith("TRANSFER_SESSION_"))
            }
        }
    }

    @Test
    fun collectsAttachmentsFromDirectUserMessage() {
        val digests = HarnessTransferSessionCodec.collectAttachmentDigests(ByteArrayInputStream(log(4)))
        assertEquals(setOf(digest), digests)
    }

    @Test
    fun rewriteRemapsV4SessionIdsAndWorkingDirectory() {
        val output = ByteArrayOutputStream()
        val header = HarnessTransferSessionCodec.rewrite(
            ByteArrayInputStream(log(4)), output, mapOf("s1" to "s2"),
            workspacePathMapper = { if (it.startsWith("/w/p")) "/x" + it.removePrefix("/w/p") else null },
        )
        assertEquals(4, header.version)
        val events = decode(output.toByteArray())
        assertEquals("s2", events[0].getString("id"))
        assertEquals("/x", events[0].getString("cwd"))
        assertEquals("/x/sub", events[2].getJSONObject("data").getString("cwd"))
        assertEquals("s2", events[3].getJSONObject("data").getString("owner"))
    }

    @Test
    fun onlyTheHighestGenerationIsExported() {
        val dir = temporary.newFolder("s1")
        val v3 = File(dir, "session.v3.jsonl.zstd").apply { writeBytes(log(3)) }
        assertFalse(HarnessTransferSessionCodec.isSupersededGeneration(v3.toPath()))
        val v4 = File(dir, "session.v4.jsonl.zstd").apply { writeBytes(log(4)) }
        assertTrue(HarnessTransferSessionCodec.isSupersededGeneration(v3.toPath()))
        assertFalse(HarnessTransferSessionCodec.isSupersededGeneration(v4.toPath()))
        assertNull(HarnessTransferSessionCodec.generationOfFileName("session.lock"))
    }
}
