package com.example.llamadroid.service

import com.example.llamadroid.util.NativeProcessCleanup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

/** One raw reading of a llama-server child. Null fields were unreadable. */
data class LlamaProcRaw(
    val atMs: Long,
    val readBytes: Long?,
    val majorFaults: Long?,
    val cpuTicks: Long?,
    val rssKb: Long?,
    val swapKb: Long?,
    val memAvailableKb: Long?
)

/** Derived values shown to the user; rates are null when they cannot be computed. */
data class LlamaProcTelemetry(
    val atMs: Long,
    val readMBps: Double?,
    val faultsPerSec: Double?,
    val rssBytes: Long?,
    val swapBytes: Long?,
    val freeRamBytes: Long?,
    /** Cumulative /proc/<pid>/io read_bytes (null = unreadable). */
    val readBytesTotal: Long? = null,
    /** Cumulative major page faults (null = unreadable). */
    val majorFaultsTotal: Long? = null
)

/** Cumulative process counters at one instant; null fields were unreadable. */
data class CumulativeCounters(val readBytes: Long?, val majorFaults: Long?)

/** Pure parsers (take file text) and rate math. */
object LlamaProcParsers {
    /** `read_bytes` from /proc/<pid>/io. */
    fun parseIoReadBytes(text: String?): Long? = text?.lineSequence()
        ?.firstOrNull { it.startsWith("read_bytes:") }
        ?.substringAfter(':')?.trim()?.toLongOrNull()

    /** Returns (majflt, utime+stime ticks) from /proc/<pid>/stat; comm may contain spaces/parens. */
    fun parseStat(text: String?): Pair<Long?, Long?> {
        val close = text?.lastIndexOf(')') ?: -1
        if (text == null || close < 0) return null to null
        val f = text.substring(close + 1).trim().split(Regex("\\s+")) // f[0] = field 3
        val majflt = f.getOrNull(9)?.toLongOrNull()
        val u = f.getOrNull(11)?.toLongOrNull()
        val s = f.getOrNull(12)?.toLongOrNull()
        return majflt to (if (u != null && s != null) u + s else null)
    }

    private fun kb(text: String?, key: String): Long? = text?.lineSequence()
        ?.firstOrNull { it.startsWith("$key:") }
        ?.substringAfter(':')?.trim()?.substringBefore(' ')?.toLongOrNull()

    fun parseVmRssKb(status: String?): Long? = kb(status, "VmRSS")
    fun parseVmSwapKb(status: String?): Long? = kb(status, "VmSwap")
    fun parseMemAvailableKb(meminfo: String?): Long? = kb(meminfo, "MemAvailable")

    /** Rates over [prev]..[cur]; a decreasing counter (reset/restart) or non-positive dt yields null. */
    fun derive(prev: LlamaProcRaw?, cur: LlamaProcRaw): LlamaProcTelemetry {
        val dtSec = if (prev == null) 0.0 else (cur.atMs - prev.atMs) / 1000.0
        fun rate(a: Long?, b: Long?): Double? {
            if (a == null || b == null || dtSec <= 0.0 || b < a) return null
            return (b - a) / dtSec
        }
        return LlamaProcTelemetry(
            atMs = cur.atMs,
            readMBps = rate(prev?.readBytes, cur.readBytes)?.let { it / (1024.0 * 1024.0) },
            faultsPerSec = rate(prev?.majorFaults, cur.majorFaults),
            rssBytes = cur.rssKb?.times(1024),
            swapBytes = cur.swapKb?.times(1024),
            freeRamBytes = cur.memAvailableKb?.times(1024),
            readBytesTotal = cur.readBytes,
            majorFaultsTotal = cur.majorFaults
        )
    }

