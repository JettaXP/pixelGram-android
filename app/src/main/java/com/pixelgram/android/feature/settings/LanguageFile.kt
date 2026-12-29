package com.pixelgram.android.feature.settings

import android.content.Context
import android.util.Xml
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import kotlinx.coroutines.*
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.util.Locale

internal data class LanguageFile(val name: String, val base: String, val strings: Map<String, String>)

private val format = Regex("""%(?:[1-9][$])?(?:02)?[ds]|%%""")
private fun formats(text: String) = format.findAll(text).map { it.value }.toList().sorted()

internal fun readLanguageFile(context: Context, input: InputStream): LanguageFile {
    val buffer = java.io.ByteArrayOutputStream()
    val block = ByteArray(8192)
    while (true) {
        val n = input.read(block)
        if (n < 0) break
        require(buffer.size() + n <= 1024 * 1024)
        buffer.write(block, 0, n)
    }
    val bytes = buffer.toByteArray()
    val parser = Xml.newPullParser()
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
    parser.setInput(bytes.inputStream(), "UTF-8")
    require(parser.nextTag() == XmlPullParser.START_TAG && parser.name == "resources")
    val raw = mutableMapOf<String, String>()
    while (parser.nextTag() == XmlPullParser.START_TAG) {
        require(parser.name == "string")
        val key = requireNotNull(parser.getAttributeValue(null, "name"))
        val text = parser.nextText()
        require(key.length <= 128 && text.length <= 4096 && raw.size < 20000)
        if (text.isNotBlank()) raw[key] = text
    }
    require(parser.next() == XmlPullParser.END_DOCUMENT)
    val name = requireNotNull(raw["LanguageName"]).trim()
    require(name.length in 1..64 && name.none { it.isISOControl() })
    val base = (raw["LanguageBase"] ?: raw["LanguageCode"] ?: "en").substringBefore('-')
        .takeIf { it.matches(Regex("[a-z]{2,3}")) } ?: "en"
    val resources = context.createConfigurationContext(android.content.res.Configuration(context.resources.configuration).apply {
        setLocale(Locale.forLanguageTag(base))
    }).resources
    val entries = mutableMapOf<String, String>()
    fun add(id: Int, value: String) {
        if (id == 0 || id == R.string.app_name || '%' in format.replace(value, "") || formats(value) != formats(resources.getString(id))) return
        entries[resources.getResourceEntryName(id)] = value
    }
    for ((id, keys) in telegramKeys) {
        keys.split(' ').firstNotNullOfOrNull { raw[it] }?.let { add(id, it) }
    }
    for ((key, text) in raw) {
        if (key.matches(Regex("[a-z][a-z0-9_]*"))) add(resources.getIdentifier(key, "string", context.packageName), text)
    }
    require(entries.isNotEmpty())
    return LanguageFile(name, base, entries)
}

@Composable
internal fun LanguageFileInstaller(graph: AppGraph, uri: android.net.Uri, dismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var file by remember(uri) { mutableStateOf<LanguageFile?>(null) }
    var busy by remember(uri) { mutableStateOf(false) }
    var error by remember(uri) { mutableStateOf(false) }
    LaunchedEffect(uri) {
        try {
            file = withContext(Dispatchers.IO) {
                requireNotNull(context.contentResolver.openInputStream(uri)).use { readLanguageFile(context, it) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = true
        }
    }
    val pack = file
    AlertDialog(
        onDismissRequest = { if (!busy) dismiss() },
        title = { Text(pack?.name ?: stringResource(R.string.lang_pack_installed)) },
        text = {
            when {
                error -> Text(stringResource(R.string.lang_pack_error))
                pack == null || busy -> LinearProgressIndicator()
                else -> Text(stringResource(R.string.lang_file_note, pack.strings.size))
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = dismiss) { Text(stringResource(R.string.action_cancel)) } },
        confirmButton = {
            if (pack != null && !error) TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try {
                        val id = withContext(Dispatchers.IO) { TelegramLanguages.saveFile(context, pack) }
                        dismiss()
                        TelegramLanguages.activate(context, graph, id)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        error = true
                    } finally {
                        busy = false
                    }
                }
            }) { Text(stringResource(R.string.action_apply)) }
        },
    )
}
