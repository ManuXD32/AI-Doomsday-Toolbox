package com.example.llamadroid.ui.agent.harness

import com.example.llamadroid.harness.HARNESS_COMPACT_PRESET_ID
import com.example.llamadroid.harness.HarnessToolsMode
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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class NativeHarnessToolsPresetTest {
    private class PresetClient(private val ids: List<String>) : HarnessClient {
        override val state = MutableStateFlow(HarnessConnectionState.READY)
        val creates = CopyOnWriteArrayList<JsonObject>()
        val selects = CopyOnWriteArrayList<JsonObject>()
        override suspend fun call(
            namespace: String, method: String, args: JsonObject, policy: HarnessCallPolicy, requestId: String,
        ): HarnessRpcResult = when ("$namespace/$method") {
            "session/create" -> {
                creates += args["request"]!!.jsonObject
                HarnessRpcResult.Success(buildJsonObject { put("sessionId", "session-new") })
            }
            "agentPresets/list" -> HarnessRpcResult.Success(buildJsonObject {
                put("presets", JsonArray(ids.mapIndexed { i, id ->
                    buildJsonObject { put("id", id); put("isDefault", i == 0) }
                }))
            })
            "agentPresets/select" -> { selects += args; HarnessRpcResult.Success(JsonNull) }
            else -> HarnessRpcResult.Success(JsonNull)
        }
        override fun stream(namespace: String, method: String, args: JsonObject, policy: HarnessStreamPolicy): Flow<JsonElement> = emptyFlow()
        override suspend fun authenticate(launchUrl: String): HarnessAuthResult = HarnessAuthResult.Success("http://127.0.0.1")
        override fun adoptAuthenticatedEndpoint(origin: String, cookieHeader: String): HarnessAuthResult = HarnessAuthResult.Success(origin)
        override fun close() = Unit
    }

    private fun controller(client: PresetClient, mode: HarnessToolsMode) = NativeHarnessController(
        parentScope = CoroutineScope(Dispatchers.Unconfined + Job()),
        clientProvider = { client },
        runtime = NativeHarnessRuntimeCallbacks(
            current = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.RUNNING) },
            start = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.RUNNING) },
            stop = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.STOPPED) },
            forceStop = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.STOPPED) },
        ),
        workspace = NativeHarnessWorkspaceHooks(createSessionArgs = { buildJsonObject { put("workspaceId", "w") } }),
        toolsModeStore = NativeHarnessToolsModeStore.InMemory(mode),
    )

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 2_000_000_000L
        while (System.nanoTime() < deadline) { if (condition()) return; Thread.sleep(1) }
        assertTrue("Harness action was not handled", condition())
    }

    @Test
    fun startCompactChatPassesThePresetOnCreate() {
        val client = PresetClient(listOf("standard", HARNESS_COMPACT_PRESET_ID))
        val controller = controller(client, HarnessToolsMode.AUTO)
        try {
            controller.dispatch(NativeHarnessUiAction.StartCompactChat)
            waitUntil { client.creates.isNotEmpty() }
            assertEquals(HARNESS_COMPACT_PRESET_ID, client.creates.single()["agentPreset"]!!.jsonPrimitive.content)
        } finally { controller.close() }
    }

    @Test
    fun missingCompactPresetStillCreatesTheSessionWithoutOne() {
        val client = PresetClient(listOf("standard"))
        val controller = controller(client, HarnessToolsMode.COMPACT)
        try {
            controller.dispatch(NativeHarnessUiAction.CreateSession)
            waitUntil { client.creates.isNotEmpty() }
            assertFalse(client.creates.single().containsKey("agentPreset"))
        } finally { controller.close() }
    }

    @Test
    fun autoWithUnknownModelWindowAndFullAddNoPreset() {
        val client = PresetClient(listOf("standard", HARNESS_COMPACT_PRESET_ID))
        val controller = controller(client, HarnessToolsMode.FULL)
        try {
            controller.dispatch(NativeHarnessUiAction.CreateSession)
            waitUntil { client.creates.isNotEmpty() }
            assertNull(client.creates.single()["agentPreset"])
        } finally { controller.close() }
    }

    @Test
    fun settingTheModePersistsAndPublishesIt() {
        val client = PresetClient(listOf("standard", HARNESS_COMPACT_PRESET_ID))
        val store = NativeHarnessToolsModeStore.InMemory()
        val controller = NativeHarnessController(
            parentScope = CoroutineScope(Dispatchers.Unconfined + Job()),
            clientProvider = { client },
            runtime = NativeHarnessRuntimeCallbacks(
                current = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.RUNNING) },
                start = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.RUNNING) },
                stop = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.STOPPED) },
                forceStop = { HarnessRuntimeUiState(status = HarnessRuntimeStatus.STOPPED) },
            ),
            toolsModeStore = store,
        )
        try {
            controller.dispatch(NativeHarnessUiAction.SetHarnessToolsMode(HarnessToolsMode.COMPACT))
            waitUntil { store.read() == HarnessToolsMode.COMPACT }
            waitUntil { controller.state.value.agentPresets.toolsMode == HarnessToolsMode.COMPACT }
        } finally { controller.close() }
    }

    @Test
    fun suggestionOnlyForStartedChatsOnSmallNonCompactModels() {
        fun state(window: Long?, started: Boolean, preset: String?, mode: HarnessToolsMode = HarnessToolsMode.AUTO) =
            NativeHarnessUiState(
                selectedSessionId = "s",
                transcript = if (started) listOf(HarnessTranscriptItem("n", HarnessTranscriptRole.USER, "hello")) else emptyList(),
                provider = HarnessProviderUiState(
                    selectedProviderId = "p", selectedModel = "m",
                    providers = listOf(HarnessProviderOption("p", "P", models = listOf("m"), modelContextWindows = mapOf("m" to window))),
                ),
                agentPresets = HarnessAgentPresetUiState(toolsMode = mode, sessionPresetId = preset),
            )
        assertTrue(harnessShouldSuggestCompact(state(8_192L, true, "standard")))
        assertFalse(harnessShouldSuggestCompact(state(8_192L, false, "standard")))
        assertFalse(harnessShouldSuggestCompact(state(8_192L, true, HARNESS_COMPACT_PRESET_ID)))
        assertFalse(harnessShouldSuggestCompact(state(131_072L, true, "standard")))
        assertFalse(harnessShouldSuggestCompact(state(null, true, "standard")))
        assertFalse(harnessShouldSuggestCompact(state(8_192L, true, "standard", HarnessToolsMode.FULL)))
    }
}
