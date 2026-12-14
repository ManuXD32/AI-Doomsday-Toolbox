package com.example.llamadroid.service

import android.content.Context
import com.example.llamadroid.R
import java.io.File

private val SD_CTX_CREATE_ONLY = Regex("sd_ctx_create failed|new_sd_ctx_t failed", RegexOption.IGNORE_CASE)

/**
 * True when a distributed run (enabled, with RPC helpers) exited with a plain error code and the native
 * output has no `[E]`/`[ERROR]` line other than "sd_ctx_create failed" (or no error line at all).
 */
fun isSdDistributedStartFailure(report: SdFailureReport, runtime: SdDistributedRuntimeConfig?): Boolean {
    if (runtime == null || !runtime.enabled || !runtime.hasRpcServers) return false
    if (report.exitCode == 0 || report.signal != null) return false
    if (report.category != SdFailureCategory.UNKNOWN_NATIVE_FAILURE) return false
    val errorLines = report.recentNativeOutput.map { it.trim() }.filter {
        it.startsWith("[E]") || it.startsWith("[ERROR]", ignoreCase = true)
    }
    return errorLines.all { SD_CTX_CREATE_ONLY.containsMatchIn(it) } &&
        (errorLines.isNotEmpty() || report.recentNativeOutput.any { SD_CTX_CREATE_ONLY.containsMatchIn(it) } ||
            report.recentNativeOutput.none { it.isNotBlank() })
}

/** Helper endpoints as a readable comma-separated list. */
fun sdDistributedHelperList(rpcServers: String): String =
    rpcServers.split(',').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")

/**
 * M22: distributed-aware replacement for [sdEngineExitMessage]; names the helpers and memory budgets when the
 * engine could not start, otherwise defers to the engine/native wording.
 */
fun sdDistributedExitMessage(
    context: Context,
    sdBinary: File,
    report: SdFailureReport,
    runtime: SdDistributedRuntimeConfig?
): String {
    if (runtime == null || !isSdDistributedStartFailure(report, runtime)) {
        return sdEngineExitMessage(context, sdBinary, report)
    }
    val budgets = runtime.maxVramSpec.trim().ifEmpty { context.getString(R.string.sd_distributed_budget_auto) }
    return context.getString(R.string.sd_distributed_start_failed, sdDistributedHelperList(runtime.rpcServers), budgets)
}