    /** English one-line summary for the session log. */
    fun logLine(t: LlamaProcTelemetry): String {
        fun gb(b: Long?) = b?.let { String.format(Locale.US, "%.1f GB", it / 1073741824.0) } ?: "n/a"
        return "Telemetry: storage read " +
            (t.readMBps?.let { String.format(Locale.US, "%.0f MB/s", it) } ?: "n/a") +
            " | major faults " + (t.faultsPerSec?.let { String.format(Locale.US, "%.0f/s", it) } ?: "n/a") +
            " | RSS " + gb(t.rssBytes) + " | swap " + gb(t.swapBytes) + " | free RAM " + gb(t.freeRamBytes)
    }

    /** True when the reading is quiet enough to skip a log line (both rates ~0 or unknown). */
    fun isIdle(t: LlamaProcTelemetry): Boolean =
        (t.readMBps ?: 0.0) < 0.5 && (t.faultsPerSec ?: 0.0) < 1.0
}

/** Finds a llama-server pid by its argv (works across processes of the same uid). */
object LlamaPidLookup {
    /** Splits raw /proc/<pid>/cmdline text (NUL separated) into args. */
    fun parseCmdline(raw: String): List<String> = raw.split('\u0000').dropLastWhile { it.isEmpty() }

    /** True when argv[0] looks like llama and carries `--port <port>` or `--port=<port>`. */
    fun matchesPort(args: List<String>, port: Int): Boolean {
        if (args.isEmpty() || !args.first().substringAfterLast('/').contains("llama")) return false
        val p = port.toString()
        return args.indices.any { i ->
            (args[i] == "--port" && args.getOrNull(i + 1) == p) || args[i] == "--port=$p"
        }
    }

    /** Argv of the first process under [procRoot] matching [port], or null. */
    fun findArgs(port: Int, procRoot: File = File("/proc")): List<String>? = runCatching {
        procRoot.listFiles()?.asSequence()
            ?.filter { f -> f.name.isNotEmpty() && f.name.all { it.isDigit() } }
            ?.mapNotNull { f ->
                val raw = runCatching { File(f, "cmdline").readBytes() }.getOrNull()
                    ?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                parseCmdline(String(raw))
            }
            ?.firstOrNull { matchesPort(it, port) }
    }.getOrNull()

    fun findPid(port: Int, procRoot: File = File("/proc")): Int? = runCatching {
        procRoot.listFiles()?.asSequence()
            ?.filter { f -> f.name.isNotEmpty() && f.name.all { it.isDigit() } }
            ?.firstOrNull { f ->
                val raw = runCatching { File(f, "cmdline").readBytes() }.getOrNull()
                raw != null && raw.isNotEmpty() && matchesPort(parseCmdline(String(raw)), port)
            }?.name?.toIntOrNull()
    }.getOrNull()

    private val cache = java.util.concurrent.ConcurrentHashMap<Int, Pair<Int, Long?>>()

    /** Cached pid for [port] (validated by start time), rescanning /proc on mismatch. */
    fun pidFor(port: Int): Int? {
        cache[port]?.let { (pid, start) ->
            val now = NativeProcessCleanup.processStartTimeTicks(pid)
            if (now != null && now == start) return pid
            cache.remove(port)
        }
        val pid = findPid(port) ?: return null
        cache[port] = pid to NativeProcessCleanup.processStartTimeTicks(pid)
        return pid
    }
}

/**
 * Samples /proc/<pid>/{io,stat,status} and /proc/meminfo every 2 s while a llama-server child
 * runs, keyed by server port. The sampler ends itself when the pid disappears or is reused.
 */
object LlamaProcessTelemetry {
    private const val SAMPLE_MS = 2_000L
    private const val LOG_MS = 10_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashMap<Int, Job>()
    private val pids = java.util.concurrent.ConcurrentHashMap<Int, Int>()
    private val _latest = MutableStateFlow<Map<Int, LlamaProcTelemetry>>(emptyMap())
    val latest: StateFlow<Map<Int, LlamaProcTelemetry>> = _latest

