package com.pixelgram.android.feature.settings

import android.app.Activity
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.animation.core.spring
import androidx.compose.animation.animateContentSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import com.pixelgram.android.ui.components.PressIconButton as IconButton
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
import org.drinkless.tdlib.TdApi
import java.util.Locale

object AppLanguage {
    private const val Prefs = "app_language"
    private const val Key = "tag"

    fun saved(context: Context): String = context.getSharedPreferences(Prefs, Context.MODE_PRIVATE).getString(Key, "").orEmpty()

    fun wrap(base: Context): Context {
        TelegramLanguages.wrap(base)?.let { return it }
        val tag = saved(base)
        if (tag.isEmpty() || Build.VERSION.SDK_INT >= 33) return base
        val config = android.content.res.Configuration(base.resources.configuration)
        config.setLocale(Locale.forLanguageTag(tag))
        return base.createConfigurationContext(config)
    }

    fun apply(context: Context, tag: String) {
        val wasCustom = TelegramLanguages.active(context) != null
        TelegramLanguages.select(context, null)
        context.getSharedPreferences(Prefs, Context.MODE_PRIVATE).edit().putString(Key, tag).apply()
        if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(android.app.LocaleManager::class.java)?.applicationLocales =
                if (tag.isEmpty()) android.os.LocaleList.getEmptyLocaleList() else android.os.LocaleList.forLanguageTags(tag)
        }
        if (wasCustom || Build.VERSION.SDK_INT < 33) {
            (context as? Activity)?.recreate()
        }
    }
}

private val PlannedLanguages = listOf(
    "pl" to "Polski",
    "pt" to "Português",
    "de" to "Deutsch",
    "fr" to "Français",
    "es" to "Español",
    "it" to "Italiano",
    "tr" to "Türkçe",
    "kk" to "Қазақша",
    "uz" to "Oʻzbekcha",
    "ky" to "Кыргызча",
    "az" to "Azərbaycanca",
    "ar" to "العربية",
    "fa" to "فارسی",
    "hi" to "हिन्दी",
    "bn" to "বাংলা",
    "id" to "Bahasa Indonesia",
    "nl" to "Nederlands",
    "sv" to "Svenska",
    "cs" to "Čeština",
    "ja" to "日本語",
    "ko" to "한국어",
    "vi" to "Tiếng Việt",
)

@Composable
fun LanguageSection() {
    val context = LocalContext.current
    val graph = com.pixelgram.android.LocalGraph.current
    val active = TelegramLanguages.active(context)
    var packs by remember { mutableStateOf(TelegramLanguages.installed(context)) }
    var removing by remember { mutableStateOf<TelegramLanguage?>(null) }
    var current by remember { mutableStateOf(if (active == null) AppLanguage.saved(context) else null) }
    val options = listOf("" to stringResource(R.string.language_system), "en" to "English", "ru" to "Русский", "uk" to "Українська", "be" to "Беларуская", "zh-CN" to "简体中文", "zh-TW" to "繁體中文")
    val pending = stringResource(R.string.language_unavailable)
    val soon = stringResource(R.string.language_soon)
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    fun select(tag: String) {
        if (current == tag) return
        current = tag
        if (active != null) graph.td.fire(TdApi.SetOption("language_pack_id", TdApi.OptionValueEmpty()))
        AppLanguage.apply(context, tag)
    }
    if (packs.isNotEmpty()) {
        SettingsGroup(stringResource(R.string.lang_pack_installed)) {
            packs.forEachIndexed { index, pack ->
                SettingsItem(
                    title = pack.name,
                    subtitle = if (pack.id.startsWith("file-")) stringResource(R.string.lang_file_label) else pack.id,
                    position = segmentPosition(index, packs.size),
                    icon = Icons.Rounded.Language,
                    iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                    iconBackground = MaterialTheme.colorScheme.primaryContainer,
                    onClick = {
                        if (active != pack.id) TelegramLanguages.activate(context, graph, pack.id)
                    },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { removing = pack }) {
                            Icon(Icons.Rounded.Delete, stringResource(R.string.lang_pack_remove, pack.name), tint = MaterialTheme.colorScheme.error)
                        }
                        RadioButton(selected = active == pack.id, onClick = null)
                    }
                }
            }
        }
    }
    removing?.let { pack ->
        AlertDialog(
            onDismissRequest = { removing = null },
            icon = { Icon(Icons.Rounded.Delete, null) },
            title = { Text(stringResource(R.string.lang_pack_remove, pack.name)) },
            text = { Text(stringResource(if (active == pack.id) R.string.lang_pack_restore else R.string.lang_pack_remove_note)) },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.action_cancel)) } },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    if (active == pack.id) select(AppLanguage.saved(context))
                    TelegramLanguages.remove(context, pack.id)
                    packs = packs.filterNot { it.id == pack.id }
                    graph.td.fire(TdApi.DeleteLanguagePack(pack.id))
                }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
            },
        )
    }
    SettingsGroup {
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
