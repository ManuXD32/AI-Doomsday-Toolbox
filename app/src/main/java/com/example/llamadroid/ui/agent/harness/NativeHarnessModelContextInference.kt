package com.example.llamadroid.ui.agent.harness

import com.example.llamadroid.service.compaction.inferNativeHarnessContextWindow
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Context used for a discovered model that reports none and has no size token in its id or name. */
internal const val NATIVE_HARNESS_DEFAULT_CONTEXT_WINDOW = 32_768L

/** Fills a missing context window: reported value, then the id/name token, then [default]. */
internal fun withNativeHarnessContextDefault(
    model: HarnessDiscoveredModelUi,
    default: Long? = NATIVE_HARNESS_DEFAULT_CONTEXT_WINDOW,
): HarnessDiscoveredModelUi =
    if (model.contextWindow != null) model
    else model.copy(
        contextWindow = inferNativeHarnessContextWindow(model.id, model.name)
            ?: default?.takeIf { it > 0L },
    )

/** Sets [context] on every model row that has no positive `contextWindow`; null when the JSON is invalid. */
internal fun setNativeHarnessUnknownContexts(rowsText: String, context: Long): String? {
    val rows = runCatching { parseHarnessJsonValue(rowsText)?.jsonArrayOrNull() }.getOrNull() ?: return null
    return buildJsonArray {
        rows.forEach { element ->
            val row = element.jsonObjectOrNull()
            if (row == null || (row.long("contextWindow") ?: 0L) > 0L || row.string("id").isNullOrBlank() ||
                row.string("id")!!.startsWith("llama:")
            ) {
                add(element)
            } else {
                add(buildJsonObject {
                    row.forEach { (k, v) -> if (k != "contextWindow") put(k, v) }
                    put("contextWindow", context)
                })
            }
        }
    }.toString()
}
