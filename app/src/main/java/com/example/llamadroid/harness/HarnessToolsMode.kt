package com.example.llamadroid.harness

import android.content.Context
import androidx.core.content.edit
import com.example.llamadroid.harness.client.HarnessCallPolicy
import com.example.llamadroid.harness.client.HarnessClient
import com.example.llamadroid.harness.client.HarnessRpcResult
import com.example.llamadroid.ui.agent.harness.boolean
import com.example.llamadroid.ui.agent.harness.jsonObjectOrNull
import com.example.llamadroid.ui.agent.harness.objectArray
import com.example.llamadroid.ui.agent.harness.string
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Which Harness agent preset new chats use: automatic by model window, always compact, or the server default. */
enum class HarnessToolsMode(val storageValue: String) {
    AUTO("auto"),
    COMPACT("compact"),
    FULL("full");

    companion object {
        fun fromStorage(value: String?): HarnessToolsMode = entries.firstOrNull { it.storageValue == value } ?: AUTO
    }
}

/** Preset shipped by the ADT plugin for small context windows; older payloads do not have it. */
const val HARNESS_COMPACT_PRESET_ID = "adt-compact"

/** Models with a window up to this size get the compact preset in [HarnessToolsMode.AUTO]. */
const val HARNESS_COMPACT_CONTEXT_LIMIT = 32_768L

/** True when [mode] asks for the compact preset for a model with [contextWindow] (null = unknown). */
fun harnessCompactWanted(mode: HarnessToolsMode, contextWindow: Long?): Boolean = when (mode) {
    HarnessToolsMode.COMPACT -> true
    HarnessToolsMode.FULL -> false
    HarnessToolsMode.AUTO -> contextWindow != null && contextWindow in 1L..HARNESS_COMPACT_CONTEXT_LIMIT
}

/**
 * The preset id to pass to `session/create` or `agentPresets/select`, or null for the server default.
 * [availablePresetIds] is the usable roster; null/absent `adt-compact` always falls back to no preset.
 */
fun resolveHarnessAgentPreset(
    mode: HarnessToolsMode,
    contextWindow: Long?,
    availablePresetIds: Collection<String>?,
): String? = HARNESS_COMPACT_PRESET_ID.takeIf {
    harnessCompactWanted(mode, contextWindow) && availablePresetIds?.contains(it) == true
}

/** Usable (not broken) preset ids of `agentPresets/list` plus the server's default preset id. */
data class HarnessPresetRoster(val usableIds: List<String>, val defaultId: String?)

/** Reads the preset roster, or null when the call failed. */
suspend fun HarnessClient.agentPresetRoster(): HarnessPresetRoster? {
    val result = call("agentPresets", "list", policy = HarnessCallPolicy.SafeRead) as? HarnessRpcResult.Success
        ?: return null
    val rows = result.value.jsonObjectOrNull()?.objectArray("presets").orEmpty()
    val usable = rows.filter { it.string("broken") == null }
    return HarnessPresetRoster(
        usableIds = usable.mapNotNull { it.string("id") },
        defaultId = usable.firstOrNull { it.boolean("isDefault") == true }?.string("id"),
    )
}

/**
 * Applies the preset implied by [mode] and [contextWindow] to a blank [sessionId] with `agentPresets/select`.
 * When the preset would be none but [currentPresetId] is the compact one (the model grew), the roster default
 * is restored. Never throws and never reports: a locked session (it already has turns) or a missing preset
 * simply keeps what it has. Returns the selected preset id, or null when nothing was changed.
 */
suspend fun HarnessClient.applyToolsPreset(
    sessionId: String,
    mode: HarnessToolsMode,
    contextWindow: Long?,
    currentPresetId: String? = null,
): String? {
    val wanted = harnessCompactWanted(mode, contextWindow)
    if (!wanted && currentPresetId != HARNESS_COMPACT_PRESET_ID) return null
    val roster = runCatching { agentPresetRoster() }.getOrNull() ?: return null
    val target = if (wanted) {
        resolveHarnessAgentPreset(mode, contextWindow, roster.usableIds)
    } else roster.defaultId?.takeIf { it != HARNESS_COMPACT_PRESET_ID && it in roster.usableIds }
    if (target == null || target == currentPresetId) return null
    val ok = runCatching {
        call("agentPresets", "select", buildJsonObject {
            put("agentId", sessionId)
            put("agentPreset", target)
        }) is HarnessRpcResult.Success
    }.getOrDefault(false)
    return target.takeIf { ok }
}

/** App-wide choice of [HarnessToolsMode]; own preferences file so it does not grow `SettingsRepository`. */
class HarnessToolsSettings private constructor(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val mutableMode = MutableStateFlow(HarnessToolsMode.fromStorage(preferences.getString(KEY_MODE, null)))

    val mode: StateFlow<HarnessToolsMode> = mutableMode.asStateFlow()

    fun setMode(value: HarnessToolsMode) {
        preferences.edit { putString(KEY_MODE, value.storageValue) }
        mutableMode.value = value
    }

    companion object {
        const val PREFERENCES_NAME = "harness_tools_mode"
        const val KEY_MODE = "mode"

        @Volatile private var instance: HarnessToolsSettings? = null

        fun get(context: Context): HarnessToolsSettings =
            instance ?: synchronized(this) {
                instance ?: HarnessToolsSettings(context).also { instance = it }
            }
    }
}
