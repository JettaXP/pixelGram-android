package com.pixelgram.android.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.settings.ImportedTheme
import com.pixelgram.android.settings.ThemeMode
import com.pixelgram.android.ui.theme.chatScheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.io.File

internal val LocalImportedTheme = staticCompositionLocalOf<ImportedTheme?> { null }

private fun TdApi.Document.androidTheme() = fileName.substringAfterLast('.', "").lowercase() in setOf("attheme", "atttheme") ||
    mimeType.equals("application/x-tgtheme-android", true)

private fun TdApi.Document.desktopTheme() = fileName.endsWith(".tdesktop-theme", true) ||
    mimeType.equals("application/x-tgtheme-desktop", true)

internal fun isThemeDocument(document: TdApi.Document) = document.androidTheme() || document.desktopTheme()

internal class ThemeRequest(val title: String, val document: TdApi.Document? = null, val preview: TdApi.LinkPreviewTypeTheme? = null)

internal object ThemePreview {
    var request by mutableStateOf<ThemeRequest?>(null)
        private set
    fun open(document: TdApi.Document) { request = ThemeRequest(document.fileName.substringBeforeLast('.'), document) }
    fun open(name: String, preview: TdApi.LinkPreviewTypeTheme? = null) { request = ThemeRequest(name, preview = preview) }
    fun close() { request = null }
}

private fun TdApi.BackgroundFill?.firstColor() = when (this) {
    is TdApi.BackgroundFillSolid -> color
    is TdApi.BackgroundFillGradient -> topColor
    is TdApi.BackgroundFillFreeformGradient -> colors.firstOrNull()
    else -> null
}

private fun TdApi.ThemeSettings.palette(): ImportedTheme? {
    val fill = when (val type = background?.type) {
        is TdApi.BackgroundTypeFill -> type.fill
        is TdApi.BackgroundTypePattern -> type.fill
        else -> null
    }
    val colors = mutableMapOf("accent" to (accentColor or 0xff000000.toInt()))
    fill.firstColor()?.let { colors["chat_wallpaper"] = it or 0xff000000.toInt() }
    outgoingMessageFill.firstColor()?.let { colors["chat_outBubble"] = it or 0xff000000.toInt() }
    return ImportedTheme.from(colors, baseTheme is TdApi.BuiltInThemeNight || baseTheme is TdApi.BuiltInThemeTinted)
}

private data class PreviewResult(val theme: ImportedTheme? = null, val desktopOnly: Boolean = false)

private suspend fun ThemeRequest.resolve(graph: AppGraph): PreviewResult {
    val cloud = preview ?: if (document == null) {
        val url = "https://t.me/addtheme/" + android.net.Uri.encode(title)
        graph.td.send(TdApi.GetLinkPreview(TdApi.FormattedText(url, emptyArray()), null)).type as? TdApi.LinkPreviewTypeTheme
    } else null
    val docs = document?.let { listOf(it) } ?: cloud?.documents.orEmpty().toList()
    val android = docs.firstOrNull { it.androidTheme() }
    if (android != null) {
        val file = android.document
        val local = if (file.local?.isDownloadingCompleted == true) file.local
            else graph.td.send(TdApi.DownloadFile(file.id, 32, 0, 0, true)).local
        if (local.isDownloadingCompleted && local.path.isNotBlank()) {
            val parsed = withContext(Dispatchers.IO) { File(local.path).inputStream().use { ImportedTheme.parse(it) } }
            if (parsed != null) return PreviewResult(parsed)
        }
    }
    cloud?.settings?.palette()?.let { return PreviewResult(it) }
    return PreviewResult(desktopOnly = docs.isNotEmpty() && docs.all { it.desktopTheme() })
}

@Composable
internal fun ThemePreviewHost(graph: AppGraph) {
    val request = ThemePreview.request ?: return
    key(request) {
        val result by produceState<PreviewResult?>(null, request) {
            value = try {
                request.resolve(graph)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                PreviewResult()
            }
        }
        val theme = result?.theme
        Dialog(onDismissRequest = ThemePreview::close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            val scheme = if (theme != null) remember(theme) { chatScheme(theme.accent, theme.dark) } else MaterialTheme.colorScheme
            MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                        Column(Modifier.padding(20.dp)) {
                            Text(stringResource(R.string.theme_preview_title), style = MaterialTheme.typography.titleLarge)
                            Text(request.title, maxLines = 1, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (theme != null) {
                            Column(
                                Modifier.fillMaxWidth().weight(1f).background(Color(theme.background)).verticalScroll(rememberScrollState()).padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Surface(Modifier.align(Alignment.Start).fillMaxWidth(.85f), shape = MaterialTheme.shapes.large, color = Color(theme.incoming), contentColor = Color(theme.incomingText)) {
                                    Text(stringResource(R.string.preview_theme_in), Modifier.padding(14.dp))
                                }
                                Surface(Modifier.align(Alignment.End).fillMaxWidth(.85f), shape = MaterialTheme.shapes.large, color = Color(theme.outgoing), contentColor = Color(theme.outgoingText)) {
                                    Text(stringResource(R.string.preview_theme_out), Modifier.padding(14.dp))
                                }
                            }
                        } else {
                            Box(Modifier.fillMaxWidth().weight(1f).padding(24.dp), contentAlignment = Alignment.Center) {
                                if (result == null) CircularProgressIndicator()
                                else Text(stringResource(if (result?.desktopOnly == true) R.string.theme_desktop else R.string.preview_theme_unavailable))
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                            OutlinedButton(onClick = ThemePreview::close) { Text(stringResource(R.string.action_cancel)) }
                            if (theme != null) Button(onClick = {
                                graph.appearance.update { it.copy(
                                    importedTheme = theme.encode(), themeSeed = theme.accent, telegramTheme = "", telegramDarkSeed = 0,
                                    dynamicColor = false, monochrome = false, wallpaperColors = false,
                                    themeMode = if (theme.dark) ThemeMode.Dark else ThemeMode.Light,
                                ) }
                                ThemePreview.close()
                            }) { Text(stringResource(R.string.action_apply)) }
                        }
                    }
                }
            }
        }
    }
}
