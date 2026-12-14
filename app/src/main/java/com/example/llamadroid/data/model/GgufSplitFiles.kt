package com.example.llamadroid.data.model

import java.io.File

/** Pure helpers for llama.cpp split GGUF sets named `<stem>-NNNNN-of-MMMMM.gguf`. */
object GgufSplitFiles {
    data class Shard(val stem: String, val index: Int, val count: Int, val digits: String)

    private val pattern = Regex("^(.*)-(\\d{5})-of-(\\d{5})\\.gguf$", RegexOption.IGNORE_CASE)

    fun parse(name: String): Shard? {
        val match = pattern.matchEntire(name) ?: return null
        val index = match.groupValues[2].toIntOrNull() ?: return null
        val count = match.groupValues[3].toIntOrNull() ?: return null
        if (count !in 1..1024 || index !in 1..count) return null
        return Shard(match.groupValues[1], index, count, match.groupValues[3])
    }

    fun isSplit(path: String): Boolean = parse(File(path).name) != null

    fun isNonFirstShard(path: String): Boolean = parse(File(path).name)?.let { it.index != 1 } ?: false

    /** All expected shard files in the same directory, in index order; just [path] when not split. */
    fun siblings(path: String): List<File> {
        val file = File(path)
        val shard = parse(file.name) ?: return listOf(file)
        return (1..shard.count).map { index ->
            File(file.parentFile, "${shard.stem}-${index.toString().padStart(5, '0')}-of-${shard.digits}.gguf")
        }
    }

    fun isComplete(path: String): Boolean = siblings(path).all { it.isFile && it.length() > 0 }

    /**
     * Pure rule: shard 1 of a two-part set holds every tensor but one (`split.tensors.count - 1`),
     * so the absent shard 2 can only be the single-tensor Engram / PLE table.
     */
    fun isTableOnlyGap(splitCount: Int, firstShardTensors: Long, splitTensorsCount: Long): Boolean =
        splitCount == 2 && splitTensorsCount > 1 && firstShardTensors == splitTensorsCount - 1

    /**
     * True for a split set (llama.cpp `--ple` contract) whose only missing member is a table-only
     * shard 2: shard 1 present and readable, shard 2 absent. Such a set launches only with an
     * external table; [isComplete] stays false for it.
     */
    fun isTableOnlyShardMissing(path: String): Boolean {
        val shard = parse(File(path).name) ?: return false
        if (shard.count != 2) return false
        val parts = siblings(path)
        if (!parts[0].isFile || parts[0].length() <= 0 || parts[1].exists()) return false
        val info = com.example.llamadroid.service.ram.GgufModelShapeReader.readSplitInfo(parts[0]) ?: return false
        return info.splitNo == 0 && isTableOnlyGap(info.splitCount, info.tensorCount, info.splitTensorsCount)
    }

    /** Complete, or complete except for a table-only shard that [hasExternalTable] stands in for. */
    fun isCompleteForLaunch(path: String, hasExternalTable: Boolean): Boolean =
        isComplete(path) || (hasExternalTable && isTableOnlyShardMissing(path))

    /** Sum of existing shard sizes, or the file size for a non-split file. */
    fun totalBytes(path: String): Long =
        siblings(path).sumOf { if (it.isFile) it.length().coerceAtLeast(0L) else 0L }

    /** [totalBytes] plus the external Engram / PLE table (null or missing = 0). */
    fun totalBytes(path: String, externalTablePath: String?): Long =
        totalBytes(path) + (externalTablePath?.let { File(it) }?.takeIf { it.isFile }?.length()?.coerceAtLeast(0L) ?: 0L)
}
