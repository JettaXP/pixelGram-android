package com.pixelgram.android.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

@Composable
internal fun MarqueeText(
    raw: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    fontWeight: androidx.compose.ui.text.font.FontWeight? = null,
    alignment: Alignment = Alignment.CenterStart,
    scroll: Boolean = true,
) {
    val line = remember(raw) { raw.replace('\n', ' ').replace('\r', ' ') }
    if (!scroll || !android.animation.ValueAnimator.areAnimatorsEnabled()) {
        Text(line, modifier, color = color, style = style, fontWeight = fontWeight, maxLines = 1,
            softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        return
    }
    var viewport by remember { mutableIntStateOf(0) }
    var content by remember { mutableIntStateOf(0) }
    val offset = remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val gapPx = with(density) { MarqueeGap.toPx() }
    val total = content + gapPx
    val overflow = content - viewport > OverflowSlack
    val animate = overflow
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1f else -1f
    LaunchedEffect(raw, animate, total, viewport) {
        offset.floatValue = 0f
        if (!animate) {
            return@LaunchedEffect
        }
        val fast = with(density) { MarqueeFast.toPx() }
        val slow = with(density) { MarqueeSlow.toPx() }
        val slowdown = with(density) { MarqueeSlowdown.toPx() }
        var delayLeft = MarqueeDelayMs * NanosPerMilli
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val delta = (now - last).coerceAtMost(FrameDeltaNanos)
            last = now
            if (delayLeft > 0) {
                delayLeft -= delta
                continue
            }
            val value = offset.floatValue
            val speed = when {
                value < slowdown -> slow + (fast - slow) * (value / slowdown)
                value >= total - slowdown -> fast - (fast - slow) * ((value - (total - slowdown)) / slowdown)
                else -> fast
            }
            var next = value + delta / NanosPerSecond * speed
            if (next >= total) {
                next = 0f
                delayLeft = MarqueeDelayMs * NanosPerMilli
            }
            offset.floatValue = next
        }
    }
    Box(
        modifier
            .onSizeChanged { viewport = it.width }
            .clipToBounds()
            .then(if (overflow) Modifier.marqueeFades(offset, total) else Modifier),
        contentAlignment = alignment,
    ) {
        Row(
            modifier = Modifier
                .graphicsLayer { translationX = direction * offset.floatValue }
                .wrapContentWidth(Alignment.Start, unbounded = true),
        ) {
            Text(
                line, softWrap = false, fontWeight = fontWeight,
                color = color,
                style = style,
                maxLines = 1,
                modifier = Modifier.onSizeChanged { content = it.width },
            )
            if (animate) {
                Spacer(Modifier.width(MarqueeGap))
                Text(
                    line, softWrap = false, fontWeight = fontWeight,
                    color = color,
                    style = style,
                    maxLines = 1,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
        }
    }
}

private fun Modifier.marqueeFades(offset: FloatState, total: Float): Modifier =
    graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
        drawContent()
        val fade = MarqueeFade.toPx()
        val ramp = MarqueeRamp.toPx()
        val value = offset.floatValue
        val leftOpacity = when {
            value < ramp -> value / ramp
            value > total - ramp -> 1f - (value - (total - ramp)) / ramp
            else -> 1f
        }
        if (leftOpacity > 0f) {
            drawRect(
                brush = Brush.horizontalGradient(listOf(Color.Black, Color.Transparent)),
                topLeft = Offset.Zero,
                size = Size(fade, size.height),
                alpha = leftOpacity.coerceIn(0f, 1f),
                blendMode = BlendMode.DstOut,
            )
        }
        drawRect(
            brush = Brush.horizontalGradient(listOf(Color.Transparent, Color.Black)),
            topLeft = Offset(size.width - fade, 0f),
            size = Size(fade, size.height),
            blendMode = BlendMode.DstOut,
        )
    }

private val MarqueeGap = 16.dp
private val MarqueeFade = 6.dp
private val MarqueeRamp = 10.dp
private val MarqueeSlowdown = 100.dp
private val MarqueeFast = 50.dp
private val MarqueeSlow = 30.dp
private const val MarqueeDelayMs = 500L
private const val OverflowSlack = 2
private const val NanosPerMilli = 1_000_000L
private const val FrameDeltaNanos = 16L * NanosPerMilli
private const val NanosPerSecond = 1_000_000_000f
