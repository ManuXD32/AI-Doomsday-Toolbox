package com.example.llamadroid.service

import android.content.Context
import com.example.llamadroid.R
import com.example.llamadroid.data.SettingsRepository

/** Why an sd.cpp accelerator selection resolved to a CPU tier. */
enum class SdCpuFallbackReason { NOT_SNAPDRAGON, MODULE_MISSING }

private val SD_ACCELERATOR_SELECTIONS = setOf(
    SettingsRepository.NATIVE_BINARY_SD_SNAPDRAGON_VULKAN,
    SettingsRepository.NATIVE_BINARY_SD_SNAPDRAGON_OPENCL,
    SettingsRepository.NATIVE_BINARY_SD_HEXAGON
)

/**
 * M3: an accelerator was selected but the resolved binary is a CPU tier. Returns the reason, or null when
 * the selection is not an accelerator or the accelerator binary was resolved. [resolvedIsAccelerator] is
 * whether the binary the lookup returned is an accelerator binary.
 */
fun sdCpuFallbackReason(
    selection: String?,
    snapdragonCompatible: Boolean,
    resolvedIsAccelerator: Boolean
): SdCpuFallbackReason? {
    val normalized = SettingsRepository.normalizeStableDiffusionNativeBinarySelection(selection)
    if (normalized !in SD_ACCELERATOR_SELECTIONS) return null
    if (resolvedIsAccelerator) return null
    return if (!snapdragonCompatible) SdCpuFallbackReason.NOT_SNAPDRAGON else SdCpuFallbackReason.MODULE_MISSING
}

fun sdCpuFallbackStatus(context: Context, reason: SdCpuFallbackReason): String =
    context.getString(
        R.string.sd_cpu_fallback_status,
        context.getString(
            when (reason) {
                SdCpuFallbackReason.NOT_SNAPDRAGON -> R.string.sd_cpu_fallback_not_snapdragon
                SdCpuFallbackReason.MODULE_MISSING -> R.string.sd_cpu_fallback_module_missing
            }
        )
    )

/**
 * M10: native-crash retry policy. Retry on CPU when an accelerator binary died from a native crash (SIGILL,
 * SIGABRT, SIGBUS, SIGSEGV), an accelerator-signature failure, or an unexplained non-zero exit that carries a
 * crash signal. Config errors, bad flags, bad models, OOM and external kills (SIGKILL/SIGTERM) never retry.
 */
fun sdFailureOffersCpuRetry(report: SdFailureReport): Boolean = when (report.category) {
    SdFailureCategory.ACCELERATOR_FAILURE -> true
    SdFailureCategory.NATIVE_ABORT,
    SdFailureCategory.UNKNOWN_NATIVE_FAILURE -> report.signal in SD_RETRY_CRASH_SIGNALS
    else -> false
}

private val SD_RETRY_CRASH_SIGNALS = setOf(4, 6, 7, 11)

/** Logs and announces the CPU fallback (when the accelerator binary is unavailable) via [onStatus]. */
fun announceSdCpuFallback(context: Context, reason: SdCpuFallbackReason, onStatus: (String) -> Unit) {
    val message = sdCpuFallbackStatus(context, reason)
    com.example.llamadroid.util.DebugLog.log("[SdCpuFallback] $message")
    SdEngineRunTracker.noteFallback(reason.name.lowercase())
    onStatus(message)
}

/**
 * M16: engine failure wording. A crash signal keeps the "stopped unexpectedly (crash)" text; a plain error
 * exit (no signal, e.g. "diffusion compute failed") says the engine reported an error instead.
 */
fun sdEngineExitMessage(context: Context, sdBinary: java.io.File, report: SdFailureReport): String {
    val engine = sdEngineNameForBinary(sdBinary.name)
    val errorExit = engine != null && report.signal == null &&
        report.category == SdFailureCategory.UNKNOWN_NATIVE_FAILURE
    if (!errorExit) return sdEngineFailureMessage(context, sdBinary, report)
    val base = context.getString(R.string.sd_engine_error_exit, context.getString(engine!!.labelRes), report.exitCode)
    val tail = sdEngineLastOutputSnippet(report.recentNativeOutput) ?: return base
    return base + "\n" + context.getString(R.string.sd_engine_last_output, tail)
}
