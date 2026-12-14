package com.example.llamadroid.harness.client

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

class HarnessUplinkAndBinaryResponseTest {
    @Test fun uplinkItemsAndHalfCloseUseTheLogicalStreamIdAndStopAfterCancellation() = runBlocking {
        val sockets = CopyOnWriteArrayList<RecordingSocket>()
        val mux = HarnessMux(
            httpClient = OkHttpClient(),
            webSocketUrl = { "ws://127.0.0.1:1234/api/remote.mux" },
            cookieHeader = { "session=test" },
            openSocket = { request, listener ->
                RecordingSocket(request, listener).also { socket ->
                    sockets.add(socket)
                    listener.onOpen(socket, Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(101).message("Switching Protocols").build())
                }
            },
        )
        val uplink = HarnessStreamUplink()
        assertFalse("Uplink is closed before the stream opens", uplink.send(JsonPrimitive(1)))
        val collector = async { mux.open(HarnessEndpoint("terminal", "attach"), JsonObject(emptyMap()), uplink).first() }
        val socket = withTimeout(2000) { while (sockets.isEmpty() || sockets[0].sent.isEmpty() || !uplink.isOpen) delay(5); sockets[0] }
        val open = HarnessJson.parseToJsonElement(socket.sent.first()).jsonObject
        assertEquals("open", open.getValue("type").jsonPrimitive.content)
        val streamId = open.getValue("streamId").jsonPrimitive.content

        assertTrue(uplink.send(buildJsonObject { put("type", "write"); put("sequence", 1); put("data", "ls\r") }))
        val item = HarnessJson.parseToJsonElement(socket.sent[1]).jsonObject
        assertEquals(setOf("type", "streamId", "value"), item.keys)
        assertEquals("item", item.getValue("type").jsonPrimitive.content)
        assertEquals(streamId, item.getValue("streamId").jsonPrimitive.content)
        assertEquals(1, item.getValue("value").jsonObject.getValue("sequence").jsonPrimitive.content.toInt())

        assertTrue(uplink.end())
        assertEquals("""{"type":"end","streamId":"$streamId"}""", socket.sent[2])
        assertFalse("No item may follow the half-close", uplink.send(JsonPrimitive(2)))

        socket.listener.onMessage(socket, """{"type":"item","streamId":"$streamId","value":7}""")
        assertEquals(7, (collector.await() as JsonPrimitive).content.toInt())
        assertFalse(uplink.isOpen)
    }

    @Test fun multipartResultReplacesNullPlaceholdersWithBase64AndKeepsMetadata() {
        val payload = byteArrayOf(0, 1, 2, -1, 120)
        val metadata = """{"type":"server-response","rpcId":"r1","result":{"ok":true,"value":{"offset":0,"data":null,"eof":true,"nested":[null]}},""" +
            """"attachments":[{"path":["data"],"codec":"bytes","part":"bytes-0"},{"path":["nested",0],"codec":"bytes","part":"bytes-1"}]}"""
        val body = multipart(
            "metadata" to metadata.toByteArray(),
            "bytes-0" to payload,
            "bytes-1" to "z".toByteArray(),
        )
        val result = parseBinaryRpcResponse(body, "r1", 1024) as HarnessRpcResult.Success
        val value = result.value.jsonObject
        assertEquals(Base64.getEncoder().encodeToString(payload), value.getValue("data").jsonPrimitive.content)
        assertEquals("true", value.getValue("eof").jsonPrimitive.content)
        assertEquals(Base64.getEncoder().encodeToString("z".toByteArray()),
            (value.getValue("nested") as kotlinx.serialization.json.JsonArray)[0].jsonPrimitive.content)
    }

    @Test fun multipartResultRejectsMissingOrExtraPartsAndOversizedBodies() {
        val metadata = """{"type":"server-response","rpcId":"r1","result":{"ok":true,"value":{"data":null}},""" +
            """"attachments":[{"path":["data"],"codec":"bytes","part":"bytes-0"}]}"""
        assertTrue(runCatching { parseBinaryRpcResponse(multipart("metadata" to metadata.toByteArray()), "r1", 1024) }.isFailure)
        assertTrue(runCatching {
            parseBinaryRpcResponse(multipart("metadata" to metadata.toByteArray(), "bytes-0" to byteArrayOf(1), "bytes-9" to byteArrayOf(2)), "r1", 1024)
        }.isFailure)
        assertTrue(runCatching {
            parseBinaryRpcResponse(multipart("metadata" to metadata.toByteArray(), "bytes-0" to ByteArray(2048)), "r1", 1024)
        }.isFailure)
        assertTrue(runCatching { parseBinaryRpcResponse(multipart("metadata" to metadata.toByteArray(), "bytes-0" to byteArrayOf(1)), "other", 1024) }.isFailure)
    }

    private fun multipart(vararg parts: Pair<String, ByteArray>) = java.io.ByteArrayOutputStream().apply {
        for ((name, bytes) in parts) {
            write("--ADT\r\nContent-Disposition: form-data; name=\"$name\"${if (name == "metadata") "" else "; filename=\"blob\""}\r\n\r\n".toByteArray())
            write(bytes); write("\r\n".toByteArray())
        }
        write("--ADT--\r\n".toByteArray())
    }.toByteArray().toResponseBody("multipart/form-data; boundary=ADT".toMediaType())

    private class RecordingSocket(private val request: Request, val listener: WebSocketListener) : WebSocket {
        val sent = CopyOnWriteArrayList<String>()
        override fun request() = request
        override fun queueSize() = 0L
        override fun send(text: String): Boolean { sent.add(text); return true }
        override fun send(bytes: ByteString) = true
        override fun close(code: Int, reason: String?) = true
        override fun cancel() = Unit
    }
}
