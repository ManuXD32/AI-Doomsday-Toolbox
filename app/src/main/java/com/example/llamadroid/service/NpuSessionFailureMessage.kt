package com.example.llamadroid.service

import android.content.Context
import com.example.llamadroid.R

/**
 * R43 W3: recognises the ggml-hexagon "second NPU session could not be opened" failure (seen on v75 phones)
 * and builds the explicit-engine failure message, so the user is told to set NPU sessions to 1.
 */
internal object NpuSessionFailureMessage {
    private val htpSession = Regex("""HTP([1-9]\d*)\s+failed to (?:open|reserve)""")
    private val genericSession = Regex("""failed to open session|new-sess""", RegexOption.IGNORE_CASE)

    /** Session number N (1-based, from the HTP index) when [reason] is an NPU session failure, else null. */
    fun sessionNumber(reason: String?, npuSessions: Int = 1): Int? {
        if (reason.isNullOrBlank()) return null
        htpSession.find(reason)?.let { return it.groupValues[1].toInt() + 1 }
        if (npuSessions > 1 && genericSession.containsMatchIn(reason)) return npuSessions
        return null
    }

    fun isIovaFailureWithNoHost(reason: String?, noHostApplied: Boolean, iovaSeen: Boolean = false): Boolean =
        noHostApplied && (iovaSeen || HexagonNoHost.isIovaFailure(reason))

    /** True when the launch carried a draft model (speculative draft file or MTP draft). */
    fun hasDraft(config: LlamaConfig): Boolean =
        !config.draftModelPath.isNullOrBlank() || config.speculativeMode == LlamaSpeculativeMode.DRAFT_MTP

    fun isSessionFailure(reason: String?, npuSessions: Int = 1): Boolean = sessionNumber(reason, npuSessions) != null

    /** Failure text for an explicit engine: NPU-session specific when it matches, else the generic engine text. */
    fun explicitFailure(
        context: Context,
        engine: String,
        reason: String,
        npuSessions: Int = 1,
        noHostApplied: Boolean = false,
        iovaSeen: Boolean = false,
        hasDraft: Boolean = false
    ): String {
        val n = sessionNumber(reason, npuSessions)
        // R44 W3: IOVA exhaustion that persists with --no-host means the model cannot fit the NPU address space.
        // R45 L4: a draft model (spec draft / MTP draft file) takes NPU address space too; turn it off first.
        if (isIovaFailureWithNoHost(reason, noHostApplied, iovaSeen) && hasDraft) return context.getString(R.string.r45_npu_iova_draft_failed)
        if (isIovaFailureWithNoHost(reason, noHostApplied, iovaSeen)) return context.getString(R.string.llm_npu_iova_no_host_failed)
        return if (n != null) context.getString(R.string.llm_npu_session_failed, n)
        else context.getString(R.string.llm_engine_failed_explicit, engine, reason)
    }
}
