package com.example.llamadroid.ui.ai

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import com.example.llamadroid.R
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.data.db.AppDatabase
import com.example.llamadroid.ui.theme.LlamaDroidTheme
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * MQ-E4-001: the Create tab's LazyColumn read a null `reuseBackendOverrides` State on a fresh install
 * (no draft, no GPU) and crashed. These cases lay the Create tab out with and without a saved draft.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class VideoGenScreenCreateTabTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val app: Application = ApplicationProvider.getApplicationContext()

    private fun resetDatabaseSingleton() {
        val field = AppDatabase::class.java.getDeclaredField("INSTANCE")
        field.isAccessible = true
        field.set(null, null)
    }

    @Before
    fun setUp() = resetDatabaseSingleton()

    @After
    fun tearDown() = resetDatabaseSingleton()

    private fun host(initialTab: String) {
        rule.setContent {
            LlamaDroidTheme { VideoGenScreen(rememberNavController(), initialTab = initialTab) }
        }
        rule.waitForIdle()
    }

    private fun textCount(id: Int): Int =
        rule.onAllNodesWithText(rule.activity.getString(id)).fetchSemanticsNodes().size

    @Test
    fun createTabLaysOutOnFreshInstall() {
        host("create")
        assertTrue(textCount(R.string.video_gen_tab_generate) > 0)
        assertTrue(textCount(R.string.video_detail_saved_device_settings) == 0)
    }

    @Test
    fun createTabLaysOutAfterSwitchingFromGallery() {
        host("gallery")
        rule.onNodeWithText(rule.activity.getString(R.string.video_gen_tab_generate)).performClick()
        rule.waitForIdle()
        assertTrue(textCount(R.string.video_gen_tab_generate) > 0)
        assertTrue(textCount(R.string.video_detail_saved_device_settings) == 0)
    }

    @Test
    fun createTabLaysOutWithSavedDraftThatReusesBackendSettings() {
        SettingsRepository(app).setVideoGenerationDraft(
            JSONObject().put("reuseSdParamsBackendMode", "auto")
        )
        host("create")
        assertTrue(textCount(R.string.video_gen_tab_generate) > 0)
    }
}
