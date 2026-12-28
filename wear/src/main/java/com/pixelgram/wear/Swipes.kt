package com.pixelgram.wear

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs

// Claim only leftward swipes. SwipeDismissableNavHost owns the opposite direction.
internal fun Modifier.swipeLeft(enabled: Boolean = true, action: () -> Unit) = pointerInput(enabled, action) {
    if (!enabled) return@pointerInput
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var dragging = false
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (change.isConsumed || event.changes.size > 1) break
            val delta = change.position - down.position
            if (!dragging && delta.getDistance() > viewConfiguration.touchSlop) {
                if (delta.x >= 0 || abs(delta.y) > -delta.x) break
                dragging = true
            }
            if (dragging) change.consume()
            if (!change.pressed) {
                if (dragging && -delta.x > size.width * .18f) action()
                break
            }
        }
    }
}
