package com.example.llamadroid.onnx.qnn

import com.example.llamadroid.data.easy.EasyModelCatalog
import com.example.llamadroid.data.easy.EasyModelKind
import com.example.llamadroid.onnx.OnnxCatalog
import com.example.llamadroid.onnx.OnnxCatalogProvider
import com.example.llamadroid.ui.easy.easyOnnxEntries
import com.example.llamadroid.util.DeviceAcceleration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QnnEngineVisibilityTest {
    private val easyId = "image-qnn-sd15-npu"

    @Test
    fun `device rule is SM8650 only`() {
        assertTrue(DeviceAcceleration.isSnapdragonQnnSd15Supported(setOf("sm8650")))
        assertFalse(DeviceAcceleration.isSnapdragonQnnSd15Supported(setOf("sm8550")))
        assertFalse(DeviceAcceleration.isSnapdragonQnnSd15Supported(emptySet()))
    }

    @Test
    fun `ONNX discover hides QNN bundles but they stay resolvable for downloads`() {
        val listed = OnnxCatalog.entriesFor(OnnxCatalogProvider.SDAI)
        assertTrue(listed.none { it.bundleId.startsWith("qnn_") })
        val entry = OnnxCatalog.findByStableId("sdai__$QNN_SD15_BUNDLE_ID")!!
        assertEquals(QNN_SD15_ARCHIVE_BYTES, entry.archiveSizeBytes)
        assertEquals(QNN_SD15_ARCHIVE_SHA256, entry.archiveSha256)
        assertEquals(QNN_SD15_DOWNLOAD_URL, entry.downloadUrl)
    }

    @Test
    fun `easy images list the NPU entry only on SM8650`() {
        val off = EasyModelCatalog.entriesFor(EasyModelKind.IMAGE, qnnSupported = false)
        val on = EasyModelCatalog.entriesFor(EasyModelKind.IMAGE, qnnSupported = true)
        assertTrue(off.none { it.id == easyId })
        assertTrue(on.any { it.id == easyId })
        assertEquals(off.size + 1, on.size)
        val entry = on.single { it.id == easyId }
        assertTrue(EasyModelCatalog.isQnnEntry(entry))
        assertFalse(EasyModelCatalog.isAvailable(entry, qnnSupported = false))
        assertTrue(EasyModelCatalog.isAvailable(entry, qnnSupported = true))
        assertTrue(EasyModelCatalog.isAvailable(off.first(), qnnSupported = false))
    }

    @Test
    fun `easy ONNX model list follows the same rule`() {
        assertTrue(easyOnnxEntries(false).none { it.id == easyId })
        assertEquals(1, easyOnnxEntries(true).count { it.id == easyId })
    }
}
