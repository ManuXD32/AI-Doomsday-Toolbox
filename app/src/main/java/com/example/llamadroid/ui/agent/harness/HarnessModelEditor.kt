package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Icon
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.harness.harnessFriendlyModelLabel
import com.example.llamadroid.harness.HarnessLocalModelCapabilityStore
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.example.llamadroid.ui.components.AppSectionCard

private const val OUTPUT_CAP_WINDOW_LIMIT = 65_536L

/**
 * Max output capped to a quarter of the window when the window is up to 64k, so a small model keeps room for
 * the prompt. Unknown window or a window above the limit leaves [output] untouched.
 */
internal fun harnessCappedMaxOutput(context: Long?, output: Long?): Long? {
    if (output == null || context == null || context <= 0L || context > OUTPUT_CAP_WINDOW_LIMIT) return output
    return minOf(output, maxOf(1L, context / 4L))
}

/** Preserves unknown model-row properties while changing only capacity overrides. */
internal fun updateNativeHarnessModelRows(
    existingText: String,
    wireId: String,
    contextText: String,
    outputText: String,
): String? {
    if (wireId.startsWith("llama:")) return null
    val rows = runCatching { parseHarnessJsonValue(existingText)?.jsonArrayOrNull() }.getOrNull() ?: return null
    var found = false
    val updated = buildJsonArray {
        rows.forEach { element ->
            val row = element.jsonObjectOrNull()
            if (row == null || row.string("id") != wireId) {
                add(element)
                return@forEach
            }
            found = true
            add(buildJsonObject {
                row.forEach { (key, value) ->
                    if (key != "contextWindow" && key != "maxTokens") put(key, value)
                }
                contextText.trim().toLongOrNull()?.takeIf { it > 0L }?.let { put("contextWindow", it) }
                harnessCappedMaxOutput(
                    contextText.trim().toLongOrNull()?.takeIf { it > 0L },
                    outputText.trim().toLongOrNull()?.takeIf { it > 0L },
                )?.let { put("maxTokens", it) }
            })
        }
    }
    return updated.takeIf { found }?.toString()
}

internal data class EditableHarnessModel(
    val providerId: String,
    val providerName: String,
    val fieldKey: String,
    val fieldValue: String,
    val wireId: String,
    val displayName: String,
    val contextWindow: Long?,
    val advertisedContextWindow: Long? = null,
    val maxTokens: Long?,
    val backendLimits: HarnessModelBackendLimitsUi? = null,
    val available: Boolean? = null,
    val status: String? = null,
    val errorCode: String? = null,
    val isAndroidManaged: Boolean = false,
) {
    val isLiteRt: Boolean
        get() = isAndroidManaged && wireId.startsWith("litert:")
}

internal fun editableHarnessModels(provider: HarnessProviderUiState): List<EditableHarnessModel> {
    val settingsModels = provider.configs.flatMap { config ->
        config.fields.firstOrNull(::isNativeHarnessProviderModelsField)?.let { field ->
            val rows = runCatching { parseHarnessJsonValue(field.value)?.jsonArrayOrNull() }.getOrNull()
                .orEmpty()
            rows.mapNotNull { element ->
                val row = element.jsonObjectOrNull() ?: return@mapNotNull null
                val id = row.string("id")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                val providerOption = provider.providers.firstOrNull { it.id == config.id }
                val advertised = row.string("name")
                    ?: providerOption?.modelNames?.get(id)
                EditableHarnessModel(
                    providerId = config.id,
                    providerName = config.name,
                    fieldKey = field.key,
                    fieldValue = field.value,
                    wireId = id,
                    displayName = advertised?.takeIf(String::isNotBlank)
                        ?: harnessFriendlyModelLabel(id),
                    contextWindow = row.long("contextWindow")?.takeIf { it > 0L },
                    maxTokens = row.long("maxTokens")?.takeIf { it > 0L },
                    available = row.boolean("available"),
                    status = row.string("status"),
                    errorCode = row.string("errorCode") ?: row.string("error_code"),
                )
            }
        }.orEmpty()
    }
    val configuredWireIds = settingsModels.mapTo(mutableSetOf()) { it.wireId }
    val androidModels = provider.providers
        .filter { it.canEdit && it.detail == "Android-managed provider" }
        .flatMap { option ->
            option.models.mapNotNull { wireId ->
                if (!configuredWireIds.add(wireId)) return@mapNotNull null
                EditableHarnessModel(
                    providerId = option.id,
                    providerName = option.name,
                    fieldKey = "",
                    fieldValue = "",
                    wireId = wireId,
                    displayName = option.modelNames[wireId]
                        ?.takeIf(String::isNotBlank)
                        ?: harnessFriendlyModelLabel(wireId),
                    contextWindow = option.modelContextWindows[wireId]
                        ?.takeIf { it > 0L }
                        ?.takeIf {
                            !wireId.startsWith("litert:") ||
                                option.modelCapabilitySources[wireId] == "explicit"
                        },
                    advertisedContextWindow = option.modelAdvertisedContextWindows[wireId]?.takeIf { it > 0L }
                        ?: option.modelContextWindows[wireId]?.takeIf { it > 0L },
                    maxTokens = option.modelMaxOutputTokens[wireId]?.takeIf { it > 0L },
                    backendLimits = option.modelBackendLimits[wireId],
                    available = option.modelAvailability[wireId],
                    status = option.modelStatuses[wireId],
                    errorCode = option.modelErrorCodes[wireId],
                    isAndroidManaged = true,
                )
            }
        }
    return settingsModels + androidModels
}

