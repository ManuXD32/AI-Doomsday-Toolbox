package com.example.llamadroid.service

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** llama.cpp `timings` of one /completion response. */
data class BenchTimings(
    val promptPerSecond: Double,
    val predictedPerSecond: Double,
    val promptN: Int,
    val predictedN: Int
)

/** One benchmark run: timings plus per-run process counter deltas (null = unreadable or reset). */
data class BenchRun(
    val timings: BenchTimings,
    val readBytes: Long?,
    val majorFaults: Long?,
    val elapsedMs: Long
) {
    /** GB read from storage per generated token, null when unknown. */
    val readGbPerToken: Double?
        get() = readBytes?.takeIf { timings.predictedN > 0 }?.let { it / GB / timings.predictedN }

    companion object { const val GB = 1073741824.0 }
}

/** Everything the report needs besides the runs. */
data class BenchReportInfo(
    val modelFile: String?,
    val engine: String?,
    val argvFingerprint: String?,
    val nativeCommit: String?
)

/** Pure helpers (JSON parsing, statistics, report text); unit-tested on the host. */
object LlamaBenchParsers {
    /** Parses the `timings` object of a /completion response; null when absent or unusable. */
    fun parseTimings(json: String?): BenchTimings? {
        if (json.isNullOrBlank()) return null
        val t = runCatching { JSONObject(json).optJSONObject("timings") }.getOrNull() ?: return null
        if (!t.has("predicted_per_second") || !t.has("prompt_per_second")) return null
        val pp = t.optDouble("prompt_per_second", Double.NaN)
        val tg = t.optDouble("predicted_per_second", Double.NaN)
        if (pp.isNaN() || tg.isNaN()) return null
        return BenchTimings(pp, tg, t.optInt("prompt_n", 0), t.optInt("predicted_n", 0))
    }

    /** end - start, or null when either is missing or the counter went backwards (reset/restart). */
    fun delta(start: Long?, end: Long?): Long? =
        if (start == null || end == null || end < start) null else end - start

    fun median(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val s = values.sorted()
        val mid = s.size / 2
        return if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2.0
    }

    /** Short (8 hex) SHA-256 of the redacted command string. */
    fun fingerprint(commandString: String): String =
        MessageDigest.getInstance("SHA-256").digest(commandString.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(8)

    private fun f(v: Double?, digits: Int = 2) = v?.let { String.format(Locale.US, "%.${digits}f", it) } ?: "n/a"

    /** Plain-text report for the Copy button (English, locale independent). */
    fun reportText(info: BenchReportInfo, runs: List<BenchRun>): String = buildString {
        appendLine("llama-server benchmark")
        appendLine("Model: ${info.modelFile ?: "n/a"}")
        appendLine("Engine: ${info.engine ?: "n/a"}")
        appendLine("Argv fingerprint: ${info.argvFingerprint ?: "n/a"}")
        appendLine("Native commit: ${info.nativeCommit ?: "n/a"}")
        runs.forEachIndexed { i, r ->
            appendLine(
                "Run ${i + 1}: pp ${f(r.timings.promptPerSecond)} t/s (${r.timings.promptN} tok), " +
                    "tg ${f(r.timings.predictedPerSecond)} t/s (${r.timings.predictedN} tok), " +
                    "read ${f(r.readBytes?.let { it / BenchRun.GB })} GB " +
                    "(${f(r.readGbPerToken, 3)} GB/token), major faults ${r.majorFaults ?: "n/a"}, " +
                    "elapsed ${f(r.elapsedMs / 1000.0, 1)} s"
            )
        }
        appendLine("Prompts: distinct prompt per run")
        append(
            "Median: pp ${f(median(runs.map { it.timings.promptPerSecond }))} t/s, " +
                "tg ${f(median(runs.map { it.timings.predictedPerSecond }))} t/s"
        )
    }
}

/**
 * Benchmarks a running local llama-server through its own /completion endpoint with a fixed
 * prompt and sampler (deterministic, no prompt cache), three runs in sequence.
 */
object LlamaServerBenchmark {
    const val RUNS = 3
    const val PROMPT = "Count from 1 to 10, separated by commas."

    /** R43: one distinct fixed prompt (similar length) per run so run 1 cannot warm the page cache for runs 2-3. */
    val PROMPTS = listOf(
        PROMPT,
        "List the first ten even numbers, separated by commas.",
        "Name the seven days of the week, separated by commas."
    )
    private const val N_PREDICT = 32
    private const val RUN_TIMEOUT_MIN = 15L
    private val JSON_TYPE = "application/json".toMediaType()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(LlamaServerAuth.interceptor)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(RUN_TIMEOUT_MIN, TimeUnit.MINUTES)
            .callTimeout(RUN_TIMEOUT_MIN, TimeUnit.MINUTES)
            .build()
    }

    /** Runs [RUNS] sequential completions; throws on HTTP/parse failure; cancellable. */
    suspend fun run(port: Int, onProgress: (run: Int, total: Int) -> Unit): List<BenchRun> =
        withContext(Dispatchers.IO) {
            val runs = ArrayList<BenchRun>()
            for (i in 1..RUNS) {
                currentCoroutineContext().ensureActive()
                onProgress(i, RUNS)
                val start = LlamaProcessTelemetry.readCounters(port)
                val t0 = System.currentTimeMillis()
                val body = post(port, i)
                val elapsed = System.currentTimeMillis() - t0
                val end = LlamaProcessTelemetry.readCounters(port)
                val timings = LlamaBenchParsers.parseTimings(body)
                    ?: throw IOException("Response has no timings")
                runs += BenchRun(
                    timings,
                    LlamaBenchParsers.delta(start?.readBytes, end?.readBytes),
                    LlamaBenchParsers.delta(start?.majorFaults, end?.majorFaults),
                    elapsed
                )
            }
            runs
        }

    /** Fixed benchmark request; ignore_eos keeps models that emit EOS at once generating n_predict tokens. */
    internal fun requestJson(run: Int = 1): JSONObject = JSONObject()
        .put("prompt", PROMPTS[(run - 1).coerceAtLeast(0) % PROMPTS.size])
        .put("n_predict", N_PREDICT)
        .put("ignore_eos", true)
        .put("temperature", 0)
        .put("seed", 42)
        .put("cache_prompt", false)

    private suspend fun post(port: Int, run: Int): String = suspendCancellableCoroutine { cont ->
        val json = requestJson(run)
        val request = Request.Builder()
            .url("http://127.0.0.1:$port/completion")
            .post(json.toString().toRequestBody(JSON_TYPE))
            .build()
        val call = client.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    val text = it.body?.string().orEmpty()
                    if (!cont.isActive) return
                    if (it.isSuccessful) cont.resume(text)
                    else cont.resumeWithException(IOException("HTTP ${it.code}"))
                }
            }
        })
    }

    /** Short hash of the redacted argv of the llama-server child listening on [port], if found. */
    fun argvFingerprint(port: Int): String? = runCatching {
        LlamaPidLookup.findArgs(port)
            ?.let { LlamaBenchParsers.fingerprint(LlamaServerAuth.redact(it).joinToString(" ")) }
    }.getOrNull()

    /** llama.cpp commit (12 chars) from the bundled native build manifest, if readable. */
    fun nativeCommit(context: Context): String? = runCatching {
        context.assets.open("native_build_commits.txt").bufferedReader().useLines { lines ->
            lines.firstOrNull { it.startsWith("llama.cpp:") }
                ?.substringAfter(':')?.trim()?.substringBefore(' ')?.take(12)
        }
    }.getOrNull()
}
