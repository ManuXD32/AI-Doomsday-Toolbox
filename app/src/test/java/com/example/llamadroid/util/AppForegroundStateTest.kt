package com.example.llamadroid.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppForegroundStateTest {
    @Test
    fun countsStartAndStop() {
        val c = StartedActivityCounter()
        assertTrue(c.started())
        assertFalse(c.stopped())
    }

    @Test
    fun rotationKeepsForegroundWhenNewActivityStartsFirst() {
        val c = StartedActivityCounter()
        c.started()
        assertTrue(c.started())
        assertTrue(c.stopped())
        assertFalse(c.stopped())
    }

    @Test
    fun extraStopDoesNotGoNegative() {
        val c = StartedActivityCounter()
        assertFalse(c.stopped())
        assertTrue(c.started())
    }
}
