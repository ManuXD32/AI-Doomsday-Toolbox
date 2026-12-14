package com.example.llamadroid.service.ram

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

/**
 * Reads the few GGUF metadata keys that decide the KV-cache size. Unlike `GGUFParser` it does not
 * stop after 100 keys and understands per-layer arrays (`head_count_kv`). Returns null for any
 * unreadable or non-GGUF input so callers fall back to the size heuristic.
 */
object GgufModelShapeReader {
    private const val MAX_KV_ENTRIES = 200_000L

    fun read(file: File): LlamaModelShape? {
        if (!file.isFile || !file.canRead()) return null
        return runCatching {
            FileInputStream(file).use { read(BufferedInputStream(it, 64 * 1024)) }
        }.getOrNull()
    }

    fun read(input: InputStream): LlamaModelShape? {
        val stream = DataInputStream(input)
        val magic = ByteArray(4).also { stream.readFully(it) }
        if (String(magic, Charsets.US_ASCII) != "GGUF") return null
        stream.skipFully(4) // version
        stream.skipFully(8) // tensor count
        val kvCount = stream.readLongLe()
        if (kvCount !in 0..MAX_KV_ENTRIES) return null

        var layers = 0
        var embedding = 0
        var heads = 0.0
        var kvHeads = 0.0
        var keyLength = 0
        var valueLength = 0
        var window = 0
        var pattern = 0
        var experts = 0
        var sharedKv = 0
        var arch = ""
        try {
            for (i in 0 until kvCount) {
                val key = stream.readStringLe()
                val type = stream.readIntLe()
                when {
                    key == "general.architecture" && type == TYPE_STRING -> arch = stream.readStringLe()
                    key.endsWith(".expert_count") -> experts = stream.readNumber(type).toInt()
                    key.endsWith(".block_count") -> layers = stream.readNumber(type).toInt()
                    key.endsWith(".embedding_length") -> embedding = stream.readNumber(type).toInt()
                    key.endsWith(".attention.head_count_kv") -> kvHeads = stream.readNumber(type)
                    key.endsWith(".attention.head_count") -> heads = stream.readNumber(type)
                    key.endsWith(".attention.key_length") -> keyLength = stream.readNumber(type).toInt()
                    key.endsWith(".attention.value_length") -> valueLength = stream.readNumber(type).toInt()
                    key.endsWith(".attention.shared_kv_layers") -> sharedKv = stream.readNumber(type).toInt()
                    key.endsWith(".attention.sliding_window") -> window = stream.readNumber(type).toInt()
                    key.endsWith(".attention.sliding_window_pattern") -> pattern = stream.readNumber(type).toInt()
                    else -> stream.skipValue(type)
                }
                // Tokenizer data is huge and always follows the architecture keys.
                if (key == "tokenizer.ggml.tokens" && layers > 0) break
            }
        } catch (_: EOFException) {
            // Use what was read; a truncated tail only matters if the needed keys are missing.
        }
        if (layers <= 0 || heads <= 0.0) return null
        if (kvHeads <= 0.0) kvHeads = heads
        val headDim = if (embedding > 0) (embedding / heads).toInt() else 0
        val k = if (keyLength > 0) keyLength else headDim
        val v = if (valueLength > 0) valueLength else k
        if (k <= 0) return null
        return LlamaModelShape(
            layers = layers,
            kvHeads = kvHeads,
            headDimK = k,
            headDimV = v,
            slidingWindow = window.coerceAtLeast(0),
            swaLayerFraction = if (window > 0) swaFraction(arch, pattern) else 0.0,
            expertCount = experts.coerceAtLeast(0),
            sharedKvLayers = sharedKv.coerceAtLeast(0)
        )
    }

    /** Dims of `per_layer_token_embd.weight` and the number of tensors in the file it was read from. */
    data class TableInfo(val dims: List<Long>, val fileTensorCount: Long)

    /** Table tensor info from one GGUF file (header only); null when absent or unreadable. */
    fun readTableInfo(file: File): TableInfo? {
        if (!file.isFile || !file.canRead()) return null
        return runCatching {
            FileInputStream(file).use { readTableInfo(BufferedInputStream(it, 64 * 1024)) }
        }.getOrNull()
    }

