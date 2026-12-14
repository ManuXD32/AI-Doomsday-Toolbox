package com.example.llamadroid.ui.ai.llama.chat

import com.google.gson.Gson
import androidx.compose.runtime.*
import com.example.llamadroid.data.model.LITERT_BACKEND_CPU
import com.example.llamadroid.data.model.LITERT_BACKEND_GPU
import com.example.llamadroid.data.model.LlamaServerEntity
import com.example.llamadroid.data.model.normalizeLiteRtBackend
import com.example.llamadroid.service.LITERT_PARAM_MAX_OUTPUT_TOKENS
import com.example.llamadroid.service.LITERT_PARAM_MTP_ENABLED
import com.example.llamadroid.service.NATIVE_CHAT_PARAM_MAX_OUTPUT_TOKENS
import com.example.llamadroid.service.LlamaReasoning
import com.example.llamadroid.service.NATIVE_CHAT_PARAM_MAX_OUTPUT_TOKENS_ENABLED
import com.example.llamadroid.service.NativeChatImageToolParams
import com.example.llamadroid.service.NativeChatSdImageToolParams
import com.example.llamadroid.service.NativeChatBackgroundRemovalToolParams
import com.example.llamadroid.service.NativeChatToolConfig
import com.example.llamadroid.service.compaction.NativeChatCompactionParams
import com.example.llamadroid.service.delegation.NativeChatDelegationConfig
import com.example.llamadroid.ui.ai.llama.LlamaChatSamplerValidation
import com.example.llamadroid.ui.ai.llama.LlamaSamplerField
import com.example.llamadroid.data.model.LlamaChatEntity

/**
 * Everything the chat settings sheet edits, as Compose state. Property names match the original
 * inline panel so the section composables read like the old code. The screen owns one instance,
 * calls [loadFrom] when the chat or server changes, and auto-saves through [buildApiParamsJson].
 */
@Stable
internal class ChatSettingsState {
    /** True once [loadFrom] ran for a chat; auto-save must not write before that. */
    var loaded by mutableStateOf(false)
    var activeServer by mutableStateOf<LlamaServerEntity?>(null)

    var liteRtMaxTokens by mutableIntStateOf(LITERT_CHAT_FALLBACK_CONTEXT_MAX)
    var liteRtSystemPrompt by mutableStateOf("")
    var liteRtAccelerator by mutableStateOf(LITERT_BACKEND_GPU)
    var liteRtContextRange: IntRange by mutableStateOf(LITERT_CHAT_MIN_CONTEXT_TOKENS..LITERT_CHAT_FALLBACK_CONTEXT_MAX)
    var liteRtDefaultContext by mutableIntStateOf(LITERT_CHAT_FALLBACK_CONTEXT_MAX)

