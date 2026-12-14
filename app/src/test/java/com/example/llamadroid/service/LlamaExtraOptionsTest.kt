package com.example.llamadroid.service

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LlamaExtraOptionsTest {
    private val hexagon = "/native/libllama_server_snapdragon_hexagon.so"
    private val cpu = "/native/libllama_server.so"

    @Test
    fun `legacy file access values normalize to normal`() {
        for (legacy in listOf("auto", "default", "", "  ", "bogus", null)) {
            assertEquals(legacy.toString(), "normal", LlamaMoeOptions.normalizeAdvice(legacy))
            assertEquals("normal", LlamaMoeOptions(mmapAdvice = legacy ?: "").normalized().mmapAdvice)
        }
        assertEquals("random", LlamaMoeOptions.normalizeAdvice("random"))
        assertEquals("upstream", LlamaMoeOptions.normalizeAdvice("upstream"))
        assertEquals("normal", LlamaMoeOptions().mmapAdvice)
    }

    @Test
    fun `file access env per value`() {
        assertEquals(mapOf("LLAMA_MMAP_ADVICE" to "normal"), LlamaChildEnv.envFor(LlamaMoeOptions(mmapAdvice = "auto")))
        assertEquals(mapOf("LLAMA_MMAP_ADVICE" to "random"), LlamaChildEnv.envFor(LlamaMoeOptions(mmapAdvice = "random")))
        assertEquals(emptyMap<String, String>(), LlamaChildEnv.envFor(LlamaMoeOptions(mmapAdvice = "upstream")))
    }

    @Test
    fun `NDEV env only above one session`() {
        val up = LlamaMoeOptions(mmapAdvice = "upstream")
        assertEquals(emptyMap<String, String>(), LlamaChildEnv.envFor(up, 1))
        assertEquals(mapOf("GGML_HEXAGON_DEVICES" to "2"), LlamaChildEnv.envFor(up, 2))
        assertEquals(mapOf("GGML_HEXAGON_DEVICES" to "4"), LlamaChildEnv.envFor(up, 9))
        val env = mutableMapOf("GGML_HEXAGON_DEVICES" to "3")
        LlamaChildEnv.applyTo(env, LlamaChildEnv.envFor(up, 1))
        assertTrue(env.isEmpty())
    }

    @Test
    fun `device list for npu sessions and custom precedence`() {
        assertEquals(listOf("--device", "HTP0", "-ngl", "99"), HexagonLaunchSupport.llamaPlacementArgs(emptyList()))
        assertEquals(listOf("--device", "HTP0,HTP1", "-ngl", "99"), HexagonLaunchSupport.llamaPlacementArgs(emptyList(), 2))
        assertEquals(listOf("--device", "HTP0,HTP1,HTP2,HTP3", "-ngl", "99"), HexagonLaunchSupport.llamaPlacementArgs(emptyList(), 4))
        for (custom in listOf(listOf("--device", "none"), listOf("-dev", "none"), listOf("--device=none"), listOf("-dev=none"))) {
            assertEquals(listOf("-ngl", "99"), HexagonLaunchSupport.llamaPlacementArgs(custom, 3))
        }
        val argv = ProcessController().getCommand(hexagon, LlamaConfig(modelPath = "/m.gguf", extra = LlamaExtraOptions(npuSessions = 2)))
        assertEquals("HTP0,HTP1", argv[argv.indexOf("--device") + 1])
    }

    @Test
    fun `extra args emission`() {
        assertEquals(emptyList<String>(), LlamaExtraArgs.args(LlamaExtraOptions(), emptyList()))
        assertEquals(
            listOf("-lv", "3", "--no-warmup", "--fit", "off"),
            LlamaExtraArgs.args(LlamaExtraOptions(3, true, "off"), emptyList())
        )
        assertEquals(listOf("--fit", "on"), LlamaExtraArgs.args(LlamaExtraOptions(fitMode = "on"), emptyList()))
        assertEquals(emptyList<String>(), LlamaExtraArgs.args(LlamaExtraOptions(skipWarmup = false, logLevel = 9, fitMode = "x"), emptyList()))
        assertEquals(listOf("-lv", "0"), LlamaExtraArgs.args(LlamaExtraOptions(logLevel = 0), emptyList()))
    }

    @Test
    fun `custom flags win over typed extras`() {
        val all = LlamaExtraOptions(2, true, "on")
        for (flag in listOf("-lv", "--verbosity", "--log-verbosity")) {
            assertFalse(LlamaExtraArgs.args(all, listOf(flag, "1")).contains("-lv"))
            assertFalse(LlamaExtraArgs.args(all, listOf("$flag=1")).contains("-lv"))
        }
        assertFalse(LlamaExtraArgs.args(all, listOf("--warmup")).contains("--no-warmup"))
        assertFalse(LlamaExtraArgs.args(all, listOf("--no-warmup")).contains("--no-warmup"))
        assertFalse(LlamaExtraArgs.args(all, listOf("--fit=off")).contains("--fit"))
        assertFalse(LlamaExtraArgs.args(all, listOf("-fit", "off")).contains("--fit"))
    }

    @Test
    fun `fit detection in raw custom flags`() {
        assertTrue(LlamaExtraArgs.customFlagsContainFit("--temp 0.5 --fit off"))
        assertTrue(LlamaExtraArgs.customFlagsContainFit("--fit=on"))
        assertTrue(LlamaExtraArgs.customFlagsContainFit("-fit on"))
        assertFalse(LlamaExtraArgs.customFlagsContainFit("--fit-target 512"))
        assertFalse(LlamaExtraArgs.customFlagsContainFit(null))
    }

    @Test
    fun `typed extras are local only and emitted for local launches`() {
        val extra = LlamaExtraOptions(logLevel = 2, skipWarmup = true, fitMode = "off")
        val local = ProcessController().getCommand(cpu, LlamaConfig(modelPath = "/m.gguf", extra = extra))
        assertEquals("2", local[local.indexOf("-lv") + 1])
        assertTrue(local.contains("--no-warmup"))
        assertEquals("off", local[local.indexOf("--fit") + 1])
        val rpc = ProcessController().getCommand(cpu, LlamaConfig(modelPath = "/m.gguf", rpcWorkers = listOf("10.0.0.2:50052"), extra = extra))
        assertFalse(rpc.contains("-lv"))
        assertFalse(rpc.contains("--no-warmup"))
    }

    @Test
    fun `old profile json decodes to unchanged argv except file access`() {
        val json = JsonParser.parseString("""{"modelPath":"/m.gguf","mmapAdvice":"default","contextSize":4096}""").asJsonObject
        val profile = requireNotNull(LlamaServerLaunchProfile.decode(json.toString()))
        assertEquals(LlamaExtraOptions(), profile.extraOptions())
        assertEquals("normal", profile.moeOptions().mmapAdvice)
        val withNew = ProcessController().getCommand(cpu, profile.toLlamaConfig())
        val baseline = ProcessController().getCommand(cpu, profile.toLlamaConfig().copy(extra = LlamaExtraOptions()))
        assertEquals(baseline, withNew)
        assertFalse(withNew.contains("-lv") || withNew.contains("--no-warmup") || withNew.contains("--fit"))
        assertEquals(1, profile.npuSessions)
    }
}
