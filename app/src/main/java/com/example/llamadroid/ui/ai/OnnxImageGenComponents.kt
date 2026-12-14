package com.example.llamadroid.ui.ai

import android.content.Intent
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import com.example.llamadroid.ui.walkthrough.WalkthroughAlertDialog as AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.llamadroid.ui.walkthrough.WalkthroughDialog as Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.example.llamadroid.R
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.data.db.ModelType
import com.example.llamadroid.data.db.ONNX_CAPABILITY_IMG2IMG
import com.example.llamadroid.data.db.onnxCapabilityTokens
import com.example.llamadroid.onnx.OnnxGeneratedImageMetadata
import com.example.llamadroid.onnx.OnnxBackendOverride
import com.example.llamadroid.onnx.OnnxExecutionMode
import com.example.llamadroid.onnx.OnnxGraphOptimizationLevel
import com.example.llamadroid.onnx.OnnxImageGenConfig
import com.example.llamadroid.onnx.OnnxImageGenMode
import com.example.llamadroid.onnx.OnnxNnapiDevices
import com.example.llamadroid.onnx.OnnxRamProfile
import com.example.llamadroid.onnx.OnnxRuntimeBackend
import com.example.llamadroid.onnx.qnn.QnnGenerationRequest
import com.example.llamadroid.onnx.qnn.toOnnxConfig
import com.example.llamadroid.onnx.qnn.QnnDeviceArch
import com.example.llamadroid.onnx.qnn.qnnModelNameRes
import com.example.llamadroid.onnx.OnnxRuntimeOptions
import com.example.llamadroid.onnx.ONNX_IMAGE_GEN_DEFAULT_STRENGTH
import com.example.llamadroid.onnx.ONNX_IMG2IMG_CANVAS_SIZE
import com.example.llamadroid.onnx.OnnxStorage
import com.example.llamadroid.onnx.computeOnnxImg2ImgEffectiveSteps
import com.example.llamadroid.onnx.detectOnnxRuntimeFeatureSupport
import com.example.llamadroid.onnx.estimateOnnxRamProfile
import com.example.llamadroid.onnx.isOnnxTxt2ImgBundle
import com.example.llamadroid.onnx.normalizeOnnxCanvasSize
import com.example.llamadroid.onnx.resolveOnnxCatalogEntry
import com.example.llamadroid.onnx.toDisplayLines
import com.example.llamadroid.service.AiServerArtifactTypes
import com.example.llamadroid.prompt.rewrite.PromptRewriteTarget
import com.example.llamadroid.service.OnnxImageGenerationService
import com.example.llamadroid.ui.ai.promptrewrite.PromptRewriteRow
import com.example.llamadroid.ui.ai.promptrewrite.onnxRewriteContext
import com.example.llamadroid.service.OnnxImageGenerationState
import com.example.llamadroid.service.OnnxImageGenerationStateStore
import com.example.llamadroid.ui.navigation.Screen
import com.example.llamadroid.ui.components.AppScrollableTabRow
import com.example.llamadroid.ui.walkthrough.LocalWalkthroughTargets
import com.example.llamadroid.ui.walkthrough.WalkthroughScrollOwner
import com.example.llamadroid.ui.walkthrough.walkthroughTarget
import com.example.llamadroid.ui.components.AppStateKind
import com.example.llamadroid.ui.components.AppStatePanel
import com.example.llamadroid.ui.components.AppTaskActionFooter
import com.example.llamadroid.util.FormatUtils
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale


@Composable
internal fun OnnxSectionCard(
    title: String,
    description: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
internal fun OnnxCollapsibleSectionCard(
    title: String,
    description: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null
                )
            }
            if (expanded) {
                Spacer(modifier = Modifier.height(14.dp))
                content()
            }
        }
    }
}

