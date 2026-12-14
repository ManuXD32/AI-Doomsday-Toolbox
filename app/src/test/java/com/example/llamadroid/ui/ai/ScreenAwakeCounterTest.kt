package com.example.llamadroid.ui.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenAwakeCounterTest {
    private val transitions = mutableListOf<Boolean>()
    private val counter = ScreenAwakeCounter { held, _ -> transitions += held }

    @Test
    fun flagClearsOnlyWhenLastTokenReleased() {
        val a = counter.acquire("a")
        val b = counter.acquire("b")
        assertEquals(listOf(true), transitions)
        counter.release(a)
        assertTrue(counter.isHeld)
        assertEquals(listOf(true), transitions)
        counter.release(b)
        assertFalse(counter.isHeld)
        assertEquals(listOf(true, false), transitions)
    }

    @Test
    fun everyReleaseOrderKeepsFlagUntilLast() {
        val orders = listOf(listOf(0, 1, 2), listOf(0, 2, 1), listOf(1, 0, 2), listOf(1, 2, 0), listOf(2, 0, 1), listOf(2, 1, 0))
        for (order in orders) {
            val c = ScreenAwakeCounter { _, _ -> }
            val tokens = List(3) { c.acquire("t$it") }
            order.forEachIndexed { i, idx ->
                c.release(tokens[idx])
                assertEquals(i < 2, c.isHeld)
            }
        }
    }

    @Test
    fun doubleReleaseIsIgnored() {
        val a = counter.acquire("a")
        val b = counter.acquire("b")
        assertTrue(counter.release(a))
        assertFalse(counter.release(a))
        assertTrue(counter.isHeld)
        assertEquals(1, counter.count)
        counter.release(b)
        assertEquals(listOf(true, false), transitions)
    }

    @Test
    fun startupGuardReleasingAfterJobAcquireKeepsFlag() {
        val guard = counter.acquire("startup_guard")
        val job = counter.acquire("generation_job")
        counter.release(guard) // 30 s later
        assertTrue(counter.isHeld)
        assertEquals(listOf(true), transitions)
        counter.release(job)
        assertEquals(listOf(true, false), transitions)
    }
}
