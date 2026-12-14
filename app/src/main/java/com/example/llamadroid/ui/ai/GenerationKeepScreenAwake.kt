package com.example.llamadroid.ui.ai

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext

/**
 * Per-screen keep-awake. Goes through [ScreenAwakeHolder] so it cannot clear the flag while
 * another owner (startup guard, central job observer) still needs it.
 */
@Composable
fun GenerationKeepScreenAwakeEffect(enabled: Boolean, reason: String = "screen_generation") {
    val context = LocalContext.current

    DisposableEffect(context, enabled) {
        val activity = context.findHostActivity()
        val token = if (enabled && activity != null) ScreenAwakeHolder.acquire(activity, reason) else null
        onDispose { token?.let { ScreenAwakeHolder.release(it) } }
    }
}