    fun readTableInfo(input: InputStream): TableInfo? {
        val stream = DataInputStream(input)
        return try {
            val magic = ByteArray(4).also { stream.readFully(it) }
            if (String(magic, Charsets.US_ASCII) != "GGUF") return null
            stream.skipFully(4)
            val tensorCount = stream.readLongLe()
            val kvCount = stream.readLongLe()
            if (kvCount !in 0..MAX_KV_ENTRIES || tensorCount !in 1..1_000_000L) return null
            for (i in 0 until kvCount) {
                stream.readStringLe()
                stream.skipValue(stream.readIntLe())
            }
            var found: TableInfo? = null
            for (i in 0 until tensorCount) {
                val name = stream.readStringLe()
                val n = stream.readIntLe()
                if (n !in 0..8) return null
                val dims = List(n) { stream.readLongLe() }
                stream.skipFully(4 + 8)
                if (name == LAZY_TABLE_TENSOR) found = TableInfo(dims, tensorCount)
            }
            found
        } catch (_: EOFException) {
            null
        }
    }

    /** Table info of the first shard of [file]'s set that holds the table; null when none does. */
    fun readModelTableInfo(file: File): TableInfo? =
        com.example.llamadroid.data.model.GgufSplitFiles.siblings(file.path)
            .firstNotNullOfOrNull { readTableInfo(it) }

    /**
     * Expected `per_layer_token_embd.weight` dims derived from a core shard's metadata when the table
     * shard itself is missing: `[<arch>.embedding_length_per_layer_input, rows]` where `rows` is the MINIMUM row
     * count llama.cpp accepts, `max(head_offsets[h] + head_vocab_sizes[h])` (fallback `sum(head_vocab_sizes)` when
     * `<arch>.ple.head_offsets` is absent or has another length). The real table may be padded above it.
     * Reads the first shard of [file]'s set; null when either key is absent or unreadable.
     */
    fun readExpectedTableDims(file: File): List<Long>? {
        val core = com.example.llamadroid.data.model.GgufSplitFiles.siblings(file.path).first()
        if (!core.isFile || !core.canRead()) return null
        return runCatching {
            FileInputStream(core).use { readExpectedTableDims(BufferedInputStream(it, 64 * 1024)) }
        }.getOrNull()
    }

    /** llama.cpp `ple_rows`: max(offset+size) when offsets match the sizes, else the sum of sizes; -1 when unknown. */
    internal fun expectedTableRows(sizes: LongArray?, offsets: LongArray?): Long {
        if (sizes == null || sizes.isEmpty()) return -1L
        if (offsets == null || offsets.size != sizes.size) return sizes.sum()
        return sizes.indices.maxOf { offsets[it] + sizes[it] }
    }

    fun readExpectedTableDims(input: InputStream): List<Long>? {
        val stream = DataInputStream(input)
        return try {
            val magic = ByteArray(4).also { stream.readFully(it) }
            if (String(magic, Charsets.US_ASCII) != "GGUF") return null
            stream.skipFully(4)
            stream.skipFully(8)
            val kvCount = stream.readLongLe()
            if (kvCount !in 0..MAX_KV_ENTRIES) return null
            var arch = ""
            var perLayer = -1L
            var vocabSum = -1L
            var sizes: LongArray? = null
            var offsets: LongArray? = null
            for (i in 0 until kvCount) {
                val key = stream.readStringLe()
                val type = stream.readIntLe()
                when {
                    key == "general.architecture" && type == TYPE_STRING -> arch = stream.readStringLe()
                    key.endsWith(".embedding_length_per_layer_input") && (arch.isEmpty() || key.startsWith("$arch.")) &&
                        type != TYPE_STRING && type != TYPE_ARRAY && type != 6 && type != 12 ->
                        perLayer = stream.readScalar(type).toLong()
                    key.endsWith(".ple.head_vocab_sizes") && (arch.isEmpty() || key.startsWith("$arch.")) &&
                        type == TYPE_ARRAY -> {
                        val elementType = stream.readIntLe()
                        val count = stream.readLongLe()
                        if (count !in 1..4096L || elementType !in intArrayOf(4, 5, 10, 11)) return null
                        val values = LongArray(count.toInt()) { stream.readScalar(elementType).toLong() }
                        sizes = values
                        vocabSum = values.sum()
                    }
                    key.endsWith(".ple.head_offsets") && (arch.isEmpty() || key.startsWith("$arch.")) &&
                        type == TYPE_ARRAY -> {
                        val elementType = stream.readIntLe()
                        val count = stream.readLongLe()
                        if (count !in 1..4096L || elementType !in intArrayOf(4, 5, 10, 11)) return null
                        offsets = LongArray(count.toInt()) { stream.readScalar(elementType).toLong() }
                    }
                    else -> stream.skipValue(type)
                }
                if (perLayer > 0 && sizes != null && offsets != null) break
            }
            val rows = expectedTableRows(sizes, offsets)
            if (perLayer > 0 && rows > 0) listOf(perLayer, rows) else null
        } catch (_: EOFException) {
            null
        }
    }

