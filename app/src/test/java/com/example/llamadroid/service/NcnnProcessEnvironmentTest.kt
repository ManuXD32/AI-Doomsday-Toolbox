package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Test

class NcnnProcessEnvironmentTest {
    @Test
    fun appliesKmpAffinityDisabledToMapAndBuilder() {
        val map = mutableMapOf<String, String>()
        NcnnProcessEnvironment.apply(map)
        assertEquals("disabled", map["KMP_AFFINITY"])

        val builder = NcnnProcessEnvironment.apply(ProcessBuilder("true"))
        assertEquals("disabled", builder.environment()["KMP_AFFINITY"])
    }
}
