package com.example.llamadroid.service

import android.content.Context
import android.util.Log
import com.example.llamadroid.R
import com.example.llamadroid.util.DebugLog
import com.example.llamadroid.util.DeviceAcceleration
import java.io.File
import java.util.Locale

/** How an sd.cpp process failure is worded for the user. */
enum class SdEngineFailureKind { ENGINE_CRASH, GENERIC }

/** Hardware engine behind an sd.cpp binary file name, or null for the CPU tiers. */
enum class SdEngineName(val labelRes: Int) {
    HEXAGON(R.string.sd_engine_name_hexagon),
    OPENCL(R.string.sd_engine_name_opencl),
    VULKAN(R.string.sd_engine_name_vulkan)
}

fun sdEngineNameForBinary(binaryName: String): SdEngineName? {
    val name = binaryName.lowercase(Locale.US)
    return when {
        "hexagon" in name -> SdEngineName.HEXAGON
        "opencl" in name -> SdEngineName.OPENCL
        "vulkan" in name -> SdEngineName.VULKAN
        else -> null
    }
}

/**
 * A native crash (SIGSEGV/SIGBUS/SIGILL/SIGABRT, or an unexplained failure) of an accelerator
 * binary is reported as an engine crash; model/config problems keep their specific wording.
 */
fun sdEngineFailureKind(report: SdFailureReport, acceleratorBinary: Boolean): SdEngineFailureKind {
    if (!acceleratorBinary) return SdEngineFailureKind.GENERIC
    val crashSignal = report.signal in SD_CRASH_SIGNALS
    return when {
        report.category == SdFailureCategory.ACCELERATOR_FAILURE -> SdEngineFailureKind.ENGINE_CRASH
        report.category == SdFailureCategory.UNKNOWN_NATIVE_FAILURE -> SdEngineFailureKind.ENGINE_CRASH
        crashSignal && report.category == SdFailureCategory.NATIVE_ABORT -> SdEngineFailureKind.ENGINE_CRASH
        else -> SdEngineFailureKind.GENERIC
    }
}

private val SD_CRASH_SIGNALS = setOf(4, 6, 7, 11)

/** Engine-aware replacement for [sdNativeFailureMessage]; falls back to it for non-engine failures. */
fun sdEngineFailureMessage(context: Context, sdBinary: File, report: SdFailureReport): String {
    val engine = sdEngineNameForBinary(sdBinary.name)
    if (engine == null ||
        sdEngineFailureKind(report, DeviceAcceleration.isAcceleratorBinary(sdBinary)) != SdEngineFailureKind.ENGINE_CRASH
    ) {
        return sdNativeFailureMessage(context, report)
    }
    logSdEngineCrash(engine, report)
    val base = context.getString(R.string.sd_engine_error_crash, context.getString(engine.labelRes))
    val tail = sdEngineLastOutputSnippet(report.recentNativeOutput) ?: return base
    return base + "\n" + context.getString(R.string.sd_engine_last_output, tail)
}

private const val SD_ENGINE_LOG_TAG = "SdEngine"
private const val SD_ENGINE_SNIPPET_MAX_CHARS = 200
private const val SD_ENGINE_LOG_LINES = 20

/** Last 1-2 non-blank native lines joined, at most 200 chars, or null when there is no output. */
fun sdEngineLastOutputSnippet(recent: List<String>): String? {
    val lines = recent.map { it.trim() }.filter { it.isNotEmpty() }.takeLast(2)
    if (lines.isEmpty()) return null
    val joined = lines.joinToString(" | ")
    return if (joined.length > SD_ENGINE_SNIPPET_MAX_CHARS) joined.takeLast(SD_ENGINE_SNIPPET_MAX_CHARS) else joined
}

/** Exit code/signal plus the last 20 native lines to [DebugLog] and logcat (tag `SdEngine`). */
private fun logSdEngineCrash(engine: SdEngineName, report: SdFailureReport) {
    val exit = AcceleratorDiagnostics.describeExit(report.exitCode)
    val tail = report.recentNativeOutput.map { it.trim() }.filter { it.isNotEmpty() }.takeLast(SD_ENGINE_LOG_LINES)
    val header = "SdEngine: ${engine.name} crashed: $exit category=${report.category} lastLines=${tail.size}"
    DebugLog.log(header)
    runCatching { Log.e(SD_ENGINE_LOG_TAG, header) }
    tail.forEach {
        DebugLog.log("SdEngine: > $it")
        runCatching { Log.e(SD_ENGINE_LOG_TAG, it) }
    }
}

/** Message for a run that exited cleanly but left no image (e.g. OpenCL with no platform). */
fun sdEngineNoImageMessage(context: Context, sdBinary: File): String {
    val engine = sdEngineNameForBinary(sdBinary.name)
        ?: return context.getString(R.string.imagegen_error_output_missing)
    return context.getString(R.string.sd_engine_error_no_image, context.getString(engine.labelRes))
}
