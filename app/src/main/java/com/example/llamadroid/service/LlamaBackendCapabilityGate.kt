package com.example.llamadroid.service

import android.content.Context
import com.example.llamadroid.R
import com.example.llamadroid.service.ram.GgufMoeSlotReader
import java.io.File

/**
 * Launch gates for settings the selected backend cannot honour (R41). Pure decisions plus a thin
 * [require] wrapper that throws like [LlamaEngramPreflight.require].
 */
object LlamaBackendCapabilityGate {
    sealed interface Refusal {
        /** Hexagon KV cache stored as q4_0 (`SET_ROWS` writes only f32/f16/q8_0). */
        data object NpuKvType : Refusal
        /** `--moe-cache-mib` below [minMib]; [suggestedMib] is a usable starting value. */
        data class MoeCacheTooSmall(val minMib: Int, val suggestedMib: Int) : Refusal
    }

    private val KEY_FLAGS = setOf("-ctk", "--cache-type-k")
    private val VALUE_FLAGS = setOf("-ctv", "--cache-type-v")
    private val NO_OFFLOAD_FLAGS = setOf("-nkvo", "--no-kv-offload")
    private val OFFLOAD_FLAGS = setOf("-kvo", "--kv-offload")

    /** Effective (k, v) cache types: custom flags win over the typed setting; null = default f16. */
    internal fun effectiveKvTypes(config: LlamaConfig): Pair<String?, String?> {
        var k = config.kvCacheTypeK.takeIf { config.kvCacheEnabled }
        var v = config.kvCacheTypeV.takeIf { config.kvCacheEnabled }
        val tokens = config.customFlags.orEmpty().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i]
            val eq = t.indexOf('=')
            val name = if (eq > 0) t.substring(0, eq) else t
            val value = if (eq > 0) t.substring(eq + 1) else tokens.getOrNull(i + 1)
            if (name in KEY_FLAGS) k = value
            if (name in VALUE_FLAGS) v = value
            i++
        }
        return k to v
    }

    internal fun kvOffloadOn(config: LlamaConfig): Boolean {
        val tokens = config.customFlags.orEmpty().trim().split(Regex("\\s+"))
        if (tokens.any { it in NO_OFFLOAD_FLAGS }) return false
        if (tokens.any { it in OFFLOAD_FLAGS }) return true
        return LlamaKvOffloadMode.fromValue(config.kvOffloadMode) != LlamaKvOffloadMode.CPU
    }

    /** Minimum `--moe-cache-mib` for one group: (n_expert_used + zero slots + 1) slots (llama-moe-cache.cpp). */
    fun moeCacheFloorMib(expertUsed: Int, bytesPerSlot: Long, cpuShare: Float?): Int {
        val zero = if ((cpuShare ?: 0f) > 0f) minOf(expertUsed, 64) else 0
        val bytes = (expertUsed + zero + 1).toLong() * bytesPerSlot
        return ((bytes + (1L shl 20) - 1) shr 20).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    /** [floorMib] is null when it could not be computed (then the MoE rule never refuses). */
    fun check(isHexagon: Boolean, config: LlamaConfig, floorMib: () -> Int?): Refusal? {
        if (isHexagon && kvOffloadOn(config)) {
            val (k, v) = effectiveKvTypes(config)
            if (k.equals("q4_0", true) || v.equals("q4_0", true)) return Refusal.NpuKvType
        }
        val cache = config.moe.normalized().moeCacheMib
        if (cache > 0) {
            val floor = floorMib()
            if (floor != null && cache < floor) return Refusal.MoeCacheTooSmall(floor, ((floor * 2 + 63) / 64) * 64)
        }
        return null
    }

    fun message(context: Context, refusal: Refusal): String = when (refusal) {
        Refusal.NpuKvType -> context.getString(R.string.llm_gate_npu_kv_q4)
        is Refusal.MoeCacheTooSmall ->
            context.getString(R.string.llm_gate_moe_cache_floor, "${refusal.minMib} MiB", "${refusal.suggestedMib} MiB")
    }

    /** Throws [IllegalStateException] with a localized message when the launch must not start. */
    fun require(context: Context, binary: File, modelPath: String, config: LlamaConfig): LlamaConfig {
        val refusal = check(HexagonLaunchSupport.isHexagonBinary(binary.absolutePath), config) {
            GgufMoeSlotReader.read(File(modelPath))?.let {
                moeCacheFloorMib(it.expertUsed, it.bytesPerExpertSlot, config.moe.moeCacheCpuShare)
            }
        }
        refusal?.let { throw IllegalStateException(message(context, it)) }
        return config
    }
}
