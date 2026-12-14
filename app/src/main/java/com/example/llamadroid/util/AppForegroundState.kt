package com.example.llamadroid.util

import android.app.Activity
import android.app.Application
import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-wide "is any activity started" signal, driven by [Application.ActivityLifecycleCallbacks].
 * Used to stop periodic work (such as the Tama decay tick) while the app is only cached in the
 * background; androidx lifecycle-process is intentionally not a dependency.
 */
object AppForegroundState {
    private val counter = StartedActivityCounter()
    private val _isForeground = MutableStateFlow(false)
    val isForeground: StateFlow<Boolean> = _isForeground.asStateFlow()

    fun register(application: Application) {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                _isForeground.value = counter.started()
            }

            override fun onActivityStopped(activity: Activity) {
                _isForeground.value = counter.stopped()
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}

/** Pure started-activity count; each call returns whether any activity is now started. */
class StartedActivityCounter {
    private var count = 0

    @Synchronized
    fun started(): Boolean {
        count++
        return true
    }

    @Synchronized
    fun stopped(): Boolean {
        if (count > 0) count--
        return count > 0
    }
}
