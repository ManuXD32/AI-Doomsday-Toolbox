package com.example.llamadroid.data.model.library

import com.example.llamadroid.data.db.ModelType
import com.example.llamadroid.sd.GgufTestWriter
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelArtifactRecognizerGgufTest {
    private fun temp(name: String): File = Files.createTempDirectory("gguf-rec").resolve(name).toFile()

    @Test
    fun mmprojIsAutoRecognizedAsVisionProjector() {
        val result = ModelArtifactRecognizer.inspect(temp("mmproj-F16.gguf").also(GgufTestWriter::mmproj))
        assertEquals(ModelType.VISION_PROJECTOR.name, result.detectedType)
        assertEquals(ArtifactConfidence.HIGH, result.confidence)
        assertFalse(result.requiresManualPromotion)
    }

    @Test
    fun mtpHeadIsRecognizedAsDraftModel() {
        val result = ModelArtifactRecognizer.inspect(temp("mtp.gguf").also(GgufTestWriter::mtpHead))
        assertEquals(ModelType.LLM_DRAFT.name, result.detectedType)
        assertEquals("draft", result.role)
        assertFalse(result.requiresManualPromotion)
    }

    @Test
    fun plainLlamaGgufIsAutoRecognizedAsLlm() {
        val result = ModelArtifactRecognizer.inspect(temp("llama.gguf").also { GgufTestWriter.fullLlm(it) })
        assertEquals(ModelType.LLM.name, result.detectedType)
        assertFalse(result.requiresManualPromotion)
        assertNull(result.errorCode)
    }

    @Test
    fun engramGgufFileIsATableButTableShardStaysASetMember() {
        val table = ModelArtifactRecognizer.inspect(temp("table.gguf_file").also(GgufTestWriter::engramTable))
        assertEquals(ModelType.LLM_ENGRAM.name, table.detectedType)
        assertEquals("engram_table", table.role)
        assertTrue(table.isStructurallyValid)
        // The quant's own -00002 table file is promoted with its set, never as a separate table.
        val shard = ModelArtifactRecognizer.inspect(temp("m-00002-of-00002.gguf").also(GgufTestWriter::tableShard))
        assertTrue(shard.isStructurallyValid)
        assertNotEquals(ModelType.LLM_ENGRAM.name, shard.detectedType)
    }

    @Test
    fun userChosenRolePassesForUsableGgufButCompanionsStayEvidenceGated() {
        val llama = temp("odd.gguf").also {
            GgufTestWriter.write(it, listOf(GgufTestWriter.Str("general.architecture", "mystery")), listOf("a.weight"))
        }
        assertTrue(ModelArtifactRecognizer.validateForPromotion(llama, ModelFamily.LLM, "llm", true).isStructurallyValid)
        // Vision projector still needs vision evidence, engram needs its contract, a table is not a main model.
        assertFalse(ModelArtifactRecognizer.validateForPromotion(llama, ModelFamily.LLM, "vision_projector", true).isStructurallyValid)
        assertFalse(ModelArtifactRecognizer.validateForPromotion(llama, ModelFamily.LLM, "engram_table", true).isStructurallyValid)
        val table = temp("t.gguf_file").also(GgufTestWriter::engramTable)
        assertTrue(ModelArtifactRecognizer.validateForPromotion(table, ModelFamily.LLM, "engram_table", true).isStructurallyValid)
        assertFalse(ModelArtifactRecognizer.validateForPromotion(table, ModelFamily.LLM, "llm", true).isStructurallyValid)
    }
}