    /** Text shown in each sampler field (kept while a field is Auto so toggling back restores it). */
    val samplerTexts = mutableStateMapOf<LlamaSamplerField, String>()
    /** Committed sampler values; a missing entry means Auto (the request omits the key). */
    val samplerValues = mutableStateMapOf<LlamaSamplerField, Float>()
    var samplerErrorField by mutableStateOf<LlamaSamplerField?>(null)
    var samplerErrorMessage by mutableStateOf<String?>(null)
    init { resetSamplersToAuto() }
    var enableThinking by mutableStateOf(parseParam(null, "enable_thinking", true))
    /** llama-server thinking choice: template default (omit kwarg) / on / off; see [LlamaReasoning]. */
    var thinkingMode by mutableStateOf(LlamaReasoning.THINKING_ON)
    /** Per-request `reasoning_effort` ("default" omits it). */
    var reasoningEffort by mutableStateOf(LlamaReasoning.EFFORT_DEFAULT)
    var liteRtMtpEnabled by mutableStateOf(parseParam(null, LITERT_PARAM_MTP_ENABLED, false))
    var maxOutputTokensEnabled by mutableStateOf(parseParam(null, NATIVE_CHAT_PARAM_MAX_OUTPUT_TOKENS_ENABLED, false))
    var maxOutputTokens by mutableIntStateOf( parseParam( null, NATIVE_CHAT_PARAM_MAX_OUTPUT_TOKENS, parseParam(null, LITERT_PARAM_MAX_OUTPUT_TOKENS, 1024) ).coerceAtLeast(1) )
    var seedText by mutableStateOf(parseOptionalIntParam(null, "seed"))
    /** DeepSeek delegation settings; the whole config is rewritten by [buildApiParamsJson]. */
    var delegation by mutableStateOf(NativeChatDelegationConfig())
    var autoCompactEnabled by mutableStateOf(true)
    var overflowPolicy by mutableStateOf(NativeChatCompactionParams.overflowPolicy(emptyMap()))
    var toolsEnabled by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_TOOLS_ENABLED, false))
    var webSearchEnabled by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_WEB_SEARCH_ENABLED, false))
    var webSearchMaxPages by mutableIntStateOf(parseParam(null, NativeChatToolConfig.KEY_WEB_SEARCH_MAX_PAGES, NativeChatToolConfig.DEFAULT_SEARCH_PAGES))
    var webSearchMaxChars by mutableIntStateOf(parseParam(null, NativeChatToolConfig.KEY_WEB_SEARCH_MAX_CHARS, NativeChatToolConfig.DEFAULT_PAGE_CHARS))
    var kiwixSearchEnabled by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_KIWIX_SEARCH_ENABLED, false))
    var kiwixServerUrl by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_KIWIX_SERVER_URL, NativeChatToolConfig.DEFAULT_KIWIX_URL))
    var kiwixMaxPages by mutableIntStateOf(parseParam(null, NativeChatToolConfig.KEY_KIWIX_MAX_PAGES, NativeChatToolConfig.DEFAULT_SEARCH_PAGES))
    var kiwixMaxChars by mutableIntStateOf(parseParam(null, NativeChatToolConfig.KEY_KIWIX_MAX_CHARS, NativeChatToolConfig.DEFAULT_PAGE_CHARS))
    var fetchUrlEnabled by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_FETCH_URL_ENABLED, false))
    var fetchUrlMaxChars by mutableIntStateOf(parseParam(null, NativeChatToolConfig.KEY_FETCH_URL_MAX_CHARS, NativeChatToolConfig.DEFAULT_FETCH_CHARS))
    var deepResearchEnabled by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_DEEP_RESEARCH_ENABLED, false))
    var deepResearchImportIntoSelectedKbEnabled by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_DEEP_RESEARCH_IMPORT_SELECTED_KB_ENABLED, false))
    var deepResearchSourceLimit by mutableIntStateOf(parseParam(null, NativeChatToolConfig.KEY_DEEP_RESEARCH_SOURCE_LIMIT, NativeChatToolConfig.DEFAULT_DEEP_RESEARCH_SOURCE_LIMIT))
    var dateTimeEnabled by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_DATETIME_ENABLED, true))
    var calculatorEnabled by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_CALCULATOR_ENABLED, true))
    var noteToolsEnabled by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_NOTE_TOOLS_ENABLED, false))
    var todoToolsEnabled by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_TODO_TOOLS_ENABLED, false))
    var calendarToolsEnabled by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_CALENDAR_TOOLS_ENABLED, false))
    var alarmToolsEnabled by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_ALARM_TOOLS_ENABLED, false))
    var fileToolsEnabled by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_FILE_TOOLS_ENABLED, false))
    var customToolsEnabled by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_CUSTOM_TOOLS_ENABLED, false))
    var knowledgeBaseEnabled by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_KNOWLEDGE_BASE_ENABLED, false))
    var knowledgeBaseAutoContextEnabled by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_KNOWLEDGE_AUTO_CONTEXT_ENABLED, false))
    var selectedKnowledgeBaseIds by mutableStateOf(NativeChatToolConfig.fromApiParams(null).selectedKnowledgeBaseIds)
    var chatDocumentKnowledgeBaseId by mutableStateOf(NativeChatToolConfig.fromApiParams(null).chatDocumentKnowledgeBaseId)
    var knowledgeBaseMaxResults by mutableIntStateOf(parseParam(null, NativeChatToolConfig.KEY_KNOWLEDGE_MAX_RESULTS, NativeChatToolConfig.DEFAULT_KB_RESULTS))
    var imageGenerationEnabled by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_IMAGE_GENERATION_ENABLED, false))
    var imageIterationEnabled by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_IMAGE_ITERATION_ENABLED, false))
    var backgroundRemovalEnabled by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_BGR_ENABLED, false))
    var assistantTtsEnabled by mutableStateOf(parseParam(null, NativeChatToolConfig.KEY_ASSISTANT_TTS_ENABLED, false))
    var assistantTtsLanguage by mutableStateOf(NativeChatToolConfig.fromApiParams(null).assistantTtsLanguage)
    var assistantTtsVoiceName by mutableStateOf(NativeChatToolConfig.fromApiParams(null).assistantTtsVoiceName.orEmpty())
    var assistantTtsSpeed by mutableFloatStateOf(NativeChatToolConfig.fromApiParams(null).assistantTtsSpeed)
    var assistantTtsSteps by mutableIntStateOf(NativeChatToolConfig.fromApiParams(null).assistantTtsTotalSteps)
    var callSilenceAfterSpeechSeconds by mutableIntStateOf(NativeChatToolConfig.fromApiParams(null).callSilenceAfterSpeechSeconds)
    /** Per-chat audio input routing (see [NativeChatToolConfig.audioInputMode]); empty model/language mean "server default". */
    var audioInputMode by mutableStateOf(NativeChatToolConfig.AUDIO_INPUT_SERVER)
    var whisperModelPath by mutableStateOf("")
    var whisperLanguage by mutableStateOf("")
    var videoInputMode by mutableStateOf(NativeChatToolConfig.VIDEO_INPUT_SERVER)
    /** Opt-in interactive cards (see [NativeChatToolConfig.cardsEnabled]); off by default. */
    var cardsEnabled by mutableStateOf(false)
    var callNoSpeechTimeoutSeconds by mutableIntStateOf(NativeChatToolConfig.fromApiParams(null).callNoSpeechTimeoutSeconds)
    var maxToolRounds by mutableIntStateOf(parseParam(null, NativeChatToolConfig.KEY_MAX_TOOL_ROUNDS, NativeChatToolConfig.DEFAULT_TOOL_ROUNDS))
    var imageToolModel by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.model.orEmpty())
    var imageToolEngine by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.engine)
    var imageToolOnnxEngine by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.onnxEngine)
    var imageToolWidth by mutableIntStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.width)
    var imageToolHeight by mutableIntStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.height)
    var imageToolSteps by mutableIntStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.steps)
    var imageToolCfg by mutableFloatStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.cfgScale)
    var imageToolSeed by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.seed)
    var imageToolNegativePrompt by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.negativePrompt)
    var imageToolBackend by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.backend)
    var imageToolRuntimeThreads by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.runtimeThreads)
    var imageToolGraphOpt by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.graphOptimizationLevel)
    var imageToolUnetBackend by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.unetBackendOverride)
    var imageToolVaeDecoderBackend by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.vaeDecoderBackendOverride)
    var imageToolVaeEncoderBackend by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.vaeEncoderBackendOverride)
    var imageToolIntraThreads by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.intraOpThreads)
    var imageToolInterThreads by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.interOpThreads)
    var imageToolExecutionMode by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.executionMode)
    var imageToolMemoryPattern by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.memoryPatternOptimization)
    var imageToolCpuArena by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.cpuArenaAllocator)
    var imageToolNnapiCpuDisabled by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.nnapiCpuDisabled)
    var imageToolNnapiFp16 by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.nnapiUseFp16)
    var imageToolSdModel by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.model.orEmpty())
    var imageToolSdVae by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.vaePath.orEmpty())
    var imageToolSdTae by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.taePath.orEmpty())
    var imageToolSdClipL by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.clipLPath.orEmpty())
    var imageToolSdClipG by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.clipGPath.orEmpty())
    var imageToolSdT5xxl by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.t5xxlPath.orEmpty())
    var imageToolSdLlm by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.llmPath.orEmpty())
    var imageToolSdLlmVision by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.llmVisionPath.orEmpty())
    var imageToolSdPhotoMaker by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.photoMakerPath.orEmpty())
    var imageToolSdWidth by mutableIntStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.width)
    var imageToolSdHeight by mutableIntStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.height)
    var imageToolSdSteps by mutableIntStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.steps)
    var imageToolSdCfg by mutableFloatStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.cfgScale)
    var imageToolSdSampler by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.sampler)
    var imageToolSdSeed by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.seed)
    var imageToolSdNegativePrompt by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.negativePrompt)
    var imageToolSdThreads by mutableIntStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.threads)
    var imageToolSdFlowShift by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.flowShift)
    var imageToolSdDiffusionFa by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.diffusionFa)
    var imageToolSdMmap by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.mmap)
    var imageToolSdVaeConvDirect by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.vaeConvDirect)
    var imageToolSdQwenZeroCondT by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.qwenImageZeroCondT)
    var imageToolSdChromaDisableDitMask by mutableStateOf(NativeChatToolConfig.fromApiParams(null).imageParams.sdParams.chromaDisableDitMask)
    var bgrToolModel by mutableStateOf(NativeChatToolConfig.fromApiParams(null).backgroundRemovalParams.model.orEmpty())
    var bgrToolBackend by mutableStateOf(NativeChatToolConfig.fromApiParams(null).backgroundRemovalParams.backend)
    var bgrToolRuntimeThreads by mutableStateOf(NativeChatToolConfig.fromApiParams(null).backgroundRemovalParams.runtimeThreads)
    var bgrToolGraphOpt by mutableStateOf(NativeChatToolConfig.fromApiParams(null).backgroundRemovalParams.graphOptimizationLevel)
    var bgrToolAlphaThreshold by mutableFloatStateOf(NativeChatToolConfig.fromApiParams(null).backgroundRemovalParams.alphaThreshold)
    var bgrToolFeatherRadius by mutableIntStateOf(NativeChatToolConfig.fromApiParams(null).backgroundRemovalParams.featherRadius)
    var bgrToolMaskSoftness by mutableFloatStateOf(NativeChatToolConfig.fromApiParams(null).backgroundRemovalParams.maskSoftness)
    var bgrToolMaskContrast by mutableFloatStateOf(NativeChatToolConfig.fromApiParams(null).backgroundRemovalParams.maskContrast)
    var bgrToolExportMask by mutableStateOf(NativeChatToolConfig.fromApiParams(null).backgroundRemovalParams.exportMask)
    var bgrToolResizeBeforeProcessing by mutableStateOf(NativeChatToolConfig.fromApiParams(null).backgroundRemovalParams.resizeBeforeProcessing)
    var bgrToolResizeMaxEdge by mutableIntStateOf(NativeChatToolConfig.fromApiParams(null).backgroundRemovalParams.resizeMaxEdge)

    // Server gating ------------------------------------------------------------------------
    /**
     * Set by the server defaults editor while the engine is still being chosen (no saved row yet);
     * null means "ask [activeServer]".
     */
    var liteRtOverride by mutableStateOf<Boolean?>(null)
    val activeServerIsLiteRt get() = liteRtOverride ?: (activeServer?.isLiteRtEngine() == true)
    /** Tool permissions are per chat now: the server card no longer caps them, so everything is allowed. */
    val serverToolGate get() = NativeChatToolConfig.liteRtToolDefaults()
    val serverAllowsTools get() = serverToolGate.toolsEnabled
    val serverAllowsWebSearch get() = serverAllowsTools && serverToolGate.webSearchEnabled
    val serverAllowsKiwixSearch get() = serverAllowsTools && serverToolGate.kiwixSearchEnabled
    val serverAllowsFetchUrl get() = serverAllowsTools && serverToolGate.fetchUrlEnabled
    val serverAllowsDeepResearch get() = serverAllowsTools && serverToolGate.deepResearchEnabled
    val serverAllowsDeepResearchSelectedKbImport get() = serverAllowsDeepResearch && serverToolGate.deepResearchImportIntoSelectedKbEnabled
    val serverAllowsDateTime get() = serverAllowsTools && serverToolGate.dateTimeEnabled
    val serverAllowsCalculator get() = serverAllowsTools && serverToolGate.calculatorEnabled
    val serverAllowsNotes get() = serverAllowsTools && serverToolGate.noteToolsEnabled
    val serverAllowsTodoLists get() = serverAllowsTools && serverToolGate.todoToolsEnabled
    val serverAllowsKnowledgeBases get() = serverAllowsTools && serverToolGate.knowledgeBaseEnabled
    val serverAllowsKnowledgeAutoContext get() = serverAllowsKnowledgeBases && serverToolGate.knowledgeBaseAutoContextEnabled
    val serverAllowsCalendar get() = serverAllowsTools && serverToolGate.calendarToolsEnabled
    val serverAllowsAlarms get() = serverAllowsTools && serverToolGate.alarmToolsEnabled
    val serverAllowsImageGeneration get() = serverAllowsTools && serverToolGate.imageGenerationEnabled
    val serverAllowsImageIteration get() = serverAllowsImageGeneration && serverToolGate.imageIterationEnabled
    val serverAllowsBackgroundRemoval get() = serverAllowsTools && serverToolGate.backgroundRemovalEnabled
    val chatDocumentForcesKnowledgeTools get() = chatDocumentKnowledgeBaseId != null && serverAllowsKnowledgeBases
    val chatToolsEnabledByUser get() = toolsEnabled && serverAllowsTools
    val effectiveToolsEnabled get() = chatToolsEnabledByUser || chatDocumentForcesKnowledgeTools
    val effectiveWebSearchEnabled get() = chatToolsEnabledByUser && webSearchEnabled && serverAllowsWebSearch
    val effectiveKiwixSearchEnabled get() = chatToolsEnabledByUser && kiwixSearchEnabled && serverAllowsKiwixSearch
    val effectiveFetchUrlEnabled get() = chatToolsEnabledByUser && fetchUrlEnabled && serverAllowsFetchUrl
    val effectiveDeepResearchEnabled get() = chatToolsEnabledByUser && deepResearchEnabled && serverAllowsDeepResearch
    val effectiveDeepResearchImportIntoSelectedKbEnabled get() = effectiveDeepResearchEnabled && deepResearchImportIntoSelectedKbEnabled && serverAllowsDeepResearchSelectedKbImport
    val effectiveDateTimeEnabled get() = chatToolsEnabledByUser && dateTimeEnabled && serverAllowsDateTime
    val effectiveCalculatorEnabled get() = chatToolsEnabledByUser && calculatorEnabled && serverAllowsCalculator
    val effectiveNoteToolsEnabled get() = chatToolsEnabledByUser && noteToolsEnabled && serverAllowsNotes
    val effectiveTodoToolsEnabled get() = chatToolsEnabledByUser && todoToolsEnabled && serverAllowsTodoLists
    val effectiveKnowledgeBaseEnabled get() = chatDocumentForcesKnowledgeTools || (chatToolsEnabledByUser && knowledgeBaseEnabled && serverAllowsKnowledgeBases)
    val effectiveKnowledgeBaseAutoContextEnabled get() = chatDocumentForcesKnowledgeTools || (chatToolsEnabledByUser && knowledgeBaseAutoContextEnabled && serverAllowsKnowledgeAutoContext)
    val effectiveCalendarToolsEnabled get() = chatToolsEnabledByUser && calendarToolsEnabled && serverAllowsCalendar
    val effectiveAlarmToolsEnabled get() = chatToolsEnabledByUser && alarmToolsEnabled && serverAllowsAlarms
    val effectiveImageGenerationEnabled get() = chatToolsEnabledByUser && imageGenerationEnabled && serverAllowsImageGeneration
    val effectiveImageIterationEnabled get() = chatToolsEnabledByUser && imageIterationEnabled && serverAllowsImageIteration
    val effectiveBackgroundRemovalEnabled get() = chatToolsEnabledByUser && backgroundRemovalEnabled && serverAllowsBackgroundRemoval

    /** Number of primary tools the user has switched on, and how many exist. */
    val toolsSummary: ChatToolsSummary
        get() = ChatToolsSummary.of(
            effectiveWebSearchEnabled,
            effectiveKiwixSearchEnabled,
            effectiveFetchUrlEnabled,
            effectiveDeepResearchEnabled,
            effectiveDateTimeEnabled,
            effectiveCalculatorEnabled,
            effectiveNoteToolsEnabled,
            effectiveTodoToolsEnabled,
            effectiveKnowledgeBaseEnabled,
            effectiveCalendarToolsEnabled,
            effectiveAlarmToolsEnabled,
            fileToolsEnabled,
            customToolsEnabled,
            effectiveImageGenerationEnabled,
            effectiveBackgroundRemovalEnabled,
            delegation.enabled
        )

    /** Replace every field from the persisted chat/server (the old "Cancel" path, now only used on load). */
    fun loadFrom(
        chat: LlamaChatEntity?,
        server: LlamaServerEntity?,
        liteRtDefaultContext: Int,
        liteRtContextRange: IntRange
    ) {
        loadFromParams(chat?.apiParams, chat?.contextSize, chat?.systemPrompt, server, liteRtDefaultContext, liteRtContextRange)
        loaded = chat != null
    }

    /**
     * Server "defaults for new chats" editor: the same fields, filled from the server's stored
     * defaults JSON (blank = every default). [loaded] becomes true because there is nothing to wait for.
     */
    fun loadFromDefaults(defaultsJson: String?, server: LlamaServerEntity? = null) {
        loadFromParams(
            defaultsJson?.takeIf { it.isNotBlank() }, null, null, server,
            LITERT_CHAT_FALLBACK_CONTEXT_MAX, LITERT_CHAT_MIN_CONTEXT_TOKENS..LITERT_CHAT_FALLBACK_CONTEXT_MAX
        )
        loaded = true
    }

    private fun loadFromParams(
        params: String?,
        contextSize: Int?,
        systemPrompt: String?,
        server: LlamaServerEntity?,
        liteRtDefaultContext: Int,
        liteRtContextRange: IntRange
    ) {
        activeServer = server
        this.liteRtDefaultContext = liteRtDefaultContext
        this.liteRtContextRange = liteRtContextRange
        loadSamplers(parseParamMap(params))
        samplerErrorField = null
        samplerErrorMessage = null
        enableThinking = parseParam(params, "enable_thinking", true)
        parseParamMap(params).let { map ->
            thinkingMode = LlamaReasoning.chatThinkingMode(map)
            reasoningEffort = LlamaReasoning.chatEffort(map) ?: LlamaReasoning.EFFORT_DEFAULT
        }
        liteRtMtpEnabled = parseParam(params, LITERT_PARAM_MTP_ENABLED, false)
        maxOutputTokensEnabled = parseParam(params, NATIVE_CHAT_PARAM_MAX_OUTPUT_TOKENS_ENABLED, false)
        maxOutputTokens = parseParam(
            params,
            NATIVE_CHAT_PARAM_MAX_OUTPUT_TOKENS,
            parseParam(params, LITERT_PARAM_MAX_OUTPUT_TOKENS, 1024)
        ).coerceAtLeast(1)
        seedText = parseOptionalIntParam(params, "seed")
        liteRtMaxTokens = (contextSize?.takeIf { it > 0 } ?: liteRtDefaultContext)
            .coerceIn(liteRtContextRange)
        liteRtSystemPrompt = systemPrompt.orEmpty()
        liteRtAccelerator = if (normalizeLiteRtBackend(server?.liteRtBackend) == LITERT_BACKEND_CPU) {
            LITERT_BACKEND_CPU
        } else {
            LITERT_BACKEND_GPU
        }
        delegation = NativeChatDelegationConfig.fromParams(parseParamMap(params))
        autoCompactEnabled = NativeChatCompactionParams.autoCompactEnabled(parseParamMap(params))
        overflowPolicy = NativeChatCompactionParams.overflowPolicy(parseParamMap(params))
        toolsEnabled = parseParam(params, NativeChatToolConfig.KEY_TOOLS_ENABLED, false)
        webSearchEnabled = parseParam(params, NativeChatToolConfig.KEY_WEB_SEARCH_ENABLED, false)
        webSearchMaxPages = parseParam(params, NativeChatToolConfig.KEY_WEB_SEARCH_MAX_PAGES, NativeChatToolConfig.DEFAULT_SEARCH_PAGES)
        webSearchMaxChars = parseParam(params, NativeChatToolConfig.KEY_WEB_SEARCH_MAX_CHARS, NativeChatToolConfig.DEFAULT_PAGE_CHARS)
        kiwixSearchEnabled = parseParam(params, NativeChatToolConfig.KEY_KIWIX_SEARCH_ENABLED, false)
        kiwixServerUrl = parseParam(params, NativeChatToolConfig.KEY_KIWIX_SERVER_URL, NativeChatToolConfig.DEFAULT_KIWIX_URL)
        kiwixMaxPages = parseParam(params, NativeChatToolConfig.KEY_KIWIX_MAX_PAGES, NativeChatToolConfig.DEFAULT_SEARCH_PAGES)
        kiwixMaxChars = parseParam(params, NativeChatToolConfig.KEY_KIWIX_MAX_CHARS, NativeChatToolConfig.DEFAULT_PAGE_CHARS)
        fetchUrlEnabled = parseParam(params, NativeChatToolConfig.KEY_FETCH_URL_ENABLED, false)
        fetchUrlMaxChars = parseParam(params, NativeChatToolConfig.KEY_FETCH_URL_MAX_CHARS, NativeChatToolConfig.DEFAULT_FETCH_CHARS)
        deepResearchEnabled = parseParam(params, NativeChatToolConfig.KEY_DEEP_RESEARCH_ENABLED, false)
        deepResearchImportIntoSelectedKbEnabled = parseParam(params, NativeChatToolConfig.KEY_DEEP_RESEARCH_IMPORT_SELECTED_KB_ENABLED, false)
        deepResearchSourceLimit = parseParam(params, NativeChatToolConfig.KEY_DEEP_RESEARCH_SOURCE_LIMIT, NativeChatToolConfig.DEFAULT_DEEP_RESEARCH_SOURCE_LIMIT)
        dateTimeEnabled = parseParam(params, NativeChatToolConfig.KEY_DATETIME_ENABLED, true)
        calculatorEnabled = parseParam(params, NativeChatToolConfig.KEY_CALCULATOR_ENABLED, true)
        noteToolsEnabled = parseParam(params, NativeChatToolConfig.KEY_NOTE_TOOLS_ENABLED, false)
        todoToolsEnabled = parseParam(params, NativeChatToolConfig.KEY_TODO_TOOLS_ENABLED, false)
        calendarToolsEnabled = parseParam(params, NativeChatToolConfig.KEY_CALENDAR_TOOLS_ENABLED, false)
        alarmToolsEnabled = parseParam(params, NativeChatToolConfig.KEY_ALARM_TOOLS_ENABLED, false)
        fileToolsEnabled = parseParam(params, NativeChatToolConfig.KEY_FILE_TOOLS_ENABLED, false)
        customToolsEnabled = parseParam(params, NativeChatToolConfig.KEY_CUSTOM_TOOLS_ENABLED, false)
        knowledgeBaseEnabled = parseParam(params, NativeChatToolConfig.KEY_KNOWLEDGE_BASE_ENABLED, false)
        knowledgeBaseAutoContextEnabled = parseParam(params, NativeChatToolConfig.KEY_KNOWLEDGE_AUTO_CONTEXT_ENABLED, false)
        selectedKnowledgeBaseIds = NativeChatToolConfig.fromApiParams(params).selectedKnowledgeBaseIds
        chatDocumentKnowledgeBaseId = NativeChatToolConfig.fromApiParams(params).chatDocumentKnowledgeBaseId
        knowledgeBaseMaxResults = parseParam(params, NativeChatToolConfig.KEY_KNOWLEDGE_MAX_RESULTS, NativeChatToolConfig.DEFAULT_KB_RESULTS)
        imageGenerationEnabled = parseParam(params, NativeChatToolConfig.KEY_IMAGE_GENERATION_ENABLED, false)
        imageIterationEnabled = parseParam(params, NativeChatToolConfig.KEY_IMAGE_ITERATION_ENABLED, false)
        backgroundRemovalEnabled = parseParam(params, NativeChatToolConfig.KEY_BGR_ENABLED, false)
        assistantTtsEnabled = parseParam(params, NativeChatToolConfig.KEY_ASSISTANT_TTS_ENABLED, false)
        assistantTtsLanguage = NativeChatToolConfig.fromApiParams(params).assistantTtsLanguage
        assistantTtsVoiceName = NativeChatToolConfig.fromApiParams(params).assistantTtsVoiceName.orEmpty()
        assistantTtsSpeed = NativeChatToolConfig.fromApiParams(params).assistantTtsSpeed
        assistantTtsSteps = NativeChatToolConfig.fromApiParams(params).assistantTtsTotalSteps
        callSilenceAfterSpeechSeconds = NativeChatToolConfig.fromApiParams(params).callSilenceAfterSpeechSeconds
        audioInputMode = NativeChatToolConfig.fromApiParams(params).audioInputMode
        whisperModelPath = NativeChatToolConfig.fromApiParams(params).whisperModelPath.orEmpty()
        whisperLanguage = NativeChatToolConfig.fromApiParams(params).whisperLanguage.orEmpty()
        videoInputMode = NativeChatToolConfig.fromApiParams(params).videoInputMode
        cardsEnabled = NativeChatToolConfig.fromApiParams(params).cardsEnabled
        callNoSpeechTimeoutSeconds = NativeChatToolConfig.fromApiParams(params).callNoSpeechTimeoutSeconds
        maxToolRounds = parseParam(params, NativeChatToolConfig.KEY_MAX_TOOL_ROUNDS, NativeChatToolConfig.DEFAULT_TOOL_ROUNDS)
        val imageParams = NativeChatToolConfig.fromApiParams(params).imageParams
        imageToolEngine = imageParams.engine
        imageToolOnnxEngine = imageParams.onnxEngine
        imageToolModel = imageParams.model.orEmpty()
        imageToolWidth = imageParams.width
        imageToolHeight = imageParams.height
        imageToolSteps = imageParams.steps
        imageToolCfg = imageParams.cfgScale
        imageToolSeed = imageParams.seed
        imageToolNegativePrompt = imageParams.negativePrompt
        imageToolBackend = imageParams.backend
        imageToolRuntimeThreads = imageParams.runtimeThreads
        imageToolGraphOpt = imageParams.graphOptimizationLevel
        imageToolUnetBackend = imageParams.unetBackendOverride
        imageToolVaeDecoderBackend = imageParams.vaeDecoderBackendOverride
        imageToolVaeEncoderBackend = imageParams.vaeEncoderBackendOverride
        imageToolIntraThreads = imageParams.intraOpThreads
        imageToolInterThreads = imageParams.interOpThreads
        imageToolExecutionMode = imageParams.executionMode
        imageToolMemoryPattern = imageParams.memoryPatternOptimization
        imageToolCpuArena = imageParams.cpuArenaAllocator
        imageToolNnapiCpuDisabled = imageParams.nnapiCpuDisabled
        imageToolNnapiFp16 = imageParams.nnapiUseFp16
        val sdParams = imageParams.sdParams
        imageToolSdModel = sdParams.model.orEmpty()
        imageToolSdVae = sdParams.vaePath.orEmpty()
        imageToolSdTae = sdParams.taePath.orEmpty()
        imageToolSdClipL = sdParams.clipLPath.orEmpty()
        imageToolSdClipG = sdParams.clipGPath.orEmpty()
        imageToolSdT5xxl = sdParams.t5xxlPath.orEmpty()
        imageToolSdLlm = sdParams.llmPath.orEmpty()
        imageToolSdLlmVision = sdParams.llmVisionPath.orEmpty()
        imageToolSdPhotoMaker = sdParams.photoMakerPath.orEmpty()
        imageToolSdWidth = sdParams.width
        imageToolSdHeight = sdParams.height
        imageToolSdSteps = sdParams.steps
        imageToolSdCfg = sdParams.cfgScale
        imageToolSdSampler = sdParams.sampler
        imageToolSdSeed = sdParams.seed
        imageToolSdNegativePrompt = sdParams.negativePrompt
        imageToolSdThreads = sdParams.threads
        imageToolSdFlowShift = sdParams.flowShift
        imageToolSdDiffusionFa = sdParams.diffusionFa
        imageToolSdMmap = sdParams.mmap
        imageToolSdVaeConvDirect = sdParams.vaeConvDirect
        imageToolSdQwenZeroCondT = sdParams.qwenImageZeroCondT
        imageToolSdChromaDisableDitMask = sdParams.chromaDisableDitMask
        val bgrParams = NativeChatToolConfig.fromApiParams(params).backgroundRemovalParams
        bgrToolModel = bgrParams.model.orEmpty()
        bgrToolBackend = bgrParams.backend
        bgrToolRuntimeThreads = bgrParams.runtimeThreads
        bgrToolGraphOpt = bgrParams.graphOptimizationLevel
        bgrToolAlphaThreshold = bgrParams.alphaThreshold
        bgrToolFeatherRadius = bgrParams.featherRadius
        bgrToolMaskSoftness = bgrParams.maskSoftness
        bgrToolMaskContrast = bgrParams.maskContrast
        bgrToolExportMask = bgrParams.exportMask
        bgrToolResizeBeforeProcessing = bgrParams.resizeBeforeProcessing
        bgrToolResizeMaxEdge = bgrParams.resizeMaxEdge
    }

    fun isSamplerAuto(field: LlamaSamplerField): Boolean = !samplerValues.containsKey(field)

    /** Present numeric keys become values; absent keys are Auto. Texts fall back to start values. */
    private fun loadSamplers(map: Map<String, Any?>) {
        samplerValues.clear()
        LlamaSamplerField.entries.forEach { field ->
            val value = (map[field.key] as? Number)?.toFloat()?.takeIf { it.isFinite() }
            if (value != null) samplerValues[field] = value
            samplerTexts[field] = formatSamplerText(value ?: field.startValue, field.integer)
        }
    }

    /** Every sampler back to Auto (keys omitted from requests) with neutral start texts. */
    fun resetSamplersToAuto() {
        loadSamplers(emptyMap())
        samplerErrorField = null
        samplerErrorMessage = null
    }

    /** Turns Auto on or off. Turning it off commits the field's text, or its start value if invalid. */
    fun setSamplerAuto(field: LlamaSamplerField, auto: Boolean, liteRt: Boolean) {
        if (auto) {
            samplerValues.remove(field)
            if (samplerErrorField == field) {
                samplerErrorField = null
                samplerErrorMessage = null
            }
            return
        }
        val text = samplerTexts[field].orEmpty()
        val parsed = LlamaChatSamplerValidation.parse(text, field, liteRt)
            ?: LlamaChatSamplerValidation.startValue(field, liteRt).also {
                samplerTexts[field] = formatSamplerText(it, field.integer)
            }
        samplerValues[field] = parsed
    }

    /** Picks one choice of a chip-based field (mirostat); null selects Auto. */
    fun setSamplerChoice(field: LlamaSamplerField, choice: Int?) {
        if (choice == null) {
            samplerValues.remove(field)
        } else {
            samplerValues[field] = choice.toFloat()
            samplerTexts[field] = choice.toString()
        }
    }

    /** First visible non-Auto sampler whose text does not validate, or null when saving is safe. */
    fun firstInvalidSampler(): LlamaSamplerField? = firstInvalidSamplerField(
        activeServerIsLiteRt,
        LlamaSamplerField.entries.associateWith { field ->
            if (isSamplerAuto(field)) null else samplerTexts[field].orEmpty()
        }
    )

    /** Validates a sampler text field and records an inline error; invalid text is never committed. */
    fun updateSamplerText(
        field: LlamaSamplerField,
        text: String,
        liteRt: Boolean,
        invalidNumber: String,
        invalidRangeFormat: String
    ) {
        samplerTexts[field] = text
        val value = LlamaChatSamplerValidation.parse(text, field, liteRt)
        samplerErrorField = field
        samplerErrorMessage = when {
            text.isBlank() -> invalidNumber
            !LlamaChatSamplerValidation.isNumeric(text) -> invalidNumber
            value == null -> formatLlamaChatString(
                invalidRangeFormat,
                LlamaChatSamplerValidation.rangeText(field, liteRt)
            )
            else -> null
        }
        if (value != null) {
            samplerErrorField = null
            samplerValues[field] = value
        }
    }

    /** Short summary of the basic samplers; "Auto" for fields left on Auto. */
    fun samplerSummary(auto: String): String = listOf(
        LlamaSamplerField.TEMPERATURE, LlamaSamplerField.TOP_P, LlamaSamplerField.TOP_K
    ).joinToString(" · ") { field ->
        samplerValues[field]?.let { formatSamplerText(it, field.integer) } ?: auto
    }

    /** The chat-level tool configuration as persisted in the chat's API params. */
    fun toToolConfig(
        nextToolsEnabled: Boolean = toolsEnabled,
        nextKnowledgeBaseEnabled: Boolean = knowledgeBaseEnabled,
        nextKnowledgeBaseAutoContextEnabled: Boolean = knowledgeBaseAutoContextEnabled,
        chatDocumentKnowledgeBaseIdOverride: Long? = chatDocumentKnowledgeBaseId
    ): NativeChatToolConfig = NativeChatToolConfig(
            toolsEnabled = nextToolsEnabled,
            webSearchEnabled = webSearchEnabled,
            webSearchMaxPages = webSearchMaxPages,
            webSearchMaxChars = webSearchMaxChars,
            kiwixSearchEnabled = kiwixSearchEnabled,
            kiwixServerUrl = kiwixServerUrl,
            kiwixMaxPages = kiwixMaxPages,
            kiwixMaxChars = kiwixMaxChars,
            fetchUrlEnabled = fetchUrlEnabled,
            fetchUrlMaxChars = fetchUrlMaxChars,
            deepResearchEnabled = deepResearchEnabled,
            deepResearchImportIntoSelectedKbEnabled = deepResearchImportIntoSelectedKbEnabled,
            deepResearchSourceLimit = deepResearchSourceLimit,
            dateTimeEnabled = dateTimeEnabled,
            calculatorEnabled = calculatorEnabled,
            noteToolsEnabled = noteToolsEnabled,
            todoToolsEnabled = todoToolsEnabled,
            calendarToolsEnabled = calendarToolsEnabled,
            alarmToolsEnabled = alarmToolsEnabled,
            fileToolsEnabled = fileToolsEnabled,
            customToolsEnabled = customToolsEnabled,
            knowledgeBaseEnabled = nextKnowledgeBaseEnabled,
            knowledgeBaseAutoContextEnabled = nextKnowledgeBaseAutoContextEnabled,
            selectedKnowledgeBaseIds = selectedKnowledgeBaseIds,
            chatDocumentKnowledgeBaseId = chatDocumentKnowledgeBaseIdOverride,
            knowledgeBaseMaxResults = knowledgeBaseMaxResults,
            imageGenerationEnabled = imageGenerationEnabled,
            imageIterationEnabled = imageIterationEnabled,
            backgroundRemovalEnabled = backgroundRemovalEnabled,
            assistantTtsEnabled = assistantTtsEnabled,
            assistantTtsLanguage = assistantTtsLanguage,
            assistantTtsVoiceName = assistantTtsVoiceName.takeIf { it.isNotBlank() },
            assistantTtsTotalSteps = assistantTtsSteps,
            assistantTtsSpeed = assistantTtsSpeed,
            callSilenceAfterSpeechSeconds = callSilenceAfterSpeechSeconds,
            audioInputMode = audioInputMode,
            whisperModelPath = whisperModelPath.takeIf { it.isNotBlank() },
            whisperLanguage = whisperLanguage.takeIf { it.isNotBlank() },
            videoInputMode = videoInputMode,
            callNoSpeechTimeoutSeconds = callNoSpeechTimeoutSeconds,
            imageParams = NativeChatImageToolParams(
                engine = imageToolEngine,
                onnxEngine = imageToolOnnxEngine,
                model = imageToolModel.takeIf { it.isNotBlank() },
                width = imageToolWidth,
                height = imageToolHeight,
                steps = imageToolSteps,
                cfgScale = imageToolCfg,
                seed = imageToolSeed,
                negativePrompt = imageToolNegativePrompt,
                backend = imageToolBackend,
                runtimeThreads = imageToolRuntimeThreads,
                graphOptimizationLevel = imageToolGraphOpt,
                unetBackendOverride = imageToolUnetBackend,
                vaeDecoderBackendOverride = imageToolVaeDecoderBackend,
                vaeEncoderBackendOverride = imageToolVaeEncoderBackend,
                intraOpThreads = imageToolIntraThreads,
                interOpThreads = imageToolInterThreads,
                executionMode = imageToolExecutionMode,
                memoryPatternOptimization = imageToolMemoryPattern,
                cpuArenaAllocator = imageToolCpuArena,
                nnapiCpuDisabled = imageToolNnapiCpuDisabled,
                nnapiUseFp16 = imageToolNnapiFp16,
                sdParams = NativeChatSdImageToolParams(
                    model = imageToolSdModel.takeIf { it.isNotBlank() },
                    vaePath = imageToolSdVae.takeIf { it.isNotBlank() },
                    taePath = imageToolSdTae.takeIf { it.isNotBlank() },
                    clipLPath = imageToolSdClipL.takeIf { it.isNotBlank() },
                    clipGPath = imageToolSdClipG.takeIf { it.isNotBlank() },
                    t5xxlPath = imageToolSdT5xxl.takeIf { it.isNotBlank() },
                    llmPath = imageToolSdLlm.takeIf { it.isNotBlank() },
                    llmVisionPath = imageToolSdLlmVision.takeIf { it.isNotBlank() },
                    photoMakerPath = imageToolSdPhotoMaker.takeIf { it.isNotBlank() },
                    width = imageToolSdWidth,
                    height = imageToolSdHeight,
                    steps = imageToolSdSteps,
                    cfgScale = imageToolSdCfg,
                    sampler = imageToolSdSampler,
                    seed = imageToolSdSeed,
                    negativePrompt = imageToolSdNegativePrompt,
                    threads = imageToolSdThreads,
                    flowShift = imageToolSdFlowShift,
                    diffusionFa = imageToolSdDiffusionFa,
                    mmap = imageToolSdMmap,
                    vaeConvDirect = imageToolSdVaeConvDirect,
                    qwenImageZeroCondT = imageToolSdQwenZeroCondT,
                    chromaDisableDitMask = imageToolSdChromaDisableDitMask
                )
            ),
            backgroundRemovalParams = NativeChatBackgroundRemovalToolParams(
                model = bgrToolModel.takeIf { it.isNotBlank() },
                backend = bgrToolBackend,
                runtimeThreads = bgrToolRuntimeThreads,
                graphOptimizationLevel = bgrToolGraphOpt,
                alphaThreshold = bgrToolAlphaThreshold,
                featherRadius = bgrToolFeatherRadius,
                maskSoftness = bgrToolMaskSoftness,
                maskContrast = bgrToolMaskContrast,
                exportMask = bgrToolExportMask,
                resizeBeforeProcessing = bgrToolResizeBeforeProcessing,
                resizeMaxEdge = bgrToolResizeMaxEdge
            ),
            maxToolRounds = maxToolRounds,
            cardsEnabled = cardsEnabled,
            deepSeekDelegationEnabled = delegation.enabled,
            deepSeekDelegationMode = delegation.mode
    )

    /**
     * JSON for the chat's API params from the current (always numerically valid) values. Invalid
     * sampler text never reaches the numeric fields, so this is safe to call on every change.
     */
    fun buildApiParamsJson(
        chatDocumentKnowledgeBaseIdOverride: Long? = chatDocumentKnowledgeBaseId,
        forceKnowledgeBaseTools: Boolean = false
    ): String {
        val liteRt = activeServerIsLiteRt
        val config = toToolConfig(
            nextToolsEnabled = toolsEnabled || forceKnowledgeBaseTools,
            nextKnowledgeBaseEnabled = knowledgeBaseEnabled || forceKnowledgeBaseTools,
            nextKnowledgeBaseAutoContextEnabled = knowledgeBaseAutoContextEnabled || forceKnowledgeBaseTools,
            chatDocumentKnowledgeBaseIdOverride = chatDocumentKnowledgeBaseIdOverride
        )
        val map = linkedMapOf<String, Any>()
        samplerParamEntries(liteRt, samplerValues).forEach { (key, value) -> map[key] = value }
        map[NATIVE_CHAT_PARAM_MAX_OUTPUT_TOKENS_ENABLED] = maxOutputTokensEnabled
        map[NATIVE_CHAT_PARAM_MAX_OUTPUT_TOKENS] = maxOutputTokens.coerceAtLeast(1)
        seedText.trim().toIntOrNull()?.let { map["seed"] = it }
        if (liteRt) {
            map[LITERT_PARAM_MTP_ENABLED] = liteRtMtpEnabled
            if (maxOutputTokensEnabled) {
                map[LITERT_PARAM_MAX_OUTPUT_TOKENS] = maxOutputTokens.coerceAtLeast(1)
            }
            map["enable_thinking"] = enableThinking
        } else {
            // enable_thinking stays a bool for every consumer; "Template default" is stored as true and the
            // request builders omit the kwarg when thinking_mode is "default".
            // Writers that only set enableThinking (the watch gateway, older call sites) must win over a stale mode.
            val mode = when {
                !enableThinking -> LlamaReasoning.THINKING_OFF
                thinkingMode == LlamaReasoning.THINKING_OFF -> LlamaReasoning.THINKING_ON
                else -> thinkingMode
            }
            map["enable_thinking"] = mode != LlamaReasoning.THINKING_OFF
            map[LlamaReasoning.PARAM_THINKING_MODE] = mode
            map[LlamaReasoning.PARAM_REASONING_EFFORT] = reasoningEffort
        }
        map.putAll(config.toParamMap())
        // Delegation keys last: KEY_ENABLED is shared with the tool config and must not be stale.
        map.putAll(delegation.toParamMap())
        map[NativeChatCompactionParams.KEY_AUTO_COMPACT] = autoCompactEnabled
        map[NativeChatCompactionParams.KEY_OVERFLOW_POLICY] = overflowPolicy.param
        return Gson().toJson(map)
    }

    /** Context size / system prompt written to the chat row for LiteRT (outside the API params). */
    fun liteRtContextForSave(): Int = liteRtMaxTokens.coerceIn(liteRtContextRange)

    fun liteRtSystemPromptForSave(): String? = liteRtSystemPrompt.trim().takeIf { it.isNotBlank() }

    fun liteRtBackendForSave(): String =
        if (liteRtAccelerator == LITERT_BACKEND_CPU) LITERT_BACKEND_CPU else LITERT_BACKEND_GPU
}
