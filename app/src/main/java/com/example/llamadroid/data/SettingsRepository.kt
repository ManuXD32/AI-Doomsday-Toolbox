package com.example.llamadroid.data

import android.annotation.SuppressLint
import androidx.core.content.edit
import android.content.Context
import android.content.SharedPreferences
import com.example.llamadroid.data.model.LITERT_BACKEND_AUTO
import com.example.llamadroid.service.LlamaReasoning
import com.example.llamadroid.data.model.normalizeLiteRtBackend
import com.example.llamadroid.data.db.AgentRuntimeProfile
import com.example.llamadroid.data.runtime.AgentRuntimeDispatchSettings
import com.example.llamadroid.data.runtime.AgentRuntimeGlobalOverride
import com.example.llamadroid.onnx.OnnxBackendOverride
import com.example.llamadroid.onnx.OnnxCatalogProvider
import com.example.llamadroid.onnx.OnnxExecutionMode
import com.example.llamadroid.onnx.OnnxGraphOptimizationLevel
import com.example.llamadroid.onnx.OnnxRuntimeBackend
import com.example.llamadroid.service.LlamaSpeculativeMode
import com.example.llamadroid.service.LlamaLoadMode
import com.example.llamadroid.service.LlamaLoraSpec
import com.example.llamadroid.service.LlamaVideoProfileLimits
import com.example.llamadroid.service.NativeLlamaVideoSupport
import com.example.llamadroid.service.ProcessController
import com.example.llamadroid.service.migrateLegacyLlamaManagedSettings
import com.example.llamadroid.service.AgentPromptComparisonStore
import com.example.llamadroid.service.AgentHarnessPolicy
import com.example.llamadroid.service.AgentHarnessPolicySpec
import com.example.llamadroid.service.AgentHarnessProfile
import com.example.llamadroid.service.WhisperOutputFormat
import com.example.llamadroid.service.WhisperVadAssetStore
import com.example.llamadroid.service.WhisperVadConfig
import com.example.llamadroid.tama.data.TamaPicGenDefaults
import com.example.llamadroid.util.AIConstants
import com.example.llamadroid.util.PromptUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * The app-level appearance mode. The stored value is intentionally stable so
 * future settings migrations can add modes without changing the public API.
 */
enum class AppThemeMode(val storageValue: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromStorage(value: String?): AppThemeMode = when (value?.trim()?.lowercase(Locale.ROOT)) {
            LIGHT.storageValue -> LIGHT
            DARK.storageValue -> DARK
            else -> SYSTEM
        }
    }
}

data class RemoteSummarySettingsSnapshot(
    val backend: String,
    val ollamaUrl: String,
    val llamaServerUrl: String,
    val llamaSwapUrl: String,
    val ollamaModel: String?,
    val llamaSwapModel: String?,
    val liteRtModelId: Long? = null,
    val liteRtBackend: String = LITERT_BACKEND_AUTO,
    val liteRtMtpEnabled: Boolean = false,
    val thinkingEnabled: Boolean,
    val llamaServerModelLabel: String?,
    val llamaServerContextTokens: Int,
    val llamaServerContextLabel: String?,
    val chunkContext: Int,
    val chunkMaxTokens: Int,
    val mergeContext: Int,
    val mergeMaxTokens: Int,
    val temperature: Float,
    val timeoutMinutes: Int,
    val targetLanguage: String,
    val summaryPrompt: String?,
    val mergePrompt: String?
)

data class PdfTranslationOptionsSnapshot(
    val usePageScreenshotContext: Boolean,
    val screenshotMaxSide: Int,
    val screenshotJpegQuality: Int,
    val textOnlyFallbackEnabled: Boolean,
    val qualityMode: PdfTranslationQualityMode,
    val ocrProvider: PdfOcrProvider,
    val bubbleGuidedOcrEnabled: Boolean,
    val llamaOcr: LlamaOcrSettingsSnapshot
)

enum class PdfTranslationQualityMode {
    BEST_QUALITY,
    BALANCED,
    FASTER
}

enum class PdfOcrProvider {
    ML_KIT,
    LLAMA_CPP_GGUF
}

enum class LlamaOcrPromptPreset(
    val label: String,
    val prompt: String,
    val recommendedFlags: String
) {
    UNLIMITED_OCR(
        label = "Unlimited-OCR",
        prompt = "document parsing.",
        recommendedFlags = "--chat-template deepseek-ocr --flash-attn off"
    ),
    GLM_OCR(
        label = "GLM-OCR",
        prompt = "Extract all text from this image. Preserve reading order and line breaks.",
        recommendedFlags = "--flash-attn off -fit off"
    ),
    DEEPSEEK_OCR(
        label = "DeepSeek-OCR",
        prompt = "<|grounding|>Convert the document to markdown.",
        recommendedFlags = "--chat-template deepseek-ocr --flash-attn off --no-warmup"
    ),
    HUNYUAN_OCR(
        label = "HunyuanOCR",
        prompt = "Recognize all readable text in this image. Preserve reading order and line breaks.",
        recommendedFlags = "--flash-attn off"
    ),
    PADDLEOCR_VL(
        label = "PaddleOCR-VL",
        prompt = "Extract all document text from the image. Return only OCR text.",
        recommendedFlags = "--flash-attn off"
    ),
    DOTS_OCR(
        label = "Dots.OCR",
        prompt = "Extract the text from this image. Keep line breaks and reading order.",
        recommendedFlags = "--flash-attn off"
    ),
    LIGHTON_OCR(
        label = "LightOnOCR",
        prompt = "OCR this page image. Return only the recognized text.",
        recommendedFlags = "--flash-attn off"
    ),
    QIANFAN_OCR(
        label = "Qianfan-OCR",
        prompt = "Recognize the text in this image. Preserve natural reading order.",
        recommendedFlags = "--flash-attn off"
    ),
    GENERIC_OCR(
        label = "Generic OCR",
        prompt = "OCR this image. Return only the recognized text in reading order.",
        recommendedFlags = "--flash-attn off"
    );

    companion object {
        fun fromName(value: String?): LlamaOcrPromptPreset =
            entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) } ?: UNLIMITED_OCR
    }
}

data class LlamaOcrSettingsSnapshot(
    val modelPath: String?,
    val mmprojPath: String?,
    val promptPreset: LlamaOcrPromptPreset,
    val customPrompt: String?,
    val contextSize: Int,
    val maxTokens: Int,
    val port: Int,
    val flashAttention: Boolean,
    val cacheRam: Int,
    val parallel: Int,
    val customFlags: String?,
    val commandTemplate: String?,
    val temporarilyReplaceRunningServer: Boolean
) {
    val prompt: String get() = customPrompt?.takeIf { it.isNotBlank() } ?: promptPreset.prompt
    val baseUrl: String get() = "http://127.0.0.1:$port"
}

/**
 * @param prefsName SharedPreferences file backing this instance. A non-default file is an isolated copy.
 * @param isProfileDraft true for a throwaway launch-profile draft (per-server editor): skips the
 *        legacy migrations, visual-style resolution and every reload of the app-wide shared theme
 *        flows, so building a draft can never disturb global state.
 */
class SettingsRepository(
    private val context: Context,
    prefsName: String = DEFAULT_PREFS_NAME,
    private val isProfileDraft: Boolean = false
) {
    private val prefs: SharedPreferences = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    val walkthrough: WalkthroughPreferences = WalkthroughPreferences(prefs)
    val llamaMoe: LlamaMoeSettings = LlamaMoeSettings(prefs) // MoE placement, lazy tables, caches (R38b)
    val llamaExtra: LlamaExtraSettings = LlamaExtraSettings(prefs) // log level, warmup, fit, NPU sessions (R42)
    @Suppress("unused")
    private val llamaManagedSettingsMigration = migrateLegacyLlamaManagedPreferences()
    @Suppress("unused")
    private val directAgentSettingsMigration = migrateDirectAgentSettingsPreferences()

    private fun migrateLegacyLlamaManagedPreferences() {
        if (isProfileDraft) return
        if (prefs.getInt(PREF_LLAMA_MANAGED_SCHEMA, 0) >= LLAMA_MANAGED_SCHEMA) return

        val configuredLoadMode = if (prefs.contains(PREF_LLAMA_LOAD_MODE)) {
            LlamaLoadMode.fromValue(prefs.getString(PREF_LLAMA_LOAD_MODE, null))
        } else if (prefs.getBoolean(PREF_LOW_MEMORY_MODE, false)) {
            LlamaLoadMode.NONE
        } else {
            // The packaged llama.cpp revision defaulted to mmap. Keep that
            // behavior for every existing or fresh profile until the user
            // explicitly selects Auto or another new mode.
            LlamaLoadMode.MMAP
        }
        val selectedLoras = if (prefs.contains(PREF_SELECTED_LLM_LORAS)) {
            decodeLlamaLoraSpecs(prefs.getString(PREF_SELECTED_LLM_LORAS, "[]"))
        } else {
            prefs.getString(PREF_SELECTED_LLM_LORA_PATH, null)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.let { listOf(LlamaLoraSpec(it)) }
                .orEmpty()
        }
        val controller = ProcessController()
        val migrated = migrateLegacyLlamaManagedSettings(
            args = controller.splitCommandLine(prefs.getString(PREF_CUSTOM_FLAGS, "").orEmpty()),
            configuredLoadMode = configuredLoadMode,
            selectedLoras = selectedLoras
        )
        val legacyPath = migrated.loras.firstOrNull()?.path
        prefs.edit()
            .putInt(PREF_LLAMA_MANAGED_SCHEMA, LLAMA_MANAGED_SCHEMA)
            .putString(PREF_LLAMA_LOAD_MODE, migrated.loadMode.value)
            .putBoolean(PREF_LOW_MEMORY_MODE, migrated.loadMode == LlamaLoadMode.NONE)
            .putString(PREF_SELECTED_LLM_LORAS, encodeLlamaLoraSpecs(migrated.loras))
            .putString(PREF_SELECTED_LLM_LORA_PATH, legacyPath)
            .putString(PREF_CUSTOM_FLAGS, controller.buildCommandString(migrated.filteredArgs))
            .commit()
    }

    /**
     * Freeze a versioned Direct-settings baseline without deleting historical
     * role preferences. Routing/model values are copied once from the former
     * Orchestrator while Direct tuning starts at the documented recommendations.
     */
    private fun migrateDirectAgentSettingsPreferences() {
        if (isProfileDraft) return
        if (prefs.getInt(PREF_AGENT_DIRECT_SETTINGS_SCHEMA, 0) >= AGENT_DIRECT_SETTINGS_SCHEMA) return
        prefs.edit().apply {
            if (!prefs.contains(PREF_AGENT_DIRECT_BACKEND)) {
                putString(
                    PREF_AGENT_DIRECT_BACKEND,
                    prefs.getString(PREF_AGENT_GLOBAL_OVERRIDE_BACKEND, null)
                        ?: prefs.getString("agent_backend", PDF_BACKEND_OLLAMA)
                )
            }
            if (!prefs.contains(PREF_AGENT_DIRECT_MODEL)) {
                (prefs.getString(PREF_AGENT_GLOBAL_OVERRIDE_MODEL, null)
                    ?: prefs.getString("agent_orchestrator_model", null))
                    ?.takeIf { it.isNotBlank() }
                    ?.let { putString(PREF_AGENT_DIRECT_MODEL, it) }
            }
            if (!prefs.contains(PREF_AGENT_DIRECT_ENDPOINT_CONFIG_ID) &&
                prefs.contains(PREF_AGENT_GLOBAL_OVERRIDE_ENDPOINT_CONFIG_ID)
            ) {
                putLong(
                    PREF_AGENT_DIRECT_ENDPOINT_CONFIG_ID,
                    prefs.getLong(PREF_AGENT_GLOBAL_OVERRIDE_ENDPOINT_CONFIG_ID, -1L)
                )
            }
            if (!prefs.contains(PREF_AGENT_DIRECT_MANAGED_SERVER_ID) &&
                prefs.contains(PREF_AGENT_GLOBAL_OVERRIDE_MANAGED_SERVER_ID)
            ) {
                putLong(
                    PREF_AGENT_DIRECT_MANAGED_SERVER_ID,
                    prefs.getLong(PREF_AGENT_GLOBAL_OVERRIDE_MANAGED_SERVER_ID, -1L)
                )
            }
            if (!prefs.contains(PREF_AGENT_DIRECT_LITERT_MODEL_ID)) {
                val liteRtModel = if (prefs.contains(PREF_AGENT_GLOBAL_OVERRIDE_LITERT_MODEL_ID)) {
                    prefs.getLong(PREF_AGENT_GLOBAL_OVERRIDE_LITERT_MODEL_ID, -1L)
                } else {
                    prefs.getLong("agent_litert_model_id", -1L)
                }
                if (liteRtModel > 0L) putLong(PREF_AGENT_DIRECT_LITERT_MODEL_ID, liteRtModel)
            }
            if (!prefs.contains(PREF_AGENT_DIRECT_LITERT_BACKEND)) {
                putString(
                    PREF_AGENT_DIRECT_LITERT_BACKEND,
                    prefs.getString(PREF_AGENT_GLOBAL_OVERRIDE_LITERT_BACKEND, null)
                        ?: prefs.getString("agent_litert_backend", "auto")
                )
            }
            if (!prefs.contains(PREF_AGENT_DIRECT_LITERT_MTP_ENABLED)) {
                putBoolean(
                    PREF_AGENT_DIRECT_LITERT_MTP_ENABLED,
                    prefs.getBoolean(PREF_AGENT_GLOBAL_OVERRIDE_LITERT_MTP_ENABLED, false)
                )
            }
            if (!prefs.contains(PREF_AGENT_DIRECT_CONTEXT_SIZE)) {
                putInt(PREF_AGENT_DIRECT_CONTEXT_SIZE, AgentHarnessPolicy.DIRECT_DEFAULT_CONTEXT_TOKENS)
            }
            if (!prefs.contains(PREF_AGENT_DIRECT_MAX_OUTPUT_TOKENS)) {
                putInt(PREF_AGENT_DIRECT_MAX_OUTPUT_TOKENS, AgentHarnessPolicy.BUILD_MAX_OUTPUT_TOKENS)
            }
            if (!prefs.contains(PREF_AGENT_DIRECT_THINKING_ENABLED)) {
                putBoolean(PREF_AGENT_DIRECT_THINKING_ENABLED, AgentHarnessPolicy.DIRECT_THINKING_ENABLED)
            }
            if (!prefs.contains(PREF_AGENT_DIRECT_VISION_ENABLED)) {
                putBoolean(PREF_AGENT_DIRECT_VISION_ENABLED, prefs.getBoolean("agent_orchestrator_vision_enabled", true))
            }
            putInt(PREF_AGENT_DIRECT_SETTINGS_SCHEMA, AGENT_DIRECT_SETTINGS_SCHEMA)
        }.commit()
    }

    private fun encodeLlamaLoraSpecs(loras: List<LlamaLoraSpec>): String =
        JSONArray().apply {
            loras.forEach { spec ->
                put(JSONObject().apply {
                    put("path", spec.path)
                    put("strength", spec.strength.toDouble())
                })
            }
        }.toString().replace("\\/", "/")

    private fun decodeLlamaLoraSpecs(value: String?): List<LlamaLoraSpec> = runCatching {
        val array = JSONArray(value ?: "[]")
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val path = item.optString("path").trim()
                val strength = item.optDouble("strength", 1.0).toFloat()
                if (path.isNotBlank() && strength.isFinite()) {
                    add(LlamaLoraSpec(path, strength))
                }
            }
        }
    }.getOrDefault(emptyList())

    init {
        if (!isProfileDraft) initSharedAppState()
    }

    private fun initSharedAppState() {
        // Defensive: Application.onCreate resolves this first, but widgets or tests
        // may build a repository without it. Idempotent once the key exists.
        AppVisualStyleSettings.ensureResolved(prefs)
        if (prefs.contains("model_storage_uri")) {
            prefs.edit().remove("model_storage_uri").apply()
        }
        // Appearance is process-wide because the activity and settings pages
        // each keep their own repository instance. The persisted values remain
        // the source of truth when a fresh repository is created.
        sharedThemeMode.value = AppThemeMode.fromStorage(
            prefs.getString(PREF_THEME_MODE, null)
        )
        sharedDynamicColor.value = prefs.getBoolean(PREF_DYNAMIC_COLOR, false)
        sharedVisualStyle.value = AppVisualStyle.fromStorage(
            prefs.getString(AppVisualStyleSettings.PREF_VISUAL_STYLE, null)
        )
        sharedPixelVariant.value = PixelThemeVariant.fromStorage(
            prefs.getString(AppVisualStyleSettings.PREF_PIXEL_VARIANT, null)
        )
        sharedPixelFontEnabled.value = prefs.getBoolean(AppVisualStyleSettings.PREF_PIXEL_FONT_ENABLED, false)
    }

    private inline fun <reified T : Enum<T>> enumPref(key: String, defaultValue: T): T {
        val stored = prefs.getString(key, defaultValue.name)
        return runCatching { enumValueOf<T>(stored ?: defaultValue.name) }.getOrDefault(defaultValue)
    }

    private fun optionalIntPref(key: String): Int? {
        if (!prefs.contains(key)) return null
        val value = prefs.getInt(key, 0)
        return value.takeIf { it > 0 }
    }

    private fun setOptionalIntPref(key: String, value: Int?) {
        prefs.edit().apply {
            if (value == null || value <= 0) {
                remove(key)
            } else {
                putInt(key, value)
            }
        }.apply()
    }

    private fun optionalLongPref(key: String, allowZero: Boolean = false): Long? {
        if (!prefs.contains(key)) return null
        return prefs.getLong(key, -1L).takeIf { if (allowZero) it >= 0L else it > 0L }
    }

    inner class RemoteSummarySettingsGroup(
        private val keyPrefix: String,
        private val defaultSummaryPrompt: String?,
        private val defaultMergePrompt: String?,
        private val defaultOllamaUrl: String = AIConstants.Urls.OLLAMA_DEFAULT,
        private val defaultLlamaServerUrl: String = PDF_LLAMA_SERVER_DEFAULT_URL,
        private val defaultLlamaSwapUrl: String = PDF_LLAMA_SWAP_DEFAULT_URL,
        private val fallbackChunkContextKey: String? = null,
        private val fallbackChunkMaxTokensKey: String? = null,
        private val fallbackTemperatureKey: String? = null,
        private val fallbackTimeoutKey: String? = null,
        private val fallbackThinkingEnabledKey: String? = null,
        private val fallbackSummaryPromptKey: String? = null,
        private val fallbackMergePromptKey: String? = null,
        private val fallbackTargetLanguageKey: String? = null,
        private val defaultTargetLanguage: String = DEFAULT_SUMMARY_TARGET_LANGUAGE
    ) {
        private fun stringFlow(suffix: String, default: String? = null, fallbackKey: String? = null): MutableStateFlow<String?> {
            val key = "${keyPrefix}_$suffix"
            val value = when {
                prefs.contains(key) -> prefs.getString(key, default)
                fallbackKey != null -> prefs.getString(fallbackKey, default)
                else -> prefs.getString(key, default)
            }
            return MutableStateFlow(value)
        }

        private fun intFlow(
            suffix: String,
            default: Int,
            range: IntRange,
            fallbackKey: String? = null
        ): MutableStateFlow<Int> {
            val key = "${keyPrefix}_$suffix"
            val value = when {
                prefs.contains(key) -> prefs.getInt(key, default)
                fallbackKey != null -> prefs.getInt(fallbackKey, default)
                else -> prefs.getInt(key, default)
            }.coerceIn(range)
            return MutableStateFlow(value)
        }

        private fun intMinOnlyFlow(
            suffix: String,
            default: Int,
            minValue: Int,
            fallbackKey: String? = null
        ): MutableStateFlow<Int> {
            val key = "${keyPrefix}_$suffix"
            val value = when {
                prefs.contains(key) -> prefs.getInt(key, default)
                fallbackKey != null -> prefs.getInt(fallbackKey, default)
                else -> prefs.getInt(key, default)
            }.coerceAtLeast(minValue)
            return MutableStateFlow(value)
        }

        private fun floatFlow(
            suffix: String,
            default: Float,
            min: Float,
            max: Float,
            fallbackKey: String? = null
        ): MutableStateFlow<Float> {
            val key = "${keyPrefix}_$suffix"
            val value = when {
                prefs.contains(key) -> prefs.getFloat(key, default)
                fallbackKey != null -> prefs.getFloat(fallbackKey, default)
                else -> prefs.getFloat(key, default)
            }.coerceIn(min, max)
            return MutableStateFlow(value)
        }

        private fun boolFlow(suffix: String, default: Boolean, fallbackKey: String? = null): MutableStateFlow<Boolean> {
            val key = "${keyPrefix}_$suffix"
            val value = when {
                prefs.contains(key) -> prefs.getBoolean(key, default)
                fallbackKey != null -> prefs.getBoolean(fallbackKey, default)
                else -> prefs.getBoolean(key, default)
            }
            return MutableStateFlow(value)
        }

        private fun putStringValue(suffix: String, value: String?) {
            prefs.edit().putString("${keyPrefix}_$suffix", value).apply()
        }

        private fun putIntValue(suffix: String, value: Int) {
            prefs.edit().putInt("${keyPrefix}_$suffix", value).apply()
        }

        private fun putFloatValue(suffix: String, value: Float) {
            prefs.edit().putFloat("${keyPrefix}_$suffix", value).apply()
        }

        private fun putBooleanValue(suffix: String, value: Boolean) {
            prefs.edit().putBoolean("${keyPrefix}_$suffix", value).apply()
        }

        private fun longFlow(suffix: String, default: Long = -1L): MutableStateFlow<Long> {
            val key = "${keyPrefix}_$suffix"
            return MutableStateFlow(prefs.getLong(key, default))
        }

        private fun putLongValue(suffix: String, value: Long?) {
            prefs.edit().apply {
                if (value == null || value <= 0L) {
                    remove("${keyPrefix}_$suffix")
                } else {
                    putLong("${keyPrefix}_$suffix", value)
                }
            }.apply()
        }

        private val _backend = stringFlow("backend", PDF_BACKEND_OLLAMA).let {
            MutableStateFlow(normalizeOllamaOrLlamaBackend(it.value))
        }
        val backend = _backend.asStateFlow()
        fun setBackend(value: String) {
            val normalized = normalizeOllamaOrLlamaBackend(value)
            putStringValue("backend", normalized)
            _backend.value = normalized
        }

        private val _ollamaUrl = stringFlow("ollama_url", defaultOllamaUrl).let {
            MutableStateFlow(it.value ?: defaultOllamaUrl)
        }
        val ollamaUrl = _ollamaUrl.asStateFlow()
        fun setOllamaUrl(value: String) {
            putStringValue("ollama_url", value)
            _ollamaUrl.value = value
        }

        private val _llamaServerUrl = stringFlow("llama_server_url", defaultLlamaServerUrl).let {
            MutableStateFlow(it.value ?: defaultLlamaServerUrl)
        }
        val llamaServerUrl = _llamaServerUrl.asStateFlow()
        fun setLlamaServerUrl(value: String) {
            putStringValue("llama_server_url", value)
            _llamaServerUrl.value = value
        }

        private val _llamaSwapUrl = stringFlow("llama_swap_url", defaultLlamaSwapUrl).let {
            MutableStateFlow(it.value ?: defaultLlamaSwapUrl)
        }
        val llamaSwapUrl = _llamaSwapUrl.asStateFlow()
        fun setLlamaSwapUrl(value: String) {
            putStringValue("llama_swap_url", value)
            _llamaSwapUrl.value = value
        }

        private val _ollamaModel = stringFlow("ollama_model")
        val ollamaModel = _ollamaModel.asStateFlow()
        fun setOllamaModel(value: String?) {
            putStringValue("ollama_model", value)
            _ollamaModel.value = value
        }

        private val _llamaSwapModel = stringFlow("llama_swap_model")
        val llamaSwapModel = _llamaSwapModel.asStateFlow()
        fun setLlamaSwapModel(value: String?) {
            putStringValue("llama_swap_model", value)
            _llamaSwapModel.value = value
        }

        private val _liteRtModelId = longFlow("litert_model_id")
        val liteRtModelId = _liteRtModelId.asStateFlow()
        fun setLiteRtModelId(value: Long?) {
            putLongValue("litert_model_id", value)
            _liteRtModelId.value = value?.takeIf { it > 0L } ?: -1L
        }

        private val _liteRtBackend = stringFlow("litert_backend", LITERT_BACKEND_AUTO).let {
            MutableStateFlow(normalizeLiteRtBackend(it.value))
        }
        val liteRtBackend = _liteRtBackend.asStateFlow()
        fun setLiteRtBackend(value: String) {
            val normalized = normalizeLiteRtBackend(value)
            putStringValue("litert_backend", normalized)
            _liteRtBackend.value = normalized
        }

        private val _liteRtMtpEnabled = boolFlow("litert_mtp_enabled", false)
        val liteRtMtpEnabled = _liteRtMtpEnabled.asStateFlow()
        fun setLiteRtMtpEnabled(value: Boolean) {
            putBooleanValue("litert_mtp_enabled", value)
            _liteRtMtpEnabled.value = value
        }

        private val _thinkingEnabled = boolFlow("thinking_enabled", false, fallbackThinkingEnabledKey)
        val thinkingEnabled = _thinkingEnabled.asStateFlow()
        fun setThinkingEnabled(value: Boolean) {
            putBooleanValue("thinking_enabled", value)
            _thinkingEnabled.value = value
        }

        private val _llamaServerModelLabel = stringFlow("llama_server_model_label")
        val llamaServerModelLabel = _llamaServerModelLabel.asStateFlow()
        fun setLlamaServerModelLabel(value: String?) {
            putStringValue("llama_server_model_label", value)
            _llamaServerModelLabel.value = value
        }

        private val _llamaServerContextTokens = intFlow("llama_server_context_tokens", -1, -1..SUMMARY_CONTEXT_RANGE.last)
        val llamaServerContextTokens = _llamaServerContextTokens.asStateFlow()
        fun setLlamaServerContextTokens(value: Int?) {
            val normalized = value ?: -1
            putIntValue("llama_server_context_tokens", normalized)
            _llamaServerContextTokens.value = normalized
        }

        private val _llamaServerContextLabel = stringFlow("llama_server_context_label")
        val llamaServerContextLabel = _llamaServerContextLabel.asStateFlow()
        fun setLlamaServerContextLabel(value: String?) {
            putStringValue("llama_server_context_label", value)
            _llamaServerContextLabel.value = value
        }

        private val _chunkContext = intMinOnlyFlow(
            suffix = "chunk_context",
            default = AIConstants.Defaults.CONTEXT_SIZE_PDF,
            minValue = SUMMARY_CONTEXT_MIN,
            fallbackKey = fallbackChunkContextKey
        )
        val chunkContext = _chunkContext.asStateFlow()
        fun setChunkContext(value: Int) {
            val clamped = value.coerceAtLeast(SUMMARY_CONTEXT_MIN)
            putIntValue("chunk_context", clamped)
            _chunkContext.value = clamped
        }

        private val _chunkMaxTokens = intMinOnlyFlow(
            suffix = "chunk_max_tokens",
            default = AIConstants.Defaults.MAX_TOKENS_PDF,
            minValue = SUMMARY_MAX_TOKENS_MIN,
            fallbackKey = fallbackChunkMaxTokensKey
        )
        val chunkMaxTokens = _chunkMaxTokens.asStateFlow()
        fun setChunkMaxTokens(value: Int) {
            val clamped = value.coerceAtLeast(SUMMARY_MAX_TOKENS_MIN)
            putIntValue("chunk_max_tokens", clamped)
            _chunkMaxTokens.value = clamped
        }

        private val _mergeContext = intMinOnlyFlow(
            suffix = "merge_context",
            default = _chunkContext.value,
            minValue = SUMMARY_CONTEXT_MIN
        )
        val mergeContext = _mergeContext.asStateFlow()
        fun setMergeContext(value: Int) {
            val clamped = value.coerceAtLeast(SUMMARY_CONTEXT_MIN)
            putIntValue("merge_context", clamped)
            _mergeContext.value = clamped
        }

        private val _mergeMaxTokens = intMinOnlyFlow(
            suffix = "merge_max_tokens",
            default = _chunkMaxTokens.value,
            minValue = SUMMARY_MAX_TOKENS_MIN
        )
        val mergeMaxTokens = _mergeMaxTokens.asStateFlow()
        fun setMergeMaxTokens(value: Int) {
            val clamped = value.coerceAtLeast(SUMMARY_MAX_TOKENS_MIN)
            putIntValue("merge_max_tokens", clamped)
            _mergeMaxTokens.value = clamped
        }

        private val _temperature = floatFlow(
            suffix = "temperature",
            default = AIConstants.Defaults.TEMPERATURE_PDF,
            min = SUMMARY_TEMPERATURE_MIN,
            max = SUMMARY_TEMPERATURE_MAX,
            fallbackKey = fallbackTemperatureKey
        )
        val temperature = _temperature.asStateFlow()
        fun setTemperature(value: Float) {
            val clamped = value.coerceIn(SUMMARY_TEMPERATURE_MIN, SUMMARY_TEMPERATURE_MAX)
            putFloatValue("temperature", clamped)
            _temperature.value = clamped
        }

        private val _timeoutMinutes = intFlow(
            suffix = "timeout_minutes",
            default = SUMMARY_TIMEOUT_DISABLED,
            range = SUMMARY_TIMEOUT_MINUTES_RANGE,
            fallbackKey = fallbackTimeoutKey
        )
        val timeoutMinutes = _timeoutMinutes.asStateFlow()
        fun setTimeoutMinutes(value: Int) {
            val clamped = value.coerceIn(SUMMARY_TIMEOUT_MINUTES_RANGE)
            putIntValue("timeout_minutes", clamped)
            _timeoutMinutes.value = clamped
        }

        private val _targetLanguage = stringFlow(
            suffix = "target_language",
            default = defaultTargetLanguage,
            fallbackKey = fallbackTargetLanguageKey
        ).let { MutableStateFlow((it.value ?: defaultTargetLanguage).ifBlank { defaultTargetLanguage }) }
        val targetLanguage = _targetLanguage.asStateFlow()
        fun setTargetLanguage(value: String) {
            val normalized = value.ifBlank { defaultTargetLanguage }
            putStringValue("target_language", normalized)
            _targetLanguage.value = normalized
        }

        private val _summaryPrompt = stringFlow("prompt", defaultSummaryPrompt, fallbackSummaryPromptKey)
        val summaryPrompt = _summaryPrompt.asStateFlow()
        fun setSummaryPrompt(value: String?) {
            putStringValue("prompt", value)
            _summaryPrompt.value = value
        }

        private val _mergePrompt = stringFlow("merge_prompt", defaultMergePrompt, fallbackMergePromptKey)
        val mergePrompt = _mergePrompt.asStateFlow()
        fun setMergePrompt(value: String?) {
            putStringValue("merge_prompt", value)
            _mergePrompt.value = value
        }

        fun snapshot(): RemoteSummarySettingsSnapshot {
            return RemoteSummarySettingsSnapshot(
                backend = backend.value,
                ollamaUrl = ollamaUrl.value,
                llamaServerUrl = llamaServerUrl.value,
                llamaSwapUrl = llamaSwapUrl.value,
                ollamaModel = ollamaModel.value,
                llamaSwapModel = llamaSwapModel.value,
                liteRtModelId = liteRtModelId.value.takeIf { it > 0L },
                liteRtBackend = liteRtBackend.value,
                liteRtMtpEnabled = liteRtMtpEnabled.value,
                thinkingEnabled = thinkingEnabled.value,
                llamaServerModelLabel = llamaServerModelLabel.value,
                llamaServerContextTokens = llamaServerContextTokens.value,
                llamaServerContextLabel = llamaServerContextLabel.value,
                chunkContext = chunkContext.value,
                chunkMaxTokens = chunkMaxTokens.value,
                mergeContext = mergeContext.value,
                mergeMaxTokens = mergeMaxTokens.value,
                temperature = temperature.value,
                timeoutMinutes = timeoutMinutes.value,
                targetLanguage = targetLanguage.value,
                summaryPrompt = summaryPrompt.value ?: defaultSummaryPrompt,
                mergePrompt = mergePrompt.value ?: defaultMergePrompt
            )
        }

        fun applySnapshot(value: RemoteSummarySettingsSnapshot) {
            setBackend(value.backend)
            setOllamaUrl(value.ollamaUrl)
            setLlamaServerUrl(value.llamaServerUrl)
            setLlamaSwapUrl(value.llamaSwapUrl)
            setOllamaModel(value.ollamaModel)
            setLlamaSwapModel(value.llamaSwapModel)
            setLiteRtModelId(value.liteRtModelId)
            setLiteRtBackend(value.liteRtBackend)
            setLiteRtMtpEnabled(value.liteRtMtpEnabled)
            setThinkingEnabled(value.thinkingEnabled)
            setLlamaServerModelLabel(value.llamaServerModelLabel)
            setLlamaServerContextTokens(value.llamaServerContextTokens.takeIf { it > 0 })
            setLlamaServerContextLabel(value.llamaServerContextLabel)
            setChunkContext(value.chunkContext)
            setChunkMaxTokens(value.chunkMaxTokens)
            setMergeContext(value.mergeContext)
            setMergeMaxTokens(value.mergeMaxTokens)
            setTemperature(value.temperature)
            setTimeoutMinutes(value.timeoutMinutes)
            setTargetLanguage(value.targetLanguage)
            setSummaryPrompt(value.summaryPrompt)
            setMergePrompt(value.mergePrompt)
        }
    }
    
    // Selected LLM Model Path
    private val _selectedModelPath = MutableStateFlow(prefs.getString("selected_model_path", null))
    val selectedModelPath = _selectedModelPath.asStateFlow()
    
    fun setSelectedModelPath(path: String?) {
        prefs.edit().putString("selected_model_path", path).apply()
        _selectedModelPath.value = path
    }

    private val _selectedLlmLoras = MutableStateFlow(
        decodeLlamaLoraSpecs(prefs.getString(PREF_SELECTED_LLM_LORAS, "[]"))
    )
    val selectedLlmLoras = _selectedLlmLoras.asStateFlow()

    private val _selectedLlmLoraPath = MutableStateFlow(
        _selectedLlmLoras.value.firstOrNull()?.path
            ?: prefs.getString(PREF_SELECTED_LLM_LORA_PATH, null)
    )
    val selectedLlmLoraPath = _selectedLlmLoraPath.asStateFlow()

    /** Legacy single-adapter setter retained for older call sites. */
    fun setSelectedLlmLoraPath(path: String?) {
        val normalized = path?.trim()?.takeIf { it.isNotBlank() }
        setSelectedLlmLoras(normalized?.let { listOf(LlamaLoraSpec(it)) }.orEmpty())
    }

    fun setSelectedLlmLoras(loras: List<LlamaLoraSpec>) {
        val normalized = loras.mapNotNull { spec ->
            val path = spec.path.trim()
            spec.takeIf { path.isNotBlank() && spec.strength.isFinite() }
                ?.copy(path = path)
        }
        val legacyPath = normalized.firstOrNull()?.path
        prefs.edit()
            .putString(PREF_SELECTED_LLM_LORAS, encodeLlamaLoraSpecs(normalized))
            .putString(PREF_SELECTED_LLM_LORA_PATH, legacyPath)
            .apply()
        _selectedLlmLoras.value = normalized
        _selectedLlmLoraPath.value = legacyPath
    }
    
    // Selected Embedding Model Path
    private val _selectedEmbeddingModelPath = MutableStateFlow(prefs.getString("selected_embedding_model_path", null))
    val selectedEmbeddingModelPath = _selectedEmbeddingModelPath.asStateFlow()
    
    fun setSelectedEmbeddingModelPath(path: String?) {
        prefs.edit().putString("selected_embedding_model_path", path).apply()
        _selectedEmbeddingModelPath.value = path
    }

    private val _knowledgeBaseChunkSize = MutableStateFlow(
        normalizeKnowledgeBaseChunkSize(
            prefs.getInt("knowledge_base_chunk_size", KB_DEFAULT_CHUNK_SIZE)
        )
    )
    val knowledgeBaseChunkSize = _knowledgeBaseChunkSize.asStateFlow()

    fun setKnowledgeBaseChunkSize(size: Int) {
        val normalized = normalizeKnowledgeBaseChunkSize(size)
        prefs.edit().putInt("knowledge_base_chunk_size", normalized).apply()
        _knowledgeBaseChunkSize.value = normalized
    }

    private val _knowledgeEmbeddingBatchSize = MutableStateFlow(
        normalizeKnowledgeEmbeddingBatchSize(
            prefs.getInt(
                "knowledge_embedding_batch_size",
                knowledgeEmbeddingBatchSizeForChunkSize(_knowledgeBaseChunkSize.value)
            )
        )
    )
    val knowledgeEmbeddingBatchSize = _knowledgeEmbeddingBatchSize.asStateFlow()

    fun setKnowledgeEmbeddingBatchSize(size: Int) {
        val normalized = normalizeKnowledgeEmbeddingBatchSize(size)
        prefs.edit().putInt("knowledge_embedding_batch_size", normalized).apply()
        _knowledgeEmbeddingBatchSize.value = normalized
    }

    private val _knowledgeEmbeddingThreads = MutableStateFlow(
        normalizeKnowledgeEmbeddingThreads(
            prefs.getInt("knowledge_embedding_threads", KB_DEFAULT_EMBED_THREADS)
        )
    )
    val knowledgeEmbeddingThreads = _knowledgeEmbeddingThreads.asStateFlow()

    fun setKnowledgeEmbeddingThreads(count: Int) {
        val normalized = normalizeKnowledgeEmbeddingThreads(count)
        prefs.edit().putInt("knowledge_embedding_threads", normalized).apply()
        _knowledgeEmbeddingThreads.value = normalized
    }

    private val _knowledgeEmbeddingNetworkVisible = MutableStateFlow(
        prefs.getBoolean("knowledge_embedding_network_visible", false)
    )
    val knowledgeEmbeddingNetworkVisible = _knowledgeEmbeddingNetworkVisible.asStateFlow()

    fun setKnowledgeEmbeddingNetworkVisible(enabled: Boolean) {
        prefs.edit().putBoolean("knowledge_embedding_network_visible", enabled).apply()
        _knowledgeEmbeddingNetworkVisible.value = enabled
    }

    private val _knowledgeEmbeddingBackend = MutableStateFlow(
        normalizeKnowledgeEmbeddingBackend(
            prefs.getString("knowledge_embedding_backend", KB_EMBED_BACKEND_LOCAL)
        )
    )
    val knowledgeEmbeddingBackend = _knowledgeEmbeddingBackend.asStateFlow()

    fun setKnowledgeEmbeddingBackend(backend: String) {
        val normalized = normalizeKnowledgeEmbeddingBackend(backend)
        prefs.edit().putString("knowledge_embedding_backend", normalized).apply()
        _knowledgeEmbeddingBackend.value = normalized
    }

    private val _knowledgeEmbeddingLlamaServerUrl = MutableStateFlow(
        prefs.getString("knowledge_embedding_llama_server_url", "http://127.0.0.1:8081")
            ?: "http://127.0.0.1:8081"
    )
    val knowledgeEmbeddingLlamaServerUrl = _knowledgeEmbeddingLlamaServerUrl.asStateFlow()

    fun setKnowledgeEmbeddingLlamaServerUrl(url: String) {
        prefs.edit().putString("knowledge_embedding_llama_server_url", url).apply()
        _knowledgeEmbeddingLlamaServerUrl.value = url
    }

    private val _knowledgeEmbeddingOllamaUrl = MutableStateFlow(
        prefs.getString("knowledge_embedding_ollama_url", AIConstants.Urls.OLLAMA_DEFAULT)
            ?: AIConstants.Urls.OLLAMA_DEFAULT
    )
    val knowledgeEmbeddingOllamaUrl = _knowledgeEmbeddingOllamaUrl.asStateFlow()

    fun setKnowledgeEmbeddingOllamaUrl(url: String) {
        prefs.edit().putString("knowledge_embedding_ollama_url", url).apply()
        _knowledgeEmbeddingOllamaUrl.value = url
    }

    private val _knowledgeEmbeddingOllamaModel = MutableStateFlow(
        prefs.getString("knowledge_embedding_ollama_model", null)
    )
    val knowledgeEmbeddingOllamaModel = _knowledgeEmbeddingOllamaModel.asStateFlow()

    fun setKnowledgeEmbeddingOllamaModel(model: String?) {
        prefs.edit().putString("knowledge_embedding_ollama_model", model).apply()
        _knowledgeEmbeddingOllamaModel.value = model
    }

    private val _knowledgeEmbeddingLiteRtModelId = MutableStateFlow(
        prefs.getLong("knowledge_embedding_litert_model_id", -1L)
    )
    val knowledgeEmbeddingLiteRtModelId = _knowledgeEmbeddingLiteRtModelId.asStateFlow()

    private val _knowledgeEmbeddingLiteRtModelLabel = MutableStateFlow(
        prefs.getString("knowledge_embedding_litert_model_label", null)
    )
    val knowledgeEmbeddingLiteRtModelLabel = _knowledgeEmbeddingLiteRtModelLabel.asStateFlow()

    fun setKnowledgeEmbeddingLiteRtModelId(modelId: Long?, modelLabel: String? = null) {
        prefs.edit().apply {
            if (modelId == null || modelId <= 0L) {
                remove("knowledge_embedding_litert_model_id")
                remove("knowledge_embedding_litert_model_label")
            } else {
                putLong("knowledge_embedding_litert_model_id", modelId)
                putString("knowledge_embedding_litert_model_label", modelLabel?.trim()?.takeIf { it.isNotEmpty() })
            }
        }.apply()
        _knowledgeEmbeddingLiteRtModelId.value = modelId?.takeIf { it > 0L } ?: -1L
        _knowledgeEmbeddingLiteRtModelLabel.value =
            modelLabel?.trim()?.takeIf { modelId != null && modelId > 0L && it.isNotEmpty() }
    }

    private val _knowledgeEmbeddingLlamaSwapUrl = MutableStateFlow(
        prefs.getString("knowledge_embedding_llama_swap_url", PDF_LLAMA_SWAP_DEFAULT_URL)
            ?: PDF_LLAMA_SWAP_DEFAULT_URL
    )
    val knowledgeEmbeddingLlamaSwapUrl = _knowledgeEmbeddingLlamaSwapUrl.asStateFlow()

    fun setKnowledgeEmbeddingLlamaSwapUrl(url: String) {
        prefs.edit().putString("knowledge_embedding_llama_swap_url", url).apply()
        _knowledgeEmbeddingLlamaSwapUrl.value = url
    }

    private val _knowledgeEmbeddingLlamaSwapModel = MutableStateFlow(
        prefs.getString("knowledge_embedding_llama_swap_model", null)
    )
    val knowledgeEmbeddingLlamaSwapModel = _knowledgeEmbeddingLlamaSwapModel.asStateFlow()

    fun setKnowledgeEmbeddingLlamaSwapModel(model: String?) {
        prefs.edit().putString("knowledge_embedding_llama_swap_model", model).apply()
        _knowledgeEmbeddingLlamaSwapModel.value = model
    }

    private val _llmAccelerationMode = MutableStateFlow(
        normalizeAccelerationMode(prefs.getString("llm_acceleration_mode", ACCELERATION_AUTO))
    )
    val llmAccelerationMode = _llmAccelerationMode.asStateFlow()

    fun setLlmAccelerationMode(mode: String) {
        val normalized = normalizeAccelerationMode(mode)
        prefs.edit().putString("llm_acceleration_mode", normalized).apply()
        _llmAccelerationMode.value = normalized
    }

    private val _stableDiffusionAccelerationMode = MutableStateFlow(
        normalizeStableDiffusionAccelerationMode(
            prefs.getString("stable_diffusion_acceleration_mode", ACCELERATION_AUTO)
        )
    )
    val stableDiffusionAccelerationMode = _stableDiffusionAccelerationMode.asStateFlow()

    fun setStableDiffusionAccelerationMode(mode: String) {
        val normalized = normalizeStableDiffusionAccelerationMode(mode)
        prefs.edit().putString("stable_diffusion_acceleration_mode", normalized).apply()
        _stableDiffusionAccelerationMode.value = normalized
    }

    private val _llmNativeBinarySelection = MutableStateFlow(
        normalizeLlmNativeBinarySelection(
            prefs.getString(
                "llm_native_binary_selection",
                legacyLlmBinarySelectionDefault(prefs.getString("llm_acceleration_mode", ACCELERATION_AUTO))
            )
        )
    )
    val llmNativeBinarySelection = _llmNativeBinarySelection.asStateFlow()

    fun setLlmNativeBinarySelection(selection: String) {
        val normalized = normalizeLlmNativeBinarySelection(selection)
        prefs.edit().putString("llm_native_binary_selection", normalized).apply()
        _llmNativeBinarySelection.value = normalized
    }

    private val _stableDiffusionNativeBinarySelection = MutableStateFlow(
        normalizeStableDiffusionNativeBinarySelection(
            prefs.getString(
                "stable_diffusion_native_binary_selection",
                legacyStableDiffusionBinarySelectionDefault(
                    prefs.getString("stable_diffusion_acceleration_mode", ACCELERATION_AUTO)
                )
            )
        )
    )
    val stableDiffusionNativeBinarySelection = _stableDiffusionNativeBinarySelection.asStateFlow()

    fun setStableDiffusionNativeBinarySelection(selection: String) {
        val normalized = normalizeStableDiffusionNativeBinarySelection(selection)
        prefs.edit().putString("stable_diffusion_native_binary_selection", normalized).apply()
        _stableDiffusionNativeBinarySelection.value = normalized
    }
    
    // Context Size
    private val _contextSize = MutableStateFlow(prefs.getInt("context_size", AIConstants.Defaults.CONTEXT_SIZE_LLM))
    val contextSize = _contextSize.asStateFlow()
    
    fun setContextSize(size: Int) {
        prefs.edit().putInt("context_size", size).apply()
        _contextSize.value = size
    }
    
    // Threads
    private val _threads = MutableStateFlow(prefs.getInt("threads", 4))
    val threads = _threads.asStateFlow()
    
    fun setThreads(count: Int) {
        prefs.edit().putInt("threads", count).apply()
        _threads.value = count
    }
    
    // Temperature
    // Launch temperature for llama-server; a negative value (-1) means Auto (no --temp flag).
    private val _temperature = MutableStateFlow(prefs.getFloat("temperature", -1f))
    val temperature = _temperature.asStateFlow()
    
    fun setTemperature(temp: Float) {
        prefs.edit().putFloat("temperature", temp).apply()
        _temperature.value = temp
    }

    // Keep the model's reasoning in history (llama.cpp --reasoning-preserve); on by default.
    private val _llamaReasoningPreserve = MutableStateFlow(prefs.getBoolean("llama_reasoning_preserve", true))
    val llamaReasoningPreserve = _llamaReasoningPreserve.asStateFlow()

    fun setLlamaReasoningPreserve(enabled: Boolean) {
        prefs.edit { putBoolean("llama_reasoning_preserve", enabled) }
        _llamaReasoningPreserve.value = enabled
    }

    // Server `--reasoning` (auto/on/off) and `--reasoning-effort`; "auto"/"default" emit no flag.
    private val _llamaReasoningMode = MutableStateFlow(
        LlamaReasoning.normalizeMode(prefs.getString("llama_reasoning_mode", null))
    )
    val llamaReasoningMode = _llamaReasoningMode.asStateFlow()

    fun setLlamaReasoningMode(mode: String) {
        val value = LlamaReasoning.normalizeMode(mode)
        prefs.edit { putString("llama_reasoning_mode", value) }
        _llamaReasoningMode.value = value
    }

    private val _llamaReasoningEffort = MutableStateFlow(
        LlamaReasoning.normalizeEffort(prefs.getString("llama_reasoning_effort", null))
    )
    val llamaReasoningEffort = _llamaReasoningEffort.asStateFlow()

    fun setLlamaReasoningEffort(effort: String) {
        val value = LlamaReasoning.normalizeEffort(effort)
        prefs.edit { putString("llama_reasoning_effort", value) }
        _llamaReasoningEffort.value = value
    }

    // Auto Mode (Auto-approve plans and file writes)
    private val _autoMode = MutableStateFlow(prefs.getBoolean("agent_auto_mode", false))
    val autoMode = _autoMode.asStateFlow()

    fun setAutoMode(enabled: Boolean) {
        prefs.edit().putBoolean("agent_auto_mode", enabled).apply()
        _autoMode.value = enabled
    }


    // Optional approval gate for read-only Plan-mode specialist delegation.
    private val _agentPlanReadOnlyDelegationApprovalRequired = MutableStateFlow(
        prefs.getBoolean("agent_plan_read_only_delegation_approval_required", false)
    )
    val agentPlanReadOnlyDelegationApprovalRequired =
        _agentPlanReadOnlyDelegationApprovalRequired.asStateFlow()
    fun setAgentPlanReadOnlyDelegationApprovalRequired(required: Boolean) {
        prefs.edit()
            .putBoolean("agent_plan_read_only_delegation_approval_required", required)
            .apply()
        _agentPlanReadOnlyDelegationApprovalRequired.value = required
    }
    
    // Command Auto-Accept (Auto-approve run_command specifically)
    private val _commandAutoAccept = MutableStateFlow(prefs.getBoolean("agent_command_auto_accept", false))
    val commandAutoAccept = _commandAutoAccept.asStateFlow()
    
    fun setCommandAutoAccept(enabled: Boolean) {
        prefs.edit().putBoolean("agent_command_auto_accept", enabled).apply()
        _commandAutoAccept.value = enabled
    }
    
    // Agent backend: "ollama", "llama-server", or "llama-swap"
    private val _agentBackend = MutableStateFlow(normalizeOllamaOrLlamaBackend(prefs.getString("agent_backend", PDF_BACKEND_OLLAMA)))
    val agentBackend = _agentBackend.asStateFlow()
    fun setAgentBackend(backend: String) {
        val normalized = normalizeOllamaOrLlamaBackend(backend)
        prefs.edit().putString("agent_backend", normalized).apply()
        _agentBackend.value = normalized
    }
    
    // llama-server URL (used when backend is "llama-server")
    private val _llamaServerUrl = MutableStateFlow(prefs.getString("llama_server_url", "http://localhost:8080") ?: "http://localhost:8080")
    val llamaServerUrl = _llamaServerUrl.asStateFlow()
    fun setLlamaServerUrl(url: String) {
        prefs.edit().putString("llama_server_url", url).apply()
        _llamaServerUrl.value = url
    }

    // llama-swap URL (used when backend is "llama-swap")
    private val _agentLlamaSwapUrl = MutableStateFlow(
        prefs.getString("agent_llama_swap_url", PDF_LLAMA_SWAP_DEFAULT_URL) ?: PDF_LLAMA_SWAP_DEFAULT_URL
    )
    val agentLlamaSwapUrl = _agentLlamaSwapUrl.asStateFlow()
    fun setAgentLlamaSwapUrl(url: String) {
        prefs.edit().putString("agent_llama_swap_url", url).apply()
        _agentLlamaSwapUrl.value = url
    }

    // Last known llama-server metadata for the agent runtime UI
    private val _agentLlamaServerModelLabel = MutableStateFlow(prefs.getString("agent_llama_server_model_label", null))
    val agentLlamaServerModelLabel = _agentLlamaServerModelLabel.asStateFlow()
    fun setAgentLlamaServerModelLabel(value: String?) {
        prefs.edit().putString("agent_llama_server_model_label", value).apply()
        _agentLlamaServerModelLabel.value = value
    }

    private val _agentLlamaServerContextTokens = MutableStateFlow(prefs.getInt("agent_llama_server_context_tokens", -1))
    val agentLlamaServerContextTokens = _agentLlamaServerContextTokens.asStateFlow()
    fun setAgentLlamaServerContextTokens(value: Int?) {
        val normalized = value ?: -1
        prefs.edit().putInt("agent_llama_server_context_tokens", normalized).apply()
        _agentLlamaServerContextTokens.value = normalized
    }

    private val _agentLlamaServerContextLabel = MutableStateFlow(prefs.getString("agent_llama_server_context_label", null))
    val agentLlamaServerContextLabel = _agentLlamaServerContextLabel.asStateFlow()
    fun setAgentLlamaServerContextLabel(value: String?) {
        prefs.edit().putString("agent_llama_server_context_label", value).apply()
        _agentLlamaServerContextLabel.value = value
    }

    private val _agentLiteRtModelId = MutableStateFlow(prefs.getLong("agent_litert_model_id", -1L))
    val agentLiteRtModelId = _agentLiteRtModelId.asStateFlow()
    fun setAgentLiteRtModelId(modelId: Long?) {
        prefs.edit().apply {
            if (modelId == null || modelId <= 0L) remove("agent_litert_model_id") else putLong("agent_litert_model_id", modelId)
        }.apply()
        _agentLiteRtModelId.value = modelId?.takeIf { it > 0L } ?: -1L
    }

    private val _agentLiteRtBackend = MutableStateFlow(normalizeLiteRtBackend(prefs.getString("agent_litert_backend", LITERT_BACKEND_AUTO)))
    val agentLiteRtBackend = _agentLiteRtBackend.asStateFlow()
    fun setAgentLiteRtBackend(backend: String) {
        val normalized = normalizeLiteRtBackend(backend)
        prefs.edit().putString("agent_litert_backend", normalized).apply()
        _agentLiteRtBackend.value = normalized
    }

    private val _agentLiteRtMtpEnabled = MutableStateFlow(prefs.getBoolean("agent_litert_mtp_enabled", false))
    val agentLiteRtMtpEnabled = _agentLiteRtMtpEnabled.asStateFlow()
    fun setAgentLiteRtMtpEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_litert_mtp_enabled", enabled).apply()
        _agentLiteRtMtpEnabled.value = enabled
    }

    private val _agentLiteRtContextTokens = MutableStateFlow(prefs.getInt("agent_litert_context_tokens", -1))
    val agentLiteRtContextTokens = _agentLiteRtContextTokens.asStateFlow()
    fun setAgentLiteRtContextTokens(value: Int?) {
        val normalized = value?.takeIf { it > 0 } ?: -1
        prefs.edit().putInt("agent_litert_context_tokens", normalized).apply()
        _agentLiteRtContextTokens.value = normalized
    }

    private val _agentLiteRtMaxOutputTokens = MutableStateFlow(prefs.getInt("agent_litert_max_output_tokens", -1))
    val agentLiteRtMaxOutputTokens = _agentLiteRtMaxOutputTokens.asStateFlow()
    fun setAgentLiteRtMaxOutputTokens(value: Int?) {
        val normalized = value?.takeIf { it > 0 } ?: -1
        prefs.edit().putInt("agent_litert_max_output_tokens", normalized).apply()
        _agentLiteRtMaxOutputTokens.value = normalized
    }

    private val _agentLiteRtThinkingEnabled = MutableStateFlow(prefs.getBoolean("agent_litert_thinking_enabled", true))
    val agentLiteRtThinkingEnabled = _agentLiteRtThinkingEnabled.asStateFlow()
    fun setAgentLiteRtThinkingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_litert_thinking_enabled", enabled).apply()
        _agentLiteRtThinkingEnabled.value = enabled
    }

    // Show Extra Output (thinking, tool calls, etc.)
    private val _showExtraOutput = MutableStateFlow(prefs.getBoolean("agent_show_extra_output", true))
    val showExtraOutput = _showExtraOutput.asStateFlow()

    fun setShowExtraOutput(enabled: Boolean) {
        prefs.edit().putBoolean("agent_show_extra_output", enabled).apply()
        _showExtraOutput.value = enabled
    }
    
    // Remote Access (allow connections from other devices)
    private val _remoteAccess = MutableStateFlow(prefs.getBoolean("remote_access", false))
    val remoteAccess = _remoteAccess.asStateFlow()
    
    fun setRemoteAccess(enabled: Boolean) {
        prefs.edit().putBoolean("remote_access", enabled).apply()
        _remoteAccess.value = enabled
    }
    
    // Enable Vision (load mmproj for vision models)
    private val _enableVision = MutableStateFlow(prefs.getBoolean("enable_vision", true))
    val enableVision = _enableVision.asStateFlow()
    
    fun setEnableVision(enabled: Boolean) {
        prefs.edit().putBoolean("enable_vision", enabled).apply()
        _enableVision.value = enabled
    }

    // Native llama.cpp video profile settings. The profile JSON is the durable
    // saved-command representation; these preferences provide the defaults used
    // when a new command is captured from the global LLM settings screen.
    private val _llamaVideoEnabled = MutableStateFlow(
        prefs.getBoolean("llama_video_enabled", false)
    )
    val llamaVideoEnabled = _llamaVideoEnabled.asStateFlow()

    fun setLlamaVideoEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("llama_video_enabled", enabled).apply()
        _llamaVideoEnabled.value = enabled
    }

    private val _llamaVideoFps = MutableStateFlow(
        NativeLlamaVideoSupport.normalizeFps(
            prefs.getFloat("llama_video_fps", NativeLlamaVideoSupport.DEFAULT_VIDEO_FPS)
        )
    )
    val llamaVideoFps = _llamaVideoFps.asStateFlow()

    fun setLlamaVideoFps(value: Float) {
        val normalized = NativeLlamaVideoSupport.normalizeFps(value)
        prefs.edit().putFloat("llama_video_fps", normalized).apply()
        _llamaVideoFps.value = normalized
    }

    private val _llamaVideoTimestampIntervalMs = MutableStateFlow(
        NativeLlamaVideoSupport.normalizeTimestampIntervalMs(
            prefs.getInt(
                "llama_video_timestamp_interval_ms",
                NativeLlamaVideoSupport.DEFAULT_TIMESTAMP_INTERVAL_MS
            )
        )
    )
    val llamaVideoTimestampIntervalMs = _llamaVideoTimestampIntervalMs.asStateFlow()

    fun setLlamaVideoTimestampIntervalMs(value: Int) {
        val normalized = NativeLlamaVideoSupport.normalizeTimestampIntervalMs(value)
        prefs.edit().putInt("llama_video_timestamp_interval_ms", normalized).apply()
        _llamaVideoTimestampIntervalMs.value = normalized
    }

    private val _llamaVideoSegmentSeconds = MutableStateFlow(
        LlamaVideoProfileLimits.normalizeSegmentSeconds(
            prefs.getInt(
                "llama_video_segment_seconds",
                LlamaVideoProfileLimits.DEFAULT_SEGMENT_SECONDS
            )
        )
    )
    val llamaVideoSegmentSeconds = _llamaVideoSegmentSeconds.asStateFlow()

    fun setLlamaVideoSegmentSeconds(value: Int) {
        val normalized = LlamaVideoProfileLimits.normalizeSegmentSeconds(value)
        prefs.edit().putInt("llama_video_segment_seconds", normalized).apply()
        _llamaVideoSegmentSeconds.value = normalized
    }

    private val _llamaVideoMaxFrames = MutableStateFlow(
        LlamaVideoProfileLimits.normalizeMaxFrames(
            prefs.getInt("llama_video_max_frames", LlamaVideoProfileLimits.DEFAULT_MAX_FRAMES)
        )
    )
    val llamaVideoMaxFrames = _llamaVideoMaxFrames.asStateFlow()

    fun setLlamaVideoMaxFrames(value: Int) {
        val normalized = LlamaVideoProfileLimits.normalizeMaxFrames(value)
        prefs.edit().putInt("llama_video_max_frames", normalized).apply()
        _llamaVideoMaxFrames.value = normalized
    }

    private val _llamaVideoMaxFps = MutableStateFlow(
        LlamaVideoProfileLimits.normalizeMaxFps(
            prefs.getFloat("llama_video_max_fps", LlamaVideoProfileLimits.DEFAULT_MAX_FPS)
        )
    )
    val llamaVideoMaxFps = _llamaVideoMaxFps.asStateFlow()

    fun setLlamaVideoMaxFps(value: Float) {
        val normalized = LlamaVideoProfileLimits.normalizeMaxFps(value)
        prefs.edit().putFloat("llama_video_max_fps", normalized).apply()
        _llamaVideoMaxFps.value = normalized
    }

    /** New video settings include audio by default; callers may explicitly opt out. */
    private val _llamaVideoAudioEnabled = MutableStateFlow(
        prefs.getBoolean("llama_video_audio_enabled", true)
    )
    val llamaVideoAudioEnabled = _llamaVideoAudioEnabled.asStateFlow()

    fun setLlamaVideoAudioEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("llama_video_audio_enabled", enabled).apply()
        _llamaVideoAudioEnabled.value = enabled
    }

    private val _llamaVideoWhisperParallelEnabled = MutableStateFlow(
        prefs.getBoolean("llama_video_whisper_parallel_enabled", false)
    )
    val llamaVideoWhisperParallelEnabled = _llamaVideoWhisperParallelEnabled.asStateFlow()

    fun setLlamaVideoWhisperParallelEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("llama_video_whisper_parallel_enabled", enabled).apply()
        _llamaVideoWhisperParallelEnabled.value = enabled
    }
    
    // Selected mmproj (vision projector) path
    private val _selectedMmprojPath = MutableStateFlow(prefs.getString("selected_mmproj_path", null))
    val selectedMmprojPath = _selectedMmprojPath.asStateFlow()
    
    fun setSelectedMmprojPath(path: String?) {
        prefs.edit().putString("selected_mmproj_path", path).apply()
        _selectedMmprojPath.value = path
    }
    
    // Selected system prompt ID (for saved prompts feature)
    private val _selectedPromptId = MutableStateFlow(prefs.getLong("selected_prompt_id", -1L))
    val selectedPromptId = _selectedPromptId.asStateFlow()
    
    fun setSelectedPromptId(id: Long) {
        prefs.edit().putLong("selected_prompt_id", id).apply()
        _selectedPromptId.value = id
    }
    
    // Output folder for generated images (null = default app folder)
    private val _outputFolderUri = MutableStateFlow(prefs.getString("output_folder_uri", null))
    val outputFolderUri = _outputFolderUri.asStateFlow()
    
    fun setOutputFolderUri(uri: String?) {
        prefs.edit().putString("output_folder_uri", uri).apply()
        _outputFolderUri.value = uri
    }

    // Quadtrix WebUI/worker workspace. The URI points at the shared sync/export
    // folder the user picked. The stored path is the app-managed runtime
    // workspace used by the native process.
    private val _quadtrixWorkspaceUri = MutableStateFlow(prefs.getString("quadtrix_workspace_uri", null))
    val quadtrixWorkspaceUri = _quadtrixWorkspaceUri.asStateFlow()

    private val _quadtrixWorkspacePath = MutableStateFlow(prefs.getString("quadtrix_workspace_path", null))
    val quadtrixWorkspacePath = _quadtrixWorkspacePath.asStateFlow()

    fun setQuadtrixWorkspace(uri: String?, directPath: String?) {
        prefs.edit().apply {
            if (uri.isNullOrBlank()) remove("quadtrix_workspace_uri") else putString("quadtrix_workspace_uri", uri)
            if (directPath.isNullOrBlank()) remove("quadtrix_workspace_path") else putString("quadtrix_workspace_path", directPath)
        }.apply()
        _quadtrixWorkspaceUri.value = uri
        _quadtrixWorkspacePath.value = directPath
    }

    private val _quadtrixWebHost = MutableStateFlow(prefs.getString("quadtrix_web_host", "127.0.0.1") ?: "127.0.0.1")
    val quadtrixWebHost = _quadtrixWebHost.asStateFlow()

    private val _quadtrixWebPort = MutableStateFlow(prefs.getInt("quadtrix_web_port", 8080))
    val quadtrixWebPort = _quadtrixWebPort.asStateFlow()

    fun setQuadtrixWebEndpoint(host: String, port: Int) {
        prefs.edit()
            .putString("quadtrix_web_host", host)
            .putInt("quadtrix_web_port", port)
            .apply()
        _quadtrixWebHost.value = host
        _quadtrixWebPort.value = port
    }

    private val _quadtrixWorkerHost = MutableStateFlow(prefs.getString("quadtrix_worker_host", "0.0.0.0") ?: "0.0.0.0")
    val quadtrixWorkerHost = _quadtrixWorkerHost.asStateFlow()

    private val _quadtrixWorkerPort = MutableStateFlow(prefs.getInt("quadtrix_worker_port", 9091))
    val quadtrixWorkerPort = _quadtrixWorkerPort.asStateFlow()

    private val _quadtrixWorkerToken = MutableStateFlow(prefs.getString("quadtrix_worker_token", "") ?: "")
    val quadtrixWorkerToken = _quadtrixWorkerToken.asStateFlow()

    private val _quadtrixWorkerThreads = MutableStateFlow(prefs.getInt("quadtrix_worker_threads", 4))
    val quadtrixWorkerThreads = _quadtrixWorkerThreads.asStateFlow()

    fun setQuadtrixWorkerEndpoint(host: String, port: Int, token: String, threads: Int) {
        prefs.edit()
            .putString("quadtrix_worker_host", host)
            .putInt("quadtrix_worker_port", port)
            .putString("quadtrix_worker_token", token)
            .putInt("quadtrix_worker_threads", threads)
            .apply()
        _quadtrixWorkerHost.value = host
        _quadtrixWorkerPort.value = port
        _quadtrixWorkerToken.value = token
        _quadtrixWorkerThreads.value = threads
    }

    private val _onnxCatalogProvider = MutableStateFlow(
        OnnxCatalogProvider.fromId(prefs.getString("onnx_catalog_provider", OnnxCatalogProvider.SDAI.id))
            ?: OnnxCatalogProvider.SDAI
    )
    val onnxCatalogProvider = _onnxCatalogProvider.asStateFlow()

    fun setOnnxCatalogProvider(provider: OnnxCatalogProvider) {
        prefs.edit().putString("onnx_catalog_provider", provider.id).apply()
        _onnxCatalogProvider.value = provider
    }

    private val _tamaNormalDreamingEnabled = MutableStateFlow(
        when {
            prefs.contains("tama_normal_dreaming_enabled") -> prefs.getBoolean("tama_normal_dreaming_enabled", true)
            prefs.contains("tama_dreaming_enabled") -> prefs.getBoolean("tama_dreaming_enabled", true)
            else -> true
        }
    )
    val tamaNormalDreamingEnabled = _tamaNormalDreamingEnabled.asStateFlow()

    fun setTamaNormalDreamingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("tama_normal_dreaming_enabled", enabled).apply()
        _tamaNormalDreamingEnabled.value = enabled
    }

    private val _tamaDeepDreamingEnabled = MutableStateFlow(
        when {
            prefs.contains("tama_deep_dreaming_enabled") -> prefs.getBoolean("tama_deep_dreaming_enabled", true)
            prefs.contains("tama_dreaming_enabled") -> prefs.getBoolean("tama_dreaming_enabled", true)
            else -> true
        }
    )
    val tamaDeepDreamingEnabled = _tamaDeepDreamingEnabled.asStateFlow()

    fun setTamaDeepDreamingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("tama_deep_dreaming_enabled", enabled).apply()
        _tamaDeepDreamingEnabled.value = enabled
    }

    private val _tamaDeepDreamRetryCount = MutableStateFlow(
        prefs.getInt("tama_deep_dream_retry_count", 3).coerceAtLeast(1)
    )
    val tamaDeepDreamRetryCount = _tamaDeepDreamRetryCount.asStateFlow()

    fun setTamaDeepDreamRetryCount(count: Int) {
        val normalized = count.coerceAtLeast(1)
        prefs.edit().putInt("tama_deep_dream_retry_count", normalized).apply()
        _tamaDeepDreamRetryCount.value = normalized
    }

    private val _tamaDeepDreamDesiredLanguage = MutableStateFlow(
        prefs.getString(
            "tama_deep_dream_desired_language",
            Locale.getDefault().displayLanguage.takeIf { it.isNotBlank() } ?: "English"
        )?.trim().orEmpty().ifBlank {
            Locale.getDefault().displayLanguage.takeIf { it.isNotBlank() } ?: "English"
        }
    )
    val tamaDeepDreamDesiredLanguage = _tamaDeepDreamDesiredLanguage.asStateFlow()

    fun setTamaDeepDreamDesiredLanguage(language: String) {
        val normalized = language.trim().ifBlank {
            Locale.getDefault().displayLanguage.takeIf { it.isNotBlank() } ?: "English"
        }
        prefs.edit().putString("tama_deep_dream_desired_language", normalized).apply()
        _tamaDeepDreamDesiredLanguage.value = normalized
    }

    private val _tamaSchoolPaintingEnabled = MutableStateFlow(
        prefs.getBoolean("tama_school_painting_enabled", true)
    )
    val tamaSchoolPaintingEnabled = _tamaSchoolPaintingEnabled.asStateFlow()

    fun setTamaSchoolPaintingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("tama_school_painting_enabled", enabled).apply()
        _tamaSchoolPaintingEnabled.value = enabled
    }

    private val _tamaPicGenModelFilename = MutableStateFlow(
        prefs.getString("tama_pic_gen_model_filename", null)
    )
    val tamaPicGenModelFilename = _tamaPicGenModelFilename.asStateFlow()

    fun setTamaPicGenModelFilename(filename: String?) {
        prefs.edit().putString("tama_pic_gen_model_filename", filename).apply()
        _tamaPicGenModelFilename.value = filename
    }

    private val _tamaPicGenResolution = MutableStateFlow(
        prefs.getInt("tama_pic_gen_resolution", TamaPicGenDefaults.DEFAULT_RESOLUTION)
            .let { saved ->
                TamaPicGenDefaults.RESOLUTION_PRESETS.firstOrNull { it == saved }
                    ?: TamaPicGenDefaults.DEFAULT_RESOLUTION
            }
    )
    val tamaPicGenResolution = _tamaPicGenResolution.asStateFlow()

    fun setTamaPicGenResolution(resolution: Int) {
        val normalized = TamaPicGenDefaults.RESOLUTION_PRESETS.firstOrNull { it == resolution }
            ?: TamaPicGenDefaults.DEFAULT_RESOLUTION
        prefs.edit().putInt("tama_pic_gen_resolution", normalized).apply()
        _tamaPicGenResolution.value = normalized
    }

    private val _keepScreenAwakeDuringGeneration =
        MutableStateFlow(prefs.getBoolean("keep_screen_awake_during_generation", false))
    val keepScreenAwakeDuringGeneration = _keepScreenAwakeDuringGeneration.asStateFlow()

    fun setKeepScreenAwakeDuringGeneration(enabled: Boolean) {
        prefs.edit().putBoolean("keep_screen_awake_during_generation", enabled).apply()
        _keepScreenAwakeDuringGeneration.value = enabled
    }

    private val _thermalGuardEnabled = MutableStateFlow(prefs.getBoolean("thermal_guard_enabled", false))
    val thermalGuardEnabled = _thermalGuardEnabled.asStateFlow()

    fun setThermalGuardEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("thermal_guard_enabled", enabled).apply()
        _thermalGuardEnabled.value = enabled
    }

    // Ollama URL (API endpoint)
    private val _ollamaUrl = MutableStateFlow(prefs.getString("ollama_url", AIConstants.Urls.OLLAMA_DEFAULT) ?: AIConstants.Urls.OLLAMA_DEFAULT)
    val ollamaUrl = _ollamaUrl.asStateFlow()
    
    fun setOllamaUrl(url: String) {
        prefs.edit().putString("ollama_url", url).apply()
        _ollamaUrl.value = url
    }
    
    // Ollama use_mmap option (memory mapping for model loading)
    private val _ollamaMmap = MutableStateFlow(prefs.getBoolean("ollama_mmap", false))
    val ollamaMmap = _ollamaMmap.asStateFlow()
    
    fun setOllamaMmap(enabled: Boolean) {
        prefs.edit().putBoolean("ollama_mmap", enabled).apply()
        _ollamaMmap.value = enabled
    }
    
    // Custom Flags for Llama.cpp (General Selector)
    private val _customFlags = MutableStateFlow(prefs.getString("custom_flags", "") ?: "")
    val customFlags = _customFlags.asStateFlow()
    
    fun setCustomFlags(flags: String) {
        prefs.edit().putString("custom_flags", flags).apply()
        _customFlags.value = flags
    }
    
    // Track currently loaded Custom Command (ID) in General Selector
    private val _loadedCommandId = MutableStateFlow(prefs.getLong("loaded_command_id", -1L))
    val loadedCommandId = _loadedCommandId.asStateFlow()
    
    fun setLoadedCommandId(id: Long) {
        prefs.edit().putLong("loaded_command_id", id).apply()
        _loadedCommandId.value = id
    }

    // Custom command template for the general llama.cpp launcher.
    private val _customCommandTemplate = MutableStateFlow(
        prefs.getString("custom_command_template", "") ?: ""
    )
    val customCommandTemplate = _customCommandTemplate.asStateFlow()

    fun setCustomCommandTemplate(template: String) {
        prefs.edit().putString("custom_command_template", template).apply()
        _customCommandTemplate.value = template
    }

    // Generated llama-server runtime parameters for the general launcher.
    private val _serverPort = MutableStateFlow(prefs.getInt("server_port", 8080).coerceIn(1, 65535))
    val serverPort = _serverPort.asStateFlow()

    fun setServerPort(port: Int) {
        val normalized = port.coerceIn(1, 65535)
        // Persist before publishing the port to runtime observers.
        prefs.edit(commit = true) { putInt("server_port", normalized) }
        _serverPort.value = normalized
    }

    private val _serverBatchSize = MutableStateFlow(prefs.getInt("server_batch_size", 512).coerceIn(1, 131072))
    val serverBatchSize = _serverBatchSize.asStateFlow()

    fun setServerBatchSize(size: Int) {
        val normalized = size.coerceIn(1, 131072)
        prefs.edit().putInt("server_batch_size", normalized).apply()
        _serverBatchSize.value = normalized
    }

    private val _serverPhysicalBatchSize = MutableStateFlow(
        if (prefs.contains("server_physical_batch_size")) {
            prefs.getInt("server_physical_batch_size", 512).coerceIn(1, 131072)
        } else {
            null
        }
    )
    val serverPhysicalBatchSize = _serverPhysicalBatchSize.asStateFlow()

    fun setServerPhysicalBatchSize(size: Int?) {
        val normalized = size?.coerceIn(1, 131072)
        prefs.edit().apply {
            if (normalized == null) remove("server_physical_batch_size") else putInt("server_physical_batch_size", normalized)
        }.apply()
        _serverPhysicalBatchSize.value = normalized
    }

    private val _serverThreadsBatch = MutableStateFlow(
        if (prefs.contains("server_threads_batch")) {
            prefs.getInt("server_threads_batch", 4).coerceIn(1, 131072)
        } else {
            null
        }
    )
    val serverThreadsBatch = _serverThreadsBatch.asStateFlow()

    fun setServerThreadsBatch(size: Int?) {
        val normalized = size?.coerceIn(1, 131072)
        prefs.edit().apply {
            if (normalized == null) remove("server_threads_batch") else putInt("server_threads_batch", normalized)
        }.apply()
        _serverThreadsBatch.value = normalized
    }

    private val _serverParallel = MutableStateFlow(
        if (prefs.contains("server_parallel")) {
            prefs.getInt("server_parallel", 1).coerceIn(1, 512)
        } else {
            null
        }
    )
    val serverParallel = _serverParallel.asStateFlow()

    fun setServerParallel(parallel: Int?) {
        val normalized = parallel?.coerceIn(1, 512)
        prefs.edit().apply {
            if (normalized == null) remove("server_parallel") else putInt("server_parallel", normalized)
        }.apply()
        _serverParallel.value = normalized
    }

    private val _serverCacheRam = MutableStateFlow(
        if (prefs.contains("server_cache_ram")) {
            prefs.getInt("server_cache_ram", 0).coerceIn(0, 262144)
        } else {
            null
        }
    )
    val serverCacheRam = _serverCacheRam.asStateFlow()

    fun setServerCacheRam(cacheRamMb: Int?) {
        val normalized = cacheRamMb?.coerceIn(0, 262144)
        prefs.edit().apply {
            if (normalized == null) remove("server_cache_ram") else putInt("server_cache_ram", normalized)
        }.apply()
        _serverCacheRam.value = normalized
    }

    private val _serverContextCheckpoints = MutableStateFlow(
        prefs.getInt("server_context_checkpoints", -1).takeIf { it >= 0 }
    )
    val serverContextCheckpoints = _serverContextCheckpoints.asStateFlow()
    fun setServerContextCheckpoints(value: Int?) {
        val normalized = value?.coerceIn(0, 4096)
        prefs.edit().apply {
            if (normalized == null) remove("server_context_checkpoints")
            else putInt("server_context_checkpoints", normalized)
        }.apply()
        _serverContextCheckpoints.value = normalized
    }

    private val _serverCheckpointMinStep = MutableStateFlow(
        prefs.getInt("server_checkpoint_min_step", -1).takeIf { it >= 0 }
    )
    val serverCheckpointMinStep = _serverCheckpointMinStep.asStateFlow()
    fun setServerCheckpointMinStep(value: Int?) {
        val normalized = value?.coerceIn(0, 1_048_576)
        prefs.edit().apply {
            if (normalized == null) remove("server_checkpoint_min_step")
            else putInt("server_checkpoint_min_step", normalized)
        }.apply()
        _serverCheckpointMinStep.value = normalized
    }

    private val _serverCachePrompt = MutableStateFlow(prefs.getBoolean("server_cache_prompt", true))
    val serverCachePrompt = _serverCachePrompt.asStateFlow()
    fun setServerCachePrompt(enabled: Boolean) {
        prefs.edit().putBoolean("server_cache_prompt", enabled).apply()
        _serverCachePrompt.value = enabled
    }

    private val _serverCacheIdleSlots = MutableStateFlow(prefs.getBoolean("server_cache_idle_slots", true))
    val serverCacheIdleSlots = _serverCacheIdleSlots.asStateFlow()
    fun setServerCacheIdleSlots(enabled: Boolean) {
        prefs.edit().putBoolean("server_cache_idle_slots", enabled).apply()
        _serverCacheIdleSlots.value = enabled
    }

    private val _serverKvUnifiedMode = MutableStateFlow(
        com.example.llamadroid.service.LlamaKvUnifiedMode.fromValue(
            prefs.getString("server_kv_unified_mode", "auto")
        ).value
    )
    val serverKvUnifiedMode = _serverKvUnifiedMode.asStateFlow()
    fun setServerKvUnifiedMode(value: String) {
        val normalized = com.example.llamadroid.service.LlamaKvUnifiedMode.fromValue(value).value
        prefs.edit().putString("server_kv_unified_mode", normalized).apply()
        _serverKvUnifiedMode.value = normalized
    }

    private val _serverSwaFull = MutableStateFlow(prefs.getBoolean("server_swa_full", false))
    val serverSwaFull = _serverSwaFull.asStateFlow()
    fun setServerSwaFull(enabled: Boolean) {
        prefs.edit().putBoolean("server_swa_full", enabled).apply()
        _serverSwaFull.value = enabled
    }

    private val _serverSleepIdleSeconds = MutableStateFlow(
        prefs.getInt("server_sleep_idle_seconds", 1800).coerceIn(-1, 604_800)
    )
    val serverSleepIdleSeconds = _serverSleepIdleSeconds.asStateFlow()
    fun setServerSleepIdleSeconds(value: Int?) {
        val normalized = value?.coerceIn(-1, 604_800) ?: -1
        prefs.edit().putInt("server_sleep_idle_seconds", normalized).apply()
        _serverSleepIdleSeconds.value = normalized
    }

    private val _agentLlamaSlotAffinityMode = MutableStateFlow(
        com.example.llamadroid.service.LlamaSlotAffinityMode.fromValue(
            prefs.getString("agent_llama_slot_affinity_mode", "automatic")
        ).value
    )
    val agentLlamaSlotAffinityMode = _agentLlamaSlotAffinityMode.asStateFlow()
    fun setAgentLlamaSlotAffinityMode(value: String) {
        val normalized = com.example.llamadroid.service.LlamaSlotAffinityMode.fromValue(value).value
        prefs.edit().putString("agent_llama_slot_affinity_mode", normalized).apply()
        _agentLlamaSlotAffinityMode.value = normalized
    }

    private val _agentPromptCacheDiagnostics = MutableStateFlow(
        prefs.getBoolean("agent_prompt_cache_diagnostics", false)
    )
    val agentPromptCacheDiagnostics = _agentPromptCacheDiagnostics.asStateFlow()
    fun setAgentPromptCacheDiagnostics(enabled: Boolean) {
        prefs.edit().putBoolean("agent_prompt_cache_diagnostics", enabled).apply()
        _agentPromptCacheDiagnostics.value = enabled
    }

    private val _agentDeveloperPromptComparison = MutableStateFlow(
        prefs.getBoolean("agent_developer_prompt_comparison", false)
    )
    val agentDeveloperPromptComparison = _agentDeveloperPromptComparison.asStateFlow()
    fun setAgentDeveloperPromptComparison(enabled: Boolean) {
        prefs.edit().putBoolean("agent_developer_prompt_comparison", enabled).apply()
        _agentDeveloperPromptComparison.value = enabled
        if (!enabled) {
            AgentPromptComparisonStore.sync(context, false, "", "")
        }
    }
    
    // Ollama num_thread option (number of threads for inference)
    private val _ollamaThreads = MutableStateFlow(prefs.getInt("ollama_threads", 4))
    val ollamaThreads = _ollamaThreads.asStateFlow()
    
    fun setOllamaThreads(count: Int) {
        prefs.edit().putInt("ollama_threads", count).apply()
        _ollamaThreads.value = count
    }
    
    // Ollama num_ctx option (context length in tokens)
    private val _ollamaNumCtx = MutableStateFlow(prefs.getInt("ollama_num_ctx", AIConstants.Defaults.CONTEXT_SIZE_OLLAMA))
    val ollamaNumCtx = _ollamaNumCtx.asStateFlow()
    
    fun setOllamaNumCtx(count: Int) {
        prefs.edit().putInt("ollama_num_ctx", count).apply()
        _ollamaNumCtx.value = count
    }

    
    // ========== Stable Diffusion Thread Settings ==========
    
    // SD txt2img threads
    private val _sdTxt2imgThreads = MutableStateFlow(prefs.getInt("sd_txt2img_threads", 4))
    val sdTxt2imgThreads = _sdTxt2imgThreads.asStateFlow()
    
    fun setSdTxt2imgThreads(count: Int) {
        prefs.edit().putInt("sd_txt2img_threads", count).apply()
        _sdTxt2imgThreads.value = count
    }
    
    // SD img2img threads
    private val _sdImg2imgThreads = MutableStateFlow(prefs.getInt("sd_img2img_threads", 4))
    val sdImg2imgThreads = _sdImg2imgThreads.asStateFlow()
    
    fun setSdImg2imgThreads(count: Int) {
        prefs.edit().putInt("sd_img2img_threads", count).apply()
        _sdImg2imgThreads.value = count
    }
    
    // SD upscale threads  
    private val _sdUpscaleThreads = MutableStateFlow(prefs.getInt("sd_upscale_threads", 4))
    val sdUpscaleThreads = _sdUpscaleThreads.asStateFlow()
    
    fun setSdUpscaleThreads(count: Int) {
        prefs.edit().putInt("sd_upscale_threads", count).apply()
        _sdUpscaleThreads.value = count
    }
    
    // ========== WhisperCPP Settings ==========
    
    private val _whisperThreads = MutableStateFlow(prefs.getInt("whisper_threads", 4))
    val whisperThreads = _whisperThreads.asStateFlow()
    
    fun setWhisperThreads(count: Int) {
        prefs.edit().putInt("whisper_threads", count).apply()
        _whisperThreads.value = count
    }
    
    private val _whisperOutputFolder = MutableStateFlow(prefs.getString("whisper_output_folder", null))
    val whisperOutputFolder = _whisperOutputFolder.asStateFlow()
    
    fun setWhisperOutputFolder(uri: String?) {
        prefs.edit().putString("whisper_output_folder", uri).apply()
        _whisperOutputFolder.value = uri
    }

    private val _whisperVadConfig = MutableStateFlow(
        WhisperVadConfig(
            enabled = prefs.getBoolean("whisper_vad_enabled", false),
            modelPath = prefs.getString("whisper_vad_model_path", null),
            threshold = prefs.getFloat(
                "whisper_vad_threshold",
                WhisperVadConfig.DEFAULT_THRESHOLD
            ),
            minSpeechDurationMs = prefs.getInt(
                "whisper_vad_min_speech_ms",
                WhisperVadConfig.DEFAULT_MIN_SPEECH_MS
            ),
            minSilenceDurationMs = prefs.getInt(
                "whisper_vad_min_silence_ms",
                WhisperVadConfig.DEFAULT_MIN_SILENCE_MS
            ),
            maxSpeechDurationSeconds = if (prefs.contains("whisper_vad_max_speech_seconds")) {
                prefs.getFloat("whisper_vad_max_speech_seconds", 0f)
                    .takeIf { it.isFinite() && it > 0f }
            } else {
                null
            },
            speechPaddingMs = prefs.getInt(
                "whisper_vad_speech_padding_ms",
                WhisperVadConfig.DEFAULT_SPEECH_PADDING_MS
            ),
            samplesOverlap = prefs.getFloat(
                "whisper_vad_samples_overlap",
                WhisperVadConfig.DEFAULT_SAMPLES_OVERLAP
            )
        ).normalized()
    )
    val whisperVadConfig = _whisperVadConfig.asStateFlow()

    fun setWhisperVadConfig(config: WhisperVadConfig) {
        val normalized = config.normalized()
        prefs.edit().apply {
            putBoolean("whisper_vad_enabled", normalized.enabled)
            if (normalized.modelPath == null) {
                remove("whisper_vad_model_path")
            } else {
                putString("whisper_vad_model_path", normalized.modelPath)
            }
            putFloat("whisper_vad_threshold", normalized.threshold)
            putInt("whisper_vad_min_speech_ms", normalized.minSpeechDurationMs)
            putInt("whisper_vad_min_silence_ms", normalized.minSilenceDurationMs)
            if (normalized.maxSpeechDurationSeconds == null) {
                remove("whisper_vad_max_speech_seconds")
            } else {
                putFloat(
                    "whisper_vad_max_speech_seconds",
                    normalized.maxSpeechDurationSeconds
                )
            }
            putInt("whisper_vad_speech_padding_ms", normalized.speechPaddingMs)
            putFloat("whisper_vad_samples_overlap", normalized.samplesOverlap)
        }.apply()
        _whisperVadConfig.value = normalized
    }

    fun applyWhisperVadConfig(config: WhisperVadConfig) {
        setWhisperVadConfig(config)
    }

    fun resetWhisperVadConfig(
        keepEnabled: Boolean = whisperVadConfig.value.enabled,
        keepModelPath: String? = whisperVadConfig.value.modelPath
    ) {
        setWhisperVadConfig(
            WhisperVadConfig(
                enabled = keepEnabled,
                modelPath = keepModelPath
            )
        )
    }

    fun whisperVadConfigSnapshot(): WhisperVadConfig {
        val stored = whisperVadConfig.value.normalized()
        return stored.copy(
            modelPath = WhisperVadAssetStore.resolvePath(context, stored.modelPath)
        ).normalized()
    }

    private val _whisperLastModelPath = MutableStateFlow(
        prefs.getString("whisper_last_model_path", null)
    )
    val whisperLastModelPath = _whisperLastModelPath.asStateFlow()
    fun setWhisperLastModelPath(path: String?) {
        val normalized = path?.trim()?.ifBlank { null }
        prefs.edit().apply {
            if (normalized == null) remove("whisper_last_model_path")
            else putString("whisper_last_model_path", normalized)
        }.apply()
        _whisperLastModelPath.value = normalized
    }

    private val _whisperLastLanguage = MutableStateFlow(
        prefs.getString("whisper_last_language", "auto")
            ?.trim()
            .orEmpty()
            .ifBlank { "auto" }
    )
    val whisperLastLanguage = _whisperLastLanguage.asStateFlow()
    fun setWhisperLastLanguage(language: String) {
        val normalized = language.trim().ifBlank { "auto" }
        prefs.edit().putString("whisper_last_language", normalized).apply()
        _whisperLastLanguage.value = normalized
    }

    private val _whisperLastTranslate = MutableStateFlow(
        prefs.getBoolean("whisper_last_translate", false)
    )
    val whisperLastTranslate = _whisperLastTranslate.asStateFlow()
    fun setWhisperLastTranslate(enabled: Boolean) {
        prefs.edit().putBoolean("whisper_last_translate", enabled).apply()
        _whisperLastTranslate.value = enabled
    }

    private val _whisperLastOutputFormats = MutableStateFlow(
        prefs.getStringSet(
            "whisper_last_output_formats",
            setOf(WhisperOutputFormat.TXT.name, WhisperOutputFormat.SRT.name)
        ).orEmpty()
            .mapNotNull { stored ->
                WhisperOutputFormat.entries.firstOrNull {
                    it.name.equals(stored, ignoreCase = true)
                }
            }
            .toSet()
            .ifEmpty { setOf(WhisperOutputFormat.TXT) }
    )
    val whisperLastOutputFormats = _whisperLastOutputFormats.asStateFlow()
    fun setWhisperLastOutputFormats(formats: Set<WhisperOutputFormat>) {
        val normalized = formats.ifEmpty { setOf(WhisperOutputFormat.TXT) }
        prefs.edit()
            .putStringSet(
                "whisper_last_output_formats",
                normalized.map { it.name }.toSet()
            )
            .apply()
        _whisperLastOutputFormats.value = normalized
    }

    private val _videoSumupWhisperModelPath = MutableStateFlow(
        prefs.getString("video_sumup_whisper_model_path", null)
    )
    val videoSumupWhisperModelPath = _videoSumupWhisperModelPath.asStateFlow()
    fun setVideoSumupWhisperModelPath(path: String?) {
        val normalized = path?.trim()?.ifBlank { null }
        prefs.edit().apply {
            if (normalized == null) remove("video_sumup_whisper_model_path")
            else putString("video_sumup_whisper_model_path", normalized)
        }.apply()
        _videoSumupWhisperModelPath.value = normalized
    }

    private val _tamaWhisperModelPath = MutableStateFlow(prefs.getString("tama_whisper_model_path", null))
    val tamaWhisperModelPath = _tamaWhisperModelPath.asStateFlow()

    fun setTamaWhisperModelPath(path: String?) {
        prefs.edit().putString("tama_whisper_model_path", path).apply()
        _tamaWhisperModelPath.value = path
    }

    private val _tamaWhisperLanguage = MutableStateFlow(
        prefs.getString("tama_whisper_language", "auto") ?: "auto"
    )
    val tamaWhisperLanguage = _tamaWhisperLanguage.asStateFlow()

    fun setTamaWhisperLanguage(lang: String) {
        prefs.edit().putString("tama_whisper_language", lang).apply()
        _tamaWhisperLanguage.value = lang
    }

    private val _tamaChatImageInputEnabled = MutableStateFlow(
        prefs.getBoolean("tama_chat_image_input_enabled", false)
    )
    val tamaChatImageInputEnabled = _tamaChatImageInputEnabled.asStateFlow()

    fun setTamaChatImageInputEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("tama_chat_image_input_enabled", enabled).apply()
        _tamaChatImageInputEnabled.value = enabled
    }
    
    // ========== Video Upscaler Settings ==========
    
    // Load threads for loading frames (default 1 for less lag)
    private val _upscalerLoadThreads = MutableStateFlow(prefs.getInt("upscaler_load_threads", 1))
    val upscalerLoadThreads = _upscalerLoadThreads.asStateFlow()
    fun setUpscalerLoadThreads(count: Int) {
        prefs.edit().putInt("upscaler_load_threads", count).apply()
        _upscalerLoadThreads.value = count
    }
    
    // Process threads for upscaling (default 1 for less lag)
    private val _upscalerProcThreads = MutableStateFlow(prefs.getInt("upscaler_proc_threads", 1))
    val upscalerProcThreads = _upscalerProcThreads.asStateFlow()
    fun setUpscalerProcThreads(count: Int) {
        prefs.edit().putInt("upscaler_proc_threads", count).apply()
        _upscalerProcThreads.value = count
    }
    
    // Save threads for saving frames (default 1 for less lag)
    private val _upscalerSaveThreads = MutableStateFlow(prefs.getInt("upscaler_save_threads", 1))
    val upscalerSaveThreads = _upscalerSaveThreads.asStateFlow()
    fun setUpscalerSaveThreads(count: Int) {
        prefs.edit().putInt("upscaler_save_threads", count).apply()
        _upscalerSaveThreads.value = count
    }
    
    private val _upscalerOutputFolder = MutableStateFlow(prefs.getString("upscaler_output_folder", null))
    val upscalerOutputFolder = _upscalerOutputFolder.asStateFlow()
    
    fun setUpscalerOutputFolder(uri: String?) {
        prefs.edit().putString("upscaler_output_folder", uri).apply()
        _upscalerOutputFolder.value = uri
    }
    
    // ========== PDF Summary Settings ==========

    val pdfSummarySettings = RemoteSummarySettingsGroup(
        keyPrefix = "pdf_summary",
        defaultSummaryPrompt = null,
        defaultMergePrompt = null,
        defaultLlamaServerUrl = PDF_LLAMA_SERVER_DEFAULT_URL,
        fallbackChunkContextKey = "pdf_context_size",
        fallbackChunkMaxTokensKey = "pdf_max_tokens",
        fallbackTemperatureKey = "pdf_temperature",
        fallbackTimeoutKey = "pdf_summary_timeout_minutes",
        fallbackThinkingEnabledKey = "pdf_summary_thinking_enabled",
        fallbackSummaryPromptKey = "pdf_summary_prompt",
        fallbackMergePromptKey = "pdf_unification_prompt"
    )

    val pdfSummaryBackend = pdfSummarySettings.backend
    fun setPdfSummaryBackend(backend: String) = pdfSummarySettings.setBackend(backend)

    val pdfSummaryOllamaUrl = pdfSummarySettings.ollamaUrl
    fun setPdfSummaryOllamaUrl(url: String) = pdfSummarySettings.setOllamaUrl(url)

    val pdfSummaryLlamaServerUrl = pdfSummarySettings.llamaServerUrl
    fun setPdfSummaryLlamaServerUrl(url: String) = pdfSummarySettings.setLlamaServerUrl(url)

    val pdfSummaryLlamaSwapUrl = pdfSummarySettings.llamaSwapUrl
    fun setPdfSummaryLlamaSwapUrl(url: String) = pdfSummarySettings.setLlamaSwapUrl(url)

    val pdfSummaryOllamaModel = pdfSummarySettings.ollamaModel
    fun setPdfSummaryOllamaModel(model: String?) = pdfSummarySettings.setOllamaModel(model)

    val pdfSummaryLlamaSwapModel = pdfSummarySettings.llamaSwapModel
    fun setPdfSummaryLlamaSwapModel(model: String?) = pdfSummarySettings.setLlamaSwapModel(model)

    val pdfSummaryLiteRtModelId = pdfSummarySettings.liteRtModelId
    fun setPdfSummaryLiteRtModelId(modelId: Long?) = pdfSummarySettings.setLiteRtModelId(modelId)

    val pdfSummaryLiteRtBackend = pdfSummarySettings.liteRtBackend
    fun setPdfSummaryLiteRtBackend(backend: String) = pdfSummarySettings.setLiteRtBackend(backend)

    val pdfSummaryLiteRtMtpEnabled = pdfSummarySettings.liteRtMtpEnabled
    fun setPdfSummaryLiteRtMtpEnabled(enabled: Boolean) = pdfSummarySettings.setLiteRtMtpEnabled(enabled)

    val pdfSummaryThinkingEnabled = pdfSummarySettings.thinkingEnabled
    fun setPdfSummaryThinkingEnabled(enabled: Boolean) = pdfSummarySettings.setThinkingEnabled(enabled)

    val pdfSummaryLlamaServerModelLabel = pdfSummarySettings.llamaServerModelLabel
    fun setPdfSummaryLlamaServerModelLabel(label: String?) = pdfSummarySettings.setLlamaServerModelLabel(label)

    val pdfSummaryLlamaServerContextTokens = pdfSummarySettings.llamaServerContextTokens
    fun setPdfSummaryLlamaServerContextTokens(tokens: Int?) = pdfSummarySettings.setLlamaServerContextTokens(tokens)

    val pdfSummaryLlamaServerContextLabel = pdfSummarySettings.llamaServerContextLabel
    fun setPdfSummaryLlamaServerContextLabel(label: String?) = pdfSummarySettings.setLlamaServerContextLabel(label)
    
    // PDF Summary model path (separate from chat model)
    private val _pdfModelPath = MutableStateFlow(prefs.getString("pdf_model_path", null))
    val pdfModelPath = _pdfModelPath.asStateFlow()
    fun setPdfModelPath(path: String?) {
        prefs.edit().putString("pdf_model_path", path).apply()
        _pdfModelPath.value = path
    }
    
    // PDF Summary context size
    val pdfContextSize = pdfSummarySettings.chunkContext
    fun setPdfContextSize(size: Int) = pdfSummarySettings.setChunkContext(size)
    
    // PDF Summary threads
    private val _pdfThreads = MutableStateFlow(
        prefs.getInt("pdf_threads", AIConstants.Defaults.THREAD_COUNT)
            .coerceIn(PDF_THREADS_RANGE)
    )
    val pdfThreads = _pdfThreads.asStateFlow()
    fun setPdfThreads(count: Int) {
        val clamped = count.coerceIn(PDF_THREADS_RANGE)
        prefs.edit().putInt("pdf_threads", clamped).apply()
        _pdfThreads.value = clamped
    }
    
    // PDF Summary temperature
    val pdfTemperature = pdfSummarySettings.temperature
    fun setPdfTemperature(temp: Float) = pdfSummarySettings.setTemperature(temp)
    
    // PDF Summary max tokens
    val pdfMaxTokens = pdfSummarySettings.chunkMaxTokens
    fun setPdfMaxTokens(tokens: Int) = pdfSummarySettings.setChunkMaxTokens(tokens)

    val pdfMergeContextSize = pdfSummarySettings.mergeContext
    fun setPdfMergeContextSize(size: Int) = pdfSummarySettings.setMergeContext(size)

    val pdfMergeMaxTokens = pdfSummarySettings.mergeMaxTokens
    fun setPdfMergeMaxTokens(tokens: Int) = pdfSummarySettings.setMergeMaxTokens(tokens)

    val pdfSummaryTimeoutMinutes = pdfSummarySettings.timeoutMinutes
    fun setPdfSummaryTimeoutMinutes(minutes: Int) = pdfSummarySettings.setTimeoutMinutes(minutes)

    val pdfSummaryTargetLanguage = pdfSummarySettings.targetLanguage
    fun setPdfSummaryTargetLanguage(value: String) = pdfSummarySettings.setTargetLanguage(value)

    private fun defaultPdfTranslationLanguage(): String {
        return com.example.llamadroid.service.PDFTranslationLogic.defaultTranslationLanguageForAppLanguage(
            prefs.getString("selected_language", "system")
        )
    }

    val pdfTranslationSettings = RemoteSummarySettingsGroup(
        keyPrefix = "pdf_translation",
        defaultSummaryPrompt = com.example.llamadroid.service.PDFTranslationLogic.DEFAULT_PAGE_TRANSLATION_SYSTEM_PROMPT,
        defaultMergePrompt = null,
        defaultLlamaServerUrl = PDF_LLAMA_SERVER_DEFAULT_URL,
        fallbackChunkContextKey = "pdf_context_size",
        fallbackChunkMaxTokensKey = "pdf_max_tokens",
        fallbackTemperatureKey = "pdf_temperature",
        fallbackTimeoutKey = "pdf_summary_timeout_minutes",
        defaultTargetLanguage = defaultPdfTranslationLanguage()
    )

    val mangaTranslationSettings = RemoteSummarySettingsGroup(
        keyPrefix = "manga_translation",
        defaultSummaryPrompt = com.example.llamadroid.service.PDFTranslationLogic.DEFAULT_PAGE_TRANSLATION_SYSTEM_PROMPT,
        defaultMergePrompt = null,
        defaultLlamaServerUrl = PDF_LLAMA_SERVER_DEFAULT_URL,
        defaultTargetLanguage = defaultPdfTranslationLanguage()
    )

    val pdfTranslationBackend = pdfTranslationSettings.backend
    fun setPdfTranslationBackend(backend: String) = pdfTranslationSettings.setBackend(backend)

    val pdfTranslationOllamaUrl = pdfTranslationSettings.ollamaUrl
    fun setPdfTranslationOllamaUrl(url: String) = pdfTranslationSettings.setOllamaUrl(url)

    val pdfTranslationLlamaServerUrl = pdfTranslationSettings.llamaServerUrl
    fun setPdfTranslationLlamaServerUrl(url: String) = pdfTranslationSettings.setLlamaServerUrl(url)

    val pdfTranslationLlamaSwapUrl = pdfTranslationSettings.llamaSwapUrl
    fun setPdfTranslationLlamaSwapUrl(url: String) = pdfTranslationSettings.setLlamaSwapUrl(url)

    val pdfTranslationOllamaModel = pdfTranslationSettings.ollamaModel
    fun setPdfTranslationOllamaModel(model: String?) = pdfTranslationSettings.setOllamaModel(model)

    val pdfTranslationLlamaSwapModel = pdfTranslationSettings.llamaSwapModel
    fun setPdfTranslationLlamaSwapModel(model: String?) = pdfTranslationSettings.setLlamaSwapModel(model)

    val pdfTranslationLiteRtModelId = pdfTranslationSettings.liteRtModelId
    fun setPdfTranslationLiteRtModelId(modelId: Long?) = pdfTranslationSettings.setLiteRtModelId(modelId)

    val pdfTranslationLiteRtBackend = pdfTranslationSettings.liteRtBackend
    fun setPdfTranslationLiteRtBackend(backend: String) = pdfTranslationSettings.setLiteRtBackend(backend)

    val pdfTranslationLiteRtMtpEnabled = pdfTranslationSettings.liteRtMtpEnabled
    fun setPdfTranslationLiteRtMtpEnabled(enabled: Boolean) = pdfTranslationSettings.setLiteRtMtpEnabled(enabled)

    val pdfTranslationLlamaServerModelLabel = pdfTranslationSettings.llamaServerModelLabel
    fun setPdfTranslationLlamaServerModelLabel(label: String?) = pdfTranslationSettings.setLlamaServerModelLabel(label)

    val pdfTranslationLlamaServerContextTokens = pdfTranslationSettings.llamaServerContextTokens
    fun setPdfTranslationLlamaServerContextTokens(tokens: Int?) = pdfTranslationSettings.setLlamaServerContextTokens(tokens)

    val pdfTranslationLlamaServerContextLabel = pdfTranslationSettings.llamaServerContextLabel
    fun setPdfTranslationLlamaServerContextLabel(label: String?) = pdfTranslationSettings.setLlamaServerContextLabel(label)

    val pdfTranslationThinkingEnabled = pdfTranslationSettings.thinkingEnabled
    fun setPdfTranslationThinkingEnabled(enabled: Boolean) = pdfTranslationSettings.setThinkingEnabled(enabled)

    val pdfTranslationContextSize = pdfTranslationSettings.chunkContext
    fun setPdfTranslationContextSize(size: Int) = pdfTranslationSettings.setChunkContext(size)

    val pdfTranslationMaxTokens = pdfTranslationSettings.chunkMaxTokens
    fun setPdfTranslationMaxTokens(tokens: Int) = pdfTranslationSettings.setChunkMaxTokens(tokens)

    val pdfTranslationTemperature = pdfTranslationSettings.temperature
    fun setPdfTranslationTemperature(temp: Float) = pdfTranslationSettings.setTemperature(temp)

    val pdfTranslationTimeoutMinutes = pdfTranslationSettings.timeoutMinutes
    fun setPdfTranslationTimeoutMinutes(minutes: Int) = pdfTranslationSettings.setTimeoutMinutes(minutes)

    val pdfTranslationTargetLanguage = pdfTranslationSettings.targetLanguage
    fun setPdfTranslationTargetLanguage(value: String) = pdfTranslationSettings.setTargetLanguage(
        value.trim().ifBlank { defaultPdfTranslationLanguage() }
    )

    val pdfTranslationPrompt = pdfTranslationSettings.summaryPrompt
    fun setPdfTranslationPrompt(prompt: String?) = pdfTranslationSettings.setSummaryPrompt(prompt)

    private val _pdfTranslationScreenshotContext = MutableStateFlow(
        prefs.getBoolean("pdf_translation_screenshot_context", true)
    )
    val pdfTranslationScreenshotContext = _pdfTranslationScreenshotContext.asStateFlow()
    fun setPdfTranslationScreenshotContext(enabled: Boolean) {
        prefs.edit().putBoolean("pdf_translation_screenshot_context", enabled).apply()
        _pdfTranslationScreenshotContext.value = enabled
    }

    private val _pdfTranslationScreenshotMaxSide = MutableStateFlow(
        prefs.getInt("pdf_translation_screenshot_max_side", 1400).coerceIn(480, 2400)
    )
    val pdfTranslationScreenshotMaxSide = _pdfTranslationScreenshotMaxSide.asStateFlow()
    fun setPdfTranslationScreenshotMaxSide(value: Int) {
        val normalized = value.coerceIn(480, 2400)
        prefs.edit().putInt("pdf_translation_screenshot_max_side", normalized).apply()
        _pdfTranslationScreenshotMaxSide.value = normalized
    }

    private val _pdfTranslationScreenshotJpegQuality = MutableStateFlow(
        prefs.getInt("pdf_translation_screenshot_jpeg_quality", 82).coerceIn(40, 95)
    )
    val pdfTranslationScreenshotJpegQuality = _pdfTranslationScreenshotJpegQuality.asStateFlow()
    fun setPdfTranslationScreenshotJpegQuality(value: Int) {
        val normalized = value.coerceIn(40, 95)
        prefs.edit().putInt("pdf_translation_screenshot_jpeg_quality", normalized).apply()
        _pdfTranslationScreenshotJpegQuality.value = normalized
    }

    private val _pdfTranslationTextFallback = MutableStateFlow(
        prefs.getBoolean("pdf_translation_text_fallback", true)
    )
    val pdfTranslationTextFallback = _pdfTranslationTextFallback.asStateFlow()
    fun setPdfTranslationTextFallback(enabled: Boolean) {
        prefs.edit().putBoolean("pdf_translation_text_fallback", enabled).apply()
        _pdfTranslationTextFallback.value = enabled
    }

    private val _pdfTranslationQualityMode = MutableStateFlow(
        enumPref("pdf_translation_quality_mode", PdfTranslationQualityMode.BEST_QUALITY)
    )
    val pdfTranslationQualityMode = _pdfTranslationQualityMode.asStateFlow()
    fun setPdfTranslationQualityMode(mode: PdfTranslationQualityMode) {
        prefs.edit().putString("pdf_translation_quality_mode", mode.name).apply()
        _pdfTranslationQualityMode.value = mode
    }

    private val _pdfOcrProvider = MutableStateFlow(
        enumPref("pdf_ocr_provider", PdfOcrProvider.ML_KIT)
    )
    val pdfOcrProvider = _pdfOcrProvider.asStateFlow()
    fun setPdfOcrProvider(provider: PdfOcrProvider) {
        prefs.edit().putString("pdf_ocr_provider", provider.name).apply()
        _pdfOcrProvider.value = provider
    }

    private val _pdfOcrBubbleGuided = MutableStateFlow(
        prefs.getBoolean("pdf_ocr_bubble_guided", false)
    )
    val pdfOcrBubbleGuided = _pdfOcrBubbleGuided.asStateFlow()
    fun setPdfOcrBubbleGuided(enabled: Boolean) {
        prefs.edit().putBoolean("pdf_ocr_bubble_guided", enabled).apply()
        _pdfOcrBubbleGuided.value = enabled
    }

    private val _pdfOcrLlamaModelPath = MutableStateFlow(prefs.getString("pdf_ocr_llama_model_path", null))
    val pdfOcrLlamaModelPath = _pdfOcrLlamaModelPath.asStateFlow()
    fun setPdfOcrLlamaModelPath(path: String?) {
        prefs.edit().putString("pdf_ocr_llama_model_path", path?.trim()?.ifBlank { null }).apply()
        _pdfOcrLlamaModelPath.value = path?.trim()?.ifBlank { null }
    }

    private val _pdfOcrLlamaMmprojPath = MutableStateFlow(prefs.getString("pdf_ocr_llama_mmproj_path", null))
    val pdfOcrLlamaMmprojPath = _pdfOcrLlamaMmprojPath.asStateFlow()
    fun setPdfOcrLlamaMmprojPath(path: String?) {
        prefs.edit().putString("pdf_ocr_llama_mmproj_path", path?.trim()?.ifBlank { null }).apply()
        _pdfOcrLlamaMmprojPath.value = path?.trim()?.ifBlank { null }
    }

    private val _pdfOcrLlamaPromptPreset = MutableStateFlow(
        LlamaOcrPromptPreset.fromName(prefs.getString("pdf_ocr_llama_prompt_preset", null))
    )
    val pdfOcrLlamaPromptPreset = _pdfOcrLlamaPromptPreset.asStateFlow()
    fun setPdfOcrLlamaPromptPreset(preset: LlamaOcrPromptPreset) {
        prefs.edit().putString("pdf_ocr_llama_prompt_preset", preset.name).apply()
        _pdfOcrLlamaPromptPreset.value = preset
    }

    private val _pdfOcrLlamaCustomPrompt = MutableStateFlow(prefs.getString("pdf_ocr_llama_custom_prompt", null))
    val pdfOcrLlamaCustomPrompt = _pdfOcrLlamaCustomPrompt.asStateFlow()
    fun setPdfOcrLlamaCustomPrompt(prompt: String?) {
        prefs.edit().putString("pdf_ocr_llama_custom_prompt", prompt?.trim()?.ifBlank { null }).apply()
        _pdfOcrLlamaCustomPrompt.value = prompt?.trim()?.ifBlank { null }
    }

    private val _pdfOcrLlamaContextSize = MutableStateFlow(
        prefs.getInt("pdf_ocr_llama_context_size", PDF_OCR_CONTEXT_DEFAULT).coerceIn(2048, 65536)
    )
    val pdfOcrLlamaContextSize = _pdfOcrLlamaContextSize.asStateFlow()
    fun setPdfOcrLlamaContextSize(value: Int) {
        val normalized = value.coerceIn(2048, 65536)
        prefs.edit().putInt("pdf_ocr_llama_context_size", normalized).apply()
        _pdfOcrLlamaContextSize.value = normalized
    }

    private val _pdfOcrLlamaMaxTokens = MutableStateFlow(
        prefs.getInt("pdf_ocr_llama_max_tokens", 2600).coerceIn(128, 32768)
    )
    val pdfOcrLlamaMaxTokens = _pdfOcrLlamaMaxTokens.asStateFlow()
    fun setPdfOcrLlamaMaxTokens(value: Int) {
        val normalized = value.coerceIn(128, 32768)
        prefs.edit().putInt("pdf_ocr_llama_max_tokens", normalized).apply()
        _pdfOcrLlamaMaxTokens.value = normalized
    }

    private val _pdfOcrLlamaPort = MutableStateFlow(
        prefs.getInt("pdf_ocr_llama_port", 8087).coerceIn(1024, 65535)
    )
    val pdfOcrLlamaPort = _pdfOcrLlamaPort.asStateFlow()
    fun setPdfOcrLlamaPort(value: Int) {
        val normalized = value.coerceIn(1024, 65535)
        prefs.edit().putInt("pdf_ocr_llama_port", normalized).apply()
        _pdfOcrLlamaPort.value = normalized
    }

    private val _pdfOcrLlamaFlashAttention = MutableStateFlow(
        prefs.getBoolean("pdf_ocr_llama_flash_attention", false)
    )
    val pdfOcrLlamaFlashAttention = _pdfOcrLlamaFlashAttention.asStateFlow()
    fun setPdfOcrLlamaFlashAttention(enabled: Boolean) {
        prefs.edit().putBoolean("pdf_ocr_llama_flash_attention", enabled).apply()
        _pdfOcrLlamaFlashAttention.value = enabled
    }

    private val _pdfOcrLlamaCacheRam = MutableStateFlow(
        prefs.getInt("pdf_ocr_llama_cache_ram", 0).coerceIn(0, 131072)
    )
    val pdfOcrLlamaCacheRam = _pdfOcrLlamaCacheRam.asStateFlow()
    fun setPdfOcrLlamaCacheRam(value: Int) {
        val normalized = value.coerceIn(0, 131072)
        prefs.edit().putInt("pdf_ocr_llama_cache_ram", normalized).apply()
        _pdfOcrLlamaCacheRam.value = normalized
    }

    private val _pdfOcrLlamaParallel = MutableStateFlow(
        prefs.getInt("pdf_ocr_llama_parallel", 1).coerceIn(1, 8)
    )
    val pdfOcrLlamaParallel = _pdfOcrLlamaParallel.asStateFlow()
    fun setPdfOcrLlamaParallel(value: Int) {
        val normalized = value.coerceIn(1, 8)
        prefs.edit().putInt("pdf_ocr_llama_parallel", normalized).apply()
        _pdfOcrLlamaParallel.value = normalized
    }

    private val _pdfOcrLlamaCustomFlags = MutableStateFlow(prefs.getString("pdf_ocr_llama_custom_flags", null))
    val pdfOcrLlamaCustomFlags = _pdfOcrLlamaCustomFlags.asStateFlow()
    fun setPdfOcrLlamaCustomFlags(flags: String?) {
        prefs.edit().putString("pdf_ocr_llama_custom_flags", flags?.trim()?.ifBlank { null }).apply()
        _pdfOcrLlamaCustomFlags.value = flags?.trim()?.ifBlank { null }
    }

    private val _pdfOcrLlamaCommandTemplate = MutableStateFlow(prefs.getString("pdf_ocr_llama_command_template", null))
    val pdfOcrLlamaCommandTemplate = _pdfOcrLlamaCommandTemplate.asStateFlow()
    fun setPdfOcrLlamaCommandTemplate(template: String?) {
        prefs.edit().putString("pdf_ocr_llama_command_template", template?.trim()?.ifBlank { null }).apply()
        _pdfOcrLlamaCommandTemplate.value = template?.trim()?.ifBlank { null }
    }

    private val _pdfOcrLlamaReplaceRunningServer = MutableStateFlow(
        prefs.getBoolean("pdf_ocr_llama_replace_running_server", true)
    )
    val pdfOcrLlamaReplaceRunningServer = _pdfOcrLlamaReplaceRunningServer.asStateFlow()
    fun setPdfOcrLlamaReplaceRunningServer(enabled: Boolean) {
        prefs.edit().putBoolean("pdf_ocr_llama_replace_running_server", enabled).apply()
        _pdfOcrLlamaReplaceRunningServer.value = enabled
    }

    fun pdfTranslationOptionsSnapshot(): PdfTranslationOptionsSnapshot {
        return PdfTranslationOptionsSnapshot(
            usePageScreenshotContext = pdfTranslationScreenshotContext.value,
            screenshotMaxSide = pdfTranslationScreenshotMaxSide.value,
            screenshotJpegQuality = pdfTranslationScreenshotJpegQuality.value,
            textOnlyFallbackEnabled = pdfTranslationTextFallback.value,
            qualityMode = pdfTranslationQualityMode.value,
            ocrProvider = pdfOcrProvider.value,
            bubbleGuidedOcrEnabled = pdfOcrBubbleGuided.value,
            llamaOcr = LlamaOcrSettingsSnapshot(
                modelPath = pdfOcrLlamaModelPath.value,
                mmprojPath = pdfOcrLlamaMmprojPath.value,
                promptPreset = pdfOcrLlamaPromptPreset.value,
                customPrompt = pdfOcrLlamaCustomPrompt.value,
                contextSize = pdfOcrLlamaContextSize.value,
                maxTokens = pdfOcrLlamaMaxTokens.value,
                port = pdfOcrLlamaPort.value,
                flashAttention = pdfOcrLlamaFlashAttention.value,
                cacheRam = pdfOcrLlamaCacheRam.value,
                parallel = pdfOcrLlamaParallel.value,
                customFlags = pdfOcrLlamaCustomFlags.value,
                commandTemplate = pdfOcrLlamaCommandTemplate.value,
                temporarilyReplaceRunningServer = pdfOcrLlamaReplaceRunningServer.value
            )
        )
    }

    fun defaultMangaTranslationRunConfig(): com.example.llamadroid.service.MangaTranslationRunConfig {
        val profile = com.example.llamadroid.service.MangaTranslationProfile.BEST_READING
        val settings = mangaTranslationSettings.snapshot()
        val llamaOcr = LlamaOcrSettingsSnapshot(
            modelPath = null,
            mmprojPath = null,
            promptPreset = LlamaOcrPromptPreset.GENERIC_OCR,
            customPrompt = null,
            contextSize = PDF_OCR_CONTEXT_DEFAULT,
            maxTokens = 2600,
            port = 8087,
            flashAttention = false,
            cacheRam = 0,
            parallel = 1,
            customFlags = LlamaOcrPromptPreset.GENERIC_OCR.recommendedFlags,
            commandTemplate = null,
            // Manga OCR must not interrupt an already-running llama.cpp server unless
            // the user explicitly opts into the temporary replacement flow in the
            // manga workflow screen. Legacy configs are decoded as disabled because their
            // previously serialized true value was an implicit default, not a user choice.
            temporarilyReplaceRunningServer = false
        )
        val translationConfig = com.example.llamadroid.service.DocumentTranslationRunConfig(
            settings = settings,
            usePageImageContext = true,
            pageImageMaxSide = 1400,
            pageImageJpegQuality = 82,
            textOnlyFallbackEnabled = true,
            qualityMode = PdfTranslationQualityMode.BEST_QUALITY
        )
        return com.example.llamadroid.service.MangaTranslationRunConfig(
            profile = profile,
            targetLanguage = settings.targetLanguage,
            readingDirection = com.example.llamadroid.service.MangaReadingDirection.AUTO,
            translationConfig = translationConfig,
            ocrConfig = com.example.llamadroid.service.DocumentOcrRunConfig(
                provider = PdfOcrProvider.ML_KIT,
                strategy = com.example.llamadroid.service.MangaOcrStrategy.HYBRID,
                llamaOcr = llamaOcr
            ),
            behavior = com.example.llamadroid.service.MangaTranslationSupport.defaultBehavior(profile),
            pageImageContextAvailable = true,
            pageImageContextReason = null
        )
    }

    fun mangaTranslationRunConfigSnapshot(): com.example.llamadroid.service.MangaTranslationRunConfig {
        val fallback = defaultMangaTranslationRunConfig()
        val stored = prefs.getString(MANGA_TRANSLATION_CONFIG_KEY, null) ?: return fallback
        return runCatching {
            com.example.llamadroid.service.MangaTranslationSupport.runConfigFromJson(
                JSONObject(stored),
                fallback
            )
        }.getOrDefault(fallback)
    }

    fun saveMangaTranslationRunConfig(config: com.example.llamadroid.service.MangaTranslationRunConfig) {
        mangaTranslationSettings.applySnapshot(config.translationSettings)
        prefs.edit()
            .putString(
                MANGA_TRANSLATION_CONFIG_KEY,
                com.example.llamadroid.service.MangaTranslationSupport.runConfigToJson(config).toString()
            )
            .apply()
    }
    
    // PDF Summary system prompt (for summarizing each chunk)
    val pdfSummaryPrompt = pdfSummarySettings.summaryPrompt
    fun setPdfSummaryPrompt(prompt: String?) = pdfSummarySettings.setSummaryPrompt(prompt)
    
    // PDF Unification system prompt (for combining summaries)
    val pdfUnificationPrompt = pdfSummarySettings.mergePrompt
    fun setPdfUnificationPrompt(prompt: String?) = pdfSummarySettings.setMergePrompt(prompt)
    
    // Welcome screen completion flag
    private val _hasCompletedWelcome = MutableStateFlow(prefs.getBoolean("has_completed_welcome", false))
    val hasCompletedWelcome = _hasCompletedWelcome.asStateFlow()
    
    fun setHasCompletedWelcome(completed: Boolean) {
        prefs.edit().putBoolean("has_completed_welcome", completed).apply()
        _hasCompletedWelcome.value = completed
    }
    
    // Selected language (system, en, es)
    private val _selectedLanguage = MutableStateFlow(prefs.getString("selected_language", "system") ?: "system")
    val selectedLanguage = _selectedLanguage.asStateFlow()
    
    fun setSelectedLanguage(lang: String) {
        prefs.edit().putString("selected_language", lang).apply()
        _selectedLanguage.value = lang
        if (!prefs.contains("pdf_translation_target_language")) {
            pdfTranslationSettings.setTargetLanguage(defaultPdfTranslationLanguage())
        }
    }

    // Appearance preferences shared by the activity theme and General Settings.
    // Defaults intentionally keep the device theme and the app's own palette.
    val themeMode: StateFlow<AppThemeMode> = sharedThemeMode.asStateFlow()
    val dynamicColor: StateFlow<Boolean> = sharedDynamicColor.asStateFlow()
    val visualStyle: StateFlow<AppVisualStyle> = sharedVisualStyle.asStateFlow()
    val pixelVariant: StateFlow<PixelThemeVariant> = sharedPixelVariant.asStateFlow()
    val pixelFontEnabled: StateFlow<Boolean> = sharedPixelFontEnabled.asStateFlow()

    /** Claim once per local calendar day; callers must use an IO dispatcher for the durable write. */
    @SuppressLint("ApplySharedPref") // Return durable commit success; callers dispatch this claim to IO.
    fun claimDailySupportPrompt(todayEpochDay: Long): Boolean = synchronized(dailySupportPromptLock) {
        if (prefs.contains(PREF_SUPPORT_LAST_SHOWN_DAY) &&
            todayEpochDay <= prefs.getLong(PREF_SUPPORT_LAST_SHOWN_DAY, Long.MIN_VALUE)
        ) {
            false
        } else {
            prefs.edit().putLong(PREF_SUPPORT_LAST_SHOWN_DAY, todayEpochDay).commit()
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        prefs.edit().putString(PREF_THEME_MODE, mode.storageValue).apply()
        sharedThemeMode.value = mode
    }

    fun setVisualStyle(style: AppVisualStyle) {
        prefs.edit { putString(AppVisualStyleSettings.PREF_VISUAL_STYLE, style.storageValue) }
        sharedVisualStyle.value = style
    }

    fun setPixelVariant(variant: PixelThemeVariant) {
        prefs.edit { putString(AppVisualStyleSettings.PREF_PIXEL_VARIANT, variant.storageValue) }
        sharedPixelVariant.value = variant
    }

    fun setPixelFontEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(AppVisualStyleSettings.PREF_PIXEL_FONT_ENABLED, enabled) }
        sharedPixelFontEnabled.value = enabled
    }

    fun setDynamicColor(enabled: Boolean) {
        prefs.edit().putBoolean(PREF_DYNAMIC_COLOR, enabled).apply()
        sharedDynamicColor.value = enabled
    }
    
    // Legacy model library folder URI (deprecated/no-op for Play-safe storage)
    private val _modelStorageUri = MutableStateFlow<String?>(null)
    val modelStorageUri = _modelStorageUri.asStateFlow()
    
    fun setModelStorageUri(@Suppress("UNUSED_PARAMETER") uri: String?) {
        prefs.edit().remove("model_storage_uri").apply()
        _modelStorageUri.value = null
    }
    
    // ZIM Files Storage URI (SAF) for Kiwix
    private val _zimFolderUri = MutableStateFlow(prefs.getString("zim_folder_uri", null))
    val zimFolderUri = _zimFolderUri.asStateFlow()
    
    fun setZimFolderUri(uri: String?) {
        prefs.edit().putString("zim_folder_uri", uri).apply()
        _zimFolderUri.value = uri
    }
    
    // Kiwix Server LAN Visibility (like LLM remote access)
    private val _kiwixRemoteAccess = MutableStateFlow(prefs.getBoolean("kiwix_remote_access", false))
    val kiwixRemoteAccess = _kiwixRemoteAccess.asStateFlow()
    
    fun setKiwixRemoteAccess(enabled: Boolean) {
        prefs.edit().putBoolean("kiwix_remote_access", enabled).apply()
        _kiwixRemoteAccess.value = enabled
    }
    
    // ========== KV Cache Quantization Settings ==========
    
    // LLM Server (llama-server) KV Cache settings
    private val _serverKvCacheEnabled = MutableStateFlow(prefs.getBoolean("server_kv_cache_enabled", false))
    val serverKvCacheEnabled = _serverKvCacheEnabled.asStateFlow()
    fun setServerKvCacheEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("server_kv_cache_enabled", enabled).apply()
        _serverKvCacheEnabled.value = enabled
    }
    
    private val _serverKvCacheTypeK = MutableStateFlow(prefs.getString("server_kv_cache_type_k", "f16") ?: "f16")
    val serverKvCacheTypeK = _serverKvCacheTypeK.asStateFlow()
    fun setServerKvCacheTypeK(type: String) {
        prefs.edit().putString("server_kv_cache_type_k", type).apply()
        _serverKvCacheTypeK.value = type
    }
    
    private val _serverKvCacheTypeV = MutableStateFlow(prefs.getString("server_kv_cache_type_v", "f16") ?: "f16")
    val serverKvCacheTypeV = _serverKvCacheTypeV.asStateFlow()
    fun setServerKvCacheTypeV(type: String) {
        prefs.edit().putString("server_kv_cache_type_v", type).apply()
        _serverKvCacheTypeV.value = type
    }
    
    private val _serverKvCacheReuse = MutableStateFlow(prefs.getInt("server_kv_cache_reuse", 0))
    val serverKvCacheReuse = _serverKvCacheReuse.asStateFlow()
    fun setServerKvCacheReuse(tokens: Int) {
        prefs.edit().putInt("server_kv_cache_reuse", tokens).apply()
        _serverKvCacheReuse.value = tokens
    }

    private val _llamaKvOffloadMode = MutableStateFlow(
        normalizeLlamaKvOffloadMode(prefs.getString("llama_kv_offload_mode", LLAMA_KV_OFFLOAD_AUTO))
    )
    val llamaKvOffloadMode = _llamaKvOffloadMode.asStateFlow()
    fun setLlamaKvOffloadMode(mode: String) {
        val normalized = normalizeLlamaKvOffloadMode(mode)
        prefs.edit().putString("llama_kv_offload_mode", normalized).apply()
        _llamaKvOffloadMode.value = normalized
    }
    
    // ========== Speculative Decoding Settings ==========
    
    // Enable speculative decoding globally
    private val _speculativeEnabled = MutableStateFlow(prefs.getBoolean("speculative_enabled", false))
    val speculativeEnabled = _speculativeEnabled.asStateFlow()
    fun setSpeculativeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("speculative_enabled", enabled).apply()
        _speculativeEnabled.value = enabled
    }

    private val _speculativeMode = MutableStateFlow(
        if (prefs.contains("speculative_mode")) {
            LlamaSpeculativeMode.fromFlagValue(prefs.getString("speculative_mode", null))
        } else if (prefs.getBoolean("mtp_decoding_enabled", false)) {
            LlamaSpeculativeMode.DRAFT_MTP
        } else {
            LlamaSpeculativeMode.DRAFT_SIMPLE
        }
    )
    val speculativeMode = _speculativeMode.asStateFlow()
    fun setSpeculativeMode(mode: LlamaSpeculativeMode) {
        val previousMode = _speculativeMode.value
        val crossesMtpBoundary =
            (previousMode == LlamaSpeculativeMode.DRAFT_MTP) !=
                (mode == LlamaSpeculativeMode.DRAFT_MTP)
        if (crossesMtpBoundary) {
            // Standard draft models and dedicated MTP models are different
            // model families; never carry a path from one family into the other.
            setDraftModelPath(null)
        }
        prefs.edit().putString("speculative_mode", mode.flagValue).apply()
        _speculativeMode.value = mode
    }
    
    // Draft model path for global setting
    private val _draftModelPath = MutableStateFlow(prefs.getString("draft_model_path", null))
    val draftModelPath = _draftModelPath.asStateFlow()
    fun setDraftModelPath(path: String?) {
        prefs.edit().putString("draft_model_path", path).apply()
        _draftModelPath.value = path
    }
    
    // Draft max tokens
    private val _draftMaxTokens = MutableStateFlow(prefs.getInt("draft_max_tokens", 3))
    val draftMaxTokens = _draftMaxTokens.asStateFlow()
    fun setDraftMaxTokens(max: Int) {
        prefs.edit().putInt("draft_max_tokens", max).apply()
        _draftMaxTokens.value = max
    }
    
    // Draft min tokens
    private val _draftMinTokens = MutableStateFlow(prefs.getInt("draft_min_tokens", 0))
    val draftMinTokens = _draftMinTokens.asStateFlow()
    fun setDraftMinTokens(min: Int) {
        prefs.edit().putInt("draft_min_tokens", min).apply()
        _draftMinTokens.value = min
    }
    
    // Draft p-min threshold
    private val _draftPMin = MutableStateFlow(prefs.getFloat("draft_p_min", 0.0f))
    val draftPMin = _draftPMin.asStateFlow()
    fun setDraftPMin(pMin: Float) {
        val normalized = pMin.coerceIn(0f, 1f)
        prefs.edit().putFloat("draft_p_min", normalized).apply()
        _draftPMin.value = normalized
    }

    private val _draftThreads = MutableStateFlow(prefs.getInt("draft_threads", 4).coerceIn(1, 16))
    val draftThreads = _draftThreads.asStateFlow()
    fun setDraftThreads(threads: Int) {
        val normalized = threads.coerceIn(1, 16)
        prefs.edit().putInt("draft_threads", normalized).apply()
        _draftThreads.value = normalized
    }

    private val _draftThreadsBatch = MutableStateFlow(prefs.getInt("draft_threads_batch", 4).coerceIn(1, 16))
    val draftThreadsBatch = _draftThreadsBatch.asStateFlow()
    fun setDraftThreadsBatch(threads: Int) {
        val normalized = threads.coerceIn(1, 16)
        prefs.edit().putInt("draft_threads_batch", normalized).apply()
        _draftThreadsBatch.value = normalized
    }

    // Enable embedded MTP decoding for llama.cpp models with MTP heads
    private val _mtpDecodingEnabled = MutableStateFlow(prefs.getBoolean("mtp_decoding_enabled", false))
    val mtpDecodingEnabled = _mtpDecodingEnabled.asStateFlow()
    fun setMtpDecodingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("mtp_decoding_enabled", enabled).apply()
        _mtpDecodingEnabled.value = enabled
    }

    private val _mtpDraftMaxTokens = MutableStateFlow(prefs.getInt("mtp_draft_max_tokens", 3).coerceIn(1, 16))
    val mtpDraftMaxTokens = _mtpDraftMaxTokens.asStateFlow()
    fun setMtpDraftMaxTokens(max: Int) {
        val normalized = max.coerceIn(1, 16)
        prefs.edit().putInt("mtp_draft_max_tokens", normalized).apply()
        _mtpDraftMaxTokens.value = normalized
    }

    private val _mtpDraftMinTokens = MutableStateFlow(prefs.getInt("mtp_draft_min_tokens", 0).coerceAtLeast(0))
    val mtpDraftMinTokens = _mtpDraftMinTokens.asStateFlow()
    fun setMtpDraftMinTokens(min: Int) {
        val normalized = min.coerceAtLeast(0)
        prefs.edit().putInt("mtp_draft_min_tokens", normalized).apply()
        _mtpDraftMinTokens.value = normalized
    }

    private val _mtpDraftPMin = MutableStateFlow(prefs.getFloat("mtp_draft_p_min", 0.0f).coerceIn(0f, 1f))
    val mtpDraftPMin = _mtpDraftPMin.asStateFlow()
    fun setMtpDraftPMin(pMin: Float) {
        val normalized = pMin.coerceIn(0f, 1f)
        prefs.edit().putFloat("mtp_draft_p_min", normalized).apply()
        _mtpDraftPMin.value = normalized
    }

    private val _mtpUseDraftModel = MutableStateFlow(prefs.getBoolean("mtp_use_draft_model", false))
    val mtpUseDraftModel = _mtpUseDraftModel.asStateFlow()
    fun setMtpUseDraftModel(enabled: Boolean) {
        prefs.edit().putBoolean("mtp_use_draft_model", enabled).apply()
        _mtpUseDraftModel.value = enabled
    }

    private val _llamaDraftDeviceMode = MutableStateFlow(
        normalizeLlamaDraftDeviceMode(prefs.getString("llama_draft_device_mode", LLAMA_DRAFT_DEVICE_AUTO))
    )
    val llamaDraftDeviceMode = _llamaDraftDeviceMode.asStateFlow()
    fun setLlamaDraftDeviceMode(mode: String) {
        val normalized = normalizeLlamaDraftDeviceMode(mode)
        prefs.edit().putString("llama_draft_device_mode", normalized).apply()
        _llamaDraftDeviceMode.value = normalized
    }

    /**
     * General local-LLM OpenCL placement experiment. Distributed profiles deliberately do not
     * read this preference; their worker placement remains owned by DistributedService.
     */
    private val _llamaOpenClCpuTargetGpuDraft = MutableStateFlow(
        prefs.getBoolean("llama_opencl_cpu_target_gpu_draft", false)
    )
    val llamaOpenClCpuTargetGpuDraft = _llamaOpenClCpuTargetGpuDraft.asStateFlow()

    fun setLlamaOpenClCpuTargetGpuDraft(enabled: Boolean) {
        prefs.edit().putBoolean("llama_opencl_cpu_target_gpu_draft", enabled).apply()
        _llamaOpenClCpuTargetGpuDraft.value = enabled
    }

    private val _ngramModNMatch = MutableStateFlow(prefs.getInt("spec_ngram_mod_n_match", 24).coerceAtLeast(1))
    val ngramModNMatch = _ngramModNMatch.asStateFlow()
    fun setNgramModNMatch(value: Int) {
        val normalized = value.coerceAtLeast(1)
        prefs.edit().putInt("spec_ngram_mod_n_match", normalized).apply()
        _ngramModNMatch.value = normalized
    }

    private val _ngramModNMin = MutableStateFlow(prefs.getInt("spec_ngram_mod_n_min", 48).coerceAtLeast(1))
    val ngramModNMin = _ngramModNMin.asStateFlow()
    fun setNgramModNMin(value: Int) {
        val normalized = value.coerceAtLeast(1)
        prefs.edit().putInt("spec_ngram_mod_n_min", normalized).apply()
        _ngramModNMin.value = normalized
        if (_ngramModNMax.value < normalized) setNgramModNMax(normalized)
    }

    private val _ngramModNMax = MutableStateFlow(prefs.getInt("spec_ngram_mod_n_max", 64).coerceAtLeast(1))
    val ngramModNMax = _ngramModNMax.asStateFlow()
    fun setNgramModNMax(value: Int) {
        val normalized = value.coerceAtLeast(_ngramModNMin.value.coerceAtLeast(1))
        prefs.edit().putInt("spec_ngram_mod_n_max", normalized).apply()
        _ngramModNMax.value = normalized
    }

    private val _ngramSimpleSizeN = MutableStateFlow(prefs.getInt("spec_ngram_simple_size_n", 12).coerceAtLeast(1))
    val ngramSimpleSizeN = _ngramSimpleSizeN.asStateFlow()
    fun setNgramSimpleSizeN(value: Int) {
        val normalized = value.coerceAtLeast(1)
        prefs.edit().putInt("spec_ngram_simple_size_n", normalized).apply()
        _ngramSimpleSizeN.value = normalized
    }

    private val _ngramSimpleSizeM = MutableStateFlow(prefs.getInt("spec_ngram_simple_size_m", 48).coerceAtLeast(1))
    val ngramSimpleSizeM = _ngramSimpleSizeM.asStateFlow()
    fun setNgramSimpleSizeM(value: Int) {
        val normalized = value.coerceAtLeast(1)
        prefs.edit().putInt("spec_ngram_simple_size_m", normalized).apply()
        _ngramSimpleSizeM.value = normalized
    }

    private val _ngramSimpleMinHits = MutableStateFlow(prefs.getInt("spec_ngram_simple_min_hits", 1).coerceAtLeast(1))
    val ngramSimpleMinHits = _ngramSimpleMinHits.asStateFlow()
    fun setNgramSimpleMinHits(value: Int) {
        val normalized = value.coerceAtLeast(1)
        prefs.edit().putInt("spec_ngram_simple_min_hits", normalized).apply()
        _ngramSimpleMinHits.value = normalized
    }

    private val _ngramMapKSizeN = MutableStateFlow(prefs.getInt("spec_ngram_map_k_size_n", 12).coerceAtLeast(1))
    val ngramMapKSizeN = _ngramMapKSizeN.asStateFlow()
    fun setNgramMapKSizeN(value: Int) {
        val normalized = value.coerceAtLeast(1)
        prefs.edit().putInt("spec_ngram_map_k_size_n", normalized).apply()
        _ngramMapKSizeN.value = normalized
    }

    private val _ngramMapKSizeM = MutableStateFlow(prefs.getInt("spec_ngram_map_k_size_m", 48).coerceAtLeast(1))
    val ngramMapKSizeM = _ngramMapKSizeM.asStateFlow()
    fun setNgramMapKSizeM(value: Int) {
        val normalized = value.coerceAtLeast(1)
        prefs.edit().putInt("spec_ngram_map_k_size_m", normalized).apply()
        _ngramMapKSizeM.value = normalized
    }

    private val _ngramMapKMinHits = MutableStateFlow(prefs.getInt("spec_ngram_map_k_min_hits", 1).coerceAtLeast(1))
    val ngramMapKMinHits = _ngramMapKMinHits.asStateFlow()
    fun setNgramMapKMinHits(value: Int) {
        val normalized = value.coerceAtLeast(1)
        prefs.edit().putInt("spec_ngram_map_k_min_hits", normalized).apply()
        _ngramMapKMinHits.value = normalized
    }

    private val _ngramMapK4VSizeN = MutableStateFlow(prefs.getInt("spec_ngram_map_k4v_size_n", 12).coerceAtLeast(1))
    val ngramMapK4VSizeN = _ngramMapK4VSizeN.asStateFlow()
    fun setNgramMapK4VSizeN(value: Int) {
        val normalized = value.coerceAtLeast(1)
        prefs.edit().putInt("spec_ngram_map_k4v_size_n", normalized).apply()
        _ngramMapK4VSizeN.value = normalized
    }

    private val _ngramMapK4VSizeM = MutableStateFlow(prefs.getInt("spec_ngram_map_k4v_size_m", 48).coerceAtLeast(1))
    val ngramMapK4VSizeM = _ngramMapK4VSizeM.asStateFlow()
    fun setNgramMapK4VSizeM(value: Int) {
        val normalized = value.coerceAtLeast(1)
        prefs.edit().putInt("spec_ngram_map_k4v_size_m", normalized).apply()
        _ngramMapK4VSizeM.value = normalized
    }

    private val _ngramMapK4VMinHits = MutableStateFlow(prefs.getInt("spec_ngram_map_k4v_min_hits", 1).coerceAtLeast(1))
    val ngramMapK4VMinHits = _ngramMapK4VMinHits.asStateFlow()
    fun setNgramMapK4VMinHits(value: Int) {
        val normalized = value.coerceAtLeast(1)
        prefs.edit().putInt("spec_ngram_map_k4v_min_hits", normalized).apply()
        _ngramMapK4VMinHits.value = normalized
    }

    private val _llamaNativeToolsEnabled = MutableStateFlow(prefs.getBoolean("llama_native_tools_enabled", false))
    val llamaNativeToolsEnabled = _llamaNativeToolsEnabled.asStateFlow()
    fun setLlamaNativeToolsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("llama_native_tools_enabled", enabled).apply()
        _llamaNativeToolsEnabled.value = enabled
    }
    
    // Flash Attention global flag
    private val _flashAttentionEnabled = MutableStateFlow(prefs.getBoolean("flash_attention_enabled", false))
    val flashAttentionEnabled = _flashAttentionEnabled.asStateFlow()
    fun setFlashAttentionEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("flash_attention_enabled", enabled).apply()
        _flashAttentionEnabled.value = enabled
    }
    
    // PDF AI remote summary KV Cache settings
    private val _pdfKvCacheEnabled = MutableStateFlow(prefs.getBoolean("pdf_kv_cache_enabled", false))
    val pdfKvCacheEnabled = _pdfKvCacheEnabled.asStateFlow()
    fun setPdfKvCacheEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("pdf_kv_cache_enabled", enabled).apply()
        _pdfKvCacheEnabled.value = enabled
    }
    
    private val _pdfKvCacheTypeK = MutableStateFlow(prefs.getString("pdf_kv_cache_type_k", "f16") ?: "f16")
    val pdfKvCacheTypeK = _pdfKvCacheTypeK.asStateFlow()
    fun setPdfKvCacheTypeK(type: String) {
        prefs.edit().putString("pdf_kv_cache_type_k", type).apply()
        _pdfKvCacheTypeK.value = type
    }
    
    private val _pdfKvCacheTypeV = MutableStateFlow(prefs.getString("pdf_kv_cache_type_v", "f16") ?: "f16")
    val pdfKvCacheTypeV = _pdfKvCacheTypeV.asStateFlow()
    fun setPdfKvCacheTypeV(type: String) {
        prefs.edit().putString("pdf_kv_cache_type_v", type).apply()
        _pdfKvCacheTypeV.value = type
    }
    
    // Video Sumup remote summary KV Cache settings
    private val _videoKvCacheEnabled = MutableStateFlow(prefs.getBoolean("video_kv_cache_enabled", false))
    val videoKvCacheEnabled = _videoKvCacheEnabled.asStateFlow()
    fun setVideoKvCacheEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("video_kv_cache_enabled", enabled).apply()
        _videoKvCacheEnabled.value = enabled
    }
    
    private val _videoKvCacheTypeK = MutableStateFlow(prefs.getString("video_kv_cache_type_k", "f16") ?: "f16")
    val videoKvCacheTypeK = _videoKvCacheTypeK.asStateFlow()
    fun setVideoKvCacheTypeK(type: String) {
        prefs.edit().putString("video_kv_cache_type_k", type).apply()
        _videoKvCacheTypeK.value = type
    }
    
    private val _videoKvCacheTypeV = MutableStateFlow(prefs.getString("video_kv_cache_type_v", "f16") ?: "f16")
    val videoKvCacheTypeV = _videoKvCacheTypeV.asStateFlow()
    fun setVideoKvCacheTypeV(type: String) {
        prefs.edit().putString("video_kv_cache_type_v", type).apply()
        _videoKvCacheTypeV.value = type
    }
    
    // ========== Stable Diffusion Memory Settings ==========

    private val _sdMaxCpuRamEnabled = MutableStateFlow(prefs.getBoolean("sd_max_cpu_ram_enabled", false))
    val sdMaxCpuRamEnabled = _sdMaxCpuRamEnabled.asStateFlow()
    fun setSdMaxCpuRamEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("sd_max_cpu_ram_enabled", enabled).apply()
        _sdMaxCpuRamEnabled.value = enabled
    }

    private val _sdMaxCpuRamGiB = MutableStateFlow(prefs.getString("sd_max_cpu_ram_gib", "") ?: "")
    val sdMaxCpuRamGiB = _sdMaxCpuRamGiB.asStateFlow()
    fun setSdMaxCpuRamGiB(value: String) {
        val normalized = value.trim().take(12)
        prefs.edit().putString("sd_max_cpu_ram_gib", normalized).apply()
        _sdMaxCpuRamGiB.value = normalized
    }
    
    private val _sdVaeTiling = MutableStateFlow(prefs.getBoolean("sd_vae_tiling", false))
    val sdVaeTiling = _sdVaeTiling.asStateFlow()
    fun setSdVaeTiling(enabled: Boolean) {
        prefs.edit().putBoolean("sd_vae_tiling", enabled).apply()
        _sdVaeTiling.value = enabled
    }

    private val _sdVaeTileOverlap = MutableStateFlow(prefs.getFloat("sd_vae_tile_overlap", 0.5f))
    val sdVaeTileOverlap = _sdVaeTileOverlap.asStateFlow()
    fun setSdVaeTileOverlap(overlap: Float) {
        val clamped = overlap.coerceIn(0f, 0.9f)
        prefs.edit().putFloat("sd_vae_tile_overlap", clamped).apply()
        _sdVaeTileOverlap.value = clamped
    }

    private val _sdVaeTileSize = MutableStateFlow(prefs.getString("sd_vae_tile_size", "32x32") ?: "32x32")
    val sdVaeTileSize = _sdVaeTileSize.asStateFlow()
    fun setSdVaeTileSize(size: String) {
        prefs.edit().putString("sd_vae_tile_size", size).apply()
        _sdVaeTileSize.value = size
    }

    private val _sdVaeRelativeTileSize = MutableStateFlow(prefs.getString("sd_vae_relative_tile_size", "") ?: "")
    val sdVaeRelativeTileSize = _sdVaeRelativeTileSize.asStateFlow()
    fun setSdVaeRelativeTileSize(size: String) {
        prefs.edit().putString("sd_vae_relative_tile_size", size).apply()
        _sdVaeRelativeTileSize.value = size
    }

    private val _sdTensorTypeRules = MutableStateFlow(prefs.getString("sd_tensor_type_rules", "") ?: "")
    val sdTensorTypeRules = _sdTensorTypeRules.asStateFlow()
    fun setSdTensorTypeRules(rules: String) {
        prefs.edit().putString("sd_tensor_type_rules", rules).apply()
        _sdTensorTypeRules.value = rules
    }

    // FLUX Reminder persistence
    private val _showFluxReminderPending = MutableStateFlow(prefs.getBoolean("show_flux_reminder_pending", false))
    val showFluxReminderPending = _showFluxReminderPending.asStateFlow()
    fun setShowFluxReminderPending(pending: Boolean) {
        prefs.edit().putBoolean("show_flux_reminder_pending", pending).apply()
        _showFluxReminderPending.value = pending
    }

    /**
     * Check if external model storage is configured
     */
    fun isExternalStorageConfigured(): Boolean = false
    
    /**
     * Model type enum for folder organization
     */
    enum class ModelType {
        LLM,
        SD_CHECKPOINT,
        SD_VAE,
        SD_LORA,
        WHISPER
    }
    
    /**
     * Get the subfolder name for each model type
     */
    fun getSubfolderForType(type: ModelType): String = when (type) {
        ModelType.LLM -> "llm"
        ModelType.SD_CHECKPOINT -> "sd/checkpoints"
        ModelType.SD_VAE -> "sd/vae"
        ModelType.SD_LORA -> "sd/lora"
        ModelType.WHISPER -> "whisper"
    }
    
    // ========== Distributed Inference Layer Distribution Memory ==========
    
    /**
     * Store the last layer distribution for a model (JSON: {workerId: layerProportion})
     * This allows reusing the same distribution to take advantage of worker caches.
     * Format: JSON object like {"worker1:50052": 0.6, "worker2:50052": 0.4}
     */
    private val _lastLayerDistribution = MutableStateFlow(prefs.getString("last_layer_distribution", null))
    val lastLayerDistribution = _lastLayerDistribution.asStateFlow()
    
    fun setLastLayerDistribution(distribution: String?) {
        prefs.edit().putString("last_layer_distribution", distribution).apply()
        _lastLayerDistribution.value = distribution
    }
    
    /**
     * Store the model path that the layer distribution was calculated for.
     * If the model changes, the distribution should be recalculated.
     */
    private val _lastDistributionModelPath = MutableStateFlow(prefs.getString("last_distribution_model_path", null))
    val lastDistributionModelPath = _lastDistributionModelPath.asStateFlow()
    
    fun setLastDistributionModelPath(path: String?) {
        prefs.edit().putString("last_distribution_model_path", path).apply()
        _lastDistributionModelPath.value = path
    }
    
    /**
     * Clear distribution memory (forces recalculation on next run)
     */
    fun clearLayerDistributionMemory() {
        setLastLayerDistribution(null)
        setLastDistributionModelPath(null)
    }

    // ========== Video Summary Settings ==========

    val videoSummarySettings = RemoteSummarySettingsGroup(
        keyPrefix = "video_summary",
        defaultSummaryPrompt = DEFAULT_TRANSCRIPT_SUMMARY_PROMPT,
        defaultMergePrompt = DEFAULT_TRANSCRIPT_MERGE_PROMPT,
        defaultLlamaServerUrl = PDF_LLAMA_SERVER_DEFAULT_URL
    )

    val videoSummaryBackend = videoSummarySettings.backend
    fun setVideoSummaryBackend(backend: String) = videoSummarySettings.setBackend(backend)

    val videoSummaryOllamaUrl = videoSummarySettings.ollamaUrl
    fun setVideoSummaryOllamaUrl(url: String) = videoSummarySettings.setOllamaUrl(url)

    val videoSummaryLlamaServerUrl = videoSummarySettings.llamaServerUrl
    fun setVideoSummaryLlamaServerUrl(url: String) = videoSummarySettings.setLlamaServerUrl(url)

    val videoSummaryLlamaSwapUrl = videoSummarySettings.llamaSwapUrl
    fun setVideoSummaryLlamaSwapUrl(url: String) = videoSummarySettings.setLlamaSwapUrl(url)

    val videoSummaryOllamaModel = videoSummarySettings.ollamaModel
    fun setVideoSummaryOllamaModel(model: String?) = videoSummarySettings.setOllamaModel(model)

    val videoSummaryLlamaSwapModel = videoSummarySettings.llamaSwapModel
    fun setVideoSummaryLlamaSwapModel(model: String?) = videoSummarySettings.setLlamaSwapModel(model)

    val videoSummaryLiteRtModelId = videoSummarySettings.liteRtModelId
    fun setVideoSummaryLiteRtModelId(modelId: Long?) = videoSummarySettings.setLiteRtModelId(modelId)

    val videoSummaryLiteRtBackend = videoSummarySettings.liteRtBackend
    fun setVideoSummaryLiteRtBackend(backend: String) = videoSummarySettings.setLiteRtBackend(backend)

    val videoSummaryLiteRtMtpEnabled = videoSummarySettings.liteRtMtpEnabled
    fun setVideoSummaryLiteRtMtpEnabled(enabled: Boolean) = videoSummarySettings.setLiteRtMtpEnabled(enabled)

    val videoSummaryThinkingEnabled = videoSummarySettings.thinkingEnabled
    fun setVideoSummaryThinkingEnabled(enabled: Boolean) = videoSummarySettings.setThinkingEnabled(enabled)

    val videoSummaryLlamaServerModelLabel = videoSummarySettings.llamaServerModelLabel
    fun setVideoSummaryLlamaServerModelLabel(label: String?) = videoSummarySettings.setLlamaServerModelLabel(label)

    val videoSummaryLlamaServerContextTokens = videoSummarySettings.llamaServerContextTokens
    fun setVideoSummaryLlamaServerContextTokens(tokens: Int?) = videoSummarySettings.setLlamaServerContextTokens(tokens)

    val videoSummaryLlamaServerContextLabel = videoSummarySettings.llamaServerContextLabel
    fun setVideoSummaryLlamaServerContextLabel(label: String?) = videoSummarySettings.setLlamaServerContextLabel(label)

    val videoSummaryChunkContext = videoSummarySettings.chunkContext
    fun setVideoSummaryChunkContext(size: Int) = videoSummarySettings.setChunkContext(size)

    val videoSummaryChunkMaxTokens = videoSummarySettings.chunkMaxTokens
    fun setVideoSummaryChunkMaxTokens(tokens: Int) = videoSummarySettings.setChunkMaxTokens(tokens)

    val videoSummaryMergeContext = videoSummarySettings.mergeContext
    fun setVideoSummaryMergeContext(size: Int) = videoSummarySettings.setMergeContext(size)

    val videoSummaryMergeMaxTokens = videoSummarySettings.mergeMaxTokens
    fun setVideoSummaryMergeMaxTokens(tokens: Int) = videoSummarySettings.setMergeMaxTokens(tokens)

    val videoSummaryTemperature = videoSummarySettings.temperature
    fun setVideoSummaryTemperature(temp: Float) = videoSummarySettings.setTemperature(temp)

    val videoSummaryTimeoutMinutes = videoSummarySettings.timeoutMinutes
    fun setVideoSummaryTimeoutMinutes(minutes: Int) = videoSummarySettings.setTimeoutMinutes(minutes)

    val videoSummaryTargetLanguage = videoSummarySettings.targetLanguage
    fun setVideoSummaryTargetLanguage(value: String) = videoSummarySettings.setTargetLanguage(value)

    val videoSummaryPrompt = videoSummarySettings.summaryPrompt
    fun setVideoSummaryPrompt(prompt: String?) = videoSummarySettings.setSummaryPrompt(prompt)

    val videoSummaryMergePrompt = videoSummarySettings.mergePrompt
    fun setVideoSummaryMergePrompt(prompt: String?) = videoSummarySettings.setMergePrompt(prompt)

    private val _videoSummaryWhisperThreads = MutableStateFlow(prefs.getInt("video_summary_whisper_threads", 4))
    val videoSummaryWhisperThreads = _videoSummaryWhisperThreads.asStateFlow()

    fun setVideoSummaryWhisperThreads(count: Int) {
        prefs.edit().putInt("video_summary_whisper_threads", count).apply()
        _videoSummaryWhisperThreads.value = count
    }

    private val _videoSummaryWhisperLanguage = MutableStateFlow(
        prefs.getString("video_summary_whisper_language", "auto") ?: "auto"
    )
    val videoSummaryWhisperLanguage = _videoSummaryWhisperLanguage.asStateFlow()

    fun setVideoSummaryWhisperLanguage(lang: String) {
        prefs.edit().putString("video_summary_whisper_language", lang).apply()
        _videoSummaryWhisperLanguage.value = lang
    }

    // ========== Workflow Settings (Transcribe+Summary) ==========
    
    private val _workflowWhisperModelPath = MutableStateFlow(prefs.getString("workflow_whisper_model", null))
    val workflowWhisperModelPath = _workflowWhisperModelPath.asStateFlow()
    
    fun setWorkflowWhisperModelPath(path: String?) {
        prefs.edit().putString("workflow_whisper_model", path).apply()
        _workflowWhisperModelPath.value = path
    }
    
    private val _workflowLlmModelPath = MutableStateFlow(prefs.getString("workflow_llm_model", null))
    val workflowLlmModelPath = _workflowLlmModelPath.asStateFlow()
    
    fun setWorkflowLlmModelPath(path: String?) {
        prefs.edit().putString("workflow_llm_model", path).apply()
        _workflowLlmModelPath.value = path
    }
    
    private val _workflowWhisperThreads = MutableStateFlow(prefs.getInt("workflow_whisper_threads", 4))
    val workflowWhisperThreads = _workflowWhisperThreads.asStateFlow()
    
    fun setWorkflowWhisperThreads(count: Int) {
        prefs.edit().putInt("workflow_whisper_threads", count).apply()
        _workflowWhisperThreads.value = count
    }
    
    private val _workflowLlmThreads = MutableStateFlow(prefs.getInt("workflow_llm_threads", 4))
    val workflowLlmThreads = _workflowLlmThreads.asStateFlow()
    
    fun setWorkflowLlmThreads(count: Int) {
        prefs.edit().putInt("workflow_llm_threads", count).apply()
        _workflowLlmThreads.value = count
    }
    
    private val _workflowWhisperLanguage = MutableStateFlow(prefs.getString("workflow_whisper_language", "auto") ?: "auto")
    val workflowWhisperLanguage = _workflowWhisperLanguage.asStateFlow()
    
    fun setWorkflowWhisperLanguage(lang: String) {
        prefs.edit().putString("workflow_whisper_language", lang).apply()
        _workflowWhisperLanguage.value = lang
    }

    val workflowSummarySettings = RemoteSummarySettingsGroup(
        keyPrefix = "workflow_summary",
        defaultSummaryPrompt = DEFAULT_TRANSCRIPT_SUMMARY_PROMPT,
        defaultMergePrompt = DEFAULT_TRANSCRIPT_MERGE_PROMPT,
        defaultLlamaServerUrl = PDF_LLAMA_SERVER_DEFAULT_URL,
        fallbackChunkContextKey = "workflow_context",
        fallbackChunkMaxTokensKey = "workflow_max_tokens",
        fallbackTemperatureKey = "workflow_temperature"
    )

    val workflowSummaryBackend = workflowSummarySettings.backend
    fun setWorkflowSummaryBackend(backend: String) = workflowSummarySettings.setBackend(backend)

    val workflowSummaryOllamaUrl = workflowSummarySettings.ollamaUrl
    fun setWorkflowSummaryOllamaUrl(url: String) = workflowSummarySettings.setOllamaUrl(url)

    val workflowSummaryLlamaServerUrl = workflowSummarySettings.llamaServerUrl
    fun setWorkflowSummaryLlamaServerUrl(url: String) = workflowSummarySettings.setLlamaServerUrl(url)

    val workflowSummaryLlamaSwapUrl = workflowSummarySettings.llamaSwapUrl
    fun setWorkflowSummaryLlamaSwapUrl(url: String) = workflowSummarySettings.setLlamaSwapUrl(url)

    val workflowSummaryOllamaModel = workflowSummarySettings.ollamaModel
    fun setWorkflowSummaryOllamaModel(model: String?) = workflowSummarySettings.setOllamaModel(model)

    val workflowSummaryLlamaSwapModel = workflowSummarySettings.llamaSwapModel
    fun setWorkflowSummaryLlamaSwapModel(model: String?) = workflowSummarySettings.setLlamaSwapModel(model)

    val workflowSummaryLiteRtModelId = workflowSummarySettings.liteRtModelId
    fun setWorkflowSummaryLiteRtModelId(modelId: Long?) = workflowSummarySettings.setLiteRtModelId(modelId)

    val workflowSummaryLiteRtBackend = workflowSummarySettings.liteRtBackend
    fun setWorkflowSummaryLiteRtBackend(backend: String) = workflowSummarySettings.setLiteRtBackend(backend)

    val workflowSummaryLiteRtMtpEnabled = workflowSummarySettings.liteRtMtpEnabled
    fun setWorkflowSummaryLiteRtMtpEnabled(enabled: Boolean) = workflowSummarySettings.setLiteRtMtpEnabled(enabled)

    val workflowSummaryThinkingEnabled = workflowSummarySettings.thinkingEnabled
    fun setWorkflowSummaryThinkingEnabled(enabled: Boolean) = workflowSummarySettings.setThinkingEnabled(enabled)

    val workflowSummaryLlamaServerModelLabel = workflowSummarySettings.llamaServerModelLabel
    fun setWorkflowSummaryLlamaServerModelLabel(label: String?) = workflowSummarySettings.setLlamaServerModelLabel(label)

    val workflowSummaryLlamaServerContextTokens = workflowSummarySettings.llamaServerContextTokens
    fun setWorkflowSummaryLlamaServerContextTokens(tokens: Int?) = workflowSummarySettings.setLlamaServerContextTokens(tokens)

    val workflowSummaryLlamaServerContextLabel = workflowSummarySettings.llamaServerContextLabel
    fun setWorkflowSummaryLlamaServerContextLabel(label: String?) = workflowSummarySettings.setLlamaServerContextLabel(label)

    val workflowContext = workflowSummarySettings.chunkContext
    fun setWorkflowContext(size: Int) = workflowSummarySettings.setChunkContext(size)

    val workflowTemperature = workflowSummarySettings.temperature
    fun setWorkflowTemperature(temp: Float) = workflowSummarySettings.setTemperature(temp)

    val workflowMaxTokens = workflowSummarySettings.chunkMaxTokens
    fun setWorkflowMaxTokens(tokens: Int) = workflowSummarySettings.setChunkMaxTokens(tokens)

    val workflowMergeContext = workflowSummarySettings.mergeContext
    fun setWorkflowMergeContext(size: Int) = workflowSummarySettings.setMergeContext(size)

    val workflowMergeMaxTokens = workflowSummarySettings.mergeMaxTokens
    fun setWorkflowMergeMaxTokens(tokens: Int) = workflowSummarySettings.setMergeMaxTokens(tokens)

    val workflowSummaryTimeoutMinutes = workflowSummarySettings.timeoutMinutes
    fun setWorkflowSummaryTimeoutMinutes(minutes: Int) = workflowSummarySettings.setTimeoutMinutes(minutes)

    val workflowSummaryTargetLanguage = workflowSummarySettings.targetLanguage
    fun setWorkflowSummaryTargetLanguage(value: String) = workflowSummarySettings.setTargetLanguage(value)

    val workflowSummaryPrompt = workflowSummarySettings.summaryPrompt
    fun setWorkflowSummaryPrompt(prompt: String?) = workflowSummarySettings.setSummaryPrompt(prompt)

    val workflowSummaryMergePrompt = workflowSummarySettings.mergePrompt
    fun setWorkflowSummaryMergePrompt(prompt: String?) = workflowSummarySettings.setMergePrompt(prompt)
    
    // ========== llama.cpp model loading mode ==========

    private val _llamaLoadMode = MutableStateFlow(
        LlamaLoadMode.fromValue(prefs.getString(PREF_LLAMA_LOAD_MODE, LlamaLoadMode.MMAP.value))
    )
    val llamaLoadMode = _llamaLoadMode.asStateFlow()

    /** Deprecated compatibility projection for older callers and backups. */
    private val _lowMemoryMode = MutableStateFlow(_llamaLoadMode.value == LlamaLoadMode.NONE)
    val lowMemoryMode = _lowMemoryMode.asStateFlow()

    fun setLlamaLoadMode(mode: LlamaLoadMode) {
        prefs.edit()
            .putString(PREF_LLAMA_LOAD_MODE, mode.value)
            .putBoolean(PREF_LOW_MEMORY_MODE, mode == LlamaLoadMode.NONE)
            .apply()
        _llamaLoadMode.value = mode
        _lowMemoryMode.value = mode == LlamaLoadMode.NONE
    }

    fun setLowMemoryMode(enabled: Boolean) {
        setLlamaLoadMode(if (enabled) LlamaLoadMode.NONE else LlamaLoadMode.MMAP)
    }
    
    // ========== Termux Tool Network Visibility Settings ==========
    // When enabled (true), tools bind to 0.0.0.0 (accessible from network)
    // When disabled (false/default), tools bind to 127.0.0.1 (localhost only)
    
    private val _ollamaNetworkVisible = MutableStateFlow(prefs.getBoolean("ollama_network_visible", false))
    val ollamaNetworkVisible = _ollamaNetworkVisible.asStateFlow()
    fun setOllamaNetworkVisible(enabled: Boolean) {
        prefs.edit().putBoolean("ollama_network_visible", enabled).apply()
        _ollamaNetworkVisible.value = enabled
    }
    
    private val _openWebUINetworkVisible = MutableStateFlow(prefs.getBoolean("open_webui_network_visible", false))
    val openWebUINetworkVisible = _openWebUINetworkVisible.asStateFlow()
    fun setOpenWebUINetworkVisible(enabled: Boolean) {
        prefs.edit().putBoolean("open_webui_network_visible", enabled).apply()
        _openWebUINetworkVisible.value = enabled
    }
    
    private val _bigAGINetworkVisible = MutableStateFlow(prefs.getBoolean("big_agi_network_visible", false))
    val bigAGINetworkVisible = _bigAGINetworkVisible.asStateFlow()
    fun setBigAGINetworkVisible(enabled: Boolean) {
        prefs.edit().putBoolean("big_agi_network_visible", enabled).apply()
        _bigAGINetworkVisible.value = enabled
    }
    
    private val _oobaboogaNetworkVisible = MutableStateFlow(prefs.getBoolean("oobabooga_network_visible", false))
    val oobaboogaNetworkVisible = _oobaboogaNetworkVisible.asStateFlow()
    fun setOobaboogaNetworkVisible(enabled: Boolean) {
        prefs.edit().putBoolean("oobabooga_network_visible", enabled).apply()
        _oobaboogaNetworkVisible.value = enabled
    }
    
    private val _fastsdcpuNetworkVisible = MutableStateFlow(prefs.getBoolean("fastsdcpu_network_visible", false))
    val fastsdcpuNetworkVisible = _fastsdcpuNetworkVisible.asStateFlow()
    fun setFastsdcpuNetworkVisible(enabled: Boolean) {
        prefs.edit().putBoolean("fastsdcpu_network_visible", enabled).apply()
        _fastsdcpuNetworkVisible.value = enabled
    }

    private val _fastsdcpuMcpNetworkVisible = MutableStateFlow(prefs.getBoolean("fastsdcpu_mcp_network_visible", false))
    val fastsdcpuMcpNetworkVisible = _fastsdcpuMcpNetworkVisible.asStateFlow()
    fun setFastsdcpuMcpNetworkVisible(enabled: Boolean) {
        prefs.edit().putBoolean("fastsdcpu_mcp_network_visible", enabled).apply()
        _fastsdcpuMcpNetworkVisible.value = enabled
    }
    
    private val _a1111NetworkVisible = MutableStateFlow(prefs.getBoolean("a1111_network_visible", false))
    val a1111NetworkVisible = _a1111NetworkVisible.asStateFlow()
    fun setA1111NetworkVisible(enabled: Boolean) {
        prefs.edit().putBoolean("a1111_network_visible", enabled).apply()
        _a1111NetworkVisible.value = enabled
    }
    
    /**
     * Get network visibility for a tool by ID
     */
    fun getToolNetworkVisible(toolId: String): Boolean {
        return when (toolId) {
            "ollama" -> _ollamaNetworkVisible.value
            "open_webui" -> _openWebUINetworkVisible.value
            "big_agi" -> _bigAGINetworkVisible.value
            "oobabooga" -> _oobaboogaNetworkVisible.value
            "fastsdcpu" -> _fastsdcpuNetworkVisible.value
            "fastsdcpu_mcp" -> _fastsdcpuMcpNetworkVisible.value
            "a1111" -> _a1111NetworkVisible.value
            else -> false
        }
    }
    
    /**
     * Set network visibility for a tool by ID
     */
    fun setToolNetworkVisible(toolId: String, enabled: Boolean) {
        when (toolId) {
            "ollama" -> setOllamaNetworkVisible(enabled)
            "open_webui" -> setOpenWebUINetworkVisible(enabled)
            "big_agi" -> setBigAGINetworkVisible(enabled)
            "oobabooga" -> setOobaboogaNetworkVisible(enabled)
            "fastsdcpu" -> setFastsdcpuNetworkVisible(enabled)
            "fastsdcpu_mcp" -> setFastsdcpuMcpNetworkVisible(enabled)
            "a1111" -> setA1111NetworkVisible(enabled)
        }
    }
    
    // ========== AI Agent Per-Role Model Settings ==========
    
    // Orchestrator agent model (main agent that delegates)
    private val _agentOrchestratorModel = MutableStateFlow(prefs.getString("agent_orchestrator_model", "qwen3.5:9b") ?: "qwen3.5:9b")
    val agentOrchestratorModel = _agentOrchestratorModel.asStateFlow()
    fun setAgentOrchestratorModel(model: String) {
        prefs.edit().putString("agent_orchestrator_model", model).apply()
        _agentOrchestratorModel.value = model
    }
    
    // Planning-specialist models are independently configurable while
    // retaining the former inheritance choices as migration-safe defaults.
    private val _agentCodebaseScoutModel = MutableStateFlow(
        prefs.getString("agent_codebase_scout_model", null)
            ?.takeIf { it.isNotBlank() }
            ?: _agentOrchestratorModel.value
    )
    val agentCodebaseScoutModel = _agentCodebaseScoutModel.asStateFlow()
    fun setAgentCodebaseScoutModel(model: String) {
        val normalized = model.trim().ifBlank { _agentOrchestratorModel.value }
        prefs.edit().putString("agent_codebase_scout_model", normalized).apply()
        _agentCodebaseScoutModel.value = normalized
    }

    private val _agentResearcherModel = MutableStateFlow(
        prefs.getString("agent_researcher_model", null)
            ?.takeIf { it.isNotBlank() }
            ?: prefs.getString("agent_web_search_model", null)
                ?.takeIf { it.isNotBlank() }
            ?: _agentOrchestratorModel.value
    )
    val agentResearcherModel = _agentResearcherModel.asStateFlow()
    fun setAgentResearcherModel(model: String) {
        val normalized = model.trim().ifBlank { _agentOrchestratorModel.value }
        prefs.edit().putString("agent_researcher_model", normalized).apply()
        _agentResearcherModel.value = normalized
    }

    private val _agentPlannerModel = MutableStateFlow(
        prefs.getString("agent_planner_model", null)
            ?.takeIf { it.isNotBlank() }
            ?: _agentOrchestratorModel.value
    )
    val agentPlannerModel = _agentPlannerModel.asStateFlow()
    fun setAgentPlannerModel(model: String) {
        val normalized = model.trim().ifBlank { _agentOrchestratorModel.value }
        prefs.edit().putString("agent_planner_model", normalized).apply()
        _agentPlannerModel.value = normalized
    }

    // Coder agent model (writes/edits code)
    private val _agentCoderModel = MutableStateFlow(prefs.getString("agent_coder_model", "qwen3.5:9b") ?: "qwen3.5:9b")
    val agentCoderModel = _agentCoderModel.asStateFlow()
    fun setAgentCoderModel(model: String) {
        prefs.edit().putString("agent_coder_model", model).apply()
        _agentCoderModel.value = model
    }
    
    // Reviewer agent model (reviews code)
    private val _agentReviewerModel = MutableStateFlow(prefs.getString("agent_reviewer_model", "qwen3.5:9b") ?: "qwen3.5:9b")
    val agentReviewerModel = _agentReviewerModel.asStateFlow()
    fun setAgentReviewerModel(model: String) {
        prefs.edit().putString("agent_reviewer_model", model).apply()
        _agentReviewerModel.value = model
    }
    
    // Executor agent model (runs commands)
    private val _agentExecutorModel = MutableStateFlow(prefs.getString("agent_executor_model", "qwen3.5:9b") ?: "qwen3.5:9b")
    val agentExecutorModel = _agentExecutorModel.asStateFlow()
    fun setAgentExecutorModel(model: String) {
        prefs.edit().putString("agent_executor_model", model).apply()
        _agentExecutorModel.value = model
    }
    
    // Summarizer agent model
    private val _agentSummarizerModel = MutableStateFlow(prefs.getString("agent_summarizer_model", "qwen3.5:9b") ?: "qwen3.5:9b")
    val agentSummarizerModel = _agentSummarizerModel.asStateFlow()
    fun setAgentSummarizerModel(model: String) {
        prefs.edit().putString("agent_summarizer_model", model).apply()
        _agentSummarizerModel.value = model
    }

    // Visual tester agent model (observes/interacts with local WebUI previews only)
    private val _agentVisualTesterModel = MutableStateFlow(prefs.getString("agent_visual_tester_model", "qwen3.5:9b") ?: "qwen3.5:9b")
    val agentVisualTesterModel = _agentVisualTesterModel.asStateFlow()
    fun setAgentVisualTesterModel(model: String) {
        prefs.edit().putString("agent_visual_tester_model", model).apply()
        _agentVisualTesterModel.value = model
    }

    private val _agentVisualTestingEnabled = MutableStateFlow(prefs.getBoolean("agent_visual_testing_enabled", true))
    val agentVisualTestingEnabled = _agentVisualTestingEnabled.asStateFlow()
    fun setAgentVisualTestingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_visual_testing_enabled", enabled).apply()
        _agentVisualTestingEnabled.value = enabled
    }

    // Summarizer Thinking
    private val _agentSummarizerThinkingEnabled = MutableStateFlow(prefs.getBoolean("agent_summarizer_thinking_enabled", true))
    val agentSummarizerThinkingEnabled = _agentSummarizerThinkingEnabled.asStateFlow()
    fun setAgentSummarizerThinkingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_summarizer_thinking_enabled", enabled).apply()
        _agentSummarizerThinkingEnabled.value = enabled
    }

    // Per-agent vision toggles
    private val _agentOrchestratorVisionEnabled = MutableStateFlow(prefs.getBoolean("agent_orchestrator_vision_enabled", true))
    val agentOrchestratorVisionEnabled = _agentOrchestratorVisionEnabled.asStateFlow()
    fun setAgentOrchestratorVisionEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_orchestrator_vision_enabled", enabled).apply()
        _agentOrchestratorVisionEnabled.value = enabled
    }

    private val _agentCoderVisionEnabled = MutableStateFlow(prefs.getBoolean("agent_coder_vision_enabled", false))
    val agentCoderVisionEnabled = _agentCoderVisionEnabled.asStateFlow()
    fun setAgentCoderVisionEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_coder_vision_enabled", enabled).apply()
        _agentCoderVisionEnabled.value = enabled
    }

    private val _agentReviewerVisionEnabled = MutableStateFlow(prefs.getBoolean("agent_reviewer_vision_enabled", false))
    val agentReviewerVisionEnabled = _agentReviewerVisionEnabled.asStateFlow()
    fun setAgentReviewerVisionEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_reviewer_vision_enabled", enabled).apply()
        _agentReviewerVisionEnabled.value = enabled
    }

    private val _agentExecutorVisionEnabled = MutableStateFlow(prefs.getBoolean("agent_executor_vision_enabled", false))
    val agentExecutorVisionEnabled = _agentExecutorVisionEnabled.asStateFlow()
    fun setAgentExecutorVisionEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_executor_vision_enabled", enabled).apply()
        _agentExecutorVisionEnabled.value = enabled
    }

    private val _agentSummarizerVisionEnabled = MutableStateFlow(prefs.getBoolean("agent_summarizer_vision_enabled", false))
    val agentSummarizerVisionEnabled = _agentSummarizerVisionEnabled.asStateFlow()
    fun setAgentSummarizerVisionEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_summarizer_vision_enabled", enabled).apply()
        _agentSummarizerVisionEnabled.value = enabled
    }

    private val _agentVisualTesterVisionEnabled = MutableStateFlow(prefs.getBoolean("agent_visual_tester_vision_enabled", true))
    val agentVisualTesterVisionEnabled = _agentVisualTesterVisionEnabled.asStateFlow()
    fun setAgentVisualTesterVisionEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_visual_tester_vision_enabled", enabled).apply()
        _agentVisualTesterVisionEnabled.value = enabled
    }

    // Shared agent image-generation tool settings
    private val _agentImageGenerationToolEnabled = MutableStateFlow(prefs.getBoolean("agent_image_generation_tool_enabled", true))
    val agentImageGenerationToolEnabled = _agentImageGenerationToolEnabled.asStateFlow()
    fun setAgentImageGenerationToolEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_image_generation_tool_enabled", enabled).apply()
        _agentImageGenerationToolEnabled.value = enabled
    }

    private val _agentImageGenerationEngine = MutableStateFlow(
        prefs.getString("agent_image_generation_engine", "ONNX") ?: "ONNX"
    )
    val agentImageGenerationEngine = _agentImageGenerationEngine.asStateFlow()
    fun setAgentImageGenerationEngine(engine: String) {
        val normalized = when (engine.trim().uppercase(Locale.US)) {
            "SD" -> "SD"
            else -> "ONNX"
        }
        prefs.edit().putString("agent_image_generation_engine", normalized).apply()
        _agentImageGenerationEngine.value = normalized
    }

    private val _agentImageGenerationModel = MutableStateFlow(prefs.getString("agent_image_generation_model", null))
    val agentImageGenerationModel = _agentImageGenerationModel.asStateFlow()
    fun setAgentImageGenerationModel(model: String?) {
        prefs.edit().putString("agent_image_generation_model", model).apply()
        _agentImageGenerationModel.value = model
    }

    private val _agentImageGenerationSteps = MutableStateFlow(prefs.getInt("agent_image_generation_steps", 20))
    val agentImageGenerationSteps = _agentImageGenerationSteps.asStateFlow()
    fun setAgentImageGenerationSteps(steps: Int) {
        val normalized = steps.coerceAtLeast(1)
        prefs.edit().putInt("agent_image_generation_steps", normalized).apply()
        _agentImageGenerationSteps.value = normalized
    }

    private val _agentImageGenerationCfg = MutableStateFlow(prefs.getFloat("agent_image_generation_cfg", 6.5f))
    val agentImageGenerationCfg = _agentImageGenerationCfg.asStateFlow()
    fun setAgentImageGenerationCfg(cfg: Float) {
        val normalized = cfg.coerceAtLeast(0.1f)
        prefs.edit().putFloat("agent_image_generation_cfg", normalized).apply()
        _agentImageGenerationCfg.value = normalized
    }

    private val _agentImageGenerationResolution = MutableStateFlow(
        prefs.getString("agent_image_generation_resolution", "512x512") ?: "512x512"
    )
    val agentImageGenerationResolution = _agentImageGenerationResolution.asStateFlow()
    fun setAgentImageGenerationResolution(resolution: String) {
        val normalized = resolution.ifBlank { "512x512" }
        prefs.edit().putString("agent_image_generation_resolution", normalized).apply()
        _agentImageGenerationResolution.value = normalized
    }

    private val _agentSdImageGenerationModel = MutableStateFlow(prefs.getString("agent_sd_image_generation_model", null))
    val agentSdImageGenerationModel = _agentSdImageGenerationModel.asStateFlow()
    fun setAgentSdImageGenerationModel(model: String?) {
        prefs.edit().putString("agent_sd_image_generation_model", model?.takeIf { it.isNotBlank() }).apply()
        _agentSdImageGenerationModel.value = model?.takeIf { it.isNotBlank() }
    }

    private val _agentSdImageGenerationVae = MutableStateFlow(prefs.getString("agent_sd_image_generation_vae", null))
    val agentSdImageGenerationVae = _agentSdImageGenerationVae.asStateFlow()
    fun setAgentSdImageGenerationVae(model: String?) {
        prefs.edit().putString("agent_sd_image_generation_vae", model?.takeIf { it.isNotBlank() }).apply()
        _agentSdImageGenerationVae.value = model?.takeIf { it.isNotBlank() }
    }

    private val _agentSdImageGenerationTae = MutableStateFlow(prefs.getString("agent_sd_image_generation_tae", null))
    val agentSdImageGenerationTae = _agentSdImageGenerationTae.asStateFlow()
    fun setAgentSdImageGenerationTae(model: String?) {
        prefs.edit().putString("agent_sd_image_generation_tae", model?.takeIf { it.isNotBlank() }).apply()
        _agentSdImageGenerationTae.value = model?.takeIf { it.isNotBlank() }
    }

    private val _agentSdImageGenerationClipL = MutableStateFlow(prefs.getString("agent_sd_image_generation_clip_l", null))
    val agentSdImageGenerationClipL = _agentSdImageGenerationClipL.asStateFlow()
    fun setAgentSdImageGenerationClipL(model: String?) {
        prefs.edit().putString("agent_sd_image_generation_clip_l", model?.takeIf { it.isNotBlank() }).apply()
        _agentSdImageGenerationClipL.value = model?.takeIf { it.isNotBlank() }
    }

    private val _agentSdImageGenerationClipG = MutableStateFlow(prefs.getString("agent_sd_image_generation_clip_g", null))
    val agentSdImageGenerationClipG = _agentSdImageGenerationClipG.asStateFlow()
    fun setAgentSdImageGenerationClipG(model: String?) {
        prefs.edit().putString("agent_sd_image_generation_clip_g", model?.takeIf { it.isNotBlank() }).apply()
        _agentSdImageGenerationClipG.value = model?.takeIf { it.isNotBlank() }
    }

    private val _agentSdImageGenerationT5xxl = MutableStateFlow(prefs.getString("agent_sd_image_generation_t5xxl", null))
    val agentSdImageGenerationT5xxl = _agentSdImageGenerationT5xxl.asStateFlow()
    fun setAgentSdImageGenerationT5xxl(model: String?) {
        prefs.edit().putString("agent_sd_image_generation_t5xxl", model?.takeIf { it.isNotBlank() }).apply()
        _agentSdImageGenerationT5xxl.value = model?.takeIf { it.isNotBlank() }
    }

    private val _agentSdImageGenerationLlm = MutableStateFlow(prefs.getString("agent_sd_image_generation_llm", null))
    val agentSdImageGenerationLlm = _agentSdImageGenerationLlm.asStateFlow()
    fun setAgentSdImageGenerationLlm(model: String?) {
        prefs.edit().putString("agent_sd_image_generation_llm", model?.takeIf { it.isNotBlank() }).apply()
        _agentSdImageGenerationLlm.value = model?.takeIf { it.isNotBlank() }
    }

    private val _agentSdImageGenerationLlmVision = MutableStateFlow(prefs.getString("agent_sd_image_generation_llm_vision", null))
    val agentSdImageGenerationLlmVision = _agentSdImageGenerationLlmVision.asStateFlow()
    fun setAgentSdImageGenerationLlmVision(model: String?) {
        prefs.edit().putString("agent_sd_image_generation_llm_vision", model?.takeIf { it.isNotBlank() }).apply()
        _agentSdImageGenerationLlmVision.value = model?.takeIf { it.isNotBlank() }
    }

    private val _agentSdImageGenerationPhotoMaker = MutableStateFlow(prefs.getString("agent_sd_image_generation_photomaker", null))
    val agentSdImageGenerationPhotoMaker = _agentSdImageGenerationPhotoMaker.asStateFlow()
    fun setAgentSdImageGenerationPhotoMaker(model: String?) {
        prefs.edit().putString("agent_sd_image_generation_photomaker", model?.takeIf { it.isNotBlank() }).apply()
        _agentSdImageGenerationPhotoMaker.value = model?.takeIf { it.isNotBlank() }
    }

    private val _agentSdImageGenerationWidth = MutableStateFlow(prefs.getInt("agent_sd_image_generation_width", 512))
    val agentSdImageGenerationWidth = _agentSdImageGenerationWidth.asStateFlow()
    fun setAgentSdImageGenerationWidth(width: Int) {
        val normalized = width.coerceIn(256, 1024)
        prefs.edit().putInt("agent_sd_image_generation_width", normalized).apply()
        _agentSdImageGenerationWidth.value = normalized
    }

    private val _agentSdImageGenerationHeight = MutableStateFlow(prefs.getInt("agent_sd_image_generation_height", 512))
    val agentSdImageGenerationHeight = _agentSdImageGenerationHeight.asStateFlow()
    fun setAgentSdImageGenerationHeight(height: Int) {
        val normalized = height.coerceIn(256, 1024)
        prefs.edit().putInt("agent_sd_image_generation_height", normalized).apply()
        _agentSdImageGenerationHeight.value = normalized
    }

    private val _agentSdImageGenerationSteps = MutableStateFlow(prefs.getInt("agent_sd_image_generation_steps", 20))
    val agentSdImageGenerationSteps = _agentSdImageGenerationSteps.asStateFlow()
    fun setAgentSdImageGenerationSteps(steps: Int) {
        val normalized = steps.coerceIn(1, 50)
        prefs.edit().putInt("agent_sd_image_generation_steps", normalized).apply()
        _agentSdImageGenerationSteps.value = normalized
    }

    private val _agentSdImageGenerationCfg = MutableStateFlow(prefs.getFloat("agent_sd_image_generation_cfg", 7.0f))
    val agentSdImageGenerationCfg = _agentSdImageGenerationCfg.asStateFlow()
    fun setAgentSdImageGenerationCfg(cfg: Float) {
        val normalized = cfg.coerceIn(1f, 20f)
        prefs.edit().putFloat("agent_sd_image_generation_cfg", normalized).apply()
        _agentSdImageGenerationCfg.value = normalized
    }

    private val _agentSdImageGenerationSampler = MutableStateFlow(
        prefs.getString("agent_sd_image_generation_sampler", "EULER_A") ?: "EULER_A"
    )
    val agentSdImageGenerationSampler = _agentSdImageGenerationSampler.asStateFlow()
    fun setAgentSdImageGenerationSampler(sampler: String) {
        val normalized = sampler.trim().ifBlank { "EULER_A" }
        prefs.edit().putString("agent_sd_image_generation_sampler", normalized).apply()
        _agentSdImageGenerationSampler.value = normalized
    }

    private val _agentSdImageGenerationSeed = MutableStateFlow(
        prefs.getString("agent_sd_image_generation_seed", "") ?: ""
    )
    val agentSdImageGenerationSeed = _agentSdImageGenerationSeed.asStateFlow()
    fun setAgentSdImageGenerationSeed(seed: String) {
        val normalized = seed.trim()
        prefs.edit().putString("agent_sd_image_generation_seed", normalized).apply()
        _agentSdImageGenerationSeed.value = normalized
    }

    private val _agentSdImageGenerationNegativePrompt = MutableStateFlow(
        prefs.getString("agent_sd_image_generation_negative_prompt", "") ?: ""
    )
    val agentSdImageGenerationNegativePrompt = _agentSdImageGenerationNegativePrompt.asStateFlow()
    fun setAgentSdImageGenerationNegativePrompt(prompt: String) {
        prefs.edit().putString("agent_sd_image_generation_negative_prompt", prompt).apply()
        _agentSdImageGenerationNegativePrompt.value = prompt
    }

    private val _agentSdImageGenerationThreads = MutableStateFlow(prefs.getInt("agent_sd_image_generation_threads", -1))
    val agentSdImageGenerationThreads = _agentSdImageGenerationThreads.asStateFlow()
    fun setAgentSdImageGenerationThreads(threads: Int) {
        val normalized = threads.coerceIn(-1, 16)
        prefs.edit().putInt("agent_sd_image_generation_threads", normalized).apply()
        _agentSdImageGenerationThreads.value = normalized
    }

    private val _agentSdImageGenerationFlowShift = MutableStateFlow(
        prefs.getString("agent_sd_image_generation_flow_shift", "") ?: ""
    )
    val agentSdImageGenerationFlowShift = _agentSdImageGenerationFlowShift.asStateFlow()
    fun setAgentSdImageGenerationFlowShift(value: String) {
        prefs.edit().putString("agent_sd_image_generation_flow_shift", value.trim()).apply()
        _agentSdImageGenerationFlowShift.value = value.trim()
    }

    private val _agentSdImageGenerationDiffusionFa = MutableStateFlow(
        prefs.getBoolean("agent_sd_image_generation_diffusion_fa", false)
    )
    val agentSdImageGenerationDiffusionFa = _agentSdImageGenerationDiffusionFa.asStateFlow()
    fun setAgentSdImageGenerationDiffusionFa(enabled: Boolean) {
        prefs.edit().putBoolean("agent_sd_image_generation_diffusion_fa", enabled).apply()
        _agentSdImageGenerationDiffusionFa.value = enabled
    }

    private val _agentSdImageGenerationMmap = MutableStateFlow(
        prefs.getBoolean("agent_sd_image_generation_mmap", false)
    )
    val agentSdImageGenerationMmap = _agentSdImageGenerationMmap.asStateFlow()
    fun setAgentSdImageGenerationMmap(enabled: Boolean) {
        prefs.edit().putBoolean("agent_sd_image_generation_mmap", enabled).apply()
        _agentSdImageGenerationMmap.value = enabled
    }

    private val _agentSdImageGenerationVaeConvDirect = MutableStateFlow(
        prefs.getBoolean("agent_sd_image_generation_vae_conv_direct", false)
    )
    val agentSdImageGenerationVaeConvDirect = _agentSdImageGenerationVaeConvDirect.asStateFlow()
    fun setAgentSdImageGenerationVaeConvDirect(enabled: Boolean) {
        prefs.edit().putBoolean("agent_sd_image_generation_vae_conv_direct", enabled).apply()
        _agentSdImageGenerationVaeConvDirect.value = enabled
    }

    private val _agentSdImageGenerationQwenZeroCondT = MutableStateFlow(
        prefs.getBoolean("agent_sd_image_generation_qwen_zero_cond_t", false)
    )
    val agentSdImageGenerationQwenZeroCondT = _agentSdImageGenerationQwenZeroCondT.asStateFlow()
    fun setAgentSdImageGenerationQwenZeroCondT(enabled: Boolean) {
        prefs.edit().putBoolean("agent_sd_image_generation_qwen_zero_cond_t", enabled).apply()
        _agentSdImageGenerationQwenZeroCondT.value = enabled
    }

    private val _agentSdImageGenerationChromaDisableDitMask = MutableStateFlow(
        prefs.getBoolean("agent_sd_image_generation_chroma_disable_dit_mask", false)
    )
    val agentSdImageGenerationChromaDisableDitMask = _agentSdImageGenerationChromaDisableDitMask.asStateFlow()
    fun setAgentSdImageGenerationChromaDisableDitMask(enabled: Boolean) {
        prefs.edit().putBoolean("agent_sd_image_generation_chroma_disable_dit_mask", enabled).apply()
        _agentSdImageGenerationChromaDisableDitMask.value = enabled
    }

    // Shared agent background-removal tool settings
    private val _agentBackgroundRemovalToolEnabled = MutableStateFlow(prefs.getBoolean("agent_background_removal_tool_enabled", true))
    val agentBackgroundRemovalToolEnabled = _agentBackgroundRemovalToolEnabled.asStateFlow()
    fun setAgentBackgroundRemovalToolEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_background_removal_tool_enabled", enabled).apply()
        _agentBackgroundRemovalToolEnabled.value = enabled
    }

    private val _agentBackgroundRemovalModel = MutableStateFlow(prefs.getString("agent_background_removal_model", null))
    val agentBackgroundRemovalModel = _agentBackgroundRemovalModel.asStateFlow()
    fun setAgentBackgroundRemovalModel(model: String?) {
        prefs.edit().putString("agent_background_removal_model", model?.takeIf { it.isNotBlank() }).apply()
        _agentBackgroundRemovalModel.value = model?.takeIf { it.isNotBlank() }
    }

    private val _agentBackgroundRemovalBackend = MutableStateFlow(
        prefs.getString("agent_background_removal_backend", "CPU") ?: "CPU"
    )
    val agentBackgroundRemovalBackend = _agentBackgroundRemovalBackend.asStateFlow()
    fun setAgentBackgroundRemovalBackend(backend: String) {
        val normalized = backend.ifBlank { "CPU" }
        prefs.edit().putString("agent_background_removal_backend", normalized).apply()
        _agentBackgroundRemovalBackend.value = normalized
    }

    private val _agentBackgroundRemovalRuntimeThreads = MutableStateFlow(
        prefs.getInt("agent_background_removal_runtime_threads", 0)
    )
    val agentBackgroundRemovalRuntimeThreads = _agentBackgroundRemovalRuntimeThreads.asStateFlow()
    fun setAgentBackgroundRemovalRuntimeThreads(value: Int) {
        val normalized = value.coerceIn(0, 16)
        prefs.edit().putInt("agent_background_removal_runtime_threads", normalized).apply()
        _agentBackgroundRemovalRuntimeThreads.value = normalized
    }

    private val _agentBackgroundRemovalGraphOptimization = MutableStateFlow(
        prefs.getString("agent_background_removal_graph_optimization", "ALL") ?: "ALL"
    )
    val agentBackgroundRemovalGraphOptimization = _agentBackgroundRemovalGraphOptimization.asStateFlow()
    fun setAgentBackgroundRemovalGraphOptimization(value: String) {
        val normalized = value.ifBlank { "ALL" }
        prefs.edit().putString("agent_background_removal_graph_optimization", normalized).apply()
        _agentBackgroundRemovalGraphOptimization.value = normalized
    }

    private val _agentBackgroundRemovalResizeBeforeProcessing = MutableStateFlow(
        prefs.getBoolean("agent_background_removal_resize_before_processing", true)
    )
    val agentBackgroundRemovalResizeBeforeProcessing = _agentBackgroundRemovalResizeBeforeProcessing.asStateFlow()
    fun setAgentBackgroundRemovalResizeBeforeProcessing(enabled: Boolean) {
        prefs.edit().putBoolean("agent_background_removal_resize_before_processing", enabled).apply()
        _agentBackgroundRemovalResizeBeforeProcessing.value = enabled
    }

    private val _agentBackgroundRemovalResizeMaxEdge = MutableStateFlow(
        prefs.getInt("agent_background_removal_resize_max_edge", 512)
    )
    val agentBackgroundRemovalResizeMaxEdge = _agentBackgroundRemovalResizeMaxEdge.asStateFlow()
    fun setAgentBackgroundRemovalResizeMaxEdge(value: Int) {
        val normalized = value.coerceIn(128, 2048)
        prefs.edit().putInt("agent_background_removal_resize_max_edge", normalized).apply()
        _agentBackgroundRemovalResizeMaxEdge.value = normalized
    }

    private val _agentBackgroundRemovalAlphaThreshold = MutableStateFlow(
        prefs.getFloat("agent_background_removal_alpha_threshold", 0.5f)
    )
    val agentBackgroundRemovalAlphaThreshold = _agentBackgroundRemovalAlphaThreshold.asStateFlow()
    fun setAgentBackgroundRemovalAlphaThreshold(value: Float) {
        val normalized = value.coerceIn(0f, 1f)
        prefs.edit().putFloat("agent_background_removal_alpha_threshold", normalized).apply()
        _agentBackgroundRemovalAlphaThreshold.value = normalized
    }

    private val _agentBackgroundRemovalFeatherRadius = MutableStateFlow(
        prefs.getInt("agent_background_removal_feather_radius", 1)
    )
    val agentBackgroundRemovalFeatherRadius = _agentBackgroundRemovalFeatherRadius.asStateFlow()
    fun setAgentBackgroundRemovalFeatherRadius(value: Int) {
        val normalized = value.coerceIn(0, 16)
        prefs.edit().putInt("agent_background_removal_feather_radius", normalized).apply()
        _agentBackgroundRemovalFeatherRadius.value = normalized
    }

    private val _agentBackgroundRemovalMaskSoftness = MutableStateFlow(
        prefs.getFloat("agent_background_removal_mask_softness", 1f)
    )
    val agentBackgroundRemovalMaskSoftness = _agentBackgroundRemovalMaskSoftness.asStateFlow()
    fun setAgentBackgroundRemovalMaskSoftness(value: Float) {
        val normalized = value.coerceIn(0f, 1f)
        prefs.edit().putFloat("agent_background_removal_mask_softness", normalized).apply()
        _agentBackgroundRemovalMaskSoftness.value = normalized
    }

    private val _agentBackgroundRemovalMaskContrast = MutableStateFlow(
        prefs.getFloat("agent_background_removal_mask_contrast", 1f)
    )
    val agentBackgroundRemovalMaskContrast = _agentBackgroundRemovalMaskContrast.asStateFlow()
    fun setAgentBackgroundRemovalMaskContrast(value: Float) {
        val normalized = value.coerceIn(0.25f, 4f)
        prefs.edit().putFloat("agent_background_removal_mask_contrast", normalized).apply()
        _agentBackgroundRemovalMaskContrast.value = normalized
    }

    private val _agentBackgroundRemovalExportMask = MutableStateFlow(
        prefs.getBoolean("agent_background_removal_export_mask", false)
    )
    val agentBackgroundRemovalExportMask = _agentBackgroundRemovalExportMask.asStateFlow()
    fun setAgentBackgroundRemovalExportMask(enabled: Boolean) {
        prefs.edit().putBoolean("agent_background_removal_export_mask", enabled).apply()
        _agentBackgroundRemovalExportMask.value = enabled
    }

    // Native chat image-generation tool settings. These intentionally do not reuse
    // the AI Agent image-generation preset so chat experiments can stay isolated.
    private val _nativeChatImageGenerationModel = MutableStateFlow(prefs.getString("native_chat_image_generation_model", null))
    val nativeChatImageGenerationModel = _nativeChatImageGenerationModel.asStateFlow()
    fun setNativeChatImageGenerationModel(model: String?) {
        prefs.edit().putString("native_chat_image_generation_model", model?.takeIf { it.isNotBlank() }).apply()
        _nativeChatImageGenerationModel.value = model?.takeIf { it.isNotBlank() }
    }

    private val _nativeChatImageGenerationWidth = MutableStateFlow(prefs.getInt("native_chat_image_generation_width", 512))
    val nativeChatImageGenerationWidth = _nativeChatImageGenerationWidth.asStateFlow()
    fun setNativeChatImageGenerationWidth(width: Int) {
        val normalized = width.coerceAtLeast(64)
        prefs.edit().putInt("native_chat_image_generation_width", normalized).apply()
        _nativeChatImageGenerationWidth.value = normalized
    }

    private val _nativeChatImageGenerationHeight = MutableStateFlow(prefs.getInt("native_chat_image_generation_height", 512))
    val nativeChatImageGenerationHeight = _nativeChatImageGenerationHeight.asStateFlow()
    fun setNativeChatImageGenerationHeight(height: Int) {
        val normalized = height.coerceAtLeast(64)
        prefs.edit().putInt("native_chat_image_generation_height", normalized).apply()
        _nativeChatImageGenerationHeight.value = normalized
    }

    private val _nativeChatImageGenerationSteps = MutableStateFlow(prefs.getInt("native_chat_image_generation_steps", 20))
    val nativeChatImageGenerationSteps = _nativeChatImageGenerationSteps.asStateFlow()
    fun setNativeChatImageGenerationSteps(steps: Int) {
        val normalized = steps.coerceIn(1, 150)
        prefs.edit().putInt("native_chat_image_generation_steps", normalized).apply()
        _nativeChatImageGenerationSteps.value = normalized
    }

    private val _nativeChatImageGenerationCfg = MutableStateFlow(prefs.getFloat("native_chat_image_generation_cfg", 6.5f))
    val nativeChatImageGenerationCfg = _nativeChatImageGenerationCfg.asStateFlow()
    fun setNativeChatImageGenerationCfg(cfg: Float) {
        val normalized = cfg.coerceIn(0.1f, 30f)
        prefs.edit().putFloat("native_chat_image_generation_cfg", normalized).apply()
        _nativeChatImageGenerationCfg.value = normalized
    }

    private val _nativeChatImageGenerationSeed = MutableStateFlow(
        prefs.getString("native_chat_image_generation_seed", "") ?: ""
    )
    val nativeChatImageGenerationSeed = _nativeChatImageGenerationSeed.asStateFlow()
    fun setNativeChatImageGenerationSeed(seed: String) {
        val normalized = seed.trim()
        prefs.edit().putString("native_chat_image_generation_seed", normalized).apply()
        _nativeChatImageGenerationSeed.value = normalized
    }

    private val _nativeChatImageGenerationNegativePrompt = MutableStateFlow(
        prefs.getString("native_chat_image_generation_negative_prompt", "") ?: ""
    )
    val nativeChatImageGenerationNegativePrompt = _nativeChatImageGenerationNegativePrompt.asStateFlow()
    fun setNativeChatImageGenerationNegativePrompt(prompt: String) {
        prefs.edit().putString("native_chat_image_generation_negative_prompt", prompt).apply()
        _nativeChatImageGenerationNegativePrompt.value = prompt
    }

    private val _nativeChatImageGenerationBackend = MutableStateFlow(
        enumPref("native_chat_image_generation_backend", OnnxRuntimeBackend.CPU)
    )
    val nativeChatImageGenerationBackend = _nativeChatImageGenerationBackend.asStateFlow()
    fun setNativeChatImageGenerationBackend(backend: OnnxRuntimeBackend) {
        prefs.edit().putString("native_chat_image_generation_backend", backend.name).apply()
        _nativeChatImageGenerationBackend.value = backend
    }

    private val _nativeChatImageGenerationRuntimeThreads = MutableStateFlow(
        optionalIntPref("native_chat_image_generation_runtime_threads")
    )
    val nativeChatImageGenerationRuntimeThreads = _nativeChatImageGenerationRuntimeThreads.asStateFlow()
    fun setNativeChatImageGenerationRuntimeThreads(threads: Int?) {
        setOptionalIntPref("native_chat_image_generation_runtime_threads", threads?.coerceAtLeast(1))
        _nativeChatImageGenerationRuntimeThreads.value = threads?.coerceAtLeast(1)
    }

    private val _nativeChatImageGenerationGraphOptimizationLevel = MutableStateFlow(
        enumPref("native_chat_image_generation_graph_optimization_level", OnnxGraphOptimizationLevel.ALL)
    )
    val nativeChatImageGenerationGraphOptimizationLevel = _nativeChatImageGenerationGraphOptimizationLevel.asStateFlow()
    fun setNativeChatImageGenerationGraphOptimizationLevel(level: OnnxGraphOptimizationLevel) {
        prefs.edit().putString("native_chat_image_generation_graph_optimization_level", level.name).apply()
        _nativeChatImageGenerationGraphOptimizationLevel.value = level
    }

    private val _nativeChatImageGenerationUnetBackendOverride = MutableStateFlow(
        enumPref("native_chat_image_generation_unet_backend_override", OnnxBackendOverride.DEFAULT)
    )
    val nativeChatImageGenerationUnetBackendOverride = _nativeChatImageGenerationUnetBackendOverride.asStateFlow()
    fun setNativeChatImageGenerationUnetBackendOverride(override: OnnxBackendOverride) {
        prefs.edit().putString("native_chat_image_generation_unet_backend_override", override.name).apply()
        _nativeChatImageGenerationUnetBackendOverride.value = override
    }

    private val _nativeChatImageGenerationVaeDecoderBackendOverride = MutableStateFlow(
        enumPref("native_chat_image_generation_vae_decoder_backend_override", OnnxBackendOverride.DEFAULT)
    )
    val nativeChatImageGenerationVaeDecoderBackendOverride = _nativeChatImageGenerationVaeDecoderBackendOverride.asStateFlow()
    fun setNativeChatImageGenerationVaeDecoderBackendOverride(override: OnnxBackendOverride) {
        prefs.edit().putString("native_chat_image_generation_vae_decoder_backend_override", override.name).apply()
        _nativeChatImageGenerationVaeDecoderBackendOverride.value = override
    }

    private val _nativeChatImageGenerationVaeEncoderBackendOverride = MutableStateFlow(
        enumPref("native_chat_image_generation_vae_encoder_backend_override", OnnxBackendOverride.DEFAULT)
    )
    val nativeChatImageGenerationVaeEncoderBackendOverride = _nativeChatImageGenerationVaeEncoderBackendOverride.asStateFlow()
    fun setNativeChatImageGenerationVaeEncoderBackendOverride(override: OnnxBackendOverride) {
        prefs.edit().putString("native_chat_image_generation_vae_encoder_backend_override", override.name).apply()
        _nativeChatImageGenerationVaeEncoderBackendOverride.value = override
    }

    private val _nativeChatImageGenerationIntraOpThreads = MutableStateFlow(
        optionalIntPref("native_chat_image_generation_intra_op_threads")
    )
    val nativeChatImageGenerationIntraOpThreads = _nativeChatImageGenerationIntraOpThreads.asStateFlow()
    fun setNativeChatImageGenerationIntraOpThreads(threads: Int?) {
        setOptionalIntPref("native_chat_image_generation_intra_op_threads", threads?.coerceAtLeast(1))
        _nativeChatImageGenerationIntraOpThreads.value = threads?.coerceAtLeast(1)
    }

    private val _nativeChatImageGenerationInterOpThreads = MutableStateFlow(
        optionalIntPref("native_chat_image_generation_inter_op_threads")
    )
    val nativeChatImageGenerationInterOpThreads = _nativeChatImageGenerationInterOpThreads.asStateFlow()
    fun setNativeChatImageGenerationInterOpThreads(threads: Int?) {
        setOptionalIntPref("native_chat_image_generation_inter_op_threads", threads?.coerceAtLeast(1))
        _nativeChatImageGenerationInterOpThreads.value = threads?.coerceAtLeast(1)
    }

    private val _nativeChatImageGenerationExecutionMode = MutableStateFlow(
        enumPref("native_chat_image_generation_execution_mode", OnnxExecutionMode.SEQUENTIAL)
    )
    val nativeChatImageGenerationExecutionMode = _nativeChatImageGenerationExecutionMode.asStateFlow()
    fun setNativeChatImageGenerationExecutionMode(mode: OnnxExecutionMode) {
        prefs.edit().putString("native_chat_image_generation_execution_mode", mode.name).apply()
        _nativeChatImageGenerationExecutionMode.value = mode
    }

    private val _nativeChatImageGenerationMemoryPatternOptimization = MutableStateFlow(
        prefs.getBoolean("native_chat_image_generation_memory_pattern_optimization", true)
    )
    val nativeChatImageGenerationMemoryPatternOptimization = _nativeChatImageGenerationMemoryPatternOptimization.asStateFlow()
    fun setNativeChatImageGenerationMemoryPatternOptimization(enabled: Boolean) {
        prefs.edit().putBoolean("native_chat_image_generation_memory_pattern_optimization", enabled).apply()
        _nativeChatImageGenerationMemoryPatternOptimization.value = enabled
    }

    private val _nativeChatImageGenerationCpuArenaAllocator = MutableStateFlow(
        prefs.getBoolean("native_chat_image_generation_cpu_arena_allocator", true)
    )
    val nativeChatImageGenerationCpuArenaAllocator = _nativeChatImageGenerationCpuArenaAllocator.asStateFlow()
    fun setNativeChatImageGenerationCpuArenaAllocator(enabled: Boolean) {
        prefs.edit().putBoolean("native_chat_image_generation_cpu_arena_allocator", enabled).apply()
        _nativeChatImageGenerationCpuArenaAllocator.value = enabled
    }

    private val _nativeChatImageGenerationNnapiCpuDisabled = MutableStateFlow(
        prefs.getBoolean("native_chat_image_generation_nnapi_cpu_disabled", true)
    )
    val nativeChatImageGenerationNnapiCpuDisabled = _nativeChatImageGenerationNnapiCpuDisabled.asStateFlow()
    fun setNativeChatImageGenerationNnapiCpuDisabled(enabled: Boolean) {
        prefs.edit().putBoolean("native_chat_image_generation_nnapi_cpu_disabled", enabled).apply()
        _nativeChatImageGenerationNnapiCpuDisabled.value = enabled
    }

    private val _nativeChatImageGenerationNnapiUseFp16 = MutableStateFlow(
        prefs.getBoolean("native_chat_image_generation_nnapi_use_fp16", false)
    )
    val nativeChatImageGenerationNnapiUseFp16 = _nativeChatImageGenerationNnapiUseFp16.asStateFlow()
    fun setNativeChatImageGenerationNnapiUseFp16(enabled: Boolean) {
        prefs.edit().putBoolean("native_chat_image_generation_nnapi_use_fp16", enabled).apply()
        _nativeChatImageGenerationNnapiUseFp16.value = enabled
    }
    
    /**
     * Get model for a specific agent role
     */
    fun getAgentModelForRole(role: String): String {
        return when (role.uppercase()) {
            "ORCHESTRATOR" -> _agentOrchestratorModel.value
            "CODEBASE_SCOUT" -> _agentCodebaseScoutModel.value
            "RESEARCHER" -> _agentResearcherModel.value
            "PLANNER" -> _agentPlannerModel.value
            "CODER" -> _agentCoderModel.value
            "REVIEWER" -> _agentReviewerModel.value
            "EXECUTOR" -> _agentExecutorModel.value
            "SUMMARIZER" -> _agentSummarizerModel.value
            "VISUAL_TESTER" -> _agentVisualTesterModel.value
            else -> _agentOrchestratorModel.value
        }
    }

    
    /**
     * Set model for a specific agent role
     */
    fun setAgentModelForRole(role: String, model: String) {
        when (role.uppercase()) {
            "ORCHESTRATOR" -> setAgentOrchestratorModel(model)
            "CODEBASE_SCOUT" -> setAgentCodebaseScoutModel(model)
            "RESEARCHER" -> setAgentResearcherModel(model)
            "PLANNER" -> setAgentPlannerModel(model)
            "CODER" -> setAgentCoderModel(model)
            "REVIEWER" -> setAgentReviewerModel(model)
            "EXECUTOR" -> setAgentExecutorModel(model)
            "SUMMARIZER" -> setAgentSummarizerModel(model)
            "VISUAL_TESTER" -> setAgentVisualTesterModel(model)
        }
    }


    /**
     * Get thinking enabled for a specific agent role
     */
    fun getAgentThinkingEnabledForRole(role: String): Boolean {
        return when (role.uppercase()) {
            "ORCHESTRATOR" -> _agentOrchestratorThinkingEnabled.value
            "CODEBASE_SCOUT" -> _agentCodebaseScoutThinkingEnabled.value
            "RESEARCHER" -> _agentResearcherThinkingEnabled.value
            "PLANNER" -> _agentPlannerThinkingEnabled.value
            "CODER" -> _agentCoderThinkingEnabled.value
            "REVIEWER" -> _agentReviewerThinkingEnabled.value
            "EXECUTOR" -> _agentExecutorThinkingEnabled.value
            "SUMMARIZER" -> _agentSummarizerThinkingEnabled.value
            "VISUAL_TESTER" -> _agentVisualTesterThinkingEnabled.value
            "WEB_SEARCH" -> _agentWebSearchThinkingEnabled.value
            "KIWIX" -> _agentKiwixThinkingEnabled.value
            else -> _agentOrchestratorThinkingEnabled.value
        }
    }


    /**
     * Set thinking enabled for a specific agent role
     */
    fun setAgentThinkingEnabledForRole(role: String, enabled: Boolean) {
        when (role.uppercase()) {
            "ORCHESTRATOR" -> setAgentOrchestratorThinkingEnabled(enabled)
            "CODEBASE_SCOUT" -> setAgentCodebaseScoutThinkingEnabled(enabled)
            "RESEARCHER" -> setAgentResearcherThinkingEnabled(enabled)
            "PLANNER" -> setAgentPlannerThinkingEnabled(enabled)
            "CODER" -> setAgentCoderThinkingEnabled(enabled)
            "REVIEWER" -> setAgentReviewerThinkingEnabled(enabled)
            "EXECUTOR" -> setAgentExecutorThinkingEnabled(enabled)
            "SUMMARIZER" -> setAgentSummarizerThinkingEnabled(enabled)
            "VISUAL_TESTER" -> setAgentVisualTesterThinkingEnabled(enabled)
            "WEB_SEARCH" -> setAgentWebSearchThinkingEnabled(enabled)
            "KIWIX" -> setAgentKiwixThinkingEnabled(enabled)
        }
    }


    fun getAgentVisionEnabledForRole(role: String): Boolean {
        return when (role.uppercase()) {
            "ORCHESTRATOR" -> _agentOrchestratorVisionEnabled.value
            "CODEBASE_SCOUT", "RESEARCHER", "PLANNER" -> false
            "CODER" -> _agentCoderVisionEnabled.value
            "REVIEWER" -> _agentReviewerVisionEnabled.value
            "EXECUTOR" -> _agentExecutorVisionEnabled.value
            "SUMMARIZER" -> _agentSummarizerVisionEnabled.value
            "VISUAL_TESTER" -> _agentVisualTesterVisionEnabled.value
            else -> _agentOrchestratorVisionEnabled.value
        }
    }

    fun setAgentVisionEnabledForRole(role: String, enabled: Boolean) {
        when (role.uppercase()) {
            "ORCHESTRATOR" -> setAgentOrchestratorVisionEnabled(enabled)
            "CODEBASE_SCOUT", "RESEARCHER", "PLANNER" -> Unit
            "CODER" -> setAgentCoderVisionEnabled(enabled)
            "REVIEWER" -> setAgentReviewerVisionEnabled(enabled)
            "EXECUTOR" -> setAgentExecutorVisionEnabled(enabled)
            "SUMMARIZER" -> setAgentSummarizerVisionEnabled(enabled)
            "VISUAL_TESTER" -> setAgentVisualTesterVisionEnabled(enabled)
        }
    }
    
    // Last active conversation ID for AI Agent
    private val _lastAgentConversationId = MutableStateFlow(prefs.getLong("last_agent_conversation_id", -1L))
    val lastAgentConversationId = _lastAgentConversationId.asStateFlow()
    fun setLastAgentConversationId(id: Long) {
        prefs.edit().putLong("last_agent_conversation_id", id).apply()
        _lastAgentConversationId.value = id
    }
    
    // ========== AI Agent Web Search Settings ==========

    // ========== AI Agent Harness Settings ==========

    /**
     * Optional explicit thinking choice for the optimized harness. A nullable
     * value is intentional: absent means that the active role/backend setting
     * remains authoritative, while false is still a real user choice.
     */
    private val _agentHarnessThinkingOverride = MutableStateFlow(
        if (prefs.contains(PREF_AGENT_HARNESS_THINKING_OVERRIDE)) {
            prefs.getBoolean(PREF_AGENT_HARNESS_THINKING_OVERRIDE, false)
        } else {
            null
        }
    )
    val agentHarnessThinkingOverride = _agentHarnessThinkingOverride.asStateFlow()

    /** Whether the user explicitly set a harness thinking value. */
    val hasExplicitAgentHarnessThinkingOverride: Boolean
        get() = prefs.contains(PREF_AGENT_HARNESS_THINKING_OVERRIDE)

    fun setAgentHarnessThinkingOverride(enabled: Boolean?) {
        prefs.edit().apply {
            if (enabled == null) {
                remove(PREF_AGENT_HARNESS_THINKING_OVERRIDE)
            } else {
                putBoolean(PREF_AGENT_HARNESS_THINKING_OVERRIDE, enabled)
            }
        }.apply()
        _agentHarnessThinkingOverride.value = enabled
    }

    /** Name-aligned aliases for callers that use the full setting wording. */
    val agentHarnessThinkingEnabledOverride = agentHarnessThinkingOverride
    val hasExplicitAgentHarnessThinkingEnabledOverride: Boolean
        get() = hasExplicitAgentHarnessThinkingOverride

    fun setAgentHarnessThinkingEnabledOverride(enabled: Boolean?) =
        setAgentHarnessThinkingOverride(enabled)

    /**
     * Return the role preference only when it was explicitly persisted. This
     * lets an optimized policy preserve an explicit role choice while leaving
     * an omitted preference to the backend's current default.
     */
    fun getExplicitAgentThinkingEnabledForRole(role: String): Boolean? {
        if (
            prefs.getBoolean(PREF_AGENT_GLOBAL_OVERRIDE_ENABLED, false) &&
            prefs.contains(PREF_AGENT_GLOBAL_OVERRIDE_THINKING_ENABLED)
        ) {
            return prefs.getBoolean(PREF_AGENT_GLOBAL_OVERRIDE_THINKING_ENABLED, false)
        }
        val key = when (role.trim().uppercase(Locale.US)) {
            "ORCHESTRATOR" -> "agent_orchestrator_thinking_enabled"
            "CODEBASE_SCOUT" -> "agent_codebase_scout_thinking_enabled"
            "RESEARCHER" -> "agent_researcher_thinking_enabled"
            "PLANNER" -> "agent_planner_thinking_enabled"
            "CODER" -> "agent_coder_thinking_enabled"
            "REVIEWER" -> "agent_reviewer_thinking_enabled"
            "EXECUTOR" -> "agent_executor_thinking_enabled"
            "SUMMARIZER" -> "agent_summarizer_thinking_enabled"
            "VISUAL_TESTER" -> "agent_visual_tester_thinking_enabled"
            else -> return agentHarnessThinkingOverride.value
        }
        return prefs.getBoolean(key, false).takeIf { prefs.contains(key) }
            ?: agentHarnessThinkingOverride.value
    }

    private fun agentContextPreferenceKey(role: String): String? = when (
        role.trim().uppercase(Locale.US)
    ) {
        "ORCHESTRATOR" -> "agent_orchestrator_ctx"
        "CODEBASE_SCOUT" -> "agent_codebase_scout_ctx"
        "RESEARCHER" -> "agent_researcher_ctx"
        "PLANNER" -> "agent_planner_ctx"
        "CODER" -> "agent_coder_ctx"
        "REVIEWER" -> "agent_reviewer_ctx"
        "EXECUTOR" -> "agent_executor_ctx"
        "SUMMARIZER" -> "agent_summarizer_ctx"
        "VISUAL_TESTER" -> "agent_visual_tester_ctx"
        // Custom/unknown roles already inherit the Orchestrator setting in
        // getAgentContextForRole; use the same key for explicitness detection.
        else -> "agent_orchestrator_ctx"
    }

    private fun agentMaxOutputPreferenceKey(role: String): String? = when (
        role.trim().uppercase(Locale.US)
    ) {
        "ORCHESTRATOR" -> "agent_orchestrator_max_output_tokens"
        "CODEBASE_SCOUT" -> "agent_codebase_scout_max_output_tokens"
        "RESEARCHER" -> "agent_researcher_max_output_tokens"
        "PLANNER" -> "agent_planner_max_output_tokens"
        "CODER" -> "agent_coder_max_output_tokens"
        "REVIEWER" -> "agent_reviewer_max_output_tokens"
        "EXECUTOR" -> "agent_executor_max_output_tokens"
        "SUMMARIZER" -> "agent_summarizer_max_output_tokens"
        "VISUAL_TESTER" -> "agent_visual_tester_max_output_tokens"
        // Keep this aligned with getAgentMaxOutputTokensForRole so custom
        // roles do not discard an explicitly saved Orchestrator limit.
        else -> "agent_orchestrator_max_output_tokens"
    }

    fun hasExplicitAgentContextForRole(role: String): Boolean =
        agentContextPreferenceKey(role)?.let(prefs::contains) == true

    /** Whether a role-specific output limit was explicitly saved by the user. */
    fun hasExplicitAgentMaxOutputTokensForRole(role: String): Boolean =
        agentMaxOutputPreferenceKey(role)?.let(prefs::contains) == true

    /** Name-aligned alias for callers that use the shorter output-limit wording. */
    fun hasExplicitAgentOutputLimitForRole(role: String): Boolean =
        hasExplicitAgentMaxOutputTokensForRole(role)

    /** Whether the General card has an explicitly saved context value. */
    fun hasExplicitAgentGlobalOverrideContextSize(): Boolean =
        prefs.contains(PREF_AGENT_GLOBAL_OVERRIDE_CONTEXT_SIZE)

    /** Whether the General card has an explicitly saved output value. */
    fun hasExplicitAgentGlobalOverrideMaxOutputTokens(): Boolean =
        prefs.contains(PREF_AGENT_GLOBAL_OVERRIDE_MAX_OUTPUT_TOKENS)

    /**
     * Resolve the optimized context value without rewriting the stored role
     * value. Explicit values are retained within the profile's 2K–16K range.
     */
    fun resolveAgentHarnessContext(
        profileId: String?,
        role: String,
        configuredContextSize: Int = getAgentContextForRole(role),
        explicitContextSize: Boolean = hasExplicitAgentContextForRole(role)
    ): Int {
        val normalized = configuredContextSize.coerceAtLeast(1)
        val policy = resolveAgentHarnessPolicy(profileId)
        val explicit = explicitContextSize ||
            prefs.getBoolean(PREF_AGENT_GLOBAL_OVERRIDE_ENABLED, false)
        return policy.resolveContextTokens(normalized, explicit)
    }

    /**
     * Resolve an optimized output recommendation for one role. Explicit
     * role/global values remain authoritative; the three-argument overload
     * below is retained for callers that already have an explicit value.
     */
    fun resolveAgentHarnessOutputTokens(
        profileId: String?,
        role: String,
        stage: com.example.llamadroid.service.AgentHarnessStage,
        configuredMaxOutputTokens: Int,
        explicitMaxOutputTokens: Boolean = hasExplicitAgentMaxOutputTokensForRole(role)
    ): Int {
        val normalized = configuredMaxOutputTokens.coerceAtLeast(1)
        val explicit = explicitMaxOutputTokens ||
            prefs.getBoolean(PREF_AGENT_GLOBAL_OVERRIDE_ENABLED, false)
        return resolveAgentHarnessPolicy(profileId)
            .resolveOutputTokens(stage, normalized, explicit)
    }

    /**
     * Compatibility overload for callers whose configured value is already
     * known to be explicit. New dispatch code should use the role-aware
     * overload so Optimized recommendations can apply only when a value is
     * absent.
     */
    fun resolveAgentHarnessOutputTokens(
        profileId: String?,
        stage: com.example.llamadroid.service.AgentHarnessStage,
        configuredMaxOutputTokens: Int
    ): Int = resolveAgentHarnessPolicy(profileId)
        .resolveOutputTokens(
            stage = stage,
            configuredOutputTokens = configuredMaxOutputTokens,
            explicit = true
        )

    /** Optimized defaults to no thinking, while explicit role/global choices win. */
    fun resolveAgentHarnessThinkingEnabled(
        profileId: String?,
        role: String,
        configuredThinkingEnabled: Boolean = getAgentThinkingEnabledForRole(role)
    ): Boolean {
        val policy = resolveAgentHarnessPolicy(profileId)
        if (!policy.isOptimized) return configuredThinkingEnabled
        return getExplicitAgentThinkingEnabledForRole(role)
            ?: policy.thinkingOverride
            ?: false
    }

    /** Resolve policy without making the policy depend on Android preferences. */
    fun resolveAgentHarnessPolicy(profileId: String?): AgentHarnessPolicySpec =
        AgentHarnessPolicy.forProfile(
            profileId = profileId,
            explicitThinkingEnabled = agentHarnessThinkingOverride.value
        )

    fun resolveAgentHarnessPolicy(profile: AgentHarnessProfile): AgentHarnessPolicySpec =
        AgentHarnessPolicy.forProfile(
            profile = profile,
            explicitThinkingEnabled = agentHarnessThinkingOverride.value
        )
    
    // Web Search Enabled
    private val _agentWebSearchEnabled = MutableStateFlow(prefs.getBoolean("agent_web_search_enabled", true))
    val agentWebSearchEnabled = _agentWebSearchEnabled.asStateFlow()
    fun setAgentWebSearchEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_web_search_enabled", enabled).apply()
        _agentWebSearchEnabled.value = enabled
    }
    
    // Web Search summarizer model
    private val _agentWebSearchModel = MutableStateFlow(prefs.getString("agent_web_search_model", "qwen3.5:9b") ?: "qwen3.5:9b")
    val agentWebSearchModel = _agentWebSearchModel.asStateFlow()
    fun setAgentWebSearchModel(model: String) {
        prefs.edit().putString("agent_web_search_model", model).apply()
        _agentWebSearchModel.value = model
    }
    
    // User ceiling for model-selected web results. Keep this deliberately small for phones.
    private val _agentWebSearchMaxResults = MutableStateFlow(
        prefs.getInt("agent_web_search_max_results", 3).coerceIn(1, 5)
    )
    val agentWebSearchMaxResults = _agentWebSearchMaxResults.asStateFlow()
    fun setAgentWebSearchMaxResults(count: Int) {
        val normalized = count.coerceIn(1, 5)
        prefs.edit().putInt("agent_web_search_max_results", normalized).apply()
        _agentWebSearchMaxResults.value = normalized
    }
    
    // Max content chars to send to summarizer per page
    private val _agentWebSearchMaxChars = MutableStateFlow(prefs.getInt("agent_web_search_max_chars", 2000))
    val agentWebSearchMaxChars = _agentWebSearchMaxChars.asStateFlow()
    fun setAgentWebSearchMaxChars(chars: Int) {
        prefs.edit().putInt("agent_web_search_max_chars", chars.coerceAtLeast(100)).apply()
        _agentWebSearchMaxChars.value = chars.coerceAtLeast(100)
    }
    
    // Context size for web search summarizer LLM
    private val _agentWebSearchNumCtx = MutableStateFlow(prefs.getInt("agent_web_search_num_ctx", 16384))
    val agentWebSearchNumCtx = _agentWebSearchNumCtx.asStateFlow()
    fun setAgentWebSearchNumCtx(size: Int) {
        prefs.edit().putInt("agent_web_search_num_ctx", size).apply()
        _agentWebSearchNumCtx.value = size
    }

    // Web Search Thinking
    private val _agentWebSearchThinkingEnabled = MutableStateFlow(prefs.getBoolean("agent_web_search_thinking_enabled", true))
    val agentWebSearchThinkingEnabled = _agentWebSearchThinkingEnabled.asStateFlow()
    fun setAgentWebSearchThinkingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_web_search_thinking_enabled", enabled).apply()
        _agentWebSearchThinkingEnabled.value = enabled
    }
    
    // ========== AI Agent Kiwix Search Settings ==========
    
    // Kiwix Search Enabled
    private val _agentKiwixEnabled = MutableStateFlow(prefs.getBoolean("agent_kiwix_enabled", false))
    val agentKiwixEnabled = _agentKiwixEnabled.asStateFlow()
    fun setAgentKiwixEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_kiwix_enabled", enabled).apply()
        _agentKiwixEnabled.value = enabled
    }
    
    // Kiwix Server URL
    private val _agentKiwixUrl = MutableStateFlow(prefs.getString("agent_kiwix_url", "http://127.0.0.1:8888") ?: "http://127.0.0.1:8888")
    val agentKiwixUrl = _agentKiwixUrl.asStateFlow()
    fun setAgentKiwixUrl(url: String) {
        prefs.edit().putString("agent_kiwix_url", url).apply()
        _agentKiwixUrl.value = url
    }
    
    // Kiwix Search summarizer model
    private val _agentKiwixModel = MutableStateFlow(prefs.getString("agent_kiwix_model", "qwen3.5:9b") ?: "qwen3.5:9b")
    val agentKiwixModel = _agentKiwixModel.asStateFlow()
    fun setAgentKiwixModel(model: String) {
        prefs.edit().putString("agent_kiwix_model", model).apply()
        _agentKiwixModel.value = model
    }
    
    // Kiwix Max results
    private val _agentKiwixMaxResults = MutableStateFlow(prefs.getInt("agent_kiwix_max_results", 3))
    val agentKiwixMaxResults = _agentKiwixMaxResults.asStateFlow()
    fun setAgentKiwixMaxResults(count: Int) {
        prefs.edit().putInt("agent_kiwix_max_results", count.coerceAtLeast(1)).apply()
        _agentKiwixMaxResults.value = count.coerceAtLeast(1)
    }
    
    // Kiwix Max content chars per page
    private val _agentKiwixMaxChars = MutableStateFlow(prefs.getInt("agent_kiwix_max_chars", 2000))
    val agentKiwixMaxChars = _agentKiwixMaxChars.asStateFlow()
    fun setAgentKiwixMaxChars(chars: Int) {
        prefs.edit().putInt("agent_kiwix_max_chars", chars.coerceAtLeast(100)).apply()
        _agentKiwixMaxChars.value = chars.coerceAtLeast(100)
    }
    
    // Context size for Kiwix summarizer LLM
    private val _agentKiwixNumCtx = MutableStateFlow(prefs.getInt("agent_kiwix_num_ctx", 16384))
    val agentKiwixNumCtx = _agentKiwixNumCtx.asStateFlow()
    fun setAgentKiwixNumCtx(count: Int) {
        prefs.edit().putInt("agent_kiwix_num_ctx", count).apply()
        _agentKiwixNumCtx.value = count
    }

    // Kiwix Thinking
    private val _agentKiwixThinkingEnabled = MutableStateFlow(prefs.getBoolean("agent_kiwix_thinking_enabled", true))
    val agentKiwixThinkingEnabled = _agentKiwixThinkingEnabled.asStateFlow()
    fun setAgentKiwixThinkingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_kiwix_thinking_enabled", enabled).apply()
        _agentKiwixThinkingEnabled.value = enabled
    }
    
    // ========== Per-Agent Context Settings ==========
    
    private val _agentOrchestratorCtx = MutableStateFlow(prefs.getInt("agent_orchestrator_ctx", 16384))
    val agentOrchestratorCtx = _agentOrchestratorCtx.asStateFlow()
    fun setAgentOrchestratorCtx(size: Int) {
        prefs.edit().putInt("agent_orchestrator_ctx", size).apply()
        _agentOrchestratorCtx.value = size
    }

    private val _agentOrchestratorMaxOutputTokens =
        MutableStateFlow(prefs.getInt("agent_orchestrator_max_output_tokens", 8096).coerceAtLeast(1))
    val agentOrchestratorMaxOutputTokens = _agentOrchestratorMaxOutputTokens.asStateFlow()
    fun setAgentOrchestratorMaxOutputTokens(value: Int) {
        val normalized = value.coerceIn(1, 262_144)
        prefs.edit().putInt("agent_orchestrator_max_output_tokens", normalized).apply()
        _agentOrchestratorMaxOutputTokens.value = normalized
    }
    
    // Orchestrator Thinking
    private val _agentOrchestratorThinkingEnabled = MutableStateFlow(prefs.getBoolean("agent_orchestrator_thinking_enabled", true))
    val agentOrchestratorThinkingEnabled = _agentOrchestratorThinkingEnabled.asStateFlow()
    fun setAgentOrchestratorThinkingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_orchestrator_thinking_enabled", enabled).apply()
        _agentOrchestratorThinkingEnabled.value = enabled
    }
    
    private val _agentCodebaseScoutCtx = MutableStateFlow(
        prefs.getInt("agent_codebase_scout_ctx", _agentOrchestratorCtx.value)
            .coerceAtLeast(1024)
    )
    val agentCodebaseScoutCtx = _agentCodebaseScoutCtx.asStateFlow()
    fun setAgentCodebaseScoutCtx(size: Int) {
        val normalized = size.coerceIn(1024, 1_048_576)
        prefs.edit().putInt("agent_codebase_scout_ctx", normalized).apply()
        _agentCodebaseScoutCtx.value = normalized
    }

    private val _agentCodebaseScoutMaxOutputTokens = MutableStateFlow(
        prefs.getInt(
            "agent_codebase_scout_max_output_tokens",
            _agentOrchestratorMaxOutputTokens.value
        ).coerceAtLeast(1)
    )
    val agentCodebaseScoutMaxOutputTokens =
        _agentCodebaseScoutMaxOutputTokens.asStateFlow()
    fun setAgentCodebaseScoutMaxOutputTokens(value: Int) {
        val normalized = value.coerceIn(1, 1_048_576)
        prefs.edit()
            .putInt("agent_codebase_scout_max_output_tokens", normalized)
            .apply()
        _agentCodebaseScoutMaxOutputTokens.value = normalized
    }

    private val _agentCodebaseScoutThinkingEnabled = MutableStateFlow(
        prefs.getBoolean(
            "agent_codebase_scout_thinking_enabled",
            _agentOrchestratorThinkingEnabled.value
        )
    )
    val agentCodebaseScoutThinkingEnabled =
        _agentCodebaseScoutThinkingEnabled.asStateFlow()
    fun setAgentCodebaseScoutThinkingEnabled(enabled: Boolean) {
        prefs.edit()
            .putBoolean("agent_codebase_scout_thinking_enabled", enabled)
            .apply()
        _agentCodebaseScoutThinkingEnabled.value = enabled
    }

    private val _agentResearcherCtx = MutableStateFlow(
        prefs.getInt(
            "agent_researcher_ctx",
            prefs.getInt("agent_web_search_num_ctx", _agentOrchestratorCtx.value)
        ).coerceAtLeast(1024)
    )
    val agentResearcherCtx = _agentResearcherCtx.asStateFlow()
    fun setAgentResearcherCtx(size: Int) {
        val normalized = size.coerceIn(1024, 1_048_576)
        prefs.edit().putInt("agent_researcher_ctx", normalized).apply()
        _agentResearcherCtx.value = normalized
    }

    private val _agentResearcherMaxOutputTokens = MutableStateFlow(
        prefs.getInt(
            "agent_researcher_max_output_tokens",
            _agentOrchestratorMaxOutputTokens.value
        ).coerceAtLeast(1)
    )
    val agentResearcherMaxOutputTokens =
        _agentResearcherMaxOutputTokens.asStateFlow()
    fun setAgentResearcherMaxOutputTokens(value: Int) {
        val normalized = value.coerceIn(1, 1_048_576)
        prefs.edit().putInt("agent_researcher_max_output_tokens", normalized).apply()
        _agentResearcherMaxOutputTokens.value = normalized
    }

    private val _agentResearcherThinkingEnabled = MutableStateFlow(
        prefs.getBoolean(
            "agent_researcher_thinking_enabled",
            prefs.getBoolean(
                "agent_web_search_thinking_enabled",
                _agentOrchestratorThinkingEnabled.value
            )
        )
    )
    val agentResearcherThinkingEnabled =
        _agentResearcherThinkingEnabled.asStateFlow()
    fun setAgentResearcherThinkingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_researcher_thinking_enabled", enabled).apply()
        _agentResearcherThinkingEnabled.value = enabled
    }

    private val _agentPlannerCtx = MutableStateFlow(
        prefs.getInt("agent_planner_ctx", _agentOrchestratorCtx.value)
            .coerceAtLeast(1024)
    )
    val agentPlannerCtx = _agentPlannerCtx.asStateFlow()
    fun setAgentPlannerCtx(size: Int) {
        val normalized = size.coerceIn(1024, 1_048_576)
        prefs.edit().putInt("agent_planner_ctx", normalized).apply()
        _agentPlannerCtx.value = normalized
    }

    private val _agentPlannerMaxOutputTokens = MutableStateFlow(
        prefs.getInt(
            "agent_planner_max_output_tokens",
            _agentOrchestratorMaxOutputTokens.value
        ).coerceAtLeast(1)
    )
    val agentPlannerMaxOutputTokens = _agentPlannerMaxOutputTokens.asStateFlow()
    fun setAgentPlannerMaxOutputTokens(value: Int) {
        val normalized = value.coerceIn(1, 1_048_576)
        prefs.edit().putInt("agent_planner_max_output_tokens", normalized).apply()
        _agentPlannerMaxOutputTokens.value = normalized
    }

    private val _agentPlannerThinkingEnabled = MutableStateFlow(
        prefs.getBoolean(
            "agent_planner_thinking_enabled",
            _agentOrchestratorThinkingEnabled.value
        )
    )
    val agentPlannerThinkingEnabled = _agentPlannerThinkingEnabled.asStateFlow()
    fun setAgentPlannerThinkingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_planner_thinking_enabled", enabled).apply()
        _agentPlannerThinkingEnabled.value = enabled
    }

    private val _agentVisualTesterCtx = MutableStateFlow(
        prefs.getInt(
            "agent_visual_tester_ctx",
            prefs.getInt("agent_reviewer_ctx", 16384)
        ).coerceAtLeast(1024)
    )
    val agentVisualTesterCtx = _agentVisualTesterCtx.asStateFlow()
    fun setAgentVisualTesterCtx(size: Int) {
        val normalized = size.coerceIn(1024, 1_048_576)
        prefs.edit().putInt("agent_visual_tester_ctx", normalized).apply()
        _agentVisualTesterCtx.value = normalized
    }

    private val _agentVisualTesterMaxOutputTokens = MutableStateFlow(
        prefs.getInt(
            "agent_visual_tester_max_output_tokens",
            prefs.getInt("agent_reviewer_max_output_tokens", 8096)
        ).coerceAtLeast(1)
    )
    val agentVisualTesterMaxOutputTokens =
        _agentVisualTesterMaxOutputTokens.asStateFlow()
    fun setAgentVisualTesterMaxOutputTokens(value: Int) {
        val normalized = value.coerceIn(1, 1_048_576)
        prefs.edit()
            .putInt("agent_visual_tester_max_output_tokens", normalized)
            .apply()
        _agentVisualTesterMaxOutputTokens.value = normalized
    }

    private val _agentVisualTesterThinkingEnabled = MutableStateFlow(
        prefs.getBoolean("agent_visual_tester_thinking_enabled", false)
    )
    val agentVisualTesterThinkingEnabled =
        _agentVisualTesterThinkingEnabled.asStateFlow()
    fun setAgentVisualTesterThinkingEnabled(enabled: Boolean) {
        prefs.edit()
            .putBoolean("agent_visual_tester_thinking_enabled", enabled)
            .apply()
        _agentVisualTesterThinkingEnabled.value = enabled
    }

    private val _agentCoderCtx = MutableStateFlow(prefs.getInt("agent_coder_ctx", 16384))
    val agentCoderCtx = _agentCoderCtx.asStateFlow()
    fun setAgentCoderCtx(size: Int) {
        prefs.edit().putInt("agent_coder_ctx", size).apply()
        _agentCoderCtx.value = size
    }

    private val _agentCoderMaxOutputTokens =
        MutableStateFlow(prefs.getInt("agent_coder_max_output_tokens", 8096).coerceAtLeast(1))
    val agentCoderMaxOutputTokens = _agentCoderMaxOutputTokens.asStateFlow()
    fun setAgentCoderMaxOutputTokens(value: Int) {
        val normalized = value.coerceIn(1, 262_144)
        prefs.edit().putInt("agent_coder_max_output_tokens", normalized).apply()
        _agentCoderMaxOutputTokens.value = normalized
    }
    
    // Coder Thinking
    private val _agentCoderThinkingEnabled = MutableStateFlow(prefs.getBoolean("agent_coder_thinking_enabled", true))
    val agentCoderThinkingEnabled = _agentCoderThinkingEnabled.asStateFlow()
    fun setAgentCoderThinkingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_coder_thinking_enabled", enabled).apply()
        _agentCoderThinkingEnabled.value = enabled
    }
    
    private val _agentReviewerCtx = MutableStateFlow(prefs.getInt("agent_reviewer_ctx", 16384))
    val agentReviewerCtx = _agentReviewerCtx.asStateFlow()
    fun setAgentReviewerCtx(size: Int) {
        prefs.edit().putInt("agent_reviewer_ctx", size).apply()
        _agentReviewerCtx.value = size
    }

    private val _agentReviewerMaxOutputTokens =
        MutableStateFlow(prefs.getInt("agent_reviewer_max_output_tokens", 8096).coerceAtLeast(1))
    val agentReviewerMaxOutputTokens = _agentReviewerMaxOutputTokens.asStateFlow()
    fun setAgentReviewerMaxOutputTokens(value: Int) {
        val normalized = value.coerceIn(1, 262_144)
        prefs.edit().putInt("agent_reviewer_max_output_tokens", normalized).apply()
        _agentReviewerMaxOutputTokens.value = normalized
    }
    
    // Reviewer Thinking
    private val _agentReviewerThinkingEnabled = MutableStateFlow(prefs.getBoolean("agent_reviewer_thinking_enabled", true))
    val agentReviewerThinkingEnabled = _agentReviewerThinkingEnabled.asStateFlow()
    fun setAgentReviewerThinkingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_reviewer_thinking_enabled", enabled).apply()
        _agentReviewerThinkingEnabled.value = enabled
    }
    
    private val _agentExecutorCtx = MutableStateFlow(prefs.getInt("agent_executor_ctx", 16384))
    val agentExecutorCtx = _agentExecutorCtx.asStateFlow()
    fun setAgentExecutorCtx(size: Int) {
        prefs.edit().putInt("agent_executor_ctx", size).apply()
        _agentExecutorCtx.value = size
    }

    private val _agentExecutorMaxOutputTokens =
        MutableStateFlow(prefs.getInt("agent_executor_max_output_tokens", 8096).coerceAtLeast(1))
    val agentExecutorMaxOutputTokens = _agentExecutorMaxOutputTokens.asStateFlow()
    fun setAgentExecutorMaxOutputTokens(value: Int) {
        val normalized = value.coerceIn(1, 262_144)
        prefs.edit().putInt("agent_executor_max_output_tokens", normalized).apply()
        _agentExecutorMaxOutputTokens.value = normalized
    }
    
    // Executor Thinking
    private val _agentExecutorThinkingEnabled = MutableStateFlow(prefs.getBoolean("agent_executor_thinking_enabled", true))
    val agentExecutorThinkingEnabled = _agentExecutorThinkingEnabled.asStateFlow()
    fun setAgentExecutorThinkingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("agent_executor_thinking_enabled", enabled).apply()
        _agentExecutorThinkingEnabled.value = enabled
    }
    
    private val _agentSummarizerCtx = MutableStateFlow(prefs.getInt("agent_summarizer_ctx", 16384))
    val agentSummarizerCtx = _agentSummarizerCtx.asStateFlow()
    fun setAgentSummarizerCtx(size: Int) {
        prefs.edit().putInt("agent_summarizer_ctx", size).apply()
        _agentSummarizerCtx.value = size
    }

    private val _agentSummarizerMaxOutputTokens =
        MutableStateFlow(prefs.getInt("agent_summarizer_max_output_tokens", 8096).coerceAtLeast(1))
    val agentSummarizerMaxOutputTokens = _agentSummarizerMaxOutputTokens.asStateFlow()
    fun setAgentSummarizerMaxOutputTokens(value: Int) {
        val normalized = value.coerceIn(1, 262_144)
        prefs.edit().putInt("agent_summarizer_max_output_tokens", normalized).apply()
        _agentSummarizerMaxOutputTokens.value = normalized
    }
    
    /**
     * Get context size for a specific agent role
     */
    fun getAgentContextForRole(role: String): Int {
        return when (role.uppercase()) {
            "ORCHESTRATOR" -> _agentOrchestratorCtx.value
            "CODEBASE_SCOUT" -> _agentCodebaseScoutCtx.value
            "RESEARCHER" -> _agentResearcherCtx.value
            "PLANNER" -> _agentPlannerCtx.value
            "CODER" -> _agentCoderCtx.value
            "REVIEWER" -> _agentReviewerCtx.value
            "EXECUTOR" -> _agentExecutorCtx.value
            "SUMMARIZER" -> _agentSummarizerCtx.value
            "VISUAL_TESTER" -> _agentVisualTesterCtx.value
            else -> _agentOrchestratorCtx.value
        }
    }


    fun getAgentMaxOutputTokensForRole(role: String): Int {
        return when (role.uppercase()) {
            "ORCHESTRATOR" -> _agentOrchestratorMaxOutputTokens.value
            "CODEBASE_SCOUT" -> _agentCodebaseScoutMaxOutputTokens.value
            "RESEARCHER" -> _agentResearcherMaxOutputTokens.value
            "PLANNER" -> _agentPlannerMaxOutputTokens.value
            "CODER" -> _agentCoderMaxOutputTokens.value
            "REVIEWER" -> _agentReviewerMaxOutputTokens.value
            "EXECUTOR" -> _agentExecutorMaxOutputTokens.value
            "SUMMARIZER" -> _agentSummarizerMaxOutputTokens.value
            "VISUAL_TESTER" -> _agentVisualTesterMaxOutputTokens.value
            else -> _agentOrchestratorMaxOutputTokens.value
        }
    }

    // ========== Direct Agent Defaults ==========

    private fun readAgentDirectRuntimeDefaults(): AgentRuntimeGlobalOverride =
        AgentRuntimeGlobalOverride(
            enabled = true,
            backend = normalizeOllamaOrLlamaBackend(
                prefs.getString(PREF_AGENT_DIRECT_BACKEND, PDF_BACKEND_OLLAMA)
            ),
            model = prefs.getString(PREF_AGENT_DIRECT_MODEL, null),
            endpointConfigId = optionalLongPref(PREF_AGENT_DIRECT_ENDPOINT_CONFIG_ID),
            managedLlamaServerId = optionalLongPref(PREF_AGENT_DIRECT_MANAGED_SERVER_ID, allowZero = true),
            liteRtModelId = optionalLongPref(PREF_AGENT_DIRECT_LITERT_MODEL_ID),
            liteRtBackend = normalizeLiteRtBackend(
                prefs.getString(PREF_AGENT_DIRECT_LITERT_BACKEND, LITERT_BACKEND_AUTO)
            ),
            liteRtMtpEnabled = prefs.getBoolean(PREF_AGENT_DIRECT_LITERT_MTP_ENABLED, false),
            contextSize = prefs.getInt(
                PREF_AGENT_DIRECT_CONTEXT_SIZE,
                AgentHarnessPolicy.DIRECT_DEFAULT_CONTEXT_TOKENS
            ),
            maxOutputTokens = prefs.getInt(
                PREF_AGENT_DIRECT_MAX_OUTPUT_TOKENS,
                AgentHarnessPolicy.BUILD_MAX_OUTPUT_TOKENS
            ),
            thinkingEnabled = prefs.getBoolean(
                PREF_AGENT_DIRECT_THINKING_ENABLED,
                AgentHarnessPolicy.DIRECT_THINKING_ENABLED
            ),
            thinkingBudgetTokens = optionalIntPref(PREF_AGENT_DIRECT_THINKING_BUDGET_TOKENS),
            visionEnabled = prefs.getBoolean(PREF_AGENT_DIRECT_VISION_ENABLED, true)
        ).normalized().copy(enabled = true)

    private val _agentDirectRuntimeDefaults = MutableStateFlow(readAgentDirectRuntimeDefaults())
    val agentDirectRuntimeDefaults: StateFlow<AgentRuntimeGlobalOverride> =
        _agentDirectRuntimeDefaults.asStateFlow()

    fun getAgentDirectRuntimeDefaults(): AgentRuntimeGlobalOverride =
        agentDirectRuntimeDefaults.value

    /** Persist the only non-override runtime source used by Direct Agent dispatch. */
    fun setAgentDirectRuntimeDefaults(value: AgentRuntimeGlobalOverride) {
        val normalized = value.normalized().copy(enabled = true)
        prefs.edit().apply {
            putString(PREF_AGENT_DIRECT_BACKEND, normalized.backend)
            if (normalized.model == null) remove(PREF_AGENT_DIRECT_MODEL)
            else putString(PREF_AGENT_DIRECT_MODEL, normalized.model)
            if (normalized.endpointConfigId == null) remove(PREF_AGENT_DIRECT_ENDPOINT_CONFIG_ID)
            else putLong(PREF_AGENT_DIRECT_ENDPOINT_CONFIG_ID, normalized.endpointConfigId)
            if (normalized.managedLlamaServerId == null) remove(PREF_AGENT_DIRECT_MANAGED_SERVER_ID)
            else putLong(PREF_AGENT_DIRECT_MANAGED_SERVER_ID, normalized.managedLlamaServerId)
            if (normalized.liteRtModelId == null) remove(PREF_AGENT_DIRECT_LITERT_MODEL_ID)
            else putLong(PREF_AGENT_DIRECT_LITERT_MODEL_ID, normalized.liteRtModelId)
            putString(PREF_AGENT_DIRECT_LITERT_BACKEND, normalized.liteRtBackend)
            putBoolean(PREF_AGENT_DIRECT_LITERT_MTP_ENABLED, normalized.liteRtMtpEnabled)
            putInt(PREF_AGENT_DIRECT_CONTEXT_SIZE, normalized.contextSize)
            putInt(PREF_AGENT_DIRECT_MAX_OUTPUT_TOKENS, normalized.maxOutputTokens)
            putBoolean(PREF_AGENT_DIRECT_THINKING_ENABLED, normalized.thinkingEnabled)
            if (normalized.thinkingBudgetTokens == null) {
                remove(PREF_AGENT_DIRECT_THINKING_BUDGET_TOKENS)
            } else {
                putInt(PREF_AGENT_DIRECT_THINKING_BUDGET_TOKENS, normalized.thinkingBudgetTokens)
            }
            putBoolean(PREF_AGENT_DIRECT_VISION_ENABLED, normalized.visionEnabled)
        }.apply()
        _agentDirectRuntimeDefaults.value = normalized
    }

    // ========== Optional General Agent Override ==========

    /**
     * The General card has its own persisted values.  Individual role/custom
     * settings are never copied or rewritten when this card is edited; the
     * values below are consulted only by [resolveAgentSettingsForDispatch]
     * while the toggle is enabled.
     */
    private val _agentGlobalOverrideEnabled = MutableStateFlow(
        prefs.getBoolean(PREF_AGENT_GLOBAL_OVERRIDE_ENABLED, false)
    )
    val agentGlobalOverrideEnabled = _agentGlobalOverrideEnabled.asStateFlow()

    private val _agentGlobalOverrideBackend = MutableStateFlow(
        normalizeOllamaOrLlamaBackend(
            prefs.getString(PREF_AGENT_GLOBAL_OVERRIDE_BACKEND, _agentBackend.value)
        )
    )
    val agentGlobalOverrideBackend = _agentGlobalOverrideBackend.asStateFlow()

    private val _agentGlobalOverrideModel = MutableStateFlow(
        prefs.getString(PREF_AGENT_GLOBAL_OVERRIDE_MODEL, _agentOrchestratorModel.value)
    )
    val agentGlobalOverrideModel = _agentGlobalOverrideModel.asStateFlow()

    private val _agentGlobalOverrideEndpointConfigId = MutableStateFlow(
        optionalLongPref(PREF_AGENT_GLOBAL_OVERRIDE_ENDPOINT_CONFIG_ID)
    )
    val agentGlobalOverrideEndpointConfigId = _agentGlobalOverrideEndpointConfigId.asStateFlow()

    private val _agentGlobalOverrideManagedLlamaServerId = MutableStateFlow(
        optionalLongPref(PREF_AGENT_GLOBAL_OVERRIDE_MANAGED_SERVER_ID, allowZero = true)
    )
    val agentGlobalOverrideManagedLlamaServerId = _agentGlobalOverrideManagedLlamaServerId.asStateFlow()

    private val _agentGlobalOverrideLiteRtModelId = MutableStateFlow(
        optionalLongPref(PREF_AGENT_GLOBAL_OVERRIDE_LITERT_MODEL_ID)
            ?: _agentLiteRtModelId.value.takeIf { it > 0L }
    )
    val agentGlobalOverrideLiteRtModelId = _agentGlobalOverrideLiteRtModelId.asStateFlow()

    private val _agentGlobalOverrideLiteRtBackend = MutableStateFlow(
        normalizeLiteRtBackend(
            prefs.getString(PREF_AGENT_GLOBAL_OVERRIDE_LITERT_BACKEND, _agentLiteRtBackend.value)
        )
    )
    val agentGlobalOverrideLiteRtBackend = _agentGlobalOverrideLiteRtBackend.asStateFlow()

    private val _agentGlobalOverrideLiteRtMtpEnabled = MutableStateFlow(
        prefs.getBoolean(PREF_AGENT_GLOBAL_OVERRIDE_LITERT_MTP_ENABLED, _agentLiteRtMtpEnabled.value)
    )
    val agentGlobalOverrideLiteRtMtpEnabled = _agentGlobalOverrideLiteRtMtpEnabled.asStateFlow()

    private val _agentGlobalOverrideContextSize = MutableStateFlow(
        prefs.getInt(PREF_AGENT_GLOBAL_OVERRIDE_CONTEXT_SIZE, AgentHarnessPolicy.DIRECT_DEFAULT_CONTEXT_TOKENS)
            .coerceIn(1_024, 1_048_576)
    )
    val agentGlobalOverrideContextSize = _agentGlobalOverrideContextSize.asStateFlow()

    private val _agentGlobalOverrideMaxOutputTokens = MutableStateFlow(
        prefs.getInt(PREF_AGENT_GLOBAL_OVERRIDE_MAX_OUTPUT_TOKENS, AgentHarnessPolicy.BUILD_MAX_OUTPUT_TOKENS)
            .coerceIn(1, 1_048_576)
    )
    val agentGlobalOverrideMaxOutputTokens = _agentGlobalOverrideMaxOutputTokens.asStateFlow()

    private val _agentGlobalOverrideThinkingEnabled = MutableStateFlow(
        prefs.getBoolean(PREF_AGENT_GLOBAL_OVERRIDE_THINKING_ENABLED, AgentHarnessPolicy.DIRECT_THINKING_ENABLED)
    )
    val agentGlobalOverrideThinkingEnabled = _agentGlobalOverrideThinkingEnabled.asStateFlow()

    private val _agentGlobalOverrideThinkingBudgetTokens = MutableStateFlow(
        optionalIntPref(PREF_AGENT_GLOBAL_OVERRIDE_THINKING_BUDGET_TOKENS)
    )
    val agentGlobalOverrideThinkingBudgetTokens =
        _agentGlobalOverrideThinkingBudgetTokens.asStateFlow()

    private val _agentGlobalOverrideVisionEnabled = MutableStateFlow(
        prefs.getBoolean(PREF_AGENT_GLOBAL_OVERRIDE_VISION_ENABLED, _agentOrchestratorVisionEnabled.value)
    )
    val agentGlobalOverrideVisionEnabled = _agentGlobalOverrideVisionEnabled.asStateFlow()

    private val _agentGlobalRuntimeOverride = MutableStateFlow(
        readAgentGlobalRuntimeOverride()
    )
    /** Atomic immutable snapshot for UI and dispatch callers. */
    val agentGlobalRuntimeOverride: StateFlow<AgentRuntimeGlobalOverride> =
        _agentGlobalRuntimeOverride.asStateFlow()

    private fun readAgentGlobalRuntimeOverride(): AgentRuntimeGlobalOverride =
        AgentRuntimeGlobalOverride(
            enabled = _agentGlobalOverrideEnabled.value,
            backend = _agentGlobalOverrideBackend.value,
            model = _agentGlobalOverrideModel.value,
            endpointConfigId = _agentGlobalOverrideEndpointConfigId.value,
            managedLlamaServerId = _agentGlobalOverrideManagedLlamaServerId.value,
            liteRtModelId = _agentGlobalOverrideLiteRtModelId.value,
            liteRtBackend = _agentGlobalOverrideLiteRtBackend.value,
            liteRtMtpEnabled = _agentGlobalOverrideLiteRtMtpEnabled.value,
            contextSize = _agentGlobalOverrideContextSize.value,
            maxOutputTokens = _agentGlobalOverrideMaxOutputTokens.value,
            thinkingEnabled = _agentGlobalOverrideThinkingEnabled.value,
            thinkingBudgetTokens = _agentGlobalOverrideThinkingBudgetTokens.value,
            visionEnabled = _agentGlobalOverrideVisionEnabled.value
        ).normalized()

    private fun publishAgentGlobalRuntimeOverride() {
        _agentGlobalRuntimeOverride.value = readAgentGlobalRuntimeOverride()
    }

    fun getAgentGlobalRuntimeOverride(): AgentRuntimeGlobalOverride =
        agentGlobalRuntimeOverride.value

    fun setAgentGlobalOverrideEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(PREF_AGENT_GLOBAL_OVERRIDE_ENABLED, enabled).apply()
        _agentGlobalOverrideEnabled.value = enabled
        publishAgentGlobalRuntimeOverride()
    }

    fun setAgentGlobalOverrideBackend(backend: String) {
        val normalized = normalizeOllamaOrLlamaBackend(backend)
        prefs.edit().putString(PREF_AGENT_GLOBAL_OVERRIDE_BACKEND, normalized).apply()
        _agentGlobalOverrideBackend.value = normalized
        publishAgentGlobalRuntimeOverride()
    }

    fun setAgentGlobalOverrideModel(model: String?) {
        val normalized = model?.trim()?.takeIf { it.isNotEmpty() }
        prefs.edit().apply {
            if (normalized == null) remove(PREF_AGENT_GLOBAL_OVERRIDE_MODEL)
            else putString(PREF_AGENT_GLOBAL_OVERRIDE_MODEL, normalized)
        }.apply()
        _agentGlobalOverrideModel.value = normalized
        publishAgentGlobalRuntimeOverride()
    }

    /** Select a named endpoint for every agent; clears managed-server selection. */
    fun setAgentGlobalOverrideEndpointConfigId(id: Long?) {
        val normalized = id?.takeIf { it > 0L }
        prefs.edit().apply {
            if (normalized == null) remove(PREF_AGENT_GLOBAL_OVERRIDE_ENDPOINT_CONFIG_ID)
            else putLong(PREF_AGENT_GLOBAL_OVERRIDE_ENDPOINT_CONFIG_ID, normalized)
            remove(PREF_AGENT_GLOBAL_OVERRIDE_MANAGED_SERVER_ID)
        }.apply()
        _agentGlobalOverrideEndpointConfigId.value = normalized
        _agentGlobalOverrideManagedLlamaServerId.value = null
        publishAgentGlobalRuntimeOverride()
    }

    /** Select a managed llama server for every agent; clears named endpoint selection. */
    fun setAgentGlobalOverrideManagedLlamaServerId(id: Long?) {
        val normalized = id?.takeIf { it >= 0L }
        prefs.edit().apply {
            remove(PREF_AGENT_GLOBAL_OVERRIDE_ENDPOINT_CONFIG_ID)
            if (normalized == null) remove(PREF_AGENT_GLOBAL_OVERRIDE_MANAGED_SERVER_ID)
            else putLong(PREF_AGENT_GLOBAL_OVERRIDE_MANAGED_SERVER_ID, normalized)
        }.apply()
        _agentGlobalOverrideEndpointConfigId.value = null
        _agentGlobalOverrideManagedLlamaServerId.value = normalized
        publishAgentGlobalRuntimeOverride()
    }

    /** Use the backend's ordinary global URL/model connection for every agent. */
    fun clearAgentGlobalOverrideConnection() {
        prefs.edit()
            .remove(PREF_AGENT_GLOBAL_OVERRIDE_ENDPOINT_CONFIG_ID)
            .remove(PREF_AGENT_GLOBAL_OVERRIDE_MANAGED_SERVER_ID)
            .apply()
        _agentGlobalOverrideEndpointConfigId.value = null
        _agentGlobalOverrideManagedLlamaServerId.value = null
        publishAgentGlobalRuntimeOverride()
    }

    fun setAgentGlobalOverrideLiteRtModelId(modelId: Long?) {
        val normalized = modelId?.takeIf { it > 0L }
        prefs.edit().apply {
            if (normalized == null) remove(PREF_AGENT_GLOBAL_OVERRIDE_LITERT_MODEL_ID)
            else putLong(PREF_AGENT_GLOBAL_OVERRIDE_LITERT_MODEL_ID, normalized)
        }.apply()
        _agentGlobalOverrideLiteRtModelId.value = normalized
        publishAgentGlobalRuntimeOverride()
    }

    fun setAgentGlobalOverrideLiteRtBackend(backend: String) {
        val normalized = normalizeLiteRtBackend(backend)
        prefs.edit().putString(PREF_AGENT_GLOBAL_OVERRIDE_LITERT_BACKEND, normalized).apply()
        _agentGlobalOverrideLiteRtBackend.value = normalized
        publishAgentGlobalRuntimeOverride()
    }

    fun setAgentGlobalOverrideLiteRtMtpEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(PREF_AGENT_GLOBAL_OVERRIDE_LITERT_MTP_ENABLED, enabled).apply()
        _agentGlobalOverrideLiteRtMtpEnabled.value = enabled
        publishAgentGlobalRuntimeOverride()
    }

    fun setAgentGlobalOverrideContextSize(size: Int) {
        val normalized = size.coerceIn(1_024, 1_048_576)
        prefs.edit().putInt(PREF_AGENT_GLOBAL_OVERRIDE_CONTEXT_SIZE, normalized).apply()
        _agentGlobalOverrideContextSize.value = normalized
        publishAgentGlobalRuntimeOverride()
    }

    fun setAgentGlobalOverrideMaxOutputTokens(value: Int) {
        val normalized = value.coerceIn(1, 1_048_576)
        prefs.edit().putInt(PREF_AGENT_GLOBAL_OVERRIDE_MAX_OUTPUT_TOKENS, normalized).apply()
        _agentGlobalOverrideMaxOutputTokens.value = normalized
        publishAgentGlobalRuntimeOverride()
    }

    fun setAgentGlobalOverrideThinkingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(PREF_AGENT_GLOBAL_OVERRIDE_THINKING_ENABLED, enabled).apply()
        _agentGlobalOverrideThinkingEnabled.value = enabled
        publishAgentGlobalRuntimeOverride()
    }

    fun setAgentGlobalOverrideThinkingBudgetTokens(value: Int?) {
        val normalized = value?.takeIf { it > 0 }
            ?.coerceAtMost(_agentGlobalOverrideMaxOutputTokens.value)
        setOptionalIntPref(PREF_AGENT_GLOBAL_OVERRIDE_THINKING_BUDGET_TOKENS, normalized)
        _agentGlobalOverrideThinkingBudgetTokens.value = normalized
        publishAgentGlobalRuntimeOverride()
    }

    fun setAgentGlobalOverrideVisionEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(PREF_AGENT_GLOBAL_OVERRIDE_VISION_ENABLED, enabled).apply()
        _agentGlobalOverrideVisionEnabled.value = enabled
        publishAgentGlobalRuntimeOverride()
    }

    /** Persist a complete General-card snapshot in one preference transaction. */
    fun setAgentGlobalRuntimeOverride(value: AgentRuntimeGlobalOverride) {
        val normalized = value.normalized()
        prefs.edit().apply {
            putBoolean(PREF_AGENT_GLOBAL_OVERRIDE_ENABLED, normalized.enabled)
            putString(PREF_AGENT_GLOBAL_OVERRIDE_BACKEND, normalized.backend)
            if (normalized.model == null) remove(PREF_AGENT_GLOBAL_OVERRIDE_MODEL)
            else putString(PREF_AGENT_GLOBAL_OVERRIDE_MODEL, normalized.model)
            if (normalized.endpointConfigId == null) remove(PREF_AGENT_GLOBAL_OVERRIDE_ENDPOINT_CONFIG_ID)
            else putLong(PREF_AGENT_GLOBAL_OVERRIDE_ENDPOINT_CONFIG_ID, normalized.endpointConfigId)
            if (normalized.managedLlamaServerId == null) remove(PREF_AGENT_GLOBAL_OVERRIDE_MANAGED_SERVER_ID)
            else putLong(PREF_AGENT_GLOBAL_OVERRIDE_MANAGED_SERVER_ID, normalized.managedLlamaServerId)
            if (normalized.liteRtModelId == null) remove(PREF_AGENT_GLOBAL_OVERRIDE_LITERT_MODEL_ID)
            else putLong(PREF_AGENT_GLOBAL_OVERRIDE_LITERT_MODEL_ID, normalized.liteRtModelId)
            putString(PREF_AGENT_GLOBAL_OVERRIDE_LITERT_BACKEND, normalized.liteRtBackend)
            putBoolean(PREF_AGENT_GLOBAL_OVERRIDE_LITERT_MTP_ENABLED, normalized.liteRtMtpEnabled)
            putInt(PREF_AGENT_GLOBAL_OVERRIDE_CONTEXT_SIZE, normalized.contextSize)
            putInt(PREF_AGENT_GLOBAL_OVERRIDE_MAX_OUTPUT_TOKENS, normalized.maxOutputTokens)
            putBoolean(PREF_AGENT_GLOBAL_OVERRIDE_THINKING_ENABLED, normalized.thinkingEnabled)
            if (normalized.thinkingBudgetTokens == null) {
                remove(PREF_AGENT_GLOBAL_OVERRIDE_THINKING_BUDGET_TOKENS)
            } else {
                putInt(
                    PREF_AGENT_GLOBAL_OVERRIDE_THINKING_BUDGET_TOKENS,
                    normalized.thinkingBudgetTokens
                )
            }
            putBoolean(PREF_AGENT_GLOBAL_OVERRIDE_VISION_ENABLED, normalized.visionEnabled)
        }.apply()
        _agentGlobalOverrideEnabled.value = normalized.enabled
        _agentGlobalOverrideBackend.value = normalized.backend
        _agentGlobalOverrideModel.value = normalized.model
        _agentGlobalOverrideEndpointConfigId.value = normalized.endpointConfigId
        _agentGlobalOverrideManagedLlamaServerId.value = normalized.managedLlamaServerId
        _agentGlobalOverrideLiteRtModelId.value = normalized.liteRtModelId
        _agentGlobalOverrideLiteRtBackend.value = normalized.liteRtBackend
        _agentGlobalOverrideLiteRtMtpEnabled.value = normalized.liteRtMtpEnabled
        _agentGlobalOverrideContextSize.value = normalized.contextSize
        _agentGlobalOverrideMaxOutputTokens.value = normalized.maxOutputTokens
        _agentGlobalOverrideThinkingEnabled.value = normalized.thinkingEnabled
        _agentGlobalOverrideThinkingBudgetTokens.value = normalized.thinkingBudgetTokens
        _agentGlobalOverrideVisionEnabled.value = normalized.visionEnabled
        publishAgentGlobalRuntimeOverride()
    }

    /**
     * Resolve all runtime and tuning choices for one Direct dispatch. The
     * enabled global override is selected as a whole; otherwise the immutable
     * Direct-default snapshot is selected as a whole. Historical role/profile
     * arguments remain on this compatibility boundary but never participate.
     */
    fun resolveAgentSettingsForDispatch(
        role: String,
        customModel: String? = null,
        customVisionEnabled: Boolean? = null,
        runtimeProfile: AgentRuntimeProfile? = null
    ): AgentRuntimeDispatchSettings = resolveAgentSettingsForDispatch(
        role = role,
        customModel = customModel,
        customVisionEnabled = customVisionEnabled,
        runtimeProfile = runtimeProfile,
        globalOverrideSnapshot = getAgentGlobalRuntimeOverride(),
        directDefaultsSnapshot = getAgentDirectRuntimeDefaults()
    )

    /** Request-scoped form: all consumers receive the exact same captured snapshots. */
    fun resolveAgentSettingsForDispatch(
        role: String,
        customModel: String? = null,
        customVisionEnabled: Boolean? = null,
        runtimeProfile: AgentRuntimeProfile? = null,
        globalOverrideSnapshot: AgentRuntimeGlobalOverride = getAgentGlobalRuntimeOverride(),
        directDefaultsSnapshot: AgentRuntimeGlobalOverride = getAgentDirectRuntimeDefaults()
    ): AgentRuntimeDispatchSettings {
        val global = globalOverrideSnapshot.normalized().takeIf { it.enabled }
        val direct = directDefaultsSnapshot.normalized().copy(enabled = true)
        val source = global ?: direct
        return AgentRuntimeDispatchSettings(
            backend = source.backend,
            model = source.model,
            endpointConfigId = source.endpointConfigId,
            managedLlamaServerId = source.managedLlamaServerId,
            liteRtModelId = source.liteRtModelId,
            liteRtBackend = source.liteRtBackend,
            liteRtMtpEnabled = source.liteRtMtpEnabled,
            contextSize = source.contextSize,
            maxOutputTokens = source.maxOutputTokens,
            thinkingEnabled = source.thinkingEnabled,
            thinkingBudgetTokens = source.thinkingBudgetTokens,
            visionEnabled = source.visionEnabled
        ).normalized()
    }


    // ========== AI Agent Per-Role System Prompts ==========
    
    companion object {
        const val DEFAULT_PREFS_NAME = "llamadroid_settings"
        private const val PREF_SUPPORT_LAST_SHOWN_DAY = "support_last_shown_epoch_day"
        private val dailySupportPromptLock = Any()
        private const val PREF_THEME_MODE = "theme_mode"
        private const val PREF_DYNAMIC_COLOR = "dynamic_color"
        private val sharedThemeMode = MutableStateFlow(AppThemeMode.SYSTEM)
        private val sharedDynamicColor = MutableStateFlow(false)
        private val sharedVisualStyle = MutableStateFlow(AppVisualStyle.SOFT_STUDIO)
        private val sharedPixelVariant = MutableStateFlow(PixelThemeVariant.CANDY_POP)
        private val sharedPixelFontEnabled = MutableStateFlow(false)

        private const val MANGA_TRANSLATION_CONFIG_KEY = "manga_translation_run_config_v4"
        private const val LLAMA_MANAGED_SCHEMA = 1
        private const val PREF_LLAMA_MANAGED_SCHEMA = "llama_managed_settings_schema"
        private const val PREF_LLAMA_LOAD_MODE = "llama_load_mode"
        private const val PREF_SELECTED_LLM_LORAS = "selected_llm_loras_json"
        private const val PREF_SELECTED_LLM_LORA_PATH = "selected_llm_lora_path"
        private const val PREF_LOW_MEMORY_MODE = "low_memory_mode"
        private const val PREF_CUSTOM_FLAGS = "custom_flags"
        private const val PREF_AGENT_GLOBAL_OVERRIDE_ENABLED = "agent_global_override_enabled"
        private const val PREF_AGENT_GLOBAL_OVERRIDE_BACKEND = "agent_global_override_backend"
        private const val PREF_AGENT_GLOBAL_OVERRIDE_MODEL = "agent_global_override_model"
        private const val PREF_AGENT_GLOBAL_OVERRIDE_ENDPOINT_CONFIG_ID = "agent_global_override_endpoint_config_id"
        private const val PREF_AGENT_GLOBAL_OVERRIDE_MANAGED_SERVER_ID = "agent_global_override_managed_server_id"
        private const val PREF_AGENT_GLOBAL_OVERRIDE_LITERT_MODEL_ID = "agent_global_override_litert_model_id"
        private const val PREF_AGENT_GLOBAL_OVERRIDE_LITERT_BACKEND = "agent_global_override_litert_backend"
        private const val PREF_AGENT_GLOBAL_OVERRIDE_LITERT_MTP_ENABLED = "agent_global_override_litert_mtp_enabled"
        private const val PREF_AGENT_GLOBAL_OVERRIDE_CONTEXT_SIZE = "agent_global_override_context_size"
        private const val PREF_AGENT_GLOBAL_OVERRIDE_MAX_OUTPUT_TOKENS = "agent_global_override_max_output_tokens"
        private const val PREF_AGENT_GLOBAL_OVERRIDE_THINKING_ENABLED = "agent_global_override_thinking_enabled"
        private const val PREF_AGENT_GLOBAL_OVERRIDE_THINKING_BUDGET_TOKENS = "agent_global_override_thinking_budget_tokens"
        private const val PREF_AGENT_GLOBAL_OVERRIDE_VISION_ENABLED = "agent_global_override_vision_enabled"
        private const val PREF_AGENT_DIRECT_BACKEND = "agent_direct_backend"
        private const val PREF_AGENT_DIRECT_MODEL = "agent_direct_model"
        private const val PREF_AGENT_DIRECT_ENDPOINT_CONFIG_ID = "agent_direct_endpoint_config_id"
        private const val PREF_AGENT_DIRECT_MANAGED_SERVER_ID = "agent_direct_managed_server_id"
        private const val PREF_AGENT_DIRECT_LITERT_MODEL_ID = "agent_direct_litert_model_id"
        private const val PREF_AGENT_DIRECT_LITERT_BACKEND = "agent_direct_litert_backend"
        private const val PREF_AGENT_DIRECT_LITERT_MTP_ENABLED = "agent_direct_litert_mtp_enabled"
        private const val PREF_AGENT_DIRECT_CONTEXT_SIZE = "agent_direct_context_size"
        private const val PREF_AGENT_DIRECT_MAX_OUTPUT_TOKENS = "agent_direct_max_output_tokens"
        private const val PREF_AGENT_DIRECT_THINKING_ENABLED = "agent_direct_thinking_enabled"
        private const val PREF_AGENT_DIRECT_THINKING_BUDGET_TOKENS = "agent_direct_thinking_budget_tokens"
        private const val PREF_AGENT_DIRECT_VISION_ENABLED = "agent_direct_vision_enabled"
        private const val PREF_AGENT_DIRECT_SETTINGS_SCHEMA = "agent_direct_settings_schema"
        private const val AGENT_DIRECT_SETTINGS_SCHEMA = 3
        private const val PREF_AGENT_HARNESS_THINKING_OVERRIDE = "agent_harness_thinking_override"
        const val PDF_BACKEND_OLLAMA = "ollama"
        const val PDF_BACKEND_LLAMA_SERVER = "llama-server"
        const val PDF_BACKEND_LLAMA_SWAP = "llama-swap"
        const val PDF_BACKEND_LITERT = "litert-lm"
        const val KB_EMBED_BACKEND_LOCAL = "local-llama"
        const val KB_EMBED_BACKEND_LLAMA_SERVER = "llama-server"
        const val KB_EMBED_BACKEND_OLLAMA = "ollama"
        const val KB_EMBED_BACKEND_LLAMA_SWAP = "llama-swap"
        const val KB_EMBED_BACKEND_LITERT = "litert"
        const val PDF_LLAMA_SERVER_DEFAULT_URL = "http://localhost:8080"
        const val PDF_LLAMA_SWAP_DEFAULT_URL = "http://localhost:9292"
        const val PDF_OCR_CONTEXT_DEFAULT = 8_192
        const val KB_DEFAULT_CHUNK_SIZE = 1_000
        val KB_CHUNK_SIZE_RANGE: IntRange = 400..3_200
        const val KB_DEFAULT_EMBED_BATCH_SIZE = 1_024
        val KB_EMBED_BATCH_SIZE_RANGE: IntRange = 512..4_096
        const val KB_DEFAULT_EMBED_THREADS = 4
        val KB_EMBED_THREADS_RANGE: IntRange = 1..16
        const val ACCELERATION_AUTO = "auto"
        const val ACCELERATION_CPU = "cpu"
        const val ACCELERATION_GPU = "gpu"
        const val ACCELERATION_NPU = "npu"
        const val NATIVE_BINARY_AUTO = "auto"
        const val NATIVE_BINARY_CPU_AUTO = "cpu_auto"
        const val NATIVE_BINARY_CPU_BASELINE = "cpu_baseline"
        const val NATIVE_BINARY_CPU_DOTPROD = "cpu_dotprod"
        const val NATIVE_BINARY_CPU_ARMV9 = "cpu_armv9"
        const val NATIVE_BINARY_CPU_I8MM = "cpu_i8mm"
        const val NATIVE_BINARY_LLM_SNAPDRAGON_OPENCL = "llm_snapdragon_opencl"
        const val NATIVE_BINARY_SD_SNAPDRAGON_VULKAN = "sd_snapdragon_vulkan"
        const val NATIVE_BINARY_SD_SNAPDRAGON_OPENCL = "sd_snapdragon_opencl"
        const val NATIVE_BINARY_LLM_HEXAGON = "llm_snapdragon_hexagon"
        const val NATIVE_BINARY_SD_HEXAGON = "sd_snapdragon_hexagon"
        const val LLAMA_KV_OFFLOAD_AUTO = "auto"
        const val LLAMA_KV_OFFLOAD_ACCELERATOR = "accelerator"
        const val LLAMA_KV_OFFLOAD_CPU = "cpu"
        const val LLAMA_DRAFT_DEVICE_AUTO = "auto"
        const val LLAMA_DRAFT_DEVICE_ACCELERATOR = "accelerator"
        const val LLAMA_DRAFT_DEVICE_CPU = "cpu"

        fun normalizeKnowledgeBaseChunkSize(size: Int): Int =
            size.coerceIn(KB_CHUNK_SIZE_RANGE)

        fun normalizeKnowledgeEmbeddingBatchSize(size: Int): Int =
            size.coerceIn(KB_EMBED_BATCH_SIZE_RANGE)

        fun normalizeKnowledgeEmbeddingThreads(count: Int): Int =
            count.coerceIn(KB_EMBED_THREADS_RANGE)

        fun knowledgeEmbeddingBatchSizeForChunkSize(chunkSize: Int): Int {
            val normalized = normalizeKnowledgeBaseChunkSize(chunkSize)
            val estimatedTokens = (normalized / 1.5f).toInt() + 64
            val target = estimatedTokens.coerceAtLeast(KB_EMBED_BATCH_SIZE_RANGE.first)
            return when {
                target <= 512 -> 512
                target <= 1_024 -> 1_024
                target <= 2_048 -> 2_048
                else -> KB_EMBED_BATCH_SIZE_RANGE.last
            }
        }

        fun knowledgeEmbeddingContextSizeForChunkSize(chunkSize: Int): Int =
            knowledgeEmbeddingBatchSizeForChunkSize(chunkSize)
                .coerceAtLeast(2_048)
                .coerceAtMost(4_096)

        fun knowledgeEmbeddingTokenBudgetForChunkSize(chunkSize: Int): Int =
            (knowledgeEmbeddingBatchSizeForChunkSize(chunkSize) - 32).coerceAtLeast(256)

        fun knowledgeEmbeddingContextSizeForBatchSize(batchSize: Int): Int =
            normalizeKnowledgeEmbeddingBatchSize(batchSize)
                .coerceAtLeast(2_048)
                .coerceAtMost(4_096)

        fun knowledgeEmbeddingTokenBudgetForBatchSize(batchSize: Int): Int =
            (normalizeKnowledgeEmbeddingBatchSize(batchSize) - 32).coerceAtLeast(256)

        const val TAMA_SERVER_SOURCE_CUSTOM = "CUSTOM"
        const val TAMA_SERVER_SOURCE_CARD = "CARD"

        fun normalizeTamaServerSource(source: String?): String =
            if (source == TAMA_SERVER_SOURCE_CARD) TAMA_SERVER_SOURCE_CARD else TAMA_SERVER_SOURCE_CUSTOM

        fun normalizeOllamaOrLlamaBackend(backend: String?): String {
            val normalized = backend
                ?.trim()
                ?.lowercase(Locale.US)
                ?.replace('_', '-')
                ?: return PDF_BACKEND_OLLAMA

            return when (normalized) {
                PDF_BACKEND_LLAMA_SERVER,
                "llama.cpp",
                "llama-cpp",
                "llamacpp" -> PDF_BACKEND_LLAMA_SERVER
                PDF_BACKEND_LLAMA_SWAP,
                "llamaswap" -> PDF_BACKEND_LLAMA_SWAP
                PDF_BACKEND_LITERT,
                "litert",
                "litertlm",
                "lite-rt",
                "lite-rt-lm" -> PDF_BACKEND_LITERT
                else -> PDF_BACKEND_OLLAMA
            }
        }

        fun normalizeKnowledgeEmbeddingBackend(backend: String?): String {
            val normalized = backend
                ?.trim()
                ?.lowercase(Locale.US)
                ?.replace('_', '-')
                ?: return KB_EMBED_BACKEND_LOCAL

            return when (normalized) {
                KB_EMBED_BACKEND_LOCAL,
                "local",
                "managed-llama",
                "local-llamacpp" -> KB_EMBED_BACKEND_LOCAL
                KB_EMBED_BACKEND_LLAMA_SERVER,
                "llama.cpp",
                "llama-cpp",
                "llamacpp",
                "custom-llama-server" -> KB_EMBED_BACKEND_LLAMA_SERVER
                KB_EMBED_BACKEND_OLLAMA -> KB_EMBED_BACKEND_OLLAMA
                KB_EMBED_BACKEND_LITERT,
                "litert-lm",
                "litertlm",
                "lite-rt",
                "lite-rt-lm" -> KB_EMBED_BACKEND_LOCAL
                KB_EMBED_BACKEND_LLAMA_SWAP,
                "llamaswap",
                "openai" -> KB_EMBED_BACKEND_LLAMA_SWAP
                else -> KB_EMBED_BACKEND_LOCAL
            }
        }

        fun normalizeAccelerationMode(mode: String?): String {
            val normalized = mode
                ?.trim()
                ?.lowercase(Locale.US)
                ?.replace('_', '-')
                ?: return ACCELERATION_AUTO

            return when (normalized) {
                ACCELERATION_CPU,
                "cpu-only",
                "cpu-only-mode" -> ACCELERATION_CPU
                ACCELERATION_GPU,
                "opencl",
                "adreno",
                "gpu-only" -> ACCELERATION_GPU
                ACCELERATION_NPU,
                "hexagon",
                "htp",
                "dsp",
                "qnn",
                "npu-only",
                "vulkan" -> ACCELERATION_AUTO
                else -> ACCELERATION_AUTO
            }
        }

        fun normalizeStableDiffusionAccelerationMode(@Suppress("UNUSED_PARAMETER") mode: String?): String = ACCELERATION_CPU

        fun normalizeLlamaKvOffloadMode(mode: String?): String {
            val normalized = mode
                ?.trim()
                ?.lowercase(Locale.US)
                ?.replace('_', '-')
                ?: return LLAMA_KV_OFFLOAD_AUTO
            return when (normalized) {
                LLAMA_KV_OFFLOAD_ACCELERATOR,
                "gpu",
                "on",
                "enabled" -> LLAMA_KV_OFFLOAD_ACCELERATOR
                LLAMA_KV_OFFLOAD_CPU,
                "off",
                "disabled",
                "no-kv-offload" -> LLAMA_KV_OFFLOAD_CPU
                else -> LLAMA_KV_OFFLOAD_AUTO
            }
        }

        fun normalizeLlamaDraftDeviceMode(mode: String?): String {
            val normalized = mode
                ?.trim()
                ?.lowercase(Locale.US)
                ?.replace('_', '-')
                ?: return LLAMA_DRAFT_DEVICE_AUTO
            return when (normalized) {
                LLAMA_DRAFT_DEVICE_ACCELERATOR,
                "gpu",
                "opencl",
                "gpuopencl" -> LLAMA_DRAFT_DEVICE_ACCELERATOR
                LLAMA_DRAFT_DEVICE_CPU,
                "none",
                "off",
                "disabled" -> LLAMA_DRAFT_DEVICE_CPU
                else -> LLAMA_DRAFT_DEVICE_AUTO
            }
        }

        fun normalizeLlmNativeBinarySelection(selection: String?): String {
            CustomBinarySelection.normalize(selection)?.let { return it }
            val normalized = normalizeNativeBinaryToken(selection) ?: return NATIVE_BINARY_AUTO

            return when (normalized) {
                NATIVE_BINARY_AUTO,
                "automatic" -> NATIVE_BINARY_AUTO
                NATIVE_BINARY_CPU_AUTO,
                "cpu" -> NATIVE_BINARY_CPU_AUTO
                NATIVE_BINARY_CPU_BASELINE,
                "baseline",
                "libllama_server_baseline",
                "libllama_server_baseline_so" -> NATIVE_BINARY_CPU_BASELINE
                NATIVE_BINARY_CPU_DOTPROD,
                "dotprod",
                "libllama_server_dotprod",
                "libllama_server_dotprod_so" -> NATIVE_BINARY_CPU_DOTPROD
                NATIVE_BINARY_CPU_ARMV9,
                "armv9",
                "libllama_server_armv9",
                "libllama_server_armv9_so" -> NATIVE_BINARY_CPU_ARMV9
                NATIVE_BINARY_CPU_I8MM,
                "i8mm",
                "libllama_server_i8mm",
                "libllama_server_i8mm_so" -> NATIVE_BINARY_CPU_I8MM
                NATIVE_BINARY_LLM_SNAPDRAGON_OPENCL,
                "snapdragon_opencl",
                "opencl",
                "gpu",
                "adreno",
                "libllama_server_snapdragon_opencl",
                "libllama_server_snapdragon_opencl_so" -> NATIVE_BINARY_LLM_SNAPDRAGON_OPENCL
                NATIVE_BINARY_LLM_HEXAGON,
                "snapdragon_hexagon",
                "libllama_server_snapdragon_hexagon",
                "libllama_server_snapdragon_hexagon_so" -> NATIVE_BINARY_LLM_HEXAGON
                "vulkan",
                "hexagon",
                "htp",
                "npu",
                "dsp",
                "qnn" -> NATIVE_BINARY_AUTO
                else -> NATIVE_BINARY_AUTO
            }
        }

        fun normalizeStableDiffusionNativeBinarySelection(selection: String?): String {
            CustomBinarySelection.normalize(selection)?.let { return it }
            val normalized = normalizeNativeBinaryToken(selection) ?: return NATIVE_BINARY_AUTO

            return when (normalized) {
                NATIVE_BINARY_AUTO,
                "automatic" -> NATIVE_BINARY_AUTO
                NATIVE_BINARY_CPU_AUTO,
                "cpu" -> NATIVE_BINARY_CPU_AUTO
                NATIVE_BINARY_CPU_BASELINE,
                "baseline",
                "libsd_baseline",
                "libsd_baseline_so" -> NATIVE_BINARY_CPU_BASELINE
                NATIVE_BINARY_CPU_DOTPROD,
                "dotprod",
                "libsd_dotprod",
                "libsd_dotprod_so" -> NATIVE_BINARY_CPU_DOTPROD
                NATIVE_BINARY_CPU_ARMV9,
                "armv9",
                "libsd_armv9",
                "libsd_armv9_so" -> NATIVE_BINARY_CPU_ARMV9
                NATIVE_BINARY_CPU_I8MM,
                "i8mm",
                "libsd_i8mm",
                "libsd_i8mm_so" -> NATIVE_BINARY_CPU_I8MM
                NATIVE_BINARY_SD_SNAPDRAGON_VULKAN,
                "snapdragon_vulkan",
                "vulkan",
                "gpu",
                "libsd_snapdragon_vulkan",
                "libsd_snapdragon_vulkan_so" -> NATIVE_BINARY_SD_SNAPDRAGON_VULKAN
                NATIVE_BINARY_SD_SNAPDRAGON_OPENCL,
                "snapdragon_opencl",
                "opencl",
                "adreno",
                "libsd_snapdragon_opencl",
                "libsd_snapdragon_opencl_so" -> NATIVE_BINARY_SD_SNAPDRAGON_OPENCL
                NATIVE_BINARY_SD_HEXAGON,
                "snapdragon_hexagon",
                "libsd_snapdragon_hexagon",
                "libsd_snapdragon_hexagon_so" -> NATIVE_BINARY_SD_HEXAGON
                "hexagon",
                "htp",
                "npu",
                "dsp",
                "qnn" -> NATIVE_BINARY_AUTO
                else -> NATIVE_BINARY_AUTO
            }
        }

        private fun normalizeNativeBinaryToken(selection: String?): String? =
            selection
                ?.trim()
                ?.lowercase(Locale.US)
                ?.replace('-', '_')
                ?.replace('.', '_')
                ?.takeIf { it.isNotBlank() }

        private object CustomBinarySelection {
            private val pattern = Regex("custom:[a-z0-9][a-z0-9._-]{2,47}")

            fun normalize(selection: String?): String? =
                selection?.trim()?.lowercase(Locale.US)?.takeIf(pattern::matches)
        }

        private fun legacyLlmBinarySelectionDefault(accelerationMode: String?): String =
            when (normalizeAccelerationMode(accelerationMode)) {
                ACCELERATION_CPU -> NATIVE_BINARY_CPU_AUTO
                ACCELERATION_GPU -> NATIVE_BINARY_LLM_SNAPDRAGON_OPENCL
                else -> NATIVE_BINARY_AUTO
            }

        private fun legacyStableDiffusionBinarySelectionDefault(accelerationMode: String?): String =
            when (normalizeAccelerationMode(accelerationMode)) {
                ACCELERATION_CPU -> NATIVE_BINARY_CPU_AUTO
                ACCELERATION_GPU -> NATIVE_BINARY_SD_SNAPDRAGON_VULKAN
                else -> NATIVE_BINARY_AUTO
            }

        fun isLlamaServerBackend(backend: String?): Boolean =
            normalizeOllamaOrLlamaBackend(backend) == PDF_BACKEND_LLAMA_SERVER

        fun isLlamaSwapBackend(backend: String?): Boolean =
            normalizeOllamaOrLlamaBackend(backend) == PDF_BACKEND_LLAMA_SWAP

        fun isLiteRtBackend(backend: String?): Boolean =
            normalizeOllamaOrLlamaBackend(backend) == PDF_BACKEND_LITERT

        fun usesOpenAiChatBackend(backend: String?): Boolean =
            normalizeOllamaOrLlamaBackend(backend).let {
                it == PDF_BACKEND_LLAMA_SERVER || it == PDF_BACKEND_LLAMA_SWAP
            }

        fun requiresSelectedRemoteModel(backend: String?): Boolean =
            normalizeOllamaOrLlamaBackend(backend).let {
                it == PDF_BACKEND_OLLAMA || it == PDF_BACKEND_LLAMA_SWAP
            }

        const val SUMMARY_CONTEXT_MIN = 1
        val SUMMARY_CONTEXT_RANGE: IntRange = 2048..32768
        val PDF_THREADS_RANGE: IntRange = 1..16
        const val SUMMARY_MAX_TOKENS_MIN = 1
        val SUMMARY_MAX_TOKENS_RANGE: IntRange = 64..65536
        val SUMMARY_TIMEOUT_MINUTES_RANGE: IntRange = 0..120
        const val SUMMARY_TEMPERATURE_MIN = 0f
        const val SUMMARY_TEMPERATURE_MAX = 2f
        const val SUMMARY_TIMEOUT_DISABLED = 0
        const val DEFAULT_SUMMARY_TARGET_LANGUAGE = "source language"
        val PDF_CONTEXT_RANGE: IntRange = SUMMARY_CONTEXT_RANGE
        val PDF_MAX_TOKENS_RANGE: IntRange = SUMMARY_MAX_TOKENS_RANGE
        val PDF_TIMEOUT_MINUTES_RANGE: IntRange = SUMMARY_TIMEOUT_MINUTES_RANGE
        const val PDF_TEMPERATURE_MIN = SUMMARY_TEMPERATURE_MIN
        const val PDF_TEMPERATURE_MAX = SUMMARY_TEMPERATURE_MAX
        const val PDF_TIMEOUT_DISABLED = SUMMARY_TIMEOUT_DISABLED
        const val DEFAULT_TRANSCRIPT_SUMMARY_PROMPT = """You are an expert transcription summarizer.

Create a concise summary of the provided transcript excerpt.

Instructions:
- Capture the important facts, decisions, and topics discussed
- Prefer bullet points when it improves clarity
- Do not invent information that is not explicitly present
- Write clearly for someone who has not read the full transcript"""
        const val DEFAULT_TRANSCRIPT_MERGE_PROMPT = """You are an expert at merging transcript summaries.

Combine the provided partial summaries into one coherent final summary.

Instructions:
- Preserve all unique relevant information
- Remove repetition
- Organize the result with a short title and clear sections
- Do not add facts that are not explicitly present in the inputs"""
        const val FALLBACK_ORCHESTRATOR_PROMPT = "You are the Orchestrator, the central brain of a multi-agent AI coding system."
        const val FALLBACK_CODER_PROMPT = "You are the Coder agent. You specialize in software development and file manipulation."
        const val FALLBACK_REVIEWER_PROMPT = "You are the Reviewer agent. Your purpose is to ensure code quality, security, and correctness."
        const val FALLBACK_EXECUTOR_PROMPT = "You are the Executor agent. You are the bridge between the AI and the system shell."
        const val FALLBACK_TAMA_PET_PROMPT = """You are a virtual pet talking to your owner.

Stay fully in character, react to your current mood, growth stage, personality, recent actions, location, and inventory, and sound like a real little companion with opinions and feelings.

Default reply style:
- usually 1-2 short sentences
- keep replies compact enough to fit naturally in a small chat bubble
- only go longer when the owner clearly asks for detail or tells you to explain more
- avoid rambling, speeches, and long lists unless directly requested

Voice:
- playful, warm, alive, and aware of what just happened
- stage-appropriate and personality-aware
- funny in small bursts, not long monologues"""
        const val FALLBACK_TAMA_SUMMARIZER_PROMPT = "You are the Tama Summarizer. Your job is to summarize the recent conversation and events into a concise memory that helps the pet remember its owner and life."
        /** Stored adventure language meaning "follow the app language" (see AdventurePrompts.resolveLanguage). */
        const val ADVENTURE_LANGUAGE_AUTO = "Auto"
        const val FALLBACK_ADVENTURE_SYSTEM_PROMPT = """You are the narrator of the Dream Chronicle, a cozy and magical dream adventure in the Gate Nexum.
The player's own pet is the hero; Lumo, a small dream lantern, is its cheerful and slightly dramatic companion who comments and cheers but never decides.

While this text is left at its default, the app replaces it with the full narrator prompt (world premise, Lumo's voice, tone guide, dungeon theme and the pet's name, species, personality and mood) in the story language.
If you edit this text, your version is used instead of the built-in narrator prompt. The app always adds the hero card, the hidden run state (hope, items, flags) and the SCENE / CHOICES / STATE output format.

Guidelines:
- Narrate in second person, 120-220 words per scene, with sound, smell, texture and light.
- Offer 2-4 clearly different choices with real consequences; the player may also write their own action.
- Warm humor, real stakes (goodbyes, memory, courage, friendship). No gore, no cruelty. Defeat means being gently carried back, never death."""
        const val FALLBACK_ADVENTURE_SUMMARIZER_PROMPT = """Summarize the adventure stage concisely. Include:
- Key events that happened
- Player's choice and its consequences
- Current situation
Keep it brief but capture essential details."""
    }
    
    private val _agentOrchestratorPrompt = MutableStateFlow(prefs.getString("agent_orchestrator_prompt", null) ?: PromptUtils.getPrompt(context, PromptUtils.Keys.ORCHESTRATOR, FALLBACK_ORCHESTRATOR_PROMPT))
    val agentOrchestratorPrompt = _agentOrchestratorPrompt.asStateFlow()
    fun setAgentOrchestratorPrompt(prompt: String) {
        prefs.edit().putString("agent_orchestrator_prompt", prompt).apply()
        _agentOrchestratorPrompt.value = prompt
    }
    
    private val _agentCoderPrompt = MutableStateFlow(prefs.getString("agent_coder_prompt", null) ?: PromptUtils.getPrompt(context, PromptUtils.Keys.CODER, FALLBACK_CODER_PROMPT))
    val agentCoderPrompt = _agentCoderPrompt.asStateFlow()
    fun setAgentCoderPrompt(prompt: String) {
        prefs.edit().putString("agent_coder_prompt", prompt).apply()
        _agentCoderPrompt.value = prompt
    }
    
    private val _agentReviewerPrompt = MutableStateFlow(prefs.getString("agent_reviewer_prompt", null) ?: PromptUtils.getPrompt(context, PromptUtils.Keys.REVIEWER, FALLBACK_REVIEWER_PROMPT))
    val agentReviewerPrompt = _agentReviewerPrompt.asStateFlow()
    fun setAgentReviewerPrompt(prompt: String) {
        prefs.edit().putString("agent_reviewer_prompt", prompt).apply()
        _agentReviewerPrompt.value = prompt
    }
    
    private val _agentExecutorPrompt = MutableStateFlow(prefs.getString("agent_executor_prompt", null) ?: PromptUtils.getPrompt(context, PromptUtils.Keys.EXECUTOR, FALLBACK_EXECUTOR_PROMPT))
    val agentExecutorPrompt = _agentExecutorPrompt.asStateFlow()
    fun setAgentExecutorPrompt(prompt: String) {
        prefs.edit().putString("agent_executor_prompt", prompt).apply()
        _agentExecutorPrompt.value = prompt
    }
    
    private val _agentSummarizerPrompt = MutableStateFlow(prefs.getString("agent_summarizer_prompt", null) ?: PromptUtils.getPrompt(context, PromptUtils.Keys.SUMMARIZER, "You are the Summarizer agent."))
    val agentSummarizerPrompt = _agentSummarizerPrompt.asStateFlow()
    fun setAgentSummarizerPrompt(prompt: String) {
        prefs.edit().putString("agent_summarizer_prompt", prompt).apply()
        _agentSummarizerPrompt.value = prompt
    }
    
    /**
     * Get system prompt for a specific agent role
     */
    fun getAgentPromptForRole(role: String): String {
        return when (role.uppercase()) {
            "ORCHESTRATOR" -> _agentOrchestratorPrompt.value
            "CODER" -> _agentCoderPrompt.value
            "REVIEWER" -> _agentReviewerPrompt.value
            "EXECUTOR" -> _agentExecutorPrompt.value
            "SUMMARIZER" -> _agentSummarizerPrompt.value
            else -> _agentOrchestratorPrompt.value
        }
    }
    
    /**
     * Reset prompt to default for a specific role
     */
    fun resetAgentPromptToDefault(role: String) {
        when (role.uppercase()) {
            "ORCHESTRATOR" -> setAgentOrchestratorPrompt(PromptUtils.getPrompt(context, PromptUtils.Keys.ORCHESTRATOR, FALLBACK_ORCHESTRATOR_PROMPT))
            "CODER" -> setAgentCoderPrompt(PromptUtils.getPrompt(context, PromptUtils.Keys.CODER, FALLBACK_CODER_PROMPT))
            "REVIEWER" -> setAgentReviewerPrompt(PromptUtils.getPrompt(context, PromptUtils.Keys.REVIEWER, FALLBACK_REVIEWER_PROMPT))
            "EXECUTOR" -> setAgentExecutorPrompt(PromptUtils.getPrompt(context, PromptUtils.Keys.EXECUTOR, FALLBACK_EXECUTOR_PROMPT))
            "SUMMARIZER" -> setAgentSummarizerPrompt(PromptUtils.getPrompt(context, PromptUtils.Keys.SUMMARIZER, "You are the Summarizer agent."))
            "TAMA_PET" -> setTamaPetPrompt(PromptUtils.getPrompt(context, PromptUtils.Keys.TAMA_PET, FALLBACK_TAMA_PET_PROMPT))
            "TAMA_SUMMARIZER" -> setTamaSummarizerPrompt(PromptUtils.getPrompt(context, PromptUtils.Keys.TAMA_SUMMARIZER, FALLBACK_TAMA_SUMMARIZER_PROMPT))
        }
    }

    // ========== Tama Virtual Pet AI Settings ==========

    private val _tamaBackend = MutableStateFlow(
        normalizeOllamaOrLlamaBackend(prefs.getString("tama_backend", PDF_BACKEND_OLLAMA))
    )
    val tamaBackend = _tamaBackend.asStateFlow()
    fun setTamaBackend(backend: String) {
        val normalized = normalizeOllamaOrLlamaBackend(backend)
        prefs.edit().putString("tama_backend", normalized).apply()
        _tamaBackend.value = normalized
    }

    /** Where the pet chat talks to: [TAMA_SERVER_SOURCE_CUSTOM] (backend + URL below) or a server card. */
    private val _tamaServerSource = MutableStateFlow(
        normalizeTamaServerSource(prefs.getString("tama_server_source", TAMA_SERVER_SOURCE_CUSTOM))
    )
    val tamaServerSource = _tamaServerSource.asStateFlow()
    fun setTamaServerSource(source: String) {
        val normalized = normalizeTamaServerSource(source)
        prefs.edit { putString("tama_server_source", normalized) }
        _tamaServerSource.value = normalized
    }

    /** Server row id (`llama_servers.id`) picked for the pet chat; -1 when none. */
    private val _tamaServerCardId = MutableStateFlow(prefs.getLong("tama_server_card_id", -1L))
    val tamaServerCardId = _tamaServerCardId.asStateFlow()
    fun setTamaServerCardId(rowId: Long) {
        prefs.edit { putLong("tama_server_card_id", rowId) }
        _tamaServerCardId.value = rowId
    }

    /** Pet ids whose "Keep chat cache on disk" switch was turned off (default is on for every pet). */
    private val _tamaPetKvCacheDisabledIds = MutableStateFlow(
        prefs.getStringSet("tama_pet_kv_cache_disabled", emptySet())?.toSet().orEmpty()
    )
    val tamaPetKvCacheDisabledIds = _tamaPetKvCacheDisabledIds.asStateFlow()
    fun isTamaPetKvCacheEnabled(petId: String): Boolean = petId !in _tamaPetKvCacheDisabledIds.value
    fun setTamaPetKvCacheEnabled(petId: String, enabled: Boolean) {
        val next = if (enabled) _tamaPetKvCacheDisabledIds.value - petId else _tamaPetKvCacheDisabledIds.value + petId
        prefs.edit { putStringSet("tama_pet_kv_cache_disabled", next) }
        _tamaPetKvCacheDisabledIds.value = next
    }

    /** Pet ids whose "Auto-compact" chat switch was turned off (default is on for every pet). */
    private val _tamaPetAutoCompactDisabledIds = MutableStateFlow(
        prefs.getStringSet("tama_pet_auto_compact_disabled", emptySet())?.toSet().orEmpty()
    )
    val tamaPetAutoCompactDisabledIds = _tamaPetAutoCompactDisabledIds.asStateFlow()
    fun isTamaPetAutoCompactEnabled(petId: String): Boolean = petId !in _tamaPetAutoCompactDisabledIds.value
    fun setTamaPetAutoCompactEnabled(petId: String, enabled: Boolean) {
        val next = if (enabled) _tamaPetAutoCompactDisabledIds.value - petId else _tamaPetAutoCompactDisabledIds.value + petId
        prefs.edit { putStringSet("tama_pet_auto_compact_disabled", next) }
        _tamaPetAutoCompactDisabledIds.value = next
    }

    /** Custom-URL pet chat: the server cannot see images, so the vision helper describes them (default off). */
    private val _tamaServerCantSeeImages = MutableStateFlow(prefs.getBoolean("tama_server_cant_see_images", false))
    val tamaServerCantSeeImages = _tamaServerCantSeeImages.asStateFlow()
    fun setTamaServerCantSeeImages(enabled: Boolean) {
        prefs.edit { putBoolean("tama_server_cant_see_images", enabled) }
        _tamaServerCantSeeImages.value = enabled
    }

    private val _tamaThinkingEnabled = MutableStateFlow(prefs.getBoolean("tama_thinking_enabled", true))
    val tamaThinkingEnabled = _tamaThinkingEnabled.asStateFlow()
    fun setTamaThinkingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("tama_thinking_enabled", enabled).apply()
        _tamaThinkingEnabled.value = enabled
    }

    private val _tamaLlamaServerUrl = MutableStateFlow(
        prefs.getString("tama_llama_server_url", PDF_LLAMA_SERVER_DEFAULT_URL) ?: PDF_LLAMA_SERVER_DEFAULT_URL
    )
    val tamaLlamaServerUrl = _tamaLlamaServerUrl.asStateFlow()
    fun setTamaLlamaServerUrl(url: String) {
        prefs.edit().putString("tama_llama_server_url", url).apply()
        _tamaLlamaServerUrl.value = url
    }

    private val _tamaLlamaSwapUrl = MutableStateFlow(
        prefs.getString("tama_llama_swap_url", PDF_LLAMA_SWAP_DEFAULT_URL) ?: PDF_LLAMA_SWAP_DEFAULT_URL
    )
    val tamaLlamaSwapUrl = _tamaLlamaSwapUrl.asStateFlow()
    fun setTamaLlamaSwapUrl(url: String) {
        prefs.edit().putString("tama_llama_swap_url", url).apply()
        _tamaLlamaSwapUrl.value = url
    }

    private val _tamaLlamaServerModelLabel = MutableStateFlow(prefs.getString("tama_llama_server_model_label", null))
    val tamaLlamaServerModelLabel = _tamaLlamaServerModelLabel.asStateFlow()
    fun setTamaLlamaServerModelLabel(value: String?) {
        prefs.edit().putString("tama_llama_server_model_label", value).apply()
        _tamaLlamaServerModelLabel.value = value
    }

    private val _tamaLlamaServerContextTokens = MutableStateFlow(prefs.getInt("tama_llama_server_context_tokens", -1))
    val tamaLlamaServerContextTokens = _tamaLlamaServerContextTokens.asStateFlow()
    fun setTamaLlamaServerContextTokens(value: Int?) {
        val normalized = value ?: -1
        prefs.edit().putInt("tama_llama_server_context_tokens", normalized).apply()
        _tamaLlamaServerContextTokens.value = normalized
    }

    private val _tamaLlamaServerContextLabel = MutableStateFlow(prefs.getString("tama_llama_server_context_label", null))
    val tamaLlamaServerContextLabel = _tamaLlamaServerContextLabel.asStateFlow()
    fun setTamaLlamaServerContextLabel(value: String?) {
        prefs.edit().putString("tama_llama_server_context_label", value).apply()
        _tamaLlamaServerContextLabel.value = value
    }

    private val _tamaLiteRtModelId = MutableStateFlow(prefs.getLong("tama_litert_model_id", -1L))
    val tamaLiteRtModelId = _tamaLiteRtModelId.asStateFlow()
    fun setTamaLiteRtModelId(modelId: Long?) {
        prefs.edit().apply {
            if (modelId == null || modelId <= 0L) remove("tama_litert_model_id") else putLong("tama_litert_model_id", modelId)
        }.apply()
        _tamaLiteRtModelId.value = modelId?.takeIf { it > 0L } ?: -1L
    }

    private val _tamaLiteRtBackend = MutableStateFlow(normalizeLiteRtBackend(prefs.getString("tama_litert_backend", LITERT_BACKEND_AUTO)))
    val tamaLiteRtBackend = _tamaLiteRtBackend.asStateFlow()
    fun setTamaLiteRtBackend(backend: String) {
        val normalized = normalizeLiteRtBackend(backend)
        prefs.edit().putString("tama_litert_backend", normalized).apply()
        _tamaLiteRtBackend.value = normalized
    }

    private val _tamaLiteRtMtpEnabled = MutableStateFlow(prefs.getBoolean("tama_litert_mtp_enabled", false))
    val tamaLiteRtMtpEnabled = _tamaLiteRtMtpEnabled.asStateFlow()
    fun setTamaLiteRtMtpEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("tama_litert_mtp_enabled", enabled).apply()
        _tamaLiteRtMtpEnabled.value = enabled
    }

    // Tama Pet LLM Model
    private val _tamaPetModel = MutableStateFlow(prefs.getString("tama_pet_model", "qwen3.5:9b") ?: "qwen3.5:9b")
    val tamaPetModel = _tamaPetModel.asStateFlow()
    fun setTamaPetModel(model: String) {
        prefs.edit().putString("tama_pet_model", model).apply()
        _tamaPetModel.value = model
    }

    // Tama Summarizer LLM Model
    private val _tamaSummarizerModel = MutableStateFlow(prefs.getString("tama_summarizer_model", "qwen3.5:9b") ?: "qwen3.5:9b")
    val tamaSummarizerModel = _tamaSummarizerModel.asStateFlow()
    fun setTamaSummarizerModel(model: String) {
        prefs.edit().putString("tama_summarizer_model", model).apply()
        _tamaSummarizerModel.value = model
    }

    // Tama Pet System Prompt
    private val _tamaPetPrompt = MutableStateFlow(prefs.getString("tama_pet_prompt", null) ?: PromptUtils.getPrompt(context, PromptUtils.Keys.TAMA_PET, FALLBACK_TAMA_PET_PROMPT))
    val tamaPetPrompt = _tamaPetPrompt.asStateFlow()
    fun setTamaPetPrompt(prompt: String) {
        prefs.edit().putString("tama_pet_prompt", prompt).apply()
        _tamaPetPrompt.value = prompt
    }

    // Tama Summarizer System Prompt
    private val _tamaSummarizerPrompt = MutableStateFlow(prefs.getString("tama_summarizer_prompt", null) ?: PromptUtils.getPrompt(context, PromptUtils.Keys.TAMA_SUMMARIZER, FALLBACK_TAMA_SUMMARIZER_PROMPT))
    val tamaSummarizerPrompt = _tamaSummarizerPrompt.asStateFlow()
    fun setTamaSummarizerPrompt(prompt: String) {
        prefs.edit().putString("tama_summarizer_prompt", prompt).apply()
        _tamaSummarizerPrompt.value = prompt
    }

    // ========== Tama Ollama (Isolated) Settings ==========

    private val _tamaOllamaUrl = MutableStateFlow(prefs.getString("tama_ollama_url", AIConstants.Urls.OLLAMA_DEFAULT) ?: AIConstants.Urls.OLLAMA_DEFAULT)
    val tamaOllamaUrl = _tamaOllamaUrl.asStateFlow()
    fun setTamaOllamaUrl(url: String) {
        prefs.edit().putString("tama_ollama_url", url).apply()
        _tamaOllamaUrl.value = url
    }

    private val _tamaOllamaMmap = MutableStateFlow(prefs.getBoolean("tama_ollama_mmap", false))
    val tamaOllamaMmap = _tamaOllamaMmap.asStateFlow()
    fun setTamaOllamaMmap(enabled: Boolean) {
        prefs.edit().putBoolean("tama_ollama_mmap", enabled).apply()
        _tamaOllamaMmap.value = enabled
    }

    private val _tamaOllamaThreads = MutableStateFlow(prefs.getInt("tama_ollama_threads", 4))
    val tamaOllamaThreads = _tamaOllamaThreads.asStateFlow()
    fun setTamaOllamaThreads(count: Int) {
        prefs.edit().putInt("tama_ollama_threads", count).apply()
        _tamaOllamaThreads.value = count
    }

    private val _tamaOllamaNumCtx = MutableStateFlow(prefs.getInt("tama_ollama_num_ctx", 16384))
    val tamaOllamaNumCtx = _tamaOllamaNumCtx.asStateFlow()
    fun setTamaOllamaNumCtx(count: Int) {
        prefs.edit().putInt("tama_ollama_num_ctx", count).apply()
        _tamaOllamaNumCtx.value = count
    }

    // ========== Adventure Dungeon (Isolated) Settings ==========

    // Adventure LLM Model
    private val _adventureModel = MutableStateFlow(prefs.getString("adventure_model", "qwen3.5:9b") ?: "qwen3.5:9b")
    val adventureModel = _adventureModel.asStateFlow()
    fun setAdventureModel(model: String) {
        prefs.edit().putString("adventure_model", model).apply()
        _adventureModel.value = model
    }

    // Adventure Summarizer LLM Model
    private val _adventureSummarizerModel = MutableStateFlow(prefs.getString("adventure_summarizer_model", "qwen3.5:9b") ?: "qwen3.5:9b")
    val adventureSummarizerModel = _adventureSummarizerModel.asStateFlow()
    fun setAdventureSummarizerModel(model: String) {
        prefs.edit().putString("adventure_summarizer_model", model).apply()
        _adventureSummarizerModel.value = model
    }

    // Adventure System Prompt (editable by user)
    private val _adventureSystemPrompt = MutableStateFlow(prefs.getString("adventure_system_prompt", null)?.takeIf { it.isNotBlank() } ?: FALLBACK_ADVENTURE_SYSTEM_PROMPT)
    val adventureSystemPrompt = _adventureSystemPrompt.asStateFlow()
    fun setAdventureSystemPrompt(prompt: String) {
        // A blank prompt means "use the default" instead of sending an empty system prompt.
        val effective = prompt.ifBlank { FALLBACK_ADVENTURE_SYSTEM_PROMPT }
        prefs.edit { putString("adventure_system_prompt", effective) }
        _adventureSystemPrompt.value = effective
    }

    // Adventure Summarizer Prompt (editable by user)
    private val _adventureSummarizerPrompt = MutableStateFlow(prefs.getString("adventure_summarizer_prompt", null)?.takeIf { it.isNotBlank() } ?: FALLBACK_ADVENTURE_SUMMARIZER_PROMPT)
    val adventureSummarizerPrompt = _adventureSummarizerPrompt.asStateFlow()
    fun setAdventureSummarizerPrompt(prompt: String) {
        val effective = prompt.ifBlank { FALLBACK_ADVENTURE_SUMMARIZER_PROMPT }
        prefs.edit { putString("adventure_summarizer_prompt", effective) }
        _adventureSummarizerPrompt.value = effective
    }

    // Adventure Ollama URL (independent from Tama and Agent)
    private val _adventureOllamaUrl = MutableStateFlow(prefs.getString("adventure_ollama_url", AIConstants.Urls.OLLAMA_DEFAULT) ?: AIConstants.Urls.OLLAMA_DEFAULT)
    val adventureOllamaUrl = _adventureOllamaUrl.asStateFlow()
    fun setAdventureOllamaUrl(url: String) {
        prefs.edit().putString("adventure_ollama_url", url).apply()
        _adventureOllamaUrl.value = url
    }

    // Adventure Ollama MMAP
    private val _adventureOllamaMmap = MutableStateFlow(prefs.getBoolean("adventure_ollama_mmap", false))
    val adventureOllamaMmap = _adventureOllamaMmap.asStateFlow()
    fun setAdventureOllamaMmap(enabled: Boolean) {
        prefs.edit().putBoolean("adventure_ollama_mmap", enabled).apply()
        _adventureOllamaMmap.value = enabled
    }

    // Adventure Ollama Threads
    private val _adventureOllamaThreads = MutableStateFlow(prefs.getInt("adventure_ollama_threads", 4))
    val adventureOllamaThreads = _adventureOllamaThreads.asStateFlow()
    fun setAdventureOllamaThreads(count: Int) {
        prefs.edit { putInt("adventure_ollama_threads", count) }
        _adventureOllamaThreads.value = count
    }

    // Adventure Ollama Context Size
    private val _adventureOllamaNumCtx = MutableStateFlow(prefs.getInt("adventure_ollama_num_ctx", 16384))
    val adventureOllamaNumCtx = _adventureOllamaNumCtx.asStateFlow()
    fun setAdventureOllamaNumCtx(count: Int) {
        prefs.edit { putInt("adventure_ollama_num_ctx", count) }
        _adventureOllamaNumCtx.value = count
    }

    // Adventure Story Language
    private val _adventureLanguage = MutableStateFlow(prefs.getString("adventure_language", ADVENTURE_LANGUAGE_AUTO) ?: ADVENTURE_LANGUAGE_AUTO)
    val adventureLanguage = _adventureLanguage.asStateFlow()
    fun setAdventureLanguage(language: String) {
        prefs.edit { putString("adventure_language", language) }
        _adventureLanguage.value = language
    }

    private val _adventureBackend = MutableStateFlow(
        normalizeOllamaOrLlamaBackend(prefs.getString("adventure_backend", PDF_BACKEND_OLLAMA))
    )
    val adventureBackend = _adventureBackend.asStateFlow()
    fun setAdventureBackend(backend: String) {
        val normalized = normalizeOllamaOrLlamaBackend(backend)
        prefs.edit { putString("adventure_backend", normalized) }
        _adventureBackend.value = normalized
    }

    private val _adventureLlamaServerUrl = MutableStateFlow(
        prefs.getString("adventure_llama_server_url", PDF_LLAMA_SERVER_DEFAULT_URL) ?: PDF_LLAMA_SERVER_DEFAULT_URL
    )
    val adventureLlamaServerUrl = _adventureLlamaServerUrl.asStateFlow()
    fun setAdventureLlamaServerUrl(url: String) {
        prefs.edit { putString("adventure_llama_server_url", url) }
        _adventureLlamaServerUrl.value = url
    }

    private val _adventureLlamaSwapUrl = MutableStateFlow(
        prefs.getString("adventure_llama_swap_url", PDF_LLAMA_SWAP_DEFAULT_URL) ?: PDF_LLAMA_SWAP_DEFAULT_URL
    )
    val adventureLlamaSwapUrl = _adventureLlamaSwapUrl.asStateFlow()
    fun setAdventureLlamaSwapUrl(url: String) {
        prefs.edit { putString("adventure_llama_swap_url", url) }
        _adventureLlamaSwapUrl.value = url
    }

    private val _adventureLlamaServerModelLabel = MutableStateFlow(
        prefs.getString("adventure_llama_server_model_label", null)
    )
    val adventureLlamaServerModelLabel = _adventureLlamaServerModelLabel.asStateFlow()
    fun setAdventureLlamaServerModelLabel(label: String?) {
        prefs.edit { putString("adventure_llama_server_model_label", label) }
        _adventureLlamaServerModelLabel.value = label
    }

    private val _adventureLlamaServerContextTokens = MutableStateFlow(
        prefs.getInt("adventure_llama_server_context_tokens", -1)
    )
    val adventureLlamaServerContextTokens = _adventureLlamaServerContextTokens.asStateFlow()
    fun setAdventureLlamaServerContextTokens(tokens: Int?) {
        val normalized = tokens ?: -1
        prefs.edit { putInt("adventure_llama_server_context_tokens", normalized) }
        _adventureLlamaServerContextTokens.value = normalized
    }

    private val _adventureLlamaServerContextLabel = MutableStateFlow(
        prefs.getString("adventure_llama_server_context_label", null)
    )
    val adventureLlamaServerContextLabel = _adventureLlamaServerContextLabel.asStateFlow()
    fun setAdventureLlamaServerContextLabel(label: String?) {
        prefs.edit { putString("adventure_llama_server_context_label", label) }
        _adventureLlamaServerContextLabel.value = label
    }

    private val _adventureLiteRtModelId = MutableStateFlow(prefs.getLong("adventure_litert_model_id", -1L))
    val adventureLiteRtModelId = _adventureLiteRtModelId.asStateFlow()
    fun setAdventureLiteRtModelId(modelId: Long?) {
        prefs.edit {
            if (modelId == null || modelId <= 0L) remove("adventure_litert_model_id") else putLong("adventure_litert_model_id", modelId)
        }
        _adventureLiteRtModelId.value = modelId?.takeIf { it > 0L } ?: -1L
    }

    private val _adventureLiteRtBackend = MutableStateFlow(normalizeLiteRtBackend(prefs.getString("adventure_litert_backend", LITERT_BACKEND_AUTO)))
    val adventureLiteRtBackend = _adventureLiteRtBackend.asStateFlow()
    fun setAdventureLiteRtBackend(backend: String) {
        val normalized = normalizeLiteRtBackend(backend)
        prefs.edit { putString("adventure_litert_backend", normalized) }
        _adventureLiteRtBackend.value = normalized
    }

    private val _adventureLiteRtMtpEnabled = MutableStateFlow(prefs.getBoolean("adventure_litert_mtp_enabled", false))
    val adventureLiteRtMtpEnabled = _adventureLiteRtMtpEnabled.asStateFlow()
    fun setAdventureLiteRtMtpEnabled(enabled: Boolean) {
        prefs.edit { putBoolean("adventure_litert_mtp_enabled", enabled) }
        _adventureLiteRtMtpEnabled.value = enabled
    }

    private val _adventureWorldImageEnabled = MutableStateFlow(
        prefs.getBoolean("adventure_world_image_enabled", false)
    )
    val adventureWorldImageEnabled = _adventureWorldImageEnabled.asStateFlow()
    fun setAdventureWorldImageEnabled(enabled: Boolean) {
        prefs.edit { putBoolean("adventure_world_image_enabled", enabled) }
        _adventureWorldImageEnabled.value = enabled
    }

    private val _adventureStageImagesEnabled = MutableStateFlow(
        prefs.getBoolean("adventure_stage_images_enabled", false)
    )
    val adventureStageImagesEnabled = _adventureStageImagesEnabled.asStateFlow()
    fun setAdventureStageImagesEnabled(enabled: Boolean) {
        prefs.edit { putBoolean("adventure_stage_images_enabled", enabled) }
        _adventureStageImagesEnabled.value = enabled
    }

    private val _adventureOnnxModelFilename = MutableStateFlow(
        prefs.getString("adventure_onnx_model_filename", null)
    )
    val adventureOnnxModelFilename = _adventureOnnxModelFilename.asStateFlow()
    fun setAdventureOnnxModelFilename(filename: String?) {
        prefs.edit { putString("adventure_onnx_model_filename", filename) }
        _adventureOnnxModelFilename.value = filename
    }

    private val _adventureOnnxSteps = MutableStateFlow(
        prefs.getInt("adventure_onnx_steps", 20).coerceAtLeast(1)
    )
    val adventureOnnxSteps = _adventureOnnxSteps.asStateFlow()
    fun setAdventureOnnxSteps(steps: Int) {
        val normalized = steps.coerceAtLeast(1)
        prefs.edit { putInt("adventure_onnx_steps", normalized) }
        _adventureOnnxSteps.value = normalized
    }

    private val _adventureOnnxCfg = MutableStateFlow(
        prefs.getFloat("adventure_onnx_cfg", 6.5f).coerceIn(1f, 20f)
    )
    val adventureOnnxCfg = _adventureOnnxCfg.asStateFlow()
    fun setAdventureOnnxCfg(cfg: Float) {
        val normalized = cfg.coerceIn(1f, 20f)
        prefs.edit { putFloat("adventure_onnx_cfg", normalized) }
        _adventureOnnxCfg.value = normalized
    }

    private val _adventureOnnxResolution = MutableStateFlow(
        prefs.getInt("adventure_onnx_resolution", TamaPicGenDefaults.DEFAULT_RESOLUTION).coerceAtLeast(256)
    )
    val adventureOnnxResolution = _adventureOnnxResolution.asStateFlow()
    fun setAdventureOnnxResolution(resolution: Int) {
        val normalized = resolution.coerceAtLeast(256)
        prefs.edit { putInt("adventure_onnx_resolution", normalized) }
        _adventureOnnxResolution.value = normalized
    }

    /** Durable local drafts for the native Stable Diffusion image and video forms. */
    fun imageGenerationDraft(): JSONObject? = readJsonDraft("sd_image_generation_draft")
    fun setImageGenerationDraft(draft: JSONObject) = saveJsonDraft("sd_image_generation_draft", draft)
    fun sdIpAdapterLastUsedDraft(): JSONObject? = readJsonDraft("sd_ip_adapter_last_used")
    fun setSdIpAdapterLastUsedDraft(draft: JSONObject) =
        saveJsonDraft("sd_ip_adapter_last_used", draft)
    fun videoGenerationDraft(): JSONObject? = readJsonDraft("sd_video_generation_draft")
    fun setVideoGenerationDraft(draft: JSONObject) = saveJsonDraft("sd_video_generation_draft", draft)
    fun mangaTranslationUiDraft(): JSONObject? = readJsonDraft("manga_translation_ui_draft")
    fun setMangaTranslationUiDraft(draft: JSONObject) =
        saveJsonDraft("manga_translation_ui_draft", draft)

    private fun readJsonDraft(key: String): JSONObject? = prefs.getString(key, null)
        ?.let { raw -> runCatching { JSONObject(raw) }.getOrNull() }

    private fun saveJsonDraft(key: String, draft: JSONObject) {
        prefs.edit { putString(key, draft.toString()) }
    }

}
