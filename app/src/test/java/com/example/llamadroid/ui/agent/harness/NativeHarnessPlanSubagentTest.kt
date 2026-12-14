package com.example.llamadroid.ui.agent.harness

import com.example.llamadroid.harness.HarnessSubagentConfig
import com.example.llamadroid.harness.HarnessSubagentStore
import com.example.llamadroid.harness.applySubagentConfig
import com.example.llamadroid.harness.client.HarnessAuthResult
import com.example.llamadroid.harness.client.HarnessCallPolicy
import com.example.llamadroid.harness.client.HarnessClient
import com.example.llamadroid.harness.client.HarnessConnectionState
import com.example.llamadroid.harness.client.HarnessRpcResult
import com.example.llamadroid.harness.client.HarnessStreamPolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class NativeHarnessPlanSubagentTest {
    private class RecordingClient(private val commandsList: String = "[]") : HarnessClient {
        override val state = MutableStateFlow(HarnessConnectionState.READY)
        val calls = CopyOnWriteArrayList<Pair<String, JsonObject>>()
        override suspend fun call(
            namespace: String, method: String, args: JsonObject, policy: HarnessCallPolicy, requestId: String,
        ): HarnessRpcResult {
            calls += "$namespace/$method" to args
            return when ("$namespace/$method") {
                "commands/execute" -> HarnessRpcResult.Success(Json.parseToJsonElement(
                    """{"commandId":"c","result":{"kind":"success","text":"ok"}}"""))
                "commands/list" -> HarnessRpcResult.Success(Json.parseToJsonElement(commandsList))
                else -> HarnessRpcResult.Success(buildJsonObject { put("ok", true) })
            }
        }
        override fun stream(namespace: String, method: String, args: JsonObject, policy: HarnessStreamPolicy): Flow<JsonElement> = emptyFlow()
        override suspend fun authenticate(launchUrl: String): HarnessAuthResult = HarnessAuthResult.Success("http://127.0.0.1")
        override fun adoptAuthenticatedEndpoint(origin: String, cookieHeader: String): HarnessAuthResult = HarnessAuthResult.Success(origin)
        override fun close() = Unit
    }

    private fun actions(client: RecordingClient, store: HarnessSubagentStore, holder: Array<NativeHarnessUiState>) =
        NativeHarnessPlanSubagentActions(
            clientProvider = { client },
            selectedSessionProvider = { holder[0].selectedSessionId },
            mutate = { transform -> holder[0] = transform(holder[0]) },
            reportFailure = { code, _ -> error("unexpected failure $code") },
            store = store,
        )

    @Test
    fun planProjectionParsesActiveAndPending() {
        val parsed = harnessParsePlanProjection(Json.parseToJsonElement("""{"active":true,"pending":2}"""))
        assertEquals(HarnessPlanModeUiState(active = true, pending = 2), parsed)
        assertEquals(HarnessPlanModeUiState(), harnessParsePlanProjection(null))
    }

    @Test
    fun planCommandsRunThroughCommandsExecuteAndFlipTheChip(): Unit = runBlocking {
        val client = RecordingClient()
        val holder = arrayOf(NativeHarnessUiState(selectedSessionId = "s1"))
        val a = actions(client, HarnessSubagentStore.InMemory(), holder)
        a.setPlanMode(true)
        assertTrue(holder[0].planMode.active)
        a.setPlanMode(false)
        assertFalse(holder[0].planMode.active)
        val lines = client.calls.filter { it.first == "commands/execute" }.map { it.second["line"]!!.jsonPrimitive.content }
        assertEquals(listOf("/plan", "/plan off"), lines)
        assertEquals("s1", client.calls.first().second["agentId"]!!.jsonPrimitive.content)
    }

    @Test
    fun subagentConfigMapsToDepthAndLimit() {
        assertEquals(0, HarnessSubagentConfig(enabled = false, limit = 5).maxDepth)
        assertEquals(1, HarnessSubagentConfig(enabled = true).maxDepth)
        assertEquals(8, HarnessSubagentConfig(limit = 99).maxActiveSubagents)
        assertEquals(1, HarnessSubagentConfig(limit = 0).maxActiveSubagents)
        assertEquals(2, HarnessSubagentConfig().limit)
    }

    @Test
    fun applyWritesBothSettingsToTheSubagentNamespace(): Unit = runBlocking {
        val client = RecordingClient()
        assertTrue(client.applySubagentConfig(HarnessSubagentConfig(enabled = false, limit = 4)))
        val args = client.calls.single { it.first == "settings/mutate" }.second
        assertEquals("subagent", args["ns"]!!.jsonPrimitive.content)
        val ops = args["ops"]!!.jsonArray.map { it.jsonObject }
        val byPath = ops.associate { it["path"]!!.jsonArray[0].jsonPrimitive.content to it["value"]!!.jsonPrimitive.int }
        assertEquals(mapOf("maxDepth" to 0, "maxActiveSubagents" to 4), byPath)
        assertTrue(ops.all { it["op"]!!.jsonPrimitive.content == "set" })
    }

    @Test
    fun changingTheSwitchPersistsPublishesAndWrites(): Unit = runBlocking {
        val client = RecordingClient()
        val store = HarnessSubagentStore.InMemory()
        val holder = arrayOf(NativeHarnessUiState())
        actions(client, store, holder).setSubagents(enabled = true, limit = 12)
        assertEquals(HarnessSubagentConfig(true, 8), store.read())
        assertEquals(HarnessSubagentConfig(true, 8), holder[0].subagents)
        assertEquals(1, client.calls.count { it.first == "settings/mutate" })
    }

    @Test
    fun defaultsReachDshOncePerClientOnReady(): Unit = runBlocking {
        val client = RecordingClient()
        val holder = arrayOf(NativeHarnessUiState())
        val a = actions(client, HarnessSubagentStore.InMemory(), holder)
        a.applyOnReady(client)
        a.applyOnReady(client)
        assertEquals(1, client.calls.count { it.first == "settings/mutate" })
        val ops = client.calls.single().second["ops"]!!.jsonArray.map { it.jsonObject["value"]!!.jsonPrimitive.int }
        assertEquals(listOf(1, 2), ops)
    }

    @Test
    fun planInsertsAndActivatesOnlyWhenOff() {
        assertEquals(HarnessClientCommandAction.INSERT_AND_PLAN, harnessClientCommandAction("plan", emptyList(), false))
        assertEquals(HarnessClientCommandAction.INSERT, harnessClientCommandAction("plan", emptyList(), true))
        assertEquals(HarnessClientCommandAction.OPEN_MODEL, harnessClientCommandAction("model", emptyList(), false))
    }

    @Test
    fun hintedCommandsInsertInsteadOfExecuting() {
        val commands = listOf(HarnessCommandUi("/goal", "Set a goal", hint = "<objective>"))
        assertEquals(HarnessClientCommandAction.INSERT, harnessClientCommandAction("goal", commands, false))
        assertEquals(HarnessClientCommandAction.EXECUTE, harnessClientCommandAction("goal", emptyList(), false))
    }

    @Test
    fun commandCatalogKeepsInputHint(): Unit = runBlocking {
        var state = NativeHarnessUiState(selectedSessionId = "one")
        val client = RecordingClient("""[{"name":"goal","description":"d","input":{"hint":"<objective>"}},{"name":"clear"}]""")
        NativeHarnessReferenceCatalogs({ client }, { state.selectedSessionId }, { it === client },
            { state = it(state) }, { _, _ -> error("unexpected failure") }).commands(true)
        assertEquals(listOf("<objective>", null), state.commands.map { it.hint })
    }
}
