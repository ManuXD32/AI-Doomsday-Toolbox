package com.example.llamadroid.ui.agent.harness

import androidx.compose.material3.MaterialTheme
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

/** U5 task 4: keystrokes stay local; the controller gets one debounced update (or one on send). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class HarnessComposerDraftTest {
    @get:Rule
    val rule = createComposeRule()

    private fun show(actions: MutableList<NativeHarnessUiAction>) {
        val state = NativeHarnessUiState(
            runtime = HarnessRuntimeUiState(status = HarnessRuntimeStatus.RUNNING),
            selectedSessionId = "s1",
        )
        rule.setContent { MaterialTheme { HarnessComposerSlot(state = state, onAction = { actions += it }) } }
    }

    @Test
    fun keystrokesAreDebouncedIntoOneControllerUpdate() {
        val actions = mutableListOf<NativeHarnessUiAction>()
        show(actions)
        rule.mainClock.autoAdvance = false
        "hello".forEach { rule.onNodeWithTag("harness_composer").performTextInput(it.toString()) }
        rule.mainClock.advanceTimeBy(100)
        assertEquals(emptyList<NativeHarnessUiAction>(), actions.filterIsInstance<NativeHarnessUiAction.UpdateComposer>())
        rule.mainClock.advanceTimeBy(HARNESS_COMPOSER_PUSH_DEBOUNCE_MS)
        assertEquals(
            listOf<NativeHarnessUiAction>(NativeHarnessUiAction.UpdateComposer("hello", "s1")),
            actions.filterIsInstance<NativeHarnessUiAction.UpdateComposer>(),
        )
    }
}
