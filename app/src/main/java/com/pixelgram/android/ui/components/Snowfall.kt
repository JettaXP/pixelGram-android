package com.pixelgram.android.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.sin
import kotlin.random.Random

private class SnowFlake(random: Random) {
    var x = random.nextFloat()
    var y = random.nextFloat()
    val radius = 1.4f + random.nextFloat() * 2.6f
    val speed = 0.025f + random.nextFloat() * 0.07f
    val sway = 0.006f + random.nextFloat() * 0.012f
    val swayPhase = random.nextFloat() * 100f
    val swaySpeed = 0.4f + random.nextFloat() * 1.1f
    val alpha = 0.35f + random.nextFloat() * 0.55f
}

@Composable
fun Snowfall(enabled: Boolean, modifier: Modifier = Modifier) {
    if (!enabled) return
    var tick by remember { mutableFloatStateOf(0f) }
    val flakes = remember { List(140) { SnowFlake(Random(System.nanoTime() + it)) } }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) tick += (now - last) / 1_000_000_000f
                last = now
            }
        }
    }
    Canvas(modifier.fillMaxSize()) {
        drawSnow(flakes, tick)
    }
}

private fun DrawScope.drawSnow(flakes: List<SnowFlake>, time: Float) {
    val w = size.width
    val h = size.height
    val density = h / 2400f
    flakes.forEach { flake ->
        val y = (flake.y + flake.speed * time) % 1.15f - 0.05f
        val sway = sin(time * flake.swaySpeed + flake.swayPhase) * flake.sway
        val x = flake.x + sway
        if (y in 0f..1f && x in -0.05f..1.05f) {
            drawCircle(
                Color.White.copy(alpha = flake.alpha * (0.7f + 0.3f * density.coerceIn(0.5f, 1f))),
                radius = flake.radius,
                center = Offset(x * w, y * h),
            )
        }
    }
}
