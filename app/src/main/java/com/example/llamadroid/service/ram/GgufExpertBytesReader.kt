package com.example.llamadroid.service.ram

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FilterInputStream
import java.io.FileInputStream
import java.io.InputStream

/**
 * Mixture-of-experts facts of a GGUF set.
 *
 * @property expertBytes total bytes of the routed-expert tensors (`*_exps.*`; shared experts excluded).
 * @property expertCount `<arch>.expert_count`; 0 for dense models.
 * @property expertUsedCount `<arch>.expert_used_count`; 0 when absent.
 * @property layers `<arch>.block_count`.
 */
data class GgufExpertFacts(
    val expertBytes: Long,
    val expertCount: Int,
    val expertUsedCount: Int,
    val layers: Int,
    /** Bytes of `per_layer_token_embd.weight` (0 when absent). */
    val tableBytes: Long = 0L
) {
    val isMoe: Boolean get() = expertCount > 0 && expertBytes > 0L
}

/**
 * Reads only the GGUF header: expert tensor bytes come from the gaps between sorted tensor data
 * offsets (the last tensor runs to the end of the file), so no ggml type table is needed. Returns
 * null for unreadable or non-GGUF input.
 */
object GgufExpertBytesReader {
    private const val MAX_KV_ENTRIES = 200_000L
    private const val TYPE_STRING = 8
    private const val TYPE_ARRAY = 9

    /** Sums every shard of [file]'s split set; null when any shard is missing or unreadable. */
    fun read(file: File): GgufExpertFacts? {
        var bytes = 0L
        var count = 0
        var used = 0
        var layers = 0
        var table = 0L
        for (shard in com.example.llamadroid.data.model.GgufSplitFiles.siblings(file.path)) {
            if (!shard.isFile || !shard.canRead()) return null
            val part = runCatching {
                FileInputStream(shard).use { read(BufferedInputStream(it, 64 * 1024), shard.length()) }
            }.getOrNull() ?: return null
            bytes += part.expertBytes
            count = maxOf(count, part.expertCount)
            used = maxOf(used, part.expertUsedCount)
            layers = maxOf(layers, part.layers)
            table += part.tableBytes
        }
        return GgufExpertFacts(bytes, count, used, layers, table)
    }

    /** One file; [fileLength] closes the last tensor's range. */
    fun read(input: InputStream, fileLength: Long): GgufExpertFacts? {
        val counting = CountingInputStream(input)
        val stream = DataInputStream(counting)
        return try {
            val magic = ByteArray(4).also { stream.readFully(it) }
            if (String(magic, Charsets.US_ASCII) != "GGUF") return null
            stream.skipFully(4)
            val tensorCount = stream.readLongLe()
            val kvCount = stream.readLongLe()
            if (kvCount !in 0..MAX_KV_ENTRIES || tensorCount !in 0..1_000_000L) return null
            var experts = 0
            var used = 0
            var layers = 0
            var alignment = 32L
            for (i in 0 until kvCount) {
                val key = stream.readStringLe()
                val type = stream.readIntLe()
                when {
                    key == "general.alignment" && type in 4..5 -> alignment = stream.readIntLe().toLong().coerceAtLeast(1L)
                    key.endsWith(".expert_count") && type in 4..5 -> experts = stream.readIntLe()
                    key.endsWith(".expert_used_count") && type in 4..5 -> used = stream.readIntLe()
                    key.endsWith(".block_count") && type in 4..5 -> layers = stream.readIntLe()
                    else -> stream.skipValue(type)
                }
            }
            val offsets = LongArray(tensorCount.toInt())
            val isExpert = BooleanArray(tensorCount.toInt())
            val isTable = BooleanArray(tensorCount.toInt())
            for (i in 0 until tensorCount.toInt()) {
                val name = stream.readStringLe()
                val dims = stream.readIntLe()
                if (dims !in 0..8) return null
                stream.skipFully(8L * dims + 4)
                offsets[i] = stream.readLongLe()
                isExpert[i] = name.contains("_exps.")
                isTable[i] = name == "per_layer_token_embd.weight"
            }
            val dataStart = (counting.position + alignment - 1) / alignment * alignment
            val order = offsets.indices.sortedBy { offsets[it] }
            var expertBytes = 0L
            var tableBytes = 0L
            for ((rank, index) in order.withIndex()) {
                if (!isExpert[index] && !isTable[index]) continue
                val end = if (rank + 1 < order.size) offsets[order[rank + 1]] else fileLength - dataStart
                val size = (end - offsets[index]).coerceAtLeast(0L)
                if (isExpert[index]) expertBytes += size else tableBytes += size
            }
            GgufExpertFacts(expertBytes, experts.coerceAtLeast(0), used.coerceAtLeast(0), layers.coerceAtLeast(0), tableBytes)
        } catch (_: EOFException) {
            null
        }
    }

    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        var position = 0L
            private set

        override fun read(): Int = super.read().also { if (it >= 0) position++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int =
            super.read(b, off, len).also { if (it > 0) position += it }
        override fun skip(n: Long): Long = super.skip(n).also { if (it > 0) position += it }
    }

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

    private fun fixedSize(type: Int): Long = when (type) {
        0, 1, 7 -> 1L
        2, 3 -> 2L
        4, 5, 6 -> 4L
        10, 11, 12 -> 8L
        else -> throw EOFException()
    }

    private fun DataInputStream.skipValue(type: Int) {
        when (type) {
            TYPE_STRING -> skipFully(readLongLe())
            TYPE_ARRAY -> {
                val elementType = readIntLe()
                val count = readLongLe()
                if (count < 0) throw EOFException()
                if (elementType == TYPE_STRING) {
                    for (n in 0 until count) skipFully(readLongLe())
                } else {
                    if (elementType == TYPE_ARRAY) throw EOFException()
                    skipFully(count * fixedSize(elementType))
                }
            }
            else -> skipFully(fixedSize(type))
        }
    }
}
