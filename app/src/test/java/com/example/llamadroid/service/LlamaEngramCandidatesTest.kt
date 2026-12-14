package com.example.llamadroid.service

import com.example.llamadroid.service.LlamaEngramCandidates.Candidate
import com.example.llamadroid.service.ram.GgufModelShapeReader.TableInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class LlamaEngramCandidatesTest {
    private val dims = listOf(1024L, 248320L)
    private val model = "/m/Qwen4-Q2_K_XL-00001-of-00002.gguf"
    private val other = Candidate("/m/Qwen4-Q4_K_S-00002-of-00002.gguf", "Qwen4-Q4_K_S")

    private fun f(d: List<Long>, n: Long = 1, split: Long? = 912) = LlamaEngramCandidates.Facts(TableInfo(d, n), split)

    @Test fun matchingShardIsOffered() {
        assertEquals(listOf(other), LlamaEngramCandidates.select(model, dims, false, listOf(other to f(dims))))
    }

    @Test fun shapeMismatchIsRejected() {
        val r = LlamaEngramCandidates.select(model, dims, false, listOf(other to f(listOf(512L, 248320L))))
        assertEquals(emptyList<Candidate>(), r)
    }

    @Test fun splitTensorCountIsIgnored() {
        assertEquals(listOf(other), LlamaEngramCandidates.select(model, dims, false, listOf(other to f(dims, split = 700))))
        assertEquals(listOf(other), LlamaEngramCandidates.select(model, dims, false, listOf(other to f(dims, split = null))))
    }

    @Test fun unknownDimsMeanNotOffered() {
        assertEquals(emptyList<Candidate>(), LlamaEngramCandidates.select(model, null, false, listOf(other to f(dims))))
        assertEquals(emptyList<Candidate>(), LlamaEngramCandidates.select(model, null, true, listOf(other to f(dims))))
    }

    @Test fun realQwen4PaddedEngramFileIsOfferedForCoreWithMissingTableShard() {
        val engram = Candidate("/m/engram/Qwen4-35B-A3B-engram-Q8_0.gguf_file", "Qwen4-35B-A3B-engram-Q8_0")
        val min = listOf(128L, 160_003_086L)
        val padded = f(listOf(128L, 160_003_584L), split = 882)
        assertEquals(listOf(engram), LlamaEngramCandidates.select(model, min, true, listOf(engram to padded)))
        // Own table present: exact comparison, padded table not offered.
        assertEquals(emptyList<Candidate>(), LlamaEngramCandidates.select(model, min, false, listOf(engram to padded)))
    }

    @Test fun shardWithOtherTensorsOrNoTableIsRejected() {
        val r = LlamaEngramCandidates.select(
            model, dims, false,
            listOf(other to f(dims, n = 5), Candidate("/m/x-00002-of-00002.gguf", "x") to LlamaEngramCandidates.Facts(null, 912))
        )
        assertEquals(emptyList<Candidate>(), r)
    }

    @Test fun ownSetShardIsExcludedAndDuplicatesCollapsed() {
        val own = Candidate("/m/Qwen4-Q2_K_XL-00002-of-00002.gguf", "Qwen4-Q2_K_XL")
        val r = LlamaEngramCandidates.select(model, dims, false, listOf(own to f(dims), other to f(dims), other to f(dims)))
        assertEquals(listOf(other), r)
    }
}
