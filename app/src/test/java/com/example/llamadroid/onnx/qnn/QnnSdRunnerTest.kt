package com.example.llamadroid.onnx.qnn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import kotlin.io.path.createTempDirectory

class QnnSdRunnerTest {
    private val paths = QnnRunnerPaths(
        executable = File("/lib/libsd_qnn.so"),
        modelDir = File("/m"),
        tokenizerDir = File("/m/tokenizer"),
        runtimeDir = File("/lib"),
        skelDir = File("/skel")
    )

    @Test
    fun `arguments follow the runner contract`() {
        val args = QnnRunnerProtocol.buildArguments(
            paths,
            QnnSdOptions("a cat", "blurry", steps = 99, cfgScale = 7.5f, seed = 42L, sampler = QnnSampler.EULER_A),
            "/out.png"
        )
        assertEquals("/lib/libsd_qnn.so", args[0])
        fun value(flag: String) = args[args.indexOf(flag) + 1]
        assertEquals("/m", value("--model-dir"))
        assertEquals("/m/tokenizer", value("--tokenizer-dir"))
        assertEquals("/lib", value("--runtime-dir"))
        assertEquals("/skel", value("--skel-dir"))
        assertEquals("v75", value("--htp-arch"))
        assertEquals("a cat", value("--prompt"))
        assertEquals("blurry", value("--negative-prompt"))
        assertEquals("50", value("--steps")) // clamped to the contract maximum
        assertEquals("7.50", value("--cfg"))
        assertEquals("42", value("--seed"))
        assertEquals("euler_a", value("--sampler"))
        assertEquals("/out.png", value("--output"))
    }

    @Test
    fun `stdout lines parse into events`() {
        assertEquals(QnnRunnerEvent.Seed(123L), QnnRunnerProtocol.parseLine("SEED 123"))
        assertEquals(
            QnnRunnerEvent.Progress(QnnPhase.DENOISE, 3, 20, 4500L),
            QnnRunnerProtocol.parseLine("PROGRESS denoise 3 20 4500")
        )
        assertEquals(QnnRunnerEvent.Done("/data/a b.png"), QnnRunnerProtocol.parseLine("DONE /data/a b.png"))
        assertNull(QnnRunnerProtocol.parseLine("PROGRESS bogus 1 2 3"))
        assertNull(QnnRunnerProtocol.parseLine("hello"))
        assertNull(QnnRunnerProtocol.parseLine("SEED abc"))
    }

    @Test
    fun `progress maps to a monotonic overall fraction`() {
        val fractions = listOf(
            QnnRunnerProtocol.overallFraction(QnnPhase.ENCODE, 1, 1),
            QnnRunnerProtocol.overallFraction(QnnPhase.DENOISE, 0, 20),
            QnnRunnerProtocol.overallFraction(QnnPhase.DENOISE, 10, 20),
            QnnRunnerProtocol.overallFraction(QnnPhase.DENOISE, 20, 20),
            QnnRunnerProtocol.overallFraction(QnnPhase.DECODE, 1, 1)
        )
        assertEquals(fractions.sorted(), fractions)
        assertEquals(1f, fractions.last(), 0.0001f)
        assertEquals(0f, QnnRunnerProtocol.overallFraction(QnnPhase.DENOISE, 5, 0) - 0.05f, 0.0001f)
    }

    @Test
    fun `exit codes map to failures`() {
        assertEquals(QnnFailure.BAD_ARGUMENTS, QnnRunnerProtocol.failureForExitCode(2))
        assertEquals(QnnFailure.RUNTIME_LOAD, QnnRunnerProtocol.failureForExitCode(3))
        assertEquals(QnnFailure.MODEL_LOAD, QnnRunnerProtocol.failureForExitCode(4))
        assertEquals(QnnFailure.INFERENCE, QnnRunnerProtocol.failureForExitCode(5))
        assertEquals(QnnFailure.OUTPUT_WRITE, QnnRunnerProtocol.failureForExitCode(6))
        assertEquals(QnnFailure.UNKNOWN, QnnRunnerProtocol.failureForExitCode(139))
    }

    @Test
    fun `stderr error message is extracted`() {
        val lines = listOf("noise", "ERROR 3 cannot open libQnnHtp.so")
        assertEquals("cannot open libQnnHtp.so", QnnRunnerProtocol.parseErrorMessage(lines))
        assertNull(QnnRunnerProtocol.parseErrorMessage(listOf("noise")))
    }