    /**
     * UI-process sampler: cold flow keyed by [port]; finds the pid itself, samples every 2 s only
     * while collected, emits null when the server cannot be found.
     */
    fun observe(port: Int): Flow<LlamaProcTelemetry?> = flow {
        var prev: LlamaProcRaw? = null
        var prevPid = -1
        while (true) {
            val pid = LlamaPidLookup.pidFor(port)
            if (pid == null) {
                prev = null
                emit(null)
            } else {
                if (pid != prevPid) prev = null
                prevPid = pid
                val stat = readText("/proc/$pid/stat")
                if (stat == null) {
                    prev = null
                    emit(null)
                } else {
                    val (majflt, cpu) = LlamaProcParsers.parseStat(stat)
                    val status = readText("/proc/$pid/status")
                    val raw = LlamaProcRaw(
                        atMs = System.currentTimeMillis(),
                        readBytes = LlamaProcParsers.parseIoReadBytes(readText("/proc/$pid/io")),
                        majorFaults = majflt,
                        cpuTicks = cpu,
                        rssKb = LlamaProcParsers.parseVmRssKb(status),
                        swapKb = LlamaProcParsers.parseVmSwapKb(status),
                        memAvailableKb = LlamaProcParsers.parseMemAvailableKb(readText("/proc/meminfo"))
                    )
                    emit(LlamaProcParsers.derive(prev, raw))
                    prev = raw
                }
            }
            delay(SAMPLE_MS)
        }
    }.flowOn(Dispatchers.IO)

    @Synchronized
    fun start(port: Int, pid: Int, log: ((String) -> Unit)?) {
        jobs.remove(port)?.cancel()
        pids.remove(port)
        if (pid <= 0) return
        pids[port] = pid
        val startTicks = NativeProcessCleanup.processStartTimeTicks(pid)
        jobs[port] = scope.launch {
            var prev: LlamaProcRaw? = null
            var lastLog = System.currentTimeMillis()
            try {
                while (isActive) {
                    delay(SAMPLE_MS)
                    val stat = readText("/proc/$pid/stat") ?: break
                    if (startTicks != null && NativeProcessCleanup.processStartTimeTicks(pid) != startTicks) break
                    val (majflt, cpu) = LlamaProcParsers.parseStat(stat)
                    val status = readText("/proc/$pid/status")
                    val raw = LlamaProcRaw(
                        atMs = System.currentTimeMillis(),
                        readBytes = LlamaProcParsers.parseIoReadBytes(readText("/proc/$pid/io")),
                        majorFaults = majflt,
                        cpuTicks = cpu,
                        rssKb = LlamaProcParsers.parseVmRssKb(status),
                        swapKb = LlamaProcParsers.parseVmSwapKb(status),
                        memAvailableKb = LlamaProcParsers.parseMemAvailableKb(readText("/proc/meminfo"))
                    )
                    val t = LlamaProcParsers.derive(prev, raw)
                    prev = raw
                    _latest.value = _latest.value + (port to t)
                    if (raw.atMs - lastLog >= LOG_MS) {
                        lastLog = raw.atMs
                        if (!LlamaProcParsers.isIdle(t)) log?.invoke(LlamaProcParsers.logLine(t))
                    }
                }
            } finally {
                _latest.value = _latest.value - port
            }
        }
    }

    @Synchronized
    fun stop(port: Int) {
        jobs.remove(port)?.cancel()
        pids.remove(port)
        _latest.value = _latest.value - port
    }

    /** Fresh cumulative counters of the child on [port] (not the up-to-2 s old sample); null if unknown. */
    fun readCounters(port: Int): CumulativeCounters? {
        val pid = pids[port] ?: LlamaPidLookup.pidFor(port) ?: return null
        val stat = readText("/proc/$pid/stat") ?: return null
        return CumulativeCounters(
            readBytes = LlamaProcParsers.parseIoReadBytes(readText("/proc/$pid/io")),
            majorFaults = LlamaProcParsers.parseStat(stat).first
        )
    }

    private fun readText(path: String): String? = runCatching { File(path).readText() }.getOrNull()
}
