package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SdStageTimingsTest {
    @Test
    fun parsesStageDurationsAndDetections() {
        val t = SdStageTimings()
            .withLine("get_learned_condition completed, taking 1.25s")
            .withLine("sampling completed, taking 12.5s")
            .withLine("decode_first_stage completed, taking 3s")
            .withLine("ADetailer detected 2 object(s)")
        assertEquals(1250L, t.conditioningMs)
        assertEquals(12500L, t.samplingMs)
        assertEquals(3000L, t.decodingMs)
        assertEquals(2, t.adetailerDetected)
    }

    @Test
    fun ignoresLinesWithoutDuration() {
        val t = SdStageTimings().withLine("sampling step 3/8")
        assertNull(t.samplingMs)
    }
}
