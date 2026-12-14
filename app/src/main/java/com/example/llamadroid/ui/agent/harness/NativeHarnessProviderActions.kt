package com.example.llamadroid.ui.agent.harness

import com.example.llamadroid.harness.client.HarnessClient
import com.example.llamadroid.harness.client.HarnessRpcResult
import com.example.llamadroid.service.ManagedLlamaServerException
import com.example.llamadroid.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Session the picker was showing when the user chose; null id = none (preferred model for next session). */
internal data class HarnessModelSessionTarget(val sessionId: String?)

internal data class PendingHarnessModelSelection(
    val providerId: String,
    val modelId: String,
)

/** Model/provider selection and provider settings CRUD, extracted from [NativeHarnessController]. */
internal class NativeHarnessProviderActions(
    private val state: StateFlow<NativeHarnessUiState>,
    private val clientProvider: () -> HarnessClient?,
    private val clientOrNull: suspend () -> HarnessClient?,
    private val mutate: suspend ((NativeHarnessUiState) -> NativeHarnessUiState) -> Unit,
    private val reportFailure: suspend (String, String) -> Unit,
    private val prepareLocalModel: suspend (String) -> JsonObject?,
    private val providerBindings: () -> Map<String, NativeHarnessProviderBinding>,
    private val refreshSettings: suspend () -> Unit,
    private val refreshModelCatalog: suspend () -> Unit,
    /** Persists a context window for an Android-managed model (wire id, context, output limit). */
    private val saveManagedContext: suspend (String, Long, Long?) -> Unit = { _, _, _ -> },
    /** Called after a model was committed to an open session (the chat may still be blank). */
    private val onSessionModelSelected: suspend (sessionId: String) -> Unit = {},
) {
    /** Invalidates slow managed-model preparations when a newer selection wins. */
    private var modelSelectionGeneration = 0L
    private var pendingModelSelection: PendingHarnessModelSelection? = null

    fun clearPendingModelSelection() {
        pendingModelSelection = null
    }

    suspend fun selectProvider(providerId: String) {
        val selectionGeneration = beginModelSelectionRequest()
        val provider = state.value.provider.providers.firstOrNull { it.id == providerId } ?: run {
            pendingModelSelection = null
            return
        }
        val firstSelectableModel = harnessSelectableModelIds(provider).firstOrNull()
        if (firstSelectableModel == null) {
            pendingModelSelection = null
            mutate { current ->
                if (modelSelectionGeneration != selectionGeneration) current else current.copy(provider = current.provider.copy(
                    selectedProviderId = providerId,
                    selectedModel = null,
                    selectedReasoningEffort = null,
                    supportsThinking = false,
                ))
            }
            return
        }
        // selectModel commits provider/model state only after any managed-model
        // preparation and session RPC succeed. A failed preparation therefore
        // leaves the user's previous provider selection intact.
        selectModel(firstSelectableModel, providerId, selectionGeneration)
    }

    suspend fun retryPendingModelSelection() {
        val pending = pendingModelSelection ?: return
        selectModel(pending.modelId, pending.providerId)
    }

    private fun beginModelSelectionRequest(): Long {
        modelSelectionGeneration += 1L
        return modelSelectionGeneration
    }

    private fun isCurrentModelSelection(
        generation: Long,
        sessionId: String?,
        client: HarnessClient?,
    ): Boolean = modelSelectionGeneration == generation &&
        state.value.selectedSessionId == sessionId &&
        clientProvider() === client

    private suspend fun reportModelPreparationFailure(code: String, message: String) {
        reportFailure(code, message)
        mutate { current ->
            current.copy(notice = current.notice?.copy(
                action = NativeHarnessUiAction.RetryModelSelection,
                actionLabelRes = R.string.harness_retry_model_selection,
            ))
        }
    }

    private suspend fun reportModelPreparationFailure(error: Throwable) {
        val managed = generateSequence(error) { it.cause }
            .filterIsInstance<ManagedLlamaServerException>()
            .firstOrNull()
        reportModelPreparationFailure(
            code = managed?.code ?: "MODEL_PREPARE_FAILED",
            message = managed?.message?.take(500)
                ?: error.message?.take(500)
                ?: "Could not prepare the selected local model",
        )
    }

    /**
     * [target] pins the session the user is looking at (project-scoped UI): null target uses the raw
     * selected session, a target with a null id means "no session shown", so the pick becomes the
     * preferred model for the next session. Staleness is always judged against the raw selection.
     */
    suspend fun selectModel(
        modelName: String,
        requestedProviderId: String? = state.value.provider.selectedProviderId,
        selectionGeneration: Long = beginModelSelectionRequest(),
        target: HarnessModelSessionTarget? = null,
    ) {
        val providerId = requestedProviderId ?: run {
            reportFailure("PROVIDER_MISSING", "Choose a provider before selecting a model")
            return
        }
        val rawSessionId = state.value.selectedSessionId
        val sessionId = if (target != null) target.sessionId else rawSessionId
        val capturedClient = clientProvider()
        pendingModelSelection = PendingHarnessModelSelection(providerId, modelName)
        val preparing = modelName.startsWith("llama:")
        if (preparing) {
            mutate { current ->
                if (modelSelectionGeneration != selectionGeneration ||
                    current.selectedSessionId != rawSessionId ||
                    clientProvider() !== capturedClient
                ) {
                    current
                } else current.copy(provider = current.provider.copy(
                        isPreparingModel = true,
                        preparingModelId = modelName,
                    ))
            }
        }
        try {
            if (preparing) {
                val prepared = try {
                    prepareLocalModel(modelName)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    if (isCurrentModelSelection(selectionGeneration, rawSessionId, capturedClient)) {
                        reportModelPreparationFailure(error)
                    }
                    return
                }
                // A reconnect or a WebUI event may replace the client while a
                // managed server is starting. Ignore that completion instead
                // of applying metadata to the new session/catalog.
                if (!isCurrentModelSelection(selectionGeneration, rawSessionId, capturedClient)) {
                    reportStaleSelection(selectionGeneration)
                    return
                }
                if (prepared != null) {
                    if (!harnessPreparedLocalModelIsReady(prepared)) {
                        reportModelPreparationFailure(
                            code = harnessPreparedLocalModelErrorCode(prepared) ?: "MODEL_PREPARE_FAILED",
                            message = "Could not prepare the selected local model",
                        )
                        return
                    }
                    mutate { current ->
                        if (modelSelectionGeneration != selectionGeneration ||
                            current.selectedSessionId != rawSessionId ||
                            clientProvider() !== capturedClient
                        ) {
                            current
                        } else current.copy(provider = current.provider.copy(
                                providers = updateHarnessPreparedLocalModel(
                                    providers = current.provider.providers,
                                    modelId = modelName,
                                    row = prepared,
                                    configs = current.provider.configs,
                                )
                            ))
                    }
                }
            }

            if (!isCurrentModelSelection(selectionGeneration, rawSessionId, capturedClient)) {
                reportStaleSelection(selectionGeneration)
                return
            }
            val selectedProvider = state.value.provider.providers.firstOrNull { it.id == providerId }
            if (selectedProvider == null) {
                reportFailure("PROVIDER_MISSING", "The selected provider is no longer available")
                return
            }
            if (modelName !in selectedProvider.models) {
                reportFailure("MODEL_UNKNOWN", "The selected model is no longer in the catalog")
                return
            }
            if (!harnessModelContextKnown(selectedProvider, modelName)) {
                reportFailure(
                    "MODEL_CONTEXT_UNKNOWN",
                    "Set an explicit context window for this model before selecting it"
                )
                return
            }
            val reasoningEffort = if (state.value.provider.thinkingEnabled) {
                state.value.provider.selectedReasoningEffort
                    ?.takeIf { effort -> selectedProvider.reasoningEfforts[modelName]?.any { it.id == effort } == true }
                    ?: selectedProvider.reasoningDefaults[modelName]
            } else {
                null
            }
            if (sessionId == null) {
                var committed = false
                mutate { current ->
                    if (modelSelectionGeneration != selectionGeneration ||
                        current.selectedSessionId != rawSessionId ||
                        clientProvider() !== capturedClient
                    ) {
                        current
                    } else {
                        committed = true
                        current.copy(provider = current.provider.copy(
                            selectedProviderId = providerId,
                            selectedModel = modelName,
                            selectedReasoningEffort = reasoningEffort,
                            supportsThinking = modelName in selectedProvider.reasoningModels,
                        ).withRecentModel(providerId, modelName))
                    }
                }
                if (committed) pendingModelSelection = null
                else reportStaleSelection(selectionGeneration)
                return
            }
            val client = clientOrNull() ?: return
            if (!isCurrentModelSelection(selectionGeneration, rawSessionId, capturedClient) || client !== capturedClient) {
                reportStaleSelection(selectionGeneration)
                return
            }
            when (val result = client.selectSessionModel(buildJsonObject {
                put("sessionId", sessionId)
                put("provider", providerId)
                put("model", modelName)
                reasoningEffort?.let { put("reasoningEffort", it) }
            })) {
                is HarnessRpcResult.Failure -> {
                    if (isCurrentModelSelection(selectionGeneration, rawSessionId, capturedClient)) {
                        reportFailure(result.error.code, result.error.message)
                    }
                }
                is HarnessRpcResult.Success -> {
                    var committed = false
                    mutate { current ->
                        if (modelSelectionGeneration != selectionGeneration ||
                            current.selectedSessionId != rawSessionId ||
                            clientProvider() !== capturedClient
                        ) {
                            current
                        } else {
                            committed = true
                            current.copy(provider = current.provider.copy(
                                selectedProviderId = providerId,
                                selectedModel = modelName,
                                selectedReasoningEffort = reasoningEffort,
                                supportsThinking = current.provider.providers
                                    .firstOrNull { it.id == providerId }
                                    ?.reasoningModels
                                    ?.contains(modelName) == true
                            ).withRecentModel(providerId, modelName))
                        }
                    }
                    if (committed) {
                        pendingModelSelection = null
                        onSessionModelSelected(sessionId)
                    } else reportStaleSelection(selectionGeneration)
                }
            }
        } finally {
            if (preparing) {
                mutate { current ->
                    if (modelSelectionGeneration == selectionGeneration &&
                        current.provider.preparingModelId == modelName &&
                        clientProvider() === capturedClient
                    ) {
                        current.copy(provider = current.provider.copy(
                            isPreparingModel = false,
                            preparingModelId = null,
                        ))
                    } else current
                }
            }
        }
    }

    /** A newer selection superseding this one is expected; only session/client changes are reported. */
    private suspend fun reportStaleSelection(generation: Long) {
        if (modelSelectionGeneration == generation) {
            reportFailure("MODEL_SELECTION_STALE", "The session changed while the model was being selected")
        }
    }

    /**
     * Picker flow for a model whose context window is unknown: persist the value (managed models via
     * the local capability store, others by rewriting the provider's model row), reload the
     * catalog, then select the model through the normal path.
     */
    suspend fun saveContextThenSelect(
        providerId: String,
        modelId: String,
        contextTokens: Long,
        target: HarnessModelSessionTarget?,
    ) {
        val generation = beginModelSelectionRequest()
        val provider = state.value.provider.providers.firstOrNull { it.id == providerId }
        if (provider == null) return reportFailure("PROVIDER_MISSING", "The selected provider is no longer available")
        if (modelId !in provider.models) return reportFailure("MODEL_UNKNOWN", "The selected model is no longer in the catalog")
        val output = provider.modelMaxOutputTokens[modelId]?.takeIf { it > 0L }
        if (harnessModelIsManaged(provider, modelId)) {
            saveManagedContext(modelId, contextTokens, output)
        } else {
            val field = state.value.provider.configs.firstOrNull { it.id == providerId }
                ?.fields?.firstOrNull(::isNativeHarnessProviderModelsField)
            val updated = field?.let {
                updateNativeHarnessModelRows(it.value, modelId, contextTokens.toString(), output?.toString().orEmpty())
            }
            if (field == null || updated == null) {
                return reportFailure(
                    "MODEL_CONTEXT_SAVE_UNAVAILABLE",
                    "This provider's model list cannot store a context window here"
                )
            }
            updateProviderField(NativeHarnessUiAction.UpdateProviderField(providerId, field.key, updated))
        }
        refreshModelCatalog()
        selectModel(modelId, providerId, generation, target)
    }

    /** Applies at once; without a session it is stored as the preferred effort for the next one. */
    suspend fun selectReasoningEffort(effortId: String?, target: HarnessModelSessionTarget? = null) {
        val sessionId = if (target != null) target.sessionId else state.value.selectedSessionId
        val providerId = state.value.provider.selectedProviderId
            ?: return reportFailure("PROVIDER_MISSING", "Choose a provider before selecting a reasoning level")
        val model = state.value.provider.selectedModel
            ?: return reportFailure("MODEL_UNKNOWN", "Choose a model before selecting a reasoning level")
        val provider = state.value.provider.providers.firstOrNull { it.id == providerId }
        val allowed = provider?.reasoningEfforts?.get(model).orEmpty().map { it.id }.toSet()
        if (effortId != null && effortId !in allowed) {
            return reportFailure("MODEL_REASONING_EFFORT_INVALID", "The selected reasoning effort is not available for this model")
        }
        if (sessionId == null) {
            // No session yet: keep it as the preferred effort; createSession re-applies it.
            mutate { current ->
                current.copy(provider = current.provider.copy(
                    selectedReasoningEffort = effortId,
                    thinkingEnabled = effortId != null,
                ))
            }
            return
        }
        val client = clientOrNull() ?: return
        when (val result = client.selectSessionModel(buildJsonObject {
            put("sessionId", sessionId)
            put("provider", providerId)
            put("model", model)
            effortId?.let { put("reasoningEffort", it) }
        })) {
            is HarnessRpcResult.Failure -> reportFailure(result.error.code, result.error.message)
            is HarnessRpcResult.Success -> mutate { current ->
                current.copy(provider = current.provider.copy(
                    selectedReasoningEffort = effortId,
                    thinkingEnabled = true
                ))
            }
        }
    }

    suspend fun createProvider() {
        val binding = providerBindings().values.firstOrNull { it.value == null }
            ?: return reportFailure("PROVIDER_ALREADY_CONFIGURED", "Every declared Harness provider is already configured")
        val client = clientOrNull() ?: return
        val operation = NativeHarnessCapabilities.setOperation(
            binding.settingsPath,
            buildJsonObject {}
        )
        when (val result = NativeHarnessCapabilities.mutateSettings(
            client,
            binding.settingsNamespace,
            buildJsonArray { add(operation) },
            binding.revision
        )) {
            is HarnessRpcResult.Failure -> reportFailure(result.error.code, result.error.message)
            is HarnessRpcResult.Success -> {
                refreshSettings()
                refreshModelCatalog()
            }
        }
    }

    suspend fun saveProvider(action: NativeHarnessUiAction) {
        if (action is NativeHarnessUiAction.EditProvider) {
            refreshSettings()
            return
        }
        val save = action as? NativeHarnessUiAction.SaveProvider ?: return
        val binding = providerBindings()[save.providerId] ?: return reportFailure(
            "PROVIDER_NOT_DECLARED",
            "The selected provider is not declared by Harness"
        )
        val config = state.value.provider.configs.firstOrNull { it.id == save.providerId }
            ?: return reportFailure("PROVIDER_FORM_UNAVAILABLE", "The provider form is not available")
        val plan = buildNativeHarnessProviderSavePlan(binding, config)
        val operations = when (plan) {
            is NativeHarnessProviderSavePlan.Invalid -> {
                reportFailure(plan.code, plan.detail)
                return
            }
            is NativeHarnessProviderSavePlan.Ready -> plan.operations
        }
        if (operations.isEmpty()) return refreshSettings()
        val client = clientOrNull() ?: return
        when (val result = NativeHarnessCapabilities.mutateSettings(
            client,
            binding.settingsNamespace,
            buildJsonArray { operations.forEach(::add) },
            binding.revision
        )) {
            is HarnessRpcResult.Failure -> reportFailure(result.error.code, result.error.message)
            is HarnessRpcResult.Success -> {
                refreshSettings()
                refreshModelCatalog()
            }
        }
    }

    suspend fun deleteProvider(providerId: String) {
        val binding = providerBindings()[providerId] ?: return reportFailure(
            "PROVIDER_NOT_DECLARED",
            "The selected provider is not declared by Harness"
        )
        if (!binding.canDelete) return reportFailure(
            "PROVIDER_NOT_REMOVABLE",
            "This provider is not a removable user-owned profile"
        )
        val client = clientOrNull() ?: return
        val result = if (binding.settingsNamespace == NATIVE_CUSTOM_PROVIDER_SETTINGS_NAMESPACE) {
            NativeHarnessProviderGateway.delete(client, binding)
        } else {
            NativeHarnessCapabilities.mutateSettings(
                client,
                binding.settingsNamespace,
                buildJsonArray { add(NativeHarnessCapabilities.unsetOperation(binding.settingsPath)) },
                binding.revision
            )
        }
        when (result) {
            is HarnessRpcResult.Failure -> reportFailure(result.error.code, result.error.message)
            is HarnessRpcResult.Success -> {
                refreshSettings()
                refreshModelCatalog()
            }
        }
    }

    suspend fun updateProviderField(action: NativeHarnessUiAction.UpdateProviderField) {
        val binding = providerBindings()[action.providerId] ?: return reportFailure(
            "PROVIDER_NOT_DECLARED",
            "The selected provider is not declared by Harness"
        )
        val field = state.value.provider.configs.firstOrNull { it.id == action.providerId }
            ?.fields
            ?.firstOrNull { it.key == action.key }
        val relative = field?.path?.takeIf { it.isNotEmpty() } ?: harnessProviderFieldPath(
            harnessSchemaKeyPath(listOf(binding.settingsNamespace) + binding.settingsPath), action.key
        ) ?: return reportFailure(
            "PROVIDER_FIELD_UNAVAILABLE",
            "The selected provider field is not available"
        )
        val value = harnessValueForField(field?.copy(value = action.value)) ?: run {
            reportFailure(
                if (field?.type == HarnessSchemaFieldType.JSON) "SETTINGS_JSON_INVALID" else "SETTINGS_FIELD_INVALID",
                "Enter a valid value for this Harness setting"
            )
            return
        }
        val client = clientOrNull() ?: return
        when (val result = NativeHarnessCapabilities.mutateSettings(
            client,
            binding.settingsNamespace,
            buildJsonArray {
                add(NativeHarnessCapabilities.setOperation(binding.settingsPath + relative, value))
            },
            binding.revision
        )) {
            is HarnessRpcResult.Failure -> reportFailure(result.error.code, result.error.message)
            is HarnessRpcResult.Success -> refreshSettings()
        }
    }
}
