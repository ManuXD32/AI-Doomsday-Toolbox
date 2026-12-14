package com.example.llamadroid.ui.agent.harness

import com.example.llamadroid.harness.client.HarnessClient
import com.example.llamadroid.harness.client.HarnessRpcError
import com.example.llamadroid.harness.client.HarnessRpcResult
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray

/**
 * Custom-provider transactions built only from the official dsh 0.2.2 services
 * (`settings/describe`, `settings/mutate`, `credentials/set|unset`). Profile and secret
 * writes are ordered and compensated here because the bridge `adt/provider*` routes call
 * a settings service method that no longer exists. A key is only ever sent to
 * `credentials/set`; it never reaches settings JSON, state, logs or errors.
 */
internal object NativeHarnessProviderGateway {
    internal const val FAILURE_MESSAGE = "Provider settings operation failed"
    private const val NAMESPACE = NATIVE_CUSTOM_PROVIDER_SETTINGS_NAMESPACE
    private val safeCode = Regex("^[A-Za-z0-9_./:-]{1,128}$")

    /** One consistent read of the `llm-pi-ai` namespace for a single route. */
    private class Snapshot(
        val revision: Int,
        val profile: kotlinx.serialization.json.JsonObject?,
        val user: kotlinx.serialization.json.JsonObject?,
        val base: kotlinx.serialization.json.JsonObject?,
    ) {
        val apiKeyEnv: String? get() = (profile ?: user)?.string("apiKeyEnv")?.trim()?.takeIf(String::isNotEmpty)
        val exists: Boolean get() = profile != null || user != null || base != null
    }

    private sealed interface Plan {
        class Ops(val operations: JsonArray) : Plan
        class Reject(val code: String) : Plan
        /** Nothing to write; treat as success. */
        data object Noop : Plan
    }

    /** Source-compatible entry for callers that still pass a revision; the gateway always re-reads it. */
    @Suppress("UNUSED_PARAMETER")
    suspend fun create(
        client: HarnessClient,
        request: NativeHarnessCustomProviderRequest,
        expectedRevision: Int,
    ): HarnessRpcResult = create(client, request)

    /** Create `providers.<route>`; a key is stored after the profile and the profile is removed if that fails. */
    suspend fun create(client: HarnessClient, request: NativeHarnessCustomProviderRequest): HarnessRpcResult {
        val route = request.route
        val key = request.apiKey.trim()
        val written = mutate(client, route) { snapshot ->
            if (snapshot.exists) Plan.Reject("CUSTOM_PROVIDER_ROUTE_TAKEN")
            else Plan.Ops(operation(NativeHarnessCapabilities.setOperation(
                listOf("providers", route),
                buildNativeCustomProviderProfile(request),
            )))
        }
        if (written is HarnessRpcResult.Failure || key.isEmpty()) return written
        val secret = NativeHarnessCapabilities.setCredential(client, nativeCustomProviderCredentialReference(route), key)
        if (secret is HarnessRpcResult.Failure) {
            // Compensate with a fresh revision so a concurrent edit is never overwritten blindly.
            removeProfile(client, route)
            return safeFailure(secret.error)
        }
        return written
    }

    /** Store or clear the key of an existing profile. */
    suspend fun updateCredential(
        client: HarnessClient,
        binding: NativeHarnessProviderBinding,
        reference: String,
        value: String?,
    ): HarnessRpcResult {
        val route = binding.settingsPath.lastOrNull() ?: binding.providerId
        return if (value == null) clearKey(client, route, reference) else saveKey(client, route, reference, value)
    }

    private suspend fun saveKey(
        client: HarnessClient,
        route: String,
        reference: String,
        value: String,
    ): HarnessRpcResult {
        val before = read(client, route)
        if (before is Read.Failed) return before.failure
        val hadKey = (before as Read.Ok).snapshot.apiKeyEnv != null
        // A catalog row (declared:false, e.g. openai) has no profile yet and may get one holding
        // only apiKeyEnv. A custom route that no longer exists must still be rejected, and before
        // any secret is stored.
        val catalogRow = before.snapshot.profile == null && isCatalogRow(client, route)
        if (before.snapshot.profile == null && !catalogRow) return rejected("PROVIDER_NOT_DECLARED")
        val secret = NativeHarnessCapabilities.setCredential(client, reference, value)
        if (secret is HarnessRpcResult.Failure) return safeFailure(secret.error)
        if (before.snapshot.apiKeyEnv == reference) return secret
        val written = mutate(client, route) { snapshot ->
            if (snapshot.profile == null && !catalogRow) Plan.Reject("PROVIDER_NOT_DECLARED")
            else Plan.Ops(operation(NativeHarnessCapabilities.setOperation(
                listOf("providers", route, "apiKeyEnv"),
                JsonPrimitive(reference),
            )))
        }
        if (written is HarnessRpcResult.Failure && !hadKey) {
            NativeHarnessCapabilities.unsetCredential(client, reference)
        }
        return written
    }

