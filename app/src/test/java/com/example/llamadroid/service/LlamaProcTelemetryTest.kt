package com.example.llamadroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlamaProcTelemetryTest {
    @Test fun ioReadBytes() {
        assertEquals(4096L, LlamaProcParsers.parseIoReadBytes("rchar: 9\nread_bytes: 4096\nwrite_bytes: 1\n"))
        assertNull(LlamaProcParsers.parseIoReadBytes(null))
        assertNull(LlamaProcParsers.parseIoReadBytes("rchar: 9\n"))
    }

    @Test fun statHandlesCommWithSpacesAndParens() {
        // fields after comm: state ppid pgrp session tty tpgid flags minflt cminflt majflt cmajflt utime stime
        val s = "123 (llama (x) server) S 1 2 3 4 5 6 700 0 55 0 100 40 0 0"
        assertEquals(55L to 140L, LlamaProcParsers.parseStat(s))
        assertEquals(null to null, LlamaProcParsers.parseStat("garbage"))
        assertEquals(null to null, LlamaProcParsers.parseStat(null))
        assertEquals(55L to null, LlamaProcParsers.parseStat("1 (a) S 1 2 3 4 5 6 7 0 55"))
    }

    @Test fun statusAndMeminfo() {
        val st = "Name:\tx\nVmRSS:\t  3250000 kB\nVmSwap:\t 400000 kB\n"
        assertEquals(3250000L, LlamaProcParsers.parseVmRssKb(st))
        assertEquals(400000L, LlamaProcParsers.parseVmSwapKb(st))
        assertNull(LlamaProcParsers.parseVmSwapKb("VmRSS: 1 kB\n"))
        assertEquals(7000L, LlamaProcParsers.parseMemAvailableKb("MemTotal: 9 kB\nMemAvailable:    7000 kB\n"))
    }

    private fun raw(at: Long, rd: Long?, f: Long?) = LlamaProcRaw(at, rd, f, null, 1024, 0, 2048)

    @Test fun rates() {
        val t = LlamaProcParsers.derive(raw(0, 0, 0), raw(2000, 2L * 1024 * 1024 * 1000, 620))
        assertEquals(1000.0, t.readMBps!!, 1e-6)
        assertEquals(310.0, t.faultsPerSec!!, 1e-6)
        assertEquals(1024L * 1024, t.rssBytes)
        assertEquals(2048L * 1024, t.freeRamBytes)
    }

    @Test fun counterResetAndFirstSampleGiveNullRates() {
        val t = LlamaProcParsers.derive(raw(0, 100, 100), raw(2000, 50, 10))
        assertNull(t.readMBps); assertNull(t.faultsPerSec)
        val first = LlamaProcParsers.derive(null, raw(2000, 50, 10))
        assertNull(first.readMBps); assertEquals(1024L * 1024, first.rssBytes)
        assertNull(LlamaProcParsers.derive(raw(2000, 1, 1), raw(2000, 5, 5)).readMBps)
    }

    @Test fun unreadableIoStillYieldsLine() {
        val t = LlamaProcParsers.derive(raw(0, null, 0), raw(2000, null, 20))
        assertNull(t.readMBps)
        assertEquals(10.0, t.faultsPerSec!!, 1e-6)
        val line = LlamaProcParsers.logLine(t)
        assertTrue(line.contains("storage read n/a"))
        assertTrue(line.contains("major faults 10/s"))
        assertFalse(LlamaProcParsers.isIdle(t))
        assertTrue(LlamaProcParsers.isIdle(LlamaProcParsers.derive(null, raw(0, null, null))))
    }
}
