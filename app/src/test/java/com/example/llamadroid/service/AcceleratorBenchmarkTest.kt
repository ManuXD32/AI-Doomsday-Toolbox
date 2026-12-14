package com.example.llamadroid.service

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AcceleratorBenchmarkTest {
    private class MemoryBacking : HexagonBenchmarkStore.Backing {
        val values = mutableMapOf<String, String>()
        override fun read(key: String) = values[key]
        override fun write(key: String, value: String) { values[key] = value }
    }

    private lateinit var backing: MemoryBacking

    @Before
    fun setUp() {
        backing = MemoryBacking()
        HexagonBenchmarkStore.setTestHooks(backing, "SM8750|1.0")
    }

    @After
    fun tearDown() = HexagonBenchmarkStore.setTestHooks(null, null)

    // Shape taken from llama.cpp tools/llama-bench/README.md (JSON section), trimmed to the relevant fields.
    private val sample = """
        load_backend: loaded CPU backend
        [
          {"build_commit": "8cf427ff", "build_number": 5163, "backends": "CUDA",
           "model_filename": "models/Qwen2.5-7B-Instruct-Q4_K_M.gguf", "n_gpu_layers": -1,
           "n_prompt": 512, "n_gen": 0, "n_depth": 0, "avg_ns": 72135640, "stddev_ns": 1453752,
           "avg_ts": 7100.002165, "stddev_ts": 140.341520, "samples_ts": [ 6863.1, 7147.55 ]},
          {"build_commit": "8cf427ff", "build_number": 5163, "backends": "CUDA",
           "model_filename": "models/Qwen2.5-7B-Instruct-Q4_K_M.gguf", "n_gpu_layers": -1,
           "n_prompt": 0, "n_gen": 128, "n_depth": 0, "avg_ns": 1076767880, "stddev_ns": 9449585,
           "avg_ts": 118.881588, "stddev_ts": 1.041811, "samples_ts": [ 119.03, 120.178 ]}
        ]
    """.trimIndent()

    @Test
    fun parsesPromptAndGenerationSpeeds() {
        val speeds = AcceleratorBenchmarkParser.parseLlamaBenchJson(sample)
        assertNotNull(speeds)
        assertEquals(7100.002165, speeds!!.pp, 1e-6)
        assertEquals(118.881588, speeds.tg, 1e-6)
    }

    @Test
    fun rejectsOutputWithoutResults() {
        assertNull(AcceleratorBenchmarkParser.parseLlamaBenchJson("error: failed to load model"))
        assertNull(AcceleratorBenchmarkParser.parseLlamaBenchJson("[]"))
        assertNull(AcceleratorBenchmarkParser.parseLlamaBenchJson("[ {broken"))
    }

    @Test
    fun llamaBenchArgsPlaceModelOnTheRequestedDevice() {
        val hex = AcceleratorBenchmarkParser.llamaBenchArgs("/b", "/m.gguf", hexagon = true, opencl = false)
        assertEquals(listOf("-dev", "HTP0", "-ngl", "99"), hex.takeLast(4))
        assertTrue(hex.containsAll(listOf("-p", "128", "-n", "32", "-r", "2", "-o", "json")))
        val cpu = AcceleratorBenchmarkParser.llamaBenchArgs("/b", "/m.gguf", hexagon = false, opencl = false)
        assertEquals(listOf("-ngl", "0"), cpu.takeLast(2))
        assertFalse(cpu.contains("-dev"))
    }

    @Test
    fun sdArgsAddHtpBackendOnlyForHexagon() {
        val hex = AcceleratorBenchmarkParser.sdBenchArgs("/b", "/m", "/o.png", hexagon = true)
        assertTrue(hex.containsAll(listOf("-W", "512", "-H", "512", "--steps", "4", "--seed", "42")))
        assertEquals(HexagonLaunchSupport.SD_RUNTIME_BACKEND, hex[hex.indexOf("--backend") + 1])
        assertFalse(AcceleratorBenchmarkParser.sdBenchArgs("/b", "/m", "/o.png", hexagon = false).contains("--backend"))
    }

    @Test
    fun autoRuleNeedsFivePercentGenerationGainAndNoPromptRegression() {
        fun r(b: String, pp: Double, tg: Double) = LlmBackendResult(b, pp, tg)
        assertTrue(HexagonBenchmarkStore.autoPrefersHexagon(listOf(r("cpu", 50.0, 10.0), r("hexagon", 60.0, 10.6))))
        assertFalse(HexagonBenchmarkStore.autoPrefersHexagon(listOf(r("cpu", 50.0, 10.0), r("hexagon", 60.0, 10.5))))
        assertFalse(HexagonBenchmarkStore.autoPrefersHexagon(listOf(r("cpu", 50.0, 10.0), r("hexagon", 40.0, 20.0))))
        assertFalse(HexagonBenchmarkStore.autoPrefersHexagon(listOf(r("hexagon", 60.0, 20.0))))
        assertFalse(HexagonBenchmarkStore.autoPrefersHexagon(listOf(r("cpu", 50.0, 10.0))))
        // The best of the other backends is the bar.
        assertFalse(HexagonBenchmarkStore.autoPrefersHexagon(listOf(r("cpu", 50.0, 10.0), r("opencl", 70.0, 12.0), r("hexagon", 80.0, 12.5))))
    }

    @Test
    fun storePersistsPerModelAndFingerprint() {
        val key = "model.gguf:123"
        assertFalse(HexagonBenchmarkStore.autoPrefersHexagon(key))
        HexagonBenchmarkStore.recordLlm(key, LlmBackendResult("cpu", 50.0, 10.0))
        HexagonBenchmarkStore.recordLlm(key, LlmBackendResult("hexagon", 60.0, 12.0))
        assertTrue(HexagonBenchmarkStore.autoPrefersHexagon(key))
        assertEquals(2, HexagonBenchmarkStore.results(key).size)
        assertFalse(HexagonBenchmarkStore.autoPrefersHexagon("other.gguf:1"))
        // A new app version (fingerprint) starts without results.
        HexagonBenchmarkStore.setTestHooks(backing, "SM8750|1.1")
        assertFalse(HexagonBenchmarkStore.autoPrefersHexagon(key))
        HexagonBenchmarkStore.setTestHooks(backing, "SM8750|1.0")
        HexagonBenchmarkStore.recordSd(key, "hexagon", 42.5)
        assertEquals(42.5, HexagonBenchmarkStore.sdSeconds(key)["hexagon"]!!, 1e-9)
    }

    @Test
    fun corruptStoredJsonIsIgnored() {
        backing.values["llm_results"] = "not json"
        assertFalse(HexagonBenchmarkStore.autoPrefersHexagon("m:1"))
        HexagonBenchmarkStore.recordLlm("m:1", LlmBackendResult("cpu", 1.0, 1.0))
        assertEquals(1, HexagonBenchmarkStore.results("m:1").size)
    }

    @Test
    fun cpuBenchPinsThreadsOnlyWhenRequested() {
        val pinned = AcceleratorBenchmarkParser.llamaBenchArgs("b", "m", hexagon = false, opencl = false, cpuThreads = 4)
        assertEquals(listOf("-t", "4"), pinned.takeLast(2))
        val plain = AcceleratorBenchmarkParser.llamaBenchArgs("b", "m", hexagon = false, opencl = false)
        assertFalse(plain.contains("-t"))
        val gpu = AcceleratorBenchmarkParser.llamaBenchArgs("b", "m", hexagon = false, opencl = true, cpuThreads = 4)
        assertFalse(gpu.contains("-t"))
    }

    @Test
    fun detectsMissingOpenClPlatform() {
        assertTrue(AcceleratorBenchmarkParser.isOpenClUnavailable("aidoom_opencl: clGetPlatformIDs result=0 platforms=0"))
        assertTrue(AcceleratorBenchmarkParser.isOpenClUnavailable("aidoom_opencl: clGetPlatformIDs result=-1001 platforms=0"))
        assertTrue(AcceleratorBenchmarkParser.isOpenClUnavailable("ggml_opencl: platform IDs not available."))
        assertFalse(AcceleratorBenchmarkParser.isOpenClUnavailable("out of memory"))
        assertFalse(AcceleratorBenchmarkParser.isOpenClUnavailable(null))
    }

    private val phoneOpenClLines = """
        aidoom_opencl: loaded driver /vendor/lib64/libOpenCL.so
        aidoom_opencl: clGetPlatformIDs result=0 platforms=1
        ggml_opencl: selected platform: 'QUALCOMM Snapdragon(TM)'
        ggml_opencl: device: 'QUALCOMM Adreno(TM) 750 (OpenCL 3.0 Adreno(TM) 750)'
        ggml_opencl: default device: 'QUALCOMM Adreno(TM) 750 (OpenCL 3.0 Adreno(TM) 750)'
    """.trimIndent()

    @Test
    fun realPhoneOpenClLinesAreNotUnavailable() {
        assertFalse(AcceleratorBenchmarkParser.isOpenClUnavailable(phoneOpenClLines))
        assertFalse(AcceleratorBenchmarkParser.isOpenClUnavailable("aidoom_opencl: clGetPlatformIDs result=0 platforms=1"))
        assertTrue(AcceleratorBenchmarkParser.hasOpenClDevice(phoneOpenClLines))
        assertTrue(AcceleratorDiagnostics.crashedAfterInit(phoneOpenClLines, ""))
        assertFalse(AcceleratorDiagnostics.crashedAfterInit("out of memory", ""))
    }

    @Test
    fun describesExitAndKeepsTail() {
        assertEquals("Exit code 139 (SIGSEGV)", AcceleratorDiagnostics.describeExit(139))
        assertEquals("Exit code 134 (SIGABRT)", AcceleratorDiagnostics.describeExit(134))
        assertEquals("Exit code 1", AcceleratorDiagnostics.describeExit(1))
        val out = (1..40).joinToString("\n") { "line $it" }
        val details = AcceleratorDiagnostics.details(out, "", 139)!!
        assertTrue(details.startsWith("Exit code 139 (SIGSEGV)"))
        assertTrue(details.contains("line 40") && details.contains("line 21") && !details.contains("line 20\n"))
        assertTrue(AcceleratorDiagnostics.details("x".repeat(500) + "\n" + "y", "", 1)!!.length <= 3_000)
    }
}
