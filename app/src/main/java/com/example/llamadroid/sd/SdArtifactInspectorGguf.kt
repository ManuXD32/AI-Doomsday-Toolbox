package com.example.llamadroid.sd

import java.util.Locale

/**
 * Structural evidence for llama.cpp GGUF artifacts (language models, vision
 * projectors, MTP/draft heads, engram tables and non-first split shards).
 * It is derived only from the header (metadata keys and tensor names); file
 * names are never consulted. The result is published through
 * [SdArtifactInspection.metadata] under [KIND_KEY] so no persisted enum needs
 * to change.
 */
object SdGgufLlmEvidence {
    const val KIND_KEY = "adt.gguf_kind"
    const val KIND_MMPROJ = "mmproj"
    const val KIND_MTP_HEAD = "mtp_head"
    const val KIND_ENGRAM_TABLE = "engram_table"
    const val KIND_LLM = "llm"
    const val KIND_SPLIT_SHARD = "split_shard"

    const val ENGRAM_TENSOR = "per_layer_token_embd.weight"

    private val NON_LLM_ARCHITECTURES = setOf(
        "clip", "t5", "t5encoder", "sd", "sd3", "flux", "chroma", "wan", "ltx", "hunyuan",
        "stable-diffusion", "whisper", "gguf"
    )

    fun shouldCapture(key: String): Boolean {
        val normalized = key.lowercase(Locale.US)
        return normalized == "general.type" || normalized == "split.tensors.count" ||
            normalized.startsWith("clip.has_") || normalized == "clip.projector_type" ||
            normalized.endsWith(".nextn_predict_layers")
    }

    /** Streams tensor names; keeps only counters so memory stays constant. */
    class TensorProbe {
        private var firstName: String? = null
        var count = 0L
            private set
        var hasBlockZero = false
            private set
        var hasTokenEmbedding = false
            private set
        var hasNextn = false
            private set
        var hasVisionTensor = false
            private set

        fun observe(name: String) {
            if (count == 0L) firstName = name
            count++
            if (name.startsWith("blk.0.")) hasBlockZero = true
            if (name == "token_embd.weight") hasTokenEmbedding = true
            if (name.startsWith("blk.") && name.contains(".nextn.")) hasNextn = true
            if (name.startsWith("v.blk.") || name.startsWith("mm.") || name.startsWith("v.patch_embd")) {
                hasVisionTensor = true
            }
        }

        /** Same test llama.cpp uses for a PLE-only file: one tensor, the engram table. */
        val isEngramTableOnly: Boolean get() = count == 1L && firstName == ENGRAM_TENSOR
    }

    fun splitNo(metadata: Map<String, String>): Int = metadata["split.no"]?.toIntOrNull() ?: 0

    /** Returns one of the KIND_* values, or null when the file is not a recognizable llama.cpp artifact. */
    fun classify(metadata: Map<String, String>, probe: TensorProbe): String? {
        val architecture = metadata["general.architecture"]?.trim()?.lowercase(Locale.US).orEmpty()
        val type = metadata["general.type"]?.trim()?.lowercase(Locale.US).orEmpty()
        val clipMetadata = architecture == "clip" || type == "mmproj" ||
            metadata.keys.any { it.startsWith("clip.has_") }
        return when {
            probe.count <= 0L -> null
            // A non-first shard (e.g. Qwen4's table-only -00002 file) stays a set member.
            splitNo(metadata) > 0 -> KIND_SPLIT_SHARD
            clipMetadata || probe.hasVisionTensor && !probe.hasBlockZero -> KIND_MMPROJ
            probe.isEngramTableOnly -> KIND_ENGRAM_TABLE
            probe.hasNextn && !probe.hasBlockZero -> KIND_MTP_HEAD
            architecture.isNotBlank() && architecture !in NON_LLM_ARCHITECTURES &&
                probe.hasTokenEmbedding && probe.hasBlockZero -> KIND_LLM
            else -> null
        }
    }

    fun kindOf(inspection: SdArtifactInspection?): String? = inspection?.metadata?.get(KIND_KEY)

    /**
     * True for the first shard of a two-file set whose second shard only holds
     * the engram table: shard 1 carries every tensor but one. llama.cpp runs
     * such a model only when `--ple <table>` supplies the missing table.
     */
    fun isTableOnlyMissingShardMain(inspection: SdArtifactInspection?): Boolean {
        if (inspection == null || inspection.format != SdArtifactFormat.GGUF) return false
        val metadata = inspection.metadata
        if (metadata["split.count"]?.toIntOrNull() != 2 || splitNo(metadata) != 0) return false
        val total = metadata["split.tensors.count"]?.toLongOrNull() ?: return false
        val present = inspection.tensorCount ?: return false
        return present > 0L && present == total - 1L
    }
}
