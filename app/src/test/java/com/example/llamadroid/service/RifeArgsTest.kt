package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Test

class RifeArgsTest {
    private fun cfg(s: Boolean = false, t: Boolean = false, u: Boolean = false) =
        VideoInterpolationConfig(inputPath = "i", outputPath = "o", spatialTta = s, temporalTta = t, uhdMode = u)

    @Test fun noFlagsByDefault() = assertEquals(emptyList<String>(), RifeArgs.qualityFlags(cfg()))
    @Test fun spatialIsX() = assertEquals(listOf("-x"), RifeArgs.qualityFlags(cfg(s = true)))
    @Test fun temporalIsZ() = assertEquals(listOf("-z"), RifeArgs.qualityFlags(cfg(t = true)))
    @Test fun allFlags() = assertEquals(listOf("-x", "-z", "-u"), RifeArgs.qualityFlags(cfg(true, true, true)))
    @Test fun threadSpecSanitized() {
        assertEquals("2:4:2", RifeArgs.sanitizedThreadSpec(" 2:4:2 "))
        assertEquals("1:2:2", RifeArgs.sanitizedThreadSpec(""))
        assertEquals("1:2:2", RifeArgs.sanitizedThreadSpec("a:b"))
        assertEquals("1:2:2", RifeArgs.sanitizedThreadSpec("0:2:2"))
        assertEquals("1:2:2", RifeArgs.sanitizedThreadSpec(null))
    }
}
