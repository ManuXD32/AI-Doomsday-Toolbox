package com.example.llamadroid.service

import com.example.llamadroid.util.DebugLog
import com.example.llamadroid.util.DeviceAcceleration
import java.io.File

/**
 * Launch rules for the ggml-hexagon (HTP/NPU) llama.cpp and stable-diffusion.cpp engines.
 *
 * llama-server and llama-bench load `libggml-htp-vNN.so` straight from their native library
 * directory. The sd engine ships its skels as `libsdhtp-vNN.so` (a different ggml revision, and
 * split native libs share one directory), so they are staged under the canonical name in a private
 * directory before launch.
 */
object HexagonLaunchSupport {
    const val LLAMA_DEVICE = "HTP0"
    const val LLAMA_GPU_LAYERS = "99"

    /** Device name accepted by the sd.cpp `--backend` assignment. */
    const val SD_BACKEND_DEVICE = "htp0"
    /** Default NPU placement: text encoder on CPU, diffusion and VAE on htp0 (see [SdPlacementPolicy]). */
    const val SD_RUNTIME_BACKEND = "te=cpu,diffusion=$SD_BACKEND_DEVICE,vae=$SD_BACKEND_DEVICE"

    private const val SD_SKEL_PREFIX = "libsdhtp-"
    private const val CANONICAL_SKEL_PREFIX = "libggml-htp-"
    private val DSP_SEARCH_DIRS = listOf(
        "/vendor/dsp/cdsp",
        "/vendor/lib/rfsa/adsp",
        "/system/lib/rfsa/adsp",
        "/dsp"
    )

    fun isHexagonBinary(binaryPath: String): Boolean = DeviceAcceleration.isHexagonBinary(File(binaryPath))

    /** Draft-model device name for the "accelerator" placement; GPUOpenCL only exists in OpenCL builds. */
    fun draftAcceleratorDevice(binaryPath: String): String =
        if (isHexagonBinary(binaryPath)) LLAMA_DEVICE else "GPUOpenCL"

    /**
     * `--device HTP0 -ngl 99` (`HTP0,HTP1,...` for [npuSessions] > 1), or nothing when the user's custom flags already place the model.
     * The OpenCL `-ngl 999` default must not be used here.
     */
    fun llamaPlacementArgs(customFlagsArgs: List<String>, npuSessions: Int = 1): List<String> {
        val hasDevice = LlamaExtraArgs.hasFlag(customFlagsArgs, setOf("--device", "-dev"))
        val sessions = npuSessions.coerceIn(1, LlamaExtraOptions.MAX_NPU_SESSIONS)
        val devices = (0 until sessions).joinToString(",") { "HTP$it" }
        val hasLayers = customFlagsArgs.any { it == "-ngl" || it == "--n-gpu-layers" || it == "--gpu-layers" }
        return buildList {
            if (!hasDevice) addAll(listOf("--device", devices))
            if (!hasLayers) addAll(listOf("-ngl", LLAMA_GPU_LAYERS))
        }
    }

    /** Environment for an HTP launch given the directory that holds the canonical skels. */
    fun environmentFor(skelDir: String): Map<String, String> = mapOf(
        "ADSP_LIBRARY_PATH" to (listOf(skelDir) + DSP_SEARCH_DIRS).joinToString(";"),
        "GGML_HEXAGON_LIBHTP_DIR" to skelDir
    )

    /** True when the executable is the sd engine, whose skels need staging. */
    fun isSdHexagonBinary(binaryPath: String): Boolean =
        File(binaryPath).name.startsWith("libsd_", ignoreCase = true) && isHexagonBinary(binaryPath)

    /**
     * Applies the Hexagon environment to [environment] for [binary]; returns false when the
     * binary is not a Hexagon engine. Failures to stage never throw: the launch then fails inside
     * the engine and takes the normal CPU fallback.
     */
    fun applyEnvironment(environment: MutableMap<String, String>, binary: File, filesDir: File): Boolean {
        // Every engine launch passes through here: also apply the user's engine compatibility toggles (R35 A2).
        val isHexagon = DeviceAcceleration.isHexagonBinary(binary)
        if (isHexagon) applyHexagonEnvironment(environment, binary, filesDir)
        EngineEnvOverrides.apply(filesDir, environment, binary)
        return isHexagon
    }

    private fun applyHexagonEnvironment(environment: MutableMap<String, String>, binary: File, filesDir: File) {
        environment.remove("GGML_BACKEND_PATH")
        val nativeDir = binary.parentFile
        val skelDir = if (isSdHexagonBinary(binary.absolutePath) && nativeDir != null) {
            stageSdSkels(nativeDir, File(filesDir, "hexagon/sd")) ?: nativeDir
        } else {
            nativeDir
        }
        if (skelDir != null) environment.putAll(environmentFor(skelDir.absolutePath))
    }

    /**
     * Copies `libsdhtp-vNN.so` from [nativeDir] to [stageDir] as `libggml-htp-vNN.so` when the size
     * or modification time differs. Returns the staging directory, or null if nothing was staged.
     */
    fun stageSdSkels(nativeDir: File, stageDir: File): File? {
        val sources = nativeDir.listFiles { f -> f.isFile && f.name.startsWith(SD_SKEL_PREFIX) && f.name.endsWith(".so") }
            ?.takeIf { it.isNotEmpty() } ?: return null
        if (!stageDir.isDirectory && !stageDir.mkdirs()) return null
        for (source in sources) {
            val target = File(stageDir, CANONICAL_SKEL_PREFIX + source.name.removePrefix(SD_SKEL_PREFIX))
            if (target.isFile && target.length() == source.length() && target.lastModified() == source.lastModified()) continue
            runCatching {
                val temp = File(stageDir, target.name + ".tmp")
                source.copyTo(temp, overwrite = true)
                temp.setLastModified(source.lastModified())
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
            }.onFailure { DebugLog.log("HexagonLaunchSupport: failed to stage ${source.name}: ${it.message}") }
        }
        return stageDir
    }

    /** Model identity used by the benchmark store: file name plus size. */
    fun modelKey(modelFile: File): String = "${modelFile.name}:${modelFile.length()}"
}
