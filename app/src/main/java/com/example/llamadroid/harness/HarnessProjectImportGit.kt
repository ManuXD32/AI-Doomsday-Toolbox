package com.example.llamadroid.harness

import android.content.Context
import com.example.llamadroid.data.proot.AgentProotEnvironmentPaths
import com.example.llamadroid.data.proot.AgentProotNativeBinaryProvider
import com.example.llamadroid.harness.runtime.AndroidHarnessEnvironmentProvider
import com.example.llamadroid.harness.runtime.HarnessRuntimeScope
import com.example.llamadroid.service.AgentProotLaunchOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/** Runs one git argument list for a project import. Implementations must never use a shell string. */
fun interface HarnessGitRunner {
    /** [stageName] is a directory below the staging base; [args] already end in the guest destination. */
    suspend fun run(stageName: String, args: List<String>)
}

internal const val HARNESS_IMPORT_STAGING = ".adt-import-staging"

/**
 * Runs git inside the app-private Debian rootfs through the packaged broker + PRoot. Only the
 * shared projects directory is bound. The runtime does not have to be running.
 */
class HarnessProotGitRunner(private val context: Context) : HarnessGitRunner {
    override suspend fun run(stageName: String, args: List<String>) {
        val runtimeId = HarnessRuntimeScope.id(context)
        val paths = AndroidHarnessEnvironmentProvider(context).prepare(runtimeId)
        if (!File(paths.rootfs, "usr/bin/git").exists()) throw HarnessProjectImportException("IMPORT_GIT_MISSING")
        val staging = File(paths.projectsHost, "$HARNESS_IMPORT_STAGING/$stageName").canonicalFile
        require(staging.path.startsWith(paths.projectsHost.canonicalPath + File.separator)) { "IMPORT_DESTINATION_INVALID" }
        val host = HarnessRuntimeScope.host(context)
        val command = mutableListOf(
            AgentProotNativeBinaryProvider.requireBroker(host).absolutePath,
            "--max-processes", "128", "--max-open-files", "512",
            "--max-file-bytes", (512L * 1024 * 1024).toString(),
            "--term-grace-ms", "3000", "--",
            AgentProotNativeBinaryProvider.requireProot(host).absolutePath,
        )
        command += AgentProotLaunchOptions.forRootfs(paths.rootfs)
        command += listOf(
            "-b", "${paths.projectsHost.absolutePath}:${paths.projectsGuest}",
            "-b", "${paths.tempHost.absolutePath}:${AgentProotEnvironmentPaths.TMP_MOUNT}",
            "-b", "${paths.resolverFile.absolutePath}:/etc/resolv.conf",
            "-b", "/proc:/proc",
        )
        listOf("null", "zero", "random", "urandom").forEach { device ->
            val node = File("/dev", device)
            if (node.exists()) command += listOf("-b", "${node.absolutePath}:/dev/$device")
        }
        command += listOf("-w", "${paths.projectsGuest}/$HARNESS_IMPORT_STAGING/$stageName")
        command += args
        val code = withContext(Dispatchers.IO) { execute(host, paths.tempHost, command) }
        if (code.exit != 0) throw HarnessProjectImportException(classifyGitFailure(code.output))
    }

    private data class Outcome(val exit: Int, val output: String)

    private suspend fun execute(host: Context, temp: File, command: List<String>): Outcome {
        val process = ProcessBuilder(command).redirectErrorStream(true).apply {
            environment().apply {
                put("PROOT_NO_SECCOMP", "1")
                put("PROOT_TMP_DIR", temp.absolutePath)
                put("LD_LIBRARY_PATH", host.applicationInfo.nativeLibraryDir)
                AgentProotNativeBinaryProvider.locateLoader(host)?.let { put("PROOT_LOADER", it.absolutePath) }
                put("HOME", "/tmp")
                put("PATH", "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin")
                put("LANG", "C.UTF-8")
                put("LC_ALL", "C.UTF-8")
                put("GIT_TERMINAL_PROMPT", "0")
                put("GIT_ASKPASS", "/bin/false")
                put("GIT_CONFIG_NOSYSTEM", "1")
                put("GIT_CONFIG_GLOBAL", "/dev/null")
                put("GIT_LFS_SKIP_SMUDGE", "1")
            }
        }.start()
        val tail = StringBuilder()
        val reader = Thread {
            runCatching {
                process.inputStream.bufferedReader().useLines { lines -> lines.forEach { line ->
                    synchronized(tail) { if (tail.length < MAX_OUTPUT) tail.append(line.take(400)).append('\n') }
                } }
            }
        }.apply { isDaemon = true; start() }
        try {
            val finished = runInterruptible { process.waitFor(CLONE_TIMEOUT_MINUTES, TimeUnit.MINUTES) }
            if (!finished) throw HarnessProjectImportException("IMPORT_GIT_TIMEOUT")
            reader.join(2_000)
            return Outcome(process.exitValue(), synchronized(tail) { tail.toString() })
        } finally {
            if (process.isAlive) {
                process.destroy()
                runCatching { if (!process.waitFor(3, TimeUnit.SECONDS)) process.destroyForcibly() }
            }
        }
    }

    private companion object {
        const val MAX_OUTPUT = 16 * 1024
        const val CLONE_TIMEOUT_MINUTES = 20L
    }
}

/** Maps git's text to a fixed code; raw output (which may contain URLs) is never surfaced. */
internal fun classifyGitFailure(output: String): String {
    val text = output.lowercase()
    return when {
        "could not read username" in text || "authentication failed" in text || "terminal prompts disabled" in text ->
            "IMPORT_GIT_AUTH"
        "remote branch" in text && "not found" in text -> "IMPORT_GIT_BRANCH"
        "repository not found" in text || "not found" in text && "repository" in text -> "IMPORT_GIT_NOT_FOUND"
        "could not resolve host" in text || "unable to access" in text || "connection" in text -> "IMPORT_GIT_NETWORK"
        else -> "IMPORT_GIT_FAILED"
    }
}
