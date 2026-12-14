package com.example.llamadroid.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.content.Context
import com.example.llamadroid.R
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.data.binary.BinaryAvailability
import com.example.llamadroid.data.binary.BinaryRepository
import com.example.llamadroid.ui.walkthrough.WalkthroughAlertDialog as AlertDialog
import com.example.llamadroid.util.AccelerationWorkload
import com.example.llamadroid.util.CustomBinaryFamily
import com.example.llamadroid.util.CustomBinaryPackage
import com.example.llamadroid.util.DeviceAcceleration
import com.example.llamadroid.util.DynamicFeatureManager

// Native engine ("binary") picker shared by Settings -> General and the chat server editor.

internal data class NativeBinaryOption(
    val value: String,
    val label: String,
    val detail: String? = null,
    val enabled: Boolean = true
)

internal fun isExperimentalNativeBinarySelection(selection: String): Boolean =
    selection == SettingsRepository.NATIVE_BINARY_LLM_SNAPDRAGON_OPENCL ||
        selection == SettingsRepository.NATIVE_BINARY_SD_SNAPDRAGON_VULKAN ||
        selection == SettingsRepository.NATIVE_BINARY_SD_SNAPDRAGON_OPENCL ||
        selection == SettingsRepository.NATIVE_BINARY_LLM_HEXAGON ||
        selection == SettingsRepository.NATIVE_BINARY_SD_HEXAGON

internal fun nativeBinarySelectionForCpuTier(tier: String): String =
    when (tier) {
        "armv9" -> SettingsRepository.NATIVE_BINARY_CPU_ARMV9
        "dotprod" -> SettingsRepository.NATIVE_BINARY_CPU_DOTPROD
        else -> SettingsRepository.NATIVE_BINARY_CPU_BASELINE
    }

internal fun isConcreteCpuNativeBinarySelection(selection: String): Boolean =
    selection == SettingsRepository.NATIVE_BINARY_CPU_AUTO ||
        selection == SettingsRepository.NATIVE_BINARY_CPU_BASELINE ||
        selection == SettingsRepository.NATIVE_BINARY_CPU_DOTPROD ||
        selection == SettingsRepository.NATIVE_BINARY_CPU_ARMV9 ||
        selection == SettingsRepository.NATIVE_BINARY_CPU_I8MM

@Composable
internal fun cpuNativeBinaryOption(
    value: String,
    label: String,
    availability: BinaryAvailability
): NativeBinaryOption {
    val detail = when {
        !availability.hardwareCompatible -> stringResource(R.string.general_native_binary_cpu_incompatible)
        !availability.abiCompatible -> stringResource(R.string.general_native_binary_unavailable)
        !availability.installed -> stringResource(R.string.general_native_binary_not_included)
        !availability.complete -> stringResource(R.string.general_native_binary_module_incomplete_short)
        availability.quarantined -> stringResource(R.string.general_native_binary_unavailable)
        availability.usable -> stringResource(R.string.general_native_binary_available_optimized)
        else -> stringResource(R.string.general_native_binary_not_included)
    }
    return NativeBinaryOption(
        value = value,
        label = label,
        detail = detail,
        enabled = availability.hardwareCompatible && availability.abiCompatible
    )
}

@Composable
internal fun cpuNativeBinaryOption(
    value: String,
    label: String,
    compatible: Boolean
): NativeBinaryOption =
    NativeBinaryOption(
        value,
        label,
        detail = if (compatible) {
            stringResource(R.string.general_native_binary_available_optimized)
        } else {
            stringResource(R.string.general_native_binary_cpu_incompatible)
        },
        enabled = compatible
    )

internal fun cpuTierCompatible(deviceCpuTier: String, selection: String): Boolean =
    when (selection) {
        SettingsRepository.NATIVE_BINARY_CPU_BASELINE -> true
        SettingsRepository.NATIVE_BINARY_CPU_DOTPROD -> deviceCpuTier == "dotprod" || deviceCpuTier == "armv9"
        SettingsRepository.NATIVE_BINARY_CPU_ARMV9 -> deviceCpuTier == "armv9"
        else -> false
    }

