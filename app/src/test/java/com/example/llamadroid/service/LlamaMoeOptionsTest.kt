package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LlamaMoeOptionsTest {
    private fun args(
        o: LlamaMoeOptions,
        mode: LlamaLoadMode = LlamaLoadMode.MMAP,
        custom: List<String> = emptyList()
    ) = LlamaMoeOptions.buildArgs(o, mode, custom)

    @Test
    fun `defaults emit nothing`() {
        assertEquals(emptyList<String>(), args(LlamaMoeOptions()))
    }

    @Test
    fun `expert placement flags`() {
        assertEquals(listOf("--cpu-moe"), args(LlamaMoeOptions(moeCpuMode = "all")))
        assertEquals(
            listOf("--n-cpu-moe", "12"),
            args(LlamaMoeOptions(moeCpuMode = "layers", moeCpuLayers = 12))
        )
        assertEquals(emptyList<String>(), args(LlamaMoeOptions(moeCpuMode = "layers", moeCpuLayers = 0)))
        assertEquals(
            listOf("--n-cpu-moe", "512"),
            args(LlamaMoeOptions(moeCpuMode = "layers", moeCpuLayers = 9999))
        )
    }

    @Test
    fun `cache and share flags are clamped`() {
        assertEquals(
            listOf("--moe-cache-mib", "2048", "--moe-cache-cpu-share", "0.25"),
            args(LlamaMoeOptions(moeCacheMib = 2048, moeCacheCpuShare = 0.25f))
        )
        assertEquals(listOf("--moe-cache-mib", "65536"), args(LlamaMoeOptions(moeCacheMib = 1_000_000)))
        assertEquals(
            listOf("--moe-cache-mib", "64", "--moe-cache-cpu-share", "1.00"),
            args(LlamaMoeOptions(moeCacheMib = 64, moeCacheCpuShare = 5f))
        )
        // A share without a cache is meaningless, and the CPU engine never gets cache flags.
        assertEquals(emptyList<String>(), args(LlamaMoeOptions(moeCacheCpuShare = 0.5f)))
        assertEquals(
            listOf("--cpu-moe"),
            LlamaMoeOptions.buildArgs(
                LlamaMoeOptions(moeCpuMode = "all", moeCacheMib = 512, moeCacheCpuShare = 0.5f),
                LlamaLoadMode.MMAP,
                emptyList(),
                acceleratorEngine = false
            )
        )
        assertEquals(emptyList<String>(), args(LlamaMoeOptions(moeCacheMib = -3)))
    }

    @Test
    fun `lazy mode needs an mmap capable load mode`() {
        val on = LlamaMoeOptions(lazyMode = "on")
        assertEquals(listOf("--lazy-mode", "on"), args(on, LlamaLoadMode.MMAP))
        assertEquals(listOf("--lazy-mode", "on"), args(on, LlamaLoadMode.AUTO))
        assertEquals(emptyList<String>(), args(on, LlamaLoadMode.NONE))
        assertTrue(LlamaMoeOptions.lazyBlockedByLoadMode(on, LlamaLoadMode.DIO))
        assertFalse(LlamaMoeOptions.lazyBlockedByLoadMode(on, LlamaLoadMode.MMAP))
        assertEquals(emptyList<String>(), args(LlamaMoeOptions(lazyMode = "auto"), LlamaLoadMode.NONE))
        // off never needs mmap
        assertEquals(listOf("--lazy-mode", "off"), args(LlamaMoeOptions(lazyMode = "off"), LlamaLoadMode.NONE))
        assertEquals(emptyList<String>(), args(LlamaMoeOptions(lazyMode = "default"), LlamaLoadMode.MMAP))
    }

    @Test
    fun `custom flags take precedence`() {
        val all = LlamaMoeOptions(
            moeCpuMode = "all", moeCacheMib = 100, moeCacheCpuShare = 0.5f, lazyMode = "on"
        )
        assertEquals(
            emptyList<String>(),
            args(all, custom = listOf("-ncmoe", "3", "--moe-cache-mib=64", "--moe-cache-cpu-share", "0.1", "-lzm", "off"))
        )
        assertEquals(
            listOf("--moe-cache-mib", "100", "--moe-cache-cpu-share", "0.50", "--lazy-mode", "on"),
            args(all, custom = listOf("--cpu-moe"))
        )
    }

    @Test
    fun `profile json round trip and old json defaults`() {
        val profile = LlamaServerLaunchProfile(
            modelPath = "/m.gguf",
            moeCpuMode = "layers", moeCpuLayers = 7, moeCacheMib = 512,
            moeCacheCpuShare = 0.4f, lazyMode = "on"
        )
        val decoded = LlamaServerLaunchProfile.decode(LlamaServerLaunchProfile.encode(profile))!!
        assertEquals(profile.moeOptions(), decoded.moeOptions())
        assertEquals(LlamaMoeOptions("layers", 7, 512, 0.4f, "on"), decoded.toLlamaConfig().moe)

        val old = LlamaServerLaunchProfile.decode("""{"modelPath":"/old.gguf","schemaVersion":6}""")!!
        assertEquals(LlamaMoeOptions(), old.moeOptions())
        assertEquals(LlamaMoeOptions(), old.toLlamaConfig().moe)
    }

    @Test
    fun `dflash2 mode is a draft model mode with its own flag`() {
        assertTrue(LlamaSpeculativeMode.DRAFT_DFLASH2.requiresDraftModel)
        assertTrue(LlamaSpeculativeMode.DRAFT_DFLASH2.isDflash)
        assertEquals(LlamaSpeculativeMode.DRAFT_DFLASH2, LlamaSpeculativeMode.fromFlagValue("draft-dflash2"))
        assertEquals(LlamaSpeculativeMode.DRAFT_DFLASH, LlamaSpeculativeMode.fromFlagValue("draft-dflash"))
    }

    @Test
    fun `dense model and cpu engine drop the cache flags only`() {
        val o = LlamaMoeOptions(
            moeCpuMode = "all", moeCacheMib = 512, moeCacheCpuShare = 0.5f, lazyMode = "on"
        )
        val dense = LlamaMoeOptions.buildArgs(o, LlamaLoadMode.MMAP, emptyList(), moeModel = false)
        assertEquals(listOf("--cpu-moe", "--lazy-mode", "on"), dense)
        val cpu = LlamaMoeOptions.buildArgs(o, LlamaLoadMode.MMAP, emptyList(), acceleratorEngine = false)
        assertEquals(dense, cpu)
        assertTrue(LlamaMoeOptions.buildArgs(o, LlamaLoadMode.MMAP, emptyList()).contains("--moe-cache-mib"))
    }

    @Test
    fun `engram table emits ple and custom flags win`() {
        val o = LlamaMoeOptions(engramTablePath = " /m/engram/table.gguf_file ")
        assertEquals(listOf("--ple", "/m/engram/table.gguf_file"), args(o))
        assertEquals(emptyList<String>(), args(o, custom = listOf("--ple", "/x.gguf")))
        assertEquals(emptyList<String>(), args(o, custom = listOf("--shard=/x.gguf")))
        assertEquals(null, LlamaMoeOptions(engramTablePath = "  ").normalized().engramTablePath)
        assertEquals(
            listOf("--lazy-mode", "on", "--ple", "/t.gguf"),
            args(LlamaMoeOptions(lazyMode = "on", engramTablePath = "/t.gguf"))
        )
    }

    @Test
    fun `engram path survives profile round trip`() {
        val profile = LlamaServerLaunchProfile(modelPath = "/m.gguf", engramTablePath = "/t.gguf")
        val decoded = LlamaServerLaunchProfile.decode(LlamaServerLaunchProfile.encode(profile))!!
        assertEquals("/t.gguf", decoded.moeOptions().engramTablePath)
        assertEquals("/t.gguf", decoded.toLlamaConfig().moe.engramTablePath)
    }
}

