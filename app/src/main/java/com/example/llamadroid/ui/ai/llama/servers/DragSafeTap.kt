package com.example.llamadroid.ui.ai.llama.servers

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange

/** True when a pointer travelled farther than [slop] from its down position, so it is a drag and not a tap. */
internal fun isDragBeyondSlop(dx: Float, dy: Float, slop: Float): Boolean =
    dx * dx + dy * dy > slop * slop

/**
 * Compose clickables only check that the pointer lifts inside the bounds, so a horizontal swipe that starts and ends
 * on a full-width button still counts as a click (adb swipes opened "Delete this server?"). This modifier consumes
 * a mostly-horizontal gesture in the initial pass once it moves beyond touch slop, which makes the child click cancel.
 */
internal fun Modifier.cancelClickOnDrag(): Modifier = pointerInput(Unit) {
    val slop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var dx = 0f
        var dy = 0f
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            val delta = change.positionChange()
            dx += delta.x
            dy += delta.y
            // Only mostly-horizontal drags: vertical drags must still reach the sheet's scroll (which cancels the click).
            if (isDragBeyondSlop(dx, dy, slop) && kotlin.math.abs(dx) > kotlin.math.abs(dy)) event.changes.forEach { it.consume() }
        }
    }
}
