package com.example.llamadroid.util

import com.example.llamadroid.service.MediaModelManager
import com.example.llamadroid.service.MediaModelRegistry
import com.example.llamadroid.service.UpscalerModels
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class UpscalerReleaseModelsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun tableMatchesManifest() {
        val text = javaClass.classLoader!!.getResourceAsStream("upscaler-release-manifest.json")!!
            .bufferedReader().readText()
        val manifest = JSONObject(text)
        assertEquals(manifest.getString("tag"), UpscalerReleaseTable.TAG)
        val assets = manifest.getJSONArray("assets")
        assertEquals(assets.length(), UpscalerReleaseTable.entries.size)
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            val e = UpscalerReleaseTable.entries[i]
            assertEquals(a.getString("folder"), e.folder)
            assertEquals(a.getString("asset"), e.asset)
            assertEquals(a.getLong("size"), e.sizeBytes)
            assertEquals(a.getString("sha256"), e.sha256)
            assertEquals(a.getString("license"), e.license)
            val files = a.getJSONObject("files")
            assertEquals(files.length(), e.files.size)
            files.keys().forEach { assertEquals(files.getLong(it), e.files[it]) }
        }
    }

    @Test
    fun releaseCoversTwelveFoldersAndTwoStayPackOnly() {
        assertEquals(12, UpscalerReleaseTable.entries.size)
        assertEquals(12, MediaModelRegistry.upscalerModels.size)
        val packOnly = UpscalerModels.models.map { it.name }.filter { UpscalerReleaseModels.isPackOnly(it) }.toSet()
        assertEquals(setOf("models-ESRGAN-Nomos8kSC", "models-Real-ESRGAN-SourceBook"), packOnly)
        UpscalerReleaseTable.entries.forEach { e ->
            assertTrue(UpscalerModels.models.any { it.name == e.folder })
            assertEquals(
                "https://github.com/ManuXD32/AI-Doomsday-Toolbox/releases/download/upscaler-models-v1/${e.asset}",
                UpscalerReleaseModels.downloadUrl(e)
            )
        }
    }

    @Test
    fun packLocationTakesPrecedenceOverFallback() {
        val pack = tmp.newFolder("pack")
        val fallback = tmp.newFolder("fallback")
        val folder = "models-nose"
        assertEquals(pack, UpscalerReleaseModels.pickRoot(pack, fallback, folder))
        File(fallback, folder).mkdirs()
        File(fallback, "$folder/up2x-no-denoise.param").writeText("p")
        assertEquals(fallback, UpscalerReleaseModels.pickRoot(pack, fallback, folder))
        File(pack, folder).mkdirs()
        File(pack, "$folder/up2x-no-denoise.param").writeText("p")
        assertEquals(pack, UpscalerReleaseModels.pickRoot(pack, fallback, folder))
    }

    @Test
    fun extractsValidZipAndChecksSizes() {
        val zip = zipOf("f/a.bin" to ByteArray(4), "f/a.param" to ByteArray(2), "f/LICENSE-x.txt" to ByteArray(1))
        val root = tmp.newFolder("root")
        SafeZipExtractor.extractFolder(zip, root, "f", mapOf("a.bin" to 4L, "a.param" to 2L))
        assertEquals(4L, File(root, "f/a.bin").length())
    }

    @Test
    fun rejectsZipSlipSizeMismatchAndUnknownFiles() {
        val root = tmp.newFolder("root2")
        val expected = mapOf("a.bin" to 4L)
        listOf(
            zipOf("f/a.bin" to ByteArray(4), "f/../evil" to ByteArray(1)),
            zipOf("../evil" to ByteArray(1), "f/a.bin" to ByteArray(4)),
            zipOf("f/sub/a.bin" to ByteArray(4)),
            zipOf("f/a.bin" to ByteArray(5)),
            zipOf("f/a.bin" to ByteArray(4), "f/other.bin" to ByteArray(1)),
            zipOf("f/other.bin" to ByteArray(1))
        ).forEach { zip ->
            assertThrows(java.io.IOException::class.java) {
                SafeZipExtractor.extractFolder(zip, root, "f", expected)
            }
            assertFalse(File(root, "f").exists())
            assertFalse(File(root.parentFile, "evil").exists())
        }
    }

    @Test
    fun validationRequiresExactInnerSizes() {
        val asset = MediaModelRegistry.upscalerByFolder("models-nose")!!
        val dir = tmp.newFolder("installed")
        asset.files.forEach { File(dir, it.relativePath).writeBytes(ByteArray(1)) }
        assertTrue(MediaModelManager.validateDirectory(dir, asset) is com.example.llamadroid.service.MediaModelValidationResult.ChecksumMismatch)
    }

    @Test
    fun `extracts the http status from a downloader failure`() {
        assertEquals(404, UpscalerReleaseModels.httpStatusOf("Download failed: https://x/y.zip (404)"))
        assertEquals(null, UpscalerReleaseModels.httpStatusOf("timeout"))
        assertEquals(null, UpscalerReleaseModels.httpStatusOf(null))
    }

    private fun zipOf(vararg entries: Pair<String, ByteArray>): File {
        val file = tmp.newFile()
        ZipOutputStream(file.outputStream()).use { z ->
            entries.forEach { (name, data) ->
                z.putNextEntry(ZipEntry(name)); z.write(data); z.closeEntry()
            }
        }
        return file
    }
}
