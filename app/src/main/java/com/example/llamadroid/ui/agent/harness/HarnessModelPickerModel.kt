package com.example.llamadroid.ui.agent.harness

import java.util.Locale

internal const val HARNESS_DEFAULT_EFFORT_TOKEN = ""
internal const val HARNESS_RECENT_MODELS_LIMIT = 5

/** Stable key for "provider + model" used by the picker's applying state. */
internal fun harnessModelKey(providerId: String, modelId: String): String = "$providerId\u0000$modelId"

/** Marks the picker selection as applying before it waits on the controller's action lock. */
internal fun NativeHarnessUiAction.pickerApplyingEdit(
    provider: HarnessProviderUiState,
): HarnessProviderUiState? = when (this) {
    is NativeHarnessUiAction.SelectSessionModel ->
        provider.copy(applyingModelKey = harnessModelKey(providerId, modelId))
    is NativeHarnessUiAction.SaveModelContextAndSelect ->
        provider.copy(applyingModelKey = harnessModelKey(providerId, modelId))
    is NativeHarnessUiAction.SelectReasoningEffort ->
        provider.copy(applyingEffort = effortId ?: HARNESS_DEFAULT_EFFORT_TOKEN)
    else -> null
}

internal fun HarnessProviderUiState.clearPickerApplying(): HarnessProviderUiState =
    if (applyingModelKey == null && applyingEffort == null) this
    else copy(applyingModelKey = null, applyingEffort = null)

/** Newest first, de-duplicated, capped. */
internal fun HarnessProviderUiState.withRecentModel(providerId: String, modelId: String): HarnessProviderUiState {
    val entry = HarnessRecentModelUi(providerId, modelId)
    return copy(recentModels = (listOf(entry) + recentModels.filterNot { it == entry })
        .take(HARNESS_RECENT_MODELS_LIMIT))
}

/** Every model is pickable; one with an unknown context window first asks for it. */
internal fun harnessModelNeedsContext(provider: HarnessProviderOption, modelId: String): Boolean =
    !modelId.startsWith("llama:") && !harnessModelContextKnown(provider, modelId)

internal fun harnessModelIsManaged(provider: HarnessProviderOption, modelId: String): Boolean =
    modelId.startsWith("llama:") || modelId.startsWith("litert:") ||
        provider.detail == "Android-managed provider"

/** `128000 -> "128K"`, `65536 -> "64K"` (powers of two use 1024), `1048576 -> "1M"`; null when unknown. */
internal fun harnessFormatContextWindow(tokens: Long?): String? {
    val value = tokens?.takeIf { it > 0L } ?: return null
    return when {
        value in 1_024L until 1_048_576L && value and (value - 1L) == 0L -> "${value / 1_024L}K"
        value >= 1_000_000L -> trimmed(value / 1_000_000.0) + "M"
        value >= 1_000L -> trimmed(value / 1_000.0) + "K"
        else -> value.toString()
    }
}

private fun trimmed(value: Double): String {
    val rounded = String.format(Locale.US, "%.1f", value)
    return rounded.removeSuffix(".0")
}

internal data class HarnessPickerModelRow(
    val providerId: String,
    val modelId: String,
    val label: String,
    val contextTokens: Long?,
    val needsContext: Boolean,
    val reasoning: Boolean,
    val managed: Boolean,
)

internal data class HarnessPickerSection(
    val provider: HarnessProviderOption,
    val rows: List<HarnessPickerModelRow>,
)

internal fun harnessPickerRow(provider: HarnessProviderOption, modelId: String) = HarnessPickerModelRow(
    providerId = provider.id,
    modelId = modelId,
    label = harnessModelOptionLabel(provider, modelId),
    contextTokens = provider.modelContextWindows[modelId]?.takeIf { it > 0L },
    needsContext = harnessModelNeedsContext(provider, modelId),
    reasoning = modelId in provider.reasoningModels || provider.reasoningEfforts[modelId].orEmpty().isNotEmpty(),
    managed = harnessModelIsManaged(provider, modelId),
)

/**
 * Picker sections: the selected provider first, then DeepSeek official, then by name. Providers
 * that need an API key stay listed (with no rows) so the user can open Settings from the sheet.
 * [query] filters on label, wire id and provider name; an empty section is dropped while searching.
 */
internal fun harnessPickerSections(
    providers: List<HarnessProviderOption>,
    selectedProviderId: String?,
    query: String,
): List<HarnessPickerSection> {
    val needle = query.trim().lowercase()
    return providers
        .filter { it.models.isNotEmpty() || !it.configured }
        .sortedWith(
            compareBy<HarnessProviderOption> { it.id != selectedProviderId }
                .thenBy { it.id != "deepseek-official" }
                .thenBy { it.name.lowercase() }
                .thenBy { it.id }
        )
        .mapNotNull { provider ->
            val providerMatches = needle.isNotEmpty() && provider.name.lowercase().contains(needle)
            val rows = provider.models.map { harnessPickerRow(provider, it) }.filter { row ->
                needle.isEmpty() || providerMatches ||
                    row.label.lowercase().contains(needle) || row.modelId.lowercase().contains(needle)
            }
            if (needle.isNotEmpty() && rows.isEmpty()) null else HarnessPickerSection(provider, rows)
        }
}

/** Recent picks that still exist in the catalog, resolved to rows. */
internal fun harnessPickerRecents(
    providers: List<HarnessProviderOption>,
    recents: List<HarnessRecentModelUi>,
): List<HarnessPickerModelRow> = recents.mapNotNull { recent ->
    val provider = providers.firstOrNull { it.id == recent.providerId } ?: return@mapNotNull null
    if (recent.modelId !in provider.models) return@mapNotNull null
    harnessPickerRow(provider, recent.modelId)
}.take(HARNESS_RECENT_MODELS_LIMIT)

/** Effort levels of the currently selected model, empty when it has no reasoning control. */
internal fun harnessSelectedModelEfforts(provider: HarnessProviderUiState): List<HarnessReasoningEffortUi> {
    val option = provider.providers.firstOrNull { it.id == provider.selectedProviderId } ?: return emptyList()
    val model = provider.selectedModel ?: return emptyList()
    return option.reasoningEfforts[model].orEmpty()
}

/** Digits only, positive, capped so the value always fits a Long. */
internal fun harnessParseContextInput(text: String): Long? =
    text.trim().takeIf { it.isNotEmpty() && it.length <= 12 && it.all(Char::isDigit) }
        ?.toLongOrNull()?.takeIf { it > 0L }