@Composable
internal fun automaticLlmDetail(
    resolution: com.example.llamadroid.data.binary.BinaryResolution,
    binaryBaseName: String
): String {
    val effective = when (resolution.effective) {
        com.example.llamadroid.data.binary.EffectiveLlamaBinary.CPU_I8MM ->
            stringResource(R.string.general_native_binary_cpu_i8mm, binaryBaseName)
        com.example.llamadroid.data.binary.EffectiveLlamaBinary.CPU_ARMV9 ->
            stringResource(R.string.general_native_binary_cpu_armv9, binaryBaseName)
        com.example.llamadroid.data.binary.EffectiveLlamaBinary.CPU_DOTPROD ->
            stringResource(R.string.general_native_binary_cpu_dotprod, binaryBaseName)
        com.example.llamadroid.data.binary.EffectiveLlamaBinary.CPU_BASELINE ->
            stringResource(R.string.general_native_binary_cpu_baseline, binaryBaseName)
        com.example.llamadroid.data.binary.EffectiveLlamaBinary.OPENCL ->
            stringResource(R.string.general_native_binary_llm_opencl_experimental)
        com.example.llamadroid.data.binary.EffectiveLlamaBinary.VULKAN ->
            stringResource(R.string.general_native_binary_sd_vulkan_experimental)
        com.example.llamadroid.data.binary.EffectiveLlamaBinary.HEXAGON ->
            stringResource(R.string.general_native_binary_hexagon_experimental)
    }
    val current = stringResource(R.string.general_native_binary_currently_using, effective)
    val i8mmUnavailable = stringResource(R.string.general_native_binary_i8mm_not_delivered)
    return if (resolution.fallbackReason?.contains("i8mm", ignoreCase = true) == true) {
        "$current\n$i8mmUnavailable"
    } else {
        current
    }
}

@Composable
internal fun llmNativeBinaryOptions(
    baselineAvailability: BinaryAvailability,
    dotprodAvailability: BinaryAvailability,
    armv9Availability: BinaryAvailability,
    i8mmAvailability: BinaryAvailability,
    automaticDetail: String,
    binaryBaseName: String,
    acceleratorEnabled: Boolean,
    hexagonOption: NativeBinaryOption?,
    customPackages: List<CustomBinaryPackage>
): List<NativeBinaryOption> = listOf(
    NativeBinaryOption(
        SettingsRepository.NATIVE_BINARY_AUTO,
        stringResource(R.string.general_acceleration_mode_auto),
        detail = automaticDetail
    ),
    cpuNativeBinaryOption(
        SettingsRepository.NATIVE_BINARY_CPU_I8MM,
        stringResource(R.string.general_native_binary_cpu_i8mm, binaryBaseName),
        availability = i8mmAvailability
    ),
    cpuNativeBinaryOption(
        SettingsRepository.NATIVE_BINARY_CPU_ARMV9,
        stringResource(R.string.general_native_binary_cpu_armv9, binaryBaseName),
        availability = armv9Availability
    ),
    cpuNativeBinaryOption(
        SettingsRepository.NATIVE_BINARY_CPU_DOTPROD,
        stringResource(R.string.general_native_binary_cpu_dotprod, binaryBaseName),
        availability = dotprodAvailability
    ),
    cpuNativeBinaryOption(
        SettingsRepository.NATIVE_BINARY_CPU_BASELINE,
        stringResource(R.string.general_native_binary_cpu_baseline, binaryBaseName),
        availability = baselineAvailability
    ),
    NativeBinaryOption(
        SettingsRepository.NATIVE_BINARY_LLM_SNAPDRAGON_OPENCL,
        stringResource(R.string.general_native_binary_llm_opencl_experimental),
        detail = if (acceleratorEnabled) {
            stringResource(R.string.general_native_binary_available_gpu_engine)
        } else {
            stringResource(R.string.general_native_binary_unavailable)
        },
        enabled = acceleratorEnabled
    )
) + listOfNotNull(hexagonOption) + customPackages
    .filter { it.family == CustomBinaryFamily.LLM_SERVER }
    .map {
        NativeBinaryOption(
            it.selectionValue,
            it.name,
            detail = stringResource(R.string.binary_catalog_custom_picker_detail, it.version)
        )
    }

