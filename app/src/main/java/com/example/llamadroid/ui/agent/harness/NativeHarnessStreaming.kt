package com.example.llamadroid.ui.agent.harness

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/** Raw history cursors must survive transcript filtering and bounded rendering. */
internal data class HarnessSessionPageState(
    val throughSeq: Long,
    val beforeSeq: Long?
)

internal fun harnessRecordSequence(record: JsonObject): Long? =
    record.long("seq") ?: record.objectValue("event")?.long("seq")

internal fun harnessMinimumRecordSequence(records: List<JsonObject>): Long? =
    records.mapNotNull(::harnessRecordSequence).minOrNull()

/** Replays the official compact baseline without turning metadata into chat text. */
internal fun harnessCompactedStreamText(stream: List<JsonObject>): String =
    stream.joinToString("") { record ->
        when (record.string("type")) {
            "text-chunks", "reasoning-chunks" -> record.stringArray("texts").joinToString("")
            "chunk" -> harnessAssistantChunkText(record.objectValue("chunk"))
            else -> ""
        }
    }

/** Only text/reasoning blocks belong in the live assistant preview. */
internal fun harnessAssistantChunkText(chunk: JsonElement?): String {
    val value = chunk?.jsonObjectOrNull() ?: return ""
    return when (value.string("type")) {
        "text-delta", "reasoning-delta" -> value.string("text").orEmpty()
        // block-end carries the complete assembled block after its deltas. The
        // native preview already appended those deltas, so appending this value
        // would duplicate every streamed sentence.
        "block-end" -> ""
        else -> ""
    }
}

internal enum class HarnessAssistantFrameResult {
    START,
    CHUNK,
    END,
    IGNORE,
    INVALID
}

/** Validates the revision/attempt/index contract before mutating the transcript. */
internal class HarnessAssistantStreamTracker {
    private var revision: Int? = null
    private var attemptId: String? = null
    private var nextIndex: Int? = null

    fun reset(baseline: JsonObject?) {
        revision = baseline?.int("revision")
        val attempt = baseline?.objectValue("activeAttempt")
        attemptId = attempt?.string("attemptId")
        nextIndex = attempt?.int("nextIndex")
    }

    fun accept(frame: JsonObject): HarnessAssistantFrameResult {
        val type = frame.string("type") ?: return HarnessAssistantFrameResult.INVALID
        val frameRevision = frame.int("revision") ?: return HarnessAssistantFrameResult.INVALID
        val previousRevision = revision
        if (previousRevision != null && frameRevision != previousRevision + 1) {
            return HarnessAssistantFrameResult.INVALID
        }
        val frameAttempt = frame.string("attemptId")
        return when (type) {
            "start" -> {
                val startAttempt = frameAttempt?.takeIf(String::isNotBlank)
                    ?: return HarnessAssistantFrameResult.INVALID
                if (attemptId != null) return HarnessAssistantFrameResult.INVALID
                revision = frameRevision
                attemptId = startAttempt
                nextIndex = 0
                HarnessAssistantFrameResult.START
            }
            "chunk" -> {
                revision = frameRevision
                if (attemptId == null) return HarnessAssistantFrameResult.IGNORE
                if (frameAttempt != attemptId || frame.int("index") != nextIndex) {
                    return HarnessAssistantFrameResult.INVALID
                }
                nextIndex = requireNotNull(nextIndex) + 1
                HarnessAssistantFrameResult.CHUNK
            }
            "end" -> {
                revision = frameRevision
                if (attemptId == null) return HarnessAssistantFrameResult.IGNORE
                if (frameAttempt != attemptId || frame.int("index") != nextIndex) {
                    return HarnessAssistantFrameResult.INVALID
                }
                attemptId = null
                nextIndex = null
                HarnessAssistantFrameResult.END
            }
            else -> HarnessAssistantFrameResult.INVALID
        }
    }
}

/**
 * Keeps stream-frame parsing out of the controller's lifecycle and action code.
 *
 * Text deltas are appended to a per-session [StringBuilder] and published at most once per
 * [flushIntervalMs]; every other transcript mutation must call [flush] first so ordering is kept.
 */
