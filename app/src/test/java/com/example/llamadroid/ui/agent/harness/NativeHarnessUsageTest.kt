package com.example.llamadroid.ui.agent.harness

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class NativeHarnessUsageTest {
    @Test
    fun parsesSessionTokenUsageProjectionBuckets() {
        val usage = harnessParseTokenUsageProjection(buildJsonObject {
            put("uncachedInputTokens", 120)
            put("outputTokens", 30)
            put("cacheReadTokens", 40)
            put("cacheWriteTokens", 5)
        })

        assertNotNull(usage)
        assertEquals(195L, usage?.total)
        assertEquals(165L, usage?.billedInputTokens)
        assertEquals(true, usage?.cacheMetricsKnown)
        assertEquals(24, usage?.cacheHitPercent)
    }

    @Test
    fun parsesTurnUsageIncludingReasoningAndKeepsEmptyAssistantUsage() {
        val item = harnessParseEvent(buildJsonObject {
            put("type", "assistant/message")
            put("seq", 8)
            putJsonObject("data") {
                putJsonObject("message") {
                    put("id", "message-8")
                    put("content", "")
                }
                putJsonObject("usage") {
                    put("inputTokens", 20)
                    put("outputTokens", 12)
                    put("totalTokens", 32)
                    put("reasoningTokens", 4)
                }
            }
        })

        assertNotNull(item)
        assertEquals("message-8", item?.messageId)
        assertEquals(32L, item?.usage?.total)
        assertEquals(4L, item?.usage?.reasoningTokens)
    }

    @Test
    fun parsesContextPressureBreakdownAndWholeSessionStats() {
        val usage = harnessParseUsageProjections(buildJsonObject {
            putJsonObject("tokenUsage") {
                put("uncachedInputTokens", 120)
                put("outputTokens", 30)
                put("cacheReadTokens", 40)
                put("cacheWriteTokens", 5)
            }
            putJsonObject("contextPressure") {
                put("pressureTokens", 104)
                put("projectedTokens", 122)
                put("contextWindow", 128000)
            }
            putJsonObject("contextBreakdown") {
                put("systemTokens", 17)
                put("toolsTokens", 8)
                put("messageTokens", 4427)
            }
            putJsonObject("sessionStats") {
                put("turns", 75)
                put("steps", 87)
                put("llmMs", 69600)
                put("toolMs", 24800)
                put("ttftMs", 1200)
                put("ttftSteps", 4)
                put("decodeMs", 1800)
                put("decodeTokens", 708)
            }
        })

        assertEquals(122L, usage?.contextPressure?.projectedTokens)
        assertEquals(0, usage?.contextPressure?.occupancyPercent)
        assertEquals(4427L, usage?.contextBreakdown?.messageTokens)
        assertEquals(75L, usage?.sessionStats?.turns)
        assertEquals(708L, usage?.sessionStats?.decodeTokens)
        assertEquals(50, usage?.contextPressure?.copy(projectedTokens = 50, contextWindow = 100)?.occupancyPercent)
        assertEquals(24, usage?.cacheHitPercent)
        assertEquals(393.3333333333333, usage?.tokensPerSecond ?: 0.0, 0.000001)
    }

    @Test
    fun liveTokenProjectionKeepsOtherUsageProjections() {
        val state = NativeHarnessUiState(
            contextPressure = HarnessContextPressureUi(contextWindow = 128_000),
            contextBreakdown = HarnessContextBreakdownUi(1, 2, 3),
            sessionStats = HarnessSessionStatsUi(4, 5, 6, 7, 8, 9, 10, 11)
        )

        val updated = state.withHarnessProjection(
            "tokenUsage",
            buildJsonObject {
                put("uncachedInputTokens", 20)
                put("outputTokens", 10)
            }
        )

        assertEquals(20L, updated.tokenUsage?.inputTokens)
        assertEquals(128_000L, updated.contextPressure?.contextWindow)
        assertEquals(3L, updated.contextBreakdown?.messageTokens)
        assertEquals(4L, updated.sessionStats?.turns)
    }

    private fun statsFormat(part: HarnessStatsPart): String = when (part) {
        is HarnessStatsPart.Turns -> "${part.count} turn" + if (part.count == 1L) "" else "s"
        is HarnessStatsPart.Steps -> "${part.count} step" + if (part.count == 1L) "" else "s"
        is HarnessStatsPart.TtftMs -> "TTFT ${part.ms}ms"
        is HarnessStatsPart.TokensPerSecond -> "${part.value} tok/s"
        is HarnessStatsPart.CachePercent -> "Cache ${part.percent}%"
    }

    @Test
    fun statsLineJoinsKnownPartsInOrder() {
        val stats = HarnessSessionStatsUi(1, 3, 0, 0, 816, 1, 1000, 570)
        val usage = HarnessTokenUsageUi(
            inputTokens = 56, outputTokens = 10, cacheReadTokens = 44, cacheMetricsKnown = true,
            sessionStats = stats,
        )
        val summary = HarnessUsageSummaryUi(usage, null, null, stats)
        assertEquals(
            "1 turn \u00B7 3 steps \u00B7 TTFT 816ms \u00B7 570 tok/s \u00B7 Cache 44%",
            harnessStatsLine(summary, ::statsFormat),
        )
    }

    @Test
    fun statsLineOmitsUnknownParts() {
        assertEquals("", harnessStatsLine(HarnessUsageSummaryUi(null, null, null, null), ::statsFormat))
        val stats = HarnessSessionStatsUi(2, 0, 0, 0, 0, 0, 0, 0)
        assertEquals("2 turns", harnessStatsLine(HarnessUsageSummaryUi(null, null, null, stats), ::statsFormat))
    }

    @Test
    fun cachePercentIsKnownWhenOnlyCacheReadIsPresent() {
        val usage = harnessParseTokenUsageProjection(buildJsonObject {
            put("uncachedInputTokens", 60)
            put("outputTokens", 5)
            put("cacheReadTokens", 40)
        })

        assertEquals(true, usage?.cacheMetricsKnown)
        assertEquals(0L, usage?.cacheWriteTokens)
        assertEquals(100L, usage?.billedInputTokens)
        assertEquals(40, usage?.cacheHitPercent)
    }

    @Test
    fun cachePercentIsNullWithoutReadAndStaysWithinBounds() {
        val unknown = harnessParseTokenUsageProjection(buildJsonObject {
            put("uncachedInputTokens", 60)
            put("outputTokens", 5)
        })
        assertEquals(null, unknown?.cacheHitPercent)
        assertEquals(
            null,
            HarnessTokenUsageUi(0, 0, cacheMetricsKnown = true).cacheHitPercent,
        )
        assertEquals(
            100,
            HarnessTokenUsageUi(0, 0, cacheReadTokens = 50, cacheMetricsKnown = true).cacheHitPercent,
        )
    }

    @Test
    fun sessionTotalsComeOnlyFromProjectionNotFromEvents() {
        val state = NativeHarnessUiState().withHarnessProjection(
            "tokenUsage",
            buildJsonObject {
                put("uncachedInputTokens", 500)
                put("outputTokens", 50)
                put("cacheReadTokens", 100)
            },
        )
        assertEquals(500L, state.tokenUsage?.inputTokens)
        // A per-turn usage on an assistant event parses to the item only; it is the controller's
        // `event` branch that must not copy it into session totals (it no longer does).
        val item = harnessParseEvent(buildJsonObject {
            put("type", "assistant/message")
            put("seq", 9)
            putJsonObject("data") {
                putJsonObject("message") { put("id", "m9"); put("content", "x") }
                putJsonObject("usage") { put("inputTokens", 7); put("outputTokens", 3); put("totalTokens", 10) }
            }
        })
        assertEquals(7L, item?.usage?.inputTokens)
        assertEquals(500L, state.tokenUsage?.inputTokens)
    }

    @Test
    fun turnUsageWithCacheReadButNoCacheWriteIsKnownAndCountsWriteAsZero() {
        fun event(seq: Int, type: String, build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) =
            nativeHarnessEventEnvelope(buildJsonObject {
                put("type", type)
                put("seq", seq)
                putJsonObject("data", build)
            })!!
        val events = listOf(
            event(1, "turn/start") { put("turn", 1) },
            event(2, "step/start") { put("turn", 1); put("step", 1) },
            event(3, "assistant/message") {
                put("turn", 1); put("step", 1)
                putJsonObject("usage") {
                    put("inputTokens", 60)
                    put("outputTokens", 5)
                    put("cacheReadTokens", 40)
                }
            },
            event(4, "step/end") { put("turn", 1); put("step", 1) },
            event(5, "turn/end") { put("turn", 1) },
        )
        val usage = projectNativeHarnessTurnUsage(events)
        assertNotNull(usage)
        assertEquals(true, usage?.cacheMetricsKnown)
        assertEquals(0L, usage?.cacheWriteTokens)
        assertEquals(105L, usage?.total)
        assertEquals(40, usage?.cacheHitPercent)
    }
}
