package com.example.llamadroid.ui.agent.harness

import com.example.llamadroid.harness.HARNESS_COMPACT_CONTEXT_LIMIT
import com.example.llamadroid.harness.HARNESS_COMPACT_PRESET_ID
import com.example.llamadroid.harness.HarnessToolsMode
import com.example.llamadroid.harness.applyToolsPreset
import com.example.llamadroid.harness.client.HarnessClient
import com.example.llamadroid.harness.harnessCompactWanted
import com.example.llamadroid.harness.resolveHarnessAgentPreset
import com.example.llamadroid.harness.agentPresetRoster

/** Persistence seam for the Harness tools mode; the app wires `HarnessToolsSettings`, tests use the default. */
interface NativeHarnessToolsModeStore {
    fun read(): HarnessToolsMode
    fun write(mode: HarnessToolsMode)

    /** Process-local store used when no persistent one is supplied. */
    class InMemory(private var mode: HarnessToolsMode = HarnessToolsMode.AUTO) : NativeHarnessToolsModeStore {
        override fun read(): HarnessToolsMode = mode
        override fun write(mode: HarnessToolsMode) { this.mode = mode }
    }
}

/** Effective context window of the model selected in [NativeHarnessUiState.provider], or null when unknown. */
internal fun NativeHarnessUiState.selectedModelContextWindow(): Long? {
    val model = provider.selectedModel ?: return null
    val option = provider.providers.firstOrNull { it.id == provider.selectedProviderId } ?: return null
    return option.modelContextWindows[model]?.takeIf { it > 0L }
}

/**
 * True when the open chat has started (its preset is locked), its model window is small and it is not on the
 * compact preset, so the chat should offer "Start compact chat". Never in Full mode (explicit user choice).
 */
internal fun harnessShouldSuggestCompact(state: NativeHarnessUiState): Boolean {
    if (state.selectedSessionId == null || state.transcript.isEmpty()) return false
    if (state.agentPresets.toolsMode == HarnessToolsMode.FULL) return false
    if (state.agentPresets.sessionPresetId == HARNESS_COMPACT_PRESET_ID) return false
    val window = state.selectedModelContextWindow() ?: return false
    return window <= HARNESS_COMPACT_CONTEXT_LIMIT
}

/** Preset selection for new and blank chats; keeps [NativeHarnessController] small. */
internal class NativeHarnessToolsPresetActions(
    private val stateProvider: () -> NativeHarnessUiState,
    private val mutate: suspend ((NativeHarnessUiState) -> NativeHarnessUiState) -> Unit,
    private val store: NativeHarnessToolsModeStore,
) {
    /** Persists and publishes the new mode, then re-applies it to the open chat when that is still blank. */
    suspend fun setMode(client: HarnessClient?, mode: HarnessToolsMode) {
        store.write(mode)
        mutate { it.copy(agentPresets = it.agentPresets.copy(toolsMode = mode)) }
        stateProvider().selectedSessionId?.let { reapplyIfBlank(client, it) }
    }

    /**
     * Preset id for `session/create` given the model [preferredWindow] that will be selected. [forceCompact]
     * (the "Start compact chat" action) overrides the mode. Falls back to null when `adt-compact` is missing.
     */
    suspend fun presetForNewSession(client: HarnessClient, preferredWindow: Long?, forceCompact: Boolean = false): String? {
        val mode = if (forceCompact) HarnessToolsMode.COMPACT else store.read()
        if (!harnessCompactWanted(mode, preferredWindow)) return null
        val roster = runCatching { client.agentPresetRoster() }.getOrNull()
        return resolveHarnessAgentPreset(mode, preferredWindow, roster?.usableIds)
    }

    /** After a model change: re-select the preset while the open chat has no turns (otherwise it is locked). */
    suspend fun reapplyIfBlank(client: HarnessClient?, sessionId: String) {
        val state = stateProvider()
        if (client == null || state.selectedSessionId != sessionId || state.transcript.isNotEmpty()) return
        val applied = client.applyToolsPreset(
            sessionId, store.read(), state.selectedModelContextWindow(), state.agentPresets.sessionPresetId,
        ) ?: return
        mutate { current ->
            if (current.selectedSessionId != sessionId) current
            else current.copy(agentPresets = current.agentPresets.copy(sessionPresetId = applied))
        }
    }
}