class LlamaMoeR41FlagsTest {
    private fun args(
        o: LlamaMoeOptions,
        custom: List<String> = emptyList(),
        cpu: Long? = null,
        avail: Long? = null
    ) = LlamaMoeOptions.buildArgs(o, LlamaLoadMode.MMAP, custom, cpuResidentBytes = cpu, memAvailableBytes = avail)

    @Test
    fun `repack flags and auto decision`() {
        assertEquals(listOf("--repack"), args(LlamaMoeOptions(repackMode = "on")))
        assertEquals(listOf("--no-repack"), args(LlamaMoeOptions(repackMode = "off")))
        assertEquals(emptyList<String>(), args(LlamaMoeOptions()))
        assertEquals(emptyList<String>(), args(LlamaMoeOptions(), cpu = 10, avail = 20))
        assertEquals(listOf("--no-repack"), args(LlamaMoeOptions(), cpu = 30, avail = 20))
        assertEquals(emptyList<String>(), args(LlamaMoeOptions(), cpu = 30, avail = null))
        assertEquals(listOf("--repack"), args(LlamaMoeOptions(repackMode = "on"), cpu = 30, avail = 20))
        assertTrue(LlamaMoeOptions.autoRepackDisables(21, 20))
        assertFalse(LlamaMoeOptions.autoRepackDisables(20, 20))
    }

