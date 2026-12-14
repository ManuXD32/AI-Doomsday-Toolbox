package com.example.llamadroid.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.util.AccelerationWorkload
import com.example.llamadroid.util.CpuFeatures
import com.example.llamadroid.util.CustomBinaryPackage
import com.example.llamadroid.util.DeviceAcceleration
import com.example.llamadroid.util.DynamicFeatureManager

// Stable Diffusion engine picker shared by Settings -> General (full block) and the Image/Video Gen screens (compact row).
// Both write `SettingsRepository.stableDiffusionNativeBinarySelection`; there is no per-screen engine state.

/** Everything the SD engine UI derives from device/module state, computed once per composition. */
internal class SdEngineUiState(
    val selection: String,
    val options: List<NativeBinaryOption>,
    val deviceCpuTier: String,
    val isSnapdragonCompatible: Boolean,
    val sdAcceleratorInstalled: Boolean,
    val llmAcceleratorInstalled: Boolean,
    val llmHexagonInstalled: Boolean,
    val sdHexagonInstalled: Boolean,
    val hexagonSupported: Boolean,
    val acceleratorMessage: String?
) {
    val needsGpuInstall: Boolean get() = isSnapdragonCompatible && (!llmAcceleratorInstalled || !sdAcceleratorInstalled)
}

@Composable
internal fun rememberSdEngineUiState(
    context: Context,
    settingsRepo: SettingsRepository,
    customPackages: List<CustomBinaryPackage>
): SdEngineUiState {
    val sdBinarySelection by settingsRepo.stableDiffusionNativeBinarySelection.collectAsState()
    val optionalModuleStates by DynamicFeatureManager.optionalModuleStates.collectAsState()
    val runtimeFailures by DeviceAcceleration.runtimeFailures.collectAsState()
    val isSnapdragonCompatible = remember { DeviceAcceleration.isSnapdragonCompatible() }
    val deviceCpuTier = remember { runCatching { CpuFeatures.getTier() }.getOrDefault("baseline") }
    val optionalModuleRefresh = optionalModuleStates.hashCode()
    val i8mmAvailable = optionalModuleRefresh.let { runCatching { CpuFeatures.hasI8mm() }.getOrDefault(false) }
    val llmAcceleratorInstalled = optionalModuleRefresh.let {
        DynamicFeatureManager.isModuleInstalled(context, DeviceAcceleration.MODULE_LLM_SNAPDRAGON_OPENCL)
    }
    val sdAcceleratorInstalled = optionalModuleRefresh.let {
        DeviceAcceleration.stableDiffusionSnapdragonModules.any { DynamicFeatureManager.isModuleInstalled(context, it) }
    }
    val hexagonSupported = remember { isHexagonSelectionSupported(isSnapdragonCompatible) }
    val llmHexagonInstalled = optionalModuleRefresh.let {
        isHexagonModuleInstalled(context, DeviceAcceleration.MODULE_LLM_SNAPDRAGON_HEXAGON)
    }
    val sdHexagonInstalled = optionalModuleRefresh.let {
        isHexagonModuleInstalled(context, DeviceAcceleration.MODULE_MEDIA_SNAPDRAGON_HEXAGON)
    }
    val hexagonOption = hexagonNativeBinaryOption(
        SettingsRepository.NATIVE_BINARY_SD_HEXAGON, hexagonSupported, sdHexagonInstalled
    )
    val message = nativeBinaryAcceleratorMessage(
        isSnapdragonCompatible = isSnapdragonCompatible,
        isInstalled = sdAcceleratorInstalled,
        runtimeFailure = runtimeFailures[AccelerationWorkload.STABLE_DIFFUSION]
    )
    val options = sdNativeBinaryOptions(
        deviceCpuTier = deviceCpuTier,
        binaryBaseName = "sd",
        i8mmEnabled = i8mmAvailable,
        acceleratorEnabled = isSnapdragonCompatible && sdAcceleratorInstalled,
        hexagonOption = hexagonOption,
        customPackages = customPackages
    )
    return SdEngineUiState(
        selection = SettingsRepository.normalizeStableDiffusionNativeBinarySelection(sdBinarySelection),
        options = options,
        deviceCpuTier = deviceCpuTier,
        isSnapdragonCompatible = isSnapdragonCompatible,
        sdAcceleratorInstalled = sdAcceleratorInstalled,
        llmAcceleratorInstalled = llmAcceleratorInstalled,
        llmHexagonInstalled = llmHexagonInstalled,
        sdHexagonInstalled = sdHexagonInstalled,
        hexagonSupported = hexagonSupported,
        acceleratorMessage = message
    )
}

