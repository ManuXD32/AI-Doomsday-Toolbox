package com.example.llamadroid.harness

import com.example.llamadroid.harness.runtime.HarnessRuntimeLogEvent
import com.example.llamadroid.harness.runtime.HarnessRuntimeState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Owns the sticky lifecycle error (shown on the Harness start screen) and the dismissible
 * background warning. Every mutation also records a metadata-only diagnostics event
 * (code and operation label only; never paths, messages or content).
 */
internal class HarnessErrorTracker(
    private val environmentId: String,
    private val record: (HarnessRuntimeLogEvent) -> Unit,
) {
    private val mutableError = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = mutableError.asStateFlow()
    private val mutableWarning = MutableStateFlow<String?>(null)
    /** Code of the latest failed background task; never blocks Start and never blocks the UI. */
    val warning: StateFlow<String?> = mutableWarning.asStateFlow()

    /** A lifecycle operation (start/stop/reset/cleanup) failed: sticky until the next operation. */
    fun fail(code: String, event: String = "app_operation_failed", phase: String? = null, generation: String = "app") {
        mutableError.value = code
        safeRecord(HarnessRuntimeLogEvent(event, environmentId, generation, HarnessRuntimeState.FAILED, errorCode = code, phase = phase))
    }

    /** A background coroutine failed: record it and keep a dismissible warning instead of a lifecycle error. */
    fun background(failure: Throwable) {
        val code = harnessLifecycleErrorCode(failure)
        mutableWarning.value = code
        safeRecord(HarnessRuntimeLogEvent("app_background_failed", environmentId, "app", HarnessRuntimeState.FAILED, errorCode = code))
    }

    /** Clears the lifecycle error when an operation begins or succeeds; records only when something was cleared. */
    fun clear() {
        val previous = mutableError.value
        mutableError.value = null
        if (previous != null) {
            safeRecord(HarnessRuntimeLogEvent("app_error_cleared", environmentId, "app", errorCode = previous))
        }
    }

    fun dismissWarning() { mutableWarning.value = null }

    private fun safeRecord(event: HarnessRuntimeLogEvent) {
        try { record(event) } catch (_: Exception) { /* diagnostics must never break the lifecycle */ }
    }
}