    @Test
    fun `dsp and library paths include the vendor defaults`() {
        val dsp = QnnRunnerProtocol.dspLibraryPath(File("/skel"))
        assertTrue(dsp.startsWith("/skel;/vendor/dsp/cdsp"))
        assertTrue(QnnRunnerProtocol.libraryPath(File("/lib")).contains("/vendor/lib64"))
    }

    @Test
    fun `model validation requires exact sizes and tokenizer files`() {
        val root = createTempDirectory("qnn").toFile()
        try {
            assertFalse(QnnBundleValidator.validateModels(root).isValid)
            QnnSd15Bundle.modelFiles.forEach { RandomAccessFile(File(root, it.relativePath), "rw").use { f -> f.setLength(it.sizeBytes) } }
            assertTrue(QnnBundleValidator.validateModels(root).isValid)
            RandomAccessFile(File(root, "unet.bin"), "rw").use { it.setLength(10) }
            assertEquals(listOf("unet.bin"), QnnBundleValidator.validateModels(root).missingPaths)
            assertFalse(QnnBundleValidator.tokenizerReady(root))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `runtime dir is arch specific`() {
        val dir = createTempDirectory("qnnarch").toFile()
        try {
            (listOf(QnnNativeLibs.RUNNER, QnnNativeLibs.skelName("v79")) + QnnNativeLibs.runtimeLibsFor("v79")).forEach { File(dir, it).writeText("x") }
            assertNull(QnnNativeLibs.findRuntimeDir(listOf(dir), "v75"))
            assertEquals(dir, QnnNativeLibs.findRuntimeDir(listOf(dir), "v79"))
            assertEquals("libQnnHtpV79Stub.so", QnnNativeLibs.stubName("v79"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `runtime dir needs runner skel and runtime libs`() {
        val dir = createTempDirectory("qnnlibs").toFile()
        try {
            assertNull(QnnNativeLibs.findRuntimeDir(listOf(dir)))
            (listOf(QnnNativeLibs.RUNNER, QnnNativeLibs.SKEL) + QnnNativeLibs.runtimeLibs).forEach { File(dir, it).writeText("x") }
            assertEquals(dir, QnnNativeLibs.findRuntimeDir(listOf(File("/nonexistent"), dir)))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `skel staging copies once and skips unchanged files`() {
        val root = createTempDirectory("qnnskel").toFile()
        try {
            val src = File(root, "libQnnHtpV75Skel.so").apply { writeText("skel"); setLastModified(1_700_000_000_000L) }
            val dest = File(root, "dest")
            QnnSkelStager.stage(src, dest)
            val staged = File(dest, src.name)
            assertEquals("skel", staged.readText())
            staged.setLastModified(1_700_000_000_000L)
            val before = staged.lastModified()
            QnnSkelStager.stage(src, dest)
            assertEquals(before, staged.lastModified())
            src.writeText("skel2")
            QnnSkelStager.stage(src, dest)
            assertEquals("skel2", staged.readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `service config round trips the NPU request`() {
        val request = QnnGenerationRequest(
            modelDir = File("/m"),
            modelName = "SD1.5 NPU",
            options = QnnSdOptions("cat", "bad", 12, 6f, 7L, QnnSampler.EULER),
            outputFile = File("/o.png"),
            easyMode = true
        )
        val config = request.toOnnxConfig()
        assertEquals(QnnSampler.EULER.name, config.qnnSampler)
        assertEquals(request, config.toQnnRequest())
    }

    @Test
    fun `catalog archive hash is enforced before extraction`() {
        val dir = createTempDirectory("qnnzip").toFile()
        try {
            val bad = File(dir, "sdai__$QNN_SD15_BUNDLE_ID.zip").apply { writeText("not the model") }
            val failure = runCatching { com.example.llamadroid.onnx.OnnxImportSupport.verifyCatalogArchiveSha256(bad) }
            assertTrue(failure.exceptionOrNull() is IllegalStateException)
            // Entries without a pinned hash are not checked.
            com.example.llamadroid.onnx.OnnxImportSupport.verifyCatalogArchiveSha256(File(dir, "custom.zip").apply { writeText("x") })
        } finally {
            dir.deleteRecursively()
        }
    }
}
