package com.example.llamadroid.service.ram

/** One-line, non-content description of an ensureRoom decision that stops servers (logged and shown in the session log). */
internal object RamStopRecord {
    private const val MIB = 1024L * 1024L

    fun describe(
        estimate: LlamaRamEstimate,
        snapshot: RamSnapshot,
        startingName: String,
        stoppedSessionIds: List<String>,
        idleCandidates: Int
    ): String {
        val kind = if (stoppedSessionIds.isEmpty()) "none-helps" else "stop-idle"
        val parts = "weights ${mib(estimate.weightsBytes)} + kv ${mib(estimate.kvBytes)} + mmproj ${mib(estimate.mmprojBytes)} + " +
            "compute ${mib(estimate.computeBytes)}, pageable ${mib(estimate.pageableWeightBytes)} excluded"
        return "RAM check for $startingName: estimate ${mib(estimate.totalBytes)} ($parts) + margin " +
            "${mib(LlamaRamEstimator.SAFETY_MARGIN_BYTES)} vs available ${mib(snapshot.availBytes)}, " +
            "lowMemory=${snapshot.lowMemory}, plan=$kind, idle=$idleCandidates, stopped=${stoppedSessionIds.joinToString(",").ifEmpty { "-" }}"
    }

    private fun mib(bytes: Long) = "${bytes / MIB} MiB"
}
