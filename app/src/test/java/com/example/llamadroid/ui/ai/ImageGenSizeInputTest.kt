package com.example.llamadroid.ui.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageGenSizeInputTest {
    private val range = 256..1024

    @Test
    fun flagsOnlyNumbersOutsideRange() {
        assertTrue(imageGenDimensionOutOfRange("64", range))
        assertTrue(imageGenDimensionOutOfRange("2048", range))
        assertFalse(imageGenDimensionOutOfRange("512", range))
        assertFalse(imageGenDimensionOutOfRange("", range))
    }

    @Test
    fun commitClampsOrKeepsFallback() {
        assertEquals(256, imageGenDimensionCommit("64", range, 512))
        assertEquals(1024, imageGenDimensionCommit("9999", range, 512))
        assertEquals(640, imageGenDimensionCommit("640", range, 512))
        assertEquals(512, imageGenDimensionCommit("", range, 512))
    }
}
