package com.example.llamadroid.service

/**
 * llama-server options for Mixture-of-experts placement, the GPU/NPU expert cache, lazy
 * embedding tables (Qwen4 PLE / Engram) (R38b). Defaults emit no flag at all, so
 * existing launches are unchanged.
 */
data class LlamaMoeOptions(
    /** [MOE_OFF], [MOE_ALL] (`--cpu-moe`) or [MOE_LAYERS] (`--n-cpu-moe N`). */
    val moeCpuMode: String = MOE_OFF,
    val moeCpuLayers: Int = 0,
    /** `--moe-cache-mib`; 0 = off (no flag). */
    val moeCacheMib: Int = 0,
    /** `--moe-cache-cpu-share` in 0..1; null = llama.cpp default (no flag). */
    val moeCacheCpuShare: Float? = null,
    /** [LAZY_DEFAULT] (no flag), [LAZY_AUTO], [LAZY_ON] or [LAZY_OFF]. */
    val lazyMode: String = LAZY_DEFAULT,
    /** Absolute path of an Engram / PLE table GGUF passed as `--ple`; null = the model's own table. */
    val engramTablePath: String? = null,
    /** [ADVICE_NORMAL] (default), [ADVICE_RANDOM] -> `LLAMA_MMAP_ADVICE`; [ADVICE_UPSTREAM] leaves it unset (R41, R42 D1). */
    val mmapAdvice: String = ADVICE_NORMAL,
    /** [REPACK_AUTO], [REPACK_ON] (`--repack`) or [REPACK_OFF] (`--no-repack`). */
    val repackMode: String = REPACK_AUTO,
    /** [DIRECT_IO_AUTO] (env unset), [DIRECT_IO_ON] or [DIRECT_IO_OFF] -> `LLAMA_MOE_CACHE_DIRECT_IO`. */
    val cacheDirectIo: String = DIRECT_IO_AUTO,
    /** Diagnostic, slow: `GGML_HEXAGON_PROFILE=1`. */
    val npuOpProfile: Boolean = false,
    /** Diagnostic, slow: `GGML_SCHED_DEBUG=2`. */
    val schedulerDebug: Boolean = false,
    /** Diagnostic, very verbose: `GGML_HEXAGON_VERBOSE=1` (Hexagon binaries only; needs `-lv 5`). */
    val npuVerboseLog: Boolean = false
) {
    /** Clamp to the documented ranges and drop unknown modes / blank paths. */
    fun normalized(): LlamaMoeOptions = copy(
        moeCpuMode = moeCpuMode.takeIf { it == MOE_ALL || it == MOE_LAYERS } ?: MOE_OFF,
        moeCpuLayers = moeCpuLayers.coerceIn(0, MAX_CPU_LAYERS),
        moeCacheMib = moeCacheMib.coerceIn(0, MAX_CACHE_MIB),
        moeCacheCpuShare = moeCacheCpuShare?.takeIf { it.isFinite() }?.coerceIn(0f, 1f),
        lazyMode = lazyMode.takeIf { it == LAZY_AUTO || it == LAZY_ON || it == LAZY_OFF } ?: LAZY_DEFAULT,
        engramTablePath = engramTablePath?.trim()?.takeIf { it.isNotEmpty() },
        mmapAdvice = normalizeAdvice(mmapAdvice),
        repackMode = repackMode.takeIf { it == REPACK_ON || it == REPACK_OFF } ?: REPACK_AUTO,
        cacheDirectIo = cacheDirectIo.takeIf { it == DIRECT_IO_ON || it == DIRECT_IO_OFF } ?: DIRECT_IO_AUTO
    )

    companion object {
        const val MOE_OFF = "off"
        const val MOE_ALL = "all"
        const val MOE_LAYERS = "layers"
        const val LAZY_DEFAULT = "default"
        const val LAZY_AUTO = "auto"
        const val LAZY_ON = "on"
        const val LAZY_OFF = "off"
        const val ADVICE_UPSTREAM = "upstream"
        const val ADVICE_RANDOM = "random"
        const val ADVICE_NORMAL = "normal"
        const val REPACK_AUTO = "auto"
        const val REPACK_ON = "on"
        const val REPACK_OFF = "off"
        const val DIRECT_IO_AUTO = "auto"
        const val DIRECT_IO_ON = "on"
        const val DIRECT_IO_OFF = "off"
        const val MAX_CPU_LAYERS = 512
        const val MAX_CACHE_MIB = 65536

        private val CPU_MOE_FLAGS = setOf("--cpu-moe", "-cmoe", "--n-cpu-moe", "-ncmoe")
        private val CACHE_FLAGS = setOf("--moe-cache-mib")
        private val SHARE_FLAGS = setOf("--moe-cache-cpu-share")
        private val LAZY_FLAGS = setOf("--lazy-mode", "-lzm")
        private val PLE_FLAGS = setOf("--ple", "--shard")
        private val REPACK_FLAGS = setOf("--repack", "-repack", "--no-repack", "-nr")

        /** Legacy "auto"/"default"/blank/unknown values become [ADVICE_NORMAL] (user decision 2026-12-13). */
        fun normalizeAdvice(value: String?): String =
            value?.trim()?.lowercase()?.takeIf { it == ADVICE_RANDOM || it == ADVICE_UPSTREAM } ?: ADVICE_NORMAL

        /** Auto repack turns repacking off when the CPU-resident weights do not fit in free RAM. */
        fun autoRepackDisables(cpuResidentBytes: Long?, memAvailableBytes: Long?): Boolean =
            cpuResidentBytes != null && memAvailableBytes != null &&
                cpuResidentBytes > 0L && memAvailableBytes > 0L && cpuResidentBytes > memAvailableBytes

        /** Lazy `on`/`auto` read tensors through mmap; the other load modes cannot honour them. */
        fun loadModeSupportsLazy(loadMode: LlamaLoadMode): Boolean =
            loadMode == LlamaLoadMode.AUTO || loadMode == LlamaLoadMode.MMAP ||
                loadMode == LlamaLoadMode.MMAP_MLOCK

        /** True when the chosen lazy mode would be dropped because the load mode is not mmap. */
        fun lazyBlockedByLoadMode(options: LlamaMoeOptions, loadMode: LlamaLoadMode): Boolean {
            val lazy = options.normalized().lazyMode
            return (lazy == LAZY_ON || lazy == LAZY_AUTO) && !loadModeSupportsLazy(loadMode)
        }

        /** The argv fragment for [options]. Flags already in the user's custom flags win. */
        fun buildArgs(
            options: LlamaMoeOptions,
            loadMode: LlamaLoadMode,
            customFlagsArgs: List<String>,
            acceleratorEngine: Boolean = true,
            moeModel: Boolean = true,
            cpuResidentBytes: Long? = null,
            memAvailableBytes: Long? = null
        ): List<String> {
            val o = options.normalized()
            return buildList {
                if (!hasFlag(customFlagsArgs, CPU_MOE_FLAGS)) {
                    when {
                        o.moeCpuMode == MOE_ALL -> add("--cpu-moe")
                        o.moeCpuMode == MOE_LAYERS && o.moeCpuLayers > 0 -> {
                            add("--n-cpu-moe")
                            add(o.moeCpuLayers.toString())
                        }
                    }
                }
                // The cache lives on a GPU/NPU device and needs a MoE model; otherwise the server refuses to start.
                val cacheOn = acceleratorEngine && moeModel && o.moeCacheMib > 0
                if (cacheOn && !hasFlag(customFlagsArgs, CACHE_FLAGS)) {
                    add("--moe-cache-mib")
                    add(o.moeCacheMib.toString())
                }
                val share = o.moeCacheCpuShare
                if (cacheOn && share != null && !hasFlag(customFlagsArgs, SHARE_FLAGS)) {
                    add("--moe-cache-cpu-share")
                    add(String.format(java.util.Locale.US, "%.2f", share))
                }
                if (o.lazyMode != LAZY_DEFAULT && !hasFlag(customFlagsArgs, LAZY_FLAGS) &&
                    !lazyBlockedByLoadMode(o, loadMode)
                ) {
                    add("--lazy-mode")
                    add(o.lazyMode)
                }
                val table = o.engramTablePath
                if (table != null && !hasFlag(customFlagsArgs, PLE_FLAGS)) {
                    add("--ple")
                    add(table)
                }
                if (!hasFlag(customFlagsArgs, REPACK_FLAGS)) {
                    when {
                        o.repackMode == REPACK_ON -> add("--repack")
                        o.repackMode == REPACK_OFF -> add("--no-repack")
                        autoRepackDisables(cpuResidentBytes, memAvailableBytes) -> add("--no-repack")
                    }
                }
            }
        }

        private fun hasFlag(args: List<String>, flags: Set<String>): Boolean =
            args.any { token -> flags.any { flag -> token == flag || token.startsWith("$flag=") } }
    }
}
