package com.example.llamadroid.ui.ai

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.example.llamadroid.R
import com.example.llamadroid.onnx.qnn.QNN_SD15_LICENSE_URL
import com.example.llamadroid.onnx.qnn.QnnFamily
import com.example.llamadroid.onnx.qnn.qnnFamily
import com.example.llamadroid.prompt.rewrite.PromptRewriteTarget
import com.example.llamadroid.ui.ai.promptrewrite.PromptRewriteRow
import com.example.llamadroid.ui.ai.promptrewrite.onnxRewriteContext
import com.example.llamadroid.onnx.qnn.QnnSampler
import com.example.llamadroid.onnx.qnn.QnnSdOptions
import com.example.llamadroid.onnx.qnn.qnnModelNameRes
import com.example.llamadroid.service.OnnxImageGenerationState
import java.io.File

/** Editable NPU options kept across recompositions and rotation. */
class QnnFormState(
    val prompt: MutableState<String>,
    val negativePrompt: MutableState<String>,
    val stepsText: MutableState<String>,
    val cfgText: MutableState<String>,
    val seedText: MutableState<String>,
    val samplerName: MutableState<String>
) {
    val sampler: QnnSampler
        get() = QnnSampler.entries.firstOrNull { it.name == samplerName.value } ?: QnnSampler.DPMPP_2M

    /** Null when the numeric fields are invalid; the caller shows [R.string.onnx_qnn_error_invalid_options]. */
    fun toOptions(): QnnSdOptions? {
        val steps = stepsText.value.toIntOrNull()
        val cfg = cfgText.value.toFloatOrNull()
        if (steps == null || steps !in QnnSdOptions.MIN_STEPS..QnnSdOptions.MAX_STEPS) return null
        if (cfg == null || cfg <= 0f || cfg > QnnSdOptions.MAX_CFG) return null
        return QnnSdOptions(
            prompt = prompt.value.trim(),
            negativePrompt = negativePrompt.value.trim(),
            steps = steps,
            cfgScale = cfg,
            seed = seedText.value.toLongOrNull() ?: -1L,
            sampler = sampler
        )
    }
}

@Composable
fun rememberQnnFormState(): QnnFormState = QnnFormState(
    prompt = rememberSaveable { mutableStateOf("") },
    negativePrompt = rememberSaveable { mutableStateOf("") },
    stepsText = rememberSaveable { mutableStateOf("20") },
    cfgText = rememberSaveable { mutableStateOf("7.5") },
    seedText = rememberSaveable { mutableStateOf("") },
    samplerName = rememberSaveable { mutableStateOf(QnnSampler.DPMPP_2M.name) }
)

/** Remembers that the user saw the OpenRAIL-M and Qualcomm runtime notice. */
object QnnLicensePrefs {
    private const val PREFS = "qnn_sd15"
    private const val KEY = "license_notice_accepted"

    fun isAccepted(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun accept(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(KEY, true) }
    }
}

