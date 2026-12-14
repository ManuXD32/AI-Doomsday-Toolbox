package com.example.llamadroid.service

import com.example.llamadroid.util.AccelerationWorkload
import com.example.llamadroid.util.DeviceAcceleration
import java.io.File

/**
 * Remembers whether the current sd.cpp generation ran on the CPU as a fallback (accelerator missing or
 * accelerator crash retried on CPU) so the image sidecar can record the engine that really produced it.
 * Generations are serialized by [SdGenerationProcessLock], so one process-wide slot is enough.
 */
object SdEngineRunTracker {
    @Volatile
    private var fallbackReason: String? = null

    /** True while the running img2img generation carries a mask (labelled Inpaint in UI and metadata). */
    @Volatile
    var inpaintRun = false
        private set

    /** Runs [block] (one generation of [config]) with a cleared fallback slot. */
    inline fun <T> track(config: SDConfig, block: () -> T): T {
        reset()
        setInpaint(sdIsInpaint(config))
        return block()
    }

    /** Upscale run: no mask, cleared fallback slot. */
    inline fun <T> track(block: () -> T): T {
        reset()
        setInpaint(false)
        return block()
    }

    fun setInpaint(value: Boolean) {
        inpaintRun = value
    }

    fun reset() {
        fallbackReason = null
    }

    fun noteFallback(reason: String) {
        fallbackReason = reason
    }

    /** Writes engine info into the sidecar of [imageFile]; never throws. */
    fun record(imageFile: File, requestedBackend: String? = null) {
        runCatching {
            val binary = DeviceAcceleration.activeBinaries.value[AccelerationWorkload.STABLE_DIFFUSION]?.let(::File)
            val name = binary?.name
            val effective = when {
                binary == null -> requestedBackend
                requestedBackend != null -> effectiveSdRuntimeBackendModeForBinary(binary, requestedBackend)
                else -> sdBinaryOwnDevice(binary.name) ?: "cpu"
            }
            SdGeneratedImageMetadata.recordEngine(imageFile, name, effective, fallbackReason)
        }
    }
}

/** img2img with a non-blank mask is an inpaint run. */
fun sdIsInpaint(config: SDConfig): Boolean = config.mode == SDMode.IMG2IMG && !config.maskImage.isNullOrBlank()

/** Mode name recorded in image metadata; "INPAINT" is matched by name in the media details. */
fun sdMetadataModeName(config: SDConfig): String = if (sdIsInpaint(config)) "INPAINT" else config.mode.name
