package com.example.llamadroid.service

import android.content.Context
import com.example.llamadroid.R
import java.io.File

/** Second attempt of a failed accelerator VAE decode: same argv, decode only, VAE on the CPU (R38 B5). */
data class SdDecodeRetryPlan(val argv: List<String>, val firstErrorTail: String)

/**
 * Pure logic for the latent checkpoint + CPU decode retry. Native contract: `--latent-out PATH` writes the latent
 * (`.npy`) before the VAE decode and logs `latent checkpoint written: PATH`; `--decode-latent PATH` runs only the decode.
 */
object SdDecodeRetry {
    const val LATENT_OUT = "--latent-out"
    const val DECODE_LATENT = "--decode-latent"
    private const val BACKEND = "--backend"
    private const val MAX_VRAM = "--max-vram"
    private const val CPU = SdPlacementPolicy.CPU

    fun isCheckpointLine(line: String): Boolean = line.contains("latent checkpoint written:", ignoreCase = true)

    /** The device the VAE runs on according to `--backend`, or null when the argv carries no placement. */
    fun vaeDevice(argv: List<String>): String? {
        val value = flagValue(argv, BACKEND)?.trim().orEmpty()
        if (value.isEmpty()) return null
        if (!value.contains('=')) return value.substringBefore('&').trim().lowercase()
        return value.split(',')
            .firstOrNull { it.substringBefore('=').trim().equals("vae", ignoreCase = true) }
            ?.substringAfter('=')?.substringBefore('&')?.trim()?.lowercase()
            ?.takeIf { it.isNotEmpty() }
    }

    /** Checkpoint only when the binary supports it and the VAE is on a non-CPU device. */
    fun shouldCheckpoint(argv: List<String>, flagSupported: Boolean): Boolean {
        if (!flagSupported || LATENT_OUT in argv || DECODE_LATENT in argv) return false
        val device = vaeDevice(argv) ?: return false
        return !device.equals(CPU, ignoreCase = true)
    }

    fun withLatentOut(argv: List<String>, path: String): List<String> = argv + listOf(LATENT_OUT, path)

    /**
     * Retry only after a real failure with a usable checkpoint. An "unsupported" error from the native (entry
     * point without latent I/O) must surface unchanged.
     */
    fun shouldRetry(
        exitCode: Int,
        userCancelled: Boolean,
        checkpointLogged: Boolean,
        latentFile: File?,
        outputTail: List<String>
    ): Boolean {
        if (exitCode == 0 || userCancelled || !checkpointLogged) return false
        if (latentFile == null || !latentFile.isFile || latentFile.length() <= 0L) return false
        return outputTail.none { it.contains("unsupported", ignoreCase = true) }
    }

    /** Same argv minus `--latent-out`, plus `--decode-latent`, VAE on the CPU, accelerator `--max-vram` dropped. */
    fun rewriteForCpuDecode(argv: List<String>, latentPath: String): List<String> {
        val out = ArrayList<String>(argv.size + 2)
        var i = 0
        while (i < argv.size) {
            val arg = argv[i]
            val value = argv.getOrNull(i + 1)
            when {
                arg == LATENT_OUT || arg == DECODE_LATENT -> i += 2
                arg == BACKEND && value != null -> {
                    out += arg
                    out += cpuVaeBackend(value)
                    i += 2
                }
                arg == MAX_VRAM && value != null -> {
                    val device = value.substringBefore('=').trim()
                    if (device.equals(CPU, ignoreCase = true) || !value.contains('=')) {
                        out += arg
                        out += value
                    }
                    i += 2
                }
                else -> {
                    out += arg
                    i++
                }
            }
        }
        out += listOf(DECODE_LATENT, latentPath)
        return out
    }

    internal fun cpuVaeBackend(value: String): String {
        val trimmed = value.trim()
        if (!trimmed.contains('=')) {
            return if (trimmed.equals(CPU, ignoreCase = true)) trimmed else "te=$trimmed,diffusion=$trimmed,vae=$CPU"
        }
        val parts = trimmed.split(',').filter { !it.substringBefore('=').trim().equals("vae", ignoreCase = true) }
        return (parts + "vae=$CPU").joinToString(",")
    }

    /** Short, bounded note for the result metadata. */
    fun retryNote(plan: SdDecodeRetryPlan, succeeded: Boolean): String =
        "accelerator decode failed: ${plan.firstErrorTail.take(400)}; CPU decode retry " +
            if (succeeded) "succeeded" else "failed"

    private fun flagValue(argv: List<String>, flag: String): String? {
        val index = argv.indexOf(flag)
        return if (index >= 0) argv.getOrNull(index + 1) else null
    }
}

data class SdDecodeProgress(val done: Int, val total: Int, val etaSeconds: Double?) {
    val fraction: Float get() = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
}

/** Parses `[I] vae decode tile N/M` lines; the ETA comes from the rate between the first and the latest tile. */
class SdDecodeTileTracker {
    private var firstTileAtMs: Long? = null
    var started = false
        private set

    @Synchronized
    fun update(line: String, nowMs: Long): SdDecodeProgress? {
        val match = TILE_REGEX.find(line) ?: return null
        val done = match.groupValues[1].toIntOrNull() ?: return null
        val total = match.groupValues[2].toIntOrNull()?.takeIf { it > 0 } ?: return null
        started = true
        return SdDecodeProgress(done.coerceAtMost(total), total, eta(done, total, nowMs))
    }

    private fun eta(done: Int, total: Int, nowMs: Long): Double? {
        val first = firstTileAtMs ?: nowMs.also { firstTileAtMs = it }
        if (done < 2) return null
        return decodeEtaSeconds(done, total, nowMs - first)
    }

    companion object {
        private val TILE_REGEX = Regex("""vae decode tile\s+(\d+)\s*/\s*(\d+)""", RegexOption.IGNORE_CASE)

        /** Seconds left given `done` tiles, of which `done - 1` intervals took `elapsedMs`. */
        fun decodeEtaSeconds(done: Int, total: Int, elapsedMs: Long): Double? {
            if (done < 2 || total <= done || elapsedMs <= 0L) return if (done >= total) 0.0 else null
            return (total - done) * (elapsedMs / 1000.0) / (done - 1)
        }
    }
}

internal fun sdDeviceLabel(context: Context, device: String): String = context.getString(
    when (SdPlacementPolicy.deviceLabel(device)) {
        SdPlacementPolicy.DeviceLabel.CPU -> R.string.sd_device_cpu
        SdPlacementPolicy.DeviceLabel.GPU_VULKAN, SdPlacementPolicy.DeviceLabel.GPU_OPENCL -> R.string.sd_device_gpu_short
        SdPlacementPolicy.DeviceLabel.NPU -> R.string.sd_device_npu
    }
)

internal fun sdDecodeStatus(context: Context, progress: SdDecodeProgress, vaeDevice: String): String {
    val device = sdDeviceLabel(context, vaeDevice)
    val eta = progress.etaSeconds?.takeIf { it >= 0.0 }?.let { seconds ->
        val total = seconds.toInt()
        if (total < 60) context.getString(R.string.gen_eta_seconds_short, total)
        else context.getString(R.string.gen_eta_minutes_seconds_short, total / 60, total % 60)
    }
    return if (eta == null) {
        context.getString(R.string.sd_decode_status, progress.done, progress.total, device)
    } else {
        context.getString(R.string.sd_decode_status_eta, progress.done, progress.total, device, eta)
    }
}
