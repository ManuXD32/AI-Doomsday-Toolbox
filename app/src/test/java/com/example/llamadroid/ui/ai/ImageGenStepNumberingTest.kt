package com.example.llamadroid.ui.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageGenStepNumberingTest {
    @Test
    fun existingImageNumbersOneToFour() {
        val m = ADetailerInputMode.EXISTING_IMAGE
        assertEquals(listOf(1, 2, 3, 4), ADetailerStep.entries.map { adetailerStepNumber(it, m) })
    }

    @Test
    fun newImageSkipsSourceAndStaysConsecutive() {
        val m = ADetailerInputMode.GENERATED_IMAGE
        assertEquals(1, adetailerStepNumber(ADetailerStep.WORKFLOW, m))
        assertEquals(null, adetailerStepNumber(ADetailerStep.SOURCE, m))
        assertEquals(2, adetailerStepNumber(ADetailerStep.DETECTOR, m))
        assertEquals(3, adetailerStepNumber(ADetailerStep.PROMPT, m))
    }

    @Test
    fun renumberReplacesBakedPrefix() {
        assertEquals("2. Choose detector", renumberStepLabel("3. Choose detector", 2))
        assertEquals("3. Elige", renumberStepLabel("Elige", 3))
    }
}
