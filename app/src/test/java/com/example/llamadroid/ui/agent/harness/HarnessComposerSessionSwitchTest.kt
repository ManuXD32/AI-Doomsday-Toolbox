package com.example.llamadroid.ui.agent.harness

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** U6 fix: a draft typed inside the debounce window is pushed when the session switches. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class HarnessComposerSessionSwitchTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun pendingDraftIsPushedOnSessionSwitch() {
        val actions = mutableListOf<NativeHarnessUiAction>()
        var state by mutableStateOf(
            NativeHarnessUiState(
                runtime = HarnessRuntimeUiState(status = HarnessRuntimeStatus.RUNNING),
                selectedSessionId = "s1",
            ),
        )
        rule.setContent { MaterialTheme { HarnessComposerSlot(state = state, onAction = { actions += it }) } }
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("harness_composer").performTextInput("half-typed")
        rule.mainClock.advanceTimeBy(100)
        assertEquals(emptyList<NativeHarnessUiAction>(), actions.filterIsInstance<NativeHarnessUiAction.UpdateComposer>())
        state = state.copy(selectedSessionId = "s2")
        rule.mainClock.advanceTimeBy(50)
        rule.waitForIdle()
        assertEquals(
            listOf<NativeHarnessUiAction>(NativeHarnessUiAction.UpdateComposer("half-typed", "s1")),
            actions.filterIsInstance<NativeHarnessUiAction.UpdateComposer>(),
        )
    }
}
