package com.example.llamadroid.service

data class LlamaConfig(
    val modelPath: String,
    val isEmbedding: Boolean = false,
    val contextSize: Int = 8192,
    val threads: Int = 4,
    val batchSize: Int = 512,
    val physicalBatchSize: Int? = null,
    /** Optional CPU threads used for batch and prompt processing (`--threads-batch`). */
    val threadsBatch: Int? = null,
    val port: Int = 8080,
    /** Launch temperature; null is Auto and emits no `--temp` flag. */
    val temperature: Float? = null,
    val host: String = "0.0.0.0",
    val mmprojPath: String? = null, // Vision model projector path
    /** Enable llama.cpp's MTMD video input path for this server session. */
    val videoEnabled: Boolean = false,
    /** Target video sampling rate. Native video input is deliberately capped at two fps. */
    val videoFps: Float = NativeLlamaVideoSupport.DEFAULT_VIDEO_FPS,
    /** Milliseconds between timestamp markers emitted for video input. */
    val videoTimestampIntervalMs: Int = NativeLlamaVideoSupport.DEFAULT_TIMESTAMP_INTERVAL_MS,
    /** Private, session-scoped media directory passed to llama-server via --media-path. */
    val mediaPath: String? = null,
    /** Private directory containing ffmpeg and ffprobe symlinks for MTMD video decoding. */
    val videoFfmpegDir: String? = null,
    /** null keeps llama.cpp's default; false emits --no-mmproj-offload. */
    val mmprojOffload: Boolean? = null,
    /**
     * The canonical llama.cpp model loading mode.  This replaces the historical
     * [noMmap] boolean while retaining that property below for wire compatibility
     * with callers that still construct an older config.
     */
    val loadMode: String = LlamaLoadMode.MMAP.value,
    val loraPath: String? = null,
    /** Ordered, uncapped LoRA stack.  Duplicates are intentional and preserved. */
    val loras: List<LlamaLoraSpec> = emptyList(),
    // KV Cache quantization settings
    val kvCacheEnabled: Boolean = false,
    val kvCacheTypeK: String = "f16",  // f16, q8_0, q4_0
    val kvCacheTypeV: String = "f16",
    val kvCacheReuse: Int = 0,  // 0 = disabled, >0 = number of tokens to reuse
    val kvOffloadMode: String = LlamaKvOffloadMode.AUTO.value,
    // Distributed inference - RPC workers
    val rpcWorkers: List<String> = emptyList(), // List of worker addresses "ip:port"
    /** Ordered llama.cpp device names used by the target model, for example RPC0,RPC1. */
    val targetDevices: List<String> = emptyList(),
    val splitMode: String? = null,
    val mainGpu: Int? = null,
    // Number of layers to offload to RPC (calculated based on worker RAM vs master RAM)
    val nGpuLayers: Int = 0,
    /** Optional llama.cpp spelling for distributed fitting, normally `auto` or `all`. */
    val nGpuLayersArgument: String? = null,
    // Tensor split: proportion for EACH WORKER (not master): "worker1_prop,worker2_prop,..."
    // e.g., "0.60,0.40" for worker1 gets 60% of nGpuLayers, worker2 gets 40%
    val tensorSplit: String? = null,
    /** Distributed-only memory fitting controls. */
    val fitEnabled: Boolean = false,
    val fitTargetMiB: String? = null,
    // Disable memory mapping - loads entire model into RAM
    val noMmap: Boolean = false,
    // Speculative decoding (draft model) - runs draft locally on master
    val speculativeMode: LlamaSpeculativeMode? = null,
    val draftModelPath: String? = null,   // Path to draft GGUF model
    val draftMax: Int = 3,                // Max tokens to draft per step
    val draftMin: Int = 0,                // Min tokens to draft
    val draftPMin: Float = 0.0f,          // Min probability threshold for acceptance
    val draftThreads: Int = 4,            // CPU threads for draft model generation
    val draftThreadsBatch: Int = 4,       // CPU threads for draft model prompt/batch processing
    val draftDeviceMode: String = LlamaDraftDeviceMode.AUTO.value,
    /** Explicit llama.cpp device id, including RPC devices such as RPC0 when supported. */
    val draftDeviceId: String? = null,
    /** Exact, `auto`, or `all`; kept separate from the target-model -ngl value. */
    val draftGpuLayers: String? = null,
    /**
     * OpenCL-only placement override for the general local LLM profile. When enabled,
     * ProcessController places the target model on CPU and the speculative drafter on
     * GPU, while leaving the existing KV cache controls user-configurable.
     */
    val openClCpuTargetGpuDraft: Boolean = false,
    val mtpDraftMax: Int = 3,
    val mtpDraftMin: Int = 0,
    val mtpDraftPMin: Float = 0.0f,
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
    val nativeToolsEnabled: Boolean = false,
    // Advanced overrides
    val parallel: Int? = null,
    val cacheRam: Int? = null,
    val contextCheckpoints: Int? = null,
    val checkpointMinStep: Int? = null,
    val cachePrompt: Boolean = true,
    val cacheIdleSlots: Boolean = true,
    val kvUnifiedMode: String = LlamaKvUnifiedMode.AUTO.value,
    val swaFull: Boolean = false,
    val sleepIdleSeconds: Int? = 1800,
    /** Distributed profiles disable implicit cache-policy flags that are not exposed in their UI. */
    val emitDefaultCachePolicyArgs: Boolean = true,
    val customFlags: String? = null,
    val flashAttention: Boolean = false,
    /** `--reasoning-preserve` / `--no-reasoning-preserve` for chat servers; null emits neither. */
    val reasoningPreserve: Boolean? = null,
    /** `--reasoning on|off`; null or "auto" emits nothing (llama.cpp default). */
    val reasoningMode: String? = null,
    /** `--reasoning-effort <level>`; null or "default" emits nothing. */
    val reasoningEffort: String? = null,
    /** Patched chat template (`--chat-template-file`) that honours preserved reasoning; null emits none. */
    val chatTemplateFile: String? = null,
    /** Hexagon (NPU) engines only: `--no-host` keeps weights out of the host-mapped IOVA space. */
    val hexagonNoHost: Boolean = false,
    /** MoE expert placement, lazy tables and lookup caches (R38b); defaults emit no flags. */
    val moe: LlamaMoeOptions = LlamaMoeOptions(),
    /** R42 log level / warmup / fit / NPU sessions; defaults emit nothing. */
    val extra: LlamaExtraOptions = LlamaExtraOptions()
)

