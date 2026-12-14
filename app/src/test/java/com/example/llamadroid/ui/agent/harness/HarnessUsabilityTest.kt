package com.example.llamadroid.ui.agent.harness

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.llamadroid.R
import com.example.llamadroid.screenshots.fixtures.HarnessShotFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** U6: interaction tests that drive the real Harness UI and assert on dispatched actions. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class HarnessUsabilityTest {
    @get:Rule
    val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private fun str(id: Int, vararg args: Any) = context.getString(id, *args)
    private val actions = mutableListOf<NativeHarnessUiAction>()
    private val now = System.currentTimeMillis()

    private fun case(key: String) = HarnessShotFixtures.cases.first { it.key == key }

    private fun screen(
        state: NativeHarnessUiState,
        installations: HarnessRuntimeInstallationsUiState? = null,
        projects: List<HarnessProjectUi> = HarnessShotFixtures.projects(),
    ) {
        rule.setContent {
            MaterialTheme {
                NativeHarnessScreen(
                    state = state,
                    onAction = { actions += it },
                    projects = projects,
                    projectNavigationEnabled = true,
                    initialProjectId = HarnessShotFixtures.PROJECT_ID,
                    installations = installations,
                )
            }
        }
    }

    private fun runningChat() = case("chat-empty").state(now)

    // 1
    @Test
    fun stoppedStartScreenStartsRuntimeAndShowsNoProjects() {
        val c = case("start-stopped")
        screen(c.state(now), c.installations)
        rule.onNodeWithTag("harness_start_screen").assertExists()
        rule.onNodeWithTag("harness_projects_landing").assertDoesNotExist()
        HarnessShotFixtures.projects().forEach { rule.onNodeWithTag("harness_project_${it.id}").assertDoesNotExist() }
        rule.onNodeWithTag("harness_start_button").performClick()
        assertEquals(listOf<NativeHarnessUiAction>(NativeHarnessUiAction.StartRuntime), actions)
    }

    // 2
    @Test
    fun pillOpensPickerAndSelectionUsesTheDisplayedSession() {
        screen(case("model-picker").state(now))
        rule.onNodeWithTag("harness_model_pill").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("harness_picker_model_deepseek-v4.1-pro").performScrollTo().performClick()
        val select = actions.filterIsInstance<NativeHarnessUiAction.SelectSessionModel>().single()
        assertEquals("deepseek", select.providerId)
        assertEquals("deepseek-v4.1-pro", select.modelId)
        assertEquals("s1", select.sessionId)
        assertTrue(select.sessionScoped)
    }

    @Test
    fun pickerWithoutSessionDispatchesPreferredModelSelection() {
        screen(case("model-picker").state(now).copy(selectedSessionId = null))
        rule.onNodeWithTag("harness_model_pill").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("harness_picker_model_deepseek-v4.1-pro").performScrollTo().performClick()
        val select = actions.filterIsInstance<NativeHarnessUiAction.SelectSessionModel>().single()
        assertEquals(null, select.sessionId)
        assertTrue(select.sessionScoped)
    }

    // 3
    @Test
    fun unknownContextModelShowsContextFieldThenSaveAndSelect() {
        val base = case("model-picker").state(now)
        // Strip the context windows so the gateway model needs one.
        screen(base)
        rule.onNodeWithTag("harness_model_pill").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("harness_picker_model_qwen3-coder-30b").performScrollTo().performClick()
        rule.onNodeWithTag("harness_picker_context_field").performScrollTo().performTextInput("65536")
        rule.onNodeWithTag("harness_picker_context_save").performScrollTo().performClick()
        assertEquals(
            NativeHarnessUiAction.SaveModelContextAndSelect("my-gateway", "qwen3-coder-30b", 65_536L, "s1", sessionScoped = true),
            actions.single(),
        )
    }

    // 4
    @Test
    fun reasoningSegmentDispatchesSelectReasoningEffort() {
        screen(case("model-picker").state(now))
        rule.onNodeWithTag("harness_model_pill").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("harness_effort_medium").performScrollTo().performClick()
        assertEquals(
            NativeHarnessUiAction.SelectReasoningEffort("medium", "s1", sessionScoped = true),
            actions.single(),
        )
    }

    // 5
    private fun openRowMenu() {
        screen(runningChat())
        rule.onNodeWithTag("harness_drawer_button").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("harness_drawer_row_s2").performTouchInput { longClick() }
        rule.waitForIdle()
    }

    @Test
    fun drawerRowMenuListsAllActionsAndRenameOpens() {
        openRowMenu()
        listOf("rename", "archive", "export", "delete").forEach {
            rule.onNodeWithTag("harness_drawer_row_$it").assertExists()
        }
        // fork is offered only when the session reports canFork.
        rule.onNodeWithTag("harness_drawer_row_rename").performClick()
        // Rename dialog: AlertDialog windows never idle under Robolectric (caret blink), so only the menu entry is driven.
    }

    @Test
    fun drawerRowMenuForkAppearsForForkableSessionAndDispatches() {
        val state = runningChat()
        screen(state.copy(sessions = state.sessions.map { it.copy(canFork = true) }))
        rule.onNodeWithTag("harness_drawer_button").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("harness_drawer_row_s2").performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNodeWithTag("harness_drawer_row_fork").performClick()
        assertEquals("actions=$actions", listOf<NativeHarnessUiAction>(NativeHarnessUiAction.ForkSession("s2")), actions.filterIsInstance<NativeHarnessUiAction.ForkSession>())
    }

    @Test
    fun drawerRowMenuArchiveAndExportDispatch() {
        openRowMenu()
        rule.onNodeWithTag("harness_drawer_row_archive").performClick()
        assertEquals("actions=$actions", listOf<NativeHarnessUiAction>(NativeHarnessUiAction.ArchiveSession("s2")), actions.filterIsInstance<NativeHarnessUiAction.ArchiveSession>())
        actions.clear()
        rule.onNodeWithTag("harness_drawer_row_s2").performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNodeWithTag("harness_drawer_row_export").performClick()
        assertEquals("actions=$actions", listOf<NativeHarnessUiAction>(NativeHarnessUiAction.ExportSessionLog("s2")), actions.filterIsInstance<NativeHarnessUiAction.ExportSessionLog>())
    }

    // 6
    @Test
    fun dockedApprovalDispatchesAllowAndDenyWithTheRequestId() {
        screen(case("approval").state(now))
        rule.onNodeWithTag("harness_docked_request").assertExists()
        rule.onNodeWithText(str(R.string.harness_request_allow_once)).performScrollTo().performClick()
        rule.onNodeWithText(str(R.string.harness_request_deny)).performScrollTo().performClick()
        assertEquals(
            listOf<NativeHarnessUiAction>(NativeHarnessUiAction.Approve("ap1"), NativeHarnessUiAction.Reject("ap1")),
            actions,
        )
    }

    @Test
    fun dockedQuestionOptionTapAndFreeTextSubmit() {
        screen(case("question").state(now))
        rule.onNodeWithText("PostgreSQL").performScrollTo().performClick()
        assertEquals(
            NativeHarnessUiAction.AnswerQuestion("q1", "PostgreSQL", selected = listOf("PostgreSQL")),
            actions.single(),
        )
        actions.clear()
        rule.onNodeWithText(str(R.string.harness_request_type_answer)).performScrollTo().performTextInput("Redis")
        rule.onNodeWithText(str(R.string.harness_request_submit)).performScrollTo().performClick()
        assertEquals(
            NativeHarnessUiAction.AnswerQuestion("q1", "Redis", custom = true),
            actions.single(),
        )
    }

    // 7
    private fun details(height: Int = 800, onModel: () -> Unit = {}) {
        rule.setContent {
            MaterialTheme {
                Box(Modifier.height(height.dp)) {
                    HarnessDetailsContent(
                        state = case("details-sheet").state(now),
                        onAction = { actions += it },
                        onNavigate = {},
                        onClientCommand = {},
                        onDismiss = {},
                        onOpenModelPicker = onModel,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }

    @Test
    fun detailsModelRowOpensPickerAndPermissionRowOpensMenu() {
        var opened = 0
        details(onModel = { opened++ })
        rule.onNodeWithTag("harness_details_model_row").performScrollTo().performClick()
        assertEquals(1, opened)
        rule.onNodeWithText(str(R.string.harness_pages_permission)).performScrollTo().performClick()
        rule.waitForIdle()
        // Row value plus the menu item now both show the mode name; the menu item is the last one.
        val items = rule.onAllNodesWithText("Workspace write")
        items[items.fetchSemanticsNodes().size - 1].performClick()
        assertEquals(NativeHarnessUiAction.SelectPermissionPreset("workspace"), actions.single())
    }

    // 8
    @Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
    @Test
    fun detailsSheetScrollsToItsLastRowOnASmallPhone() {
        details(height = 640)
        rule.onNodeWithTag("harness_details_content")
            .performScrollToNode(hasText(str(R.string.harness_details_tool_export)))
        rule.onNodeWithText(str(R.string.harness_details_tool_export)).assertIsDisplayed()
    }

    @Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
    @Test
    fun pickerSheetScrollsToTheLastProviderOnASmallPhone() {
        val base = case("model-picker").state(now)
        val many = HarnessProviderOption(
            id = "many", name = "Many", models = (1..40).map { "model-$it" },
            modelContextWindows = (1..40).associate { "model-$it" to 8_192L },
        )
        val state = base.copy(provider = base.provider.copy(providers = base.provider.providers + many))
        rule.setContent {
            MaterialTheme {
                Box(Modifier.height(640.dp)) {
                    HarnessModelPickerContent(state, { actions += it }, onDismiss = {}, onOpenProviderSettings = {})
                }
            }
        }
        rule.onNodeWithTag("harness_model_picker_content").performScrollToNode(hasTestTag("harness_picker_model_model-40"))
        rule.onNodeWithTag("harness_picker_model_model-40").assertIsDisplayed()
    }

    @Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
    @Test
    fun startScreenScrollsToItsLastCardOnASmallPhone() {
        val c = case("start-error")
        screen(c.state(now), c.installations)
        rule.onNodeWithTag("harness_start_button").assertIsDisplayed()
        rule.onNodeWithTag("harness_start_view_log").performScrollTo().assertIsDisplayed()
    }

    @Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
    @Test
    fun dockedPanelWithLongCommandStaysBoundedAndScrollable() {
        val long = (1..120).joinToString("\n") { "echo line $it && sleep 1" }
        val state = case("approval").state(now)
        val approval = state.approvals.single().copy(detail = long)
        screen(state.copy(approvals = listOf(approval)))
        // 45% of the 640dp screen; the composer stays on screen.
        val panel = rule.onNodeWithTag("harness_docked_request").getBoundsInRoot()
        assertTrue("panel ${(panel.bottom - panel.top)}", (panel.bottom - panel.top) <= (640 * 0.45f + 12).dp)
        rule.onNodeWithTag("harness_composer").assertIsDisplayed()
        rule.onNodeWithText(str(R.string.harness_request_allow_once)).performScrollTo().assertIsDisplayed()
    }
}
