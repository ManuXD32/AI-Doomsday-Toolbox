package com.example.llamadroid.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.example.llamadroid.R
import com.example.llamadroid.sd.SdMainLayout
import com.example.llamadroid.sd.SdModelFamily
import com.example.llamadroid.sd.dgl.SdDglFeature
import com.example.llamadroid.sd.dgl.sdDglFeatureFamilyBlock
import com.example.llamadroid.service.SDConfig
import com.example.llamadroid.ui.components.SdPhotoMakerIdInputs
import org.json.JSONObject

/**
 * Image options that run as DGL scripts (stable-diffusion.cpp master-1171): PhotoMaker v2 identity inputs,
 * skip-layer guidance and the reference-image options. Kept out of `ImageGenScreen` as one saved state object.
 */
data class SdDglImageOptions(
    val idImagesDir: String? = null,
    val embeddingPath: String? = null,
    val slgEnabled: Boolean = false,
    val slgScale: String = "2.5",
    val skipLayers: String = "7,8,9",
    val skipStart: String = "",
    val skipEnd: String = "",
    val refIndexMode: String? = null,
    val forceRefTimestepZero: Boolean = false,
    val resizeRefBeforeVae: Boolean = true
) {
    /** Any reference-image option differs from its default (these route the job to a DGL script). */
    fun hasRefImageOptions(): Boolean = refIndexMode != null || forceRefTimestepZero || !resizeRefBeforeVae

    fun toJson(): JSONObject = JSONObject()
        .put("idDir", idImagesDir).put("embedding", embeddingPath)
        .put("slg", slgEnabled).put("slgScale", slgScale).put("layers", skipLayers)
        .put("start", skipStart).put("end", skipEnd)
        .put("refMode", refIndexMode).put("forceZero", forceRefTimestepZero).put("resize", resizeRefBeforeVae)

    companion object {
        fun fromDraft(draft: JSONObject?): SdDglImageOptions {
            val json = draft?.optJSONObject("dgl") ?: return SdDglImageOptions()
            fun text(key: String) = json.optString(key).ifBlank { null }
            return SdDglImageOptions(
                idImagesDir = text("idDir"),
                embeddingPath = text("embedding"),
                slgEnabled = json.optBoolean("slg"),
                slgScale = json.optString("slgScale", "2.5"),
                skipLayers = json.optString("layers", "7,8,9"),
                skipStart = json.optString("start"),
                skipEnd = json.optString("end"),
                refIndexMode = text("refMode"),
                forceRefTimestepZero = json.optBoolean("forceZero"),
                resizeRefBeforeVae = json.optBoolean("resize", true)
            )
        }
    }
}

/**
 * Applies the saved DGL options to a launch config. Reference-image options left over from a reference-edit
 * model are dropped for other [family] values (a null family keeps them), so they cannot turn a plain job into
 * a DGL feature combination.
 */
internal fun SDConfig.withDglOptions(options: SdDglImageOptions, family: SdModelFamily? = null): SDConfig {
    val refOptions = family == null || family in sdDglReferenceEditFamilies
    return copy(
        photoMakerIdImagesDir = options.idImagesDir,
        photoMakerIdEmbeddingPath = options.embeddingPath,
        slgScale = if (options.slgEnabled) options.slgScale.toFloatOrNull() else null,
        skipLayers = if (options.slgEnabled) options.skipLayers.trim() else "",
        skipLayerStart = if (options.slgEnabled) options.skipStart.toFloatOrNull() else null,
        skipLayerEnd = if (options.slgEnabled) options.skipEnd.toFloatOrNull() else null,
        refIndexMode = options.refIndexMode.takeIf { refOptions },
        forceRefTimestepZero = options.forceRefTimestepZero && refOptions,
        resizeRefBeforeVae = options.resizeRefBeforeVae || !refOptions
    )
}

internal val sdDglReferenceEditFamilies = setOf(
    SdModelFamily.QWEN_IMAGE, SdModelFamily.QWEN_IMAGE_EDIT, SdModelFamily.FLUX_KONTEXT, SdModelFamily.FLUX_2
)

