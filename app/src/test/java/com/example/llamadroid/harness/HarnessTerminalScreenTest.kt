package com.example.llamadroid.harness

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.Collections

class HarnessTerminalScreenTest {
    @Test
    fun sharedDefaultKeyContractIsTheSingleKeyRow() {
        assertEquals(
            listOf(
                "escape", "tab", "ctrl", "alt", "up", "down", "left", "right",
                "home", "end", "pgup", "pgdn", "dash", "slash", "pipe",
            ),
            HARNESS_TERMINAL_DEFAULT_KEYS,
        )
    }

    @Test fun modifiersApplyToOrdinaryInputWithoutInventingALineEnding() {
        assertEquals("\u0003", composeHarnessTerminalText("c", ctrl = true, alt = false, shift = false))
        assertEquals("\u001bb", composeHarnessTerminalText("b", ctrl = false, alt = true, shift = false))
        assertEquals("A", composeHarnessTerminalText("a", ctrl = false, alt = false, shift = true))
    }
    @Test
    fun `plain terminal keys use portable sequences`() {
        assertEquals("\t", composeHarnessTerminalKeySequence(HarnessTerminalKey.TAB))
        assertEquals("\u001b", composeHarnessTerminalKeySequence(HarnessTerminalKey.ESCAPE))
        assertEquals("\u001b[A", composeHarnessTerminalKeySequence(HarnessTerminalKey.UP))
        assertEquals("\u001b[D", composeHarnessTerminalKeySequence(HarnessTerminalKey.LEFT))
    }

    @Test
    fun `modifier combinations retain terminal modifier bits`() {
        assertEquals("\u001b[Z", composeHarnessTerminalKeySequence(HarnessTerminalKey.TAB, shift = true))
        assertEquals("\u001b[27;5;9~", composeHarnessTerminalKeySequence(HarnessTerminalKey.TAB, ctrl = true))
        assertEquals("\u001b[1;3C", composeHarnessTerminalKeySequence(HarnessTerminalKey.RIGHT, alt = true))
        assertEquals("\u001b[1;4A", composeHarnessTerminalKeySequence(HarnessTerminalKey.UP, shift = true, alt = true))
        assertEquals("\u001b[1;6A", composeHarnessTerminalKeySequence(HarnessTerminalKey.UP, shift = true, ctrl = true))
    }

    @Test
    fun `application cursor mode switches unmodified arrows and home end to SS3`() {
        assertEquals("\u001bOA", composeHarnessTerminalKeySequence(HarnessTerminalKey.UP, applicationCursor = true))
        assertEquals("\u001bOD", composeHarnessTerminalKeySequence(HarnessTerminalKey.LEFT, applicationCursor = true))
        assertEquals("\u001bOH", composeHarnessTerminalKeySequence(HarnessTerminalKey.HOME, applicationCursor = true))
        assertEquals("\u001bOF", composeHarnessTerminalKeySequence(HarnessTerminalKey.END, applicationCursor = true))
        // Modified keys always use the CSI form, and normal mode stays CSI.
        assertEquals("\u001b[1;5A", composeHarnessTerminalKeySequence(HarnessTerminalKey.UP, ctrl = true, applicationCursor = true))
        assertEquals("\u001b[H", composeHarnessTerminalKeySequence(HarnessTerminalKey.HOME))
        assertEquals("\u001b[F", composeHarnessTerminalKeySequence(HarnessTerminalKey.END))
    }

    @Test
    fun `paging and punctuation keys encode like a keyboard`() {
        assertEquals("\u001b[5~", composeHarnessTerminalKeySequence(HarnessTerminalKey.PAGE_UP))
        assertEquals("\u001b[6~", composeHarnessTerminalKeySequence(HarnessTerminalKey.PAGE_DOWN))
        assertEquals("\u001b[5;5~", composeHarnessTerminalKeySequence(HarnessTerminalKey.PAGE_UP, ctrl = true))
        assertEquals("-", composeHarnessTerminalKeySequence(HarnessTerminalKey.DASH))
        assertEquals("/", composeHarnessTerminalKeySequence(HarnessTerminalKey.SLASH))
        assertEquals("|", composeHarnessTerminalKeySequence(HarnessTerminalKey.PIPE))
        assertEquals("\u001b|", composeHarnessTerminalKeySequence(HarnessTerminalKey.PIPE, alt = true))
    }

