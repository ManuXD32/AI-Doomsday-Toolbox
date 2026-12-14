package com.example.llamadroid.service

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class ProcessOutputStreamSupportTest {

    @Test
    fun `carriage return redraws update progress instead of permanent logs`() = runBlocking {
        val logs = mutableListOf<String>()
        val progress = mutableListOf<String>()
        val output = "[VIDEO-GEN] |####### | 110/825 - 0.18MB/s\u001B[K\r" +
            "[VIDEO-GEN] |####### | 112/825 - 0.18MB/s\u001B[K\r" +
            "model loaded\n"

        consumeBoundedProcessOutput(
            input = ByteArrayInputStream(output.toByteArray(Charsets.UTF_8)),
            onLogLine = logs::add,
            onProgress = progress::add
        )

        assertEquals(listOf("model loaded"), logs)
        assertEquals(
            listOf(
                "[VIDEO-GEN] |####### | 110/825 - 0.18MB/s",
                "[VIDEO-GEN] |####### | 112/825 - 0.18MB/s"
            ),
            progress
        )
    }

    @Test
    fun `ansi sequences are stripped from newline logs`() = runBlocking {
        val logs = mutableListOf<String>()

        consumeBoundedProcessOutput(
            input = ByteArrayInputStream("loading\u001B[K\n".toByteArray(Charsets.UTF_8)),
            onLogLine = logs::add,
            onProgress = {}
        )

        assertEquals(listOf("loading"), logs)
    }

    @Test
    fun `complete output can be streamed to disk sink without buffering in memory`() = runBlocking {
        val logs = mutableListOf<String>()
        val rawLog = ByteArrayOutputStream()
        val output = "first line\nprogress 1/2\u001B[K\rsecond line\n"

        consumeBoundedProcessOutput(
            input = ByteArrayInputStream(output.toByteArray(Charsets.UTF_8)),
            rawLogOutput = rawLog,
            onLogLine = logs::add,
            onProgress = {}
        )

        assertEquals(listOf("first line", "second line"), logs)
        assertTrue(rawLog.toString(Charsets.UTF_8.name()).contains("progress 1/2\u001B[K\r"))
    }

    @Test
    fun `quiet partial carriage return segment is flushed once without waiting for next return`() {
        val segmenter = ProcessOutputSegmenter()
        val bar = "\r|####   | 3/20 - 2.1s/it".toCharArray()
        assertTrue(segmenter.feed(bar, bar.size, 1_000L).isEmpty())
        assertEquals(null, segmenter.flushIfQuiet(1_100L))
        assertEquals("|####   | 3/20 - 2.1s/it", segmenter.flushIfQuiet(1_500L)?.text)
        assertEquals(null, segmenter.flushIfQuiet(2_500L))
        val next = "\r|#####  | 4/20 - 2.0s/it".toCharArray()
        // The already-flushed segment is not delivered twice when its terminator arrives.
        assertTrue(segmenter.feed(next, next.size, 3_000L).isEmpty())
        assertEquals("|#####  | 4/20 - 2.0s/it", segmenter.flushIfQuiet(3_500L)?.text)
    }
}
