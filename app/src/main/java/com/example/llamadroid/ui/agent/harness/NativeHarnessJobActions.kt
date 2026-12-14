package com.example.llamadroid.ui.agent.harness

import com.example.llamadroid.harness.client.HarnessCallPolicy
import com.example.llamadroid.harness.client.HarnessClient
import com.example.llamadroid.harness.client.HarnessRpcResult
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * DSH 0.2.2 removed the control-stream `jobs` frame/baseline; background jobs come from the `job/list` stream
 * (`{type:'rows', jobs: JobView[]}` snapshots for one session) and are stopped with `job/kill`.
 */
internal fun followNativeHarnessJobs(client: HarnessClient, sessionId: String): Flow<List<JsonObject>> =
    client.stream(
        "job",
        "list",
        buildJsonObject { put("request", buildJsonObject { put("sessionId", sessionId) }) },
    ).mapNotNull { frame ->
        if (frame.string("type") == "rows") frame.jsonObjectOrNull()?.objectArray("jobs") else null
    }

internal suspend fun killNativeHarnessJob(client: HarnessClient, sessionId: String, jobId: String): HarnessRpcResult =
    client.call(
        "job",
        "kill",
        buildJsonObject {
            put("request", buildJsonObject {
                put("sessionId", sessionId)
                put("jobId", jobId)
            })
        },
        HarnessCallPolicy.NoRetry,
    )

/** Last text kept for the one expanded job (the Jobs tab shows a bounded monospace box). */
internal const val HARNESS_JOB_OUTPUT_CAP = 64 * 1024

/** Two-press Stop: the second press must land within this window or the button resets. */
internal const val HARNESS_JOB_STOP_CONFIRM_MS = 3_000L

private const val JOB_FOLLOW_MAX_RETRIES = 3
private const val JOB_FOLLOW_RETRY_DELAY_MS = 1_000L

@Immutable
data class HarnessJobOutputUi(
    val jobId: String,
    val text: String = "",
    /** Resume cursor from the last `output` frame; sent as `from` when the stream reopens. */
    val next: Long? = null,
    val opened: Boolean = false,
    val finished: Boolean = false,
    val status: String? = null,
    val detail: String? = null,
    val failed: Boolean = false,
)

/** `job/follow {sessionId, jobId, from?}` stream: `opened`, `output {chunks, next}`, terminal `status`. */
internal fun followNativeHarnessJob(client: HarnessClient, sessionId: String, jobId: String, from: Long?): Flow<JsonObject> =
    client.stream(
        "job",
        "follow",
        buildJsonObject {
            put("request", buildJsonObject {
                put("sessionId", sessionId)
                put("jobId", jobId)
                if (from != null) put("from", from)
            })
        },
    ).map { it.jsonObjectOrNull() ?: JsonObject(emptyMap()) }

internal fun capJobOutput(text: String, cap: Int = HARNESS_JOB_OUTPUT_CAP): String =
    if (text.length <= cap) text else text.substring(text.length - cap)

internal fun applyJobFollowFrame(current: HarnessJobOutputUi, frame: JsonObject): HarnessJobOutputUi =
    when (frame.string("type")) {
        "opened" -> current.copy(
            opened = true,
            failed = false,
            next = current.next ?: frame.long("from"),
            status = frame.objectValue("job")?.string("status") ?: current.status,
        )
        "output" -> {
            val added = frame.objectArray("chunks").joinToString("") { it.string("text").orEmpty() }
            current.copy(
                text = capJobOutput(current.text + added),
                next = frame.long("next") ?: current.next,
                failed = false,
            )
        }
        "status" -> {
            val job = frame.objectValue("job")
            current.copy(
                finished = true,
                status = job?.string("status") ?: current.status,
                detail = job?.string("detail") ?: current.detail,
            )
        }
        else -> current
    }

/** Result of pressing Stop: the new armed job id and whether `job/kill` should be sent now. */
internal data class JobStopPress(val armedJobId: String?, val confirmed: Boolean)

internal fun pressJobStop(armedJobId: String?, pressedJobId: String): JobStopPress =
    if (armedJobId == pressedJobId) JobStopPress(null, true) else JobStopPress(pressedJobId, false)

internal fun HarnessJobUi.isRunning(): Boolean = statusLabel == "running" || statusLabel == "stopping"

/** "m:ss" or "h:mm:ss"; finished jobs freeze at their end time. */
internal fun formatJobElapsed(job: HarnessJobUi, nowMillis: Long): String? {
    val start = job.startedAtMillis ?: return null
    val seconds = ((job.finishedAtMillis ?: nowMillis) - start).coerceAtLeast(0L) / 1000L
    val h = seconds / 3600L
    val m = seconds % 3600L / 60L
    val s = seconds % 60L
    return if (h > 0) String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, s)
    else String.format(java.util.Locale.ROOT, "%d:%02d", m, s)
}

/**
 * Follows only the expanded job. Calling [follow] again (or with null) cancels the previous stream; stream
 * errors resume from the last `next` cursor a few times before the box reports failure.
 */
internal class NativeHarnessJobFollower(
    private val scope: CoroutineScope,
    private val state: StateFlow<NativeHarnessUiState>,
    private val clientOrNull: suspend () -> HarnessClient?,
    private val mutate: suspend ((NativeHarnessUiState) -> NativeHarnessUiState) -> Unit,
) {
    private var job: Job? = null

    suspend fun follow(jobId: String?) {
        job?.cancel()
        job = null
        if (jobId == null) {
            mutate { it.copy(extensions = it.extensions.copy(jobOutput = null)) }
            return
        }
        val sessionId = state.value.selectedSessionId ?: return
        val client = clientOrNull() ?: return
        mutate { it.copy(extensions = it.extensions.copy(jobOutput = HarnessJobOutputUi(jobId))) }
        job = scope.launch(Dispatchers.IO) {
            var attempts = 0
            while (true) {
                val current = state.value.extensions.jobOutput?.takeIf { it.jobId == jobId } ?: return@launch
                try {
                    followNativeHarnessJob(client, sessionId, jobId, current.next).collect { frame ->
                        mutate { s ->
                            val out = s.extensions.jobOutput?.takeIf { it.jobId == jobId } ?: return@mutate s
                            s.copy(extensions = s.extensions.copy(jobOutput = applyJobFollowFrame(out, frame)))
                        }
                    }
                    return@launch
                } catch (error: Throwable) {
                    if (error is CancellationException) throw error
                    if (state.value.extensions.jobOutput?.finished == true) return@launch
                    if (++attempts > JOB_FOLLOW_MAX_RETRIES) {
                        mutate { s ->
                            val out = s.extensions.jobOutput?.takeIf { it.jobId == jobId } ?: return@mutate s
                            s.copy(extensions = s.extensions.copy(jobOutput = out.copy(failed = true)))
                        }
                        return@launch
                    }
                    delay(JOB_FOLLOW_RETRY_DELAY_MS)
                }
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }
}
