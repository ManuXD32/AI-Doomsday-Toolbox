package com.example.llamadroid.service

import com.example.llamadroid.data.model.GgufSplitFiles
import com.example.llamadroid.service.ram.GgufModelShapeReader
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Engram / PLE table candidates for the picker (R41): installed table-only split shards
 * (`-0000N-of-0000N.gguf` whose only tensor is `per_layer_token_embd.weight`) that belong to
 * another model set and have the same table dims as the selected model. The chosen shard is passed
 * to llama.cpp like a standalone engram file (`--ple`), which [LlamaEngramPreflight] already accepts
 * because it only requires a one-tensor GGUF with matching dims.
 */
object LlamaEngramCandidates {
    data class Candidate(val path: String, val ownerName: String)

    private data class Key(val path: String, val size: Long, val mtime: Long)

    /** Header facts of one candidate shard: its table info and `split.tensors.count`. */
    data class Facts(val table: GgufModelShapeReader.TableInfo?, val splitTensors: Long?)

    private val cache = ConcurrentHashMap<Key, Facts>()

    /**
     * Pure selection. [expectedDims] are the model's table dims (own table, exact, or derived from core
     * metadata when its table shard is missing: [expectedIsMinimum], padded tables accepted, see
     * [LlamaEngramPreflight.dimsAccepted]). A shard is offered only when it is a one-tensor table whose
     * dims pass. `split.*` header values are ignored (standalone `--ple` files are used as-is). Unknown
     * dims mean nothing is offered.
     */
    fun select(
        modelPath: String,
        expectedDims: List<Long>?,
        expectedIsMinimum: Boolean,
        scanned: List<Pair<Candidate, Facts>>
    ): List<Candidate> {
        val ownPaths = GgufSplitFiles.siblings(modelPath).map { it.path }.toSet() + modelPath
        return scanned
            .filter { (c, f) ->
                val info = f.table
                c.path !in ownPaths &&
                    info != null && info.fileTensorCount == 1L &&
                    expectedDims != null &&
                    LlamaEngramPreflight.dimsAccepted(expectedDims, info.dims, expectedIsMinimum)
            }
            .map { it.first }
            .distinctBy { it.path }
            .sortedBy { it.path }
    }

    /** Shard files (any index) of the set at [path] that exist; the set's name is [ownerName]. */
    fun shardsOf(path: String, ownerName: String): List<Candidate> {
        if (!GgufSplitFiles.isSplit(path)) return emptyList()
        return GgufSplitFiles.siblings(path).filter { it.isFile }.map { Candidate(it.path, ownerName) }
    }

    /** Blocking (header reads, cached by path+size+mtime). [installedModelPaths] are other library models. */
    fun find(modelPath: String, installedModelPaths: List<String>): List<Candidate> {
        val own = GgufSplitFiles.siblings(modelPath).map { it.path }.toSet()
        val candidates = installedModelPaths
            .filter { it !in own }
            .flatMap { shardsOf(it, ownerNameOf(it)) }
            .distinctBy { it.path }
            .filter { it.path !in own }
        if (candidates.isEmpty()) return emptyList()
        val model = File(modelPath)
        val ownTable = GgufModelShapeReader.readModelTableInfo(model)?.dims
        val expected = ownTable ?: GgufModelShapeReader.readExpectedTableDims(model)
        return select(modelPath, expected, ownTable == null, candidates.map { it to facts(File(it.path)) })
    }

    private fun facts(file: File): Facts {
        val key = Key(file.path, file.length(), file.lastModified())
        cache[key]?.let { return it }
        val f = Facts(GgufModelShapeReader.readTableInfo(file), GgufModelShapeReader.readSplitTensorsCount(file))
        cache[key] = f
        return f
    }

    /** Display name of a set: the file name without the `-0000N-of-0000N.gguf` suffix. */
    fun ownerNameOf(path: String): String {
        val name = File(path).name
        return GgufSplitFiles.parse(name)?.stem ?: name.removeSuffix(".gguf")
    }
}
