package com.example.llamadroid.tama.game

import com.example.llamadroid.util.AppForegroundState
import kotlinx.coroutines.flow.first

/**
 * Decides whether an engine's 5 s decay tick should run. Cached background processes that keep
 * ticking get killed for excessive CPU; decay catches up from timestamps on the next foreground tick.
 */
internal object TamaTickGate {
    fun shouldTick(appForeground: Boolean, tickInBackground: Boolean): Boolean =
        appForeground || tickInBackground

    suspend fun awaitTickAllowed(tickInBackground: Boolean) {
        if (tickInBackground) return
        AppForegroundState.isForeground.first { shouldTick(it, false) }
    }
}
