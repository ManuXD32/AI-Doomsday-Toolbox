package com.example.llamadroid.ui.agent.harness

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
class HarnessRenameSessionBodyTest {
    @get:Rule
    val rule = createComposeRule()

    private fun show(initial: String, confirmed: MutableList<String>, dismissed: MutableList<Unit> = mutableListOf()) {
        rule.setContent {
            MaterialTheme { HarnessRenameSessionBody(initial, onDismiss = { dismissed += Unit }, onConfirm = { confirmed += it }) }
        }
    }

    @Test
    fun unchangedTitleCannotBeSaved() {
        show("Fix the build", mutableListOf())
        rule.onNodeWithTag("harness_drawer_rename_save").assertIsNotEnabled()
    }

    @Test
    fun emptyOrBlankTitleCannotBeSaved() {
        show("Fix the build", mutableListOf())
        rule.onNodeWithTag("harness_drawer_rename_field").performTextClearance()
        rule.onNodeWithTag("harness_drawer_rename_save").assertIsNotEnabled()
        rule.onNodeWithTag("harness_drawer_rename_field").performTextInput("   ")
        rule.onNodeWithTag("harness_drawer_rename_save").assertIsNotEnabled()
    }

    @Test
    fun editedTitleIsTrimmedAndSaved() {
        val confirmed = mutableListOf<String>()
        show("Fix the build", confirmed)
        rule.onNodeWithTag("harness_drawer_rename_field").performTextReplacement("  New name  ")
        rule.onNodeWithTag("harness_drawer_rename_save").assertIsEnabled().performClick()
        assertEquals(listOf("New name"), confirmed)
    }

    @Test
    fun longTitleIsCappedAtTheLimit() {
        val confirmed = mutableListOf<String>()
        show("a", confirmed)
        rule.onNodeWithTag("harness_drawer_rename_field").performTextReplacement("x".repeat(HARNESS_SESSION_TITLE_MAX + 80))
        rule.onNodeWithTag("harness_drawer_rename_save").performClick()
        assertEquals(listOf("x".repeat(HARNESS_SESSION_TITLE_MAX)), confirmed)
    }

    @Test
    fun cancelDismissesWithoutSaving() {
        val confirmed = mutableListOf<String>()
        val dismissed = mutableListOf<Unit>()
        show("Fix the build", confirmed, dismissed)
        rule.onNodeWithTag("harness_drawer_rename_field").performTextReplacement("Other")
        rule.onNodeWithTag("harness_drawer_rename_cancel").performClick()
        assertEquals(1, dismissed.size)
        assertEquals(emptyList<String>(), confirmed)
    }

    @Test
    fun submissionRule() {
        assertNull(harnessRenameSubmission("A", "A"))
        assertNull(harnessRenameSubmission("A", " A "))
        assertNull(harnessRenameSubmission("A", ""))
        assertEquals("B", harnessRenameSubmission("A", " B "))
    }
}
