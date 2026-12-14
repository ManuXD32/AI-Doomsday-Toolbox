package com.example.llamadroid.ui.agent.harness

import com.example.llamadroid.harness.client.HarnessAuthResult
import com.example.llamadroid.harness.client.HarnessCallPolicy
import com.example.llamadroid.harness.client.HarnessClient
import com.example.llamadroid.harness.client.HarnessConnectionState
import com.example.llamadroid.harness.client.HarnessRpcResult
import com.example.llamadroid.harness.client.HarnessStreamPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** The drawer's one-tap flows create the chat in an explicit project, not in "whatever is active". */
class NativeHarnessNewChatTest {
    private class CreateRecordingClient : HarnessClient {
        override val state = MutableStateFlow(HarnessConnectionState.READY)
        val creates = CopyOnWriteArrayList<JsonObject>()
        override suspend fun call(
            namespace: String, method: String, args: JsonObject, policy: HarnessCallPolicy, requestId: String,
        ): HarnessRpcResult {
            if (namespace == "session" && method == "create") {
                creates += args["request"]!!.jsonObject
                return HarnessRpcResult.Success(buildJsonObject { put("sessionId", "session-new") })
            }
            return HarnessRpcResult.Success(JsonNull)
        }
        override fun stream(namespace: String, method: String, args: JsonObject, policy: HarnessStreamPolicy): Flow<JsonElement> = emptyFlow()
        override suspend fun authenticate(launchUrl: String): HarnessAuthResult = HarnessAuthResult.Success("http://127.0.0.1")
        override fun adoptAuthenticatedEndpoint(origin: String, cookieHeader: String): HarnessAuthResult = HarnessAuthResult.Success(origin)
        override fun close() = Unit
    }

    private fun controller(client: CreateRecordingClient, requested: MutableList<String?>, active: () -> String?) =
        NativeHarnessController(
            parentScope = CoroutineScope(Dispatchers.Unconfined + Job()),
            clientProvider = { client },
            runtime = NativeHarnessRuntimeCallbacks(
                current = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.RUNNING) },
                start = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.RUNNING) },
                stop = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.STOPPED) },
                forceStop = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.STOPPED) },
            ),
            workspace = NativeHarnessWorkspaceHooks(createSessionArgs = { projectId ->
                requested += projectId
                // Same rule as the production hook: the explicit id wins over the active project.
                buildJsonObject { put("workspaceId", projectId ?: active() ?: "none") }
            }),
        )

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 2_000_000_000L
        while (System.nanoTime() < deadline) { if (condition()) return; Thread.sleep(1) }
        assertTrue("Harness action was not handled", condition())
    }

    @Test
    fun firstChatOfANewProjectIsCreatedInThatProjectNotTheStaleActiveOne() {
        val client = CreateRecordingClient()
        val requested = CopyOnWriteArrayList<String?>()
        // The active project has not caught up yet and still points at the previous project.
        val controller = controller(client, requested) { "old-project" }
        try {
            controller.dispatch(NativeHarnessUiAction.CreateSessionIn("new-project"))
            waitUntil { client.creates.isNotEmpty() }
            assertEquals(listOf<String?>("new-project"), requested)
            assertEquals("new-project", client.creates.single()["workspaceId"]!!.jsonPrimitive.content)
        } finally { controller.close() }
    }

    @Test
    fun startTaskHonoursItsExplicitProjectAndPlainNewChatUsesTheActiveOne() {
        val client = CreateRecordingClient()
        val requested = CopyOnWriteArrayList<String?>()
        val controller = controller(client, requested) { "active" }
        try {
            controller.dispatch(NativeHarnessUiAction.StartTask("do it", "other"))
            waitUntil { client.creates.size == 1 }
            assertEquals("other", client.creates[0]["workspaceId"]!!.jsonPrimitive.content)
            controller.dispatch(NativeHarnessUiAction.CreateSession)
            waitUntil { client.creates.size == 2 }
            assertEquals("active", client.creates[1]["workspaceId"]!!.jsonPrimitive.content)
        } finally { controller.close() }
    }
}