/** True when the DGL options block may have something to show for [family] (checkpoint, SD3, reference-edit). */
internal fun sdDglOptionsFamily(family: SdModelFamily?): Boolean =
    family == SdModelFamily.CHECKPOINT || family == SdModelFamily.SD3 || family in sdDglReferenceEditFamilies

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SdDglImageOptionsSection(
    options: SdDglImageOptions,
    onChange: (SdDglImageOptions) -> Unit,
    photoMakerSelected: Boolean,
    family: SdModelFamily?,
    variant: String? = null,
    mainLayout: SdMainLayout? = SdMainLayout.FULL_MODEL,
    /** True when another DGL-only feature (IP-Adapter, PhotoMaker, ADetailer) is already on: SLG cannot join it. */
    slgBlockedByOtherFeature: Boolean = false
) {
    val reference = family in sdDglReferenceEditFamilies
    // Only offer what the DGL router supports for this family/variant (sd1 and sdxl checkpoints).
    val slgSupported = family != null && sdDglFeatureFamilyBlock(SdDglFeature.SLG, family, variant, mainLayout) == null
    val photoMakerSupported = photoMakerSelected && family != null &&
        sdDglFeatureFamilyBlock(SdDglFeature.PHOTOMAKER, family, variant, mainLayout) == null
    val checkpoint = slgSupported
    if (!photoMakerSupported && !checkpoint && !reference) return
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (photoMakerSupported) {
            SdPhotoMakerIdInputs(
                embeddingPath = options.embeddingPath,
                idImagesDir = options.idImagesDir,
                onEmbeddingPathChange = { onChange(options.copy(embeddingPath = it)) },
                onIdImagesDirChange = { onChange(options.copy(idImagesDir = it)) }
            )
        }
        if (checkpoint) {
            val slgLocked = slgBlockedByOtherFeature && !options.slgEnabled
            LabeledSwitchRow(stringResource(R.string.sd_slg_title), options.slgEnabled, enabled = !slgLocked) {
                onChange(options.copy(slgEnabled = it))
            }
            if (slgLocked) {
                Text(
                    stringResource(R.string.sd_dgl_gate_combination),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (options.slgEnabled) {
                OutlinedTextField(
                    value = options.slgScale,
                    onValueChange = { onChange(options.copy(slgScale = it)) },
                    label = { Text(stringResource(R.string.sd_slg_scale)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = options.skipLayers,
                    onValueChange = { onChange(options.copy(skipLayers = it)) },
                    label = { Text(stringResource(R.string.sd_slg_layers)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = options.skipStart,
                        onValueChange = { onChange(options.copy(skipStart = it)) },
                        label = { Text(stringResource(R.string.sd_slg_start), maxLines = 1) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = options.skipEnd,
                        onValueChange = { onChange(options.copy(skipEnd = it)) },
                        label = { Text(stringResource(R.string.sd_slg_end), maxLines = 1) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        if (reference) {
            Text(stringResource(R.string.sd_ref_options_title), style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(null to R.string.sd_ref_index_default, "fixed" to R.string.sd_ref_index_fixed,
                    "increase" to R.string.sd_ref_index_increase, "decrease" to R.string.sd_ref_index_decrease).forEach { (mode, label) ->
                    FilterChip(
                        selected = options.refIndexMode == mode,
                        onClick = { onChange(options.copy(refIndexMode = mode)) },
                        label = { Text(stringResource(label), maxLines = 1) }
                    )
                }
            }
            LabeledSwitchRow(stringResource(R.string.sd_ref_force_timestep_zero), options.forceRefTimestepZero) {
                onChange(options.copy(forceRefTimestepZero = it))
            }
            LabeledSwitchRow(stringResource(R.string.sd_ref_resize_before_vae), options.resizeRefBeforeVae) {
                onChange(options.copy(resizeRefBeforeVae = it))
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
