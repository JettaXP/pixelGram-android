package com.pixelgram.wear

import androidx.compose.runtime.*
import androidx.wear.compose.material3.dynamicColorScheme
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme

private val muted = Color(0xFFCCCCCC)
private val raised = Color(0xFF383838)
private val telegramColors = ColorScheme(
    background = Color.Black, onBackground = Color.White,
    primary = Color(0xFF66BCFF), primaryDim = Color(0xFF439BEE), onPrimary = Color.Black,
    primaryContainer = Color(0xFF194C78), onPrimaryContainer = Color.White,
    secondary = Color.White, secondaryDim = muted, onSecondary = Color.Black,
    secondaryContainer = Color(0xFF2589DD), onSecondaryContainer = Color.White,
    tertiary = Color.White, tertiaryDim = muted, onTertiary = Color.Black,
    tertiaryContainer = Color(0xFF6D56B8), onTertiaryContainer = Color.White,
    surfaceContainerLow = Color(0xFF141414), surfaceContainer = Color(0xFF222222),
    surfaceContainerHigh = raised, onSurface = Color.White, onSurfaceVariant = muted,
    outline = Color(0xFF999999), outlineVariant = Color(0xFF666666),
    error = Color(0xFFFFB4AB), errorDim = muted, onError = Color.Black,
    errorContainer = raised, onErrorContainer = Color.White,
)

@Composable
internal fun OledTheme(content: @Composable () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("watch", 0) }
    var useSystem by remember { mutableStateOf(prefs.getBoolean("dynamic", true)) }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { settings, key ->
            if (key == "dynamic") useSystem = settings.getBoolean(key, true)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val colors = remember(useSystem, context, configuration) {
        if (useSystem) dynamicColorScheme(context) ?: telegramColors else telegramColors
    }
    MaterialTheme(colorScheme = colors.copy(background = Color.Black), content = content)
}