@Composable
internal fun OnnxNumericField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        shape = RoundedCornerShape(14.dp)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OnnxBackendOverrideSelector(
    title: String,
    selected: OnnxBackendOverride,
    onSelected: (OnnxBackendOverride) -> Unit
) {
    Column {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OnnxBackendOverride.entries.forEach { option ->
                OnnxQuickValueChip(
                    label = option.name,
                    selected = selected == option,
                    onClick = { onSelected(option) }
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            stringResource(R.string.onnx_image_gen_backend_override_selected, selected.name),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun OnnxSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled
        )
    }
}

@Composable
internal fun OnnxRamProfileCard(
    ramProfile: OnnxRamProfile?,
    normalizedCanvas: com.example.llamadroid.onnx.OnnxNormalizedCanvasSize?,
    backendHint: String
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                stringResource(R.string.onnx_image_gen_ram_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                stringResource(
                    R.string.onnx_image_gen_ram_profile_value,
                    when (ramProfile ?: OnnxRamProfile.LOW) {
                        OnnxRamProfile.LOW -> stringResource(R.string.onnx_image_gen_ram_profile_low)
                        OnnxRamProfile.MEDIUM -> stringResource(R.string.onnx_image_gen_ram_profile_medium)
                        OnnxRamProfile.HIGH -> stringResource(R.string.onnx_image_gen_ram_profile_high)
                        OnnxRamProfile.EXTREME -> stringResource(R.string.onnx_image_gen_ram_profile_extreme)
                    }
                ),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            normalizedCanvas?.let {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    stringResource(
                        R.string.onnx_image_gen_ram_canvas_value,
                        it.normalizedWidth,
                        it.normalizedHeight
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                backendHint,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OnnxHeroCard(
    modeLabel: String,
    modelName: String,
    backend: String,
    width: String,
    height: String,
    steps: String
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.primaryContainer)
                .padding(18.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(R.string.onnx_image_gen_hero_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    modelName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OnnxHeroPill(label = modeLabel)
                    OnnxHeroPill(label = backend)
                    OnnxHeroPill(label = "${width} x ${height}")
                    OnnxHeroPill(label = stringResource(R.string.onnx_image_gen_steps_value, steps))
                }
            }
        }
    }
}

@Composable
internal fun OnnxHeroPill(label: String) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
internal fun OnnxQuickValueChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surface,
            labelColor = MaterialTheme.colorScheme.onSurface,
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        border = BorderStroke(
            1.dp,
            if (selected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        leadingIcon = if (selected) {
            {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        } else {
            null
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OnnxProgressCard(
    status: String,
    progress: Float,
    elapsedMs: Long,
    etaMs: Long?
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                status,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OnnxHeroPill(
                    label = stringResource(
                        R.string.onnx_image_gen_elapsed_value,
                        formatOnnxDuration(elapsedMs)
                    )
                )
                etaMs?.let {
                    OnnxHeroPill(
                        label = stringResource(
                            R.string.onnx_image_gen_eta_value,
                            formatOnnxDuration(it)
                        )
                    )
                }
                OnnxHeroPill(
                    label = stringResource(
                        R.string.onnx_image_gen_progress_value,
                        (progress.coerceIn(0f, 1f) * 100f).toInt()
                    )
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
internal fun OnnxFullscreenImageDialog(
    imageFile: File,
    metadata: OnnxGeneratedImageMetadata?,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, imageFile.absolutePath) {
        value = withContext(Dispatchers.IO) {
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(imageFile.absolutePath, bounds)
                var sample = 1
                var longest = maxOf(bounds.outWidth, bounds.outHeight)
                while (longest > 2048) {
                    sample *= 2
                    longest /= 2
                }
                BitmapFactory.decodeFile(
                    imageFile.absolutePath,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                )?.asImageBitmap()
            } catch (_: Throwable) {
                null
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.94f)
                .padding(12.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            metadata?.modelName ?: imageFile.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            formatOnnxGalleryTimestamp(metadata?.createdAtEpochMs ?: imageFile.lastModified()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row {
                        IconButton(onClick = onShare) {
                            Icon(Icons.Default.Share, contentDescription = stringResource(R.string.action_share))
                        }
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete))
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Card(shape = RoundedCornerShape(18.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                        contentAlignment = Alignment.Center
                    ) {
                        bitmap?.let {
                            Image(
                                bitmap = it,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.onnx_image_gen_metadata_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        OnnxMetadataRow(
                            stringResource(R.string.onnx_image_gen_metadata_mode),
                            metadataLabelForMode(metadata?.mode, LocalContext.current)
                        )
                        OnnxMetadataRow(stringResource(R.string.onnx_image_gen_metadata_model), metadata?.modelName ?: imageFile.name)
                        OnnxMetadataRow(
                            stringResource(R.string.onnx_image_gen_metadata_prompt),
                            metadata?.prompt?.ifBlank { "-" } ?: "-"
                        )
                        OnnxMetadataRow(
                            stringResource(R.string.onnx_image_gen_metadata_negative_prompt),
                            metadata?.negativePrompt?.ifBlank { "-" } ?: "-"
                        )
                        OnnxMetadataRow(
                            stringResource(R.string.onnx_image_gen_metadata_requested_size),
                            metadata?.let { "${it.requestedWidth} x ${it.requestedHeight}" } ?: "-"
                        )
                        OnnxMetadataRow(
                            stringResource(R.string.onnx_image_gen_metadata_size),
                            metadata?.let { "${it.width} x ${it.height}" } ?: "-"
                        )
                        OnnxMetadataRow(
                            stringResource(R.string.onnx_image_gen_metadata_steps),
                            metadata?.steps?.toString() ?: "-"
                        )
                        metadata?.effectiveSteps?.let { effectiveSteps ->
                            OnnxMetadataRow(
                                stringResource(R.string.onnx_image_gen_metadata_effective_steps),
                                effectiveSteps.toString()
                            )
                        }
                        OnnxMetadataRow(
                            stringResource(R.string.onnx_image_gen_metadata_cfg),
                            metadata?.cfgScale?.toString() ?: "-"
                        )
                        OnnxMetadataRow(
                            stringResource(R.string.onnx_image_gen_metadata_seed),
                            metadata?.seed?.toString() ?: "-"
                        )
                        metadata?.initImagePath?.let { initImagePath ->
                            OnnxMetadataRow(
                                stringResource(R.string.onnx_image_gen_metadata_init_image),
                                File(initImagePath).name
                            )
                        }
                        if (metadata?.initImageOriginalWidth != null && metadata.initImageOriginalHeight != null) {
                            OnnxMetadataRow(
                                stringResource(R.string.onnx_image_gen_metadata_source_size),
                                "${metadata.initImageOriginalWidth} x ${metadata.initImageOriginalHeight}"
                            )
                        }
                        if (metadata?.initImageCanvasWidth != null && metadata.initImageCanvasHeight != null) {
                            OnnxMetadataRow(
                                stringResource(R.string.onnx_image_gen_metadata_padded_canvas),
                                "${metadata.initImageCanvasWidth} x ${metadata.initImageCanvasHeight}"
                            )
                        }
                        if (metadata?.initImageFittedWidth != null && metadata.initImageFittedHeight != null) {
                            OnnxMetadataRow(
                                stringResource(R.string.onnx_image_gen_metadata_fitted_source),
                                "${metadata.initImageFittedWidth} x ${metadata.initImageFittedHeight}"
                            )
                        }
                        if (metadata?.initImagePaddingLeft != null && metadata.initImagePaddingTop != null) {
                            OnnxMetadataRow(
                                stringResource(R.string.onnx_image_gen_metadata_padding),
                                "${metadata.initImagePaddingLeft}, ${metadata.initImagePaddingTop}"
                            )
                        }
                        metadata?.strength?.let { strengthValue ->
                            OnnxMetadataRow(
                                stringResource(R.string.onnx_image_gen_metadata_strength),
                                FormatUtils.Technical.formatDecimal(strengthValue.toDouble(), 2)
                            )
                        }
                        OnnxMetadataRow(
                            stringResource(R.string.onnx_image_gen_metadata_backend),
                            metadata?.backend ?: "-"
                        )
                        metadata?.resolvedBackendSummary?.let { summary ->
                            OnnxMetadataRow(
                                stringResource(R.string.onnx_image_gen_metadata_component_backends),
                                buildList {
                                    add("text_encoder=${summary.textEncoder.resolvedBackend}")
                                    add("unet=${summary.unet.resolvedBackend}")
                                    add("vae_decoder=${summary.vaeDecoder.resolvedBackend}")
                                    summary.vaeEncoder?.let { add("vae_encoder=${it.resolvedBackend}") }
                                }.joinToString("\n")
                            )
                        }
                        metadata?.runtimeOptions?.toDisplayLines()?.takeIf { it.isNotEmpty() }?.let { lines ->
                            OnnxMetadataRow(
                                stringResource(R.string.onnx_image_gen_metadata_runtime_options),
                                lines.joinToString("\n")
                            )
                        }
                        metadata?.totalTimeMs?.let { totalTimeMs ->
                            OnnxMetadataRow(
                                stringResource(R.string.onnx_image_gen_metadata_total_time),
                                formatOnnxDuration(totalTimeMs)
                            )
                        }
                        metadata?.warningMessage?.takeIf { it.isNotBlank() }?.let { warning ->
                            OnnxMetadataRow(
                                stringResource(R.string.onnx_image_gen_metadata_warning),
                                OnnxNnapiDevices.localizeWarning(LocalContext.current, warning)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun OnnxMetadataRow(label: String, value: String) {
    Column {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun buildOnnxImageGenerationHelpSections(): List<GenerationOptionHelpSection> {
    return listOf(
        GenerationOptionHelpSection(
            title = stringResource(R.string.onnx_image_gen_info_bundles_title),
            body = stringResource(R.string.onnx_image_gen_info_bundles_body),
            items = listOf(
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_info_bundle_layout_label),
                    description = stringResource(R.string.onnx_image_gen_info_bundle_layout_desc)
                ),
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_info_bundle_runtime_label),
                    description = stringResource(R.string.onnx_image_gen_info_bundle_runtime_desc)
                )
            )
        ),
        GenerationOptionHelpSection(
            title = stringResource(R.string.onnx_image_gen_info_prompts_title),
            body = stringResource(R.string.onnx_image_gen_info_prompts_body),
            items = listOf(
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_prompt_label),
                    description = stringResource(R.string.onnx_image_gen_info_prompt_item_desc)
                ),
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_negative_prompt_label),
                    description = stringResource(R.string.onnx_image_gen_info_negative_prompt_item_desc)
                )
            )
        ),
        GenerationOptionHelpSection(
            title = stringResource(R.string.onnx_image_gen_info_canvas_title),
            body = stringResource(R.string.onnx_image_gen_info_canvas_body),
            items = listOf(
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_width_label),
                    description = stringResource(R.string.onnx_image_gen_info_width_item_desc)
                ),
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_height_label),
                    description = stringResource(R.string.onnx_image_gen_info_height_item_desc)
                ),
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_info_normalized_size_label),
                    description = stringResource(R.string.onnx_image_gen_info_normalized_size_item_desc)
                )
            )
        ),
        GenerationOptionHelpSection(
            title = stringResource(R.string.onnx_image_gen_info_sampling_title),
            body = stringResource(R.string.onnx_image_gen_info_sampling_body),
            items = listOf(
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_steps_label),
                    description = stringResource(R.string.onnx_image_gen_info_steps_item_desc)
                ),
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_effective_steps_label),
                    description = stringResource(R.string.onnx_image_gen_info_effective_steps_item_desc)
                ),
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_cfg_label),
                    description = stringResource(R.string.onnx_image_gen_info_cfg_item_desc)
                ),
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_seed_label),
                    description = stringResource(R.string.onnx_image_gen_info_seed_item_desc)
                )
            )
        ),
        GenerationOptionHelpSection(
            title = stringResource(R.string.onnx_image_gen_info_img2img_title),
            body = stringResource(R.string.onnx_image_gen_info_img2img_body),
            items = listOf(
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_init_image_label),
                    description = stringResource(R.string.onnx_image_gen_info_img2img_source_item_desc)
                ),
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_img2img_fixed_canvas_title),
                    description = stringResource(R.string.onnx_image_gen_info_img2img_canvas_item_desc)
                ),
                GenerationOptionHelpItem(
                    label = stringResource(R.string.imagegen_strength),
                    description = stringResource(R.string.onnx_image_gen_info_img2img_strength_item_desc)
                ),
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_strength_guidance_title),
                    description = stringResource(R.string.onnx_image_gen_info_img2img_editing_item_desc)
                )
            )
        ),
        GenerationOptionHelpSection(
            title = stringResource(R.string.onnx_image_gen_info_backend_title),
            body = stringResource(R.string.onnx_image_gen_info_backend_body),
            items = listOf(
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_backend_label),
                    description = stringResource(R.string.onnx_image_gen_info_backend_profile_item_desc)
                ),
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_runtime_threads_label),
                    description = stringResource(R.string.onnx_image_gen_info_runtime_threads_item_desc)
                )
            )
        ),
        GenerationOptionHelpSection(
            title = stringResource(R.string.onnx_image_gen_info_runtime_title),
            body = stringResource(R.string.onnx_image_gen_info_runtime_body),
            items = listOf(
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_graph_opt_title),
                    description = stringResource(R.string.onnx_image_gen_info_graph_opt_item_desc)
                ),
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_intra_threads_label),
                    description = stringResource(R.string.onnx_image_gen_info_intra_threads_item_desc)
                ),
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_inter_threads_label),
                    description = stringResource(R.string.onnx_image_gen_info_inter_threads_item_desc)
                ),
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_execution_mode_title),
                    description = stringResource(R.string.onnx_image_gen_info_execution_mode_item_desc)
                )
            )
        ),
        GenerationOptionHelpSection(
            title = stringResource(R.string.onnx_image_gen_info_expert_title),
            body = stringResource(R.string.onnx_image_gen_info_expert_body),
            items = listOf(
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_component_backend_unet),
                    description = stringResource(R.string.onnx_image_gen_info_unet_override_item_desc)
                ),
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_component_backend_vae_decoder),
                    description = stringResource(R.string.onnx_image_gen_info_vae_decoder_override_item_desc)
                ),
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_component_backend_vae_encoder),
                    description = stringResource(R.string.onnx_image_gen_info_vae_encoder_override_item_desc)
                ),
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_memory_pattern_label),
                    description = stringResource(R.string.onnx_image_gen_info_memory_pattern_item_desc)
                ),
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_cpu_arena_label),
                    description = stringResource(R.string.onnx_image_gen_info_cpu_arena_item_desc)
                )
            )
        ),
        GenerationOptionHelpSection(
            title = stringResource(R.string.onnx_image_gen_info_nnapi_title),
            body = stringResource(R.string.onnx_image_gen_info_nnapi_body),
            items = listOf(
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_nnapi_cpu_disabled_label),
                    description = stringResource(R.string.onnx_image_gen_info_nnapi_cpu_disabled_item_desc)
                ),
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_nnapi_fp16_label),
                    description = stringResource(R.string.onnx_image_gen_info_nnapi_fp16_item_desc)
                )
            )
        ),
        GenerationOptionHelpSection(
            title = stringResource(R.string.onnx_image_gen_info_ram_title),
            body = stringResource(R.string.onnx_image_gen_info_ram_body),
            items = listOf(
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_info_recommended_defaults_label),
                    description = stringResource(R.string.onnx_image_gen_info_recommended_defaults_desc)
                ),
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_info_stay_close_label),
                    description = stringResource(R.string.onnx_image_gen_info_stay_close_desc)
                )
            )
        ),
        GenerationOptionHelpSection(
            title = stringResource(R.string.onnx_image_gen_info_storage_title),
            body = stringResource(R.string.onnx_image_gen_info_storage_body),
            items = listOf(
                GenerationOptionHelpItem(
                    label = stringResource(R.string.onnx_image_gen_info_storage_outputs_label),
                    description = stringResource(R.string.onnx_image_gen_info_storage_outputs_desc)
                )
            )
        )
    )
}