/**
 * Stable llama.cpp model loading modes.  The values are the command-line strings
 * accepted by `--load-mode`; keep them stable because they are persisted in saved
 * launch profiles and preferences.
 */
enum class LlamaLoadMode(val value: String) {
    AUTO("auto"),
    NONE("none"),
    MMAP("mmap"),
    MLOCK("mlock"),
    MMAP_MLOCK("mmap+mlock"),
    DIO("dio");

    companion object {
        fun fromValueOrNull(value: String?): LlamaLoadMode? =
            entries.firstOrNull { it.value == value?.trim()?.lowercase() }

        fun fromValue(value: String?): LlamaLoadMode =
            fromValueOrNull(value) ?: MMAP
    }
}

/** One ordered llama.cpp LoRA adapter and its independent scaling factor. */
data class LlamaLoraSpec(
    val path: String,
    val strength: Float = 1.0f
)

/**
 * Return the canonical ordered LoRA stack while keeping the old single-path
 * field usable for profiles written before multi-LoRA support.
 */
fun LlamaConfig.effectiveLoraSpecs(): List<LlamaLoraSpec> =
    loras.takeIf { it.isNotEmpty() }
        ?: loraPath?.trim()?.takeIf { it.isNotBlank() }?.let { listOf(LlamaLoraSpec(it)) }
        ?: emptyList()

/** Resolve the deprecated noMmap constructor field for older callers. */
fun LlamaConfig.effectiveLoadMode(): LlamaLoadMode =
    if (noMmap) LlamaLoadMode.NONE else LlamaLoadMode.fromValue(loadMode)

enum class LlamaKvUnifiedMode(val value: String) {
    AUTO("auto"),
    ENABLED("enabled"),
    DISABLED("disabled");

    companion object {
        fun fromValue(value: String?): LlamaKvUnifiedMode =
            entries.firstOrNull { it.value == value?.trim()?.lowercase() } ?: AUTO
    }
}

enum class LlamaKvOffloadMode(val value: String) {
    AUTO("auto"),
    ACCELERATOR("accelerator"),
    CPU("cpu");

    companion object {
        fun fromValue(value: String?): LlamaKvOffloadMode =
            entries.firstOrNull { it.value == value?.trim()?.lowercase() } ?: AUTO
    }
}

enum class LlamaDraftDeviceMode(val value: String) {
    AUTO("auto"),
    ACCELERATOR("accelerator"),
    CPU("cpu");

    companion object {
        fun fromValue(value: String?): LlamaDraftDeviceMode =
            entries.firstOrNull { it.value == value?.trim()?.lowercase() } ?: AUTO
    }
}

sealed class ServerState {
    object Stopped : ServerState()
    object Starting : ServerState()
    data class Loading(val progress: Float, val status: String) : ServerState() // Model loading progress
    data class Running(val port: Int) : ServerState()
    data class Error(val message: String) : ServerState()
}
