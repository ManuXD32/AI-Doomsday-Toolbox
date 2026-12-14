package com.example.llamadroid.harness.client

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * Parses frames captured from a real dsh 0.2.2-rc.5 host (`.agents/2026-12-02-dsh-frames.md`) verbatim: the
 * transport layer must unwrap `item.value`, accept replies without `value`, and read the multipart
 * `readBytes` result with the real part order (`bytes-0` BEFORE `metadata`).
 */
class HarnessDsh022CapturedFramesTest {
    private val fixtures: JsonObject by lazy {
        val stream = checkNotNull(javaClass.classLoader?.getResourceAsStream("harness/dsh022/captured-frames.json"))
        Json.parseToJsonElement(stream.bufferedReader().readText()).jsonObject
    }

    private fun response(key: String): JsonObject = fixtures.getValue(key).jsonObject.getValue("response").jsonObject

    private fun frames(key: String): List<JsonObject> = fixtures.getValue(key).jsonArray.map { it.jsonObject }

    @Test
    fun unaryRepliesParseWithAndWithoutAValue() {
        val create = response("session/create")
        val result = parseRpcResponse(create.toString(), create.getValue("rpcId").jsonPrimitive.content)
        val value = (result as HarnessRpcResult.Success).value.jsonObject
        assertEquals("standard", value.getValue("agentPreset").jsonPrimitive.content)
        assertTrue(value.getValue("sessionId").jsonPrimitive.content.startsWith("session-"))

        // goals/get answers `{ok:true}` with no `value` key when the session has no goal.
        val goal = response("goals/get")
        val empty = parseRpcResponse(goal.toString(), goal.getValue("rpcId").jsonPrimitive.content)
        assertEquals(JsonNull, (empty as HarnessRpcResult.Success).value)
    }

    @Test
    fun gatewayArgumentErrorsKeepCodeAndDetails() {
        val error = response("error.argumentsInvalid")
        val failure = parseRpcResponse(error.toString(), error.getValue("rpcId").jsonPrimitive.content) as HarnessRpcResult.Failure
        assertEquals("gateway/arguments-invalid", failure.error.code)
        assertEquals("commands/list", failure.error.details.getValue("endpoint").jsonPrimitive.content)

        // session/search is disabled in this profile; the failure must reach callers as a normal error.
        val search = response("error.sessionSearchDisabled")
        val disabled = parseRpcResponse(search.toString(), search.getValue("rpcId").jsonPrimitive.content) as HarnessRpcResult.Failure
        assertEquals("gateway/internal", disabled.error.code)
    }

    @Test
    fun everyCapturedMuxDownlinkFrameIsAnItemWhoseValueIsTheUnwrappedPayload() {
        val keys = listOf(
            "mux.job.list", "mux.job.follow", "mux.terminal.watch", "mux.terminal.attach", "mux.events",
            "mux.workspace.follow", "mux.assistantStream.firstAttempt",
        )
        var items = 0
        for (key in keys) for (frame in frames(key)) {
            when (val parsed = parseStreamFrame(frame.toString())) {
                is HarnessStreamFrame.Item -> {
                    items++
                    // Payload types are bare (`rows`, `snapshot`, `ready`, ...), never nested under `value` again.
                    val payload = parsed.value
                    assertTrue("$key payload", payload is JsonObject || payload is JsonArray)
                    if (payload is JsonObject) assertTrue("$key has a type", payload.containsKey("type"))
                }
                is HarnessStreamFrame.End -> assertEquals("end", frame.getValue("type").jsonPrimitive.content)
                is HarnessStreamFrame.Error -> error("unexpected error frame in $key")
            }
        }
        assertTrue(items > 20)
        for (key in listOf("control.baseline", "control.projection", "follow.snapshot", "follow.event.user.message")) {
            val parsed = parseStreamFrame(fixtures.getValue(key).toString()) as HarnessStreamFrame.Item
            assertTrue(key, parsed.value.jsonObject.containsKey("type"))
        }
    }

    @Test
    fun capturedReadBytesMultipartWithBytesPartBeforeMetadataDecodesToBase64() {
        val captured = fixtures.getValue("multipart.readBytes").jsonObject
        val contentType = captured.getValue("headers").jsonObject.getValue("content-type").jsonPrimitive.content
        val body = captured.getValue("bodyLatin1").jsonPrimitive.content.toByteArray(Charsets.ISO_8859_1)
        assertTrue("real order: bytes-0 first", String(body, Charsets.ISO_8859_1).indexOf("bytes-0") <
            String(body, Charsets.ISO_8859_1).indexOf("metadata"))
        val result = parseBinaryRpcResponse(body.toResponseBody(contentType.toMediaType()), "qa-mp", 1024) as HarnessRpcResult.Success
        val value = result.value.jsonObject
        val expected = byteArrayOf(2, 3, 4, 5, 0xfa.toByte(), 0xfb.toByte())
        assertEquals(Base64.getEncoder().encodeToString(expected), value.getValue("data").jsonPrimitive.content)
        assertEquals(2, value.getValue("offset").jsonPrimitive.content.toInt())
        assertEquals("false", value.getValue("eof").jsonPrimitive.content)
        assertTrue(value.getValue("absolutePath").jsonPrimitive.content.endsWith("bin.dat"))
    }

    @Test
    fun terminalAttachUplinkItemsUseTheCapturedShape() {
        val write = streamUplinkItemJson(
            "stream-1",
            Json.parseToJsonElement("""{"type":"write","sequence":2,"data":"printf QA_TERM_OK\\n\n","typed":true}"""),
        )
        val parsed = Json.parseToJsonElement(write).jsonObject
        assertEquals(setOf("type", "streamId", "value"), parsed.keys)
        assertEquals(setOf("type", "sequence", "data", "typed"), parsed.getValue("value").jsonObject.keys)
        assertEquals("""{"type":"end","streamId":"stream-1"}""", streamUplinkEndJson("stream-1"))
        val open = Json.parseToJsonElement(streamOpenJson("s", HarnessEndpoint.parse("terminal/attach"), JsonObject(emptyMap()))).jsonObject
        assertEquals("terminal/attach", open.getValue("endpoint").jsonPrimitive.content)
        assertEquals("""{"args":{}}""", open.getValue("payload").toString())
    }

    @Test
    fun eventsReadyFrameCarriesTheClientIdAndHostHome() {
        val ready = frames("mux.events").map { (parseStreamFrame(it.toString()) as HarnessStreamFrame.Item).value }
            .first { it is JsonObject && it.jsonObject["type"]?.jsonPrimitive?.content == "ready" }.jsonObject
        assertTrue(ready.getValue("clientId").jsonPrimitive.content.isNotBlank())
        assertTrue(ready.getValue("host").jsonObject.containsKey("home"))
    }
}
