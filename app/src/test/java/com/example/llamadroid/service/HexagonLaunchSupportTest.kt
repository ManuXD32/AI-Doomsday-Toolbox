package com.example.llamadroid.service

import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.data.binary.BinaryAvailability
import com.example.llamadroid.data.binary.BinaryRepository
import com.example.llamadroid.data.binary.EffectiveKvBackend
import com.example.llamadroid.data.binary.EffectiveLlamaBinary
import com.example.llamadroid.data.binary.InstalledNativeModules
import com.example.llamadroid.data.binary.RequestedKvBackend
import com.example.llamadroid.data.binary.RequestedLlamaBinary
import com.example.llamadroid.util.DeviceAcceleration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HexagonLaunchSupportTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val llamaHexagon = "/native/libllama_server_snapdragon_hexagon.so"

    @Test
    fun `SoC maps to the HTP arch and unsupported SoCs map to null`() {
        assertEquals("v73", DeviceAcceleration.hexagonHtpArch(setOf("sm8550")))
        assertEquals("v75", DeviceAcceleration.hexagonHtpArch(setOf("sm8650")))
        assertEquals("v79", DeviceAcceleration.hexagonHtpArch(setOf("sm8750")))
        assertEquals("v81", DeviceAcceleration.hexagonHtpArch(setOf("sm8850")))
        assertNull(DeviceAcceleration.hexagonHtpArch(setOf("sm8450")))
        assertNull(DeviceAcceleration.hexagonHtpArch(emptySet()))
    }

    @Test
    fun `only explicit hexagon selections normalize to hexagon and legacy aliases stay automatic`() {
        listOf(SettingsRepository.NATIVE_BINARY_LLM_HEXAGON, "snapdragon_hexagon", "libllama_server_snapdragon_hexagon.so").forEach {
            assertEquals(it, SettingsRepository.NATIVE_BINARY_LLM_HEXAGON, SettingsRepository.normalizeLlmNativeBinarySelection(it))
        }
        listOf(SettingsRepository.NATIVE_BINARY_SD_HEXAGON, "snapdragon_hexagon", "libsd_snapdragon_hexagon.so").forEach {
            assertEquals(it, SettingsRepository.NATIVE_BINARY_SD_HEXAGON, SettingsRepository.normalizeStableDiffusionNativeBinarySelection(it))
        }
        // Old "npu"/"hexagon" values predate the experimental engine and must not silently enable it.
        listOf("hexagon", "htp", "npu", "NPU", "qnn", "dsp").forEach {
            assertEquals(it, SettingsRepository.NATIVE_BINARY_AUTO, SettingsRepository.normalizeLlmNativeBinarySelection(it))
            assertEquals(it, SettingsRepository.NATIVE_BINARY_AUTO, SettingsRepository.normalizeStableDiffusionNativeBinarySelection(it))
        }
        assertEquals(RequestedLlamaBinary.AUTO, RequestedLlamaBinary.fromPreference("npu"))
        assertEquals(RequestedLlamaBinary.HEXAGON, RequestedLlamaBinary.fromPreference(SettingsRepository.NATIVE_BINARY_LLM_HEXAGON))
    }

    @Test
    fun `explicit hexagon resolves when usable and falls back to CPU otherwise`() {
        val usable = modules(hexagon = availability(true))
        assertEquals(EffectiveLlamaBinary.HEXAGON, BinaryRepository.resolveLlamaBinary(RequestedLlamaBinary.HEXAGON, usable).effective)
        val missing = BinaryRepository.resolveLlamaBinary(RequestedLlamaBinary.HEXAGON, modules())
        assertEquals(EffectiveLlamaBinary.CPU_BASELINE, missing.effective)
        assertTrue(missing.fallbackUsed)
        assertEquals(EffectiveKvBackend.HEXAGON, BinaryRepository.resolveKvBackend(RequestedKvBackend.AUTO, EffectiveLlamaBinary.HEXAGON))
    }

    @Test
    fun `automatic never picks hexagon unless the benchmark preference is set`() {
        val installed = modules(hexagon = availability(true))
        assertEquals(EffectiveLlamaBinary.CPU_BASELINE, BinaryRepository.resolveLlamaBinary(RequestedLlamaBinary.AUTO, installed).effective)
        assertEquals(
            EffectiveLlamaBinary.HEXAGON,
            BinaryRepository.resolveLlamaBinary(RequestedLlamaBinary.AUTO, installed, preferHexagonInAuto = true).effective
        )
        assertEquals(
            EffectiveLlamaBinary.CPU_BASELINE,
            BinaryRepository.resolveLlamaBinary(RequestedLlamaBinary.AUTO, modules(), preferHexagonInAuto = true).effective
        )
        assertFalse(HexagonBenchmarkStore.autoPrefersHexagon("model.gguf:1"))
    }

    @Test
    fun `llama launch uses HTP0 with 99 layers and no opencl flags`() {
        val args = ProcessController().getCommand(
            llamaHexagon,
            LlamaConfig(modelPath = "/models/main.gguf", openClCpuTargetGpuDraft = true)
        )
        assertArg(args, "--device", "HTP0")
        assertArg(args, "-ngl", "99")
        assertFalse(args.contains("999"))
        assertFalse(args.contains("GPUOpenCL"))
        assertFalse(args.contains("--no-spec-draft-backend-sampling"))
    }

    @Test
    fun `custom device and layer flags are not duplicated`() {
        val flags = listOf("--device", "none", "-ngl", "10")
        assertEquals(emptyList<String>(), HexagonLaunchSupport.llamaPlacementArgs(flags))
        assertEquals(listOf("--device", "HTP0", "-ngl", "99"), HexagonLaunchSupport.llamaPlacementArgs(emptyList()))
    }

    @Test
    fun `accelerator draft placement targets HTP0 on hexagon and GPUOpenCL on opencl`() {
        fun draftArgs(binary: String) = ProcessController().getCommand(
            binary,
            LlamaConfig(
                modelPath = "/models/main.gguf",
                speculativeMode = LlamaSpeculativeMode.DRAFT_SIMPLE,
                draftModelPath = "/models/draft.gguf",
                draftDeviceMode = LlamaDraftDeviceMode.ACCELERATOR.value
            )
        )
        assertArg(draftArgs(llamaHexagon), "--device-draft", "HTP0")
        assertArg(draftArgs("/native/libllama_server_snapdragon_opencl.so"), "--device-draft", "GPUOpenCL")
    }

    @Test
    fun `opencl binary keeps the 999 layer default`() {
        val args = ProcessController().getCommand("/native/libllama_server_snapdragon_opencl.so", LlamaConfig(modelPath = "/m.gguf"))
        assertArg(args, "-ngl", "999")
        assertFalse(args.contains("HTP0"))
    }

    @Test
    fun `environment points ADSP and libhtp dir at the skel dir`() {
        val env = HexagonLaunchSupport.environmentFor("/data/app/lib")
        assertEquals("/data/app/lib;/vendor/dsp/cdsp;/vendor/lib/rfsa/adsp;/system/lib/rfsa/adsp;/dsp", env["ADSP_LIBRARY_PATH"])
        assertEquals("/data/app/lib", env["GGML_HEXAGON_LIBHTP_DIR"])
    }

    @Test
    fun `applyEnvironment ignores non hexagon binaries and clears the backend path`() {
        val env = mutableMapOf("GGML_BACKEND_PATH" to "/x")
        assertFalse(HexagonLaunchSupport.applyEnvironment(env, File("/native/libllama_server_baseline.so"), tmp.root))
        assertEquals("/x", env["GGML_BACKEND_PATH"])

        val nativeDir = tmp.newFolder("native")
        val binary = File(nativeDir, "libllama_server_snapdragon_hexagon.so").apply { writeText("bin") }
        assertTrue(HexagonLaunchSupport.applyEnvironment(env, binary, tmp.root))
        assertFalse(env.containsKey("GGML_BACKEND_PATH"))
        assertEquals(nativeDir.absolutePath, env["GGML_HEXAGON_LIBHTP_DIR"])
    }

    @Test
    fun `sd skels are staged under canonical names and restaged only when changed`() {
        val nativeDir = tmp.newFolder("sdnative")
        val binary = File(nativeDir, "libsd_snapdragon_hexagon.so").apply { writeText("sd") }
        File(nativeDir, "libsdhtp-v75.so").writeText("skel75")
        File(nativeDir, "libsdhtp-v79.so").writeText("skel79!")
        val env = mutableMapOf<String, String>()
        val files = tmp.newFolder("files")

        assertTrue(HexagonLaunchSupport.applyEnvironment(env, binary, files))
        val stage = File(files, "hexagon/sd")
        assertEquals(stage.absolutePath, env["GGML_HEXAGON_LIBHTP_DIR"])
        assertTrue(env.getValue("ADSP_LIBRARY_PATH").startsWith(stage.absolutePath + ";"))
        assertEquals("skel75", File(stage, "libggml-htp-v75.so").readText())
        assertEquals("skel79!", File(stage, "libggml-htp-v79.so").readText())

        val staged = File(stage, "libggml-htp-v75.so")
        val mtime = staged.lastModified()
        staged.setLastModified(mtime - 5_000) // differs from source: must be copied again
        HexagonLaunchSupport.stageSdSkels(nativeDir, stage)
        assertEquals(File(nativeDir, "libsdhtp-v75.so").lastModified(), staged.lastModified())
    }

    @Test
    fun `sd hexagon uses the htp0 diffusion backend while opencl names are untouched`() {
        assertEquals(
            "te=cpu,diffusion=htp0,vae=htp0",
            effectiveSdRuntimeBackendModeForBinary(File("/n/libsd_snapdragon_hexagon.so"), "auto")
        )
        assertEquals(
            "te=cpu,diffusion=opencl,vae=opencl",
            effectiveSdRuntimeBackendModeForBinary(File("/n/libsd_snapdragon_opencl.so"), "auto")
        )
        assertTrue(DeviceAcceleration.isAcceleratorBinary(File("/n/libsd_snapdragon_hexagon.so")))
    }

    private fun assertArg(args: List<String>, flag: String, expected: String) {
        val i = args.indexOf(flag)
        assertTrue("$flag missing from ${args.joinToString(" ")}", i >= 0 && i + 1 < args.size)
        assertEquals(expected, args[i + 1])
    }

    private fun availability(usable: Boolean) = BinaryAvailability(
        installed = usable, hardwareCompatible = usable, complete = usable, abiCompatible = usable
    )

    private fun modules(hexagon: BinaryAvailability = availability(false)) = InstalledNativeModules(
        baseline = availability(true),
        dotprod = availability(false),
        armv9 = availability(false),
        i8mm = availability(false),
        opencl = availability(false),
        vulkan = availability(false),
        hexagon = hexagon
    )
}
