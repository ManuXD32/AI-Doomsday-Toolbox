package com.example.llamadroid.ui.agent.harness

import com.example.llamadroid.service.compaction.inferNativeHarnessContextWindow
import com.example.llamadroid.harness.client.HarnessAuthResult
import com.example.llamadroid.harness.client.HarnessCallPolicy
import com.example.llamadroid.harness.client.HarnessClient
import com.example.llamadroid.harness.client.HarnessConnectionState
import com.example.llamadroid.harness.client.HarnessRpcError
import com.example.llamadroid.harness.client.HarnessRpcResult
import com.example.llamadroid.harness.client.HarnessStreamPolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One-step connect flow and saved-provider discovery fallbacks. */
class NativeHarnessProviderConnectTest {
    private val request = NativeHarnessCustomProviderRequest(
        route = "qa-route",
        api = "openai-completions",
        baseUrl = "http://127.0.0.1:8080/v1",
        apiKey = "private-key",
        models = emptyList(),
    )
    private val found = listOf(
        HarnessDiscoveredModelUi("alpha", name = "Alpha", contextWindow = 32768, maxTokens = 4096, inputModalities = listOf("text", "audio")),
        HarnessDiscoveredModelUi("beta"),
    )

    private class Harness(var discovery: suspend (NativeHarnessCustomProviderRequest) -> List<HarnessDiscoveredModelUi>) {
        val client = Client()
        var state = NativeHarnessUiState()
        val refreshes = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val seenKeys = mutableListOf<String>()
        var taken = emptySet<String>()
        val actions = NativeHarnessSettingsActions(
            clientProvider = { client },
            stateProvider = { state },
            revisionProvider = { 0 },
            takenProviderRoutes = { taken },
            mutate = { transform -> state = transform(state) },
            refresh = { refreshes += "settings" },
            reportFailure = { code, _ -> errors += code },
            refreshModelCatalog = { refreshes += "catalog" },
            draftDiscovery = { seenKeys += it.apiKey; discovery(it) },
        )
    }