internal class NativeHarnessAssistantStreamUi(
    private val trackers: ConcurrentHashMap<String, HarnessAssistantStreamTracker>,
    private val scope: CoroutineScope,
    private val flushIntervalMs: Long = HARNESS_STREAM_FLUSH_INTERVAL_MS,
    private val mutate: suspend ((NativeHarnessUiState) -> NativeHarnessUiState) -> Unit
) {
    private class Pending(val text: StringBuilder = StringBuilder()) {
        var dirty = false
        var timer: Job? = null
        val lock = Mutex()
    }

    private val pending = ConcurrentHashMap<String, Pending>()

    suspend fun showBaseline(sessionId: String, text: String) {
        if (text.isBlank()) return
        val entry = pendingFor(sessionId)
        entry.lock.withLock {
            entry.text.setLength(0)
            entry.text.append(text)
            publish(sessionId, entry, isStreaming = true)
        }
    }

    suspend fun apply(sessionId: String, frame: JsonObject) {
        val tracker = trackers.computeIfAbsent(sessionId) { HarnessAssistantStreamTracker() }
        when (tracker.accept(frame)) {
            HarnessAssistantFrameResult.INVALID -> throw IllegalStateException("assistant stream continuity error")
            HarnessAssistantFrameResult.IGNORE -> return
            else -> Unit
        }
        when (frame.string("type")) {
            "start" -> {
                val entry = pendingFor(sessionId)
                entry.lock.withLock {
                    entry.text.setLength(0)
                    publish(sessionId, entry, isStreaming = true)
                }
            }
            "chunk" -> harnessAssistantChunkText(frame["chunk"] ?: JsonNull)
                .takeIf(String::isNotEmpty)
                ?.let { append(sessionId, it) }
            "end" -> {
                flush(sessionId)
                discard(sessionId)
                mutate { current ->
                    // turn/start and turn/end (and snapshots) own canCancelTurn; an assistant
                    // stream ending mid-turn (tools follow) must not hide Stop.
                    current.copy(
                        transcript = current.transcript.map { item ->
                            if (item.id.startsWith("stream-$sessionId")) item.copy(isStreaming = false) else item
                        }
                    )
                }
            }
        }
    }

    /** Publishes buffered text now; call before any other transcript mutation for ordering. */
    suspend fun flush(sessionId: String) {
        val entry = pending[sessionId] ?: return
        entry.lock.withLock {
            if (entry.dirty) publish(sessionId, entry, isStreaming = true)
        }
    }

    /** Drops the buffer (snapshot replaced the transcript, or the stream ended). */
    fun discard(sessionId: String) {
        pending.remove(sessionId)?.timer?.cancel()
    }

    private fun pendingFor(sessionId: String): Pending = pending.computeIfAbsent(sessionId) { Pending() }

    private suspend fun append(sessionId: String, text: String) {
        val entry = pendingFor(sessionId)
        entry.lock.withLock {
            // Keep memory bounded; boundedHarnessMessage truncates to this size anyway.
            if (entry.text.length <= HARNESS_MAX_RENDERED_MESSAGE_CHARACTERS) entry.text.append(text)
            entry.dirty = true
            if (entry.timer?.isActive != true) {
                entry.timer = scope.launch {
                    delay(flushIntervalMs)
                    entry.lock.withLock {
                        if (entry.dirty && pending[sessionId] === entry) {
                            publish(sessionId, entry, isStreaming = true)
                        }
                    }
                }
            }
        }
    }

    /** Caller holds [Pending.lock]. Only the touched message is rebuilt. */
    private suspend fun publish(sessionId: String, entry: Pending, isStreaming: Boolean) {
        entry.dirty = false
        val full = entry.text.toString()
        val id = "stream-$sessionId"
        mutate { current ->
            val index = current.transcript.indexOfFirst { it.id == id }
            val existing = current.transcript.getOrNull(index)
            val item = HarnessTranscriptItem(
                id = id,
                role = HarnessTranscriptRole.ASSISTANT,
                text = boundedHarnessMessage(full),
                label = "Harness",
                isStreaming = isStreaming,
                isExpandable = full.length > 2_000,
                isExpanded = existing?.isExpanded ?: false
            )
            val next = when {
                index < 0 -> current.transcript + item
                index == current.transcript.lastIndex -> current.transcript.dropLast(1) + item
                else -> current.transcript.filterNot { it.id == id } + item
            }
            current.copy(transcript = boundedHarnessTranscript(next))
        }
    }
}

const val HARNESS_STREAM_FLUSH_INTERVAL_MS = 50L
