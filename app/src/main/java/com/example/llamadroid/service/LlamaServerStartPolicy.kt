package com.example.llamadroid.service

import com.example.llamadroid.data.binary.RequestedLlamaBinary
import com.example.llamadroid.R
import java.io.File
import java.util.Locale

/**
 * Pure decisions for starting llama-server on an accelerator engine (R36 H2).
 *
 * Rule: an explicitly chosen GPU/NPU engine never falls back to CPU silently. It fails with a visible error naming the
 * engine and the native reason. Only an Automatic choice keeps the CPU fallback, with a visible notice.
 */
internal object LlamaServerStartPolicy {
    const val REASON_MAX_CHARS = 200

    enum class CandidateOutcome { BACKEND_UNAVAILABLE, DEGRADED, STOPPED, EXITED_BEFORE_READY, DONE }
    enum class CpuSpeculative { KEEP, DROP, SKIP_BINARY }

    /** True when the effective selection is a GPU/NPU engine picked by the user (profile or global), not Auto/CPU. */
    fun isExplicitAccelerator(selection: String?, primaryIsAccelerator: Boolean): Boolean =
        primaryIsAccelerator && when (RequestedLlamaBinary.fromPreference(selection)) {
            RequestedLlamaBinary.OPENCL, RequestedLlamaBinary.VULKAN, RequestedLlamaBinary.HEXAGON -> true
            else -> false
        }

    /**
     * R35: the server card's own engine wins; a card without one inherits the global General selection.
     * Must be resolved by the caller at start time (in the app process) so another process never reads a stale value.
     */
    fun resolveSelection(cardSelection: String?, globalSelection: String?): String? = cardSelection ?: globalSelection

    /** R36: the selection names a GPU/NPU engine but the resolved binary is not an accelerator (module missing or unsupported). */
    fun explicitEngineMissing(selection: String?, resolvedIsAccelerator: Boolean): Boolean =
        !resolvedIsAccelerator && isExplicitAccelerator(selection, true)

    /** Explicit engines try only the chosen binary (no switch to another accelerator); Auto may try alternates. */
    fun candidates(
        primary: File,
        primaryIsAccelerator: Boolean,
        explicit: Boolean,
        accelerators: () -> List<File>,
        supportsSpeculative: (File) -> Boolean
    ): List<File> =
        if (!primaryIsAccelerator || explicit) listOf(primary)
        else (listOf(primary) + accelerators()).distinctBy { it.absolutePath }.filter(supportsSpeculative)

    fun allowCpuFallback(explicit: Boolean): Boolean = !explicit

    fun classify(result: ProcessRunResult, isAccelerator: Boolean): CandidateOutcome = when {
        result.acceleratorBackendUnavailable && isAccelerator -> CandidateOutcome.BACKEND_UNAVAILABLE
        result.acceleratorBackendDegraded && isAccelerator -> CandidateOutcome.DEGRADED
        result.stoppedIntentionally -> CandidateOutcome.STOPPED
        !result.becameReady && isAccelerator -> CandidateOutcome.EXITED_BEFORE_READY
        else -> CandidateOutcome.DONE
    }

    /** What a CPU fallback binary does with the requested speculative mode. */
    fun cpuSpeculative(
        mode: LlamaSpeculativeMode?,
        supportsMtp: Boolean,
        supportsDflash: Boolean,
        supportsDspark: Boolean
    ): CpuSpeculative = when {
        mode == LlamaSpeculativeMode.DRAFT_MTP && !supportsMtp -> CpuSpeculative.DROP
        mode?.isDflash == true && !supportsDflash -> CpuSpeculative.SKIP_BINARY
        mode == LlamaSpeculativeMode.DRAFT_DSPARK && !supportsDspark -> CpuSpeculative.SKIP_BINARY
        else -> CpuSpeculative.KEEP
    }

    /** Language-neutral engine label for messages. */
    fun engineLabel(file: File?): String {
        val name = file?.name?.lowercase(Locale.US).orEmpty()
        return when {
            "hexagon" in name -> "NPU (Hexagon)"
            "opencl" in name -> "GPU (OpenCL)"
            "vulkan" in name -> "GPU (Vulkan)"
            else -> file?.name ?: "accelerator"
        }
    }

    private val ERROR_MARKERS = listOf("out of iova", "fastrpc_mmap failed", "error", "failed", "unavailable", "terminating")

