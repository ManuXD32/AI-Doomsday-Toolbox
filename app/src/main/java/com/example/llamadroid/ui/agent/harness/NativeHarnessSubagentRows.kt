package com.example.llamadroid.ui.agent.harness

import com.example.llamadroid.harness.client.HarnessCallPolicy
import com.example.llamadroid.harness.client.HarnessClient
import com.example.llamadroid.harness.client.HarnessRpcResult
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal data class NativeHarnessSubagentRow(
    val id: String,
    val label: String,
    val mode: String?,
    val running: Boolean,
)

private const val MAX_SUBAGENT_STATE_READS = 24

/**
 * DSH 0.2.2 replaced `subagents/list` with the parent's `subagentCatalog` projection; the catalog has no activity,
 * so running state is read per child through `session/state` (bounded). Returns null when the catalog is unreadable.
 */
internal suspend fun readNativeHarnessSubagentRows(client: HarnessClient, parentSessionId: String): List<NativeHarnessSubagentRow>? {
    val catalog = readNativeHarnessSubagentCatalog(client, parentSessionId) ?: return null
    return catalog.mapIndexedNotNull { index, entry ->
        val id = entry.string("id")?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
        val running = index < MAX_SUBAGENT_STATE_READS && run {
            val state = client.call(
                "session",
                "state",
                buildJsonObject { put("request", buildJsonObject { put("sessionId", id) }) },
                HarnessCallPolicy.SafeRead,
            )
            (state as? HarnessRpcResult.Success)?.value?.jsonObjectOrNull()?.boolean("running") == true
        }
        NativeHarnessSubagentRow(id, entry.string("label") ?: entry.string("name") ?: id, entry.string("mode"), running)
    }
}
