package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Picker body renders inline (no window), so Robolectric can drive it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class HarnessModelPickerUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val custom = HarnessProviderOption(id = "custom", name = "Custom", models = listOf("m1"))
    private val deepseek = HarnessProviderOption(
        id = "deepseek-official", name = "DeepSeek", models = listOf("flash"),
        reasoningModels = setOf("flash"),
        reasoningEfforts = mapOf("flash" to listOf(
            HarnessReasoningEffortUi("low", "Low"), HarnessReasoningEffortUi("high", "High"),
        )),
        modelContextWindows = mapOf("flash" to 128_000L),
    )

    private fun state(status: HarnessRuntimeStatus, session: String? = null): NativeHarnessUiState {
        val base = NativeHarnessUiState(
            selectedSessionId = session,
            provider = HarnessProviderUiState(
                selectedProviderId = "deepseek-official",
                selectedModel = "flash",
                providers = listOf(deepseek, custom),
            ),
        )
        return base.copy(runtime = base.runtime.copy(status = status))
    }

    private fun show(state: NativeHarnessUiState, actions: MutableList<NativeHarnessUiAction>) {
        rule.setContent {
            MaterialTheme {
                Box(Modifier.height(800.dp)) {
                    HarnessModelPickerContent(state, { actions += it }, onDismiss = {}, onOpenProviderSettings = {})
                }
            }
        }
    }

    @Test
    fun unknownContextModelAsksForContextThenDispatchesSaveAndSelect() {
        val actions = mutableListOf<NativeHarnessUiAction>()
        show(state(HarnessRuntimeStatus.RUNNING), actions)
        rule.onNodeWithTag("harness_picker_model_m1").performClick()
        rule.onNodeWithTag("harness_picker_context_save").assertIsNotEnabled()
        rule.onNodeWithTag("harness_picker_context_field").performTextInput("32768")
        rule.onNodeWithTag("harness_picker_context_save").assertIsEnabled().performClick()
        assertEquals(
            listOf<NativeHarnessUiAction>(
                NativeHarnessUiAction.SaveModelContextAndSelect("custom", "m1", 32_768L, null, sessionScoped = true)
            ),
            actions,
        )
    }

    @Test
    fun effortSegmentsApplyImmediatelyWithTheDisplayedSession() {
        val actions = mutableListOf<NativeHarnessUiAction>()
        show(state(HarnessRuntimeStatus.RUNNING, session = "s1"), actions)
        rule.onNodeWithTag("harness_effort_high").performClick()
        assertEquals(
            NativeHarnessUiAction.SelectReasoningEffort("high", "s1", sessionScoped = true),
            actions.single(),
        )
    }

    @Test
    fun knownModelSelectsInOneTapWithoutSession() {
        val actions = mutableListOf<NativeHarnessUiAction>()
        show(state(HarnessRuntimeStatus.RUNNING), actions)
        rule.onNodeWithTag("harness_picker_model_flash").performClick()
        assertEquals(
            NativeHarnessUiAction.SelectSessionModel("deepseek-official", "flash", null, sessionScoped = true),
            actions.single(),
        )
    }

    @Test
    fun stoppedRuntimeShowsExplanationAndDisablesChoices() {
        val actions = mutableListOf<NativeHarnessUiAction>()
        show(state(HarnessRuntimeStatus.STOPPED), actions)
        rule.onNodeWithTag("harness_model_picker_disabled").assertExists()
        rule.onNodeWithTag("harness_picker_model_flash").performClick()
        assertTrue(actions.isEmpty())
    }
}