    /** First native output line that explains the failure (preferring the IOVA lines), <= 200 chars; no message content. */
    fun nativeReason(recentOutput: List<String>, startupFailure: String?, exceptionMessage: String?): String {
        val line = ERROR_MARKERS.firstNotNullOfOrNull { marker ->
            recentOutput.firstOrNull { it.contains(marker, ignoreCase = true) }
        }
        val raw = line ?: startupFailure?.takeIf { it.isNotBlank() } ?: exceptionMessage?.takeIf { it.isNotBlank() }
            ?: "exited before the server became ready"
        return raw.trim().replace(Regex("\\s+"), " ").take(REASON_MAX_CHARS)
    }

    /** A string resource plus its format arguments, resolved by the service (keeps this object Context-free). */
    data class Msg(val res: Int, val args: List<Any> = emptyList())

    data class PreflightResult(
        val primary: File,
        val speculativeMode: LlamaSpeculativeMode?,
        val warnings: List<Msg>,
        val error: Msg?
    )

    /** Speculative-mode / distributed-fit compatibility of the chosen binary, with the CPU binary as the alternative. */
    suspend fun preflight(
        mode: LlamaSpeculativeMode?,
        hasRpcWorkers: Boolean,
        binary: File,
        cpuBinary: suspend () -> File?,
        supports: (LlamaSpeculativeMode, File) -> Boolean,
        supportsFit: (File) -> Boolean,
        keepEngine: Boolean = false
    ): PreflightResult {
        var primary = binary
        var current = mode
        val warnings = mutableListOf<Msg>()
        fun fail(res: Int) = PreflightResult(primary, current, warnings, Msg(res, listOf(primary.name)))
        if (current == LlamaSpeculativeMode.DRAFT_MTP && !supports(LlamaSpeculativeMode.DRAFT_MTP, binary)) {
            val cpu = cpuBinary()
            if (!keepEngine && cpu != null && cpu.absolutePath != binary.absolutePath && supports(LlamaSpeculativeMode.DRAFT_MTP, cpu)) {
                warnings += Msg(R.string.llama_server_mtp_cpu_fallback, listOf(binary.name, cpu.name))
                primary = cpu
            } else {
                warnings += Msg(R.string.llama_server_mtp_disabled, listOf(binary.name))
                current = null
            }
        }
        val dflashMode = current?.takeIf { it.isDflash }
        if (dflashMode != null && !supports(dflashMode, primary)) {
            val cpu = cpuBinary()
            if (!keepEngine && cpu != null && cpu.absolutePath != primary.absolutePath && supports(dflashMode, cpu)) {
                warnings += Msg(R.string.llama_server_dflash_cpu_fallback, listOf(primary.name, cpu.name))
                primary = cpu
            } else {
                return fail(R.string.llama_server_dflash_unsupported)
            }
        }
        if (current == LlamaSpeculativeMode.DRAFT_DSPARK && !supports(LlamaSpeculativeMode.DRAFT_DSPARK, primary)) {
            return fail(R.string.llama_server_dspark_unsupported)
        }
        if (hasRpcWorkers && !supportsFit(primary)) return fail(R.string.llama_server_fit_unsupported)
        return PreflightResult(primary, current, warnings, null)
    }

    /** OpenCL/Vulkan/Hexagon backend is missing or the session could not start (the accelerator cannot be used). */
    fun isBackendUnavailableLog(line: String): Boolean {
        val lower = line.lowercase()
        return lower.contains("ggml_opencl: platform ids not available") ||
            lower.contains("no usable gpu found") ||
            lower.contains("--gpu-layers option will be ignored") ||
            lower.contains("ggml-hex:") && (
                lower.contains("failed to open session") ||
                    lower.contains("failed to reserve new session") ||
                    lower.contains("failed to start session")
                )
    }

    /** One-off OpenCL MTP diagnostic hint for a log line, or null. */
    fun openClMtpDiagnosticLog(line: String): Int? {
        val lower = line.lowercase()
        return when {
            lower.contains("does not have support for op top_k") -> R.string.llama_server_opencl_mtp_top_k_warning
            lower.contains("failed to measure draft model memory") ||
                lower.contains("failed to create llama_context from model") ->
                R.string.llama_server_opencl_mtp_memory_probe_warning
            lower.contains("failed to load") && lower.contains("is a directory") ->
                R.string.llama_server_opencl_backend_path_warning
            else -> null
        }
    }
}
