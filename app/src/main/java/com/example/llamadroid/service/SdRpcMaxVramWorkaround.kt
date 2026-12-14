package com.example.llamadroid.service

import com.example.llamadroid.util.DebugLog
import java.util.Locale

private val rpcBudgetEntry = Regex("^rpc\\d+=(.*)$", RegexOption.IGNORE_CASE)

@Volatile
private var rpcWorkaroundLogged = false

/**
 * Native bug workaround: the bundled sd binary (f93d45b) fails `sd_ctx_create` silently when `--max-vram` contains
 * an `RPC<n>=` entry (alone or mixed with `cpu=`), but accepts a plain value. When the spec has RPC entries, return
 * the LARGEST RPC GiB value as one plain value (placement already respects each device's budget, so a smaller cap
 * could break a planned placement); non-RPC entries are dropped because the binary rejects mixing. Specs without
 * RPC entries are returned unchanged. Only the argv is rewritten; planner/UI/metadata keep the original spec.
 * Remove when the sd binary accepts RPC device budgets.
 */
fun sdRpcSafeMaxVramSpec(spec: String): String {
    val entries = spec.split(',').map { it.trim() }
    val values = entries.mapNotNull { e ->
        rpcBudgetEntry.matchEntire(e)?.groupValues?.get(1)?.trim()?.toDoubleOrNull()
    }
    if (entries.none { rpcBudgetEntry.matches(it) }) return spec
    val max = values.maxOrNull() ?: return spec
    val rounded = kotlin.math.round(max * 10.0) / 10.0
    return if (rounded % 1.0 == 0.0) rounded.toLong().toString() else String.format(Locale.US, "%.1f", rounded)
}

/** [sdRpcSafeMaxVramSpec] plus a one-time DebugLog line describing the rewrite. */
fun sdRpcSafeMaxVramSpecLogged(spec: String): String {
    val safe = sdRpcSafeMaxVramSpec(spec)
    if (safe != spec && !rpcWorkaroundLogged) {
        rpcWorkaroundLogged = true
        DebugLog.log("[SdRpcMaxVram] sd binary rejects RPC<n>= in --max-vram; rewrote '$spec' to '$safe'")
    }
    return safe
}
