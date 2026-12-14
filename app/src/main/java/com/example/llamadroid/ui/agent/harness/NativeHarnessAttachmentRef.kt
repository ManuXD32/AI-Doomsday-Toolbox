package com.example.llamadroid.ui.agent.harness

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Finds the full wire `ImageAttachmentRef` for an attachment shown in the structured transcript. DSH 0.2.2
 * `session/attachment` takes the whole reference; an id-only stub is the last resort and will be rejected by the Host.
 */
internal fun findNativeHarnessAttachmentRef(state: NativeHarnessUiState, attachmentId: String): JsonObject {
    fun parts(list: List<NativeHarnessStructuredTranscriptPart>): Sequence<NativeHarnessTranscriptAttachment> =
        list.asSequence().flatMap { part ->
            when (part) {
                is NativeHarnessStructuredTranscriptPart.Image -> sequenceOf(part.attachment)
                is NativeHarnessStructuredTranscriptPart.File -> sequenceOf(part.attachment)
                is NativeHarnessStructuredTranscriptPart.Tool -> parts(part.result)
                else -> emptySequence()
            }
        }
    return state.structuredTranscript.asSequence()
        .flatMap { parts(it.parts) }
        .firstOrNull { it.attachmentId == attachmentId && it.ref != null }
        ?.ref
        ?: buildJsonObject { put("attachmentId", attachmentId) }
}
