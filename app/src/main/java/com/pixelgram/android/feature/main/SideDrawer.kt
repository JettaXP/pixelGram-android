package com.pixelgram.android.feature.main

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.DrawerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.NavigationEventTransitionState
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import kotlinx.coroutines.launch

internal fun drawerReveal(width: Int, offset: Float, back: Float): Float {
    if (width <= 0 || !offset.isFinite()) return 0f
    val visible = (width + offset).coerceIn(0f, width.toFloat())
    return visible * (1f - 0.5f * back.coerceIn(0f, 1f))
}

@Composable
internal fun SideDrawer(
    drawerState: DrawerState,
    gesturesEnabled: Boolean,
    drawerContent: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    var width by remember { mutableIntStateOf(0) }
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val back = rememberNavigationEventState(NavigationEventInfo.None)
    val retreat = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(back) {
        snapshotFlow { back.transitionState }.collect { transition ->
            if (transition is NavigationEventTransitionState.InProgress) {
                retreat.snapTo(transition.latestEvent.progress)
            }
        }
    }

    // Material handles drag, fling and outside taps. The sheet and content share one moving edge.
    ModalNavigationDrawer(
        modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow),
        drawerState = drawerState,
        gesturesEnabled = gesturesEnabled && !drawerState.isAnimationRunning,
        scrimColor = Color.Transparent,
        drawerContent = {
            Box(Modifier.onSizeChanged { width = it.width }.graphicsLayer {
                // Material already translates the sheet by currentOffset.
                val offset = drawerState.currentOffset
                translationX = direction * (drawerReveal(width, offset, retreat.value) - drawerReveal(width, offset, 0f))
            }) { drawerContent() }
        },
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            translationX = direction * drawerReveal(width, drawerState.currentOffset, retreat.value)
        }.drawWithContent {
            drawContent()
            val reveal = drawerReveal(width, drawerState.currentOffset, retreat.value)
            if (reveal > 0f) drawRect(Color.Black, alpha = 0.4f * reveal / width)
        }) { content() }
    }

    NavigationBackHandler(
        state = back,
        isBackEnabled = drawerState.isOpen,
        onBackCancelled = { scope.launch { retreat.animateTo(0f, spring(dampingRatio = 1f)) } },
        onBackCompleted = {
            scope.launch {
                try {
                    drawerState.close()
                } finally {
                    retreat.snapTo(0f)
                }
            }
        },
    )
}
