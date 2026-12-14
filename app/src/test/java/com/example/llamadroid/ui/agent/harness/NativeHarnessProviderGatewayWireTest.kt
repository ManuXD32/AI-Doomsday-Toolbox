package com.example.llamadroid.ui.agent.harness

import com.example.llamadroid.harness.client.HarnessRpcResult
import com.example.llamadroid.harness.client.OkHttpHarnessClient
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Drives the real OkHttp client with frames captured from a real dsh 0.2.2 host
 * (`harness/dsh022/provider-settings-frames.json`, schemas stripped): describe, settings/mutate
 * success and `settings/conflict`, and credentials set/unset.
 */
class NativeHarnessProviderGatewayWireTest {
    private val frames: JsonObject by lazy {
        val stream = checkNotNull(javaClass.classLoader?.getResourceAsStream("harness/dsh022/provider-settings-frames.json"))
        Json.parseToJsonElement(stream.bufferedReader().readText()).jsonObject
    }

    private val request = NativeHarnessCustomProviderRequest(
        route = "w1route",
        api = "openai-completions",
        baseUrl = "http://127.0.0.1:8080/v1",
        apiKey = "private-key",
        models = emptyList(),
    )

    @Test
    fun createUsesOnlyOfficialServicesAndParsesRealSuccessFrames() = runBlocking {
        val server = FrameServer(mapOf(
            "settings/describe" to frames.getValue("describe"),
            "settings/mutate" to frames.getValue("mutateOk"),
            "credentials/set" to frames.getValue("credSet"),
        ))
        server.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
        val client = OkHttpHarnessClient()
        try {
            client.adoptAuthenticatedEndpoint("http://127.0.0.1:${server.listeningPort}", "session=fixture")
            val result = NativeHarnessProviderGateway.create(client, request)

            assertTrue(result.toString(), result is HarnessRpcResult.Success)
            assertEquals(
                listOf("/api/settings/describe", "/api/settings/mutate", "/api/credentials/set"),
                server.paths,
            )
            assertEquals(List(3) { "session=fixture" }, server.cookies)
            val mutate = server.bodies[1]["payload"]!!.jsonObject["args"]!!.jsonObject
            assertEquals("llm-pi-ai", mutate["ns"]?.jsonPrimitive?.content)
            assertEquals(0, mutate["expectedRevision"]?.jsonPrimitive?.int)
            assertFalse(mutate.toString().contains("private-key"))
            val credential = server.bodies[2]["payload"]!!.jsonObject["args"]!!.jsonObject
            assertEquals("W1ROUTE_API_KEY", credential["ref"]?.jsonPrimitive?.content)
        } finally {
            client.close()
            server.stop()
        }
    }

    @Test
    fun realConflictFrameIsRetriedOnceAndKeepsItsCode() = runBlocking {
        val server = FrameServer(mapOf(
            "settings/describe" to frames.getValue("describe"),
            "settings/mutate" to frames.getValue("mutateConflict"),
        ))
        server.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
        val client = OkHttpHarnessClient()
        try {
            client.adoptAuthenticatedEndpoint("http://127.0.0.1:${server.listeningPort}", "session=fixture")
            val result = NativeHarnessProviderGateway.create(client, request.copy(apiKey = "")) as HarnessRpcResult.Failure

            assertEquals("settings/conflict", result.error.code)
            assertEquals("Provider settings operation failed", result.error.message)
            assertEquals(
                listOf(
                    "/api/settings/describe", "/api/settings/mutate",
                    "/api/settings/describe", "/api/settings/mutate",
                ),
                server.paths,
            )
        } finally {
            client.close()
            server.stop()
        }
    }

    @Test
    fun takenRouteIsDetectedFromTheRealDescribeShape() = runBlocking {
        val server = FrameServer(mapOf("settings/describe" to frames.getValue("mutateOk")
            .let { ok -> describeFrom(ok) }))
        server.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
        val client = OkHttpHarnessClient()
        try {
            client.adoptAuthenticatedEndpoint("http://127.0.0.1:${server.listeningPort}", "session=fixture")
            val result = NativeHarnessProviderGateway.create(client, request) as HarnessRpcResult.Failure
            assertEquals("CUSTOM_PROVIDER_ROUTE_TAKEN", result.error.code)
            assertEquals(listOf("/api/settings/describe"), server.paths)
        } finally {
            client.close()
            server.stop()
        }
    }

    /** Wraps a captured mutate view (which contains `providers.w1route`) as a describe reply. */
    private fun describeFrom(mutateFrame: JsonElement): JsonElement {
        val view = mutateFrame.jsonObject["result"]!!.jsonObject["value"]!!.jsonObject
        return buildJsonObject {
            put("type", "server-response")
            put("rpcId", "x")
            put("result", buildJsonObject {
                put("ok", true)
                put("value", buildJsonObject {
                    put("writable", true)
                    put("namespaces", kotlinx.serialization.json.JsonArray(listOf(view)))
                })
            })
        }
    }

    private class FrameServer(private val replies: Map<String, JsonElement>) : NanoHTTPD("127.0.0.1", 0) {
        val paths = mutableListOf<String>()
        val cookies = mutableListOf<String?>()
        val bodies = mutableListOf<JsonObject>()

        override fun serve(session: IHTTPSession): Response {
            require(session.method == Method.POST)
            paths += session.uri
            cookies += session.headers["cookie"]
            val body = mutableMapOf<String, String>()
            session.parseBody(body)
            val request = Json.parseToJsonElement(requireNotNull(body["postData"])).jsonObject
            require(request["type"]?.jsonPrimitive?.content == "client-request")
            bodies += request
            val frame = replies.getValue(session.uri.removePrefix("/api/")).jsonObject
            val echoed = buildJsonObject {
                frame.forEach { (key, value) -> if (key == "rpcId") put(key, request["rpcId"]!!) else put(key, value) }
            }
            return newFixedLengthResponse(Response.Status.OK, "application/json", echoed.toString())
        }
    }
}
