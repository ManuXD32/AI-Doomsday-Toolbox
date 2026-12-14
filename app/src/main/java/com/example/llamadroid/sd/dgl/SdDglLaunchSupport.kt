package com.example.llamadroid.sd.dgl

import com.example.llamadroid.sd.SdRuntimeBackendMode
import com.example.llamadroid.sd.resolveSdParamsBackendProfile
import com.example.llamadroid.service.SdBinaryCapabilities
import com.example.llamadroid.service.SdDistributedRuntimeConfig
import com.example.llamadroid.service.SdUnsupportedModesException
import com.example.llamadroid.service.appendSdAutoFitArg
import com.example.llamadroid.service.appendSdCustomFlags
import com.example.llamadroid.service.appendSdDistributedContextArgs
import com.example.llamadroid.service.normalizeSdMaxVramCpuGiB
import com.example.llamadroid.service.sdDistributedDglSpecs

/** The `-M dgl` mode must be advertised by the probed binary; unknown capabilities are accepted. */
internal fun requireSdDglMode(binaryCapabilities: SdBinaryCapabilities?) {
    if (binaryCapabilities != null &&
        binaryCapabilities != SdBinaryCapabilities.ALLOW_ALL &&
        binaryCapabilities.supportedModes.isNotEmpty() &&
        !binaryCapabilities.supportsMode("dgl")
    ) {
        throw SdUnsupportedModesException(listOf("dgl"))
    }
}

/** Loader placement for a local or distributed run, from the same settings the native flags used. */
internal fun sdDglPlacement(
    runtimeBackendMode: String,
    paramsBackendSpec: String,
    paramsBackendMode: String,
    distributed: SdDistributedRuntimeConfig,
    binaryCapabilities: SdBinaryCapabilities?,
    diffusionFlashAttn: Boolean,
    diffusionConvDirect: Boolean,
    vaeConvDirect: Boolean,
    weightType: String = "",
    tensorTypeRules: String = ""
): SdDglPlacement {
    val (backend, params, split) = if (distributed.enabled) {
        sdDistributedDglSpecs(distributed, binaryCapabilities).let { Triple(it.backend, it.paramsBackend, it.splitMode) }
    } else {
        val explicit = runtimeBackendMode.takeIf { it.contains('=') }
        Triple(
            explicit ?: SdRuntimeBackendMode.fromStoredValue(runtimeBackendMode).cliValue.orEmpty(),
            resolveSdParamsBackendProfile(paramsBackendSpec, paramsBackendMode).cliValue.orEmpty(),
            ""
        )
    }
    return SdDglPlacement(
        backendSpec = backend,
        paramsBackendSpec = params,
        splitModeSpec = split,
        explicitAcceleration = true,
        diffusionFlashAttn = diffusionFlashAttn,
        diffusionConvDirect = diffusionConvDirect,
        vaeConvDirect = vaeConvDirect,
        weightType = weightType,
        tensorTypeRules = tensorTypeRules
    )
}

/** Process-level flags the DGL context still reads; everything model-specific is in the script. */
internal fun sdDglContextArgs(
    threads: Int,
    mmap: Boolean,
    distributed: SdDistributedRuntimeConfig,
    maxVramCpuGiB: String,
    customFlags: String,
    binaryCapabilities: SdBinaryCapabilities?
): List<String> = buildList {
    if (threads > 0) addAll(listOf("-t", threads.toString()))
    if (mmap) add("--mmap")
    if (!distributed.enabled) {
        appendSdAutoFitArg(this, enabled = false, binaryCapabilities = binaryCapabilities)
        normalizeSdMaxVramCpuGiB(maxVramCpuGiB)?.let { addAll(listOf("--max-vram", "cpu=$it")) }
    }
    appendSdDistributedContextArgs(this, distributed, binaryCapabilities)
    appendSdCustomFlags(this, customFlags)
    add("-v")
}

/** Layer list as written in the UI/saved configs: `7,8,9`, `[7, 8, 9]` or `7 8 9`. */
internal fun parseSdSkipLayers(raw: String): List<Int> {
    val body = raw.trim().removePrefix("[").removeSuffix("]").trim()
    if (body.isEmpty()) return emptyList()
    return body.split(Regex("[,\\s]+")).filter { it.isNotEmpty() }.map {
        it.toIntOrNull()?.takeIf { layer -> layer >= 0 } ?: throw IllegalArgumentException("Invalid skip layer: $it")
    }
}
