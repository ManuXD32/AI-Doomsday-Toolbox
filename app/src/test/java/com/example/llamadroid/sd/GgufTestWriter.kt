package com.example.llamadroid.sd

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Writes GGUF v3 headers (no tensor payload) shaped like real llama.cpp artifacts. */
object GgufTestWriter {
    sealed interface Kv { val key: String }
    data class Str(override val key: String, val value: String) : Kv
    data class U32(override val key: String, val value: Long) : Kv
    data class Bool(override val key: String, val value: Boolean) : Kv

    fun write(file: File, metadata: List<Kv>, tensorNames: List<String>) {
        val bytes = ByteArrayOutputStream()
        fun u32(value: Long) = bytes.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value.toInt()).array())
        fun i64(value: Long) = bytes.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(value).array())
        fun string(value: String) {
            val raw = value.toByteArray()
            i64(raw.size.toLong())
            bytes.write(raw)
        }
        bytes.write("GGUF".toByteArray())
        u32(3)
        i64(tensorNames.size.toLong())
        i64(metadata.size.toLong())
        metadata.forEach { kv ->
            string(kv.key)
            when (kv) {
                is Str -> { u32(8); string(kv.value) }
                is U32 -> { u32(4); u32(kv.value) }
                is Bool -> { u32(7); bytes.write(if (kv.value) 1 else 0) }
            }
        }
        tensorNames.forEach { name ->
            string(name)
            u32(0) // dimensions
            u32(0) // F32
            i64(0) // payload offset
        }
        file.writeBytes(bytes.toByteArray())
    }

    fun mmproj(file: File) = write(
        file,
        listOf(
            Str("general.architecture", "clip"), Str("general.type", "mmproj"),
            Bool("clip.has_vision_encoder", true), Str("clip.projector_type", "qwen3vl_merger")
        ),
        listOf("v.blk.0.attn_q.weight", "v.patch_embd.weight", "v.post_ln.weight", "mm.0.weight", "mm.2.weight")
    )

    fun mtpHead(file: File) = write(
        file,
        listOf(
            Str("general.architecture", "qwen4exp"), Str("general.type", "model"),
            U32("qwen4exp.nextn_predict_layers", 1)
        ),
        listOf("output.weight", "token_embd.weight", "blk.40.attn_q.weight", "blk.40.nextn.eh_proj.weight")
    )

    fun fullLlm(file: File, architecture: String = "llama") = write(
        file,
        listOf(Str("general.architecture", architecture), Str("general.type", "model")),
        listOf("token_embd.weight", "blk.0.attn_q.weight", "blk.0.ffn_down.weight", "output.weight")
    )

    /** Shard 1 of 2 holding every tensor except the engram table (911 of 912). */
    fun qwen4ExpShardOne(file: File) = write(
        file,
        listOf(
            Str("general.architecture", "qwen4exp"), Str("general.type", "model"),
            U32("split.no", 0), U32("split.count", 2), U32("split.tensors.count", 912)
        ),
        listOf("token_embd.weight") + (0 until 909).map { "blk.${it / 20}.w$it.weight" } + "output.weight"
    )

    /** Shard 2 of 2: the engram table only; split shards carry just the split.* keys. */
    fun tableShard(file: File) = write(
        file,
        listOf(U32("split.no", 1), U32("split.count", 2), U32("split.tensors.count", 912)),
        listOf(SdGgufLlmEvidence.ENGRAM_TENSOR)
    )

    fun engramTable(file: File) = write(
        file,
        // Real unsloth engram/*.gguf_file header: no architecture, split 0 of 1.
        listOf(U32("split.no", 0), U32("split.count", 1), U32("split.tensors.count", 882)),
        listOf(SdGgufLlmEvidence.ENGRAM_TENSOR)
    )
}
