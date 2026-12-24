package com.pixelgram.android.feature.chat

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.VerticalDragHandle
import androidx.compose.material3.carousel.CarouselDefaults
import androidx.compose.material3.carousel.HorizontalUncontainedCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.pixelgram.android.R
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AlbumCarousel(count: Int, modifier: Modifier, content: @Composable (Int) -> Unit) {
    val state = rememberCarouselState { (count - 1).coerceAtLeast(1) }
    BoxWithConstraints(modifier.fillMaxWidth().height(205.dp)) {
        val width = maxWidth
        HorizontalUncontainedCarousel(
            state = state,
            itemWidth = width,
            modifier = Modifier.fillMaxSize(),
            itemSpacing = 4.dp,
            flingBehavior = CarouselDefaults.singleAdvanceFlingBehavior(state),
        ) { index ->
            if (index + 1 >= count) return@HorizontalUncontainedCarousel
            AlbumPair(index, content)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AlbumPair(index: Int, content: @Composable (Int) -> Unit) {
    var fraction by rememberSaveable(index) { mutableFloatStateOf(0.64f) }
    val interaction = remember { MutableInteractionSource() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val label = stringResource(R.string.album_resize)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val gap = 8.dp
        val density = LocalDensity.current
        val available = (constraints.maxWidth - with(density) { gap.roundToPx() }).coerceAtLeast(1)
        val minimum = (with(density) { 64.dp.toPx() } / available).coerceAtMost(0.5f)
        val range = minimum..(1f - minimum)
        val share = fraction.coerceIn(range)
        val drag = rememberDraggableState { delta ->
            fraction = (fraction.coerceIn(range) + delta / available).coerceIn(range)
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            Box(Modifier.weight(share)) { content(index) }
            Box(Modifier.weight(1f - share)) { content(index + 1) }
        }
        Box(
            Modifier.offset { IntOffset((available * share).roundToInt() - 20.dp.roundToPx(), 0) }
                .width(48.dp).fillMaxHeight()
                .draggable(drag, Orientation.Horizontal, interactionSource = interaction, reverseDirection = rtl)
                .semantics {
                    contentDescription = label
                    progressBarRangeInfo = ProgressBarRangeInfo(share, range)
                    setProgress { value ->
                        fraction = value.coerceIn(range)
                        true
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            VerticalDragHandle(interactionSource = interaction)
        }
    }
}
