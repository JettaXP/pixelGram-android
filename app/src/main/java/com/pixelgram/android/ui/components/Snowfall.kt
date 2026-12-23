package com.pixelgram.android.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.sin
import kotlin.random.Random

private class SnowFlake(private val random: Random) {
    var x = 0f
    var y = 0f
    var alive = false
    val radius = 1.4f + random.nextFloat() * 2.6f
    val speed = 0.06f + random.nextFloat() * 0.13f
    val sway = 0.006f + random.nextFloat() * 0.012f
    val swayPhase = random.nextFloat() * 100f
    val swaySpeed = 0.4f + random.nextFloat() * 1.1f
    val alpha = 0.35f + random.nextFloat() * 0.55f

    fun spawn(spread: Float) {
        alive = true
        x = random.nextFloat()
        y = -0.04f - random.nextFloat() * spread
    }
}

@Composable
fun Snowfall(enabled: Boolean, modifier: Modifier = Modifier, background: Boolean = false) {
    val tint = if (background) androidx.compose.material3.MaterialTheme.colorScheme.onSurface else Color.White
    var snowing by remember { mutableStateOf(enabled) }
    val random = remember { Random(System.nanoTime()) }
    val flakes = remember { List(140) { SnowFlake(Random(System.nanoTime())) } }
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(enabled) {
        if (enabled) {
            snowing = true
            flakes.forEach {
                if (!it.alive) {
                    it.spawn(1.1f)
                    if (background) it.y = random.nextFloat()
                }
            }
        } else {
            snowing = false
        }
    }
    LaunchedEffect(snowing) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0f else (now - last) / 1_000_000_000f
                last = now
                flakes.forEach { flake ->
                    if (flake.alive) {
                        flake.y += flake.speed * dt
                        if (flake.y > 1.04f) {
                            if (snowing) {
                                flake.x = random.nextFloat()
                                flake.y = -0.04f
                            } else {
                                flake.alive = false
                            }
                        }
                    }
                }
            }
            frame++
            if (!snowing && flakes.none { it.alive }) break
        }
    }
    if (!snowing && flakes.none { it.alive }) return
    Canvas(modifier.fillMaxSize()) {
        drawSnow(flakes, frame / 60f, tint)
    }
}

private fun DrawScope.drawSnow(flakes: List<SnowFlake>, time: Float, tint: Color) {
    val w = size.width
    val h = size.height
    flakes.forEach { flake ->
        if (!flake.alive) return@forEach
        val sway = sin(time * flake.swaySpeed + flake.swayPhase) * flake.sway
        drawCircle(
            tint.copy(alpha = flake.alpha),
            radius = flake.radius,
            center = Offset((flake.x + sway) * w, flake.y * h),
        )
    }
}