/** Keeps configured providers selectable even when their model row list is empty. */
internal fun harnessModelEditorProviderOptions(
    provider: HarnessProviderUiState,
    modelProviders: List<Pair<String, String>>,
): List<Pair<String, String>> = (
    provider.providers.map { it.id to it.name } +
        provider.configs.map { it.id to it.name } +
        modelProviders
    ).distinctBy { it.first }
    .sortedWith(compareBy<Pair<String, String>> { it.second.lowercase() }.thenBy { it.first })

@Composable
internal fun HarnessEditableModelRow(
    model: EditableHarnessModel,
    onAction: (NativeHarnessUiAction) -> Unit,
) {
    val context = LocalContext.current
    val capabilityStore = remember(context) { HarnessLocalModelCapabilityStore(context) }
    val savedOverrides = remember(model.wireId) { capabilityStore.get(model.wireId) }
    var contextText by remember(model.providerId, model.wireId, model.contextWindow) {
        mutableStateOf(
            if (model.isLiteRt) savedOverrides?.contextTokens?.toString().orEmpty()
            else model.contextWindow?.toString().orEmpty()
        )
    }
    var outputText by remember(model.providerId, model.wireId, model.maxTokens) {
        mutableStateOf(
            if (model.isLiteRt) savedOverrides?.maxOutputTokens?.toString().orEmpty()
            else model.maxTokens?.toString().orEmpty()
        )
    }
    var mtpOverride by remember(model.wireId) { mutableStateOf(savedOverrides?.mtpEnabled) }
    var thinkingOverride by remember(model.wireId) { mutableStateOf(savedOverrides?.thinkingEnabled) }
    AppSectionCard(shape = com.example.llamadroid.ui.components.AppChromeDefaults.CompactShape) {
        Text(
            model.displayName,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (model.isAndroidManaged && (model.available != null || model.status != null || model.errorCode != null)) {
            val normalizedStatus = model.status?.trim()?.lowercase()
            val unavailable = model.available == false || !model.errorCode.isNullOrBlank() ||
                normalizedStatus in setOf("error", "failed", "unavailable")
            val statusResource = when {
                unavailable -> R.string.harness_model_editor_local_unavailable
                normalizedStatus == "running" -> R.string.harness_model_editor_local_running
                normalizedStatus == "starting" -> R.string.harness_model_editor_local_starting
                normalizedStatus == "loading" -> R.string.harness_model_editor_local_loading
                normalizedStatus == "stopped" -> R.string.harness_model_editor_local_stopped
                else -> R.string.harness_model_editor_local_status_unknown
            }
            Text(
                stringResource(statusResource),
                style = MaterialTheme.typography.bodySmall,
                color = if (unavailable) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (model.wireId.startsWith("llama:")) {
            model.errorCode?.let(::localizedHarnessNoticeMessage)?.let { messageRes ->
                Text(
                    text = stringResource(messageRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Text(
                text = model.contextWindow?.let {
                    pluralStringResource(R.plurals.harness_model_editor_inherited_context,
                        it.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), it)
                } ?: stringResource(R.string.harness_model_editor_runtime_context),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = contextText,
                    onValueChange = { contextText = it.filter(Char::isDigit).take(12) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.harness_model_editor_context)) },
                    supportingText = {
                        if (model.isLiteRt) {
                            Text(
                                stringResource(
                                    R.string.harness_app_tools_litert_context_hint,
                                    minOf(model.advertisedContextWindow ?: 16_384L, 16_384L).toInt(),
                                    model.advertisedContextWindow?.toInt() ?: 16_384,
                                )
                            )
                        } else if (model.contextWindow == null) {
                            Text(
                                stringResource(
                                    if (model.wireId.startsWith("llama:")) {
                                        R.string.harness_model_editor_runtime_context
                                    } else {
                                        R.string.harness_model_editor_unknown
                                    }
                                )
                            )
                        }
                    },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = outputText,
                    onValueChange = { outputText = it.filter(Char::isDigit).take(12) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.harness_model_editor_output)) },
                    supportingText = {
                        if (model.isLiteRt) {
                            Text(stringResource(
                                R.string.harness_app_tools_litert_output_hint,
                                model.maxTokens ?: 2_048L,
                            ))
                        }
                    },
                    singleLine = true,
                )
            }
            if (model.isLiteRt) {
                model.backendLimits?.let { limits ->
                    val effectiveContext = limits.contextTokens ?: model.contextWindow
                    val effectiveOutput = limits.outputTokens ?: model.maxTokens
                    if (effectiveContext != null && effectiveOutput != null) {
                        Text(
                            stringResource(
                                R.string.harness_litert_0984_effective_limit,
                                limits.backend?.uppercase().orEmpty(),
                                effectiveContext.toInt(),
                                effectiveOutput.toInt(),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (limits.backend == "cpu" && limits.autoChoseCpuForCapacity) {
                        Text(
                            stringResource(R.string.harness_litert_0984_auto_cpu_capacity),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (
                        limits.backend == "gpu" && limits.requestedBackend == "gpu" &&
                        limits.gpuSafetyLimitApplied && effectiveContext != null && effectiveOutput != null
                    ) {
                        Text(
                            stringResource(
                                R.string.harness_litert_0984_forced_gpu_warning,
                                effectiveContext.toInt(),
                                effectiveOutput.toInt(),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                Text(
                    stringResource(R.string.harness_litert_0984_model_mtp_setting),
                    style = MaterialTheme.typography.labelMedium,
                )
                HarnessLiteRtOverrideChoices(value = mtpOverride, onChange = { mtpOverride = it })
                Text(
                    stringResource(R.string.harness_litert_0984_model_thinking_setting),
                    style = MaterialTheme.typography.labelMedium,
                )
                HarnessLiteRtOverrideChoices(value = thinkingOverride, onChange = { thinkingOverride = it })
            }
            OutlinedButton(
                onClick = {
                    if (model.isAndroidManaged) {
                        onAction(
                            NativeHarnessUiAction.UpdateLocalModelCapability(
                                wireId = model.wireId,
                                contextTokens = contextText.trim().toLongOrNull()?.takeIf { it > 0L },
                                maxOutputTokens = harnessCappedMaxOutput(
                                    contextText.trim().toLongOrNull()?.takeIf { it > 0L },
                                    outputText.trim().toLongOrNull()?.takeIf { it > 0L },
                                ),
                                mtpEnabled = mtpOverride.takeIf { model.isLiteRt },
                                thinkingEnabled = thinkingOverride.takeIf { model.isLiteRt },
                            )
                        )
                    } else {
                        updateNativeHarnessModelRows(
                            model.fieldValue,
                            model.wireId,
                            contextText,
                            outputText,
                        )?.let { updated ->
                            onAction(NativeHarnessUiAction.UpdateProviderField(model.providerId, model.fieldKey, updated))
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.Save, contentDescription = null)
                Text(stringResource(R.string.harness_model_editor_save))
            }
        }
    }
}

@Composable
private fun HarnessLiteRtOverrideChoices(
    value: Boolean?,
    onChange: (Boolean?) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        listOf(
            null to R.string.harness_litert_0984_use_global,
            true to R.string.harness_litert_0984_enabled,
            false to R.string.harness_litert_0984_disabled,
        ).forEach { (option, label) ->
            FilterChip(
                selected = value == option,
                onClick = { onChange(option) },
                label = { Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}
