package com.example.llamadroid.ui.agent.harness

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
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Stateful fake of the dsh 0.2.2 settings/credentials services (shapes verified against real frames). */
class NativeHarnessProviderGatewayTest {
    private val request = NativeHarnessCustomProviderRequest(
        route = "qa-route",
        api = "openai-completions",
        baseUrl = "http://127.0.0.1:8080/v1",
        apiKey = "super-private-key",
        models = emptyList(),
    )

    @Test
    fun createWritesProfileWithReferenceThenStoresKeyOutsideSettings() = runBlocking {
        val client = Client()
        val result = NativeHarnessProviderGateway.create(client, request)

        assertTrue(result is HarnessRpcResult.Success)
        assertEquals(listOf("describe", "mutate", "credentials.set"), client.log)
        val profile = client.user["qa-route"] ?: error("profile missing")
        assertEquals("QA_ROUTE_API_KEY", profile["apiKeyEnv"]?.jsonPrimitive?.content)
        assertFalse(client.settingsJson().contains("super-private-key"))
        assertEquals("super-private-key", client.credentials["QA_ROUTE_API_KEY"])
        assertEquals(1, client.revision)
    }

    @Test
    fun createRefusesATakenRouteWithoutWriting() = runBlocking {
        val client = Client().also { it.user["qa-route"] = buildJsonObject { put("api", "x") } }
        val result = NativeHarnessProviderGateway.create(client, request) as HarnessRpcResult.Failure

        assertEquals("CUSTOM_PROVIDER_ROUTE_TAKEN", result.error.code)
        assertEquals(listOf("describe"), client.log)
    }

    @Test
    fun createRemovesTheProfileAgainWhenTheKeyCannotBeStored() = runBlocking {
        val client = Client().also { it.failCredentialSet = true }
        val result = NativeHarnessProviderGateway.create(client, request) as HarnessRpcResult.Failure

        assertEquals("credentials/failed", result.error.code)
        assertEquals("Provider settings operation failed", result.error.message)
        assertTrue(client.user.isEmpty())
        assertFalse(result.error.message.contains("super-private-key"))
    }

    @Test
    fun conflictIsRetriedOnceWithAFreshRevisionThenReported() = runBlocking {
        val once = Client().also { it.conflictsLeft = 1 }
        assertTrue(NativeHarnessProviderGateway.create(once, request.copy(apiKey = "")) is HarnessRpcResult.Success)
        assertEquals(listOf("describe", "mutate", "describe", "mutate"), once.log)

        val always = Client().also { it.conflictsLeft = 5 }
        val failure = NativeHarnessProviderGateway.create(always, request.copy(apiKey = "")) as HarnessRpcResult.Failure
        assertEquals("settings/conflict", failure.error.code)
        assertEquals(2, always.log.count { it == "mutate" })
        assertTrue(always.user.isEmpty())
    }

    @Test
    fun saveKeyStoresSecretThenReferenceAndRollsBackOnlyWhenNoKeyExisted() = runBlocking {
        val fresh = Client().also { it.user["qa-route"] = buildJsonObject { put("api", "x") } }
        NativeHarnessProviderGateway.updateCredential(fresh, binding(), "QA_ROUTE_API_KEY", "k1")
        assertEquals(listOf("describe", "credentials.set", "describe", "mutate"), fresh.log)
        assertEquals("QA_ROUTE_API_KEY", fresh.user["qa-route"]?.get("apiKeyEnv")?.jsonPrimitive?.content)

        val failing = Client().also {
            it.user["qa-route"] = buildJsonObject { put("api", "x") }
            it.conflictsLeft = 9
        }
        val result = NativeHarnessProviderGateway.updateCredential(failing, binding(), "QA_ROUTE_API_KEY", "k1")
        assertTrue(result is HarnessRpcResult.Failure)
        assertTrue(failing.credentials.isEmpty())

        val keyed = Client().also {
            it.user["qa-route"] = buildJsonObject { put("apiKeyEnv", "OLD_KEY") }
            it.credentials["OLD_KEY"] = "old"
            it.conflictsLeft = 9
        }
        NativeHarnessProviderGateway.updateCredential(keyed, binding(), "QA_ROUTE_API_KEY", "k2")
        assertEquals("old", keyed.credentials["OLD_KEY"])
        assertTrue(keyed.log.none { it == "credentials.unset" })
    }