/** ONNX Runtime versus Snapdragon NPU choice; shown only on supported devices. */
@Composable
fun OnnxEngineSelector(npuSelected: Boolean, enabled: Boolean, onSelect: (Boolean) -> Unit) {
    Card(shape = RoundedCornerShape(18.dp)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                stringResource(R.string.onnx_qnn_engine_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf(false, true).forEachIndexed { index, npu ->
                    SegmentedButton(
                        selected = npuSelected == npu,
                        onClick = { onSelect(npu) },
                        enabled = enabled,
                        shape = SegmentedButtonDefaults.itemShape(index, 2)
                    ) {
                        Text(
                            stringResource(if (npu) R.string.onnx_qnn_engine_npu else R.string.onnx_qnn_engine_onnx),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/** Notice shown before the first NPU download or run: OpenRAIL-M restrictions and the Qualcomm runtime line. */
@Composable
fun QnnLicenseDialog(onAccept: () -> Unit, onDismiss: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.onnx_qnn_license_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.onnx_qnn_license_body))
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(onClick = { runCatching { uriHandler.openUri(QNN_SD15_LICENSE_URL) } }) {
                    Text(stringResource(R.string.onnx_qnn_license_link), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    stringResource(R.string.onnx_qnn_license_runtime),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = { TextButton(onClick = onAccept) { Text(stringResource(R.string.onnx_qnn_license_accept)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

/** Generate-tab body while the Snapdragon NPU engine is selected (the parent column scrolls). */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun OnnxQnnGenerateContent(
    form: QnnFormState,
    selection: QnnSelection,
    generationState: OnnxImageGenerationState,
    formError: String?,
    onOpenModels: () -> Unit,
    cpuRetryAvailable: Boolean = false,
    onRetryOnCpu: () -> Unit = {}
) {
    val qnnBusy = generationState is OnnxImageGenerationState.Preparing ||
        generationState is OnnxImageGenerationState.Generating
    val qnnRewriteContext = onnxRewriteContext(
        selection.selected?.filename, false, form.cfgText.value,
        variant = if (selection.selected?.qnnFamily() == QnnFamily.SD21) "sd2" else "sd1"
    )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    stringResource(R.string.onnx_qnn_model_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(6.dp))
                val installedModel = selection.selected
                if (installedModel == null) {
                    Text(stringResource(R.string.onnx_qnn_model_missing), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.qnn_picker_none), style = MaterialTheme.typography.bodySmall)
                } else {
                    QnnModelChips(selection)
                    Text(
                        stringResource(R.string.onnx_qnn_model_ready, stringResource(installedModel.qnnModelNameRes())),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                FilledTonalButton(onClick = onOpenModels, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(if (installedModel == null) R.string.onnx_image_gen_open_models else R.string.qnn_picker_manage),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    stringResource(R.string.onnx_qnn_fixed_size_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    stringResource(R.string.onnx_qnn_no_img2img_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Card(shape = RoundedCornerShape(18.dp)) {
            Column(modifier = Modifier.padding(16.dp)) {
                OutlinedTextField(
                    value = form.prompt.value,
                    onValueChange = { form.prompt.value = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    label = { Text(stringResource(R.string.onnx_image_gen_prompt_label)) },
                    shape = RoundedCornerShape(14.dp)
                )
                PromptRewriteRow(
                    PromptRewriteTarget.POSITIVE, form.prompt.value, qnnRewriteContext,
                    { form.prompt.value = it }, enabled = !qnnBusy
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = form.negativePrompt.value,
                    onValueChange = { form.negativePrompt.value = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    label = { Text(stringResource(R.string.onnx_image_gen_negative_prompt_label)) },
                    shape = RoundedCornerShape(14.dp)
                )
                PromptRewriteRow(
                    PromptRewriteTarget.NEGATIVE, form.negativePrompt.value, qnnRewriteContext,
                    { form.negativePrompt.value = it }, positiveForReference = form.prompt.value, enabled = !qnnBusy
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = form.stepsText.value,
                        onValueChange = { form.stepsText.value = it.filter(Char::isDigit) },
                        modifier = Modifier.weight(1f),
                        label = { Text(stringResource(R.string.onnx_image_gen_steps_label), maxLines = 1) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp)
                    )
                    OutlinedTextField(
                        value = form.cfgText.value,
                        onValueChange = { v -> form.cfgText.value = v.filter { ch -> ch.isDigit() || ch == '.' } },
                        modifier = Modifier.weight(1f),
                        label = { Text(stringResource(R.string.onnx_image_gen_cfg_label), maxLines = 1) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp)
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = form.seedText.value,
                    onValueChange = { v -> form.seedText.value = v.filter { ch -> ch.isDigit() || ch == '-' } },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.onnx_image_gen_seed_label)) },
                    placeholder = { Text(stringResource(R.string.onnx_image_gen_seed_placeholder)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    stringResource(R.string.onnx_qnn_sampler_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    QnnSampler.entries.forEach { sampler ->
                        FilterChip(
                            selected = form.sampler == sampler,
                            onClick = { form.samplerName.value = sampler.name },
                            label = {
                                Text(
                                    stringResource(
                                        when (sampler) {
                                            QnnSampler.EULER -> R.string.onnx_qnn_sampler_euler
                                            QnnSampler.EULER_A -> R.string.onnx_qnn_sampler_euler_a
                                            QnnSampler.DPMPP_2M -> R.string.onnx_qnn_sampler_dpmpp_2m
                                        }
                                    ),
                                    maxLines = 1
                                )
                            }
                        )
                    }
                }
            }
        }

        when (val state = generationState) {
            is OnnxImageGenerationState.Complete -> Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.onnx_image_gen_complete), fontWeight = FontWeight.SemiBold)
                    Text(File(state.outputPath).name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            is OnnxImageGenerationState.Error -> Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(state.message, color = MaterialTheme.colorScheme.onErrorContainer)
                    if (cpuRetryAvailable && state.cpuRetryable) {
                        FilledTonalButton(onClick = onRetryOnCpu, enabled = !qnnBusy) {
                            Text(stringResource(R.string.onnx_qnn_retry_on_cpu), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            else -> Unit
        }
        formError?.let { message ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                shape = RoundedCornerShape(18.dp)
            ) {
                Text(message, modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
}