    /** `split.tensors.count` of one shard header, or null when absent/unreadable. */
    fun readSplitTensorsCount(file: File): Long? = readSplitInfo(file)?.splitTensorsCount

    /** Split header facts: tensors in this file plus `split.no` / `split.count` / `split.tensors.count`. */
    data class SplitInfo(val tensorCount: Long, val splitNo: Int, val splitCount: Int, val splitTensorsCount: Long)

    fun readSplitInfo(file: File): SplitInfo? {
        if (!file.isFile || !file.canRead()) return null
        return runCatching {
            FileInputStream(file).use { readSplitInfo(BufferedInputStream(it, 64 * 1024)) }
        }.getOrNull()
    }

    fun readSplitInfo(input: InputStream): SplitInfo? {
        val stream = DataInputStream(input)
        val magic = ByteArray(4).also { stream.readFully(it) }
        if (String(magic, Charsets.US_ASCII) != "GGUF") return null
        stream.skipFully(4)
        val tensorCount = stream.readLongLe()
        val kvCount = stream.readLongLe()
        if (kvCount !in 0..MAX_KV_ENTRIES) return null
        var no = -1L
        var count = -1L
        var total = -1L
        try {
            for (i in 0 until kvCount) {
                val key = stream.readStringLe()
                val type = stream.readIntLe()
                when (key) {
                    "split.no" -> no = stream.readScalar(type).toLong()
                    "split.count" -> count = stream.readScalar(type).toLong()
                    "split.tensors.count" -> total = stream.readScalar(type).toLong()
                    else -> stream.skipValue(type)
                }
                if (no >= 0 && count >= 0 && total >= 0) break
            }
        } catch (_: EOFException) {
            return null
        }
        if (count < 0 || total < 0) return null
        return SplitInfo(tensorCount, no.coerceAtLeast(0).toInt(), count.toInt(), total)
    }

    /** Name of the only tensor llama.cpp reads lazily (Engram / PLE table). */
    const val LAZY_TABLE_TENSOR = "per_layer_token_embd.weight"

    /**
     * True when the GGUF (every shard of a split model) has the lazy Engram / PLE table tensor,
     * false when not, null when any shard is missing or unreadable.
     */
    fun hasLazyTable(file: File): Boolean? {
        val shards = com.example.llamadroid.data.model.GgufSplitFiles.siblings(file.path)
        var found = false
        for (shard in shards) {
            if (!shard.isFile || !shard.canRead()) return null
            val result = runCatching {
                FileInputStream(shard).use { hasLazyTable(BufferedInputStream(it, 64 * 1024)) }
            }.getOrNull() ?: return null
            if (result) found = true
        }
        return found
    }

    fun hasLazyTable(input: InputStream): Boolean? {
        val stream = DataInputStream(input)
        return try {
            val magic = ByteArray(4).also { stream.readFully(it) }
            if (String(magic, Charsets.US_ASCII) != "GGUF") return null
            stream.skipFully(4)
            val tensorCount = stream.readLongLe()
            val kvCount = stream.readLongLe()
            if (kvCount !in 0..MAX_KV_ENTRIES || tensorCount !in 1..1_000_000L) return null
            for (i in 0 until kvCount) {
                stream.readStringLe()
                stream.skipValue(stream.readIntLe())
            }
            var found = false
            for (i in 0 until tensorCount) {
                if (stream.readStringLe() == LAZY_TABLE_TENSOR) found = true
                val dims = stream.readIntLe()
                if (dims !in 0..8) return null
                stream.skipFully(8L * dims + 4 + 8)
            }
            found
        } catch (_: EOFException) {
            null
        }
    }

    /**
     * Reads `tokenizer.chat_template` (capped at [maxChars]) from a GGUF header, or null when it is
     * absent, oversized or unreadable. Stops at the tokenizer arrays, which follow the template.
     */
    fun readChatTemplate(file: File, maxChars: Int = 256 * 1024): String? {
        if (!file.isFile || !file.canRead()) return null
        return runCatching {
            FileInputStream(file).use { readChatTemplate(BufferedInputStream(it, 64 * 1024), maxChars) }
        }.getOrNull()
    }

