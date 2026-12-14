package com.example.llamadroid.ui.agent.harness

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.llamadroid.screenshots.fixtures.HarnessShotFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** U5 gate (c): 200 stream updates must not recompose the top bar (> 5 times) or a closed drawer. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class HarnessRecompositionGateTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun streamingUpdatesSkipTheTopBarAndLeaveAClosedDrawerUncomposed() {
        val now = System.currentTimeMillis()
        val initial = HarnessShotFixtures.cases.first { it.key == "chat-streaming" }.state(now)
        var state by mutableStateOf(initial)
        val counts = HashMap<String, Int>()
        rule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalHarnessRecompositionProbe provides { key -> counts.merge(key, 1, Int::plus) }) {
                    NativeHarnessScreen(
                        state = state,
                        onAction = {},
                        projects = HarnessShotFixtures.projects(),
                        projectNavigationEnabled = true,
                        initialProjectId = HarnessShotFixtures.PROJECT_ID,
                    )
                }
            }
        }
        rule.waitForIdle()
        val settledTop = counts["top-bar"] ?: 0
        val started = System.nanoTime()
        repeat(200) { i ->
            val last = state.transcript.last()
            state = state.copy(transcript = state.transcript.dropLast(1) + last.copy(text = last.text + " tok$i"))
            rule.waitForIdle()
        }
        val ms = (System.nanoTime() - started) / 1_000_000
        val top = counts["top-bar"] ?: 0
        val drawer = counts["drawer"] ?: 0
        println("U5-GATE-C topBar=$top (settled=$settledTop) drawer=$drawer for 200 updates in $ms ms")
        assertTrue("top bar recomposed $top times", top <= 5)
        assertEquals("drawer content must not compose while closed", 0, drawer)
    }

    @Test
    fun streamingTicksRecomposeOnlyTheStreamingRowAndTheStatsLine() {
        val now = System.currentTimeMillis()
        val base = HarnessShotFixtures.cases.first { it.key == "chat-streaming" }.state(now)
        val settled = (1..6).map { n ->
            HarnessTranscriptItem(
                "settled-$n",
                if (n % 2 == 1) HarnessTranscriptRole.USER else HarnessTranscriptRole.ASSISTANT,
                "Settled message $n",
            )
        }
        var state by mutableStateOf(base.copy(transcript = settled + base.transcript.last()))
        val streamingId = state.transcript.last().id
        val counts = HashMap<String, Int>()
        rule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalHarnessRecompositionProbe provides { key -> counts.merge(key, 1, Int::plus) }) {
                    NativeHarnessScreen(
                        state = state,
                        onAction = {},
                        projects = HarnessShotFixtures.projects(),
                        projectNavigationEnabled = true,
                        initialProjectId = HarnessShotFixtures.PROJECT_ID,
                    )
                }
            }
        }
        rule.waitForIdle()
        val settledBefore = counts.filterKeys { it.startsWith("row:settled-") }.mapValues { it.value }
        val composerBefore = counts["composer"] ?: 0
        val ticks = 100
        repeat(ticks) { i ->
            val last = state.transcript.last()
            state = state.copy(transcript = state.transcript.dropLast(1) + last.copy(text = last.text + " tok$i"))
            rule.waitForIdle()
        }
        val settledAfter = counts.filterKeys { it.startsWith("row:settled-") }
        val composerDelta = (counts["composer"] ?: 0) - composerBefore
        val streamingRow = counts["row:$streamingId"] ?: 0
        println("W6-GATE composerDelta=$composerDelta streamingRow=$streamingRow settledDelta=" +
            settledAfter.map { it.key to it.value - (settledBefore[it.key] ?: 0) } + " stats=${counts["stats"]}")
        assertTrue("composer recomposed $composerDelta times during streaming", composerDelta <= 2)
        settledAfter.forEach { (key, value) ->
            assertTrue("$key recomposed ${value - (settledBefore[key] ?: 0)} times", value - (settledBefore[key] ?: 0) <= 2)
        }
        assertTrue("streaming row must update (saw $streamingRow)", streamingRow >= ticks / 2)
        assertTrue("stats line must exist", (counts["stats"] ?: 0) > 0)
    }
}
