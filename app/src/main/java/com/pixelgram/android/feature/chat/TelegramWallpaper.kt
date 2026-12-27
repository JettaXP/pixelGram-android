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

private val patterns = object : android.util.LruCache<Pair<String, Int>, ImageBitmap>(12 * 1024 * 1024) {
    override fun sizeOf(key: Pair<String, Int>, value: ImageBitmap) = value.width * value.height * 4
}

private fun backgroundImage(file: File, limit: Int): ImageBitmap? = runCatching {
    val svg = file.inputStream().buffered().use { stream ->
        stream.mark(2)
        val gzip = stream.read() == 31 && stream.read() == 139
        stream.reset()
        com.caverock.androidsvg.SVG.getFromInputStream(if (gzip) GZIPInputStream(stream) else stream)
    }
    val aspect = svg.documentAspectRatio.takeIf { it > 0f } ?: 1f
    val width = (limit * aspect).toInt().coerceIn(1, limit)
    val height = (width / aspect).toInt().coerceIn(1, limit)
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
    val fallback = settings.telegramTheme.takeIf { theme == null && settings.chatWallpaper.isEmpty() }
    val name = named ?: (theme as? TdApi.ChatThemeEmoji)?.name ?: fallback
    val pair = themes.firstOrNull { it.name == name }
    val gift = (theme as? TdApi.ChatThemeGift)?.giftTheme
    val colors = if (dark) pair?.darkSettings ?: gift?.darkSettings else pair?.lightSettings ?: gift?.lightSettings
    val background = own?.background?.takeIf { named == null } ?: colors?.background
    if (background == null && settings.chatWallpaper.isEmpty()) {
        val imported = LocalImportedTheme.current
        if (imported != null) {
            androidx.compose.foundation.layout.Box(modifier.background(androidx.compose.ui.graphics.Color(imported.background)))
            return
        }
    }
    if (background == null) {
        com.pixelgram.android.feature.settings.ChatWallpaper(settings.chatWallpaper, modifier)
        return
    }
    TelegramBackground(graph, background, files, modifier, own?.darkThemeDimming ?: 0)
}

@Composable
internal fun TelegramBackground(
    graph: AppGraph,
    background: TdApi.Background,
    files: Map<Int, String>,
    modifier: Modifier,
    dimming: Int = 0,
    thumbnail: Boolean = false,
    preview: Boolean = false,
) {
    val dark = LocalDarkTheme.current
    val settings = LocalAppearance.current
    val file = background.document?.document
    val path = file?.let { files[it.id] ?: it.local?.path?.takeIf { path -> path.isNotEmpty() && it.local.isDownloadingCompleted } }
    LaunchedEffect(file?.id, path) { if (file != null && path == null) graph.store.requestFileAsync(file.id) }
    val type = background.type
    val pattern = type as? TdApi.BackgroundTypePattern
    val fill = pattern?.fill ?: (type as? TdApi.BackgroundTypeFill)?.fill
    val scheme = MaterialTheme.colorScheme
    val inverted = pattern != null && (pattern.isInverted || pattern.intensity < 0)
    val palette = if (settings.themeWallpapers) {
        listOf(scheme.surfaceContainer, scheme.primaryContainer, scheme.tertiaryContainer)
    } else fill?.palette().orEmpty().ifEmpty { listOf(scheme.surface) }
    val image = if (path != null && pattern != null) {
        val limit = when {
            thumbnail -> 320
            preview -> 900
            else -> 1920
        }
        key(path, limit) {
            val cacheKey = path to limit
            produceState(patterns.get(cacheKey)) {
                if (value == null) value = withContext(Dispatchers.IO) {
                    backgroundImage(File(path), limit)?.also { patterns.put(cacheKey, it) }
                }
            }.value
        }
    } else null
    val opacity by androidx.compose.animation.core.animateFloatAsState(
        if (image == null) 0f else 1f, label = "Wallpaper pattern",
    )
    Box(modifier) {
        val layer = Modifier.fillMaxSize()
        Box(when {
            inverted -> layer.background(lerp(scheme.surface, if (settings.themeWallpapers) scheme.surface else Color.Black, opacity))
            palette.size == 1 -> layer.background(palette.first())
            else -> layer.background(Brush.linearGradient(palette))
        })
        if (image != null && pattern != null) {
            val tint = if (settings.themeWallpapers) scheme.primary else if (inverted) palette.first() else Color.Black
            Image(image, null, layer, contentScale = ContentScale.Crop, colorFilter = ColorFilter.tint(tint),
                alpha = opacity * (kotlin.math.abs(pattern.intensity) / 100f).coerceIn(0f, 1f) * if (inverted) 1f else 0.45f)
        } else if (path != null && type is TdApi.BackgroundTypeWallpaper) {
            coil.compose.AsyncImage(File(path), null, if (type.isBlurred) layer.blur(12.dp) else layer, contentScale = ContentScale.Crop)
        }
        if (dark && dimming > 0) Box(layer.background(Color.Black.copy(alpha = (dimming / 100f).coerceIn(0f, 1f))))
    }
}

internal fun TdApi.BackgroundFill.palette(): List<Color> = when (this) {
    is TdApi.BackgroundFillSolid -> listOf(color)
    is TdApi.BackgroundFillGradient -> listOf(topColor, bottomColor)
    is TdApi.BackgroundFillFreeformGradient -> colors.toList()
    else -> emptyList()
}.map { Color(it or 0xff000000.toInt()) }
