package com.example.llamadroid.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SdOutputSanityTest {
    @Test fun pureWhiteIsBlank() = assertTrue(SdOutputSanity.isBlank(IntArray(1000) { -1 }))

    @Test fun nearUniformWithinToleranceIsBlank() =
        assertTrue(SdOutputSanity.isBlank(IntArray(1000) { if (it % 2 == 0) 0xFF808080.toInt() else 0xFF828281.toInt() }))

    @Test fun onePercentOutliersStillBlank() =
        assertTrue(SdOutputSanity.isBlank(IntArray(1000) { if (it < 5) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }))

    @Test fun gradientIsNotBlank() =
        assertFalse(SdOutputSanity.isBlank(IntArray(256) { (0xFF shl 24) or (it shl 16) or (it shl 8) or it }))

    @Test fun halfAndHalfIsNotBlank() =
        assertFalse(SdOutputSanity.isBlank(IntArray(100) { if (it < 50) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }))

    @Test fun emptyIsBlank() = assertTrue(SdOutputSanity.isBlank(IntArray(0)))
}
