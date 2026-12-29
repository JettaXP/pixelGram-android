package com.pixelgram.android.feature.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.ui.components.Icon
import kotlinx.coroutines.*
import org.drinkless.tdlib.TdApi
import org.json.JSONObject
import java.util.Locale
import kotlin.math.ceil

internal data class TelegramLanguage(val id: String, val name: String, val base: String, val rtl: Boolean)

internal fun languageLink(url: String): String? {
    val uri = Uri.parse(url)
    val host = uri.host?.lowercase()?.removePrefix("www.")
    val parts = uri.pathSegments
    val code = when {
        uri.scheme.equals("tg", true) && host == "setlanguage" -> uri.getQueryParameter("lang")
        uri.scheme in listOf("https", "http") && host in listOf("t.me", "telegram.me", "telegram.dog") &&
            parts.size == 2 && parts.first().equals("setlanguage", true) -> parts.last()
        else -> null
    }
    return code?.lowercase(Locale.ROOT)?.takeIf { it.matches(Regex("[a-z0-9][a-z0-9-]{1,63}")) }
}

internal fun TdApi.LanguagePackInfo.completion(): Int =
    if (totalStringCount <= 0) 0 else ceil(100.0 * translatedStringCount / totalStringCount).toInt().coerceIn(0, 100)

internal object TelegramLanguages {
    private const val Active = "active"
    private const val Prefix = "pack:"
    private fun prefs(context: Context) = context.getSharedPreferences("telegram_languages", Context.MODE_PRIVATE)
    var request by mutableStateOf<String?>(null)

    fun active(context: Context) = prefs(context).getString(Active, null)

    fun installed(context: Context): List<TelegramLanguage> = prefs(context).all.mapNotNull { (key, value) ->
        if (!key.startsWith(Prefix)) return@mapNotNull null
        runCatching {
            val pack = JSONObject(value as String)
            TelegramLanguage(key.removePrefix(Prefix), pack.getString("name"), pack.getString("base"), pack.optBoolean("rtl"))
        }.getOrNull()
    }.sortedBy { it.name.lowercase() }

    fun select(context: Context, id: String?) {
        prefs(context).edit().putString(Active, id).apply()
    }

    fun remove(context: Context, id: String) {
        prefs(context).edit().remove(Prefix + id).apply()
    }

    fun saveFile(context: Context, file: LanguageFile): String {
        val id = "file-" + java.util.UUID.nameUUIDFromBytes((file.base + ":" + file.name).toByteArray())
        val data = JSONObject().put("name", file.name).put("base", file.base)
            .put("rtl", android.text.TextUtils.getLayoutDirectionFromLocale(Locale.forLanguageTag(file.base)) == 1)
            .put("strings", JSONObject(file.strings))
        check(prefs(context).edit().putString(Prefix + id, data.toString()).commit())
        return id
    }

    fun save(
        context: Context,
        language: TelegramLanguage,
        entries: Array<TdApi.LanguagePackString>,
        fallback: Array<TdApi.LanguagePackString> = emptyArray(),
    ) {
        val values = JSONObject()
        val known = telegramKeys.values.flatMap { it.split(' ') }.toSet()
        fun collect(strings: Array<TdApi.LanguagePackString>, excluded: Set<String>) {
            for (entry in strings) {
                if (entry.key !in known || entry.key in excluded) continue
                val value = (entry.value as? TdApi.LanguagePackStringValueOrdinary)?.value ?: continue
                if (value.isNotBlank() && value.length <= 2048 && '%' !in value && '\u0000' !in value) values.put(entry.key, value)
            }
        }
        collect(entries, emptySet())
        check(values.length() > 0)
        if (fallback.isNotEmpty()) {
            val translated = telegramKeys.values.map { it.split(' ') }.filter { keys -> keys.any(values::has) }
            collect(fallback, translated.flatten().toSet())
        }
        val data = JSONObject().put("name", language.name).put("base", language.base).put("rtl", language.rtl).put("strings", values)
        check(prefs(context).edit().putString(Prefix + language.id, data.toString()).commit())
    }

