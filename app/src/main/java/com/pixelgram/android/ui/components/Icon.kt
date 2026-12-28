package com.pixelgram.android.ui.components

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.pixelgram.android.ui.icons.PackIcon
import com.pixelgram.android.ui.icons.telegramDrawables
import com.pixelgram.android.ui.icons.telegramName
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pixelgram.android.settings.IconPack
import com.pixelgram.android.ui.theme.LocalAppearance
import java.util.concurrent.ConcurrentHashMap

@Composable
internal fun currentCustomIcons() = LocalAppearance.current.customIconPack?.let {
    com.pixelgram.android.LocalGraph.current.iconPacks.installed[it]
}

@Composable
fun Icon(imageVector: ImageVector, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current, telegramResource: String? = null) {
    val pack = LocalAppearance.current.iconPack
    val custom = currentCustomIcons()
    val context = LocalContext.current
    val glyph = remember(custom, imageVector, telegramResource) { custom?.icon(imageVector, telegramResource) }
    if (glyph != null) {
        val flip = glyph is PackIcon.Raster && imageVector.autoMirror && LocalLayoutDirection.current == LayoutDirection.Rtl
        Icon(glyph, contentDescription, if (flip) modifier.scale(-1f, 1f) else modifier, tint)
        return
    }
    if (custom != null || pack == IconPack.Telegram) {
        TelegramIcon(imageVector, contentDescription, modifier, tint, telegramResource)
        return
    }
    val rounded = LocalAppearance.current.materialRounded
    val shown = remember(pack, imageVector, rounded) {
        IconPacks.icon(context, pack, imageVector, rounded)
    }
    androidx.compose.material3.Icon(shown, contentDescription, modifier, tint)
}

@Composable
internal fun Icon(icon: com.pixelgram.android.ui.icons.PackIcon, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    when (icon) {
        is com.pixelgram.android.ui.icons.PackIcon.Vector -> androidx.compose.material3.Icon(icon.image, contentDescription, modifier, tint)
        is PackIcon.Raster -> Box(modifier.size(24.dp)) {
            val color = if (icon.originalColors) Color.Unspecified else tint
            androidx.compose.material3.Icon(icon.image, contentDescription, Modifier.fillMaxSize(), color)
            if (color != Color.Unspecified && icon.accents != null) {
                androidx.compose.material3.Icon(icon.accents, null, Modifier.fillMaxSize(), Color.Unspecified)
            }
        }
    }
}

@Composable
fun Icon(painter: Painter, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) =
    androidx.compose.material3.Icon(painter, contentDescription, modifier, tint)

@Composable
fun Icon(bitmap: ImageBitmap, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) =
    androidx.compose.material3.Icon(bitmap, contentDescription, modifier, tint)

@Composable
internal fun TelegramIcon(
    vector: ImageVector,
    description: String?,
    modifier: Modifier,
    tint: Color = LocalContentColor.current,
    resource: String? = null,
) {
    val id = telegramDrawables[resource] ?: telegramDrawables[telegramName(vector.name)]
    if (id == null) {
        androidx.compose.material3.Icon(vector, description, modifier, tint)
        return
    }
    val flip = vector.autoMirror && LocalLayoutDirection.current == LayoutDirection.Rtl
    val sized = modifier.size(24.dp)
    androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(id), description,
        if (flip) sized.scale(-1f, 1f) else sized, tint)
}

object IconPacks {
    private class Glyph(val viewport: Float, val top: Float, val paths: List<Pair<String, Boolean>>)

    private val tables = ConcurrentHashMap<String, Map<String, Glyph>>()
    private val built = ConcurrentHashMap<String, ImageVector>()

    fun icon(context: Context, pack: IconPack, fallback: ImageVector, rounded: Boolean = true): ImageVector {
        val base = fallback.name.substringAfterLast('.')
        val asset = when {
            pack != IconPack.Material -> pack.name.lowercase()
            rounded -> "symbols_rounded"
            else -> "symbols_outlined"
        }
        val id = "${asset}:${fallback.name}:${fallback.autoMirror}"
        built[id]?.let { return it }
        val glyphs = table(context, asset)
        val key = when {
            pack != IconPack.Material -> fallback.name
            fallback.name.removePrefix("AutoMirrored.").startsWith("Outlined.") -> "Outlined.$base"
            else -> "Filled.$base"
        }
        val glyph = glyphs[key] ?: Variants.firstNotNullOfOrNull { glyphs["$it.$base"] }
            ?: Aliases[base]?.let { alias -> Variants.firstNotNullOfOrNull { glyphs["$it.$alias"] } }
            ?: return fallback
        val pad = if (pack == IconPack.Solar && base in MediaKeys) glyph.viewport * MediaPadding else 0f
        return build(fallback.name, glyph, fallback.autoMirror, pad).also { built[id] = it }
    }

    private fun table(context: Context, asset: String): Map<String, Glyph> = tables.getOrPut(asset) {
        runCatching {
            context.assets.open("iconpacks/$asset.tsv").bufferedReader().useLines { lines ->
                lines.filter { it.isNotBlank() }.associate { line ->
                    val parts = line.split('\t')
                    val box = parts[1].split(',')
                    parts[0] to Glyph(box[0].toFloat(), box.getOrNull(1)?.toFloat() ?: 0f, parts.drop(2).map { it.substring(2) to it.startsWith("e:") })
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun build(name: String, glyph: Glyph, mirror: Boolean, pad: Float): ImageVector {
        val paths = glyph.paths.map { (data, evenOdd) -> addPathNodes(data) to evenOdd }
        val size = glyph.viewport + pad * 2
        val dx = pad
        val dy = pad - glyph.top
        val builder = ImageVector.Builder(name, 24.dp, 24.dp, size, size, autoMirror = mirror)
        val shift = dx != 0f || dy != 0f
        if (shift) builder.addGroup(translationX = dx, translationY = dy)
        paths.forEach { (nodes, evenOdd) ->
            builder.addPath(nodes, pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero, fill = SolidColor(Color.Black))
        }
        if (shift) builder.clearGroup()
        return builder.build()
    }

    private val Variants = listOf("Outlined", "Filled", "Rounded", "AutoMirrored.Outlined", "AutoMirrored.Filled", "AutoMirrored.Rounded")
    private val Aliases = mapOf(
        "Chat" to "ChatBubble",
        "ChatBubble" to "Chat",
        "People" to "Group",
        "AccountCircle" to "Person",
        "VolumeOff" to "NotificationsOff",
        "BookmarkBorder" to "Bookmark",
        "FavoriteBorder" to "Favorite",
    )
    private val MediaKeys = setOf("PlayArrow", "Pause", "SkipNext", "SkipPrevious", "Stop", "FastForward", "FastRewind")
    private const val MediaPadding = 0.14f
}
