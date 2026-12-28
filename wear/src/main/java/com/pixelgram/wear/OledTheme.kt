package com.pixelgram.wear

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme

private val muted = Color(0xFFCCCCCC)
private val raised = Color(0xFF383838)
private val monochrome = ColorScheme(
    background = Color.Black, onBackground = Color.White,
    primary = Color.White, primaryDim = muted, onPrimary = Color.Black,
    primaryContainer = raised, onPrimaryContainer = Color.White,
    secondary = Color.White, secondaryDim = muted, onSecondary = Color.Black,
    secondaryContainer = raised, onSecondaryContainer = Color.White,
    tertiary = Color.White, tertiaryDim = muted, onTertiary = Color.Black,
    tertiaryContainer = raised, onTertiaryContainer = Color.White,
    surfaceContainerLow = Color(0xFF141414), surfaceContainer = Color(0xFF222222),
    surfaceContainerHigh = raised, onSurface = Color.White, onSurfaceVariant = muted,
    outline = Color(0xFF999999), outlineVariant = Color(0xFF666666),
    error = Color.White, errorDim = muted, onError = Color.Black,
    errorContainer = raised, onErrorContainer = Color.White,
)

@Composable
internal fun OledTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = monochrome, content = content)
}
