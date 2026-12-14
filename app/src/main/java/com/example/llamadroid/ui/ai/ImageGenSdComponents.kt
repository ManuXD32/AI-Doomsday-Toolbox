package com.example.llamadroid.ui.ai

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.data.db.ModelEntity
import com.example.llamadroid.sd.SdComponentRole
import com.example.llamadroid.sd.SdParamsBackendProfile
import com.example.llamadroid.sd.SdParamsBackendPreset
import com.example.llamadroid.sd.SdParamsModule
import com.example.llamadroid.sd.SdParamsResidency
import com.example.llamadroid.sd.resolveSdParamsBackendProfile
import com.example.llamadroid.sd.SdRuntimeBackendMode
import com.example.llamadroid.sd.SdArtifactInspection
import com.example.llamadroid.sd.matchesSdFamily
import com.example.llamadroid.service.*
import androidx.compose.ui.res.stringResource
import com.example.llamadroid.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import java.util.*


internal data class PreparedImageInput(
    val uri: Uri,
    val path: String,
    val resolution: Pair<Int, Int>?
)

internal const val IMAGE_GEN_UI_DIAGNOSTIC_SOURCE = "image_generation_ui"

internal suspend fun prepareImageInputForMode(
    context: Context,
    uri: Uri,
    targetMode: Int,
    tempFileName: String
): PreparedImageInput? = withContext(Dispatchers.IO) {
    val tempFile = freshImageInputFile(context, tempFileName.removeSuffix(".png"))
    if (targetMode == 2) {
        copyAndValidateImage(context, uri, tempFile)
        val resolution = readImageResolution(context, uri)
        return@withContext PreparedImageInput(
            uri = uri,
            path = tempFile.absolutePath,
            resolution = resolution
        )
    }

    context.contentResolver.openInputStream(uri)?.use { inputStream ->
        val originalBitmap = BitmapFactory.decodeStream(inputStream) ?: return@use null
        val processedBitmap = if (originalBitmap.width != originalBitmap.height) {
            val size = maxOf(originalBitmap.width, originalBitmap.height)
            val squareBitmap = androidx.core.graphics.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(squareBitmap)
            canvas.drawColor(android.graphics.Color.BLACK)
            val left = (size - originalBitmap.width) / 2f
            val top = (size - originalBitmap.height) / 2f
            canvas.drawBitmap(originalBitmap, left, top, null)
            squareBitmap
        } else {
            originalBitmap
        }

        FileOutputStream(tempFile).use { out ->
            processedBitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        }

        return@withContext PreparedImageInput(
            uri = uri,
            path = tempFile.absolutePath,
            resolution = originalBitmap.width to originalBitmap.height
        )
    }

    null
}

internal fun filterSdComponents(
    models: List<ModelEntity>,
    family: com.example.llamadroid.sd.SdModelFamily?,
    variant: String?
): List<ModelEntity> {
    if (family == null) return emptyList()
    return models.filter { it.matchesSdFamily(family, variant) }
}

