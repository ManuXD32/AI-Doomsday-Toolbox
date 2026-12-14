package com.example.llamadroid.sd

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SdArtifactInspectorGgufLlmTest {
    private fun temp(name: String) = Files.createTempDirectory("gguf-llm").resolve(name).toFile()

    @Test
    fun mmprojIsVisionProjectorNeverLlm() {
        val file = temp("mmproj-F16.gguf").also(GgufTestWriter::mmproj)
        val inspection = SdArtifactInspector.inspect(file)
        assertEquals(SdArtifactRole.LLM_VISION, inspection.detectedRole)
        assertEquals(SdInspectionConfidence.HIGH, inspection.confidence)
        assertFalse(inspection.containsLlm)
    }

    @Test
    fun mtpHeadIsHighConfidenceLlmWithMtpKind() {
        val inspection = SdArtifactInspector.inspect(temp("mtp.gguf").also(GgufTestWriter::mtpHead))
        assertEquals(SdArtifactRole.LLM, inspection.detectedRole)
        assertEquals(SdInspectionConfidence.HIGH, inspection.confidence)
        assertEquals(SdGgufLlmEvidence.KIND_MTP_HEAD, SdGgufLlmEvidence.kindOf(inspection))
    }

    @Test
    fun plainLlamaGgufIsAutoRecognizedHigh() {
        val inspection = SdArtifactInspector.inspect(temp("llama.gguf").also { GgufTestWriter.fullLlm(it) })
        assertEquals(SdArtifactRole.LLM, inspection.detectedRole)
        assertEquals(SdInspectionConfidence.HIGH, inspection.confidence)
        assertEquals(SdGgufLlmEvidence.KIND_LLM, SdGgufLlmEvidence.kindOf(inspection))
    }

    @Test
    fun engramTableIsRecognizedFromGgufFileExtension() {
        val inspection = SdArtifactInspector.inspect(temp("table.gguf_file").also(GgufTestWriter::engramTable))
        assertEquals(SdArtifactFormat.GGUF, inspection.format)
        assertEquals(SdGgufLlmEvidence.KIND_ENGRAM_TABLE, SdGgufLlmEvidence.kindOf(inspection))
        assertEquals(SdInspectionConfidence.HIGH, inspection.confidence)
    }

    @Test
    fun tableOnlySecondShardIsAValidMemberAndFirstShardIsTableOnlyMissingMain() {
        val one = SdArtifactInspector.inspect(temp("m-00001-of-00002.gguf").also(GgufTestWriter::qwen4ExpShardOne))
        val two = SdArtifactInspector.inspect(temp("m-00002-of-00002.gguf").also(GgufTestWriter::tableShard))
        assertEquals(911L, one.tensorCount)
        assertEquals(SdArtifactRole.LLM, one.detectedRole)
        assertEquals(SdInspectionConfidence.HIGH, one.confidence)
        assertTrue(SdGgufLlmEvidence.isTableOnlyMissingShardMain(one))
        assertTrue(two.isStructurallyUsable)
        assertEquals(SdGgufLlmEvidence.KIND_SPLIT_SHARD, SdGgufLlmEvidence.kindOf(two))
        assertFalse(SdGgufLlmEvidence.isTableOnlyMissingShardMain(two))
    }
}