    @Test
    fun `grid size is floored never rounded`() {
        // 1000 / 12.9 = 77.5 and 700 / 31.6 = 22.15: rounding would give 78 columns that do not fit.
        assertEquals(77 to 22, harnessTerminalGrid(1000, 700, 12.9f, 31.6f))
        assertEquals(77 to 22, harnessTerminalGrid(999, 699, 12.9f, 31.6f))
        assertEquals(2 to 1, harnessTerminalGrid(1, 1, 12.9f, 31.6f))
        assertEquals(500 to 200, harnessTerminalGrid(100_000, 100_000, 1f, 1f))
    }

    @Test
    fun `pinch steps the font one point per ten percent and clamps`() {
        assertEquals(14f to 1f, harnessTerminalPinchStep(1.2f, 13f))
        assertEquals(12f to 1f, harnessTerminalPinchStep(0.8f, 13f))
        assertEquals(13f to 1.05f, harnessTerminalPinchStep(1.05f, 13f))
        assertEquals(24f to 1f, harnessTerminalPinchStep(1.5f, 24f))
        assertEquals(10f to 1f, harnessTerminalPinchStep(0.5f, 10f))
    }

    @Test
    fun `volume keys pass through to the system`() {
        assertTrue(harnessTerminalPassThroughKey(android.view.KeyEvent.KEYCODE_VOLUME_UP))
        assertTrue(harnessTerminalPassThroughKey(android.view.KeyEvent.KEYCODE_VOLUME_DOWN))
        assertTrue(harnessTerminalPassThroughKey(android.view.KeyEvent.KEYCODE_VOLUME_MUTE))
        assertEquals(false, harnessTerminalPassThroughKey(android.view.KeyEvent.KEYCODE_A))
    }

    @Test
    fun `emulator replies are routed apart from typed input`() = runBlocking {
        val typed = Collections.synchronizedList(mutableListOf<String>())
        val replies = Collections.synchronizedList(mutableListOf<String>())
        val adapter = HarnessTermuxTransportAdapter(
            onWrite = { typed += it },
            onTerminalReply = { replies += it },
        )
        try {
            adapter.send("ls", typed = true)
            adapter.send("\u001b[1;1R", typed = false)
            withTimeout(2_000) { while (typed.size + replies.size < 2) delay(1) }
            assertEquals(listOf("ls"), typed.toList())
            assertEquals(listOf("\u001b[1;1R"), replies.toList())
        } finally {
            adapter.close()
        }
    }

    @Test
    fun `shell cd quotes single quotes`() {
        assertEquals("cd -- '/workspace/projects/a b'", harnessShellCd("/workspace/projects/a b"))
        assertEquals("cd -- '/w/it'\\''s'", harnessShellCd("/w/it's"))
    }

    @Test
    fun nativeTransportEncodesImeControlAndAltInput() {
        assertEquals("\u0003", composeHarnessTermuxCodePoint('c'.code, ctrl = true, alt = false))
        assertEquals("\u001bb", composeHarnessTermuxCodePoint('b'.code, ctrl = false, alt = true))
        assertEquals("x", composeHarnessTermuxCodePoint('x'.code, ctrl = false, alt = false))
    }

    @Test
    fun nativeTransportSerializesInputWrites() = runBlocking {
        val firstStarted = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val writes = Collections.synchronizedList(mutableListOf<String>())
        val adapter = HarnessTermuxTransportAdapter(
            onWrite = { data ->
                if (data == "first") firstStarted.complete(Unit)
                release.await()
                writes += data
            },
        )
        try {
            adapter.send("first")
            withTimeout(2_000) { firstStarted.await() }
            adapter.send("second")
            release.complete(Unit)
            withTimeout(2_000) {
                while (writes.size < 2) delay(1)
            }
            assertEquals(listOf("first", "second"), writes.toList())
        } finally {
            adapter.close()
        }
    }

    @Test
    fun nativeTransportReportsInputQueueOverflow(): Unit = runBlocking {
        val firstStarted = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val failures = Collections.synchronizedList(mutableListOf<Throwable>())
        val adapter = HarnessTermuxTransportAdapter(
            onWrite = {
                firstStarted.complete(Unit)
                release.await()
            },
            onFailure = { failures += it },
        )
        try {
            adapter.send("first")
            withTimeout(2_000) { firstStarted.await() }
            repeat(64) { adapter.send("queued-$it") }
            adapter.send("overflow")
            assertTrue(failures.any { it.message == "TERMINAL_INPUT_QUEUE_EXHAUSTED" })
            release.complete(Unit)
        } finally {
            adapter.close()
        }
    }

    @Test fun fileBrowserFolderBecomesTheGuestFolder() {
        assertEquals("/workspace/projects/app/src", harnessTerminalGuestPath("/local_workspace/app/src"))
        assertEquals("/workspace/remote", harnessTerminalGuestPath("/workspace/remote"))
    }
}
