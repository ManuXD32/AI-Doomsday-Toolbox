package com.example.llamadroid.harness

import android.content.Context
import androidx.core.content.edit
import com.example.llamadroid.harness.client.HarnessClient
import com.example.llamadroid.harness.client.HarnessRpcResult
import com.example.llamadroid.ui.agent.harness.NativeHarnessCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray

const val HARNESS_SUBAGENT_MIN_LIMIT = 1
const val HARNESS_SUBAGENT_MAX_LIMIT = 8
const val HARNESS_SUBAGENT_DEFAULT_LIMIT = 2

/** App-wide subagent switch: Off forbids spawning (maxDepth 0); On allows one level and [limit] active. */
data class HarnessSubagentConfig(
    val enabled: Boolean = true,
    val limit: Int = HARNESS_SUBAGENT_DEFAULT_LIMIT,
) {
    val maxDepth: Int get() = if (enabled) 1 else 0
    val maxActiveSubagents: Int get() = limit.coerceIn(HARNESS_SUBAGENT_MIN_LIMIT, HARNESS_SUBAGENT_MAX_LIMIT)
    fun normalized(): HarnessSubagentConfig = copy(limit = maxActiveSubagents)
}

/** Persistence seam; the app wires [HarnessSubagentSettings], tests use [InMemory]. */
interface HarnessSubagentStore {
    fun read(): HarnessSubagentConfig
    fun write(config: HarnessSubagentConfig)

    class InMemory(private var config: HarnessSubagentConfig = HarnessSubagentConfig()) : HarnessSubagentStore {
        override fun read(): HarnessSubagentConfig = config
        override fun write(config: HarnessSubagentConfig) { this.config = config.normalized() }
    }
}

/** SharedPreferences-backed [HarnessSubagentStore] in its own file so `SettingsRepository` does not grow. */
class HarnessSubagentSettings private constructor(context: Context) : HarnessSubagentStore {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val mutableConfig = MutableStateFlow(
        HarnessSubagentConfig(
            enabled = preferences.getBoolean(KEY_ENABLED, true),
            limit = preferences.getInt(KEY_LIMIT, HARNESS_SUBAGENT_DEFAULT_LIMIT),
        ).normalized()
    )
    val config: StateFlow<HarnessSubagentConfig> = mutableConfig.asStateFlow()

    override fun read(): HarnessSubagentConfig = mutableConfig.value

    override fun write(config: HarnessSubagentConfig) {
        val normalized = config.normalized()
        preferences.edit {
            putBoolean(KEY_ENABLED, normalized.enabled)
            putInt(KEY_LIMIT, normalized.limit)
        }
        mutableConfig.value = normalized
    }

    companion object {
        const val PREFERENCES_NAME = "harness_subagents"
        const val KEY_ENABLED = "enabled"
        const val KEY_LIMIT = "limit"

        @Volatile private var instance: HarnessSubagentSettings? = null

        fun get(context: Context): HarnessSubagentSettings =
            instance ?: synchronized(this) {
                instance ?: HarnessSubagentSettings(context).also { instance = it }
            }
    }
}

/** Writes both limits into the DeepSeek Harness `subagent` settings namespace (applies live). */
suspend fun HarnessClient.applySubagentConfig(config: HarnessSubagentConfig): Boolean = runCatching {
    val operations = buildJsonArray {
        add(NativeHarnessCapabilities.setOperation(listOf("maxDepth"), JsonPrimitive(config.maxDepth)))
        add(NativeHarnessCapabilities.setOperation(listOf("maxActiveSubagents"), JsonPrimitive(config.maxActiveSubagents)))
    }
    NativeHarnessCapabilities.mutateSettings(this, "subagent", operations, null) is HarnessRpcResult.Success
}.getOrDefault(false)