    @Test
    fun `custom flags win over repack`() {
        assertEquals(emptyList<String>(), args(LlamaMoeOptions(repackMode = "on"), custom = listOf("--no-repack")))
        assertEquals(emptyList<String>(), args(LlamaMoeOptions(), custom = listOf("--repack"), cpu = 30, avail = 20))
    }

    @Test
    fun `child env emission`() {
        assertEquals(mapOf("LLAMA_MMAP_ADVICE" to "normal"), LlamaChildEnv.envFor(LlamaMoeOptions()))
        assertEquals(emptyMap<String, String>(), LlamaChildEnv.envFor(LlamaMoeOptions(mmapAdvice = "upstream")))
        assertEquals(
            mapOf("LLAMA_MMAP_ADVICE" to "random"),
            LlamaChildEnv.envFor(LlamaMoeOptions(mmapAdvice = "random"))
        )
        assertEquals(
            mapOf("LLAMA_MMAP_ADVICE" to "normal"),
            LlamaChildEnv.envFor(LlamaMoeOptions(mmapAdvice = "normal"))
        )
        assertEquals(
            mapOf("LLAMA_MMAP_ADVICE" to "normal"),
            LlamaChildEnv.envFor(LlamaMoeOptions(mmapAdvice = "bogus"))
        )
        // direct I/O only with the cache active
        assertEquals(emptyMap<String, String>(), LlamaChildEnv.envFor(LlamaMoeOptions(mmapAdvice = "upstream", cacheDirectIo = "on")))
        assertEquals(
            mapOf("LLAMA_MOE_CACHE_DIRECT_IO" to "1"),
            LlamaChildEnv.envFor(LlamaMoeOptions(mmapAdvice = "upstream", moeCacheMib = 512, cacheDirectIo = "on"))
        )
        assertEquals(
            mapOf("LLAMA_MOE_CACHE_DIRECT_IO" to "0"),
            LlamaChildEnv.envFor(LlamaMoeOptions(mmapAdvice = "upstream", moeCacheMib = 512, cacheDirectIo = "off"))
        )
        assertEquals(emptyMap<String, String>(), LlamaChildEnv.envFor(LlamaMoeOptions(mmapAdvice = "upstream", moeCacheMib = 512)))
        assertEquals(
            mapOf("GGML_HEXAGON_PROFILE" to "1", "GGML_SCHED_DEBUG" to "2"),
            LlamaChildEnv.envFor(LlamaMoeOptions(mmapAdvice = "upstream", npuOpProfile = true, schedulerDebug = true))
        )
    }

    @Test
    fun `applyTo only touches the allowlist`() {
        val env = mutableMapOf("LLAMA_MMAP_ADVICE" to "random", "PATH" to "/bin")
        LlamaChildEnv.applyTo(env, mapOf("GGML_SCHED_DEBUG" to "2", "EVIL" to "1"))
        assertEquals(mapOf("PATH" to "/bin", "GGML_SCHED_DEBUG" to "2"), env)
    }
}
