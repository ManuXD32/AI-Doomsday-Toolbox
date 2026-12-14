package com.example.llamadroid.data.model

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GgufSplitFilesTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun parsesShardNamesAndRejectsOthers() {
        val shard = GgufSplitFiles.parse("Model-Q4-00002-of-00003.gguf")!!
        assertEquals("Model-Q4", shard.stem)
        assertEquals(2, shard.index)
        assertEquals(3, shard.count)
        assertNull(GgufSplitFiles.parse("model.gguf"))
        assertNull(GgufSplitFiles.parse("model-00004-of-00003.gguf"))
        assertTrue(GgufSplitFiles.isNonFirstShard("/x/model-00002-of-00003.gguf"))
        assertFalse(GgufSplitFiles.isNonFirstShard("/x/model-00001-of-00003.gguf"))
        assertFalse(GgufSplitFiles.isNonFirstShard("/x/model.gguf"))
    }

    @Test fun siblingsCompletenessAndTotals() {
        val first = temporary.newFile("m-00001-of-00002.gguf").apply { writeBytes(ByteArray(10)) }
        assertEquals(2, GgufSplitFiles.siblings(first.path).size)
        assertFalse(GgufSplitFiles.isComplete(first.path))
        assertEquals(10L, GgufSplitFiles.totalBytes(first.path))
        val second = temporary.newFile("m-00002-of-00002.gguf").apply { writeBytes(ByteArray(5)) }
        assertTrue(GgufSplitFiles.isComplete(second.path))
        assertEquals(15L, GgufSplitFiles.totalBytes(second.path))
        assertEquals(15L, physicalFiles(first.path).values.sum())
    }

    @Test fun nonSplitFileIsUnchanged() {
        val single = temporary.newFile("single.gguf").apply { writeBytes(ByteArray(7)) }
        assertEquals(listOf(single), GgufSplitFiles.siblings(single.path))
        assertEquals(7L, GgufSplitFiles.totalBytes(single.path))
        assertEquals(7L, physicalFiles(single.path).values.sum())
    }

    @Test fun tableOnlyGapRule() {
        assertTrue(GgufSplitFiles.isTableOnlyGap(2, 911, 912))
        assertFalse(GgufSplitFiles.isTableOnlyGap(2, 900, 912))
        assertFalse(GgufSplitFiles.isTableOnlyGap(3, 911, 912))
        assertFalse(GgufSplitFiles.isTableOnlyGap(2, 0, 1))
    }

    @Test fun tableOnlyMissingShardFromHeaders() {
        val first = temporary.newFile("q-00001-of-00002.gguf")
        first.writeBytes(header(tensors = 911, splitNo = 0, splitCount = 2, splitTensors = 912))
        assertTrue(GgufSplitFiles.isTableOnlyShardMissing(first.path))
        assertFalse(GgufSplitFiles.isComplete(first.path))
        assertTrue(GgufSplitFiles.isCompleteForLaunch(first.path, hasExternalTable = true))
        assertFalse(GgufSplitFiles.isCompleteForLaunch(first.path, hasExternalTable = false))
        val table = temporary.newFile("table.gguf_file").apply { writeBytes(ByteArray(4)) }
        assertEquals(first.length() + 4L, GgufSplitFiles.totalBytes(first.path, table.path))
        assertEquals(first.length(), GgufSplitFiles.totalBytes(first.path, null))
        // Once shard 2 exists the set is plainly complete.
        temporary.newFile("q-00002-of-00002.gguf").writeBytes(ByteArray(3))
        assertFalse(GgufSplitFiles.isTableOnlyShardMissing(first.path))
        assertTrue(GgufSplitFiles.isComplete(first.path))
    }

    @Test fun missingShardWithOtherGapIsNotTableOnly() {
        val first = temporary.newFile("r-00001-of-00002.gguf")
        first.writeBytes(header(tensors = 500, splitNo = 0, splitCount = 2, splitTensors = 912))
        assertFalse(GgufSplitFiles.isTableOnlyShardMissing(first.path))
        val plain = temporary.newFile("plain.gguf").apply { writeBytes(ByteArray(8)) }
        assertFalse(GgufSplitFiles.isTableOnlyShardMissing(plain.path))
    }

    private fun header(tensors: Long, splitNo: Int, splitCount: Int, splitTensors: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        fun le(value: Long, bytes: Int) { for (i in 0 until bytes) out.write(((value shr (8 * i)) and 0xFF).toInt()) }
        fun str(s: String) { le(s.length.toLong(), 8); out.write(s.toByteArray()) }
        out.write("GGUF".toByteArray()); le(3, 4); le(tensors, 8); le(3, 8)
        str("split.no"); le(2, 4); le(splitNo.toLong(), 2)
        str("split.count"); le(2, 4); le(splitCount.toLong(), 2)
        str("split.tensors.count"); le(5, 4); le(splitTensors.toLong(), 4)
        return out.toByteArray()
    }
}
