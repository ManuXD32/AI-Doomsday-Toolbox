package com.example.llamadroid.ui.agent.harness

import com.example.llamadroid.harness.client.HarnessClient
import com.example.llamadroid.harness.client.HarnessRpcResult

/** Serialized native custom-route transaction through the official settings and credentials services. */
internal class NativeHarnessProviderCreationActions(
    private val clientProvider: suspend () -> HarnessClient?,
    private val takenRoutes: () -> Set<String>,
    private val refresh: suspend () -> Unit,
    private val reportFailure: suspend (String, String) -> Unit,
    private val refreshModelCatalog: suspend () -> Unit
) {
    /** Creates the route and reports a failure through the global notice. */
    suspend fun create(rawRequest: NativeHarnessCustomProviderRequest): Boolean {
        val error = createOrError(rawRequest) ?: return true
        if (error.code != "HARNESS_UNAVAILABLE") reportFailure(error.code, error.detail)
        return false
    }

    /** Creates the route; a failure is returned instead of reported. A missing client is a silent failure. */
    suspend fun createOrError(rawRequest: NativeHarnessCustomProviderRequest): NativeHarnessCustomProviderValidationError? {
        val client = clientProvider()
            ?: return NativeHarnessCustomProviderValidationError("HARNESS_UNAVAILABLE", "Harness is unavailable")
        val request = normalizeNativeCustomProviderRequest(rawRequest)
        validateNativeCustomProviderRequest(request, takenRoutes())?.let { return it }
        return when (val result = NativeHarnessProviderGateway.create(client, request)) {
            is HarnessRpcResult.Failure ->
                NativeHarnessCustomProviderValidationError(result.error.code, result.error.message)
            is HarnessRpcResult.Success -> {
                refresh()
                refreshModelCatalog()
                null
            }
        }
    }
}
