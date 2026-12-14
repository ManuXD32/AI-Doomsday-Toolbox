package com.example.llamadroid.ui.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageGenRepairStrengthTest {
    @Test
    fun modeStrengthKeepsRepairSeparateFromTransform() {
        assertEquals(0.75f, modeStrength(IMAGE_GEN_MODE_INPAINT, 0.40f, 0.75f), 0f)
        assertEquals(0.40f, modeStrength(IMAGE_GEN_MODE_IMG2IMG, 0.40f, 0.75f), 0f)
    }

    @Test
    fun repairDefaultIsIndependentOfLegacyStrengthKey() {
        assertEquals(0.75f, DEFAULT_REPAIR_STRENGTH, 0f)
    }
}
