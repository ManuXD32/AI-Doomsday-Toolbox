package com.example.llamadroid.service

import com.example.llamadroid.service.ram.GgufExpertBytesReader
import com.example.llamadroid.service.ram.GgufExpertFacts
import java.io.File

/** Numbers behind the large-MoE card; [verdict] is the fixed headline, no speed promise is made. */
data class LlamaMoeAdvice(
    val expertBytes: Long,
    val freeBytes: Long,
    /** Estimated expert bytes one token needs: expert bytes x used / count. */
    val bytesPerToken: Long
)

/**
 * Pure advisor for MoE models whose routed experts exceed free RAM (R41 W6). It states facts and
 * recommendations only; the default "Model file access: Normal" is the recommended setting.
 */
object LlamaMoeAdvisor {
    private const val GB = 1024.0 * 1024.0 * 1024.0

    /** Advice when [facts] describe a MoE whose expert bytes exceed [memAvailableBytes]; else null. */
    fun advise(facts: GgufExpertFacts?, memAvailableBytes: Long): LlamaMoeAdvice? {
        if (facts == null || !facts.isMoe || memAvailableBytes < 0L) return null
        if (facts.expertBytes <= memAvailableBytes) return null
        return LlamaMoeAdvice(
            expertBytes = facts.expertBytes,
            freeBytes = memAvailableBytes,
            bytesPerToken = bytesPerToken(facts)
        )
    }

    fun bytesPerToken(facts: GgufExpertFacts): Long {
        if (facts.expertCount <= 0 || facts.expertUsedCount <= 0) return facts.expertBytes
        val used = facts.expertUsedCount.coerceAtMost(facts.expertCount)
        return (facts.expertBytes.toDouble() * used / facts.expertCount).toLong()
    }

    fun gb(bytes: Long): Double = bytes / GB

    /** Blocking (reads GGUF headers); call from an IO dispatcher. */
    fun load(modelPath: String, memAvailableBytes: Long): LlamaMoeAdvice? =
        advise(GgufExpertBytesReader.read(File(modelPath)), memAvailableBytes)
}
