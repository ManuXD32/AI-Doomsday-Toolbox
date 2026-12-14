package com.example.llamadroid.ui.settings

import com.example.llamadroid.ui.walkthrough.WalkthroughAlertDialog as AlertDialog

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.example.llamadroid.R
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.data.binary.BinaryRepository
import com.example.llamadroid.data.binary.EffectiveLlamaBinary
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.data.db.ModelType
import com.example.llamadroid.service.LlamaReasoning
import com.example.llamadroid.service.LlamaSpeculativeMode
import com.example.llamadroid.service.LlamaLoadMode
import com.example.llamadroid.service.LlamaLoraSpec
import com.example.llamadroid.service.LlamaVideoProfileLimits
import com.example.llamadroid.service.effectiveSpeculativeDraftPath
import com.example.llamadroid.service.speculativeDraftModelsFor
import com.example.llamadroid.ui.components.AppChromeDefaults



/** Where the shared LLM settings content is hosted. */
enum class LlmSettingsMode {
    /** Legacy app-wide mode (the global LLM Settings screen was removed in 1.00035); no screen hosts it now. */
    GLOBAL,

    /**
     * A per-server launch-profile draft. Hides app-wide controls that are not part of a server's
     * launch profile (saved commands, chat KV storage, remote access, port, agent diagnostics,
     * speculative run history).
     */
    SERVER_PROFILE
}

