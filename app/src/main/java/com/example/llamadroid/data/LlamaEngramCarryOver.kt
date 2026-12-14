package com.example.llamadroid.data

import com.example.llamadroid.data.model.GgufSplitFiles
import com.example.llamadroid.service.LlamaEngramPreflight
import com.example.llamadroid.service.ram.GgufModelShapeReader
import java.io.File

/**
 * R45 L3: when the editor switches to a model that has no Engram binding and whose own table shard is
 * missing locally, reuse the table shown for the previous model if it passes the same dims rule as
 * the launch preflight. The caller shows a visible hint; nothing is bound silently.
 */
object LlamaEngramCarryOver {
    /**
     * Pure decision. [expectedDims] are dims derived from the new model's core metadata (own shard
     * missing, so padding up to the preflight tolerance is accepted).
     */
    fun shouldCarry(
        hasBinding: Boolean,
        ownTableShardMissing: Boolean,
        previousTableExists: Boolean,
        expectedDims: List<Long>?,
        previousTable: GgufModelShapeReader.TableInfo?
    ): Boolean = !hasBinding && ownTableShardMissing && previousTableExists &&
        expectedDims != null && previousTable != null && previousTable.fileTensorCount == 1L &&
        LlamaEngramPreflight.dimsAccepted(expectedDims, previousTable.dims, expectedIsMinimum = true)

    /** Blocking (GGUF header reads). Binds and returns true when the previous table was carried over. */
    fun carryOver(settings: LlamaMoeSettings, newModelPath: String, previousTablePath: String?): Boolean {
        if (previousTablePath.isNullOrBlank()) return false
        val tableFile = File(previousTablePath)
        val carry = shouldCarry(
            hasBinding = settings.engramTableFor(newModelPath) != null,
            ownTableShardMissing = GgufSplitFiles.isTableOnlyShardMissing(newModelPath),
            previousTableExists = tableFile.isFile,
            expectedDims = GgufModelShapeReader.readExpectedTableDims(File(newModelPath)),
            previousTable = GgufModelShapeReader.readTableInfo(tableFile)
        )
        if (carry) settings.setEngramTable(newModelPath, previousTablePath)
        return carry
    }
}
