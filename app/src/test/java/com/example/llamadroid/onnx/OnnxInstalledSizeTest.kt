package com.example.llamadroid.onnx

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OnnxInstalledSizeTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `uses the real folder size instead of the stored archive size`() {
        val dir = tmp.newFolder("bundle")
        File(dir, "a.onnx").writeBytes(ByteArray(1000))
        File(dir, "b.onnx").writeBytes(ByteArray(500))
        assertEquals(1500L, OnnxInstalledSize.resolve(dir.absolutePath, 630L))
    }

    @Test
    fun `falls back to the stored size when the folder is gone or empty`() {
        assertEquals(42L, OnnxInstalledSize.resolve(File(tmp.root, "missing").absolutePath, 42L))
        assertEquals(42L, OnnxInstalledSize.resolve(tmp.newFolder("empty").absolutePath, 42L))
        assertEquals(42L, OnnxInstalledSize.resolve(null, 42L))
    }
}