internal fun formatOnnxGalleryTimestamp(epochMs: Long): String {
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(epochMs))
}

internal fun formatOnnxDuration(durationMs: Long): String {
    return FormatUtils.Display.formatDuration(durationMs / 1000.0)
}

internal fun metadataLabelForMode(modeValue: String?, context: android.content.Context): String {
    return when (OnnxImageGenMode.fromMetadataValue(modeValue) ?: OnnxImageGenMode.TXT2IMG) {
        OnnxImageGenMode.TXT2IMG -> context.getString(R.string.imagegen_mode_txt2img)
        OnnxImageGenMode.IMG2IMG -> context.getString(R.string.imagegen_mode_img2img)
    }
}

internal fun onnxProviderLabel(
    provider: com.example.llamadroid.onnx.OnnxCatalogProvider,
    context: android.content.Context
): String {
    return when (provider) {
        com.example.llamadroid.onnx.OnnxCatalogProvider.SDAI ->
            context.getString(R.string.onnx_models_provider_sdai)
        com.example.llamadroid.onnx.OnnxCatalogProvider.MANUXD32 ->
            context.getString(R.string.onnx_models_provider_manuxd32)
        com.example.llamadroid.onnx.OnnxCatalogProvider.SUPERTONIC ->
            context.getString(R.string.onnx_models_provider_supertonic)
        com.example.llamadroid.onnx.OnnxCatalogProvider.BACKGROUND_REMOVAL ->
            context.getString(R.string.onnx_models_provider_bgr)
    }
}

internal suspend fun copyOnnxInitImageToCache(
    context: android.content.Context,
    uri: android.net.Uri
): File = withContext(Dispatchers.IO) {
    val inputDir = File(context.cacheDir, "onnx_input_images").apply { mkdirs() }
    val extension = DocumentFile.fromSingleUri(context, uri)
        ?.name
        ?.substringAfterLast('.', "")
        ?.let { candidate -> candidate.takeIf(String::isNotBlank) }
        ?: "png"
    val target = File(inputDir, "init_${System.currentTimeMillis()}.$extension")
    context.contentResolver.openInputStream(uri)?.use { input ->
        FileOutputStream(target).use { output ->
            input.copyTo(output)
        }
    } ?: error("Unable to open the selected image")
    target
}

internal fun deleteManagedOnnxInitImage(path: String?) {
    val file = path?.let(::File) ?: return
    if (file.exists() && file.parentFile?.name == "onnx_input_images") {
        file.delete()
    }
}
