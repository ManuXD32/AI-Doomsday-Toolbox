package com.example.llamadroid.ui.ai

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Looper
import android.view.WindowManager
import java.lang.ref.WeakReference

/**
 * Reference-counted owner of FLAG_KEEP_SCREEN_ON. The flag is set while at least one token is
 * held and cleared only when the last token is released, so overlapping owners (startup guard,
 * per-screen effects, the central job observer, worker monitor) can never clear each other.
 */
class ScreenAwakeCounter(
    private val onStateChanged: (held: Boolean, reasons: List<String>) -> Unit
) {
    private val lock = Any()
    private val tokens = LinkedHashMap<Long, String>()
    private var nextId = 1L

    fun acquire(reason: String): ScreenAwakeToken {
        var transition: List<String>? = null
        val token: ScreenAwakeToken
        synchronized(lock) {
            val id = nextId++
            token = ScreenAwakeToken(id, reason)
            tokens[id] = reason
            if (tokens.size == 1) transition = tokens.values.toList()
        }
        transition?.let { onStateChanged(true, it) }
        return token
    }

    /** Returns false (and does nothing) for a token that was already released. */
    fun release(token: ScreenAwakeToken): Boolean {
        var released = false
        var last = false
        var reason = ""
        synchronized(lock) {
            val removed = tokens.remove(token.id)
            if (removed != null) {
                released = true
                reason = removed
                last = tokens.isEmpty()
            }
        }
        if (last) onStateChanged(false, listOf(reason))
        return released
    }

    val count: Int get() = synchronized(lock) { tokens.size }
    val isHeld: Boolean get() = count > 0
}

class ScreenAwakeToken internal constructor(internal val id: Long, val reason: String)

object ScreenAwakeHolder {
    private var activityRef: WeakReference<Activity>? = null
    private val counter = ScreenAwakeCounter { held, reasons ->
        activityRef?.get()?.let { applyFlag(it, held) }
        recordTransition(held, reasons)
    }

    /** Binds the (possibly recreated) activity and re-applies the current state to its window. */
    @Synchronized
    fun attach(activity: Activity) {
        activityRef = WeakReference(activity)
        applyFlag(activity, counter.isHeld)
    }

    @Synchronized
    fun detach(activity: Activity) {
        if (activityRef?.get() === activity) activityRef = null
    }

    fun acquire(activity: Activity, reason: String): ScreenAwakeToken {
        attach(activity)
        return counter.acquire(reason)
    }

    fun release(token: ScreenAwakeToken): Boolean = counter.release(token)

    private fun applyFlag(activity: Activity, held: Boolean) {
        val action = Runnable {
            if (held) {
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) action.run() else activity.runOnUiThread(action)
    }

    private fun recordTransition(held: Boolean, reasons: List<String>) {
        val context = activityRef?.get()?.applicationContext ?: return
        runCatching {
            AiJobStartupDiagnostics.record(
                context,
                "screen_awake_holder",
                if (held) "keep_screen_on_acquired" else "keep_screen_on_released",
                "reason=${reasons.joinToString(",")}"
            )
        }
    }
}

internal tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}
