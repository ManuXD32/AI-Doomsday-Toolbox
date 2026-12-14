package com.example.llamadroid.harness

import com.example.llamadroid.harness.client.HarnessAuthResult
import com.example.llamadroid.harness.client.HarnessCallPolicy
import com.example.llamadroid.harness.client.HarnessClient
import com.example.llamadroid.harness.client.HarnessConnectionState
import com.example.llamadroid.harness.client.HarnessRpcResult
import com.example.llamadroid.harness.client.HarnessStreamPolicy
import com.example.llamadroid.service.AgentWorkspaceBackendType
import com.example.llamadroid.harness.client.HarnessStreamUplink
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HarnessTerminalsTest {
    @Test fun identicalTerminalIdsInDifferentSessionsNeverRedirectInput() = runBlocking {
        val client = FakeClient()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val terminals = HarnessTerminals(scope, { client }, mockk(relaxed = true))
        try {
            for (session in listOf("project-a", "project-b")) {
                terminals.refresh(session)
                terminals.attach(session, "same-id")
            }
            terminals.send("project-a", "same-id", "pwd")
            terminals.send("project-b", "same-id", "\u0003", newline = false)
            assertEquals(listOf("project-a", "project-b"), client.writes.map { it.first })
            assertEquals("pwd\r", client.writes.first().second.getValue("data").jsonPrimitive.content)
            assertEquals("\u0003", client.writes.last().second.getValue("data").jsonPrimitive.content)
            // Numbering restarts at 1 for every attachment, and keystrokes are flagged as typed.
            assertEquals(listOf(1, 1), client.writes.map { it.second.getValue("sequence").jsonPrimitive.int })
            assertTrue(client.writes.all { it.second["typed"]?.jsonPrimitive?.boolean == true })
            assertEquals(listOf("pwd"), terminals.states.value.getValue("project-a").single().commandHistory)
            assertTrue(terminals.states.value.getValue("project-b").single().commandHistory.isEmpty())
        } finally { terminals.interrupted(); scope.cancel() }
    }

    @Test fun resizeAndWritesShareOneOrderedSequenceAndWindowAcksReleaseQueuedInput() = runBlocking {
        val client = FakeClient(window = 200)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val terminals = HarnessTerminals(scope, { client }, mockk(relaxed = true))
        try {
            terminals.refresh("project-a")
            terminals.attach("project-a", "same-id")
            terminals.send("project-a", "same-id", "a".repeat(80), newline = false)
            terminals.resize("project-a", "same-id", 100, 30)
            terminals.send("project-a", "same-id", "b".repeat(80), newline = false)
            // An 80-char write costs ~171 encoded bytes in the 200-byte window: the rest waits for acks.
            assertEquals(listOf("write"), client.writes.map { it.second.getValue("type").jsonPrimitive.content })
            client.emitAck(1)
            assertEquals(listOf("write", "resize"), client.writes.map { it.second.getValue("type").jsonPrimitive.content })
            client.emitAck(2)
            assertEquals(listOf(1, 2, 3), client.writes.map { it.second.getValue("sequence").jsonPrimitive.int })
        } finally { terminals.interrupted(); scope.cancel() }
    }

    @Test fun largeScreenIsBoundedAndEnvironmentLossDoesNotCreateReplacementShells() = runBlocking {
        val client = FakeClient("x".repeat(90_000))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val terminals = HarnessTerminals(scope, { client }, mockk(relaxed = true))
        try {
            terminals.refresh("project-a")
            terminals.attach("project-a", "same-id")
            assertTrue(terminals.states.value.getValue("project-a").single().transcript.length <= 64 * 1024)
            terminals.interrupted()
            assertFalse(terminals.states.value.getValue("project-a").single().isConnected)
            assertEquals(0, client.creates)
        } finally { scope.cancel() }
    }

    @Test fun completedFollowMarksRemoteTerminalDisconnectedWithoutChangingItsBackend() = runBlocking {
        val client = FakeClient(endFollow = true)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val terminals = HarnessTerminals(scope, { client }, mockk(relaxed = true), maxReconnectAttempts = 0, resolveBackend = { AgentWorkspaceBackendType.REMOTE_SSH })
        try {
            terminals.refresh("ssh-project")
            terminals.attach("ssh-project", "same-id")
            val terminal = terminals.states.value.getValue("ssh-project").single()
            assertEquals(AgentWorkspaceBackendType.REMOTE_SSH, terminal.backend)
            assertFalse(terminal.isConnected)
            assertFalse(terminal.isConnecting)
            assertEquals(0, client.creates)
        } finally { terminals.interrupted(); scope.cancel() }
    }

    @Test fun droppedStreamShowsReconnectingAndRejectsInputUntilReattached() = runBlocking {
        val client = FakeClient(endFollow = true)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        // A long backoff keeps the state at "Reconnecting" deterministically.
        val terminals = HarnessTerminals(scope, { client }, mockk(relaxed = true), maxReconnectAttempts = 3, reconnectDelay = { 60_000L })
        try {
            terminals.refresh("project-a")
            terminals.attach("project-a", "same-id")
            val terminal = terminals.states.value.getValue("project-a").single()
            assertTrue(terminal.isConnecting)
            assertFalse(terminal.isConnected)
            // The periodic list (every 3 s) must not flip a dropped terminal back to connected.
            terminals.refresh("project-a")
            val afterRefresh = terminals.states.value.getValue("project-a").single()
            assertFalse(afterRefresh.isConnected)
            assertTrue(afterRefresh.isConnecting)
            var rejected = false
            try { terminals.send("project-a", "same-id", "ls") } catch (_: IllegalStateException) { rejected = true }
            assertTrue("input must be rejected while reconnecting", rejected)
        } finally { terminals.interrupted(); scope.cancel() }
    }

    @Test fun reconnectBackoffGrowsAndCaps() {
        assertEquals(listOf(500L, 1000L, 2000L, 4000L, 8000L, 8000L), (0..5).map(::harnessTerminalReconnectDelayMs))
    }

    @Test fun userShellPickNeverChoosesAgentTerminals() {
        fun info(id: String, origin: String?, state: String = "running") = buildJsonObject {
            put("id", id); put("state", state); origin?.let { put("origin", it) }
        }
        assertEquals("u1", pickUserTerminal(listOf(info("u1", "user"), info("a1", "agent"))))
        assertEquals("u2", pickUserTerminal(listOf(info("u1", "user"), info("u2", "user"), info("a1", "agent"))))
        assertEquals(null, pickUserTerminal(listOf(info("a1", "agent"), info("u0", "user", "exited"))))
        assertEquals("old", pickUserTerminal(listOf(info("old", null)))) // pre-origin servers
        assertEquals(null, pickUserTerminal(emptyList()))
    }

    @Test fun openUserShellAttachesToExistingOrCreatesWithoutPickingAgentTerminal() = runBlocking {
        val client = FakeClient(origin = "agent")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val terminals = HarnessTerminals(scope, { client }, mockk(relaxed = true))
        try {
            val opened = terminals.openUserShell("project-a")
            assertTrue(opened.created)
            assertEquals(1, client.creates)
            assertTrue(terminals.isAgentOwned("project-a", "same-id"))
            val reuse = HarnessTerminals(scope, { FakeClient(origin = "user") }, mockk(relaxed = true)).openUserShell("project-a")
            assertFalse(reuse.created)
            assertEquals("same-id", reuse.id)
        } finally { terminals.interrupted(); scope.cancel() }
    }

    private class FakeClient(
        private val screen: String = "ready",
        private val origin: String = "user",
        private val endFollow: Boolean = false,
        private val window: Int? = null,
    ) : HarnessClient {
        override val state = MutableStateFlow(HarnessConnectionState.READY)
        val writes = mutableListOf<Pair<String, JsonObject>>()
        private val frames = kotlinx.coroutines.channels.Channel<JsonElement>(16)
        fun emitAck(sequence: Int) { check(frames.trySend(buildJsonObject { put("type", "ack"); put("sequence", sequence) }).isSuccess) }
        var creates = 0
        override suspend fun authenticate(launchUrl: String) = HarnessAuthResult.Success("http://127.0.0.1:1234")
        override fun adoptAuthenticatedEndpoint(origin: String, cookieHeader: String) = HarnessAuthResult.Success(origin)
        override suspend fun call(namespace: String, method: String, args: JsonObject, policy: HarnessCallPolicy, requestId: String): HarnessRpcResult {
            assertEquals("terminal", namespace)
            assertFalse("Legacy agent parameter is not a pinned descriptor field", args.containsKey("agent"))
            if (method != "list") assertTrue(args.containsKey("agentId"))
            return HarnessRpcResult.Success(when (method) {
                "list" -> JsonArray(listOf(info(args.getValue("sessionId").jsonPrimitive.content)))
                "create" -> { creates++; JsonNull }
                else -> error("Unexpected terminal operation: $method")
            })
        }
        override fun stream(namespace: String, method: String, args: JsonObject, policy: HarnessStreamPolicy): Flow<JsonElement> = flow {
            assertEquals("terminal", namespace); assertEquals("retain", method)
            emit(buildJsonObject { put("type", "retained") })
            awaitCancellation()
        }
        override fun duplexStream(namespace: String, method: String, args: JsonObject, uplink: HarnessStreamUplink): Flow<JsonElement> = flow {
            assertEquals("terminal", namespace); assertEquals("attach", method)
            assertFalse(args.containsKey("agent")); assertFalse(args.containsKey("attachmentId")); assertTrue(args.containsKey("agentId"))
            val agentId = args.getValue("agentId").jsonPrimitive.content
            uplink.bind("stream-$agentId") { text ->
                writes += agentId to Json.parseToJsonElement(text).jsonObject.getValue("value").jsonObject; true
            }
            try {
                emit(buildJsonObject {
                    put("type", "snapshot"); put("sequence", 0); put("screen", screen); put("writable", true)
                    put("info", info(agentId))
                    window?.let { put("inputWindow", buildJsonObject { put("maxBytes", it); put("frameOverheadBytes", 40) }) }
                })
                if (!endFollow) for (frame in frames) emit(frame)
            } finally { uplink.unbind() }
        }
        override fun close() = Unit
        private fun info(session: String) = buildJsonObject {
            put("id", "same-id"); put("title", session); put("cwd", "/workspace/projects/$session"); put("state", "running"); put("origin", origin)
        }
    }
}
