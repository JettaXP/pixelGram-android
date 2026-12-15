package com.pixelgram.android.feature.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.pixelgram.android.AppGraph
import com.pixelgram.android.ui.theme.LocalAppearance
import com.pixelgram.android.ui.theme.LocalDarkTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.zip.GZIPInputStream

private fun backgroundImage(file: File): ImageBitmap? = runCatching {
    val svg = file.inputStream().buffered().use { stream ->
        stream.mark(2)
        val gzip = stream.read() == 31 && stream.read() == 139
        stream.reset()
        com.caverock.androidsvg.SVG.getFromInputStream(if (gzip) GZIPInputStream(stream) else stream)
    }
    val aspect = svg.documentAspectRatio.takeIf { it > 0f } ?: 1f
    val width = (1920 * aspect).toInt().coerceIn(1, 1920)
    val height = (width / aspect).toInt().coerceIn(1, 1920)
    val bitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
    svg.renderToCanvas(android.graphics.Canvas(bitmap))
    bitmap.asImageBitmap()
}.getOrNull()

@Composable
internal fun TelegramWallpaper(graph: AppGraph, chat: TdApi.Chat?, files: Map<Int, String>, modifier: Modifier) {
    val dark = LocalDarkTheme.current
    val settings = LocalAppearance.current
    val themes by graph.store.chatThemes.collectAsState()
    val own = chat?.background
    val named = (own?.background?.type as? TdApi.BackgroundTypeChatTheme)?.themeName
    val theme = chat?.theme
    val pair = themes.firstOrNull { it.name == (named ?: (theme as? TdApi.ChatThemeEmoji)?.name) }
    val gift = (theme as? TdApi.ChatThemeGift)?.giftTheme
    val colors = if (dark) pair?.darkSettings ?: gift?.darkSettings else pair?.lightSettings ?: gift?.lightSettings
    val background = own?.background?.takeIf { named == null } ?: colors?.background
    if (background == null) {
        com.pixelgram.android.feature.settings.ChatWallpaper(settings.chatWallpaper, modifier)
        return
    }
    val file = background.document?.document
    val path = file?.let { files[it.id] ?: it.local?.path?.takeIf { path -> path.isNotEmpty() && it.local.isDownloadingCompleted } }
    LaunchedEffect(file?.id, path) { if (file != null && path == null) graph.store.requestFileAsync(file.id) }
    val type = background.type
    val pattern = type as? TdApi.BackgroundTypePattern
    val fill = pattern?.fill ?: (type as? TdApi.BackgroundTypeFill)?.fill
    val scheme = MaterialTheme.colorScheme
    val inverted = pattern != null && (pattern.isInverted || pattern.intensity < 0)
    val palette = when {
        settings.themeWallpapers -> listOf(scheme.surfaceContainer, scheme.primaryContainer, scheme.tertiaryContainer)
        fill is TdApi.BackgroundFillSolid -> listOf(Color(fill.color or 0xff000000.toInt()))
        fill is TdApi.BackgroundFillGradient -> listOf(fill.topColor, fill.bottomColor).map { Color(it or 0xff000000.toInt()) }
        fill is TdApi.BackgroundFillFreeformGradient -> fill.colors.map { Color(it or 0xff000000.toInt()) }
        else -> emptyList()
    }.ifEmpty { listOf(scheme.surface) }
    Box(modifier) {
        val layer = Modifier.fillMaxSize()
        Box(when {
            inverted -> layer.background(if (settings.themeWallpapers) scheme.surface else Color.Black)
            palette.size == 1 -> layer.background(palette.first())
            else -> layer.background(Brush.linearGradient(palette))
        })
        if (path != null && pattern != null) key(path) {
            val image by produceState<ImageBitmap?>(null) { value = withContext(Dispatchers.IO) { backgroundImage(File(path)) } }
            image?.let {
                val tint = if (settings.themeWallpapers) scheme.primary else if (inverted) palette.first() else Color.Black
                Image(it, null, layer, contentScale = ContentScale.Crop, colorFilter = ColorFilter.tint(tint),
                    alpha = (kotlin.math.abs(pattern.intensity) / 100f).coerceIn(0f, 1f) * if (inverted) 1f else 0.45f)
            }
        } else if (path != null && type is TdApi.BackgroundTypeWallpaper) {
            coil.compose.AsyncImage(File(path), null, if (type.isBlurred) layer.blur(12.dp) else layer, contentScale = ContentScale.Crop)
        }
        if (dark && own != null) Box(layer.background(Color.Black.copy(alpha = (own.darkThemeDimming / 100f).coerceIn(0f, 1f))))
    }
}