@Composable
internal fun sdNativeBinaryOptions(
    deviceCpuTier: String,
    binaryBaseName: String,
    i8mmEnabled: Boolean,
    acceleratorEnabled: Boolean,
    hexagonOption: NativeBinaryOption?,
    customPackages: List<CustomBinaryPackage>
): List<NativeBinaryOption> = listOf(
    NativeBinaryOption(
        SettingsRepository.NATIVE_BINARY_AUTO,
        stringResource(R.string.general_acceleration_mode_auto)
    ),
    cpuNativeBinaryOption(
        SettingsRepository.NATIVE_BINARY_CPU_I8MM,
        stringResource(R.string.general_native_binary_cpu_i8mm, binaryBaseName),
        compatible = i8mmEnabled
    ),
    cpuNativeBinaryOption(
        SettingsRepository.NATIVE_BINARY_CPU_ARMV9,
        stringResource(R.string.general_native_binary_cpu_armv9, binaryBaseName),
        compatible = cpuTierCompatible(deviceCpuTier, SettingsRepository.NATIVE_BINARY_CPU_ARMV9)
    ),
    cpuNativeBinaryOption(
        SettingsRepository.NATIVE_BINARY_CPU_DOTPROD,
        stringResource(R.string.general_native_binary_cpu_dotprod, binaryBaseName),
        compatible = cpuTierCompatible(deviceCpuTier, SettingsRepository.NATIVE_BINARY_CPU_DOTPROD)
    ),
    cpuNativeBinaryOption(
        SettingsRepository.NATIVE_BINARY_CPU_BASELINE,
        stringResource(R.string.general_native_binary_cpu_baseline, binaryBaseName),
        compatible = true
    ),
    NativeBinaryOption(
        SettingsRepository.NATIVE_BINARY_SD_SNAPDRAGON_VULKAN,
        stringResource(R.string.general_native_binary_sd_vulkan_experimental),
        detail = if (acceleratorEnabled) {
            stringResource(R.string.general_native_binary_available_gpu_engine)
        } else {
            stringResource(R.string.general_native_binary_unavailable)
        },
        enabled = acceleratorEnabled
    ),
    NativeBinaryOption(
        SettingsRepository.NATIVE_BINARY_SD_SNAPDRAGON_OPENCL,
        stringResource(R.string.general_native_binary_sd_opencl_experimental),
        detail = if (acceleratorEnabled) {
            stringResource(R.string.general_native_binary_available_gpu_engine)
        } else {
            stringResource(R.string.general_native_binary_unavailable)
        },
        enabled = acceleratorEnabled
    )
) + listOfNotNull(hexagonOption) + customPackages
    .filter { it.family == CustomBinaryFamily.STABLE_DIFFUSION }
    .map {
        NativeBinaryOption(
            it.selectionValue,
            it.name,
            detail = stringResource(R.string.binary_catalog_custom_picker_detail, it.version)
        )
    }

@Composable
internal fun nativeBinaryAcceleratorMessage(
    isSnapdragonCompatible: Boolean,
    isInstalled: Boolean,
    runtimeFailure: String?
): String? = when {
    !isSnapdragonCompatible -> stringResource(R.string.general_native_binary_device_unsupported)
    !isInstalled -> stringResource(R.string.general_native_binary_module_missing)
    runtimeFailure != null -> stringResource(R.string.general_native_binary_previous_failure, runtimeFailure)
    else -> null
}

