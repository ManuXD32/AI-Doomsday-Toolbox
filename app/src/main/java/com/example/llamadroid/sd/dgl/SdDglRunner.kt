package com.example.llamadroid.sd.dgl

import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/** `sd-cli -M dgl --check` rejected the script; [output] is the CLI's combined stdout/stderr tail. */
class SdDglCheckFailedException(val output: String, val exitCode: Int?) :
    IllegalStateException("DGL script check failed (exit ${exitCode ?: "timeout"}): ${output.take(500)}")

/** Writes DGL scripts and runs the cheap `--check` pre-flight (syntax, signatures, static types; no weights). */
object SdDglRunner {
    private const val CHECK_TIMEOUT_SECONDS = 90L
    private const val OUTPUT_TAIL_CHARS = 4000
    private const val SCRIPT_RETENTION_MS = 24L * 60 * 60 * 1000

    /** Writes [job]'s script (UTF-8) into [scriptDir] and prunes scripts older than a day. */
    fun writeScript(scriptDir: File, job: SdDglJob): File {
        scriptDir.mkdirs()
        val cutoff = System.currentTimeMillis() - SCRIPT_RETENTION_MS
        scriptDir.listFiles { file -> file.extension == "dgl" && file.lastModified() < cutoff }?.forEach { it.delete() }
        val file = File(scriptDir, job.scriptFileName)
        file.writeText(job.script, Charsets.UTF_8)
        return file
    }

    /** Throws [SdDglCheckFailedException] with the CLI output when the script does not pass `--check`. */
    fun check(sdBinary: File, plan: SdLaunchPlan, environment: Map<String, String>) {
        val job = plan.dglJob ?: return
        val script = requireNotNull(plan.scriptFile) { "prepare() must write the script before check()" }
        val process = ProcessBuilder(listOf(sdBinary.absolutePath) + job.checkArgs(script.absolutePath))
            .redirectErrorStream(true)
            .directory(sdBinary.parentFile)
            .also { it.environment().putAll(environment) }
            .start()
        val output = AtomicReference("")
        val reader = thread(isDaemon = true, name = "sd-dgl-check") {
            output.set(process.inputStream.bufferedReader().use { it.readText() })
        }
        if (!process.waitFor(CHECK_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            reader.join(1000)
            throw SdDglCheckFailedException(output.get().takeLast(OUTPUT_TAIL_CHARS), null)
        }
        reader.join(5000)
        if (process.exitValue() != 0) {
            throw SdDglCheckFailedException(output.get().takeLast(OUTPUT_TAIL_CHARS), process.exitValue())
        }
    }
}
