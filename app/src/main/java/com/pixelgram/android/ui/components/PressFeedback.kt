package com.pixelgram.android.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput

internal suspend fun AwaitPointerEventScope.trackPress(
    down: PointerInputChange,
    source: MutableInteractionSource,
    local: (Offset) -> Offset? = { it },
): PointerInputChange? {
    var press: PressInteraction.Press? = null
    fun update(position: Offset?) {
        if (position == null) {
            press?.let { source.tryEmit(PressInteraction.Cancel(it)) }
            press = null
        } else if (press == null) {
            press = PressInteraction.Press(position).also { source.tryEmit(it) }
        }
    }
    try {
        update(local(down.position))
        while (true) {
            val change = awaitPointerEvent().changes.singleOrNull() ?: return null
            if (change.id != down.id || change.isConsumed) return null
            val point = change.position
            val inside = point.x >= 0 && point.y >= 0 && point.x < size.width && point.y < size.height
            update(if (inside) local(point) else null)
            if (!change.pressed) {
                if (!inside) return null
                press?.let { source.tryEmit(PressInteraction.Release(it)) }
                press = null
                return change
            }
            awaitPointerEvent(PointerEventPass.Final)
            if (change.isConsumed) return null
        }
    } finally {
        update(null)
    }
}

@Composable
internal fun Modifier.pressClickable(
    source: MutableInteractionSource = remember { MutableInteractionSource() },
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier {
    val action by rememberUpdatedState(onClick)
    return clickable(interactionSource = null, indication = null, enabled = enabled, onClick = onClick)
        .indication(source, ripple())
        .pointerInput(source, enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val up = trackPress(down, source) ?: return@awaitEachGesture
                up.consume()
                action()
            }
        }
}

@Composable
internal fun PressIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: androidx.compose.ui.graphics.Shape = androidx.compose.material3.IconButtonDefaults.standardShape,
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val action by rememberUpdatedState(onClick)
    androidx.compose.material3.IconButton(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        interactionSource = source,
        modifier = modifier.pointerInput(source, enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(pass = PointerEventPass.Initial)
                down.consume()
                awaitPointerEvent(PointerEventPass.Final)
                val up = trackPress(down, source) ?: return@awaitEachGesture
                up.consume()
                action()
            }
        },
        content = content,
    )
}
