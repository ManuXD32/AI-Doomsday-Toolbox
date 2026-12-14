package com.example.llamadroid.ui.agent.harness

import com.example.llamadroid.harness.client.HarnessClient
import com.example.llamadroid.harness.client.HarnessRpcResult
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Owns the discover/select/adopt workflow so the main controller stays small. */
internal class NativeHarnessProviderDiscoveryActions(
    private val clientProvider: suspend () -> HarnessClient?,
    private val configProvider: (String) -> HarnessProviderConfigUi?,
    private val settingsNamespaceProvider: (String) -> String?,
    private val updateConfig: suspend (String, (HarnessProviderConfigUi) -> HarnessProviderConfigUi) -> Unit,
    private val reportFailure: suspend (String, String) -> Unit,
    private val reportSuccess: suspend (Int) -> Unit,
    private val draftDiscovery: suspend (NativeHarnessCustomProviderRequest) -> List<HarnessDiscoveredModelUi> =
        { request -> NativeHarnessDraftProviderDiscovery.discover(request) },
) {
    /**
     * Host discovery first. When it fails: a keyless saved provider falls back to the Android draft
     * probe; with a stored key (unreadable here) the UI gets PROVIDER_DISCOVERY_KEY_NEEDED and may
     * call again with a transient [transientKey], which is only used for the draft probe.
     */
    suspend fun discover(providerId: String, transientKey: String = "") {
        val config = configProvider(providerId) ?: return reportFailure(
            "PROVIDER_NOT_DECLARED",
            "The selected provider is not declared by Harness",
        )
        updateConfig(providerId) {
            it.copy(discovery = it.discovery.copy(isLoading = true, errorCode = null, hasRun = true))
        }
        try {
            val fields = config.fields
            val api = fields.firstOrNull { it.key.substringAfterLast('.') == "api" }
                ?.value.orEmpty()
            val baseUrl = fields.firstOrNull { it.key.substringAfterLast('.') == "baseURL" }
                ?.value.orEmpty()
            val request = buildJsonObject {
                put("provider", providerId)
                if (api.isNotBlank()) put("api", api)
                if (baseUrl.isNotBlank()) {
                    put("baseURL", canonicalNativeCustomProviderBaseUrl(api, baseUrl))
                }
            }
            val client = clientProvider() ?: run {
                finishWithError(providerId, "HARNESS_UNAVAILABLE")
                return
            }
            val settingsNamespace = settingsNamespaceProvider(providerId) ?: run {
                finishWithError(providerId, "PROVIDER_NOT_DECLARED")
                return
            }
            val draftEligible = settingsNamespace == NATIVE_CUSTOM_PROVIDER_SETTINGS_NAMESPACE
            if (transientKey.isNotBlank() && draftEligible) {
                return discoverWithDraft(providerId, config, api, baseUrl, transientKey)
            }
            when (val result = NativeHarnessCapabilities.discoverModels(
                client,
                settingsNamespace,
                request,
            )) {
                is HarnessRpcResult.Failure -> when {
                    !draftEligible -> finishWithError(providerId, result.error.code, result.error.message)
                    config.credentialConfigured -> finishWithError(providerId, "PROVIDER_DISCOVERY_KEY_NEEDED")
                    else -> discoverWithDraft(providerId, config, api, baseUrl, "")
                }
                is HarnessRpcResult.Success -> {
                    val candidates = parseNativeHarnessDiscoveredModels(result.value)
                    if (candidates == null) {
                        finishWithError(providerId, "PROVIDER_DISCOVERY_INVALID")
                    } else {
                        offerCandidates(providerId, config, candidates)
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            updateConfig(providerId) { it.copy(discovery = it.discovery.copy(isLoading = false)) }
            throw cancelled
        } catch (_: Throwable) {
            finishWithError(providerId, "PROVIDER_DISCOVERY_FAILED")
        }
    }

    /** Android-side probe of the saved endpoint; the key (if any) is used for this call only. */
    private suspend fun discoverWithDraft(
        providerId: String,
        config: HarnessProviderConfigUi,
        api: String,
        baseUrl: String,
        key: String,
    ) {
        val request = normalizeNativeCustomProviderRequest(
            NativeHarnessCustomProviderRequest(
                route = providerId,
                api = api.ifBlank { "openai-completions" },
                baseUrl = baseUrl,
                models = emptyList(),
                apiKey = key,
            )
        )
        val candidates = try {
            draftDiscovery(request)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: NativeHarnessDraftDiscoveryException) {
            return finishWithError(providerId, error.code)
        } catch (_: Throwable) {
            return finishWithError(providerId, "PROVIDER_DISCOVERY_FAILED")
        }
        offerCandidates(providerId, config, candidates)
    }

    private suspend fun offerCandidates(
        providerId: String,
        config: HarnessProviderConfigUi,
        found: List<HarnessDiscoveredModelUi>,
    ) {
        if (found.isEmpty()) return finishWithError(providerId, "PROVIDER_DISCOVERY_EMPTY")
        // Rows the endpoint gives no context for get the id/name token or the default; adopting only
        // adds new ids, so a value the user already set is never overwritten.
        val candidates = found.map { withNativeHarnessContextDefault(it) }
        val known = config.fields
            .firstOrNull(::isNativeHarnessProviderModelsField)
            ?.value
            ?.let(::parseHarnessJsonValue)
            ?.jsonArrayOrNull()
            ?.mapNotNull { it.jsonObjectOrNull()?.string("id") }
            .orEmpty()
            .toSet()
        updateConfig(providerId) {
            it.copy(
                discovery = HarnessProviderDiscoveryUi(
                    candidates = candidates,
                    selectedIds = candidates.map { model -> model.id }
                        .filterNot(known::contains)
                        .toSet(),
                    hasRun = true,
                ),
            )
        }
        reportSuccess(candidates.size)
    }

    suspend fun toggle(providerId: String, modelId: String) {
        val config = configProvider(providerId) ?: return
        val selected = modelId !in config.discovery.selectedIds
        setSelection(providerId, listOf(modelId), selected)
    }

    suspend fun setSelection(providerId: String, modelIds: List<String>, selected: Boolean) {
        if (configProvider(providerId) == null) return
        updateConfig(providerId) {
            it.copy(
                discovery = updateNativeHarnessProviderDiscoverySelection(
                    it.discovery,
                    modelIds,
                    selected,
                )
            )
        }
    }

    suspend fun adopt(providerId: String): Boolean {
        val config = configProvider(providerId) ?: return false
        val field = config.fields.firstOrNull(::isNativeHarnessProviderModelsField)
        if (field == null) {
            reportFailure("PROVIDER_MODELS_UNAVAILABLE", "This provider has no editable model list")
            return false
        }
        val merged = mergeNativeHarnessDiscoveredModels(
            field.value,
            config.discovery.candidates,
            config.discovery.selectedIds,
        )
        if (merged == null) {
            reportFailure("PROVIDER_MODELS_INVALID", "The provider model list is not valid JSON")
            return false
        }
        updateConfig(providerId) { current ->
            current.copy(
                fields = current.fields.map { candidate ->
                    if (candidate.key == field.key && candidate.path == field.path) {
                        candidate.copy(value = merged)
                    } else candidate
                },
                discovery = clearNativeHarnessProviderDiscovery(),
            )
        }
        return true
    }

    suspend fun dismiss(providerId: String) {
        if (configProvider(providerId) != null) {
            updateConfig(providerId) { it.copy(discovery = clearNativeHarnessProviderDiscovery()) }
        }
    }

    private suspend fun finishWithError(providerId: String, code: String, message: String = "Model discovery failed") {
        updateConfig(providerId) {
            it.copy(discovery = it.discovery.copy(isLoading = false, errorCode = code, hasRun = true))
        }
        reportFailure(code, message)
    }
}
