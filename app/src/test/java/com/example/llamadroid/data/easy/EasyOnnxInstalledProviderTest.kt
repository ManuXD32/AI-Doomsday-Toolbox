package com.example.llamadroid.data.easy

import com.example.llamadroid.data.db.ModelEntity
import com.example.llamadroid.onnx.OnnxCatalog
import com.example.llamadroid.onnx.OnnxCatalogProvider
import com.example.llamadroid.onnx.OnnxInstallSource
import com.example.llamadroid.onnx.buildOnnxTxt2ImgModelEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class EasyOnnxInstalledProviderTest {
    private fun installed(repoId: String): ModelEntity = buildOnnxTxt2ImgModelEntity(
        filename = "x", path = "/x", sizeBytes = 1L, repoId = repoId,
        installSource = OnnxInstallSource.SDAI_CATALOG, referenceUri = null, referencePath = null
    )

    @Test
    fun `sdai analog madness counts as installed for the manuxd32 easy entry`() {
        val manu = OnnxCatalog.entriesFor(OnnxCatalogProvider.MANUXD32).first { it.bundleId == "analogMadness" }
        val sdai = OnnxCatalog.entriesFor(OnnxCatalogProvider.SDAI).first { it.bundleId == "analogMadness" }
        val model = installed(sdai.repoId)
        assertEquals(model, EasyModelCatalog.installedOnnxByBundleId(manu, listOf(model)))
        assertNotNull(EasyModelCatalog.installedOnnxByBundleId(manu, listOf(model)))
    }

    @Test
    fun `other bundles do not match`() {
        val manu = OnnxCatalog.entriesFor(OnnxCatalogProvider.MANUXD32).first { it.bundleId == "analogMadness" }
        val other = OnnxCatalog.entriesFor(OnnxCatalogProvider.SDAI).first { it.bundleId == "majicmix" }
        assertNull(EasyModelCatalog.installedOnnxByBundleId(manu, listOf(installed(other.repoId))))
    }
}