    fun readChatTemplate(input: InputStream, maxChars: Int = 256 * 1024): String? {
        val stream = DataInputStream(input)
        val magic = ByteArray(4).also { stream.readFully(it) }
        if (String(magic, Charsets.US_ASCII) != "GGUF") return null
        stream.skipFully(4)
        stream.skipFully(8)
        val kvCount = stream.readLongLe()
        if (kvCount !in 0..MAX_KV_ENTRIES) return null
        try {
            for (i in 0 until kvCount) {
                val key = stream.readStringLe()
                val type = stream.readIntLe()
                if (key == "tokenizer.chat_template" && type == TYPE_STRING) {
                    val length = stream.readLongLe()
                    if (length < 0 || length > maxChars) return null
                    val bytes = ByteArray(length.toInt())
                    stream.readFully(bytes)
                    return String(bytes, Charsets.UTF_8)
                }
                if (key == "tokenizer.ggml.tokens") return null
                stream.skipValue(type)
            }
        } catch (_: EOFException) {
            return null
        }
        return null
    }

    /** Share of sliding-window layers: explicit pattern wins, else a per-family default. */
    internal fun swaFraction(arch: String, pattern: Int): Double {
        if (pattern > 1) return (pattern - 1).toDouble() / pattern
        val a = arch.lowercase()
        return when {
            a.startsWith("gemma3n") || a.startsWith("gemma4") -> 0.8
            a.startsWith("gemma3") -> 5.0 / 6.0
            a.startsWith("llama4") -> 0.75
            else -> 0.5
        }
    }

    private const val TYPE_STRING = 8
    private const val TYPE_ARRAY = 9

    private fun DataInputStream.skipFully(count: Long) {
        var remaining = count
        while (remaining > 0) {
            val skipped = skip(remaining)
            if (skipped <= 0) {
                if (read() < 0) throw EOFException()
                remaining--
            } else {
                remaining -= skipped
            }
        }
    }

    private fun DataInputStream.readIntLe(): Int = Integer.reverseBytes(readInt())

    private fun DataInputStream.readLongLe(): Long = java.lang.Long.reverseBytes(readLong())

    private fun DataInputStream.readStringLe(): String {
        val length = readLongLe()
        if (length < 0 || length > 1_048_576L) throw EOFException()
        val bytes = ByteArray(length.toInt())
        readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    private fun fixedSize(type: Int): Int = when (type) {
        0, 1, 7 -> 1
        2, 3 -> 2
        4, 5, 6 -> 4
        10, 11, 12 -> 8
        else -> throw EOFException()
    }

    private fun DataInputStream.readScalar(type: Int): Double = when (type) {
        0 -> readUnsignedByte().toDouble()
        1 -> readByte().toDouble()
        2 -> java.lang.Short.reverseBytes(readShort()).toInt().and(0xFFFF).toDouble()
        3 -> java.lang.Short.reverseBytes(readShort()).toDouble()
        4 -> (readIntLe().toLong() and 0xFFFFFFFFL).toDouble()
        5 -> readIntLe().toDouble()
        6 -> java.lang.Float.intBitsToFloat(readIntLe()).toDouble()
        7 -> readUnsignedByte().toDouble()
        10, 11 -> readLongLe().toDouble()
        12 -> java.lang.Double.longBitsToDouble(readLongLe())
        else -> throw EOFException()
    }

    /** A scalar, or the average of the positive entries of a numeric array. */
    private fun DataInputStream.readNumber(type: Int): Double {
        if (type != TYPE_ARRAY) return readScalar(type)
        val elementType = readIntLe()
        val count = readLongLe()
        if (count < 0 || count > 1_000_000L || elementType == TYPE_STRING || elementType == TYPE_ARRAY) {
            skipArrayBody(elementType, count)
            return 0.0
        }
        var sum = 0.0
        var counted = 0
        for (i in 0 until count) {
            val value = readScalar(elementType)
            if (value > 0.0) {
                sum += value
                counted++
            }
        }
        // Average over all layers so layers without KV (value 0) lower the mean.
        return if (count > 0 && counted > 0) sum / count else 0.0
    }

    private fun DataInputStream.skipValue(type: Int) {
        when (type) {
            TYPE_STRING -> skipFully(readLongLe())
            TYPE_ARRAY -> {
                val elementType = readIntLe()
                skipArrayBody(elementType, readLongLe())
            }
            else -> skipFully(fixedSize(type).toLong())
        }
    }

    private fun DataInputStream.skipArrayBody(elementType: Int, count: Long) {
        if (count < 0) throw EOFException()
        when (elementType) {
            TYPE_STRING -> for (i in 0 until count) skipFully(readLongLe())
            TYPE_ARRAY -> for (i in 0 until count) skipValue(TYPE_ARRAY)
            else -> skipFully(fixedSize(elementType).toLong() * count)
        }
    }
}
