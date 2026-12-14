package com.example.llamadroid.service

import android.content.Context
import com.example.llamadroid.R
import com.example.llamadroid.data.model.GgufSplitFiles
import com.example.llamadroid.service.ram.GgufModelShapeReader
import java.io.File

/**
 * Launch preflight for the Engram / PLE table swap (R40). `--ple` is only allowed when it cannot
 * mis-wire the model: the model must own a table (or miss its table-only shard) and a chosen table
 * must have the same tensor dims as the model's own one. `split.*` header values
 * (e.g. split.tensors.count 882 vs 912) are ignored: standalone `--ple` files are used as-is. Without a table a table-only missing
 * shard cannot run (llama.cpp would crash while loading), so stop with a clear message first.
 */
object LlamaEngramPreflight {
    enum class Verdict { OK, TABLE_REQUIRED, FILE_MISSING, MODEL_HAS_NO_TABLE, MISMATCH }

    /** Padding tolerated above the derived minimum row count (still rejects another model's table). */
    const val PADDING_TOLERANCE_PERCENT = 1L

    /**
     * Dims rule. Own table present ([expectedIsMinimum] false): exact. Derived from core metadata
     * (own table shard missing): per-layer dim exact, rows within `min .. min + 1%` (llama.cpp accepts
     * `ne[1] >= ple_rows`, published tables are padded).
     */
    fun dimsAccepted(expected: List<Long>, actual: List<Long>, expectedIsMinimum: Boolean): Boolean {
        if (!expectedIsMinimum) return expected == actual
        if (expected.size != 2 || actual.size != 2 || expected[0] != actual[0]) return false
        val min = expected[1]
        return actual[1] >= min && actual[1] <= min + min * PADDING_TOLERANCE_PERCENT / 100
    }

    /** Pure decision. [modelDims] is the model's own table dims (null = none readable). */
    fun decide(
        tableChosen: Boolean,
        tableFileExists: Boolean,
        tableOnlyShardMissing: Boolean,
        modelHasTable: Boolean?,
        modelDims: List<Long>?,
        table: GgufModelShapeReader.TableInfo?
    ): Verdict {
        if (!tableChosen) return if (tableOnlyShardMissing) Verdict.TABLE_REQUIRED else Verdict.OK
        if (!tableFileExists) return Verdict.FILE_MISSING
        // A table file is a GGUF with exactly one tensor: the table itself.
        if (table == null || table.fileTensorCount != 1L) return Verdict.MISMATCH
        // modelDims is the table's own dims, or (shard missing) the dims derived from core metadata.
        if (!tableOnlyShardMissing && modelHasTable == false) return Verdict.MODEL_HAS_NO_TABLE
        if (modelDims != null && !dimsAccepted(modelDims, table.dims, expectedIsMinimum = tableOnlyShardMissing)) return Verdict.MISMATCH
        return Verdict.OK
    }

    /** Blocking (reads GGUF headers). */
    fun verdict(modelPath: String, options: LlamaMoeOptions): Verdict {
        val tablePath = options.normalized().engramTablePath
        val tableFile = tablePath?.let(::File)
        val model = File(modelPath)
        val gap = GgufSplitFiles.isTableOnlyShardMissing(modelPath)
        val tableInfo = tableFile?.let { GgufModelShapeReader.readTableInfo(it) }
        return decide(
            tableChosen = tablePath != null,
            tableFileExists = tableFile?.isFile == true,
            tableOnlyShardMissing = gap,
            modelHasTable = if (tablePath == null || gap) null else GgufModelShapeReader.hasLazyTable(model),
            modelDims = when {
                tablePath == null -> null
                gap -> GgufModelShapeReader.readExpectedTableDims(model)
                else -> GgufModelShapeReader.readModelTableInfo(model)?.dims
            },
            table = tableInfo
        )
    }

    fun message(context: Context, verdict: Verdict, modelPath: String, tablePath: String?): String? = when (verdict) {
        Verdict.OK -> null
        Verdict.TABLE_REQUIRED -> context.getString(R.string.llm_engram_table_required, File(modelPath).name)
        Verdict.FILE_MISSING -> context.getString(R.string.llm_engram_table_missing_file, File(tablePath.orEmpty()).name)
        Verdict.MODEL_HAS_NO_TABLE -> context.getString(R.string.llm_engram_model_no_table, File(modelPath).name)
        Verdict.MISMATCH -> context.getString(R.string.llm_engram_table_mismatch, File(tablePath.orEmpty()).name)
    }

    /** Localised error for [modelPath] + [options], or null when the launch can proceed. */
    fun errorMessage(context: Context, modelPath: String, options: LlamaMoeOptions): String? =
        message(context, verdict(modelPath, options), modelPath, options.normalized().engramTablePath)

    /** Throws [IllegalStateException] with [errorMessage] when the launch must not start; returns [options]. */
    fun require(context: Context, modelPath: String, options: LlamaMoeOptions): LlamaMoeOptions {
        errorMessage(context, modelPath, options)?.let { throw IllegalStateException(it) }
        return options
    }
}
