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
    val seed = if (settings.wallpaperColors) settings.wallpaperSeed else settings.themeSeed
    val scheme = remember(dark, settings.dynamicColor, settings.monochrome, seed) {
        when {
            settings.monochrome -> if (dark) MonochromeDarkScheme else MonochromeLightScheme
            settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            seed != 0 -> com.pixelgram.android.feature.player.schemeFromSeed(seed, dark)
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
internal fun animatedAvatarShape(shape: AvatarShape, corner: Int): androidx.compose.ui.graphics.Shape = rememberMorphingShape(shape, corner)