    @Test
    fun clearKeyUnsetsReferenceBeforeSecret() = runBlocking {
        val client = Client().also {
            it.user["qa-route"] = buildJsonObject { put("api", "openai-completions"); put("apiKeyEnv", "QA_ROUTE_API_KEY") }
            it.credentials["QA_ROUTE_API_KEY"] = "k"
        }
        val result = NativeHarnessProviderGateway.updateCredential(client, binding(), "QA_ROUTE_API_KEY", null)

        assertTrue(result is HarnessRpcResult.Success)
        assertEquals(listOf("describe", "mutate", "credentials.unset"), client.log)
        assertTrue(client.credentials.isEmpty())
        assertFalse(client.user["qa-route"]!!.containsKey("apiKeyEnv"))
    }

    @Test
    fun saveKeyOnACatalogRowCreatesAProfileWithOnlyApiKeyEnvAndClearRemovesTheRoute() = runBlocking {
        val client = Client().also { it.catalog = listOf("openai") }
        val openai = binding().copy(providerId = "openai", settingsPath = listOf("providers", "openai"))
        val saved = NativeHarnessProviderGateway.updateCredential(client, openai, "OPENAI_API_KEY", "sk-1")

        assertTrue(saved is HarnessRpcResult.Success)
        assertEquals(setOf("apiKeyEnv"), client.user["openai"]!!.keys)
        assertEquals("sk-1", client.credentials["OPENAI_API_KEY"])

        val cleared = NativeHarnessProviderGateway.updateCredential(client, openai, "OPENAI_API_KEY", null)
        assertTrue(cleared is HarnessRpcResult.Success)
        assertTrue(client.user.isEmpty())
        assertTrue(client.credentials.isEmpty())
    }

    @Test
    fun saveKeyForAMissingCustomRouteIsRejectedBeforeStoringTheSecret() = runBlocking {
        val client = Client().also { it.catalog = listOf("openai") }
        val result = NativeHarnessProviderGateway.updateCredential(client, binding(), "QA_ROUTE_API_KEY", "k")

        assertEquals("PROVIDER_NOT_DECLARED", (result as HarnessRpcResult.Failure).error.code)
        assertTrue(client.credentials.isEmpty())
        assertTrue(client.log.none { it == "credentials.set" || it == "mutate" })
    }

    @Test
    fun clearKeyKeepsTheRouteWhenTheProfileHasMoreThanTheReference() = runBlocking {
        val client = Client().also {
            it.user["qa-route"] = buildJsonObject { put("api", "x"); put("apiKeyEnv", "QA_ROUTE_API_KEY") }
            it.credentials["QA_ROUTE_API_KEY"] = "k"
        }
        NativeHarnessProviderGateway.updateCredential(client, binding(), "QA_ROUTE_API_KEY", null)
        assertEquals(setOf("api"), client.user["qa-route"]!!.keys)
    }

    @Test
    fun deleteRefusesBuiltInProfilesAndRemovesOnlyTheDerivedCredential() = runBlocking {
        val builtIn = Client().also {
            it.user["qa-route"] = buildJsonObject { put("api", "x") }
            it.base["qa-route"] = buildJsonObject { put("api", "x") }
        }
        val refused = NativeHarnessProviderGateway.delete(builtIn, binding()) as HarnessRpcResult.Failure
        assertEquals("PROVIDER_NOT_REMOVABLE", refused.error.code)
        assertEquals(listOf("describe"), builtIn.log)

        val derived = Client().also {
            it.user["qa-route"] = buildJsonObject { put("apiKeyEnv", "QA_ROUTE_API_KEY") }
            it.credentials["QA_ROUTE_API_KEY"] = "k"
        }
        assertTrue(NativeHarnessProviderGateway.delete(derived, binding()) is HarnessRpcResult.Success)
        assertTrue(derived.user.isEmpty())
        assertTrue(derived.credentials.isEmpty())

        val shared = Client().also {
            it.user["qa-route"] = buildJsonObject { put("apiKeyEnv", "SHARED_KEY") }
            it.credentials["SHARED_KEY"] = "k"
        }
        assertTrue(NativeHarnessProviderGateway.delete(shared, binding()) is HarnessRpcResult.Success)
        assertEquals("k", shared.credentials["SHARED_KEY"])
    }

    @Test
    fun hostErrorCodesSurviveButMessagesAreRedacted() = runBlocking {
        val client = Client().also { it.describeError = HarnessRpcError("gateway/internal", "token=secret") }
        val result = NativeHarnessProviderGateway.create(client, request) as HarnessRpcResult.Failure
        assertEquals("gateway/internal", result.error.code)
        assertEquals("Provider settings operation failed", result.error.message)
    }

