package com.example.llamadroid.service

import androidx.annotation.Keep
import com.example.llamadroid.data.SettingsRepository
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Shared bounds for the user-controlled video profile settings. These values
 * are intentionally kept separate from the native launch flags: segmenting,
 * frame count, and audio fallback are app-side processing policy.
 */
object LlamaVideoProfileLimits {
    const val MIN_SEGMENT_SECONDS: Int = 5
    const val MAX_SEGMENT_SECONDS: Int = 60
    /** Kept for decoding old per-server profiles; global video policy wins at request time. */
    const val DEFAULT_SEGMENT_SECONDS: Int = 12
    const val LEGACY_SEGMENT_SECONDS: Int = 30
    const val MIN_MAX_FRAMES: Int = 1
    const val MAX_MAX_FRAMES: Int = 24
    const val DEFAULT_MAX_FRAMES: Int = 24
    const val MIN_FPS: Float = 0.1f
    const val MAX_FPS: Float = 2.0f
    const val MIN_MAX_FPS: Float = MIN_FPS
    const val MAX_MAX_FPS: Float = MAX_FPS
    const val DEFAULT_MAX_FPS: Float = 2.0f
    const val MIN_TIMESTAMP_INTERVAL_MS: Int = 250
    const val MAX_TIMESTAMP_INTERVAL_MS: Int = 60_000
    const val TIMESTAMP_INTERVAL_STEP_MS: Int = 250

    fun normalizeSegmentSeconds(value: Int): Int =
        value.coerceIn(MIN_SEGMENT_SECONDS, MAX_SEGMENT_SECONDS)

    fun normalizeMaxFrames(value: Int): Int =
        value.coerceIn(MIN_MAX_FRAMES, MAX_MAX_FRAMES)

    fun normalizeMaxFps(value: Float): Float =
        value.takeIf { it.isFinite() }?.coerceIn(MIN_MAX_FPS, MAX_MAX_FPS)
            ?: DEFAULT_MAX_FPS
}

/**
 * A durable, app-managed llama.cpp launch snapshot owned by one native-chat
 * server entry.  It intentionally does not alter global LLM settings when a
 * chat starts that server.
 */