    @Test
    fun connectSavesAllFoundModelsAndEndsDone() = runBlocking {
        val h = Harness { found }
        h.actions.connectProvider(request, saveWithoutModels = false)

        assertEquals(HarnessProviderConnectUi.Phase.DONE, h.state.provider.connect.phase)
        assertEquals("qa-route", h.state.provider.connect.savedProviderId)
        assertEquals(2, h.state.provider.connect.modelCount)
        assertEquals(listOf("settings", "catalog"), h.refreshes)
        assertTrue(h.errors.isEmpty())
        val models = h.client.profile!!["models"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("alpha", "beta"), models.map { it["id"]!!.jsonPrimitive.content })
        assertEquals("32768", models[0]["contextWindow"]!!.jsonPrimitive.content)
        assertEquals(listOf("text"), models[0]["input"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("private-key", h.client.credentials["QA_ROUTE_API_KEY"])
    }

    @Test
    fun llamaSwapRowsWithoutContextGetInferredOrDefaultContext() = runBlocking {
        // Shape of a real llama-swap /v1/models row: id and name only (ids are invented).
        val rows = listOf(
            HarnessDiscoveredModelUi("qwen-coder-30b-65k", name = "Qwen Coder 30B 65k"),
            HarnessDiscoveredModelUi("gemma-27b"),
            HarnessDiscoveredModelUi("glm_9b_128k_q4_k_m"),
            HarnessDiscoveredModelUi("reported", contextWindow = 8192),
        )
        val h = Harness { rows }
        h.actions.connectProvider(request.copy(defaultContextWindow = 16384), saveWithoutModels = false)
        val models = h.client.profile!!["models"]!!.jsonArray.map { it.jsonObject }
        assertEquals(
            listOf("65536", "16384", "131072", "8192"),
            models.map { it["contextWindow"]!!.jsonPrimitive.content },
        )
        val plain = Harness { rows }
        plain.actions.connectProvider(request, saveWithoutModels = false)
        assertEquals(
            "32768",
            plain.client.profile!!["models"]!!.jsonArray.map { it.jsonObject }[1]["contextWindow"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun contextTokensInIdsFollowTheSizeRules() {
        assertEquals(65_536L, inferNativeHarnessContextWindow("model_65k"))
        assertEquals(131_072L, inferNativeHarnessContextWindow("m-131k"))
        assertEquals(262_144L, inferNativeHarnessContextWindow("m 262K"))
        assertEquals(32_768L, inferNativeHarnessContextWindow("x-32K-instruct"))
        assertEquals(131_072L, inferNativeHarnessContextWindow("x-128k"))
        assertEquals(100_000L, inferNativeHarnessContextWindow("x-100k"))
        assertNull(inferNativeHarnessContextWindow("qwen3-30b", "Gemma 9B"))
        assertNull(inferNativeHarnessContextWindow("tiny-1k"))
        assertNull(inferNativeHarnessContextWindow("huge-9000k"))
        assertNull(inferNativeHarnessContextWindow("llama-q4k"))
        assertEquals(65_536L, inferNativeHarnessContextWindow("plain", "Name 65k"))
    }

    @Test
    fun setUnknownContextsKeepsUserValues() {
        val out = setNativeHarnessUnknownContexts(
            """[{"id":"a","contextWindow":8192},{"id":"b","name":"B"}]""", 32768,
        )!!
        val rows = parseHarnessJsonValue(out)!!.jsonArray.map { it.jsonObject }
        assertEquals("8192", rows[0]["contextWindow"]!!.jsonPrimitive.content)
        assertEquals("32768", rows[1]["contextWindow"]!!.jsonPrimitive.content)
        assertEquals("B", rows[1]["name"]!!.jsonPrimitive.content)
    }

    @Test
    fun discoveryFailureOrEmptyFailsWithoutSavingUnlessSaveWithoutModels() = runBlocking {
        val failing = Harness { throw NativeHarnessDraftDiscoveryException("PROVIDER_DISCOVERY_NETWORK") }
        failing.actions.connectProvider(request, saveWithoutModels = false)
        assertEquals(HarnessProviderConnectUi.Phase.FAILED, failing.state.provider.connect.phase)
        assertEquals("PROVIDER_DISCOVERY_NETWORK", failing.state.provider.connect.errorCode)
        assertNull(failing.client.profile)
        assertTrue(failing.errors.isEmpty())

        val empty = Harness { emptyList() }
        empty.actions.connectProvider(request, saveWithoutModels = false)
        assertEquals("PROVIDER_DISCOVERY_EMPTY", empty.state.provider.connect.errorCode)
        assertNull(empty.client.profile)

        val manual = Harness { throw NativeHarnessDraftDiscoveryException("PROVIDER_DISCOVERY_NETWORK") }
        manual.actions.connectProvider(request, saveWithoutModels = true)
        assertEquals(HarnessProviderConnectUi.Phase.DONE, manual.state.provider.connect.phase)
        assertEquals(0, manual.state.provider.connect.modelCount)
        assertEquals("[]", manual.client.profile!!["models"].toString())
    }

    @Test
    fun takenRouteFailsInsideConnectNotInTheGlobalNotice() = runBlocking {
        val h = Harness { found }.also { it.taken = setOf("qa-route") }
        h.actions.connectProvider(request, saveWithoutModels = false)

        assertEquals("CUSTOM_PROVIDER_ROUTE_TAKEN", h.state.provider.connect.errorCode)
        assertTrue(h.errors.isEmpty())
        assertNull(h.client.profile)

        h.actions.dismissProviderConnect()
        assertEquals(HarnessProviderConnectUi(), h.state.provider.connect)
    }

    @Test
    fun savedProviderDiscoveryFallsBackWhenKeylessAndAsksForAKeyWhenKeyed() = runBlocking {
        val keyless = discoveryHarness(credentialConfigured = false)
        keyless.actions.discover("qa-route")
        assertEquals(listOf("alpha", "beta"), keyless.config().discovery.candidates.map { it.id })
        assertEquals(listOf(""), keyless.keys)

        val keyed = discoveryHarness(credentialConfigured = true)
        keyed.actions.discover("qa-route")
        assertEquals("PROVIDER_DISCOVERY_KEY_NEEDED", keyed.config().discovery.errorCode)
        assertTrue(keyed.keys.isEmpty())
        assertEquals(listOf("PROVIDER_DISCOVERY_KEY_NEEDED"), keyed.errors)

        keyed.actions.discover("qa-route", transientKey = "typed-key")
        assertEquals(listOf("typed-key"), keyed.keys)
        assertEquals(2, keyed.config().discovery.candidates.size)
        // The transient key never reaches the host RPC or state.
        assertTrue(keyed.client.log.none { it.contains("typed-key") })
        assertTrue(keyed.config().toString().let { !it.contains("typed-key") })
    }

    private class DiscoveryHarness(val credentialConfigured: Boolean, val client: Client) {
        var config = HarnessProviderConfigUi(id = "qa-route", name = "QA", credentialConfigured = credentialConfigured)
        val keys = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val actions = NativeHarnessProviderDiscoveryActions(
            clientProvider = { client },
            configProvider = { config },
            settingsNamespaceProvider = { NATIVE_CUSTOM_PROVIDER_SETTINGS_NAMESPACE },
            updateConfig = { _, transform -> config = transform(config) },
            reportFailure = { code, _ -> errors += code },
            reportSuccess = {},
            draftDiscovery = { keys += it.apiKey; listOf(HarnessDiscoveredModelUi("alpha"), HarnessDiscoveredModelUi("beta")) },
        )
        fun config() = config
    }

    private fun discoveryHarness(credentialConfigured: Boolean) =
        DiscoveryHarness(credentialConfigured, Client(discoverFails = true))

    private class Client(private val discoverFails: Boolean = false) : HarnessClient {
        var profile: JsonObject? = null
        val credentials = linkedMapOf<String, String>()
        val log = mutableListOf<String>()
        override val state = MutableStateFlow(HarnessConnectionState.READY)

        override suspend fun call(
            namespace: String,
            method: String,
            args: JsonObject,
            policy: HarnessCallPolicy,
            requestId: String,
        ): HarnessRpcResult {
            log += "$namespace.$method"
            return when ("$namespace.$method") {
                "settings.describe" -> HarnessRpcResult.Success(buildJsonObject {
                    putJsonArray("namespaces") {
                        add(buildJsonObject {
                            put("ns", "llm-pi-ai")
                            put("revision", 0)
                            putJsonObject("value") {}
                            putJsonObject("user") {}
                        })
                    }
                })
                "settings.mutate" -> {
                    profile = args["ops"]!!.jsonArray.single().jsonObject["value"]?.jsonObject
                    HarnessRpcResult.Success(buildJsonObject { put("revision", 1) })
                }
                "credentials.set" -> {
                    credentials[args["ref"]!!.jsonPrimitive.content] = args["value"]!!.jsonPrimitive.content
                    HarnessRpcResult.Success(JsonNull)
                }
                "adt.providerDiscovery" ->
                    if (discoverFails) HarnessRpcResult.Failure(HarnessRpcError("gateway/internal", "x"))
                    else HarnessRpcResult.Success(JsonNull)
                else -> HarnessRpcResult.Success(JsonNull)
            }
        }

        override fun stream(
            namespace: String,
            method: String,
            args: JsonObject,
            policy: HarnessStreamPolicy,
        ): Flow<JsonElement> = emptyFlow()

        override suspend fun authenticate(launchUrl: String): HarnessAuthResult =
            HarnessAuthResult.Success("http://127.0.0.1")

        override fun adoptAuthenticatedEndpoint(origin: String, cookieHeader: String): HarnessAuthResult =
            HarnessAuthResult.Success(origin)

        override fun close() = Unit
    }
}