    private fun binding(): NativeHarnessProviderBinding = NativeHarnessProviderBinding(
        providerId = "qa-route",
        displayName = "QA route",
        settingsNamespace = NATIVE_CUSTOM_PROVIDER_SETTINGS_NAMESPACE,
        settingsPath = listOf("providers", "qa-route"),
        revision = 7,
        value = buildJsonObject {},
        apiKeyReference = null,
        writable = true,
    )

    private class Client : HarnessClient {
        val user = linkedMapOf<String, JsonObject>()
        val base = linkedMapOf<String, JsonObject>()
        val credentials = linkedMapOf<String, String>()
        val log = mutableListOf<String>()
        var revision = 0
        var conflictsLeft = 0
        var failCredentialSet = false
        var describeError: HarnessRpcError? = null
        /** Providers listed by `llm/listConfigurableProviders` as `declared:false` catalog rows. */
        var catalog: List<String> = emptyList()
        override val state = MutableStateFlow(HarnessConnectionState.READY)

        fun settingsJson(): String = user.toString()

        private fun providers(map: Map<String, JsonObject>) = buildJsonObject {
            putJsonObject("providers") { map.forEach { (k, v) -> put(k, v) } }
        }

        override suspend fun call(
            namespace: String,
            method: String,
            args: JsonObject,
            policy: HarnessCallPolicy,
            requestId: String,
        ): HarnessRpcResult {
            when ("$namespace.$method") {
                "settings.describe" -> {
                    log += "describe"
                    describeError?.let { return HarnessRpcResult.Failure(it) }
                    return HarnessRpcResult.Success(buildJsonObject {
                        put("writable", true)
                        putJsonArray("namespaces") {
                            add(buildJsonObject {
                                put("ns", "llm-pi-ai")
                                put("revision", revision)
                                put("value", providers(base + user))
                                put("user", providers(user))
                                put("base", providers(base))
                            })
                        }
                    })
                }
                "settings.mutate" -> {
                    log += "mutate"
                    if (conflictsLeft > 0) {
                        conflictsLeft -= 1
                        val stale = revision
                        revision += 1
                        return HarnessRpcResult.Failure(HarnessRpcError("settings/conflict", "expected $stale"))
                    }
                    if (args["expectedRevision"]?.jsonPrimitive?.content?.toInt() != revision) {
                        return HarnessRpcResult.Failure(HarnessRpcError("settings/conflict", "stale"))
                    }
                    args["ops"]!!.jsonArray.forEach { apply(it.jsonObject) }
                    revision += 1
                    return HarnessRpcResult.Success(buildJsonObject { put("ns", "llm-pi-ai"); put("revision", revision) })
                }
                "llm.listConfigurableProviders" -> {
                    log += "list"
                    return HarnessRpcResult.Success(kotlinx.serialization.json.buildJsonArray {
                        catalog.forEach { id ->
                            add(buildJsonObject {
                                put("provider", id)
                                put("settingsNs", "llm-pi-ai")
                                putJsonArray("settingsPath") { add(JsonPrimitive("providers")); add(JsonPrimitive(id)) }
                                put("declared", false)
                            })
                        }
                    })
                }
                "credentials.set" -> {
                    log += "credentials.set"
                    if (failCredentialSet) return HarnessRpcResult.Failure(HarnessRpcError("credentials/failed", "key=${args["value"]}"))
                    credentials[args["ref"]!!.jsonPrimitive.content] = args["value"]!!.jsonPrimitive.content
                }
                "credentials.unset" -> {
                    log += "credentials.unset"
                    credentials.remove(args["ref"]!!.jsonPrimitive.content)
                }
            }
            return HarnessRpcResult.Success(JsonNull)
        }

        private fun apply(op: JsonObject) {
            val path = op["path"]!!.jsonArray.map { it.jsonPrimitive.content }
            val route = path[1]
            if (op["op"]!!.jsonPrimitive.content == "unset") {
                if (path.size == 2) user.remove(route)
                else user[route] = JsonObject(user[route].orEmpty() - path[2])
            } else if (path.size == 2) {
                user[route] = op["value"]!!.jsonObject
            } else {
                user[route] = JsonObject(user[route].orEmpty() + (path[2] to op["value"]!!))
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
