package com.pixelgram.android.feature.settings

import android.app.Activity
import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.height
import androidx.compose.animation.animateContentSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.ui.components.Icon
import com.pixelgram.android.ui.components.PixelSwitch
import com.pixelgram.android.ui.components.SettingsGroup
import com.pixelgram.android.ui.components.SettingsItem
import com.pixelgram.android.ui.components.segmentPosition
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import java.util.Locale

object AppLanguage {
    private const val Prefs = "app_language"
    private const val Key = "tag"

    fun saved(context: Context): String = context.getSharedPreferences(Prefs, Context.MODE_PRIVATE).getString(Key, "").orEmpty()

    fun wrap(base: Context): Context {
        val tag = saved(base)
        if (tag.isEmpty() || Build.VERSION.SDK_INT >= 33) return base
        val config = android.content.res.Configuration(base.resources.configuration)
        config.setLocale(Locale.forLanguageTag(tag))
        return base.createConfigurationContext(config)
    }

    fun apply(context: Context, tag: String) {
        context.getSharedPreferences(Prefs, Context.MODE_PRIVATE).edit().putString(Key, tag).apply()
        if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(android.app.LocaleManager::class.java)?.applicationLocales =
                if (tag.isEmpty()) android.os.LocaleList.getEmptyLocaleList() else android.os.LocaleList.forLanguageTags(tag)
        } else {
            (context as? Activity)?.recreate()
        }
    }
}

private val PlannedLanguages = listOf(
    "be" to "Беларуская",
    "pl" to "Polski",
    "pt" to "Português",
    "de" to "Deutsch",
    "fr" to "Français",
    "es" to "Español",
    "it" to "Italiano",
)

@Composable
fun LanguageSection() {
    val context = LocalContext.current
    var current by remember { mutableStateOf(AppLanguage.saved(context)) }
    val options = listOf("" to stringResource(R.string.language_system), "en" to "English", "ru" to "Русский", "uk" to "Українська")
    val pending = stringResource(R.string.language_unavailable)
    val soon = stringResource(R.string.language_soon)
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    fun select(tag: String) {
        current = tag
        AppLanguage.apply(context, tag)
    }
    SettingsGroup {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            options.forEach { (tag, _) ->
                LanguageDot(selected = current == tag) { select(tag) }
            }
        }
        androidx.compose.foundation.layout.Spacer(Modifier.height(4.dp))
        Column(
            Modifier.animateContentSize(
                androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 380f),
            ),
        ) {
                options.forEachIndexed { index, (tag, label) ->
                    SettingsItem(
                        title = label,
                        position = segmentPosition(index, options.size + PlannedLanguages.size),
                        icon = Icons.Rounded.Language,
                        iconTint = if (current == tag) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                        iconBackground = if (current == tag) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                        onClick = {
                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                            select(tag)
                        },
                    ) {
                        RadioButton(selected = current == tag, onClick = null)
                    }
                }
                PlannedLanguages.forEachIndexed { index, entry ->
                    val label = entry.second
                    SettingsItem(
                        title = label,
                        position = segmentPosition(options.size + index, options.size + PlannedLanguages.size),
                        subtitle = soon,
                        pill = true,
                        icon = Icons.Rounded.Language,
                        iconTint = MaterialTheme.colorScheme.outline,
                        iconBackground = MaterialTheme.colorScheme.surfaceContainerHighest,
                        headlineContent = { androidx.compose.material3.Text(label, color = MaterialTheme.colorScheme.outline) },
                        onClick = {
                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                            com.pixelgram.android.ui.components.Notice.show(pending)
                        },
                    )
                }
        }
    }
}

@Composable
private fun LanguageDot(selected: Boolean, onClick: () -> Unit) {
    val width by androidx.compose.animation.core.animateDpAsState(
        if (selected) 26.dp else 8.dp,
        androidx.compose.animation.core.spring(dampingRatio = 0.65f, stiffness = 900f),
        label = "language-dot-width",
    )
    val color by androidx.compose.animation.animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        androidx.compose.animation.core.spring(stiffness = 900f),
        label = "language-dot-color",
    )
    Box(
        Modifier
            .size(width = width, height = 8.dp)
            .clip(CircleShape)
            .background(color)
            .clickable(onClick = onClick),
    )
}
