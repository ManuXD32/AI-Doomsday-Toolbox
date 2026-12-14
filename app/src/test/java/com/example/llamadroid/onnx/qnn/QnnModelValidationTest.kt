package com.example.llamadroid.onnx.qnn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import kotlin.io.path.createTempDirectory

class QnnModelValidationTest {
    private fun meta(htp: String = "v75", qairt: String = "2.50.0.260828221209", dim: Int = 768, precision: String = "w8a16") = """
        {"runtime":"qnn_context_binary","precision":"$precision",
         "chipset_attributes":{"htp_version":"$htp"},"tool_versions":{"qairt":"$qairt"},
         "components":{"text_encoder":{"outputs":{"text_embedding":{"shape":[1,77,$dim]}}}}}
    """.trimIndent()

    private fun bundle(metadata: String?, withBins: Boolean = true): File {
        val dir = createTempDirectory("qnnimp").toFile()
        if (withBins) QnnModelInspector.requiredFiles.forEach { RandomAccessFile(File(dir, it), "rw").use { f -> f.setLength(2L shl 20) } }
        metadata?.let { File(dir, "metadata.json").writeText(it) }
        return dir
    }

    @Test
    fun `good metadata is verified and family comes from the embedding width`() {
        val dir = bundle(meta(dim = 1024))
        try {
            val r = QnnModelInspector.check(dir, "v75")
            assertTrue(r.ok); assertTrue(r.verified)
            assertEquals(QnnFamily.SD21, r.family)
            assertEquals("v75", r.htpArch)
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun `arch mismatch qairt too new wrong precision and missing files are rejected`() {
        var dir = bundle(meta(htp = "v79"))
        try { assertEquals(listOf(QnnImportProblem.ARCH_MISMATCH), QnnModelInspector.check(dir, "v75").problems) } finally { dir.deleteRecursively() }
        dir = bundle(meta(qairt = "2.53.0.1"))
        try { assertEquals(listOf(QnnImportProblem.QAIRT_TOO_NEW), QnnModelInspector.check(dir, "v75").problems) } finally { dir.deleteRecursively() }
        dir = bundle(meta(precision = "fp16"))
        try { assertEquals(listOf(QnnImportProblem.WRONG_PRECISION), QnnModelInspector.check(dir, "v75").problems) } finally { dir.deleteRecursively() }
        dir = bundle(meta())
        File(dir, "unet.bin").delete()
        try {
            val r = QnnModelInspector.check(dir, "v75")
            assertTrue(QnnImportProblem.MISSING_FILES in r.problems)
            assertEquals(listOf("unet.bin"), r.missingFiles)
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun `without metadata the bundle is unverified and needs a user family`() {
        val dir = bundle(null)
        try {
            assertEquals(listOf(QnnImportProblem.FAMILY_UNKNOWN), QnnModelInspector.check(dir, "v75").problems)
            val r = QnnModelInspector.check(dir, "v75", QnnFamily.SD15)
            assertTrue(r.ok); assertFalse(r.verified)
            assertNull(QnnModelInspector.htpArchOf(dir))
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun `controlnet bundles are rejected`() {
        val dir = bundle(meta())
        File(dir, "controlnet.bin").writeText("x")
        try { assertTrue(QnnImportProblem.CONTROLNET in QnnModelInspector.check(dir, "v75").problems) } finally { dir.deleteRecursively() }
    }

    @Test
    fun `legacy install with only pinned bins validates and arch helpers behave`() {
        val dir = bundle(null)
        try { assertTrue(QnnBundleValidator.validateModels(dir).isValid) } finally { dir.deleteRecursively() }
        assertEquals("v75", QnnModelInspector.normalizeArch("HTP V75"))
        assertTrue(QnnModelInspector.qairtWithinBundle("2.52.1.0"))
        assertFalse(QnnModelInspector.qairtWithinBundle("2.53.0"))
        assertTrue(QnnModelInspector.qairtWithinBundle(null))
    }

    @Test
    fun `zip member paths are sanitized and the common root is stripped`() {
        assertNull(QnnZipPaths.safe("../evil.bin"))
        assertNull(QnnZipPaths.safe("/abs/x"))
        assertNull(QnnZipPaths.safe("dir/"))
        assertEquals("a/unet.bin", QnnZipPaths.safe("a/unet.bin"))
        val strip = QnnZipPaths.stripCommonRoot(listOf("m/unet.bin", "m/metadata.json"))
        assertEquals("unet.bin", strip("m/unet.bin"))
        val keep = QnnZipPaths.stripCommonRoot(listOf("unet.bin", "metadata.json"))
        assertEquals("unet.bin", keep("unet.bin"))
    }

    @Test
    fun `legacy installed row is recognised and selection prefers the stored model`() {
        val dir = bundle(null)
        try {
            val legacy = com.example.llamadroid.data.db.ModelEntity(
                filename = "sdai__$QNN_SD15_BUNDLE_ID", path = dir.absolutePath, sizeBytes = 1L,
                type = com.example.llamadroid.data.db.ModelType.ONNX_IMAGE_GEN,
                repoId = "onnx_catalog/sdai/$QNN_SD15_BUNDLE_ID",
                onnxPipelineFamily = com.example.llamadroid.onnx.ONNX_PIPELINE_FAMILY_QNN_SD15
            )
            assertTrue(legacy.isInstalledQnnBundle())
            assertEquals(QnnFamily.SD15, legacy.qnnFamily())
            val other = legacy.copy(filename = "qnn_mine")
            assertEquals("qnn_mine", QnnModelSelectionPrefs.resolve(listOf(legacy, other), "qnn_mine")?.filename)
            assertEquals(legacy.filename, QnnModelSelectionPrefs.resolve(listOf(legacy, other), "gone")?.filename)
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun `real AI Hub SD2_1 8gen3 metadata parses as v75 SD21 w8a16`() {
        // Fetched from the AI Hub v0.68.0 zip (metadata.json only, via HTTP range requests).
        val json = requireNotNull(javaClass.classLoader?.getResource("qnn/aihub-sd21-8gen3-metadata.json")).readText()
        val meta = requireNotNull(QnnModelInspector.parseMetadata(json))
        assertEquals("qnn_context_binary", meta.runtime)
        assertEquals("w8a16", meta.precision)
        assertEquals("v75", meta.htpArch)
        assertEquals("2.50.0.260828221209", meta.qairt)
        assertEquals(1024, meta.textEmbeddingDim)
        assertEquals(false, meta.hasControlNet)
    }
}
