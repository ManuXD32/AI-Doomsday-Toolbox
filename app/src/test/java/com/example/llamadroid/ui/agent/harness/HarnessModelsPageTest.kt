package com.example.llamadroid.ui.agent.harness

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class HarnessModelsPageTest {
    @get:Rule
    val rule = createComposeRule()

    private val phone = HarnessProviderOption(
        id = "adt-llama-server", name = "ADT-llamacpp", models = listOf("llama:1"),
        detail = "Android-managed provider",
    )
    private val swap = HarnessProviderOption(
        id = "home-swap", name = "My llama-swap", models = listOf("qwen", "gemma"),
        modelNames = mapOf("qwen" to "Qwen3 30B", "gemma" to "Gemma 3"),
        modelContextWindows = mapOf("qwen" to 131_072L),
        modelCapabilitySources = mapOf("qwen" to "explicit"),
        canDelete = true,
    )
    private val cloud = HarnessProviderOption(id = "openai", name = "OpenAI", configured = false)
    private val swapConfig = HarnessProviderConfigUi(
        id = "home-swap",
        name = "My llama-swap",
        fields = listOf(
            HarnessSchemaField(
                key = "llm-pi-ai.providers.home-swap.displayName", label = "Name",
                type = HarnessSchemaFieldType.TEXT, value = "My llama-swap",
                path = listOf("providers", "home-swap", "displayName"),
            ),
            HarnessSchemaField(
                key = "llm-pi-ai.providers.home-swap.baseURL", label = "URL",
                type = HarnessSchemaFieldType.TEXT, value = "http://192.168.1.20:8080/v1",
                path = listOf("providers", "home-swap", "baseURL"),
            ),
            HarnessSchemaField(
                key = "llm-pi-ai.providers.home-swap.models", label = "Models",
                type = HarnessSchemaFieldType.JSON,
                value = """[{"id":"qwen","name":"Qwen3 30B","contextWindow":131072},{"id":"gemma","name":"Gemma 3"}]""",
                path = listOf("providers", "home-swap", "models"),
            ),
        ),
        credentialOptional = true,
        credentialWritable = true,
        canDelete = true,
    )
    private val cloudConfig = HarnessProviderConfigUi(id = "openai", name = "OpenAI", credentialReference = "OPENAI_API_KEY")

    private fun provider(connect: HarnessProviderConnectUi = HarnessProviderConnectUi()) = HarnessProviderUiState(
        providers = listOf(phone, swap, cloud),
        configs = listOf(swapConfig, cloudConfig),
        canCreateProvider = true,
        customProviderProtocols = NATIVE_CUSTOM_PROVIDER_PROTOCOLS,
        connect = connect,
    )

    private fun scrolling(content: @androidx.compose.runtime.Composable () -> Unit) = rule.setContent {
        MaterialTheme {
            Box(Modifier.height(800.dp).verticalScroll(rememberScrollState())) { content() }
        }
    }

    @Test
    fun sectionsSeparateLocalYoursAndCloud() {
        val sections = harnessModelsSections(provider())
        assertEquals(listOf("adt-llama-server"), sections.local.map { it.id })
        assertEquals(listOf("home-swap"), sections.yours.map { it.id })
        assertEquals(listOf("openai"), sections.cloud.map { it.id })
        assertEquals("192.168.1.20:8080", sections.yours.single().host)
        assertEquals(1, sections.yours.single().needsContextCount)
        assertEquals(HarnessProviderRowStatus.NEEDS_KEY, sections.cloud.single().status)
    }

    @Test
    fun connectRequestUsesTypeUrlAndGeneratedRoute() {
        val request = harnessConnectRequest(
            kind = HarnessProviderKind.LLAMA_SWAP, kindLabel = "llama-swap",
            url = "192.168.1.20:8080", apiKey = "k", takenRoutes = setOf("llama-swap"),
            protocols = NATIVE_CUSTOM_PROVIDER_PROTOCOLS,
        )
        assertEquals("http://192.168.1.20:8080", request.baseUrl)
        assertEquals("llama-swap-2", request.route)
        assertEquals("llama-swap", request.displayName)
        assertEquals("openai-completions", request.api)
        val anthropic = harnessConnectRequest(
            HarnessProviderKind.ANTHROPIC, "Anthropic", "https://x.example", "", emptySet(),
            NATIVE_CUSTOM_PROVIDER_PROTOCOLS,
        )
        assertEquals("anthropic-messages", anthropic.api)
    }

    @Test
    fun compactTokensAreShort() {
        assertEquals("128K", harnessFormatContextWindow(131_072))
        assertEquals("64K", harnessFormatContextWindow(65_536))
        assertEquals("1M", harnessFormatContextWindow(1_000_000))
        assertEquals("512", harnessFormatContextWindow(512))
    }

    @Test
    fun listShowsLocalAndOwnedOnlyAndOpensProvider() {
        val opened = mutableListOf<String>()
        var added = 0
        scrolling {
            HarnessModelsListPage(provider(), {}, { opened += it }, { added++ })
        }
        rule.onNodeWithTag("harness_models_row_adt-llama-server").assertIsDisplayed()
        rule.onNodeWithTag("harness_models_row_home-swap").assertIsDisplayed().performClick()
        rule.onNodeWithTag("harness_models_row_openai").assertDoesNotExist()
        rule.onNodeWithTag("harness_models_add_provider").performClick()
        assertEquals(listOf("home-swap"), opened)
        assertEquals(1, added)
    }

    @Test
    fun connectDispatchesOneRequestThenOpensTheSavedProvider() {
        val actions = mutableListOf<NativeHarnessUiAction>()
        val opened = mutableListOf<String>()
        var state by mutableStateOf(provider())
        scrolling {
            HarnessModelsAddPage(state, { actions += it }, { opened += it })
        }
        rule.onNodeWithTag("harness_models_add_connect").assertIsDisplayed()
        rule.onNodeWithTag("harness_models_add_url").performTextInput("192.168.1.20:8080")
        rule.onNodeWithTag("harness_models_add_connect").assertIsEnabled().performClick()
        val connect = actions.single() as NativeHarnessUiAction.ConnectProvider
        assertEquals("http://192.168.1.20:8080", connect.request.baseUrl)
        assertEquals(false, connect.saveWithoutModels)
        rule.runOnIdle {
            state = provider(HarnessProviderConnectUi(HarnessProviderConnectUi.Phase.CONNECTING))
        }
        rule.onNodeWithTag("harness_models_add_progress").assertIsDisplayed()
        rule.runOnIdle {
            state = provider(
                HarnessProviderConnectUi(HarnessProviderConnectUi.Phase.DONE, savedProviderId = "home-swap", modelCount = 2)
            )
        }
        rule.waitForIdle()
        assertEquals(listOf("home-swap"), opened)
        assertTrue(NativeHarnessUiAction.DismissProviderConnect in actions)
    }

    @Test
    fun staleFailureFromAnEarlierVisitIsClearedNotShown() {
        val actions = mutableListOf<NativeHarnessUiAction>()
        val failed = provider(
            HarnessProviderConnectUi(HarnessProviderConnectUi.Phase.FAILED, errorCode = "PROVIDER_DISCOVERY_NETWORK")
        )
        scrolling {
            HarnessModelsAddPage(failed, { actions += it }, {})
        }
        // A FAILED left from an earlier visit is stale on entry; the page clears it and shows no error.
        rule.onNodeWithTag("harness_models_add_save_anyway").assertDoesNotExist()
        rule.runOnIdle { assertTrue(NativeHarnessUiAction.DismissProviderConnect in actions) }
    }

    @Test
    fun failureAfterTapKeepsRetryAndSaveWithoutModels() {
        val actions = mutableListOf<NativeHarnessUiAction>()
        var state by mutableStateOf(provider())
        scrolling {
            HarnessModelsAddPage(state, { actions += it }, {})
        }
        rule.onNodeWithTag("harness_models_add_url").performTextInput("192.168.1.20:8080")
        rule.onNodeWithTag("harness_models_add_connect").performClick()
        rule.runOnIdle {
            state = provider(HarnessProviderConnectUi(HarnessProviderConnectUi.Phase.CONNECTING))
        }
        rule.runOnIdle {
            state = provider(
                HarnessProviderConnectUi(HarnessProviderConnectUi.Phase.FAILED, errorCode = "PROVIDER_DISCOVERY_NETWORK")
            )
        }
        rule.onNodeWithTag("harness_models_add_connect").performScrollTo().assertIsEnabled().performClick()
        rule.onNodeWithTag("harness_models_add_save_anyway").performScrollTo().assertIsDisplayed().performClick()
        val connects = actions.filterIsInstance<NativeHarnessUiAction.ConnectProvider>()
        assertEquals(listOf(false, false, true), connects.map { it.saveWithoutModels })
    }

    @Test
    fun providerPageSavesEditedNameAndConfirmsDelete() {
        val actions = mutableListOf<NativeHarnessUiAction>()
        scrolling {
            HarnessModelsProviderPage(provider(), "home-swap", "s1", { actions += it }, {})
        }
        rule.onNode(hasSetTextAction() and hasText("My llama-swap")).performTextReplacement("My llama-swap 2")
        rule.onNodeWithText("Save").performClick()
        val update = actions.single() as NativeHarnessUiAction.UpdateProviderField
        assertEquals("home-swap", update.providerId)
        assertEquals("My llama-swap 2", update.value)
        rule.onNodeWithTag("harness_models_delete").performScrollTo().performClick()
        rule.onNodeWithTag("harness_models_delete_confirm").performClick()
        assertEquals(NativeHarnessUiAction.DeleteProvider("home-swap"), actions.last())
    }

    @Test
    fun unknownContextIsMarkedAndKnownModelCanBeUsed() {
        val actions = mutableListOf<NativeHarnessUiAction>()
        scrolling {
            HarnessModelsProviderPage(provider(), "home-swap", "s1", { actions += it }, {})
        }
        rule.onNodeWithTag("harness_models_use_qwen").assertIsEnabled().performClick()
        rule.onNodeWithTag("harness_models_use_gemma").assertIsNotEnabled()
        assertEquals(
            NativeHarnessUiAction.SelectSessionModel("home-swap", "qwen", "s1", sessionScoped = true),
            actions.single(),
        )
    }

    @Test
    fun refreshAsksForTheKeyOnceWhenTheHostCannotReadIt() {
        val actions = mutableListOf<NativeHarnessUiAction>()
        val keyed = swapConfig.copy(
            credentialConfigured = true,
            discovery = HarnessProviderDiscoveryUi(hasRun = true, errorCode = "PROVIDER_DISCOVERY_KEY_NEEDED"),
        )
        scrolling {
            HarnessModelsProviderPage(
                provider().copy(configs = listOf(keyed, cloudConfig)), "home-swap", null, { actions += it }, {},
            )
        }
        rule.onNodeWithTag("harness_models_lookup_key").performTextInput("sk-test")
        rule.onNodeWithTag("harness_models_lookup").assertIsEnabled().performClick()
        assertEquals(NativeHarnessUiAction.DiscoverProviderModels("home-swap", "sk-test"), actions.single())
    }

    @Test
    fun setContextForUnknownModelsWritesOneFieldUpdate() {
        val actions = mutableListOf<NativeHarnessUiAction>()
        scrolling {
            HarnessModelsProviderPage(provider(), "home-swap", "s1", { actions += it }, {})
        }
        rule.onNodeWithTag("harness_models_set_context").performScrollTo().performClick()
        rule.onNodeWithTag("harness_models_set_context_apply").performScrollTo().performClick()
        val update = actions.single() as NativeHarnessUiAction.UpdateProviderField
        assertEquals("llm-pi-ai.providers.home-swap.models", update.key)
        assertTrue(update.value.contains("\"gemma\"") && update.value.contains("32768"))
        // The model the user already has a context for keeps it.
        assertTrue(update.value.contains("131072"))
    }
}
