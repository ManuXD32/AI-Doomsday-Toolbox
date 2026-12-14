package com.example.llamadroid.service

import com.example.llamadroid.data.SettingsRepository

/**
 * Pure placement policy for the sd.cpp `--backend` assignment (R38 B1-B3).
 *
 * Accelerator engines (Vulkan, OpenCL, Hexagon) default to `te=cpu,diffusion=<dev>,vae=<dev>`: the text encoder
 * (T5/umt5 is about 3.5 GB and runs once) stays on CPU, while sampling and the VAE decode use the accelerator.
 * A CPU VAE decode of Wan2.2 on four ARM threads takes hours, so it is never chosen silently.
 */
object SdPlacementPolicy {
    const val CPU = "cpu"

    /** sd.cpp resolves backends by registry name; `opencl0` matches nothing, so OpenCL is addressed as `opencl`. */
    const val OPENCL = "opencl"

    private val LEGACY_OPENCL = Regex("(?<![A-Za-z0-9_])opencl0(?![A-Za-z0-9_])", RegexOption.IGNORE_CASE)

    /** Rewrites the legacy `opencl0` token (any case) in a saved/explicit placement or `--backend` value to `opencl`. */
    fun normalizeLegacyDevices(value: String): String =
        if (value.contains("opencl0", ignoreCase = true)) LEGACY_OPENCL.replace(value, OPENCL) else value

    fun normalizeLegacyDevicesOrNull(value: String?): String? = value?.let { normalizeLegacyDevices(it) }

    /**
     * Hexagon `--max-vram` budget. The session's virtual memory is about 3.19 GiB (ggml-hexagon `max_vmem`);
     * 3.0 GiB leaves headroom for the session's own buffers so idle diffusion weights are evicted before the
     * VAE decode instead of the allocation failing.
     */
    const val HTP_MAX_VRAM_GIB = "3.0"

    /** The accelerator device behind a stored native sd binary selection; null for the CPU engines. */
    fun acceleratorDeviceForSelection(selection: String?): String? = when (selection) {
        SettingsRepository.NATIVE_BINARY_SD_SNAPDRAGON_VULKAN -> "vulkan0"
        SettingsRepository.NATIVE_BINARY_SD_SNAPDRAGON_OPENCL -> OPENCL
        SettingsRepository.NATIVE_BINARY_SD_HEXAGON -> HexagonLaunchSupport.SD_BACKEND_DEVICE
        else -> null
    }

    fun defaultPlacement(device: String): String = "te=cpu,diffusion=$device,vae=$device"

    /**
     * The runtime backend for an accelerator binary. A value with `=` is a per-component placement and is
     * sanitized; an explicit `cpu` stays `cpu`; anything else (auto/blank) gets the accelerator default.
     */
    fun effectiveForAccelerator(requested: String, ownDevice: String): String {
        val value = normalizeLegacyDevices(requested.trim())
        return when {
            value.contains('=') -> sanitizeSdPlacementForBinary(value, ownDevice)
            value.equals(CPU, ignoreCase = true) -> CPU
            else -> defaultPlacement(ownDevice)
        }
    }

    /**
     * The VAE placement a screen should use. Older drafts stored `vae=cpu` as a default, so a stored value is
     * kept only when the draft marks it as user-chosen; otherwise the accelerator (or CPU on CPU engines).
     */
    fun restoredVaePlacement(stored: String?, explicit: Boolean, device: String?): String =
        if (explicit && !stored.isNullOrBlank()) normalizeLegacyDevices(stored) else device ?: CPU

    /** The `--backend` value a screen sends: per-component, with the VAE following the accelerator unless chosen. */
    fun runtimeBackendArg(device: String, textEncoder: String, diffusion: String, vae: String, vaeExplicit: Boolean): String =
        normalizeLegacyDevices("te=$textEncoder,diffusion=$diffusion,vae=${restoredVaePlacement(vae, vaeExplicit, device)}")

    /** Device-name pairs `["--max-vram", "htp0=3.0"]` for accelerator devices that run diffusion or VAE. */
    fun maxVramArgs(backend: String, flagSupported: (String) -> Boolean = { true }): List<String> {
        if (!flagSupported("--max-vram")) return emptyList()
        val devices = backend.split(',').filter { it.substringBefore('=', "").trim().lowercase() in setOf("diffusion", "vae") }
            .flatMap { it.substringAfter('=', "").split('&') }
            .map { it.trim().lowercase() }
        val args = mutableListOf<String>()
        if (HexagonLaunchSupport.SD_BACKEND_DEVICE in devices) {
            args += listOf("--max-vram", "${HexagonLaunchSupport.SD_BACKEND_DEVICE}=$HTP_MAX_VRAM_GIB")
        }
        return args
    }

    /** Summary label key per device: cpu, vulkan0, opencl, htp0. */
    enum class DeviceLabel { CPU, GPU_VULKAN, GPU_OPENCL, NPU }

    fun deviceLabel(device: String): DeviceLabel = when {
        device.startsWith("vulkan", ignoreCase = true) -> DeviceLabel.GPU_VULKAN
        device.startsWith("opencl", ignoreCase = true) -> DeviceLabel.GPU_OPENCL
        device.startsWith("htp", ignoreCase = true) -> DeviceLabel.NPU
        else -> DeviceLabel.CPU
    }
}