/** Applies an engine choice: experimental engines go through [onNeedsConfirm]; the i8mm CPU tier triggers its module install. */
private fun applySdEngineSelection(
    context: Context,
    settingsRepo: SettingsRepository,
    selection: String,
    onNeedsConfirm: (String) -> Unit
) {
    if (isExperimentalNativeBinarySelection(selection)) {
        onNeedsConfirm(selection)
    } else {
        settingsRepo.setStableDiffusionNativeBinarySelection(selection)
        if (selection == SettingsRepository.NATIVE_BINARY_CPU_I8MM) {
            DynamicFeatureManager.installModule(context, DynamicFeatureManager.MODULE_MEDIA_I8MM)
        }
    }
}

/**
 * Label shown for the current engine. Automatic is annotated with the CPU tier it resolves to
 * ("Automatic -> CPU armv9"), where [automaticFormat] has one %1$s, using the tier option's own label when present.
 */
internal fun sdEngineDisplayLabel(
    selection: String,
    options: List<NativeBinaryOption>,
    deviceCpuTier: String,
    automaticFormat: String
): String {
    val fallback = options.firstOrNull()?.label.orEmpty()
    val selected = options.firstOrNull { it.value == selection } ?: return fallback
    if (selection != SettingsRepository.NATIVE_BINARY_AUTO) return selected.label
    val tierLabel = options.firstOrNull { it.value == nativeBinarySelectionForCpuTier(deviceCpuTier) }?.label
    return if (tierLabel == null) selected.label else String.format(java.util.Locale.getDefault(), automaticFormat, tierLabel)
}

/** True when the picker has at least one option the user cannot pick yet (module missing / unsupported). */
internal fun sdEngineHasUnavailableOption(options: List<NativeBinaryOption>): Boolean = options.any { !it.enabled }

/** Selector block used inside the General settings acceleration card (selector, messages, install buttons, warning dialog). */
@Composable
internal fun SdEngineSelectorBlock(
    context: Context,
    settingsRepo: SettingsRepository,
    customPackages: List<CustomBinaryPackage>
) {
    val state = rememberSdEngineUiState(context, settingsRepo, customPackages)
    var pendingExperimentalSelection by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        NativeBinarySelector(
            label = stringResource(R.string.general_acceleration_stable_diffusion),
            selected = state.selection,
            options = state.options,
            onSelected = { choice ->
                applySdEngineSelection(context, settingsRepo, choice) { pendingExperimentalSelection = it }
            }
        )
        state.acceleratorMessage?.let { message ->
            Text(
                message,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
            )
        }
        if (state.hexagonSupported) {
            HexagonEngineInstallButton(context, state.llmHexagonInstalled, state.sdHexagonInstalled)
            AcceleratorBenchmarkEntry(context)
        }
        if (state.needsGpuInstall) {
            OutlinedButton(
                onClick = { DynamicFeatureManager.installOptionalAccelerators(context) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.general_native_binary_install_gpu))
            }
        }
    }
    SdEngineExperimentalDialog(settingsRepo, pendingExperimentalSelection) { pendingExperimentalSelection = null }
}

@Composable
private fun SdEngineExperimentalDialog(settingsRepo: SettingsRepository, pending: String?, onClose: () -> Unit) {
    if (pending == null) return
    ExperimentalEngineWarningDialog(
        selection = pending,
        onConfirm = {
            settingsRepo.setStableDiffusionNativeBinarySelection(pending)
            onClose()
        },
        onDismiss = onClose
    )
}

/**
 * Compact "Engine: <current>" row for the Image and Video Gen screens. Writes the same setting as
 * Settings -> General. [enabled] must be false while a generation runs. Unavailable engines stay
 * disabled in the list; [onOpenSettings] links to Settings -> General where they can be installed.
 */
@Composable
fun SdEngineRow(
    settingsRepo: SettingsRepository,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onOpenSettings: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val customPackages = remember { com.example.llamadroid.util.CustomBinaryPackageManager(context).listPackages() }
    val state = rememberSdEngineUiState(context, settingsRepo, customPackages)
    var expanded by remember { mutableStateOf(false) }
    var pendingExperimentalSelection by remember { mutableStateOf<String?>(null) }
    val engineTitle = stringResource(R.string.sd_engine_row_label)
    val autoFormat = stringResource(R.string.sd_engine_row_auto_format)
    val currentLabel = sdEngineDisplayLabel(state.selection, state.options, state.deviceCpuTier, autoFormat)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.sd_engine_row_current, engineTitle, currentLabel),
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                state.options.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(option.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                            expanded = false
                            applySdEngineSelection(context, settingsRepo, option.value) { pendingExperimentalSelection = it }
                        }
                    )
                }
            }
        }
        Text(
            stringResource(if (enabled) R.string.sd_engine_row_hint else R.string.sd_engine_row_locked),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (onOpenSettings != null && (sdEngineHasUnavailableOption(state.options) || state.needsGpuInstall)) {
            TextButton(onClick = onOpenSettings, enabled = enabled) {
                Text(
                    stringResource(R.string.sd_engine_row_manage),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
    SdEngineExperimentalDialog(settingsRepo, pendingExperimentalSelection) { pendingExperimentalSelection = null }
}