@Keep
data class LlamaServerLaunchProfile(
    val schemaVersion: Int = SCHEMA_VERSION,
    val modelPath: String = "",
    val mmprojPath: String? = null,
    val visionEnabled: Boolean = false,
    /** Native MTMD video input is opt-in and persisted with the launch snapshot. */
    val videoEnabled: Boolean = false,
    val videoFps: Float = NativeLlamaVideoSupport.DEFAULT_VIDEO_FPS,
    val videoTimestampIntervalMs: Int = NativeLlamaVideoSupport.DEFAULT_TIMESTAMP_INTERVAL_MS,
    /** Compatibility mirror for persistence; the global video policy controls request segments. */
    val videoSegmentSeconds: Int = LlamaVideoProfileLimits.LEGACY_SEGMENT_SECONDS,
    val videoMaxFrames: Int = LlamaVideoProfileLimits.DEFAULT_MAX_FRAMES,
    val videoMaxFps: Float = LlamaVideoProfileLimits.DEFAULT_MAX_FPS,
    /** Compatibility mirror; the global video policy controls direct audio at request time. */
    val videoAudioEnabled: Boolean = true,
    val videoWhisperParallelEnabled: Boolean = false,
    /** Session-private MTMD media directory; supplied only in short-lived runtime IPC. */
    val mediaPath: String? = null,
    /** Session-private ffmpeg directory; supplied only in short-lived runtime IPC. */
    val videoFfmpegDir: String? = null,
    val loraPath: String? = null,
    /** Ordered, uncapped LoRA stack; duplicates are retained intentionally. */
    val loras: List<LlamaLoraSpec> = emptyList(),
    /** Network binding is part of the launch command, not a UI-only preference. */
    val host: String = "127.0.0.1",
    val serverPort: Int = 8080,
    val threads: Int = 4,
    val batchSize: Int = 512,
    val physicalBatchSize: Int? = null,
    /** Optional CPU threads used for batch and prompt processing. */
    val threadsBatch: Int? = null,
    val contextSize: Int = 8192,
    /** Launch temperature; null is Auto (no `--temp` flag). */
    val temperature: Float? = null,
    val kvCacheEnabled: Boolean = false,
    val kvCacheTypeK: String = "f16",
    val kvCacheTypeV: String = "f16",
    val kvCacheReuse: Int = 0,
    val kvOffloadMode: String = LlamaKvOffloadMode.AUTO.value,
    /** Canonical llama.cpp model loading mode. */
    val loadMode: String = LlamaLoadMode.MMAP.value,
    /** Deprecated compatibility mirror for profiles written before --load-mode. */
    val noMmap: Boolean = false,
    val parallel: Int? = null,
    val cacheRam: Int? = null,
    val contextCheckpoints: Int? = null,
    val checkpointMinStep: Int? = null,
    val cachePrompt: Boolean = true,
    val cacheIdleSlots: Boolean = true,
    val kvUnifiedMode: String = LlamaKvUnifiedMode.AUTO.value,
    val swaFull: Boolean = false,
    val sleepIdleSeconds: Int? = 1800,
    /** App-owned process shutdown, separate from llama.cpp's model sleep setting. */
    val idleStopSeconds: Int? = null,
    val customFlags: String? = null,
    val flashAttention: Boolean = false,
    /** Keep the model's reasoning in history (`--reasoning-preserve`); on by default. */
    val reasoningPreserve: Boolean = true,
    /** Server `--reasoning` mode: auto (no flag), on or off. */
    val reasoningMode: String = LlamaReasoning.MODE_AUTO,
    /** Server `--reasoning-effort`: default (no flag) or minimal..max. */
    val reasoningEffort: String = LlamaReasoning.EFFORT_DEFAULT,
    /** OpenCL-only placement policy for this launch profile. */
    val openClCpuTargetGpuDraft: Boolean = false,
    /**
     * The llama-server binary requested by this profile. Null is reserved for profiles written
     * before binary selection became part of the snapshot and falls back to the global setting.
     */
    val nativeBinarySelection: String? = null,
    val nativeToolsEnabled: Boolean = false,
    val commandTemplate: String? = null,
    val speculativeEnabled: Boolean = false,
    val speculativeMode: String? = null,
    val draftModelPath: String? = null,
    val draftMax: Int = 3,
    val draftMin: Int = 0,
    val draftPMin: Float = 0f,
    val draftThreads: Int = 4,
    val draftThreadsBatch: Int = 4,
    val mtpDraftMax: Int = 3,
    val mtpDraftMin: Int = 0,
    val mtpDraftPMin: Float = 0f,
    val mtpUseDraftModel: Boolean = false,
    val draftDeviceMode: String = LlamaDraftDeviceMode.AUTO.value,
    val ngramModNMatch: Int = 24,
    val ngramModNMin: Int = 48,
    val ngramModNMax: Int = 64,
    val ngramSimpleSizeN: Int = 12,
    val ngramSimpleSizeM: Int = 48,
    val ngramSimpleMinHits: Int = 1,
    val ngramMapKSizeN: Int = 12,
    val ngramMapKSizeM: Int = 48,
    val ngramMapKMinHits: Int = 1,
    val ngramMapK4VSizeN: Int = 12,
    val ngramMapK4VSizeM: Int = 48,
    val ngramMapK4VMinHits: Int = 1,
    /** Hexagon engines: null = follow the per-model saved choice, true/false = forced for this server (R36 H1). */
    val hexagonNoHost: Boolean? = null,
    /** MoE expert placement / cache / lazy tables (R38b); see [LlamaMoeOptions]. */
    val moeCpuMode: String = LlamaMoeOptions.MOE_OFF,
    val moeCpuLayers: Int = 0,
    val moeCacheMib: Int = 0,
    val moeCacheCpuShare: Float? = null,
    val lazyMode: String = LlamaMoeOptions.LAZY_DEFAULT,
    val engramTablePath: String? = null,
    /** R41 file-access / repack / cache direct I/O / diagnostics; see [LlamaMoeOptions]. */
    val mmapAdvice: String = LlamaMoeOptions.ADVICE_NORMAL,
    val repackMode: String = LlamaMoeOptions.REPACK_AUTO,
    val cacheDirectIo: String = LlamaMoeOptions.DIRECT_IO_AUTO,
    val npuOpProfile: Boolean = false,
    val schedulerDebug: Boolean = false,
    /** R42 typed options; unset defaults emit nothing (see [LlamaExtraOptions]). */
    val logLevel: Int? = null,
    val skipWarmup: Boolean? = null,
    val fitMode: String = LlamaExtraOptions.FIT_DEFAULT,
    val npuSessions: Int = 1,
    val hexOpBatch: Int? = null,
    val hexOpQueue: Int? = null,
    val hexOpPoll: Int? = null,
    /** R43: Verbose NPU log diagnostic (`GGML_HEXAGON_VERBOSE=1`); default off keeps saved servers unchanged. */
    val npuVerboseLog: Boolean = false
) {
    fun extraOptions(): LlamaExtraOptions =
        LlamaExtraOptions(logLevel, skipWarmup, fitMode, npuSessions, hexOpBatch, hexOpQueue, hexOpPoll).normalized()

    fun moeOptions(): LlamaMoeOptions = LlamaMoeOptions(
        moeCpuMode, moeCpuLayers, moeCacheMib, moeCacheCpuShare, lazyMode, engramTablePath,
        mmapAdvice, repackMode, cacheDirectIo, npuOpProfile, schedulerDebug, npuVerboseLog
    ).normalized()

    fun hasModel(): Boolean = modelPath.isNotBlank()

    fun summary(): String = "${modelPath.substringAfterLast('/')} · $contextSize ctx · ${threads} threads"

    /**
     * The launcher-shaped projection used by saved-command tests and previews.
     * Keeping it here makes the snapshot-to-command contract explicit and prevents
     * individual callers from selectively mapping settings.
     */
    fun toLlamaConfig(): LlamaConfig {
        val mode = speculativeMode?.let(LlamaSpeculativeMode::fromFlagValue)
            ?.takeIf { speculativeEnabled }
        val configuredDraftModel = if (
            mode == LlamaSpeculativeMode.DRAFT_MTP && !mtpUseDraftModel
        ) {
            null
        } else {
            draftModelPath
        }
        return LlamaConfig(
            modelPath = modelPath,
            contextSize = contextSize,
            threads = threads,
            batchSize = batchSize,
            physicalBatchSize = physicalBatchSize,
            threadsBatch = threadsBatch,
            port = serverPort,
            temperature = temperature,
            host = host,
            mmprojPath = mmprojPath.takeIf { visionEnabled || videoEnabled },
            videoEnabled = videoEnabled,
            videoFps = videoFps,
            videoTimestampIntervalMs = videoTimestampIntervalMs,
            mediaPath = mediaPath,
            videoFfmpegDir = videoFfmpegDir,
            loadMode = resolvedLoadMode().value,
            loraPath = loraPath,
            loras = resolvedLoras(),
            kvCacheEnabled = kvCacheEnabled,
            kvCacheTypeK = kvCacheTypeK,
            kvCacheTypeV = kvCacheTypeV,
            kvCacheReuse = kvCacheReuse,
            kvOffloadMode = kvOffloadMode,
            noMmap = resolvedLoadMode() == LlamaLoadMode.NONE,
            speculativeMode = mode,
            draftModelPath = configuredDraftModel,
            draftMax = draftMax,
            draftMin = draftMin,
            draftPMin = draftPMin,
            draftThreads = draftThreads,
            draftThreadsBatch = draftThreadsBatch,
            draftDeviceMode = draftDeviceMode,
            mtpDraftMax = mtpDraftMax,
            mtpDraftMin = mtpDraftMin,
            mtpDraftPMin = mtpDraftPMin,
            ngramModNMatch = ngramModNMatch,
            ngramModNMin = ngramModNMin,
            ngramModNMax = ngramModNMax,
            ngramSimpleSizeN = ngramSimpleSizeN,
            ngramSimpleSizeM = ngramSimpleSizeM,
            ngramSimpleMinHits = ngramSimpleMinHits,
            ngramMapKSizeN = ngramMapKSizeN,
            ngramMapKSizeM = ngramMapKSizeM,
            ngramMapKMinHits = ngramMapKMinHits,
            ngramMapK4VSizeN = ngramMapK4VSizeN,
            ngramMapK4VSizeM = ngramMapK4VSizeM,
            ngramMapK4VMinHits = ngramMapK4VMinHits,
            nativeToolsEnabled = nativeToolsEnabled,
            parallel = parallel,
            cacheRam = cacheRam,
            contextCheckpoints = contextCheckpoints,
            checkpointMinStep = checkpointMinStep,
            cachePrompt = cachePrompt,
            cacheIdleSlots = cacheIdleSlots,
            kvUnifiedMode = kvUnifiedMode,
            swaFull = swaFull,
            sleepIdleSeconds = sleepIdleSeconds,
            customFlags = customFlags,
            flashAttention = flashAttention,
            openClCpuTargetGpuDraft = openClCpuTargetGpuDraft,
            reasoningPreserve = reasoningPreserve,
            reasoningMode = reasoningMode,
            reasoningEffort = reasoningEffort,
            hexagonNoHost = hexagonNoHost == true,
            moe = moeOptions(),
            extra = extraOptions()
        )
    }

    /** Resolve the legacy boolean for profiles constructed by older callers. */
    fun resolvedLoadMode(): LlamaLoadMode =
        if (noMmap) LlamaLoadMode.NONE else LlamaLoadMode.fromValue(loadMode)

    /** The new stack wins when present; otherwise retain the historical single path. */
    fun resolvedLoras(): List<LlamaLoraSpec> =
        loras.takeIf { it.isNotEmpty() }
            ?: loraPath?.trim()?.takeIf { it.isNotBlank() }?.let { listOf(LlamaLoraSpec(it)) }
            ?: emptyList()

    companion object {
        const val SCHEMA_VERSION: Int = 7
        private val gson = Gson()

        fun capture(settings: SettingsRepository): LlamaServerLaunchProfile = LlamaServerLaunchProfile(
            modelPath = settings.selectedModelPath.value.orEmpty(),
            mmprojPath = settings.selectedMmprojPath.value,
            visionEnabled = settings.enableVision.value,
            videoEnabled = settings.llamaVideoEnabled.value,
            videoFps = settings.llamaVideoFps.value,
            videoTimestampIntervalMs = settings.llamaVideoTimestampIntervalMs.value,
            videoSegmentSeconds = settings.llamaVideoSegmentSeconds.value,
            videoMaxFrames = settings.llamaVideoMaxFrames.value,
            videoMaxFps = settings.llamaVideoMaxFps.value,
            videoAudioEnabled = settings.llamaVideoAudioEnabled.value,
            videoWhisperParallelEnabled = settings.llamaVideoWhisperParallelEnabled.value,
            loraPath = settings.selectedLlmLoras.value.firstOrNull()?.path,
            loras = settings.selectedLlmLoras.value,
            host = if (settings.remoteAccess.value) "0.0.0.0" else "127.0.0.1",
            serverPort = settings.serverPort.value,
            threads = settings.threads.value,
            batchSize = settings.serverBatchSize.value,
            physicalBatchSize = settings.serverPhysicalBatchSize.value,
            threadsBatch = settings.serverThreadsBatch.value,
            contextSize = settings.contextSize.value,
            temperature = settings.temperature.value.takeIf { it >= 0f },
            kvCacheEnabled = settings.serverKvCacheEnabled.value,
            kvCacheTypeK = settings.serverKvCacheTypeK.value,
            kvCacheTypeV = settings.serverKvCacheTypeV.value,
            kvCacheReuse = settings.serverKvCacheReuse.value,
            kvOffloadMode = settings.llamaKvOffloadMode.value,
            loadMode = settings.llamaLoadMode.value.value,
            noMmap = settings.llamaLoadMode.value == LlamaLoadMode.NONE,
            parallel = settings.serverParallel.value,
            cacheRam = settings.serverCacheRam.value,
            contextCheckpoints = settings.serverContextCheckpoints.value,
            checkpointMinStep = settings.serverCheckpointMinStep.value,
            cachePrompt = settings.serverCachePrompt.value,
            cacheIdleSlots = settings.serverCacheIdleSlots.value,
            kvUnifiedMode = settings.serverKvUnifiedMode.value,
            swaFull = settings.serverSwaFull.value,
            sleepIdleSeconds = settings.serverSleepIdleSeconds.value.takeIf { it >= 0 },
            customFlags = settings.customFlags.value.takeIf { it.isNotBlank() },
            flashAttention = settings.flashAttentionEnabled.value,
            reasoningPreserve = settings.llamaReasoningPreserve.value,
            reasoningMode = settings.llamaReasoningMode.value,
            reasoningEffort = settings.llamaReasoningEffort.value,
            openClCpuTargetGpuDraft = settings.llamaOpenClCpuTargetGpuDraft.value,
            nativeBinarySelection = settings.llmNativeBinarySelection.value,
            nativeToolsEnabled = settings.llamaNativeToolsEnabled.value,
            commandTemplate = settings.customCommandTemplate.value.takeIf { it.isNotBlank() },
            speculativeEnabled = settings.speculativeEnabled.value,
            speculativeMode = settings.speculativeMode.value.flagValue,
            draftModelPath = settings.draftModelPath.value,
            draftMax = settings.draftMaxTokens.value,
            draftMin = settings.draftMinTokens.value,
            draftPMin = settings.draftPMin.value,
            draftThreads = settings.draftThreads.value,
            draftThreadsBatch = settings.draftThreadsBatch.value,
            mtpDraftMax = settings.mtpDraftMaxTokens.value,
            mtpDraftMin = settings.mtpDraftMinTokens.value,
            mtpDraftPMin = settings.mtpDraftPMin.value,
            mtpUseDraftModel = settings.mtpUseDraftModel.value,
            draftDeviceMode = settings.llamaDraftDeviceMode.value,
            ngramModNMatch = settings.ngramModNMatch.value,
            ngramModNMin = settings.ngramModNMin.value,
            ngramModNMax = settings.ngramModNMax.value,
            ngramSimpleSizeN = settings.ngramSimpleSizeN.value,
            ngramSimpleSizeM = settings.ngramSimpleSizeM.value,
            ngramSimpleMinHits = settings.ngramSimpleMinHits.value,
            ngramMapKSizeN = settings.ngramMapKSizeN.value,
            ngramMapKSizeM = settings.ngramMapKSizeM.value,
            ngramMapKMinHits = settings.ngramMapKMinHits.value,
            ngramMapK4VSizeN = settings.ngramMapK4VSizeN.value,
            ngramMapK4VSizeM = settings.ngramMapK4VSizeM.value,
            ngramMapK4VMinHits = settings.ngramMapK4VMinHits.value,
            moeCpuMode = settings.llamaMoe.options.value.moeCpuMode,
            moeCpuLayers = settings.llamaMoe.options.value.moeCpuLayers,
            moeCacheMib = settings.llamaMoe.options.value.moeCacheMib,
            moeCacheCpuShare = settings.llamaMoe.options.value.moeCacheCpuShare,
            lazyMode = settings.llamaMoe.options.value.lazyMode,
            engramTablePath = settings.llamaMoe.engramTableFor(settings.selectedModelPath.value),
            mmapAdvice = settings.llamaMoe.options.value.mmapAdvice,
            repackMode = settings.llamaMoe.options.value.repackMode,
            cacheDirectIo = settings.llamaMoe.options.value.cacheDirectIo,
            npuOpProfile = settings.llamaMoe.options.value.npuOpProfile,
            schedulerDebug = settings.llamaMoe.options.value.schedulerDebug,
            logLevel = settings.llamaExtra.options.value.logLevel,
            skipWarmup = settings.llamaExtra.options.value.skipWarmup,
            fitMode = settings.llamaExtra.options.value.fitMode,
            npuSessions = settings.llamaExtra.options.value.npuSessions,
            hexOpBatch = settings.llamaExtra.options.value.hexOpBatch,
            hexOpQueue = settings.llamaExtra.options.value.hexOpQueue,
            hexOpPoll = settings.llamaExtra.options.value.hexOpPoll,
            npuVerboseLog = settings.llamaMoe.options.value.npuVerboseLog
        )

        /**
         * Encode the durable profile form.  Runtime directories are request-scoped cache paths,
         * so neither their typed fields nor matching custom flags may enter saved commands,
         * owner snapshots, or restart metadata.
         */
        fun encode(profile: LlamaServerLaunchProfile): String = encodeCanonical(
            profile = profile,
            includeRuntimePaths = false
        )

        /** Encode the complete launch snapshot for the short-lived service IPC extra. */
        fun encodeForRuntime(profile: LlamaServerLaunchProfile): String = encodeCanonical(
            profile = profile,
            includeRuntimePaths = true
        )

        private fun encodeCanonical(
            profile: LlamaServerLaunchProfile,
            includeRuntimePaths: Boolean
        ): String {
            val profileForEncoding = if (includeRuntimePaths) {
                profile
            } else {
                profile.copy(mediaPath = null, videoFfmpegDir = null)
            }
            val migrated = migrateLegacyLlamaManagedSettings(
                args = ProcessController().splitCommandLine(profileForEncoding.customFlags.orEmpty()),
                configuredLoadMode = profileForEncoding.resolvedLoadMode(),
                selectedLoras = profileForEncoding.resolvedLoras()
            )
            val customFlags = filterManagedLlamaCustomFlags(
                args = migrated.filteredArgs,
                config = profileForEncoding.toLlamaConfig(),
                stripVideoRuntimePaths = !includeRuntimePaths
            )
            val canonical = profileForEncoding.copy(
                schemaVersion = SCHEMA_VERSION,
                videoFps = NativeLlamaVideoSupport.normalizeFps(profileForEncoding.videoFps),
                videoTimestampIntervalMs = NativeLlamaVideoSupport
                    .normalizeTimestampIntervalMs(profileForEncoding.videoTimestampIntervalMs),
                videoSegmentSeconds = LlamaVideoProfileLimits
                    .normalizeSegmentSeconds(profileForEncoding.videoSegmentSeconds),
                videoMaxFrames = LlamaVideoProfileLimits
                    .normalizeMaxFrames(profileForEncoding.videoMaxFrames),
                videoMaxFps = LlamaVideoProfileLimits
                    .normalizeMaxFps(profileForEncoding.videoMaxFps),
                loadMode = migrated.loadMode.value,
                noMmap = migrated.loadMode == LlamaLoadMode.NONE,
                loraPath = migrated.loras.firstOrNull()?.path,
                loras = migrated.loras,
                customFlags = ProcessController().buildCommandString(customFlags)
                    .takeIf { it.isNotBlank() }
            )
            return gson.toJson(canonical)
        }

        /**
         * Encode a restart-safe owner snapshot. Session-private MTMD paths point into a cache
         * directory owned by the current request and must never survive as durable profile data.
         */
        fun encodeForPersistence(profile: LlamaServerLaunchProfile): String = encode(profile)

        /**
         * Decode through a JSON-tree migration. Gson does not reliably apply Kotlin
         * constructor defaults when it bypasses a data class constructor, so the
         * default tree is merged before deserialisation. A missing `loras` member
         * means "migrate legacy loraPath" while an explicit `[]` means "no LoRA".
         */
        fun decode(value: String?): LlamaServerLaunchProfile? = value
            ?.takeIf { it.isNotBlank() }
            ?.let { encoded ->
                runCatching {
                    val root = JsonParser.parseString(encoded)
                        .takeIf { it.isJsonObject }
                        ?.asJsonObject
                        ?: return@runCatching null
                    gson.fromJson(migrateJson(root), LlamaServerLaunchProfile::class.java)
                }.getOrNull()
            }

        /** Exposed to focused unit tests without requiring an Android context. */
        internal fun migrateJson(root: JsonObject): JsonObject {
            val defaults = gson.toJsonTree(LlamaServerLaunchProfile()).asJsonObject
            root.entrySet().forEach { (key, element) -> defaults.add(key, element.deepCopy()) }

            // Schema 7: a null engine means "use Settings -> General". Before 7 there was no per-server
            // picker, so a stored value was only a snapshot of the global one; drop it.
            val storedSchema = root.get("schemaVersion")
                ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt ?: 0
            if (storedSchema < 7) defaults.add("nativeBinarySelection", JsonNull.INSTANCE)

            defaults.addProperty("schemaVersion", SCHEMA_VERSION)

            val rawLoadMode = root.get("loadMode")
                ?.takeUnless { it.isJsonNull }
                ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                ?.asString
            val loadMode = if (rawLoadMode == null) {
                val legacyNoMmap = root.get("noMmap")
                    ?.takeUnless { it.isJsonNull }
                    ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }
                    ?.asBoolean
                    ?: false
                if (legacyNoMmap) LlamaLoadMode.NONE.value else LlamaLoadMode.MMAP.value
            } else {
                LlamaLoadMode.fromValue(rawLoadMode).value
            }
            defaults.addProperty("loadMode", loadMode)
            // Keep the old field as a mirror for readers that still inspect it.
            defaults.addProperty("noMmap", loadMode == LlamaLoadMode.NONE.value)

            if (root.has("loras")) {
                val rawLoras = root.get("loras")
                when {
                    rawLoras == null || rawLoras.isJsonNull -> {
                        defaults.add("loras", JsonArray())
                        defaults.add("loraPath", JsonNull.INSTANCE)
                    }
                    !rawLoras.isJsonArray -> {
                        defaults.add("loras", JsonArray())
                        defaults.add("loraPath", JsonNull.INSTANCE)
                    }
                    else -> {
                        val normalizedLoras = JsonArray()
                        rawLoras.asJsonArray.forEach { rawLora ->
                            if (rawLora.isJsonObject) {
                                val candidate = rawLora.asJsonObject
                                val path = candidate.get("path")
                                    ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                                    ?.asString
                                    ?.trim()
                                    .orEmpty()
                                val strength = runCatching {
                                    candidate.get("strength")
                                        ?.takeUnless { it.isJsonNull }
                                        ?.asFloat
                                        ?: 1f
                                }.getOrNull()
                                if (path.isNotBlank() && strength?.isFinite() == true) {
                                    normalizedLoras.add(JsonObject().apply {
                                        addProperty("path", path)
                                        addProperty("strength", strength)
                                    })
                                }
                            }
                        }
                        defaults.add("loras", normalizedLoras)
                        // An explicit empty stack deliberately suppresses the
                        // historical single-path field.
                        if (normalizedLoras.size() == 0) defaults.add("loraPath", JsonNull.INSTANCE)
                    }
                }
            } else {
                val legacyPath = root.get("loraPath")
                    ?.takeUnless { it.isJsonNull }
                    ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                    ?.asString
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                val migratedLoras = JsonArray()
                legacyPath?.let {
                    migratedLoras.add(JsonObject().apply {
                        addProperty("path", it)
                        addProperty("strength", 1.0f)
                    })
                }
                defaults.add("loras", migratedLoras)
            }

            val baseLoras = defaults.getAsJsonArray("loras").mapNotNull { element ->
                element.takeIf { it.isJsonObject }?.asJsonObject?.let { item ->
                    val path = item.get("path")?.asString?.trim().orEmpty()
                    val strength = runCatching { item.get("strength")?.asFloat ?: 1f }.getOrNull()
                    if (path.isNotBlank() && strength?.isFinite() == true) {
                        LlamaLoraSpec(path, strength)
                    } else null
                }
            }
            val customFlags = defaults.get("customFlags")
                ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                ?.asString
                .orEmpty()
            val migrated = migrateLegacyLlamaManagedSettings(
                args = ProcessController().splitCommandLine(customFlags),
                configuredLoadMode = LlamaLoadMode.fromValue(defaults.get("loadMode")?.asString),
                selectedLoras = baseLoras
            )
            defaults.addProperty("loadMode", migrated.loadMode.value)
            defaults.addProperty("noMmap", migrated.loadMode == LlamaLoadMode.NONE)
            defaults.add("loras", gson.toJsonTree(migrated.loras))
            migrated.loras.firstOrNull()?.path?.let {
                defaults.addProperty("loraPath", it)
            } ?: defaults.add("loraPath", JsonNull.INSTANCE)
            val filteredCustomFlags = ProcessController().buildCommandString(migrated.filteredArgs)
            if (filteredCustomFlags.isBlank()) {
                defaults.add("customFlags", JsonNull.INSTANCE)
            } else {
                defaults.addProperty("customFlags", filteredCustomFlags)
            }
            // Video launch and processing policy fields are normalized at the
            // persistence boundary so every caller receives bounded values.
            val videoFps = runCatching {
                defaults.get("videoFps")?.asFloat ?: NativeLlamaVideoSupport.DEFAULT_VIDEO_FPS
            }.getOrDefault(NativeLlamaVideoSupport.DEFAULT_VIDEO_FPS)
            defaults.addProperty("videoFps", NativeLlamaVideoSupport.normalizeFps(videoFps))
            val videoTimestamp = runCatching {
                defaults.get("videoTimestampIntervalMs")?.asInt
                    ?: NativeLlamaVideoSupport.DEFAULT_TIMESTAMP_INTERVAL_MS
            }.getOrDefault(NativeLlamaVideoSupport.DEFAULT_TIMESTAMP_INTERVAL_MS)
            defaults.addProperty(
                "videoTimestampIntervalMs",
                NativeLlamaVideoSupport.normalizeTimestampIntervalMs(videoTimestamp)
            )
            val videoSegmentSeconds = runCatching {
                defaults.get("videoSegmentSeconds")?.asInt
                    ?: LlamaVideoProfileLimits.LEGACY_SEGMENT_SECONDS
            }.getOrDefault(LlamaVideoProfileLimits.LEGACY_SEGMENT_SECONDS)
            defaults.addProperty(
                "videoSegmentSeconds",
                LlamaVideoProfileLimits.normalizeSegmentSeconds(videoSegmentSeconds)
            )
            val videoMaxFrames = runCatching {
                defaults.get("videoMaxFrames")?.asInt
                    ?: LlamaVideoProfileLimits.DEFAULT_MAX_FRAMES
            }.getOrDefault(LlamaVideoProfileLimits.DEFAULT_MAX_FRAMES)
            defaults.addProperty(
                "videoMaxFrames",
                LlamaVideoProfileLimits.normalizeMaxFrames(videoMaxFrames)
            )
            val videoMaxFps = runCatching {
                defaults.get("videoMaxFps")?.asFloat
                    ?: LlamaVideoProfileLimits.DEFAULT_MAX_FPS
            }.getOrDefault(LlamaVideoProfileLimits.DEFAULT_MAX_FPS)
            defaults.addProperty(
                "videoMaxFps",
                LlamaVideoProfileLimits.normalizeMaxFps(videoMaxFps)
            )
            // A missing audio preference belongs to a pre-audio profile. Keep
            // those profiles safe and opt-in; newly captured settings explicitly
            // write true when the user has not disabled audio.
            val videoAudio = root.get("videoAudioEnabled")
                ?.takeUnless { it.isJsonNull }
                ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }
                ?.asBoolean
                ?: false
            defaults.addProperty("videoAudioEnabled", videoAudio)
            val videoWhisperParallel = root.get("videoWhisperParallelEnabled")
                ?.takeUnless { it.isJsonNull }
                ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }
                ?.asBoolean
                ?: false
            defaults.addProperty("videoWhisperParallelEnabled", videoWhisperParallel)
            return defaults
        }

        /** Restores every preference which changes the generated llama-server command. */
        fun restore(profile: LlamaServerLaunchProfile, settings: SettingsRepository) {
            settings.setSelectedModelPath(profile.modelPath)
            settings.setSelectedMmprojPath(profile.mmprojPath)
            settings.setEnableVision(profile.visionEnabled)
            settings.setLlamaVideoEnabled(profile.videoEnabled)
            settings.setLlamaVideoFps(profile.videoFps)
            settings.setLlamaVideoTimestampIntervalMs(profile.videoTimestampIntervalMs)
            settings.setLlamaVideoSegmentSeconds(profile.videoSegmentSeconds)
            settings.setLlamaVideoMaxFrames(profile.videoMaxFrames)
            settings.setLlamaVideoMaxFps(profile.videoMaxFps)
            settings.setLlamaVideoAudioEnabled(profile.videoAudioEnabled)
            settings.setLlamaVideoWhisperParallelEnabled(profile.videoWhisperParallelEnabled)
            settings.setSelectedLlmLoras(profile.resolvedLoras())
            settings.setRemoteAccess(profile.host == "0.0.0.0")
            settings.setServerPort(profile.serverPort)
            settings.setThreads(profile.threads)
            settings.setServerBatchSize(profile.batchSize)
            settings.setServerPhysicalBatchSize(profile.physicalBatchSize)
            settings.setServerThreadsBatch(profile.threadsBatch)
            settings.setContextSize(profile.contextSize)
            settings.setTemperature(profile.temperature ?: -1f)
            settings.setServerKvCacheEnabled(profile.kvCacheEnabled)
            settings.setServerKvCacheTypeK(profile.kvCacheTypeK)
            settings.setServerKvCacheTypeV(profile.kvCacheTypeV)
            settings.setServerKvCacheReuse(profile.kvCacheReuse)
            settings.setLlamaKvOffloadMode(profile.kvOffloadMode)
            settings.setLlamaLoadMode(profile.resolvedLoadMode())
            settings.setServerParallel(profile.parallel)
            settings.setServerCacheRam(profile.cacheRam)
            settings.setServerContextCheckpoints(profile.contextCheckpoints)
            settings.setServerCheckpointMinStep(profile.checkpointMinStep)
            settings.setServerCachePrompt(profile.cachePrompt)
            settings.setServerCacheIdleSlots(profile.cacheIdleSlots)
            settings.setServerKvUnifiedMode(profile.kvUnifiedMode)
            settings.setServerSwaFull(profile.swaFull)
            settings.setServerSleepIdleSeconds(profile.sleepIdleSeconds)
            settings.setCustomFlags(profile.customFlags.orEmpty())
            settings.setFlashAttentionEnabled(profile.flashAttention)
            settings.setLlamaReasoningPreserve(profile.reasoningPreserve)
            settings.setLlamaReasoningMode(profile.reasoningMode)
            settings.setLlamaReasoningEffort(profile.reasoningEffort)
            settings.setLlamaOpenClCpuTargetGpuDraft(profile.openClCpuTargetGpuDraft)
            profile.nativeBinarySelection
                ?.takeIf { it.isNotBlank() }
                ?.let(settings::setLlmNativeBinarySelection)
            settings.setLlamaNativeToolsEnabled(profile.nativeToolsEnabled)
            settings.setCustomCommandTemplate(profile.commandTemplate.orEmpty())
            settings.setSpeculativeEnabled(profile.speculativeEnabled)
            settings.setSpeculativeMode(LlamaSpeculativeMode.fromFlagValue(profile.speculativeMode))
            settings.setDraftModelPath(profile.draftModelPath)
            settings.setDraftMaxTokens(profile.draftMax)
            settings.setDraftMinTokens(profile.draftMin)
            settings.setDraftPMin(profile.draftPMin)
            settings.setDraftThreads(profile.draftThreads)
            settings.setDraftThreadsBatch(profile.draftThreadsBatch)
            settings.setMtpDraftMaxTokens(profile.mtpDraftMax)
            settings.setMtpDraftMinTokens(profile.mtpDraftMin)
            settings.setMtpDraftPMin(profile.mtpDraftPMin)
            settings.setMtpUseDraftModel(profile.mtpUseDraftModel)
            settings.setLlamaDraftDeviceMode(profile.draftDeviceMode)
            settings.setNgramModNMatch(profile.ngramModNMatch)
            settings.setNgramModNMin(profile.ngramModNMin)
            settings.setNgramModNMax(profile.ngramModNMax)
            settings.setNgramSimpleSizeN(profile.ngramSimpleSizeN)
            settings.setNgramSimpleSizeM(profile.ngramSimpleSizeM)
            settings.setNgramSimpleMinHits(profile.ngramSimpleMinHits)
            settings.setNgramMapKSizeN(profile.ngramMapKSizeN)
            settings.setNgramMapKSizeM(profile.ngramMapKSizeM)
            settings.setNgramMapKMinHits(profile.ngramMapKMinHits)
            settings.setNgramMapK4VSizeN(profile.ngramMapK4VSizeN)
            settings.setNgramMapK4VSizeM(profile.ngramMapK4VSizeM)
            settings.setNgramMapK4VMinHits(profile.ngramMapK4VMinHits)
            settings.llamaMoe.set(profile.moeOptions())
            settings.llamaExtra.set(profile.extraOptions())
            settings.llamaMoe.setEngramTable(profile.modelPath, profile.engramTablePath)
        }
    }
}

/**
 * Patched chat template (path) that lets "Keep reasoning" work for models whose own template drops
 * earlier reasoning, or null when preserving is off or no patch is needed. The launch command only
 * adds it when the user's custom flags do not already set a template. Reads the GGUF, so call it off
 * the main thread; a failure never blocks the launch.
 */
internal fun resolvePreservedChatTemplate(
    context: android.content.Context,
    modelPath: String,
    reasoningPreserve: Boolean
): String? {
    if (!reasoningPreserve || modelPath.isBlank()) return null
    return runCatching { ChatTemplatePatch.preparedTemplateFile(context, modelPath)?.absolutePath }.getOrNull()
}
