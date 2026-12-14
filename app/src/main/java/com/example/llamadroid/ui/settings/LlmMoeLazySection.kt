package com.example.llamadroid.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.example.llamadroid.R
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.data.db.ModelType
import com.example.llamadroid.data.model.GgufSplitFiles
import com.example.llamadroid.data.LlamaEngramCarryOver
import com.example.llamadroid.service.LlamaEngramCandidates
import com.example.llamadroid.service.LlamaEngramPreflight
import com.example.llamadroid.service.LlamaMoeAdvisor
import com.example.llamadroid.service.LlamaMoeOptions
import com.example.llamadroid.service.ram.LlamaRamGate
import com.example.llamadroid.service.ram.GgufModelShapeReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * "Mixture-of-experts & large tables" launch options (R38b): expert placement, the expert cache,
 * the cache-miss CPU share and the lazy Engram / PLE table mode. Writes through
 * [SettingsRepository.llamaMoe], so the global settings, per-server drafts and saved commands share it.
 */
@Composable
internal fun LlmMoeLazySection(
    settingsRepo: SettingsRepository,
    acceleratorEngine: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val options by settingsRepo.llamaMoe.options.collectAsState()
    val loadMode by settingsRepo.llamaLoadMode.collectAsState()
    var placementMenu by remember { mutableStateOf(false) }
    var lazyMenu by remember { mutableStateOf(false) }
    var adviceMenu by remember { mutableStateOf(false) }
    var repackMenu by remember { mutableStateOf(false) }
    var directIoMenu by remember { mutableStateOf(false) }
    val lazyBlocked = LlamaMoeOptions.lazyBlockedByLoadMode(options, loadMode)
    val modelPath by settingsRepo.selectedModelPath.collectAsState()
    val hasLazyTable by produceState<Boolean?>(null, modelPath) {
        value = modelPath?.let { path ->
            withContext(Dispatchers.IO) { GgufModelShapeReader.hasLazyTable(File(path)) }
        }
    }
    val tableOnlyMissing by produceState(false, modelPath) {
        value = modelPath?.let { path ->
            withContext(Dispatchers.IO) { GgufSplitFiles.isTableOnlyShardMissing(path) }
        } ?: false
    }
    val moeAdvice by produceState<com.example.llamadroid.service.LlamaMoeAdvice?>(null, modelPath) {
        value = modelPath?.let { path ->
            withContext(Dispatchers.IO) {
                LlamaMoeAdvisor.load(path, LlamaRamGate(context.applicationContext).snapshot().availBytes)
            }
        }
    }
    val db = remember { AppDatabase.getDatabase(context.applicationContext) }
    val engramModels by db.modelDao().getModelsByType(ModelType.LLM_ENGRAM).collectAsState(initial = emptyList())
    val shardTables by produceState(emptyList<LlamaEngramCandidates.Candidate>(), modelPath) {
        value = modelPath?.let { path ->
            withContext(Dispatchers.IO) {
                val installed = db.modelDao().getModelsByTypesSync(listOf(ModelType.LLM)).map { it.path }
                LlamaEngramCandidates.find(path, installed)
            }
        }.orEmpty()
    }
    var engramMenu by remember { mutableStateOf(false) }
    val engramTables by settingsRepo.llamaMoe.engramTables.collectAsState()
    val engramPath = remember(modelPath, engramTables) { settingsRepo.llamaMoe.engramTableFor(modelPath) }
    // R45 L3: carry the previously shown table over to a new model that lacks its own shard.
    var lastModel by remember { mutableStateOf<String?>(null) }
    var lastTable by remember { mutableStateOf<String?>(null) }
    var engramCarried by remember { mutableStateOf(false) }
    LaunchedEffect(modelPath) {
        val previousModel = lastModel
        val previousTable = lastTable
        engramCarried = false
        val current = modelPath
        if (current != null && previousModel != null && previousModel != current && previousTable != null) {
            engramCarried = withContext(Dispatchers.IO) {
                LlamaEngramCarryOver.carryOver(settingsRepo.llamaMoe, current, previousTable)
            }
        }
        lastModel = current
    }
    LaunchedEffect(modelPath, engramPath) { lastTable = engramPath }
    val engramVerdict by produceState(LlamaEngramPreflight.Verdict.OK, modelPath, engramPath) {
        value = modelPath?.let { path ->
            withContext(Dispatchers.IO) {
                LlamaEngramPreflight.verdict(path, options.copy(engramTablePath = engramPath))
            }
        } ?: LlamaEngramPreflight.Verdict.OK
    }
    val flags = LlamaMoeOptions.buildArgs(options.copy(engramTablePath = engramPath), loadMode, emptyList(), acceleratorEngine = acceleratorEngine).joinToString(" ")

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.3f)
        )
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            moeAdvice?.let { advice ->
                MoeAdvisorCard(advice) {
                    settingsRepo.llamaMoe.update {
                        it.copy(moeCpuMode = LlamaMoeOptions.MOE_ALL, repackMode = LlamaMoeOptions.REPACK_OFF)
                    }
                }
            }
            Text(stringResource(R.string.llm_moe_title), fontWeight = FontWeight.Bold)
            Text(
                stringResource(R.string.llm_moe_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LlmModeDropdown(
                label = stringResource(R.string.llm_moe_placement),
                selected = options.moeCpuMode,
                options = listOf(
                    LlamaMoeOptions.MOE_OFF to stringResource(R.string.llm_moe_placement_off),
                    LlamaMoeOptions.MOE_ALL to stringResource(R.string.llm_moe_placement_all),
                    LlamaMoeOptions.MOE_LAYERS to stringResource(R.string.llm_moe_placement_layers)
                ),
                expanded = placementMenu,
                onExpandedChange = { placementMenu = it },
                onSelected = { mode -> settingsRepo.llamaMoe.update { it.copy(moeCpuMode = mode) } }
            )
            if (options.moeCpuMode == LlamaMoeOptions.MOE_LAYERS) {
                DraftIntTextField(
                    value = options.moeCpuLayers,
                    onValueChange = { n -> settingsRepo.llamaMoe.update { it.copy(moeCpuLayers = n) } },
                    valueRange = 0..LlamaMoeOptions.MAX_CPU_LAYERS,
                    label = { Text(stringResource(R.string.llm_moe_layers), maxLines = 1) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            DraftIntTextField(
                value = options.moeCacheMib,
                onValueChange = { n -> settingsRepo.llamaMoe.update { it.copy(moeCacheMib = n) } },
                valueRange = 0..LlamaMoeOptions.MAX_CACHE_MIB,
                enabled = acceleratorEngine,
                label = { Text(stringResource(R.string.llm_moe_cache_mib), maxLines = 1) },
                modifier = Modifier.fillMaxWidth()
            )
            MoeShareField(
                value = options.moeCacheCpuShare,
                enabled = acceleratorEngine,
                onValueChange = { v -> settingsRepo.llamaMoe.update { it.copy(moeCacheCpuShare = v) } }
            )
            if (!acceleratorEngine) {
                Text(
                    stringResource(R.string.llm_moe_cache_cpu_off),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Text(
                stringResource(R.string.llm_moe_cache_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LlmModeDropdown(
                label = stringResource(R.string.llm_lazy_label),
                selected = options.lazyMode,
                options = listOf(
                    LlamaMoeOptions.LAZY_DEFAULT to stringResource(R.string.llm_lazy_default),
                    LlamaMoeOptions.LAZY_ON to stringResource(R.string.llm_lazy_on),
                    LlamaMoeOptions.LAZY_OFF to stringResource(R.string.llm_lazy_off),
                    LlamaMoeOptions.LAZY_AUTO to stringResource(R.string.llm_lazy_auto)
                ),
                expanded = lazyMenu,
                onExpandedChange = { lazyMenu = it },
                onSelected = { mode -> settingsRepo.llamaMoe.update { it.copy(lazyMode = mode) } }
            )
            Text(
                stringResource(R.string.llm_lazy_help),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val lazyActive = options.lazyMode == LlamaMoeOptions.LAZY_ON ||
                options.lazyMode == LlamaMoeOptions.LAZY_AUTO
            when {
                hasLazyTable == false && lazyActive -> Text(
                    stringResource(R.string.llm_lazy_no_table),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                hasLazyTable == true -> Text(
                    stringResource(R.string.llm_lazy_has_table),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (hasLazyTable == true || tableOnlyMissing || engramPath != null) {
                LlmModeDropdown(
                    label = stringResource(R.string.llm_engram_label),
                    selected = engramPath.orEmpty(),
                    options = listOf("" to stringResource(R.string.llm_engram_own_table)) +
                        engramModels.map { it.path to it.filename } +
                        shardTables.filter { c -> engramModels.none { it.path == c.path } }.map { c ->
                            c.path to stringResource(
                                R.string.llm_engram_from_other_model,
                                c.ownerName,
                                File(c.path).name
                            )
                        },
                    expanded = engramMenu,
                    onExpandedChange = { engramMenu = it },
                    onSelected = { path ->
                        modelPath?.let { settingsRepo.llamaMoe.setEngramTable(it, path.ifBlank { null }) }
                    }
                )
                Text(
                    stringResource(R.string.llm_engram_help),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (engramCarried && engramPath != null) {
                    Text(
                        stringResource(R.string.llm_r45_engram_carried),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                val verdictText = when (engramVerdict) {
                    LlamaEngramPreflight.Verdict.OK -> null
                    LlamaEngramPreflight.Verdict.TABLE_REQUIRED -> R.string.llm_engram_required_hint
                    LlamaEngramPreflight.Verdict.FILE_MISSING -> R.string.llm_engram_missing_hint
                    LlamaEngramPreflight.Verdict.MODEL_HAS_NO_TABLE -> R.string.llm_engram_no_table_hint
                    LlamaEngramPreflight.Verdict.MISMATCH -> R.string.llm_engram_mismatch_hint
                }
                if (verdictText != null) {
                    Text(
                        stringResource(verdictText),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            LlmModeDropdown(
                label = stringResource(R.string.llm_r41_access_label),
                selected = options.mmapAdvice,
                options = listOf(
                    LlamaMoeOptions.ADVICE_NORMAL to stringResource(R.string.llm_r42_access_normal),
                    LlamaMoeOptions.ADVICE_RANDOM to stringResource(R.string.llm_r42_access_random),
                    LlamaMoeOptions.ADVICE_UPSTREAM to stringResource(R.string.llm_r42_access_upstream)
                ),
                expanded = adviceMenu,
                onExpandedChange = { adviceMenu = it },
                onSelected = { v -> settingsRepo.llamaMoe.update { it.copy(mmapAdvice = v) } }
            )
            Text(
                stringResource(R.string.llm_r42_access_help),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LlmModeDropdown(
                label = stringResource(R.string.llm_r41_repack_label),
                selected = options.repackMode,
                options = listOf(
                    LlamaMoeOptions.REPACK_AUTO to stringResource(R.string.llm_r41_auto),
                    LlamaMoeOptions.REPACK_ON to stringResource(R.string.llm_r41_on),
                    LlamaMoeOptions.REPACK_OFF to stringResource(R.string.llm_r41_off)
                ),
                expanded = repackMenu,
                onExpandedChange = { repackMenu = it },
                onSelected = { v -> settingsRepo.llamaMoe.update { it.copy(repackMode = v) } }
            )
            Text(
                stringResource(R.string.llm_r41_repack_help),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LlmModeDropdown(
                label = stringResource(R.string.llm_r41_direct_io_label),
                selected = options.cacheDirectIo,
                options = listOf(
                    LlamaMoeOptions.DIRECT_IO_AUTO to stringResource(R.string.llm_r41_auto),
                    LlamaMoeOptions.DIRECT_IO_ON to stringResource(R.string.llm_r41_on),
                    LlamaMoeOptions.DIRECT_IO_OFF to stringResource(R.string.llm_r41_off)
                ),
                expanded = directIoMenu,
                onExpandedChange = { directIoMenu = it },
                onSelected = { v -> settingsRepo.llamaMoe.update { it.copy(cacheDirectIo = v) } }
            )
            Text(
                stringResource(R.string.llm_r41_direct_io_help),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(stringResource(R.string.llm_r41_diag_title), fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.llm_r41_diag_npu),
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Switch(
                    checked = options.npuOpProfile,
                    onCheckedChange = { v -> settingsRepo.llamaMoe.update { it.copy(npuOpProfile = v) } }
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.llm_r41_diag_sched),
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Switch(
                    checked = options.schedulerDebug,
                    onCheckedChange = { v -> settingsRepo.llamaMoe.update { it.copy(schedulerDebug = v) } }
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.llm_r43_diag_npu_verbose),
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Switch(
                    checked = options.npuVerboseLog,
                    onCheckedChange = { v -> settingsRepo.llamaMoe.update { it.copy(npuVerboseLog = v) } }
                )
            }
            Text(
                stringResource(R.string.llm_r43_diag_npu_verbose_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                stringResource(R.string.llm_r41_diag_help),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (lazyBlocked) {
                Text(
                    stringResource(R.string.llm_lazy_needs_mmap),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Text(
                if (flags.isBlank()) stringResource(R.string.llm_moe_flags_none)
                else stringResource(R.string.llm_moe_flags_summary, flags),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Large-MoE advisor (R41 W6): facts and recommendations; "Apply" sets only cpu-moe and repack Off. */
@Composable
private fun MoeAdvisorCard(advice: com.example.llamadroid.service.LlamaMoeAdvice, onApply: () -> Unit) {
    fun gb(bytes: Long) = String.format(Locale.getDefault(), "%.1f", LlamaMoeAdvisor.gb(bytes))
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.llm_advisor_title),
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(stringResource(R.string.llm_advisor_verdict), style = MaterialTheme.typography.bodySmall)
            Text(
                stringResource(R.string.llm_advisor_numbers, gb(advice.expertBytes), gb(advice.freeBytes)),
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                stringResource(R.string.llm_advisor_per_token, gb(advice.bytesPerToken)),
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                stringResource(R.string.llm_advisor_recommend),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(onClick = onApply, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.llm_advisor_apply), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Optional 0..1 decimal; blank means "llama.cpp default" (no flag). */
@Composable
private fun MoeShareField(
    value: Float?,
    enabled: Boolean,
    onValueChange: (Float?) -> Unit
) {
    var draft by remember(value) { mutableStateOf(value?.toString().orEmpty()) }
    OutlinedTextField(
        value = draft,
        onValueChange = { raw ->
            var seenDot = false
            draft = raw.filter { ch ->
                if (ch == '.' && !seenDot) { seenDot = true; true } else ch.isDigit()
            }
            if (draft.isBlank()) {
                onValueChange(null)
            } else {
                draft.toFloatOrNull()?.takeIf { it in 0f..1f }?.let(onValueChange)
            }
        },
        label = { Text(stringResource(R.string.llm_moe_cache_share), maxLines = 1) },
        placeholder = { Text(stringResource(R.string.llm_moe_cache_share_default)) },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth()
    )
}
