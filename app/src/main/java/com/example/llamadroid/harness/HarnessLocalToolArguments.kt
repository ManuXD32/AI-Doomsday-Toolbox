package com.example.llamadroid.harness

import org.json.JSONObject

/**
 * Small local models fill the optional escalation field `justification` of the Harness bash tool without
 * `sandbox_permissions`, and the Harness rejects that combination ("invalid escalation"). The plugin JS is
 * checksum-pinned, so the stray field is dropped here, before the tool call leaves the local provider.
 */
internal object HarnessLocalToolArguments {
    /** [argumentsJson] is a strict JSON object string (see ToolArgumentsJson.canonical); unparsable input is returned unchanged. */
    fun normalize(argumentsJson: String): String {
        if (!argumentsJson.contains("justification") && !argumentsJson.contains("sandbox_permissions")) return argumentsJson
        val obj = runCatching { JSONObject(argumentsJson) }.getOrNull() ?: return argumentsJson
        var changed = false
        val permissions = obj.opt("sandbox_permissions")
        if (obj.has("sandbox_permissions") && (permissions == null || permissions == JSONObject.NULL ||
                (permissions is String && permissions.isBlank()))) {
            obj.remove("sandbox_permissions")
            changed = true
        }
        if (obj.has("justification") && !obj.has("sandbox_permissions")) {
            obj.remove("justification")
            changed = true
        }
        return if (changed) obj.toString() else argumentsJson
    }
}
