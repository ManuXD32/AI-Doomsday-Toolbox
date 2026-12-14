package com.example.llamadroid.service

import android.content.Context
import com.example.llamadroid.data.SettingsRepository
import com.example.llamadroid.util.DebugLog
import com.example.llamadroid.util.SystemMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Observable thermal-guard state for the progress/options UI. */
data class ThermalGuardState(val paused: Boolean = false, val temperatureC: Float? = null)

/** Pure hysteresis decision. */
enum class ThermalAction { NONE, PAUSE, RESUME }

object ThermalGuardPolicy {
    const val PAUSE_AT_C = 85f
    const val RESUME_AT_C = 70f

    /** Returns the action to take given the current pause state, the temperature and the toggle. */
    fun next(paused: Boolean, tempC: Float?, enabled: Boolean): ThermalAction = when {
        !enabled -> if (paused) ThermalAction.RESUME else ThermalAction.NONE
        tempC == null -> ThermalAction.NONE
        !paused && tempC >= PAUSE_AT_C -> ThermalAction.PAUSE
        paused && tempC <= RESUME_AT_C -> ThermalAction.RESUME
        else -> ThermalAction.NONE
    }

    /** Highest plausible CPU temperature; falls back to every non-battery/skin zone when no CPU-named zone exists. */
    fun maxCpuTemperature(zones: List<Pair<String, Float?>>): Float? {
        val valid = zones.filter { (_, c) -> c != null && c in 1f..150f }
        val cpu = valid.filter { (n, _) ->
            val l = n.lowercase()
            l.contains("cpu") || l.contains("cluster") || l.contains("soc") || l.contains("tsens") || l.contains("big") || l.contains("little")
        }
        val pool = cpu.ifEmpty {
            valid.filterNot { (n, _) ->
                val l = n.lowercase()
                l.contains("batt") || l.contains("skin") || l.contains("usb") || l.contains("charg") || l.contains("gpu")
            }
        }
        return pool.maxOfOrNull { it.second!! }
    }
}

/**
 * Per-run thermal guard. A native job process is registered with [watch]; while the
 * "thermal_guard_enabled" setting was ON at registration, the CPU temperature is polled every 5 s
 * and the process is SIGSTOPped at >= 85 C and SIGCONTed at <= 70 C. It is always resumed when
 * it finishes or the guard stops.
 */
object ThermalGuard {
    private const val POLL_MS = 5_000L
    private const val SIGCONT = 18
    private const val SIGSTOP = 19

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(ThermalGuardState())
    val state: StateFlow<ThermalGuardState> = _state.asStateFlow()

    fun watch(context: Context, process: Process) {
        val app = context.applicationContext
        if (!SettingsRepository(app).thermalGuardEnabled.value) return
        val pid = pidOf(process) ?: return
        val settings = SettingsRepository(app)
        scope.launch {
            val monitor = SystemMonitor(app)
            var paused = false
            try {
                while (process.isAlive) {
                    val enabled = settings.thermalGuardEnabled.value
                    val temp = ThermalGuardPolicy.maxCpuTemperature(
                        monitor.sample().temperatures.map { it.name to it.celsius }
                    )
                    when (ThermalGuardPolicy.next(paused, temp, enabled)) {
                        ThermalAction.PAUSE -> { signal(pid, SIGSTOP); paused = true }
                        ThermalAction.RESUME -> { signal(pid, SIGCONT); paused = false }
                        ThermalAction.NONE -> Unit
                    }
                    _state.value = ThermalGuardState(paused, temp)
                    delay(POLL_MS)
                }
            } finally {
                // A stopped process cannot handle SIGTERM; always resume before it is reaped.
                if (paused) signal(pid, SIGCONT)
                _state.value = ThermalGuardState()
            }
        }
    }

    /** Resume a possibly paused job before a plain destroy(): a stopped process keeps SIGTERM pending. */
    fun resume(process: Process) {
        pidOf(process)?.let { signal(it, SIGCONT) }
    }

    private fun signal(pid: Int, sig: Int) {
        runCatching { android.os.Process.sendSignal(pid, sig) }
            .onFailure { DebugLog.log("[ThermalGuard] signal $sig failed: ${it.message}") }
    }

    private fun pidOf(process: Process): Int? = runCatching {
        val field = process.javaClass.getDeclaredField("pid").apply { isAccessible = true }
        field.getInt(process)
    }.getOrNull()?.takeIf { it > 1 }
}
