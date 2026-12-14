package com.example.llamadroid.service.ram

import com.example.llamadroid.data.model.GgufSplitFiles
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

/**
 * Reads what the `--moe-cache-mib` floor depends on: `<arch>.expert_used_count` and the bytes of
 * one expert in each stacked expert tensor (`ffn_{gate,up,down}_exps`, `ffn_gate_up_exps`), summed
 * per layer (one cache slot holds one expert of every tensor of a layer). Header only.
 */
object GgufMoeSlotReader {
    data class Facts(val expertUsed: Int, val bytesPerExpertSlot: Long)

    /** Largest per-layer slot over every shard of [file]'s set; null when anything is unreadable or unknown. */
    fun read(file: File): Facts? {
        var used = 0
        val perLayer = HashMap<String, Long>()
        for (shard in GgufSplitFiles.siblings(file.path)) {
            if (!shard.isFile || !shard.canRead()) return null
            val ok = runCatching {
                FileInputStream(shard).use { readInto(BufferedInputStream(it, 64 * 1024), perLayer) }
            }.getOrNull() ?: return null
            if (ok > 0) used = ok
        }
        val slot = perLayer.values.maxOrNull() ?: return null
        return if (used > 0 && slot > 0) Facts(used, slot) else null
    }

    /** Adds per-layer slot bytes to [perLayer]; returns expert_used_count (0 when absent) or null if a type is unknown. */
    internal fun readInto(input: InputStream, perLayer: MutableMap<String, Long>): Int? {
        val s = DataInputStream(input)
        val magic = ByteArray(4).also { s.readFully(it) }
        if (String(magic, Charsets.US_ASCII) != "GGUF") return null
        s.skipFully(4)
        val tensors = s.readLongLe()
        val kvs = s.readLongLe()
        if (kvs !in 0..200_000L || tensors !in 0..1_000_000L) return null
        var used = 0
        return try {
            for (i in 0 until kvs) {
                val key = s.readStringLe()
                val type = s.readIntLe()
                if (key.endsWith(".expert_used_count") && type == 4) used = s.readIntLe() else s.skipValue(type)
                if (key == "tokenizer.ggml.tokens") return null // tensor info follows the arrays; unsupported layout
            }
            for (i in 0 until tensors) {
                val name = s.readStringLe()
                val n = s.readIntLe()
                if (n !in 0..8) return null
                val dims = List(n) { s.readLongLe() }
                val type = s.readIntLe()
                s.skipFully(8)
                val m = EXPERT_TENSOR.matchEntire(name) ?: continue
                if (n != 3 || dims[2] <= 0) return null
                val (block, bytes) = TYPE_SIZES[type] ?: return null
                if (dims[0] % block != 0L) return null
                perLayer.merge(m.groupValues[1], dims[0] / block * bytes * dims[1], Long::plus)
            }
            used
        } catch (_: EOFException) {
            null
        }
    }

    private val EXPERT_TENSOR = Regex("""blk\.(\d+)\.ffn_(?:gate_up|gate|up|down)_exps\.weight""")

    /** ggml type id -> (elements per block, bytes per block). Unknown types make the floor "not computable". */
    private val TYPE_SIZES: Map<Int, Pair<Long, Long>> = mapOf(
        0 to (1L to 4L), 1 to (1L to 2L), 2 to (32L to 18L), 3 to (32L to 20L), 6 to (32L to 22L),
        7 to (32L to 24L), 8 to (32L to 34L), 10 to (256L to 84L), 11 to (256L to 110L),
        12 to (256L to 144L), 13 to (256L to 176L), 14 to (256L to 210L), 15 to (256L to 292L),
        16 to (256L to 66L), 17 to (256L to 74L), 18 to (256L to 98L), 19 to (256L to 50L),
        20 to (32L to 18L), 21 to (256L to 110L), 22 to (256L to 82L), 23 to (256L to 136L),
        29 to (256L to 56L), 30 to (1L to 2L), 34 to (256L to 54L), 35 to (256L to 66L), 39 to (32L to 17L)
    )

    private fun DataInputStream.skipFully(count: Long) {
        var remaining = count
        while (remaining > 0) {
            val skipped = skip(remaining)
            if (skipped <= 0) {
                if (read() < 0) throw EOFException()
                remaining--
            } else remaining -= skipped
        }
    }

    private fun DataInputStream.readIntLe(): Int = Integer.reverseBytes(readInt())
    private fun DataInputStream.readLongLe(): Long = java.lang.Long.reverseBytes(readLong())

    private fun DataInputStream.readStringLe(): String {
        val length = readLongLe()
        if (length < 0 || length > 1_048_576L) throw EOFException()
        return String(ByteArray(length.toInt()).also { readFully(it) }, Charsets.UTF_8)
    }

    private fun fixedSize(type: Int): Long = when (type) {
        0, 1, 7 -> 1
        2, 3 -> 2
        4, 5, 6 -> 4
        10, 11, 12 -> 8
        else -> throw EOFException()
    }

    private fun DataInputStream.skipValue(type: Int) {
        when (type) {
            8 -> skipFully(readLongLe())
            9 -> {
                val element = readIntLe()
                val count = readLongLe()
                if (count < 0) throw EOFException()
                when (element) {
                    8 -> for (i in 0 until count) skipFully(readLongLe())
                    9 -> throw EOFException()
                    else -> skipFully(fixedSize(element) * count)
                }
            }
            else -> skipFully(fixedSize(type))
        }
    }
}
