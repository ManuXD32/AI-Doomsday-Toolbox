package com.example.llamadroid.ui.agent.harness

import com.example.llamadroid.harness.HarnessProviderPreset
import java.net.URI

/** Provider types offered first by the Models page "Add provider" flow. */
internal enum class HarnessProviderKind(val preset: HarnessProviderPreset, val api: String) {
    LLAMA_SWAP(HarnessProviderPreset.LLAMA_SWAP, "openai-completions"),
    LLAMA_CPP(HarnessProviderPreset.REMOTE_LLAMA_CPP, "openai-completions"),
    OPENAI(HarnessProviderPreset.GENERIC_OPENAI, "openai-completions"),
    ANTHROPIC(HarnessProviderPreset.GENERIC_OPENAI, "anthropic-messages"),
}

/** Status shown on a provider row; derived only from the existing UI state. */
internal enum class HarnessProviderRowStatus { READY, NEEDS_KEY, NEEDS_SIGN_IN, UNREACHABLE }

@androidx.compose.runtime.Immutable
internal data class HarnessProviderRow(
    val id: String,
    val name: String,
    val host: String?,
    val modelCount: Int,
    val needsContextCount: Int,
    val status: HarnessProviderRowStatus,
)

@androidx.compose.runtime.Immutable
internal data class HarnessModelsSections(
    /** Android-managed providers (models stored on this phone). */
    val local: List<HarnessProviderRow>,
    /** User-created or already configured providers. */
    val yours: List<HarnessProviderRow>,
    /** Catalog providers that are not configured yet; only shown inside "Add provider". */
    val cloud: List<HarnessProviderRow>,
)

private const val ANDROID_MANAGED_DETAIL = "Android-managed provider"

internal fun harnessIsLocalProvider(option: HarnessProviderOption?): Boolean =
    option != null && (option.detail == ANDROID_MANAGED_DETAIL || option.id == "adt-llama-server")

/** The base URL stored in a provider profile, if any. */
internal fun harnessConfigBaseUrl(config: HarnessProviderConfigUi?): String? =
    config?.fields?.firstOrNull { it.key.substringAfterLast('.').equals("baseURL", ignoreCase = true) }
        ?.value?.takeIf(String::isNotBlank)

/** `host:port` of [url] for list rows; null when it cannot be parsed. */
internal fun harnessUrlHost(url: String?): String? {
    val text = url?.trim()?.takeIf(String::isNotEmpty) ?: return null
    val parsed = runCatching { URI(if ("://" in text) text else "http://$text") }.getOrNull()
    val host = parsed?.host ?: return null
    return if (parsed.port > 0) "$host:${parsed.port}" else host
}

private fun harnessRowStatus(
    id: String,
    option: HarnessProviderOption?,
    config: HarnessProviderConfigUi?,
    provider: HarnessProviderUiState,
): HarnessProviderRowStatus = when {
    provider.catalogFailures.any { it.providerId == id } -> HarnessProviderRowStatus.UNREACHABLE
    config == null || option?.configured == true -> HarnessProviderRowStatus.READY
    config.auth.configured || config.credentialConfigured || config.credentialOptional ->
        HarnessProviderRowStatus.READY
    config.auth.methods.isNotEmpty() -> HarnessProviderRowStatus.NEEDS_SIGN_IN
    else -> HarnessProviderRowStatus.NEEDS_KEY
}

/** Splits every known provider into local / yours / cloud for the Models page. */
internal fun harnessModelsSections(provider: HarnessProviderUiState): HarnessModelsSections {
    val optionById = provider.providers.associateBy { it.id }
    val configById = provider.configs.associateBy { it.id }
    val ids = (provider.providers.map { it.id } + provider.configs.map { it.id }).distinct()
    val local = mutableListOf<HarnessProviderRow>()
    val yours = mutableListOf<HarnessProviderRow>()
    val cloud = mutableListOf<HarnessProviderRow>()
    ids.forEach { id ->
        val option = optionById[id]
        val config = configById[id]
        val models = option?.models.orEmpty()
        val row = HarnessProviderRow(
            id = id,
            name = option?.name?.takeIf(String::isNotBlank) ?: config?.name ?: id,
            host = harnessUrlHost(harnessConfigBaseUrl(config)),
            modelCount = models.size,
            needsContextCount = option?.let { o ->
                models.count { !it.startsWith("llama:") && !harnessModelContextKnown(o, it) }
            } ?: 0,
            status = harnessRowStatus(id, option, config, provider),
        )
        val owned = config?.canDelete == true || option?.canDelete == true
        val configured = option?.configured == true ||
            config?.let { it.auth.configured || it.credentialConfigured || it.credentialOptional } == true
        when {
            harnessIsLocalProvider(option) -> local += row
            owned || configured -> yours += row
            else -> cloud += row
        }
    }
    val byName = compareBy<HarnessProviderRow> { it.id != "deepseek-official" }
        .thenBy { it.name.lowercase() }.thenBy { it.id }
    return HarnessModelsSections(local.sortedWith(byName), yours.sortedWith(byName), cloud.sortedWith(byName))
}

/** `http://` is assumed when the user types a bare `host:port`. */
internal fun harnessNormalizeTypedUrl(input: String): String {
    val text = input.trim()
    return if (text.isEmpty() || "://" in text) text else "http://$text"
}

/**
 * Builds the single [NativeHarnessCustomProviderRequest] for "Connect". Name, route and protocol
 * come from the type unless the Advanced overrides are filled in.
 */
internal fun harnessConnectRequest(
    kind: HarnessProviderKind,
    kindLabel: String,
    url: String,
    apiKey: String,
    takenRoutes: Set<String>,
    protocols: List<String>,
    nameOverride: String = "",
    routeOverride: String = "",
    protocolOverride: String = "",
): NativeHarnessCustomProviderRequest {
    val baseUrl = harnessNormalizeTypedUrl(url)
    val displayName = nameOverride.trim().ifEmpty { kindLabel }
    val api = protocolOverride.takeIf { it in protocols }
        ?: kind.api.takeIf { it in protocols }
        ?: protocols.firstOrNull().orEmpty()
    return NativeHarnessCustomProviderRequest(
        route = routeOverride.trim().ifEmpty {
            nextNativeHarnessProviderRoute(kind.preset, displayName, takenRoutes)
        },
        displayName = displayName,
        api = api,
        baseUrl = baseUrl,
        models = emptyList(),
        apiKey = apiKey,
    )
}

/** Editable rows must update a provider's `models` field; this is its settings field, if any. */
internal fun harnessModelsField(config: HarnessProviderConfigUi?): HarnessSchemaField? =
    config?.fields?.firstOrNull(::isNativeHarnessProviderModelsField)
