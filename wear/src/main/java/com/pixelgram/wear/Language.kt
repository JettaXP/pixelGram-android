package com.pixelgram.wear

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.LocaleList
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.wear.compose.material3.Text
import java.util.Locale

private val LocalLanguage = staticCompositionLocalOf { "system" }
private val LocalSetLanguage = staticCompositionLocalOf<(String) -> Unit> { {} }

@Composable
internal fun WearLanguage(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val preferences = remember(context) { context.getSharedPreferences("wear_language", Context.MODE_PRIVATE) }
    var language by remember(preferences) { mutableStateOf(preferences.getString("language", "system") ?: "system") }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (key == "language") language = prefs.getString(key, "system") ?: "system"
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val localizedConfiguration = remember(configuration, language) {
        Configuration(configuration).apply {
            if (language == "en" || language == "ru") setLocales(LocaleList(Locale.forLanguageTag(language)))
        }
    }
    val localizedContext = remember(context, localizedConfiguration) { context.createConfigurationContext(localizedConfiguration) }
    CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalConfiguration provides localizedConfiguration,
        LocalLanguage provides language,
        LocalSetLanguage provides { value ->
            language = value
            preferences.edit().putString("language", value).apply()
        },
        content = content,
    )
}

@Composable
internal fun tr(en: String, ru: String): String =
    if (LocalConfiguration.current.locales[0].language == "ru") ru else en

@Composable
internal fun LanguagePage() {
    val language = LocalLanguage.current
    val setLanguage = LocalSetLanguage.current
    val system = stringResource(R.string.language_system)
    val selected = stringResource(R.string.language_selected)
    Page {
        item { Text(stringResource(R.string.language_title)) }
        for ((value, label) in listOf("system" to system, "en" to "English", "ru" to "Русский")) {
            item {
                Action(if (language == value) "$label · $selected" else label) { setLanguage(value) }
            }
        }
    }
}

internal fun Context.watchRussian(): Boolean =
    when (getSharedPreferences("wear_language", Context.MODE_PRIVATE).getString("language", "system")) {
        "ru" -> true
        "en" -> false
        else -> resources.configuration.locales[0].language == "ru"
    }