    @Suppress("DEPRECATION")
    fun wrap(context: Context): Context? {
        val id = active(context) ?: return null
        val pack = runCatching { JSONObject(prefs(context).getString(Prefix + id, null) ?: return null) }.getOrNull() ?: return null
        val values = pack.optJSONObject("strings") ?: return null
        val overrides = if (id.startsWith("file-")) buildMap {
            for (key in values.keys()) {
                val res = context.resources.getIdentifier(key, "string", context.packageName)
                if (res != 0) put(res, values.getString(key))
            }
        } else buildMap {
            for ((res, keys) in telegramKeys) {
                val text = keys.split(' ').firstNotNullOfOrNull { key -> values.optString(key).takeIf { it.isNotBlank() } }
                if (text != null) put(res, text)
            }
        }
        val config = Configuration(context.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(pack.optString("base", "en")))
            setLayoutDirection(if (pack.optBoolean("rtl")) Locale.forLanguageTag("ar") else Locale.ENGLISH)
        }
        val base = context.createConfigurationContext(config)
        val translated = object : Resources(base.assets, base.resources.displayMetrics, base.resources.configuration) {
            override fun getText(id: Int): CharSequence = overrides[id] ?: super.getText(id)
            override fun getText(id: Int, def: CharSequence?): CharSequence? = overrides[id] ?: super.getText(id, def)
        }
        return object : ContextWrapper(base) {
            override fun getResources(): Resources = translated
        }
    }

    fun activate(context: Context, graph: AppGraph, id: String) {
        select(context, id)
        graph.td.fire(TdApi.SetOption("language_pack_id", if (id.startsWith("file-")) TdApi.OptionValueEmpty() else TdApi.OptionValueString(id)))
        (context as? Activity)?.recreate()
    }
}

@Composable
internal fun LanguagePackHost(graph: AppGraph) {
    val id = TelegramLanguages.request ?: return
    val context = LocalContext.current
    key(id, graph) {
        var info by remember { mutableStateOf<TdApi.LanguagePackInfo?>(null) }
        var failed by remember { mutableStateOf(false) }
        var applying by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        fun close() { TelegramLanguages.request = null }
        LaunchedEffect(Unit) {
            try {
                withTimeout(20000) {
                    graph.td.send(TdApi.SetOption("localization_target", TdApi.OptionValueString("android")))
                    info = graph.td.send(TdApi.GetLanguagePackInfo(id))
                }
            } catch (_: Exception) {
                failed = true
            }
        }
        val pack = info
        val same = pack != null && TelegramLanguages.active(context) == pack.id
        val empty = pack != null && pack.totalStringCount <= 0
        val name = pack?.nativeName?.ifBlank { pack.name }.orEmpty()
        AlertDialog(
            onDismissRequest = { if (!applying) close() },
            icon = { Icon(Icons.Rounded.Language, null) },
            title = { Text(stringResource(if (same || failed || empty) R.string.section_language else R.string.pack_change_language)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when {
                        failed -> Text(stringResource(R.string.lang_pack_error))
                        same -> Text(stringResource(R.string.lang_pack_same, name))
                        empty -> Text(stringResource(R.string.lang_pack_empty, name))
                        pack != null -> {
                            Text(name, style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.lang_pack_stats, pack.completion(), pack.translatedStringCount, pack.totalStringCount))
                            Text(stringResource(R.string.lang_pack_note))
                        }
                    }
                    if (!failed && (applying || pack == null)) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            dismissButton = {
                TextButton(enabled = !applying, onClick = { close() }) {
                    Text(stringResource(if (same || failed || empty) R.string.action_close else R.string.action_cancel))
                }
            },
            confirmButton = {
                if (pack != null && !failed && !same && !empty) {
                    TextButton(enabled = !applying, onClick = {
                        applying = true
                        scope.launch {
                            try {
                                val entries = withTimeout(45000) { graph.td.send(TdApi.GetLanguagePackStrings(pack.id, emptyArray())).strings }
                                val parent = pack.baseLanguagePackId.orEmpty()
                                val base = parent.ifBlank { pack.pluralCode.orEmpty() }.ifBlank { "en" }
                                val fallback = if (parent.isNotBlank() && parent != pack.id && parent.substringBefore('-') !in setOf("en", "ru", "uk", "be", "zh")) {
                                    withTimeoutOrNull(15000) {
                                        try {
                                            graph.td.send(TdApi.GetLanguagePackStrings(parent, emptyArray())).strings
                                        } catch (_: com.pixelgram.android.td.TdException) {
                                            null
                                        }
                                    } ?: emptyArray()
                                } else emptyArray()
                                withContext(Dispatchers.IO) {
                                    TelegramLanguages.save(context, TelegramLanguage(pack.id, name, base, pack.isRtl), entries, fallback)
                                }
                                close()
                                TelegramLanguages.activate(context, graph, pack.id)
                            } catch (_: Exception) {
                                applying = false
                                failed = true
                            }
                        }
                    }) { Text(stringResource(R.string.action_apply)) }
                }
            },
        )
    }
}
