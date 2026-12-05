package com.pixelgram.android.ui.theme

import androidx.compose.ui.graphics.toArgb
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.pixelgram.android.settings.AppearanceSettings
import com.pixelgram.android.settings.ThemeMode

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PixelTheme(settings: AppearanceSettings, content: @Composable () -> Unit) {
    val dark = when (settings.themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val context = LocalContext.current
    val scheme = remember(dark, settings.dynamicColor, settings.monochrome) {
        when {
            settings.monochrome -> if (dark) MonochromeDarkScheme else MonochromeLightScheme
            settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            dark -> PixelDarkScheme
            else -> PixelLightScheme
        }
    }
    androidx.compose.runtime.SideEffect { com.pixelgram.android.notify.NotificationAccent.save(context, scheme.primary.toArgb(), scheme.onPrimary.toArgb()) }
    val typography = remember(settings.appFont, settings.emojiStyle, settings.fontStamp) { pixelTypography(AppFonts.family(context, settings.appFont, settings.emojiStyle)) }
    MaterialExpressiveTheme(
        colorScheme = scheme,
        typography = typography,
        motionScheme = MotionScheme.expressive(),
    ) {
        CompositionLocalProvider(
            LocalAvatarShape provides animatedAvatarShape(settings.avatarShape, settings.avatarCorner),
            LocalAvatarKindShapes provides AvatarKinds.associateWith { kind ->
                androidx.compose.runtime.key(kind) { animatedAvatarShape(settings.kindShapes[kind.name] ?: settings.avatarShape, settings.avatarCorner) }
            },
            LocalDarkTheme provides dark,
            LocalAppearance provides settings,
            content = content,
        )
    }
}

val AvatarKinds = listOf(com.pixelgram.android.td.ChatKind.Private, com.pixelgram.android.td.ChatKind.Bot, com.pixelgram.android.td.ChatKind.Group, com.pixelgram.android.td.ChatKind.Forum, com.pixelgram.android.td.ChatKind.Channel)

@Composable
internal fun animatedAvatarShape(shape: AvatarShape, corner: Int): androidx.compose.ui.graphics.Shape {
    val target = shape.shape(corner)
    val key = shape to corner
    var from by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(key) }
    val progress = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(1f) }
    val fromShape = from.first.shape(from.second)
    val radii = androidx.compose.runtime.remember(from, key) {
        if (from == key) null else sampleRadii(fromShape) to sampleRadii(target)
    }
    androidx.compose.runtime.LaunchedEffect(key) {
        if (from != key) {
            progress.snapTo(0f)
            progress.animateTo(1f, androidx.compose.animation.core.tween(280, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            from = key
        }
    }
    return if (radii != null && progress.value < 1f) RadialMorphShape(radii.first, radii.second, progress.value) else target
}

private const val MorphRays = 96

private fun sampleRadii(shape: androidx.compose.ui.graphics.Shape): FloatArray {
    val outline = shape.createOutline(
        androidx.compose.ui.geometry.Size(100f, 100f),
        androidx.compose.ui.unit.LayoutDirection.Ltr,
        androidx.compose.ui.unit.Density(1f),
    )
    val path = when (outline) {
        is androidx.compose.ui.graphics.Outline.Generic -> outline.path
        is androidx.compose.ui.graphics.Outline.Rounded -> androidx.compose.ui.graphics.Path().apply { addRoundRect(outline.roundRect) }
        is androidx.compose.ui.graphics.Outline.Rectangle -> androidx.compose.ui.graphics.Path().apply { addRect(outline.rect) }
        else -> androidx.compose.ui.graphics.Path().apply { addOval(androidx.compose.ui.geometry.Rect(0f, 0f, 100f, 100f)) }
    }
    val measure = androidx.compose.ui.graphics.PathMeasure()
    measure.setPath(path, true)
    val length = measure.length
    if (length <= 0f) return FloatArray(MorphRays) { 50f }
    val steps = 400
    val pts = ArrayList<androidx.compose.ui.geometry.Offset>(steps)
    for (i in 0 until steps) {
        val pos = measure.getPosition(length * i / steps) ?: continue
        if (pts.isEmpty() || (pos - pts.last()).getDistance() > 0.01f) pts.add(pos)
    }
    val out = FloatArray(MorphRays) { 50f }
    for (r in 0 until MorphRays) {
        val ang = (2.0 * Math.PI * r / MorphRays).toFloat()
        val dx = kotlin.math.cos(ang).toFloat()
        val dy = kotlin.math.sin(ang).toFloat()
        var best = 0f
        for (i in pts.indices) {
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            val ex = b.x - a.x
            val ey = b.y - a.y
            val denom = dx * ey - dy * ex
            if (kotlin.math.abs(denom) < 1e-6f) continue
            val wx = a.x - 50f
            val wy = a.y - 50f
            val t = (wx * ey - wy * ex) / denom
            val s = (wx * dy - wy * dx) / denom
            if (t > 0f && s >= 0f && s <= 1f && t > best) best = t
        }
        out[r] = if (best > 0f) best else 50f
    }
    return out
}

private class RadialMorphShape(private val from: FloatArray, private val to: FloatArray, private val t: Float) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density): androidx.compose.ui.graphics.Outline {
        val path = androidx.compose.ui.graphics.Path()
        for (i in from.indices) {
            val radius = androidx.compose.ui.util.lerp(from[i], to[i], t)
            val ang = (2.0 * Math.PI * i / from.size).toFloat()
            val x = (50f + radius * kotlin.math.cos(ang)) / 100f * size.width
            val y = (50f + radius * kotlin.math.sin(ang)) / 100f * size.height
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return androidx.compose.ui.graphics.Outline.Generic(path)
    }
}