    private suspend fun clearKey(client: HarnessClient, route: String, reference: String): HarnessRpcResult {
        val cleared = mutate(client, route) { snapshot ->
            val userKeys = snapshot.user?.keys
            when {
                snapshot.apiKeyEnv == null -> Plan.Noop
                // Only the key reference is user-owned: drop the whole route so the provider
                // returns to "not set up" (never for a base-layer profile).
                userKeys != null && userKeys == setOf("apiKeyEnv") && snapshot.base == null ->
                    Plan.Ops(operation(NativeHarnessCapabilities.unsetOperation(listOf("providers", route))))
                else -> Plan.Ops(operation(NativeHarnessCapabilities.unsetOperation(listOf("providers", route, "apiKeyEnv"))))
            }
        }
        if (cleared is HarnessRpcResult.Failure) return cleared
        val secret = NativeHarnessCapabilities.unsetCredential(client, reference)
        return if (secret is HarnessRpcResult.Failure) safeFailure(secret.error) else cleared
    }

    /** Remove a user-owned profile, then best-effort remove only the derived credential reference. */
    suspend fun delete(client: HarnessClient, binding: NativeHarnessProviderBinding): HarnessRpcResult {
        val route = binding.settingsPath.lastOrNull() ?: binding.providerId
        var configured: String? = null
        val removed = mutate(client, route) { snapshot ->
            if (snapshot.base != null || snapshot.user == null) {
                Plan.Reject("PROVIDER_NOT_REMOVABLE")
            } else {
                configured = snapshot.apiKeyEnv
                Plan.Ops(operation(NativeHarnessCapabilities.unsetOperation(listOf("providers", route))))
            }
        }
        if (removed is HarnessRpcResult.Failure) return removed
        val derived = nativeCustomProviderCredentialReference(route)
        if (configured == derived) NativeHarnessCapabilities.unsetCredential(client, derived)
        return removed
    }

    /** True when `llm/listConfigurableProviders` lists [route] for this namespace. */
    private suspend fun isCatalogRow(client: HarnessClient, route: String): Boolean {
        val listed = NativeHarnessCapabilities.listConfigurableProviders(client) as? HarnessRpcResult.Success
            ?: return false
        return listed.value.jsonArrayOrNull()?.mapNotNull { it.jsonObjectOrNull() }?.any { row ->
            row.string("provider") == route && row.string("settingsNs") == NAMESPACE &&
                row.stringArray("settingsPath") == listOf("providers", route)
        } == true
    }

    private suspend fun removeProfile(client: HarnessClient, route: String) {
        mutate(client, route) { snapshot ->
            if (snapshot.user == null) Plan.Noop
            else Plan.Ops(operation(NativeHarnessCapabilities.unsetOperation(listOf("providers", route))))
        }
    }

    /** Re-reads the namespace before every attempt and retries once on `settings/conflict`. */
    private suspend fun mutate(
        client: HarnessClient,
        route: String,
        build: (Snapshot) -> Plan,
    ): HarnessRpcResult {
        var attempt = 0
        while (true) {
            val snapshot = when (val read = read(client, route)) {
                is Read.Failed -> return read.failure
                is Read.Ok -> read.snapshot
            }
            val operations = when (val plan = build(snapshot)) {
                is Plan.Reject -> return rejected(plan.code)
                Plan.Noop -> return HarnessRpcResult.Success(JsonNull)
                is Plan.Ops -> plan.operations
            }
            val result = NativeHarnessCapabilities.mutateSettings(client, NAMESPACE, operations, snapshot.revision)
            if (result is HarnessRpcResult.Failure) {
                if (result.error.code == "settings/conflict" && attempt == 0) {
                    attempt += 1
                    continue
                }
                return safeFailure(result.error)
            }
            return result
        }
    }

    private sealed interface Read {
        class Ok(val snapshot: Snapshot) : Read
        class Failed(val failure: HarnessRpcResult.Failure) : Read
    }

    private suspend fun read(client: HarnessClient, route: String): Read =
        when (val result = client.describeSettings()) {
            is HarnessRpcResult.Failure -> Read.Failed(safeFailure(result.error))
            is HarnessRpcResult.Success -> {
                val namespace = result.value.jsonObjectOrNull()?.get("namespaces")?.jsonArrayOrNull()
                    ?.mapNotNull { it.jsonObjectOrNull() }
                    ?.firstOrNull { it.string("ns") == NAMESPACE }
                val revision = namespace?.int("revision")
                if (namespace == null || revision == null) {
                    Read.Failed(rejected("CUSTOM_PROVIDER_NAMESPACE_UNAVAILABLE"))
                } else {
                    fun section(name: String) = namespace.objectValue(name)
                        ?.objectValue("providers")?.objectValue(route)
                    Read.Ok(Snapshot(revision, section("value"), section("user"), section("base")))
                }
            }
        }

    private fun operation(vararg operations: kotlinx.serialization.json.JsonObject): JsonArray =
        buildJsonArray { operations.forEach(::add) }

    private fun rejected(code: String): HarnessRpcResult.Failure =
        HarnessRpcResult.Failure(HarnessRpcError(code, FAILURE_MESSAGE))

    /** Keep the host code (sanitized) and drop its message, which may echo request content. */
    private fun safeFailure(error: HarnessRpcError): HarnessRpcResult.Failure = HarnessRpcResult.Failure(
        HarnessRpcError(
            error.code.takeIf { safeCode.matches(it) } ?: "PROVIDER_ROUTE_FAILED",
            FAILURE_MESSAGE,
        )
    )
}
