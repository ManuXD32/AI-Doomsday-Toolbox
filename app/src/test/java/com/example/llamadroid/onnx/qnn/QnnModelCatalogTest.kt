package com.example.llamadroid.onnx.qnn

import com.example.llamadroid.onnx.ONNX_PIPELINE_FAMILY_QNN_SD21
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class QnnModelCatalogTest {
    @Test
    fun `every chip has SD15 and SD21 and entries filter by arch`() {
        assertEquals(8, QnnModelCatalog.all.size)
        for (arch in listOf("v69", "v75", "v79", "v81")) {
            val list = QnnModelCatalog.forArch(arch)
            assertEquals(setOf(QnnFamily.SD15, QnnFamily.SD21), list.map { it.family }.toSet())
            assertTrue(list.all { it.htpArch == arch })
        }
        assertTrue(QnnModelCatalog.forArch("v73").isEmpty())
        assertTrue(QnnModelCatalog.forArch(null).isEmpty())
    }

    @Test
    fun `legacy 8 Gen 3 SD15 id url and pin are unchanged`() {
        val e = QnnModelCatalog.findByBundleId(QNN_SD15_BUNDLE_ID)!!
        assertEquals(QNN_SD15_DOWNLOAD_URL, e.url)
        assertEquals(QNN_SD15_ARCHIVE_BYTES, e.sizeBytes)
        assertEquals(QNN_SD15_ARCHIVE_SHA256, e.sha256)
        assertEquals("v75", e.htpArch)
        assertEquals("sdai__$QNN_SD15_BUNDLE_ID", e.stableId)
    }

    @Test
    fun `bundle ids are unique and urls follow the AI Hub pattern`() {
        assertEquals(QnnModelCatalog.all.size, QnnModelCatalog.all.map { it.bundleId }.toSet().size)
        val sd21 = QnnModelCatalog.all.first { it.family == QnnFamily.SD21 && it.htpArch == "v79" }
        assertTrue(sd21.url.endsWith("stable_diffusion_v2_1-qnn_context_binary-w8a16-qualcomm_snapdragon_8_elite_for_galaxy.zip"))
        assertEquals(874_635_699L, sd21.sizeBytes)
        assertTrue(sd21.sizeExact)
        assertEquals(ONNX_PIPELINE_FAMILY_QNN_SD21, QnnModelCatalog.toOnnxEntry(sd21).pipelineFamily)
        assertFalse(QnnModelCatalog.all.first { it.htpArch == "v69" }.sizeExact)
    }

    @Test
    fun `device arch maps SoCs including v69 and easy id falls back to legacy`() {
        assertEquals("v69", QnnDeviceArch.fromTargets(setOf("sm8450")))
        assertEquals("v75", QnnDeviceArch.fromTargets(setOf("sm8650")))
        assertEquals("v79", QnnDeviceArch.fromTargets(setOf("sm8750")))
        assertEquals(null, QnnDeviceArch.fromTargets(emptySet()))
        assertEquals("qnn_sd15_8elite", QnnModelCatalog.easyBundleId("v79"))
        assertEquals(QNN_SD15_BUNDLE_ID, QnnModelCatalog.easyBundleId(null))
        assertNotNull(QnnFamily.fromEmbeddingDim(1024))
    }

    @Test
    fun `SD21 is usable once the runner flag is on`() {
        assertEquals(QNN_RUNNER_SUPPORTS_SD21, QnnRunnerCapabilities.supports(QnnFamily.SD21))
        assertTrue(QnnRunnerCapabilities.supports(QnnFamily.SD15))
    }
}