/**
 * The full set of LLM launch settings, reading and writing [settingsRepo]. In [LlmSettingsMode.SERVER_PROFILE]
 * the repository is an isolated draft. [header] adds items above the first card in the same lazy list
 * so the whole screen scrolls as one ([chatDefaultsExtra] and [advancedHeader] add items to the chat-defaults and
 * advanced groups); [onModelSelected] is called after the user picks a model.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LlmSettingsContent(
    settingsRepo: SettingsRepository,
    mode: LlmSettingsMode,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(
        start = AppChromeDefaults.ScreenPadding,
        top = 12.dp,
        end = AppChromeDefaults.ScreenPadding,
        bottom = AppChromeDefaults.ScreenPadding
    ),
    header: (LazyListScope.() -> Unit)? = null,
    chatDefaultsExtra: (LazyListScope.() -> Unit)? = null,
    advancedHeader: (LazyListScope.() -> Unit)? = null,
    onModelSelected: ((com.example.llamadroid.data.db.ModelEntity) -> Unit)? = null
) {
    val context = LocalContext.current
    val isGlobal = mode == LlmSettingsMode.GLOBAL
    val binaryRepo = remember { BinaryRepository(context) }
    val db = remember { AppDatabase.getDatabase(context) }
    
    val selectedModelPath by settingsRepo.selectedModelPath.collectAsState()
    val selectedLlmLoras by settingsRepo.selectedLlmLoras.collectAsState()
    val selectedLlmLoraPath by settingsRepo.selectedLlmLoraPath.collectAsState()
    val enableVision by settingsRepo.enableVision.collectAsState()
    val videoEnabled by settingsRepo.llamaVideoEnabled.collectAsState()
    val videoFps by settingsRepo.llamaVideoFps.collectAsState()
    val videoTimestampIntervalMs by settingsRepo.llamaVideoTimestampIntervalMs.collectAsState()
    val llmNativeBinarySelection by settingsRepo.llmNativeBinarySelection.collectAsState()
    val effectiveLlmBinary = remember(llmNativeBinarySelection) {
        runCatching {
            binaryRepo.resolveCurrentLlamaBinary(llmNativeBinarySelection).effective
        }.getOrNull()
    }
    val isUsingOpenClBinary = effectiveLlmBinary == EffectiveLlamaBinary.OPENCL
    
    val speculativeEnabled by settingsRepo.speculativeEnabled.collectAsState()
    val speculativeMode by settingsRepo.speculativeMode.collectAsState()
    val draftModelPath by settingsRepo.draftModelPath.collectAsState()
    val draftMaxTokens by settingsRepo.draftMaxTokens.collectAsState()
    val draftMinTokens by settingsRepo.draftMinTokens.collectAsState()
    val draftPMin by settingsRepo.draftPMin.collectAsState()
    val draftThreads by settingsRepo.draftThreads.collectAsState()
    val draftThreadsBatch by settingsRepo.draftThreadsBatch.collectAsState()
    val mtpDraftMaxTokens by settingsRepo.mtpDraftMaxTokens.collectAsState()
    val mtpDraftMinTokens by settingsRepo.mtpDraftMinTokens.collectAsState()
    val mtpDraftPMin by settingsRepo.mtpDraftPMin.collectAsState()
    val mtpUseDraftModel by settingsRepo.mtpUseDraftModel.collectAsState()
    val ngramModNMatch by settingsRepo.ngramModNMatch.collectAsState()
    val ngramModNMin by settingsRepo.ngramModNMin.collectAsState()
    val ngramModNMax by settingsRepo.ngramModNMax.collectAsState()
    val ngramSimpleSizeN by settingsRepo.ngramSimpleSizeN.collectAsState()
    val ngramSimpleSizeM by settingsRepo.ngramSimpleSizeM.collectAsState()
    val ngramSimpleMinHits by settingsRepo.ngramSimpleMinHits.collectAsState()
    val ngramMapKSizeN by settingsRepo.ngramMapKSizeN.collectAsState()
    val ngramMapKSizeM by settingsRepo.ngramMapKSizeM.collectAsState()
    val ngramMapKMinHits by settingsRepo.ngramMapKMinHits.collectAsState()
    val ngramMapK4VSizeN by settingsRepo.ngramMapK4VSizeN.collectAsState()
    val ngramMapK4VSizeM by settingsRepo.ngramMapK4VSizeM.collectAsState()
    val ngramMapK4VMinHits by settingsRepo.ngramMapK4VMinHits.collectAsState()
    
    // Custom Commands Additions
    val llamaDraftDeviceMode by settingsRepo.llamaDraftDeviceMode.collectAsState()
    
    var speculativeModeMenuExpanded by remember { mutableStateOf(false) }
    
    // val scope = rememberCoroutineScope() // Duplicate declaration, removed

    val llmModels by db.modelDao()
        .getModelsByTypes(listOf(ModelType.LLM, ModelType.VISION))
        .collectAsState(initial = emptyList())
    val mtpModels by db.modelDao().getModelsByType(ModelType.LLM_DRAFT).collectAsState(initial = emptyList())
    val loraAdapters by db.modelDao().getModelsByType(ModelType.LORA).collectAsState(initial = emptyList())
    val visionProjectorModels by db.modelDao().getModelsByType(ModelType.VISION_PROJECTOR).collectAsState(initial = emptyList())

    val draftSelectorModels = remember(llmModels, mtpModels, speculativeMode) {
        speculativeDraftModelsFor(llmModels + mtpModels, speculativeMode)
    }
    val draftSelectorTitleRes = if (speculativeMode == LlamaSpeculativeMode.DRAFT_MTP) {
        R.string.models_type_mtp
    } else {
        R.string.dist_speculative_draft_model
    }
    val effectiveDraftModelPath = remember(draftModelPath, draftSelectorModels) {
        effectiveSpeculativeDraftPath(draftModelPath, draftSelectorModels)
    }

    // Keep a non-empty persisted path from surviving a mode-family/model-list
    // change, but do not clear it while the database-backed candidate list is
    // still empty during initial loading. The effective value is used below in
    // the meantime, so launch validation cannot accept an incompatible path.
    LaunchedEffect(draftModelPath, draftSelectorModels) {
        // A saved server profile keeps its draft path as stored; the editor validates it on save.
        if (isGlobal && draftSelectorModels.isNotEmpty() && draftModelPath != effectiveDraftModelPath) {
            settingsRepo.setDraftModelPath(effectiveDraftModelPath)
        }
    }

    val selectedModel = llmModels.find { it.path == selectedModelPath }
    // Legacy VISION rows are image-capable LLMs even when their old isVision flag is unset.
    val hasVisionCapability = selectedModel?.let { it.isVision || it.type == ModelType.VISION } == true &&
        visionProjectorModels.isNotEmpty()
    
    val selectedMmprojPath by settingsRepo.selectedMmprojPath.collectAsState()

    // Only disable vision when models are loaded AND no vision capability
    // This prevents race condition where llmModels is initially empty
    LaunchedEffect(hasVisionCapability, llmModels) {
        // A saved server profile keeps its vision/mmproj choice; only the global screen auto-corrects it.
        if (isGlobal && llmModels.isNotEmpty() && !hasVisionCapability && enableVision) {
            settingsRepo.setEnableVision(false)
        }
    }
    
    var showLlmSelector by remember { mutableStateOf(false) }
    var showLoraSelector by remember { mutableStateOf(false) }
    var loraDialogDraft by remember { mutableStateOf<List<LlamaLoraSpec>>(emptyList()) }
    var showDraftSelector by remember { mutableStateOf(false) }

    // The legacy single-path preference remains a fallback while an older
    // install or a saved command is being upgraded to the ordered list.
    val selectedLoraStack = remember(selectedLlmLoras, selectedLlmLoraPath) {
        selectedLlmLoras.ifEmpty {
            selectedLlmLoraPath
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.let { listOf(LlamaLoraSpec(path = it, strength = 1f)) }
                .orEmpty()
        }
    }
    fun persistLoraStack(value: List<LlamaLoraSpec>) {
        settingsRepo.setSelectedLlmLoras(value)
    }
    
    run {
        LazyColumn(
            modifier = modifier,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            header?.invoke(this)
            llmSectionHeader("model", R.string.llm_r42_sec_model_title, R.string.llm_r42_sec_model_desc)
            // Active Model
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "⭐ " + stringResource(R.string.llm_active_model),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { showLlmSelector = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                selectedModelPath?.substringAfterLast("/") ?: stringResource(R.string.llm_no_model),
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            stringResource(R.string.llm_lora_stack_title),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            stringResource(R.string.llm_lora_stack_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        if (selectedLoraStack.isEmpty()) {
                            Text(
                                stringResource(R.string.llm_lora_stack_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                selectedLoraStack.forEachIndexed { index, spec ->
                                    LlamaLoraStackRow(
                                        index = index,
                                        spec = spec,
                                        onStrengthChange = { strength ->
                                            val updated = selectedLoraStack.toMutableList()
                                            updated[index] = spec.copy(strength = safeLoraStrength(strength))
                                            persistLoraStack(updated)
                                        },
                                        onMoveUp = if (index > 0) {
                                            {
                                                val updated = selectedLoraStack.toMutableList()
                                                updated.add(index - 1, updated.removeAt(index))
                                                persistLoraStack(updated)
                                            }
                                        } else null,
                                        onMoveDown = if (index < selectedLoraStack.lastIndex) {
                                            {
                                                val updated = selectedLoraStack.toMutableList()
                                                updated.add(index + 1, updated.removeAt(index))
                                                persistLoraStack(updated)
                                            }
                                        } else null,
                                        onRemove = {
                                            persistLoraStack(selectedLoraStack.toMutableList().also { it.removeAt(index) })
                                        }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                stringResource(R.string.llm_lora_stack_ram_warning),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    loraDialogDraft = selectedLoraStack
                                    showLoraSelector = true
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    stringResource(R.string.llm_lora_stack_add),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (selectedLoraStack.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = { persistLoraStack(emptyList()) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        stringResource(R.string.llm_lora_stack_clear),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
            
            llmMemoryItems(settingsRepo, effectiveLlmBinary)
            llmPerformanceItems(settingsRepo)
            llmPromptCacheItems(settingsRepo, isUsingOpenClBinary)
            llmChatDefaultsItems(settingsRepo, chatDefaultsExtra)

            llmSectionHeader("speculative", R.string.llm_r42_sec_speculative_title, R.string.llm_r42_sec_speculative_desc)
            // Speculative Decoding
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.3f)
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.dist_speculative_title), fontWeight = FontWeight.Bold)
                                Text(
                                    stringResource(R.string.dist_speculative_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = speculativeEnabled,
                                onCheckedChange = { settingsRepo.setSpeculativeEnabled(it) }
                            )
                        }

                        if (speculativeEnabled) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                            val selectedSpeculativeModeLabel = when (speculativeMode) {
                                LlamaSpeculativeMode.DRAFT_MTP -> stringResource(R.string.dist_speculative_mode_mtp)
                                LlamaSpeculativeMode.DRAFT_DFLASH -> stringResource(R.string.dist_speculative_mode_dflash)
                                LlamaSpeculativeMode.DRAFT_DFLASH2 -> stringResource(R.string.llm_speculative_mode_dflash2)
                                LlamaSpeculativeMode.DRAFT_DSPARK -> stringResource(R.string.dist_speculative_mode_dspark)
                                LlamaSpeculativeMode.DRAFT_SIMPLE -> stringResource(R.string.dist_speculative_mode_simple)
                                LlamaSpeculativeMode.NGRAM_MOD -> stringResource(R.string.dist_speculative_mode_ngram_mod)
                                LlamaSpeculativeMode.NGRAM_SIMPLE -> stringResource(R.string.dist_speculative_mode_ngram_simple)
                                LlamaSpeculativeMode.NGRAM_MAP_K -> stringResource(R.string.dist_speculative_mode_ngram_map_k)
                                LlamaSpeculativeMode.NGRAM_MAP_K4V -> stringResource(R.string.dist_speculative_mode_ngram_map_k4v)
                                LlamaSpeculativeMode.NGRAM_CACHE -> stringResource(R.string.dist_speculative_mode_ngram_cache)
                            }

                            Text(stringResource(R.string.dist_speculative_strategy_label), fontWeight = FontWeight.Medium)
                            Spacer(modifier = Modifier.height(8.dp))
                            ExposedDropdownMenuBox(
                                expanded = speculativeModeMenuExpanded,
                                onExpandedChange = { speculativeModeMenuExpanded = !speculativeModeMenuExpanded },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedTextField(
                                    value = selectedSpeculativeModeLabel,
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text(stringResource(R.string.dist_speculative_mode_label)) },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = speculativeModeMenuExpanded) },
                                    modifier = Modifier.menuAnchor().fillMaxWidth(),
                                    singleLine = true
                                )
                                ExposedDropdownMenu(
                                    expanded = speculativeModeMenuExpanded,
                                    onDismissRequest = { speculativeModeMenuExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                stringResource(R.string.dist_speculative_model_modes_label),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        },
                                        onClick = {},
                                        enabled = false
                                    )
                                    listOf(
                                        LlamaSpeculativeMode.DRAFT_MTP,
                                        LlamaSpeculativeMode.DRAFT_DFLASH,
                                        LlamaSpeculativeMode.DRAFT_DFLASH2,
                                        LlamaSpeculativeMode.DRAFT_DSPARK,
                                        LlamaSpeculativeMode.DRAFT_SIMPLE
                                    ).forEach { mode ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    when (mode) {
                                                        LlamaSpeculativeMode.DRAFT_MTP -> stringResource(R.string.dist_speculative_mode_mtp)
                                                        LlamaSpeculativeMode.DRAFT_DFLASH -> stringResource(R.string.dist_speculative_mode_dflash)
                                                        LlamaSpeculativeMode.DRAFT_DFLASH2 -> stringResource(R.string.llm_speculative_mode_dflash2)
                                                        LlamaSpeculativeMode.DRAFT_DSPARK -> stringResource(R.string.dist_speculative_mode_dspark)
                                                        else -> stringResource(R.string.dist_speculative_mode_simple)
                                                    }
                                                )
                                            },
                                            onClick = {
                                                settingsRepo.setSpeculativeMode(mode)
                                                speculativeModeMenuExpanded = false
                                            }
                                        )
                                    }
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                stringResource(R.string.dist_speculative_no_draft_modes_label),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        },
                                        onClick = {},
                                        enabled = false
                                    )
                                    listOf(
                                        LlamaSpeculativeMode.NGRAM_MOD,
                                        LlamaSpeculativeMode.NGRAM_SIMPLE,
                                        LlamaSpeculativeMode.NGRAM_MAP_K
                                    ).forEach { mode ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    when (mode) {
                                                        LlamaSpeculativeMode.NGRAM_MOD -> stringResource(R.string.dist_speculative_mode_ngram_mod)
                                                        LlamaSpeculativeMode.NGRAM_SIMPLE -> stringResource(R.string.dist_speculative_mode_ngram_simple)
                                                        else -> stringResource(R.string.dist_speculative_mode_ngram_map_k)
                                                    }
                                                )
                                            },
                                            onClick = {
                                                settingsRepo.setSpeculativeMode(mode)
                                                speculativeModeMenuExpanded = false
                                            }
                                        )
                                    }
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                stringResource(R.string.dist_speculative_advanced_modes_label),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        },
                                        onClick = {},
                                        enabled = false
                                    )
                                    listOf(
                                        LlamaSpeculativeMode.NGRAM_MAP_K4V,
                                        LlamaSpeculativeMode.NGRAM_CACHE
                                    ).forEach { mode ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    when (mode) {
                                                        LlamaSpeculativeMode.NGRAM_MAP_K4V -> stringResource(R.string.dist_speculative_mode_ngram_map_k4v)
                                                        else -> stringResource(R.string.dist_speculative_mode_ngram_cache)
                                                    }
                                                )
                                            },
                                            onClick = {
                                                settingsRepo.setSpeculativeMode(mode)
                                                speculativeModeMenuExpanded = false
                                            }
                                        )
                                    }
                                }
                            }

                            if (speculativeMode != LlamaSpeculativeMode.DRAFT_MTP) {
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = when (speculativeMode) {
                                    LlamaSpeculativeMode.DRAFT_DFLASH -> stringResource(R.string.dist_speculative_dflash_hint)
                                    LlamaSpeculativeMode.DRAFT_DFLASH2 -> stringResource(R.string.dist_speculative_dflash_hint)
                                    LlamaSpeculativeMode.DRAFT_DSPARK -> stringResource(R.string.dist_speculative_dspark_hint)
                                    LlamaSpeculativeMode.DRAFT_SIMPLE -> stringResource(R.string.dist_speculative_simple_hint)
                                    LlamaSpeculativeMode.NGRAM_MOD -> stringResource(R.string.dist_speculative_ngram_mod_hint)
                                    LlamaSpeculativeMode.NGRAM_SIMPLE -> stringResource(R.string.dist_speculative_ngram_simple_hint)
                                    LlamaSpeculativeMode.NGRAM_MAP_K -> stringResource(R.string.dist_speculative_ngram_map_k_hint)
                                    LlamaSpeculativeMode.NGRAM_MAP_K4V -> stringResource(R.string.dist_speculative_ngram_map_k4v_hint)
                                    LlamaSpeculativeMode.NGRAM_CACHE -> stringResource(R.string.dist_speculative_ngram_cache_hint)
                                        LlamaSpeculativeMode.DRAFT_MTP -> ""
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                )
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            when (speculativeMode) {
                                LlamaSpeculativeMode.DRAFT_SIMPLE,
                                LlamaSpeculativeMode.DRAFT_DFLASH,
                                LlamaSpeculativeMode.DRAFT_DFLASH2,
                                LlamaSpeculativeMode.DRAFT_DSPARK -> {
                                    var showDraftDeviceMenu by remember { mutableStateOf(false) }
                                    val draftMaxLabel = if (
                                        speculativeMode?.isDflash == true ||
                                        speculativeMode == LlamaSpeculativeMode.DRAFT_DSPARK
                                    ) R.string.dist_speculative_block_size else R.string.dist_speculative_draft_max
                                    Text(stringResource(R.string.dist_speculative_draft_model), fontWeight = FontWeight.Medium)
                                    Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = { showDraftSelector = true },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            effectiveDraftModelPath?.substringAfterLast("/") ?: stringResource(R.string.dist_speculative_select_draft),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    if (effectiveDraftModelPath != null) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        TextButton(
                                            onClick = { settingsRepo.setDraftModelPath(null) },
                                            modifier = Modifier.align(Alignment.End)
                                        ) {
                                            Text(stringResource(R.string.dist_speculative_clear_draft))
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(16.dp))

                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        DraftIntTextField(
                                            value = draftMaxTokens,
                                            onValueChange = settingsRepo::setDraftMaxTokens,
                                            label = { Text(stringResource(draftMaxLabel)) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true
                                        )
                                        if (
                                            speculativeMode?.isDflash == true ||
                                            speculativeMode == LlamaSpeculativeMode.DRAFT_DSPARK
                                        ) {
                                            Text(
                                                stringResource(R.string.dist_speculative_block_size_hint),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }

                                        if (speculativeMode == LlamaSpeculativeMode.DRAFT_SIMPLE) {
                                            DraftIntTextField(
                                                value = draftMinTokens,
                                                onValueChange = settingsRepo::setDraftMinTokens,
                                                label = { Text(stringResource(R.string.dist_speculative_draft_min)) },
                                                modifier = Modifier.fillMaxWidth(),
                                                singleLine = true
                                            )

                                            DraftFloatTextField(
                                                value = draftPMin,
                                                onValueChange = settingsRepo::setDraftPMin,
                                                valueRange = 0f..1f,
                                                label = { Text(stringResource(R.string.dist_speculative_draft_p_min)) },
                                                modifier = Modifier.fillMaxWidth(),
                                                singleLine = true
                                            )
                                        }

                                        DraftIntTextField(
                                            value = draftThreads,
                                            onValueChange = settingsRepo::setDraftThreads,
                                            label = { Text(stringResource(R.string.dist_speculative_draft_threads)) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true
                                        )

                                        DraftIntTextField(
                                            value = draftThreadsBatch,
                                            onValueChange = settingsRepo::setDraftThreadsBatch,
                                            label = { Text(stringResource(R.string.dist_speculative_draft_threads_batch)) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true
                                        )

                                        LlmModeDropdown(
                                            label = stringResource(R.string.llm_draft_device_mode),
                                            selected = llamaDraftDeviceMode,
                                            options = listOf(
                                                SettingsRepository.LLAMA_DRAFT_DEVICE_AUTO to stringResource(R.string.llm_backend_mode_auto),
                                                SettingsRepository.LLAMA_DRAFT_DEVICE_ACCELERATOR to stringResource(R.string.llm_draft_device_accelerator),
                                                SettingsRepository.LLAMA_DRAFT_DEVICE_CPU to stringResource(R.string.llm_draft_device_cpu)
                                            ),
                                            expanded = showDraftDeviceMenu,
                                            onExpandedChange = { showDraftDeviceMenu = it },
                                            onSelected = settingsRepo::setLlamaDraftDeviceMode
                                        )
                                        Text(
                                            stringResource(R.string.llm_draft_device_hint),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                        )
                                    }
                                }
                                LlamaSpeculativeMode.DRAFT_MTP -> {
                                    var showDraftDeviceMenu by remember { mutableStateOf(false) }
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    stringResource(R.string.general_mtp_use_draft_model_title),
                                                    fontWeight = FontWeight.Medium
                                                )
                                                Text(
                                                    stringResource(R.string.general_mtp_use_draft_model_desc),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Switch(
                                                checked = mtpUseDraftModel,
                                                onCheckedChange = settingsRepo::setMtpUseDraftModel
                                            )
                                        }

                                        if (mtpUseDraftModel) {
                                            Text(stringResource(R.string.dist_speculative_draft_model), fontWeight = FontWeight.Medium)
                                            OutlinedButton(
                                                onClick = { showDraftSelector = true },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    effectiveDraftModelPath?.substringAfterLast("/") ?: stringResource(R.string.dist_speculative_select_draft),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }

                                            if (effectiveDraftModelPath != null) {
                                                TextButton(
                                                    onClick = { settingsRepo.setDraftModelPath(null) },
                                                    modifier = Modifier.align(Alignment.End)
                                                ) {
                                                    Text(stringResource(R.string.dist_speculative_clear_draft))
                                                }
                                            }

                                            DraftIntTextField(
                                                value = draftThreads,
                                                onValueChange = settingsRepo::setDraftThreads,
                                                label = { Text(stringResource(R.string.dist_speculative_draft_threads)) },
                                                modifier = Modifier.fillMaxWidth(),
                                                singleLine = true
                                            )

                                            DraftIntTextField(
                                                value = draftThreadsBatch,
                                                onValueChange = settingsRepo::setDraftThreadsBatch,
                                                label = { Text(stringResource(R.string.dist_speculative_draft_threads_batch)) },
                                                modifier = Modifier.fillMaxWidth(),
                                                singleLine = true
                                            )
                                        }

                                        LlmModeDropdown(
                                            label = stringResource(R.string.llm_draft_device_mode),
                                            selected = llamaDraftDeviceMode,
                                            options = listOf(
                                                SettingsRepository.LLAMA_DRAFT_DEVICE_AUTO to stringResource(R.string.llm_backend_mode_auto),
                                                SettingsRepository.LLAMA_DRAFT_DEVICE_ACCELERATOR to stringResource(R.string.llm_draft_device_accelerator),
                                                SettingsRepository.LLAMA_DRAFT_DEVICE_CPU to stringResource(R.string.llm_draft_device_cpu)
                                            ),
                                            expanded = showDraftDeviceMenu,
                                            onExpandedChange = { showDraftDeviceMenu = it },
                                            onSelected = settingsRepo::setLlamaDraftDeviceMode
                                        )
                                        Text(
                                            stringResource(R.string.llm_draft_device_hint),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                        )

                                        DraftIntTextField(
                                            value = mtpDraftMaxTokens,
                                            onValueChange = settingsRepo::setMtpDraftMaxTokens,
                                            label = { Text(stringResource(R.string.dist_speculative_mtp_block_size)) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true
                                        )
                                        DraftIntTextField(
                                            value = mtpDraftMinTokens,
                                            onValueChange = settingsRepo::setMtpDraftMinTokens,
                                            label = { Text(stringResource(R.string.dist_speculative_draft_min)) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true
                                        )

                                        DraftFloatTextField(
                                            value = mtpDraftPMin,
                                            onValueChange = settingsRepo::setMtpDraftPMin,
                                            valueRange = 0f..1f,
                                            label = { Text(stringResource(R.string.dist_speculative_draft_p_min)) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true
                                        )
                                    }
                                }
                                LlamaSpeculativeMode.NGRAM_MOD -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text(stringResource(R.string.dist_speculative_ngram_params), fontWeight = FontWeight.Medium)
                                        DraftIntTextField(
                                            value = ngramModNMatch,
                                            onValueChange = settingsRepo::setNgramModNMatch,
                                            label = { Text(stringResource(R.string.dist_speculative_ngram_mod_match)) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true
                                        )
                                        DraftIntTextField(
                                            value = ngramModNMin,
                                            onValueChange = settingsRepo::setNgramModNMin,
                                            label = { Text(stringResource(R.string.dist_speculative_ngram_mod_min)) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true
                                        )
                                        DraftIntTextField(
                                            value = ngramModNMax,
                                            onValueChange = settingsRepo::setNgramModNMax,
                                            label = { Text(stringResource(R.string.dist_speculative_ngram_mod_max)) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true
                                        )
                                    }
                                }
                                LlamaSpeculativeMode.NGRAM_SIMPLE -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text(stringResource(R.string.dist_speculative_ngram_params), fontWeight = FontWeight.Medium)
                                        DraftIntTextField(
                                            value = ngramSimpleSizeN,
                                            onValueChange = settingsRepo::setNgramSimpleSizeN,
                                            label = { Text(stringResource(R.string.dist_speculative_ngram_simple_size_n)) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true
                                        )
                                        DraftIntTextField(
                                            value = ngramSimpleSizeM,
                                            onValueChange = settingsRepo::setNgramSimpleSizeM,
                                            label = { Text(stringResource(R.string.dist_speculative_ngram_simple_size_m)) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true
                                        )
                                        DraftIntTextField(
                                            value = ngramSimpleMinHits,
                                            onValueChange = settingsRepo::setNgramSimpleMinHits,
                                            label = { Text(stringResource(R.string.dist_speculative_ngram_simple_min_hits)) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true
                                        )
                                    }
                                }
                                LlamaSpeculativeMode.NGRAM_MAP_K -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text(stringResource(R.string.dist_speculative_ngram_params), fontWeight = FontWeight.Medium)
                                        DraftIntTextField(
                                            value = ngramMapKSizeN,
                                            onValueChange = settingsRepo::setNgramMapKSizeN,
                                            label = { Text(stringResource(R.string.dist_speculative_ngram_map_k_size_n)) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true
                                        )
                                        DraftIntTextField(
                                            value = ngramMapKSizeM,
                                            onValueChange = settingsRepo::setNgramMapKSizeM,
                                            label = { Text(stringResource(R.string.dist_speculative_ngram_map_k_size_m)) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true
                                        )
                                        DraftIntTextField(
                                            value = ngramMapKMinHits,
                                            onValueChange = settingsRepo::setNgramMapKMinHits,
                                            label = { Text(stringResource(R.string.dist_speculative_ngram_map_k_min_hits)) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true
                                        )
                                    }
                                }
                                LlamaSpeculativeMode.NGRAM_MAP_K4V -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text(stringResource(R.string.dist_speculative_ngram_params), fontWeight = FontWeight.Medium)
                                        DraftIntTextField(
                                            value = ngramMapK4VSizeN,
                                            onValueChange = settingsRepo::setNgramMapK4VSizeN,
                                            label = { Text(stringResource(R.string.dist_speculative_ngram_map_k4v_size_n)) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true
                                        )
                                        DraftIntTextField(
                                            value = ngramMapK4VSizeM,
                                            onValueChange = settingsRepo::setNgramMapK4VSizeM,
                                            label = { Text(stringResource(R.string.dist_speculative_ngram_map_k4v_size_m)) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true
                                        )
                                        DraftIntTextField(
                                            value = ngramMapK4VMinHits,
                                            onValueChange = settingsRepo::setNgramMapK4VMinHits,
                                            label = { Text(stringResource(R.string.dist_speculative_ngram_map_k4v_min_hits)) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true
                                        )
                                    }
                                }
                                LlamaSpeculativeMode.NGRAM_CACHE -> {
                                    Text(
                                        stringResource(R.string.dist_speculative_ngram_cache_params_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
            
            // Vision Settings
            if (hasVisionCapability) {
                llmSectionHeader("vision", R.string.llm_r42_sec_vision_title, R.string.llm_r42_sec_vision_desc)
                item {
                    // val selectedMmprojPath by settingsRepo.selectedMmprojPath.collectAsState() // Moved to top
                    var showMmprojSelector by remember { mutableStateOf(false) }
                    
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.3f)
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("👁️ " + stringResource(R.string.llm_vision), fontWeight = FontWeight.Bold)
                                    Text(
                                        stringResource(R.string.llm_vision_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = enableVision,
                                    onCheckedChange = { settingsRepo.setEnableVision(it) }
                                )
                            }
                            
                            // Mmproj selector when vision is enabled
                            if (enableVision && visionProjectorModels.isNotEmpty()) {
                                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(stringResource(R.string.llm_vision_model), fontWeight = FontWeight.Medium)
                                        Text(
                                            selectedMmprojPath?.substringAfterLast("/") ?: stringResource(R.string.llm_vision_not_selected),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { showMmprojSelector = true },
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text(if (selectedMmprojPath != null) stringResource(R.string.action_change) else stringResource(R.string.action_select))
                                    }
                                }
                            }

                            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        stringResource(R.string.llm_video_settings_title),
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        stringResource(R.string.llm_video_settings_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = videoEnabled,
                                    onCheckedChange = settingsRepo::setLlamaVideoEnabled
                                )
                            }

                            if (videoEnabled) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    stringResource(R.string.llm_video_server_fps, videoFps),
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Slider(
                                    value = videoFps.coerceIn(
                                        LlamaVideoProfileLimits.MIN_FPS,
                                        LlamaVideoProfileLimits.MAX_FPS
                                    ),
                                    onValueChange = settingsRepo::setLlamaVideoFps,
                                    valueRange = LlamaVideoProfileLimits.MIN_FPS..
                                        LlamaVideoProfileLimits.MAX_FPS,
                                    steps = 18
                                )
                                Text(
                                    stringResource(
                                        R.string.llm_video_timestamp_interval,
                                        videoTimestampIntervalMs
                                    ),
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Slider(
                                    value = videoTimestampIntervalMs.toFloat().coerceIn(
                                        LlamaVideoProfileLimits.MIN_TIMESTAMP_INTERVAL_MS.toFloat(),
                                        LlamaVideoProfileLimits.MAX_TIMESTAMP_INTERVAL_MS.toFloat()
                                    ),
                                    onValueChange = {
                                        settingsRepo.setLlamaVideoTimestampIntervalMs(
                                            (it / LlamaVideoProfileLimits.TIMESTAMP_INTERVAL_STEP_MS)
                                                .toInt()
                                                .times(LlamaVideoProfileLimits.TIMESTAMP_INTERVAL_STEP_MS)
                                        )
                                    },
                                    valueRange = LlamaVideoProfileLimits.MIN_TIMESTAMP_INTERVAL_MS.toFloat()..
                                        LlamaVideoProfileLimits.MAX_TIMESTAMP_INTERVAL_MS.toFloat()
                                )
                                Text(
                                    stringResource(R.string.llm_video_global_policy_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    
                    // Mmproj selector dialog
                    if (showMmprojSelector) {
                        AlertDialog(
                            onDismissRequest = { showMmprojSelector = false },
                            title = { Text(stringResource(R.string.llm_vision_select_title), fontWeight = FontWeight.Bold) },
                            text = {
                                LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                                    items(visionProjectorModels) { model ->
                                        Surface(
                                            onClick = {
                                                settingsRepo.setSelectedMmprojPath(model.path)
                                                showMmprojSelector = false
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (model.path == selectedMmprojPath)
                                                MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.surface
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(16.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Default.Star, null, tint = MaterialTheme.colorScheme.secondary)
                                                Spacer(modifier = Modifier.width(12.dp))
                                                Column {
                                                    Text(model.filename, fontWeight = FontWeight.Medium)
                                                    Text(
                                                        "${model.sizeBytes / (1024 * 1024)} MB",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { showMmprojSelector = false }) {
                                    Text(stringResource(R.string.action_cancel))
                                }
                            },
                            shape = RoundedCornerShape(20.dp)
                        )
                    }
                }
            } // End of Vision Settings

            llmAdvancedItems(settingsRepo, selectedLoraStack.size, advancedHeader)


        } // End of LazyColumn
    } // End of content run
    
    // Model Selector Dialog
    if (showLlmSelector) {
        AlertDialog(
            onDismissRequest = { showLlmSelector = false },
            title = { Text(stringResource(R.string.llm_select_model), fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 400.dp)) {
                    items(llmModels) { model ->
                        Surface(
                            onClick = {
                                // Re-picking the current model must not re-apply that model's defaults over edited options.
                                val changed = model.path != selectedModelPath
                                settingsRepo.setSelectedModelPath(model.path)
                                if (changed) onModelSelected?.invoke(model)
                                showLlmSelector = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = if (model.path == selectedModelPath)
                                MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surface
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Star, null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(model.filename, fontWeight = FontWeight.Medium)
                                    Text(
                                        "${model.sizeBytes / (1024 * 1024)} MB",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLlmSelector = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            shape = RoundedCornerShape(20.dp)
        )
    }

    if (showLoraSelector) {
        AlertDialog(
            onDismissRequest = { showLoraSelector = false },
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(R.string.llm_lora_stack_select_title),
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        pluralStringResource(R.plurals.llm_lora_stack_selected_count, loraDialogDraft.size, loraDialogDraft.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 440.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (loraAdapters.isEmpty()) {
                        item {
                            Text(
                                stringResource(R.string.llm_lora_stack_no_installed),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(loraAdapters) { model ->
                        val selected = loraDialogDraft.any { lora ->
                            loraPathsMatch(lora.path, model.path)
                        }
                        Surface(
                            onClick = {
                                loraDialogDraft = if (selected) {
                                    // Removing a selected adapter removes all
                                    // occurrences of that path. Existing
                                    // migrated duplicates remain untouched as
                                    // long as the user does not toggle them.
                                    loraDialogDraft.filterNot { lora ->
                                        loraPathsMatch(lora.path, model.path)
                                    }
                                } else {
                                    // A newly selected path can only be added
                                    // once; old migrated duplicate rows remain
                                    // representable in the ordered editor.
                                    loraDialogDraft + LlamaLoraSpec(
                                        path = model.path,
                                        strength = 1f
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected)
                                MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surface
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = selected,
                                    onCheckedChange = { checked ->
                                        loraDialogDraft = if (checked) {
                                            if (loraDialogDraft.any { lora -> loraPathsMatch(lora.path, model.path) }) {
                                                loraDialogDraft
                                            } else {
                                                loraDialogDraft + LlamaLoraSpec(
                                                    path = model.path,
                                                    strength = 1f
                                                )
                                            }
                                        } else {
                                            loraDialogDraft.filterNot { lora ->
                                                loraPathsMatch(lora.path, model.path)
                                            }
                                        }
                                    }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        model.filename,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${model.sizeBytes / (1024 * 1024)} MB",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        persistLoraStack(loraDialogDraft)
                        showLoraSelector = false
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.llm_lora_stack_select_done))
                }
            },
            dismissButton = {
                TextButton(onClick = { showLoraSelector = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            shape = RoundedCornerShape(20.dp)
        )
    }

    // Draft Model Selector Dialog
    if (showDraftSelector) {
        AlertDialog(
            onDismissRequest = { showDraftSelector = false },
            title = { Text(stringResource(draftSelectorTitleRes), fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 400.dp)) {
                    items(draftSelectorModels) { model ->
                        Surface(
                            onClick = {
                                settingsRepo.setDraftModelPath(model.path)
                                showDraftSelector = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = if (model.path == effectiveDraftModelPath)
                                MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surface
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Star, null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(model.filename, fontWeight = FontWeight.Medium)
                                    Text(
                                        "${model.sizeBytes / (1024 * 1024)} MB",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDraftSelector = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            dismissButton = {
                if (effectiveDraftModelPath != null) {
                    TextButton(
                        onClick = {
                            settingsRepo.setDraftModelPath(null)
                            showDraftSelector = false
                        }
                    ) {
                        Text(stringResource(R.string.dist_speculative_clear_draft))
                    }
                }
            },
            shape = RoundedCornerShape(20.dp)
        )
    }
}
