package com.example.llamadroid.service

import org.json.JSONArray

/** Parsed `llama-bench -o json` result: tokens per second for prompt processing and generation. */
data class LlamaBenchSpeeds(val pp: Double, val tg: Double)

/** Pure helpers for the accelerator benchmark (unit tested). */
object AcceleratorBenchmarkParser {
    /**
     * Extracts pp and tg t/s from llama-bench JSON. Progress or warning lines before/after the array are
     * ignored. Returns null when no pp/tg entry with a positive speed exists.
     */
    fun parseLlamaBenchJson(output: String): LlamaBenchSpeeds? {
        val start = output.indexOf('[')
        val end = output.lastIndexOf(']')
        if (start < 0 || end <= start) return null
        val array = runCatching { JSONArray(output.substring(start, end + 1)) }.getOrNull() ?: return null
        var pp = 0.0
        var tg = 0.0
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val speed = item.optDouble("avg_ts", 0.0)
            if (speed.isNaN() || speed <= 0.0) continue
            val nPrompt = item.optInt("n_prompt", 0)
            val nGen = item.optInt("n_gen", 0)
            when {
                nPrompt > 0 && nGen == 0 -> pp = speed
                nGen > 0 && nPrompt == 0 -> tg = speed
            }
        }
        return if (pp > 0.0 || tg > 0.0) LlamaBenchSpeeds(pp, tg) else null
    }

    fun llamaBenchArgs(
        binary: String,
        modelPath: String,
        hexagon: Boolean,
        opencl: Boolean,
        cpuThreads: Int = 0,
        hexagonNoHost: Boolean = false
    ): List<String> = buildList {
        add(binary)
        addAll(listOf("-m", modelPath, "-p", "128", "-n", "32", "-r", "2", "-o", "json"))
        when {
            hexagon -> {
                addAll(listOf("-dev", HexagonLaunchSupport.LLAMA_DEVICE, "-ngl", HexagonLaunchSupport.LLAMA_GPU_LAYERS))
                addAll(HexagonNoHost.benchArgs(hexagonNoHost))
            }
            opencl -> addAll(listOf("-dev", "GPUOpenCL", "-ngl", "999"))
            else -> {
                addAll(listOf("-ngl", "0"))
                // llama-bench defaults to every core (incl. efficiency cores), which makes batched prompt
                // processing crawl on big.LITTLE phones; use the same thread count as the chat engine.
                if (cpuThreads > 0) addAll(listOf("-t", cpuThreads.toString()))
            }
        }
    }

    private val platformsRegex = Regex("""clGetPlatformIDs[^\n]*?platforms=(\d+)""", RegexOption.IGNORE_CASE)
    private val resultRegex = Regex("""clGetPlatformIDs[^\n]*?result=(-?\d+)""", RegexOption.IGNORE_CASE)

    /** True when ggml's OpenCL backend printed a usable device line (the GPU was initialised). */
    fun hasOpenClDevice(engineOutput: String?): Boolean =
        engineOutput != null && engineOutput.lineSequence().any {
            val line = it.trimStart()
            line.startsWith("ggml_opencl: device:") || line.startsWith("ggml_opencl: default device:")
        }

    /**
     * True only when OpenCL found no usable platform or device: `platforms=0`, a non-zero `result=`, or
     * ggml's own "no platform / no OpenCL" text. A forwarder debug line with `platforms=1` or a
     * `ggml_opencl: device:` line means the GPU was found, so a later failure is not "unavailable".
     */
    fun isOpenClUnavailable(engineOutput: String?): Boolean {
        if (engineOutput.isNullOrBlank() || hasOpenClDevice(engineOutput)) return false
        if (platformsRegex.findAll(engineOutput).any { it.groupValues[1].toIntOrNull() == 0 }) return true
        if (resultRegex.findAll(engineOutput).any { (it.groupValues[1].toIntOrNull() ?: 0) != 0 }) return true
        val lower = engineOutput.lowercase()
        return "platform ids not available" in lower || "no opencl" in lower ||
            "no platforms found" in lower || "failed to get opencl platform" in lower
    }

    /** sd-cli txt2img at 512x512, 4 steps, fixed seed; hexagon adds the htp0 backend assignment. */
    fun sdBenchArgs(binary: String, modelPath: String, outputPath: String, hexagon: Boolean): List<String> = buildList {
        add(binary)
        addAll(listOf("-m", modelPath, "-p", "a lighthouse on a cliff", "-W", "512", "-H", "512"))
        addAll(listOf("--steps", "4", "--seed", "42", "-o", outputPath))
        if (hexagon) {
            addAll(listOf("--backend", HexagonLaunchSupport.SD_RUNTIME_BACKEND))
            addAll(SdPlacementPolicy.maxVramArgs(HexagonLaunchSupport.SD_RUNTIME_BACKEND))
        }
    }
}