@Composable
internal fun SdGenerationInspectionCard(
    inspection: SdArtifactInspection,
    selectedFamily: com.example.llamadroid.sd.SdModelFamily?,
    isManualOverride: Boolean
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                stringResource(R.string.sd_models_detected_format, inspection.format.storedValue),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                stringResource(
                    R.string.sd_models_detected_layout,
                    inspection.artifactLayout.storedValue
                ),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                stringResource(
                    R.string.sd_models_selected_family,
                    selectedFamily?.let(::sdFamilyLabelRes)?.let { stringResource(it) }
                        ?: stringResource(R.string.sd_models_unknown_value)
                ),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (isManualOverride) {
                Text(
                    stringResource(R.string.sd_models_manual_override_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                stringResource(
                    R.string.sd_models_inspection_confidence,
                    inspection.confidence.storedValue
                ),
                style = MaterialTheme.typography.bodySmall,
                color = if (inspection.confidence == com.example.llamadroid.sd.SdInspectionConfidence.HIGH) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (inspection.warnings.isNotEmpty()) {
                Text(
                    stringResource(
                        R.string.sd_models_inspection_warnings,
                        inspection.warnings.take(2).joinToString(" • ")
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

internal fun componentRoleLabelRes(role: SdComponentRole): Int = when (role) {
    SdComponentRole.MAIN_MODEL -> R.string.imagegen_component_main_model
    SdComponentRole.VAE -> R.string.imagegen_component_vae
    SdComponentRole.TAE -> R.string.imagegen_component_tae
    SdComponentRole.CLIP_L -> R.string.imagegen_component_clip_l
    SdComponentRole.CLIP_G -> R.string.imagegen_component_clip_g
    SdComponentRole.T5XXL -> R.string.imagegen_component_t5xxl
    SdComponentRole.LLM -> R.string.imagegen_component_llm
    SdComponentRole.LLM_VISION -> R.string.imagegen_component_llm_vision
    SdComponentRole.CONTROLNET -> R.string.imagegen_component_controlnet
    SdComponentRole.LORA -> R.string.imagegen_component_lora
    SdComponentRole.PHOTOMAKER -> R.string.imagegen_component_photomaker
    SdComponentRole.CLIP_VISION -> R.string.sd_type_clip_vision
    SdComponentRole.IP_ADAPTER -> R.string.sd_type_ip_adapter
    SdComponentRole.UPSCALER -> R.string.imagegen_component_upscaler
}

internal fun componentRoleLabel(context: Context, role: SdComponentRole): String =
    context.getString(componentRoleLabelRes(role))

@Composable
internal fun componentRoleLabel(role: SdComponentRole): String = stringResource(componentRoleLabelRes(role))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LocalSdCliMemoryControls(
    paramsSpec: String,
    activeModules: Set<SdParamsModule>,
    runtimeMode: SdRuntimeBackendMode,
    enabled: Boolean,
    maxRamEnabled: Boolean,
    maxRamGiB: String,
    onParamsBackendChange: (String) -> Unit,
    onRuntimeBackendChange: (SdRuntimeBackendMode) -> Unit,
    onMaxRamEnabledChange: (Boolean) -> Unit,
    onMaxRamGiBChange: (String) -> Unit
) {
    Text(
        stringResource(R.string.sd_models_local_backend_title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary
    )
    Text(
        stringResource(R.string.imagegen_local_sd_memory_help),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(modifier = Modifier.height(8.dp))
    Column(modifier = Modifier.fillMaxWidth()) {
        SdParamsBackendProfileControls(
            value = paramsSpec,
            activeModules = activeModules,
            enabled = enabled,
            onValueChange = onParamsBackendChange
        )
        Spacer(modifier = Modifier.height(8.dp))
        SdRuntimeBackendDropdown(
            modifier = Modifier.fillMaxWidth(),
            value = runtimeMode,
            enabled = enabled,
            onValueChange = onRuntimeBackendChange
        )
    }
    Spacer(modifier = Modifier.height(12.dp))
    LabeledSwitchRow(
        label = stringResource(R.string.imagegen_max_cpu_ram_toggle), checked = maxRamEnabled,
        onCheckedChange = onMaxRamEnabledChange
    )
    ThermalGuardToggle()
    Text(
        stringResource(R.string.imagegen_max_cpu_ram_desc),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    if (maxRamEnabled) {
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = maxRamGiB,
            onValueChange = onMaxRamGiBChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.imagegen_max_cpu_ram_label)) },
            supportingText = { Text(stringResource(R.string.imagegen_max_cpu_ram_support)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            shape = RoundedCornerShape(12.dp)
        )
    }
}

/**
 * Run-screen authoritative parameter placement. The selected model's saved
 * profile is used as the initial value; changing a preset or row immediately
 * changes the immutable SDConfig that will be sent to the native service.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SdParamsBackendProfileControls(
    value: String,
    activeModules: Set<SdParamsModule>,
    enabled: Boolean,
    onValueChange: (String) -> Unit
) {
    var profile by remember(value) {
        mutableStateOf(resolveSdParamsBackendProfile(value))
    }
    var presetExpanded by remember { mutableStateOf(false) }
    // The chosen value changes whenever a row is edited. Keeping expansion
    // independent from that value prevents the entire editor from collapsing
    // after every component selection.
    var rowsVisible by rememberSaveable { mutableStateOf(false) }

    fun setProfile(next: SdParamsBackendProfile) {
        profile = next
        onValueChange(next.storedValue)
    }

    val presetLabel = when (profile.preset) {
        SdParamsBackendPreset.NORMAL -> stringResource(R.string.sd_params_backend_normal)
        SdParamsBackendPreset.TEXT_ENCODERS_ON_DISK -> stringResource(R.string.sd_params_backend_te_disk)
        SdParamsBackendPreset.EVERYTHING_ON_DISK -> stringResource(R.string.sd_params_backend_everything_disk)
        SdParamsBackendPreset.MIXED -> stringResource(R.string.sd_params_backend_custom)
    }

    ExposedDropdownMenuBox(
        expanded = presetExpanded,
        onExpandedChange = { if (enabled) presetExpanded = !presetExpanded }
    ) {
        OutlinedTextField(
            value = presetLabel,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().menuAnchor(),
            label = { Text(stringResource(R.string.sd_params_backend_title)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = presetExpanded) },
            shape = RoundedCornerShape(12.dp),
            supportingText = {
                Text(
                    stringResource(
                        R.string.sd_params_backend_current,
                        profile.cliValue ?: stringResource(R.string.sd_params_backend_module_auto)
                    )
                )
            }
        )
        ExposedDropdownMenu(
            expanded = presetExpanded,
            onDismissRequest = { presetExpanded = false }
        ) {
            listOf(
                SdParamsBackendPreset.NORMAL,
                SdParamsBackendPreset.TEXT_ENCODERS_ON_DISK,
                SdParamsBackendPreset.EVERYTHING_ON_DISK
            ).forEach { preset ->
                DropdownMenuItem(
                    text = {
                        Text(
                            when (preset) {
                                SdParamsBackendPreset.NORMAL -> stringResource(R.string.sd_params_backend_normal)
                                SdParamsBackendPreset.TEXT_ENCODERS_ON_DISK -> stringResource(R.string.sd_params_backend_te_disk)
                                SdParamsBackendPreset.EVERYTHING_ON_DISK -> stringResource(R.string.sd_params_backend_everything_disk)
                                SdParamsBackendPreset.MIXED -> stringResource(R.string.sd_params_backend_custom)
                            }
                        )
                    },
                    onClick = {
                        setProfile(SdParamsBackendProfile.forPreset(preset))
                        presetExpanded = false
                    }
                )
            }
        }
    }

    Spacer(modifier = Modifier.height(6.dp))
    Text(
        stringResource(R.string.sd_params_backend_group_help),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    TextButton(
        onClick = { rowsVisible = !rowsVisible },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            if (rowsVisible) {
                stringResource(R.string.sd_params_backend_close_rows)
            } else {
                stringResource(R.string.sd_params_backend_open_rows)
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
    if (rowsVisible) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SdParamsModule.entries.filter { it in activeModules }.forEach { module ->
                var moduleExpanded by remember(module, value) { mutableStateOf(false) }
                val residency = profile.assignments[module] ?: SdParamsResidency.AUTO
                ExposedDropdownMenuBox(
                    expanded = moduleExpanded,
                    onExpandedChange = { if (enabled) moduleExpanded = !moduleExpanded }
                ) {
                    OutlinedTextField(
                        value = "${module.cliName}: ${if (residency == SdParamsResidency.DISK) stringResource(R.string.sd_params_backend_module_disk) else stringResource(R.string.sd_params_backend_module_auto)}",
                        onValueChange = {},
                        readOnly = true,
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth().menuAnchor(),
                        label = { Text(module.cliName) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = moduleExpanded) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )
                    ExposedDropdownMenu(
                        expanded = moduleExpanded,
                        onDismissRequest = { moduleExpanded = false }
                    ) {
                        listOf(SdParamsResidency.AUTO, SdParamsResidency.DISK).forEach { choice ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (choice == SdParamsResidency.DISK) {
                                            stringResource(R.string.sd_params_backend_module_disk)
                                        } else {
                                            stringResource(R.string.sd_params_backend_module_auto)
                                        }
                                    )
                                },
                                onClick = {
                                    setProfile(
                                        if (choice == SdParamsResidency.AUTO) {
                                            profile.copy(assignments = profile.assignments - module)
                                        } else {
                                            profile.withModule(module, choice)
                                        }
                                    )
                                    moduleExpanded = false
                                }
                            )
                        }
                    }
                }
            }
        }
    }
    if (profile.warnings.any { it.contains("te", ignoreCase = true) }) {
        Text(
            stringResource(R.string.sd_params_backend_conflict),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.tertiary
        )
    }
}

/** Inline choice chips instead of a popup menu: a popup near the bottom opened over the sticky Generate bar. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SdRuntimeBackendDropdown(
    modifier: Modifier = Modifier,
    value: SdRuntimeBackendMode,
    enabled: Boolean,
    onValueChange: (SdRuntimeBackendMode) -> Unit
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.sd_models_runtime_backend_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SdRuntimeBackendMode.entries.forEach { mode ->
                FilterChip(
                    selected = value == mode,
                    onClick = { onValueChange(mode) },
                    enabled = enabled,
                    label = { Text(sdRuntimeBackendModeLabel(mode), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
            }
        }
    }
}

@Composable
internal fun sdRuntimeBackendModeLabel(mode: SdRuntimeBackendMode): String = when (mode) {
    SdRuntimeBackendMode.AUTO -> stringResource(R.string.sd_models_backend_auto)
    SdRuntimeBackendMode.CPU -> stringResource(R.string.sd_models_runtime_backend_cpu)
}
