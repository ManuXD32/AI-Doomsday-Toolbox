package com.example.llamadroid.ui.agent.harness

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HarnessModelPickerTest {
    private val efforts = listOf(
        HarnessReasoningEffortUi("low", "Low"),
        HarnessReasoningEffortUi("high", "High"),
    )
    private val deepseek = HarnessProviderOption(
        id = "deepseek-official", name = "DeepSeek",
        models = listOf("flash", "pro"),
        reasoningModels = setOf("flash"),
        reasoningEfforts = mapOf("flash" to efforts),
        modelNames = mapOf("flash" to "DeepSeek-V4.1-Flash"),
        modelContextWindows = mapOf("flash" to 128_000L),
    )
    private val custom = HarnessProviderOption(
        id = "custom", name = "Custom", models = listOf("m1"),
    )
    private val needsKey = HarnessProviderOption(
        id = "openai", name = "OpenAI", configured = false,
    )

    private class Harness(initial: NativeHarnessUiState) {
        val flow = MutableStateFlow(initial)
        val failures = mutableListOf<String>()
        var prepare: suspend (String) -> kotlinx.serialization.json.JsonObject? = { null }
        val actions = NativeHarnessProviderActions(
            state = flow,
            clientProvider = { null },
            clientOrNull = { null },
            mutate = { transform -> flow.update(transform) },
            reportFailure = { code, _ -> failures += code },
            prepareLocalModel = { prepare(it) },
            providerBindings = { emptyMap() },
            refreshSettings = {},
            refreshModelCatalog = {},
        )
    }

    private fun harness(sessionId: String? = null, thinking: Boolean = false) = Harness(
        NativeHarnessUiState(
            selectedSessionId = sessionId,
            provider = HarnessProviderUiState(
                selectedProviderId = "deepseek-official",
                selectedModel = "flash",
                providers = listOf(deepseek, custom, needsKey),
                thinkingEnabled = thinking,
            ),
        )
    )

    @Test
    fun everyModelIsPickableAndUnknownContextIsFlagged() {
        val sections = harnessPickerSections(listOf(custom, deepseek, needsKey), "deepseek-official", "")
        assertEquals(listOf("deepseek-official", "custom", "openai"), sections.map { it.provider.id })
        assertEquals(listOf("flash", "pro"), sections[0].rows.map { it.modelId })
        // "pro" has no context window: still listed, flagged for the inline context field.
        assertFalse(sections[0].rows[0].needsContext)
        assertTrue(sections[0].rows[1].needsContext)
        assertTrue(sections[0].rows[0].reasoning)
        assertTrue(sections[1].rows.single().needsContext)
        // A provider that needs a key stays visible with no rows.
        assertTrue(sections[2].rows.isEmpty())
    }

    @Test
    fun searchFiltersByLabelIdAndProviderName() {
        assertEquals(listOf("flash"), harnessPickerSections(listOf(deepseek), null, "v4.1")[0].rows.map { it.modelId })
        assertEquals(listOf("pro"), harnessPickerSections(listOf(deepseek), null, "PRO")[0].rows.map { it.modelId })
        assertEquals(2, harnessPickerSections(listOf(deepseek), null, "deepseek")[0].rows.size)
        assertTrue(harnessPickerSections(listOf(deepseek, needsKey), null, "zzz").isEmpty())
    }

    @Test
    fun contextFormattingAndParsing() {
        assertEquals("128K", harnessFormatContextWindow(128_000))
        assertEquals("1M", harnessFormatContextWindow(1_000_000))
        assertEquals("1.5K", harnessFormatContextWindow(1_500))
        assertNull(harnessFormatContextWindow(null))
        assertEquals(32_768L, harnessParseContextInput(" 32768 "))
        assertNull(harnessParseContextInput("0"))
        assertNull(harnessParseContextInput("12k"))
        assertNull(harnessParseContextInput("9999999999999"))
    }

    @Test
    fun recentsAreNewestFirstDeduplicatedCappedAndResolved() {
        var p = HarnessProviderUiState(providers = listOf(deepseek, custom))
        listOf("a", "b", "c", "d", "e", "f").forEach { p = p.withRecentModel("custom", it) }
        p = p.withRecentModel("custom", "d")
        assertEquals(listOf("d", "f", "e", "c", "b"), p.recentModels.map { it.modelId })
        val resolved = harnessPickerRecents(
            listOf(deepseek, custom),
            listOf(HarnessRecentModelUi("custom", "m1"), HarnessRecentModelUi("custom", "gone")),
        )
        assertEquals(listOf("m1"), resolved.map { it.modelId })
    }

    @Test
    fun pickerActionsMarkApplyingImmediately() {
        val base = HarnessProviderUiState()
        val model = NativeHarnessUiAction.SelectSessionModel("p", "m").pickerApplyingEdit(base)
        assertEquals(harnessModelKey("p", "m"), model?.applyingModelKey)
        assertEquals(HARNESS_DEFAULT_EFFORT_TOKEN, NativeHarnessUiAction.SelectReasoningEffort(null).pickerApplyingEdit(base)?.applyingEffort)
        assertEquals("high", NativeHarnessUiAction.SelectReasoningEffort("high").pickerApplyingEdit(base)?.applyingEffort)
        assertNull(NativeHarnessUiAction.RefreshModelCatalog.pickerApplyingEdit(base))
        assertNull(model!!.clearPickerApplying().applyingModelKey)
    }

    @Test
    fun pickerIsDisabledOnlyWhileRuntimeIsNotRunning() {
        val state = NativeHarnessUiState()
        assertFalse(harnessModelPickerEnabled(state.copy(runtime = state.runtime.copy(status = HarnessRuntimeStatus.STOPPED))))
        assertTrue(harnessModelPickerEnabled(state.copy(runtime = state.runtime.copy(status = HarnessRuntimeStatus.RUNNING))))
    }

    @Test
    fun selectingWithoutSessionStoresPreferredModelAndRecent() = runBlocking {
        val h = harness()
        h.actions.selectModel("flash", "deepseek-official")
        assertEquals("flash", h.flow.value.provider.selectedModel)
        assertEquals(listOf("flash"), h.flow.value.provider.recentModels.map { it.modelId })
        assertTrue(h.failures.isEmpty())
    }

    @Test
    fun displayedNoSessionWinsOverRawSelectedSession() = runBlocking {
        val h = harness(sessionId = "other-project-session")
        h.actions.selectModel("flash", "deepseek-official", target = HarnessModelSessionTarget(null))
        // No RPC is attempted (there is no client): it is committed as the preferred model.
        assertEquals("flash", h.flow.value.provider.selectedModel)
        assertTrue(h.failures.isEmpty())
    }

    @Test
    fun silentNoOpsBecomeNotices() = runBlocking {
        val h = harness()
        h.actions.selectModel("flash", requestedProviderId = null)
        h.actions.selectModel("flash", "missing-provider")
        h.actions.selectModel("ghost", "deepseek-official")
        h.actions.selectModel("pro", "deepseek-official") // unknown context
        assertEquals(
            listOf("PROVIDER_MISSING", "PROVIDER_MISSING", "MODEL_UNKNOWN", "MODEL_CONTEXT_UNKNOWN"),
            h.failures,
        )
        assertTrue(localizedHarnessNoticeMessage("MODEL_SELECTION_STALE") != null)
        assertTrue(localizedHarnessNoticeMessage("MODEL_CONTEXT_SAVE_UNAVAILABLE") != null)
        assertTrue(localizedHarnessNoticeMessage("MODEL_UNKNOWN") != null)
        assertTrue(localizedHarnessNoticeMessage("PROVIDER_MISSING") != null)
    }

    @Test
    fun sessionChangeDuringPreparationReportsStale() = runBlocking {
        val llama = HarnessProviderOption(id = "adt-llama-server", name = "llama", models = listOf("llama:7"))
        val h = Harness(NativeHarnessUiState(
            selectedSessionId = "s1",
            provider = HarnessProviderUiState(selectedProviderId = "adt-llama-server", providers = listOf(llama)),
        ))
        h.prepare = {
            h.flow.update { it.copy(selectedSessionId = "s2") }
            null
        }
        h.actions.selectModel("llama:7", "adt-llama-server")
        assertEquals(listOf("MODEL_SELECTION_STALE"), h.failures)
    }

    @Test
    fun effortWithoutSessionIsStoredForTheNextSession() = runBlocking {
        val h = harness()
        h.actions.selectReasoningEffort("high", null)
        assertEquals("high", h.flow.value.provider.selectedReasoningEffort)
        assertTrue(h.flow.value.provider.thinkingEnabled)
        h.actions.selectReasoningEffort(null, HarnessModelSessionTarget(null))
        assertNull(h.flow.value.provider.selectedReasoningEffort)
        assertTrue(h.failures.isEmpty())
    }

    @Test
    fun invalidEffortIsReported() = runBlocking {
        val h = harness()
        h.actions.selectReasoningEffort("max", null)
        assertEquals(listOf("MODEL_REASONING_EFFORT_INVALID"), h.failures)
    }

    @Test
    fun unknownContextWithoutStorableRowReportsNotice() = runBlocking {
        val h = harness()
        h.actions.saveContextThenSelect("custom", "m1", 32_000L, null)
        assertEquals(listOf("MODEL_CONTEXT_SAVE_UNAVAILABLE"), h.failures)
    }
}
