package com.example.llamadroid.service

import com.example.llamadroid.service.LlamaEngramPreflight.Verdict
import com.example.llamadroid.service.ram.GgufModelShapeReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream

class LlamaEngramPreflightTest {
    @get:Rule val temporary = TemporaryFolder()

    private val table = GgufModelShapeReader.TableInfo(listOf(256L, 1024L), 1)

    private fun decide(
        chosen: Boolean = true, exists: Boolean = true, gap: Boolean = false,
        has: Boolean? = true, dims: List<Long>? = listOf(256L, 1024L),
        info: GgufModelShapeReader.TableInfo? = table
    ) = LlamaEngramPreflight.decide(chosen, exists, gap, has, dims, info)

    @Test fun `matching table passes and no choice is fine`() {
        assertEquals(Verdict.OK, decide())
        assertEquals(Verdict.OK, decide(chosen = false))
    }

    @Test fun `dims mismatch is rejected`() {
        assertEquals(Verdict.MISMATCH, decide(info = GgufModelShapeReader.TableInfo(listOf(256L, 2048L), 1)))
        assertEquals(Verdict.MISMATCH, decide(info = GgufModelShapeReader.TableInfo(listOf(256L, 1024L), 2)))
        assertEquals(Verdict.MISMATCH, decide(info = null))
    }

    @Test fun `model without table rejects a chosen table`() {
        assertEquals(Verdict.MODEL_HAS_NO_TABLE, decide(has = false, dims = null))
    }

    @Test fun `missing table-only shard needs a table and skips the dims check`() {
        assertEquals(Verdict.TABLE_REQUIRED, decide(chosen = false, gap = true))
        assertEquals(Verdict.OK, decide(gap = true, has = null, dims = null))
        // Missing own table: dims derived from core metadata still gate the chosen shard.
        assertEquals(Verdict.OK, decide(gap = true, has = null, dims = listOf(256L, 1024L)))
        assertEquals(Verdict.MISMATCH, decide(gap = true, has = null, dims = listOf(256L, 999L)))
        assertEquals(Verdict.FILE_MISSING, decide(exists = false))
    }

    @Test fun `real Qwen4 numbers accept the padded table when the shard is missing`() {
        val min = listOf(128L, 160_003_086L)
        val padded = GgufModelShapeReader.TableInfo(listOf(128L, 160_003_584L), 1)
        assertEquals(Verdict.OK, decide(gap = true, has = null, dims = min, info = padded))
        assertEquals(Verdict.OK, decide(gap = true, has = null, dims = min, info = GgufModelShapeReader.TableInfo(min, 1)))
        // Fewer rows than needed, a different model's table, or another per-layer dim are rejected.
        assertEquals(Verdict.MISMATCH, decide(gap = true, has = null, dims = min,
            info = GgufModelShapeReader.TableInfo(listOf(128L, 160_003_085L), 1)))
        assertEquals(Verdict.MISMATCH, decide(gap = true, has = null, dims = min,
            info = GgufModelShapeReader.TableInfo(listOf(128L, 170_000_000L), 1)))
        assertEquals(Verdict.MISMATCH, decide(gap = true, has = null, dims = min,
            info = GgufModelShapeReader.TableInfo(listOf(256L, 160_003_584L), 1)))
        // Own table present keeps the exact comparison.
        assertEquals(Verdict.MISMATCH, decide(dims = min, info = padded))
    }

    @Test fun `split tensor count of the table file is not part of the decision`() {
        // Real files: table split.tensors.count=882 vs core 912; decide() has no split input, so it passes.
        val min = listOf(128L, 160_003_086L)
        val padded = GgufModelShapeReader.TableInfo(listOf(128L, 160_003_584L), 1)
        assertEquals(Verdict.OK, LlamaEngramPreflight.decide(true, true, true, null, min, padded))
    }

    @Test fun `reads table dims from a real header`() {
        val f = temporary.newFile("t.gguf_file")
        f.writeBytes(tableFile(listOf(256L, 1024L)))
        val info = GgufModelShapeReader.readTableInfo(f)
        assertNotNull(info)
        assertEquals(listOf(256L, 1024L), info!!.dims)
        assertEquals(1L, info.fileTensorCount)
    }

    private fun tableFile(dims: List<Long>): ByteArray {
        val out = ByteArrayOutputStream()
        fun le(v: Long, n: Int) { for (i in 0 until n) out.write(((v shr (8 * i)) and 0xFF).toInt()) }
        fun str(s: String) { le(s.length.toLong(), 8); out.write(s.toByteArray()) }
        out.write("GGUF".toByteArray()); le(3, 4); le(1, 8); le(0, 8)
        str("per_layer_token_embd.weight"); le(dims.size.toLong(), 4)
        dims.forEach { le(it, 8) }
        le(0, 4); le(0, 8)
        return out.toByteArray()
    }
}
