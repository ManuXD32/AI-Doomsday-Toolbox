package com.example.llamadroid.ui.agent.harness

import com.example.llamadroid.harness.HarnessSubagentConfig
import com.example.llamadroid.harness.HarnessSubagentStore
import com.example.llamadroid.harness.applySubagentConfig
import com.example.llamadroid.harness.client.HarnessClient
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Reads the session `plan` projection (`{active,pending}`); null/absent resets to off. */
internal fun harnessParsePlanProjection(value: JsonElement?): HarnessPlanModeUiState {
    val obj = value as? JsonObject ?: return HarnessPlanModeUiState()
    return HarnessPlanModeUiState(active = obj.boolean("active") == true, pending = (obj.int("pending") ?: 0).coerceAtLeast(0))
}

/** What the composer does when the user taps (or bare-sends) a client slash command. */
internal enum class HarnessClientCommandAction { OPEN_MODEL, OPEN_PERMISSION, INSERT, INSERT_AND_PLAN, EXECUTE }

/**
 * `/plan` inserts the token and turns plan mode on (once); any command whose `commands/list` entry has an
 * `input.hint` needs arguments, so it is only inserted, never executed bare.
 */
internal fun harnessClientCommandAction(
    command: String,
    commands: List<HarnessCommandUi>,
    planActive: Boolean,
): HarnessClientCommandAction = when {
    command == "model" -> HarnessClientCommandAction.OPEN_MODEL
    command == "permission" -> HarnessClientCommandAction.OPEN_PERMISSION
    command == "plan" -> if (planActive) HarnessClientCommandAction.INSERT else HarnessClientCommandAction.INSERT_AND_PLAN
    commands.any { it.name == "/$command" && it.hint != null } -> HarnessClientCommandAction.INSERT
    else -> HarnessClientCommandAction.EXECUTE
}

/** Plan-mode toggle and subagent limits; keeps [NativeHarnessController] small. */
internal class NativeHarnessPlanSubagentActions(
    private val clientProvider: () -> HarnessClient?,
    private val selectedSessionProvider: () -> String?,
    private val mutate: suspend ((NativeHarnessUiState) -> NativeHarnessUiState) -> Unit,
    private val reportFailure: suspend (String, String) -> Unit,
    private val store: HarnessSubagentStore,
) {
    private var appliedClient: HarnessClient? = null

    suspend fun applyPlanProjection(value: JsonElement?) {
        val plan = harnessParsePlanProjection(value)
        mutate { current -> if (current.planMode == plan) current else current.copy(planMode = plan) }
    }

    /** `/plan` or `/plan off` via `commands/execute`; works idle and mid-turn (applies from the next step). */
    suspend fun setPlanMode(enabled: Boolean) {
        val sessionId = selectedSessionProvider()?.takeIf(String::isNotBlank) ?: return
        val client = clientProvider() ?: return
        val reply = executeNativeHarnessCommand(client, sessionId, if (enabled) "/plan" else "/plan off", emptyList())
        if (!reply.accepted) {
            reportFailure(reply.code ?: "PLAN_COMMAND_FAILED", reply.text.orEmpty())
            return
        }
        mutate { current ->
            if (current.selectedSessionId != sessionId) current
            else current.copy(planMode = current.planMode.copy(active = enabled))
        }
    }

    /** Persist the choice, publish it and write it to DSH; a failed write is retried by [applyOnReady]. */
    suspend fun setSubagents(enabled: Boolean, limit: Int) {
        val config = HarnessSubagentConfig(enabled, limit).normalized()
        store.write(config)
        mutate { it.copy(subagents = config) }
        val client = clientProvider() ?: return
        if (client.applySubagentConfig(config)) appliedClient = client else {
            appliedClient = null
            reportFailure("SUBAGENT_SETTINGS_FAILED", "Could not update the subagent settings")
        }
    }

    /** Pushes the stored config once per client so the defaults (Off/On, limit 2) reach DSH. */
    suspend fun applyOnReady(client: HarnessClient) {
        val config = store.read()
        mutate { current -> if (current.subagents == config) current else current.copy(subagents = config) }
        if (appliedClient === client) return
        if (client.applySubagentConfig(config)) appliedClient = client
    }
}