@Composable
internal fun NativeBinarySelector(
    label: String,
    selected: String,
    options: List<NativeBinaryOption>,
    onSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = options.firstOrNull { it.value == selected }?.label ?: options.first().label

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = selectedLabel,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = null
                )
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(
                                    option.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                option.detail?.let { detail ->
                                    Text(
                                        detail,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        },
                        enabled = option.enabled,
                        onClick = {
                            onSelected(option.value)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

/** Starts the on-demand install of the CPU-tier module behind [selection] when the device can run it and it is missing. */
internal fun requestLlmCpuModuleIfMissing(context: Context, binaryRepo: BinaryRepository, selection: String) {
    val tier = BinaryRepository.exactCpuTierForNativeSelection(selection) ?: return
    val availability = binaryRepo.llamaCpuTierAvailability(tier)
    if (!availability.hardwareCompatible || availability.installed) return
    DynamicFeatureManager.getLlmCpuModuleForTier(tier)?.let { module ->
        DynamicFeatureManager.installModule(context, module)
    }
}

/**
 * The LLM engine picker: dropdown, CPU-tier install button, incomplete/quarantine notes, accelerator message and
 * the experimental-engine confirmation. It reads and writes [settingsRepo]'s `llmNativeBinarySelection` (the global
 * settings in General, the draft repo in the server editor, where it is saved per server).
 *
 * @param onOpenGeneralSettings when non-null (server editor) the picker adds a hint plus a button that opens
 *   Settings -> General for GPU/NPU modules that are not installed, and the NPU quantization note.
 * @param onModulesChanged called after a quarantine reset so the caller can refresh its module list.
 */
@Composable
internal fun LlmEnginePicker(
    context: Context,
    settingsRepo: SettingsRepository,
    customPackages: List<CustomBinaryPackage>,
    modifier: Modifier = Modifier,
    onOpenGeneralSettings: (() -> Unit)? = null,
    onModulesChanged: () -> Unit = {}
) {
    val selection by settingsRepo.llmNativeBinarySelection.collectAsState()
    val optionalModuleStates by DynamicFeatureManager.optionalModuleStates.collectAsState()
    val runtimeFailures by DeviceAcceleration.runtimeFailures.collectAsState()
    val binaryRepo = remember { BinaryRepository(context) }
    val isSnapdragonCompatible = remember { DeviceAcceleration.isSnapdragonCompatible() }
    val refresh = optionalModuleStates.hashCode()
    val baseline = refresh.let { binaryRepo.llamaCpuTierAvailability(BinaryRepository.TIER_BASELINE) }
    val dotprod = refresh.let { binaryRepo.llamaCpuTierAvailability(BinaryRepository.TIER_DOTPROD) }
    val armv9 = refresh.let { binaryRepo.llamaCpuTierAvailability(BinaryRepository.TIER_ARMV9) }
    val i8mm = refresh.let { binaryRepo.llamaCpuTierAvailability(BinaryRepository.TIER_I8MM) }
    val acceleratorInstalled = refresh.let {
        DynamicFeatureManager.isModuleInstalled(context, DeviceAcceleration.MODULE_LLM_SNAPDRAGON_OPENCL)
    }
    val hexagonSupported = remember { isHexagonSelectionSupported(isSnapdragonCompatible) }
    val hexagonInstalled = refresh.let {
        isHexagonModuleInstalled(context, DeviceAcceleration.MODULE_LLM_SNAPDRAGON_HEXAGON)
    }
    val hexagonOption = hexagonNativeBinaryOption(
        SettingsRepository.NATIVE_BINARY_LLM_HEXAGON, hexagonSupported, hexagonInstalled
    )
    val acceleratorMessage = nativeBinaryAcceleratorMessage(
        isSnapdragonCompatible = isSnapdragonCompatible,
        isInstalled = acceleratorInstalled,
        runtimeFailure = runtimeFailures[AccelerationWorkload.LLM]
    )
    val normalized = SettingsRepository.normalizeLlmNativeBinarySelection(selection)
    val resolution = remember(normalized, refresh) { binaryRepo.resolveCurrentLlamaBinary(normalized) }
    val cpuTier = BinaryRepository.exactCpuTierForNativeSelection(normalized)
    val cpuAvailability = when (cpuTier) {
        BinaryRepository.TIER_BASELINE -> baseline
        BinaryRepository.TIER_DOTPROD -> dotprod
        BinaryRepository.TIER_ARMV9 -> armv9
        BinaryRepository.TIER_I8MM -> i8mm
        else -> null
    }
    val cpuModule = cpuTier?.let(DynamicFeatureManager::getLlmCpuModuleForTier)
    val moduleState = cpuModule?.let { optionalModuleStates[it] }
    val canInstallCpuModule = cpuModule != null && cpuAvailability != null &&
        cpuAvailability.hardwareCompatible && !cpuAvailability.installed
    val cpuModuleIncomplete = cpuAvailability != null && cpuAvailability.installed && !cpuAvailability.complete
    var pendingExperimental by remember { mutableStateOf<String?>(null) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        NativeBinarySelector(
            label = stringResource(R.string.general_acceleration_llm),
            selected = normalized,
            options = llmNativeBinaryOptions(
                baselineAvailability = baseline,
                dotprodAvailability = dotprod,
                armv9Availability = armv9,
                i8mmAvailability = i8mm,
                automaticDetail = automaticLlmDetail(resolution, binaryBaseName = "llama_server"),
                binaryBaseName = "llama_server",
                acceleratorEnabled = isSnapdragonCompatible && acceleratorInstalled,
                hexagonOption = hexagonOption,
                customPackages = customPackages
            ),
            onSelected = { picked ->
                if (isExperimentalNativeBinarySelection(picked)) {
                    pendingExperimental = picked
                } else {
                    settingsRepo.setLlmNativeBinarySelection(picked)
                    requestLlmCpuModuleIfMissing(context, binaryRepo, picked)
                }
            }
        )
        val installable = cpuModule?.takeIf { canInstallCpuModule }
        if (installable != null) {
            OutlinedButton(
                onClick = { DynamicFeatureManager.installModule(context, installable) },
                modifier = Modifier.fillMaxWidth()
            ) {
                val progress = moduleState?.progress
                Text(
                    if (moduleState?.status == com.example.llamadroid.util.AccelerationStatus.INSTALLING &&
                        progress != null
                    ) {
                        stringResource(R.string.general_native_binary_installing_cpu, progress)
                    } else {
                        stringResource(R.string.general_native_binary_install_cpu)
                    }
                )
            }
        }
        if (cpuModuleIncomplete) {
            Text(
                stringResource(R.string.general_native_binary_module_incomplete),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        if (i8mm.quarantined) {
            OutlinedButton(
                onClick = {
                    binaryRepo.clearI8mmQuarantineForCurrentVersion()
                    settingsRepo.setLlmNativeBinarySelection(SettingsRepository.NATIVE_BINARY_CPU_I8MM)
                    onModulesChanged()
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.general_native_binary_retry_i8mm)) }
        }
        acceleratorMessage?.let { message ->
            Text(
                message,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
            )
        }
        if (onOpenGeneralSettings != null) {
            if (normalized == SettingsRepository.NATIVE_BINARY_LLM_HEXAGON) {
                Text(
                    stringResource(R.string.general_native_binary_hexagon_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                )
            }
            val acceleratorMissing = isSnapdragonCompatible && !acceleratorInstalled
            val hexagonMissing = hexagonSupported && !hexagonInstalled
            if (acceleratorMissing || hexagonMissing) {
                Text(
                    stringResource(R.string.srv_engine_install_in_settings),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                )
                OutlinedButton(onClick = onOpenGeneralSettings, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(R.string.srv_engine_open_general),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
    pendingExperimental?.let { pending ->
        ExperimentalEngineWarningDialog(
            selection = pending,
            onConfirm = {
                settingsRepo.setLlmNativeBinarySelection(pending)
                pendingExperimental = null
            },
            onDismiss = { pendingExperimental = null }
        )
    }
}

/** Warning shown before an experimental GPU/NPU engine is saved; the text depends on the engine. */
@Composable
fun ExperimentalEngineWarningDialog(
    selection: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val npuServer = selection == SettingsRepository.NATIVE_BINARY_LLM_HEXAGON
    val npuImage = selection == SettingsRepository.NATIVE_BINARY_SD_HEXAGON
    val npu = npuServer || npuImage
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (npu) R.string.general_native_binary_npu_warning_title
                    else R.string.general_native_binary_experimental_warning_title
                )
            )
        },
        text = {
            Text(
                stringResource(
                    when {
                        npuServer -> R.string.general_native_binary_npu_warning_body
                        npuImage -> R.string.general_native_binary_npu_image_warning_body
                        else -> R.string.general_native_binary_experimental_warning_body
                    }
                ),
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    stringResource(
                        if (npu) R.string.general_native_binary_npu_confirm
                        else R.string.general_native_binary_experimental_confirm
                    )
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
