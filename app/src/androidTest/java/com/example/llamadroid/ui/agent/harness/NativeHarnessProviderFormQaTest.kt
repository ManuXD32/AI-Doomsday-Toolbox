package com.example.llamadroid.ui.agent.harness

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.llamadroid.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compact, large-text coverage of the Models page "Add provider" flow through the production
 * screen: the whole form (type, address, key, Connect) must stay reachable on a 320 dp viewport
 * at 2x font scale, and Connect must dispatch one exact ConnectProvider request.
 */
@RunWith(AndroidJUnit4::class)
class NativeHarnessProviderFormQaTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun englishAddProviderStaysReachableAndDispatchesConnect() = verifyAddProvider("en")

    @Test
    fun spanishAddProviderStaysReachableAndDispatchesConnect() = verifyAddProvider("es")

    private fun verifyAddProvider(language: String) {
        val baseContext = InstrumentationRegistry.getInstrumentation().targetContext
        val localizedContext = localizedContext(baseContext, language)
        val resources = localizedContext.resources
        val actions = mutableListOf<NativeHarnessUiAction>()
        val state = NativeHarnessUiState(
            runtime = HarnessRuntimeUiState(canStart = true),
            provider = HarnessProviderUiState(
                canCreateProvider = true,
                customProviderProtocols = listOf("openai-completions", "anthropic-messages"),
            ),
        )

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalResources provides resources,
                LocalConfiguration provides resources.configuration,
                LocalDensity provides Density(baseDensity.density, fontScale = 2f)
            ) {
                MaterialTheme {
                    Box(Modifier.size(width = 320.dp, height = 460.dp)) {
                        NativeHarnessScreen(
                            state = state,
                            onAction = { action ->
                                if (action !is NativeHarnessUiAction.LoadManagement) actions += action
                            }
                        )
                    }
                }
            }
        }

        openSecondaryDestination(resources.getString(R.string.harness_tab_settings))
        composeRule.onNodeWithTag("harness_settings_section_models").performScrollTo().performClick()
        composeRule.onNodeWithTag("harness_models_add_provider").performScrollTo().performClick()
        // llama-swap is preselected: address + Connect is the whole flow.
        // The type tags live in the dropdown menu: open it, check both entries, then re-pick llama-swap.
        composeRule.onNodeWithTag("harness_models_type").performScrollTo().performClick()
        composeRule.onNodeWithTag("harness_models_type_cloud").assertIsDisplayed()
        composeRule.onNodeWithTag("harness_models_type_llama_swap").assertIsDisplayed().performClick()
        labeledField(resources.getString(R.string.harness_models_add_url))
            .performScrollTo().performTextInput("http://127.0.0.1:8123/v1")
        labeledField(resources.getString(R.string.harness_models_add_key))
            .performScrollTo().performTextInput("qa-secret")
        composeRule.onNodeWithTag("harness_models_add_connect")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()

        composeRule.runOnIdle {
            val connect = actions.filterIsInstance<NativeHarnessUiAction.ConnectProvider>().single()
            assertEquals(false, connect.saveWithoutModels)
            assertEquals("http://127.0.0.1:8123/v1", connect.request.baseUrl)
            assertEquals("qa-secret", connect.request.apiKey)
            assertEquals("openai-completions", connect.request.api)
            assertEquals(emptyList<NativeHarnessCustomProviderModel>(), connect.request.models)
        }
    }

    private fun openSecondaryDestination(label: String) {
        // On the chat surface the app-level menu lives in the session drawer.
        if (composeRule.onAllNodesWithTag("harness_drawer_button").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithTag("harness_drawer_button").performClick()
        }
        composeRule.onNodeWithTag("harness_secondary_menu").performClick()
        composeRule.onNodeWithText(label).performClick()
    }

    private fun labeledField(label: String) =
        composeRule.onAllNodes(
            hasSetTextAction() and hasAnyDescendant(hasText(label)),
            useUnmergedTree = true
        )[0]

    private fun localizedContext(base: Context, language: String): Context =
        Configuration(base.resources.configuration).let { configuration ->
            configuration.setLocale(java.util.Locale.forLanguageTag(language))
            base.createConfigurationContext(configuration)
        }
}
