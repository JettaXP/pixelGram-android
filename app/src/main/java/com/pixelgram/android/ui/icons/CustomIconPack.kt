package com.pixelgram.android.ui.icons

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Xml
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.caverock.androidsvg.SVG
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

internal sealed interface PackIcon {
    class Vector(val image: ImageVector) : PackIcon
    class Raster(val image: ImageBitmap, val accents: ImageBitmap?, val originalColors: Boolean) : PackIcon
}

internal class IconPackTooLarge : java.io.IOException()

internal class CustomIconPack private constructor(
    val id: String,
    val name: String,
    val author: String,
    private val glyphs: Map<String, PackIcon>,
) {
    private val mirrored = ConcurrentHashMap<ImageVector, PackIcon.Vector>()
    val incomplete = iconNames.keys.any { '.' !in it && it !in glyphs }

    fun icon(fallback: ImageVector, resource: String? = null): PackIcon? {
        val key = fallback.name
        val base = key.substringAfterLast('.')
        val glyph = resource?.let(glyphs::get) ?: glyphs[key.removePrefix("AutoMirrored.")] ?: glyphs[base] ?: return null
        if (!fallback.autoMirror || glyph !is PackIcon.Vector) return glyph
        return mirrored.getOrPut(glyph.image) {
            PackIcon.Vector(ImageVector.Builder(key, 24.dp, 24.dp, glyph.image.viewportWidth, glyph.image.viewportHeight, autoMirror = true).apply {
                val group = glyph.image.root[0] as androidx.compose.ui.graphics.vector.VectorGroup
                addGroup(translationX = group.translationX, translationY = group.translationY)
                for (node in group) {
                    val path = node as androidx.compose.ui.graphics.vector.VectorPath
                    addPath(path.pathData, pathFillType = path.pathFillType, fill = path.fill, stroke = path.stroke,
                        strokeLineWidth = path.strokeLineWidth, strokeLineCap = path.strokeLineCap, strokeLineJoin = path.strokeLineJoin)
                }
                clearGroup()
            }.build())
        }
    }

    val preview = (listOf("Chat", "Search", "Send", "Settings", "Favorite") + glyphs.keys)
        .mapNotNull { glyphs[it] }.distinct().take(5)

    fun previewMix() = glyphs.values.distinct().shuffled().take(24)

    companion object {
        fun read(file: File): CustomIconPack = ZipFile(file).use { zip ->
            require(zip.size() in 2..4096)
            var remaining = 4 * 1024 * 1024
            fun bytes(path: String, limit: Int): ByteArray {
                val entry = requireNotNull(zip.getEntry(path))
                require(entry.size in 1L..minOf(remaining, limit).toLong())
                val data = java.io.ByteArrayOutputStream(entry.size.toInt())
                zip.getInputStream(entry).use { it.copyLimited(data, entry.size.toInt()) }
                require(data.size().toLong() == entry.size)
                remaining -= data.size()
                return data.toByteArray()
            }

            val metadata = JSONObject(bytes("metadata.json", 512 * 1024).decodeToString().removePrefix("\uFEFF"))
            require(metadata.getInt("schemaVersion") == 1)
            val name = metadata.getString("packName").trim().take(100)
            require(name.isNotBlank())
            val author = metadata.optString("author").trim().take(100)
            val identity = metadata.optString("packId").ifBlank { "$author/$name" }
            val id = UUID.nameUUIDFromBytes(identity.toByteArray()).toString()
            val icons = metadata.getJSONObject("icons")
            val parsed = mutableMapOf<String, PackIcon?>()
            fun load(key: String): PackIcon? {
                val path = icons.optString(key)
                val extension = path.substringAfterLast('.').lowercase()
                val limit = when (extension) {
                    "svg" -> 64 * 1024
                    "png", "webp", "jpg", "jpeg" -> 1024 * 1024
                    else -> return null
                }
                if (zip.getEntry(path)?.size !in 1L..minOf(remaining, limit).toLong()) return null
                if (path !in parsed) {
                    val data = bytes(path, limit)
                    parsed[path] = try {
                        if (extension == "svg") svgIcon(data.decodeToString().removePrefix("\uFEFF"), key)
                        else rasterIcon(decodeRaster(data))
                    } catch (_: Exception) { null }
                }
                return parsed[path]
            }
            val glyphs = buildMap {
                for (key in telegramDrawables.keys.filter { it.startsWith("folders_") }) load(key)?.let { put(key, it) }
                for ((key, aliases) in iconNames) {
                    val glyph = load(aliases.first()) ?: load(key) ?: aliases.drop(1).firstNotNullOfOrNull(::load) ?: continue
                    put(key, glyph)
                }
            }
            require(glyphs.isNotEmpty())
            CustomIconPack(id, name, author, glyphs)
        }
    }
}

internal fun InputStream.copyLimited(output: OutputStream, limit: Int) {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var remaining = limit
    while (true) {
        val count = read(buffer)
        if (count == -1) break
        remaining -= count
        if (remaining < 0) throw IconPackTooLarge()
        output.write(buffer, 0, count)
    }
}

private const val RasterSide = 96

private fun decodeRaster(data: ByteArray): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
    require(bounds.outWidth in 2..4096 && bounds.outHeight in 2..4096)
    val options = BitmapFactory.Options().apply { inSampleSize = 1 }
    while (maxOf(bounds.outWidth, bounds.outHeight) > RasterSide * options.inSampleSize) options.inSampleSize *= 2
    return requireNotNull(BitmapFactory.decodeByteArray(data, 0, data.size, options))
}

private fun rasterIcon(bitmap: Bitmap): PackIcon.Raster {
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    require(pixels.any { it ushr 24 > 0 })
    val opaque = pixels.all { it ushr 24 == 255 }
    var colored = 0
    var neutral = 0
    for (i in pixels.indices) {
        val pixel = pixels[i]
        if (pixel ushr 24 == 0) continue
        val red = pixel shr 16 and 255
        val green = pixel shr 8 and 255
        val blue = pixel and 255
        if (maxOf(red, green, blue) - minOf(red, green, blue) > 12) colored++ else {
            pixels[i] = 0
            neutral++
        }
    }
    val original = opaque || neutral == 0
    val accents = if (!original && colored > 0) Bitmap.createBitmap(pixels, bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).asImageBitmap() else null
    return PackIcon.Raster(bitmap.asImageBitmap(), accents, original)
}

private val complexSvg = Regex("""\b(transform|style|opacity|fill-opacity|stroke-opacity)\s*=|<(g|rect|circle|ellipse|line|polygon|polyline|mask|clipPath)\b""")
private val blockedSvg = Regex("""<!DOCTYPE|<!ENTITY|<\s*(?:\w+:)?(?:image|use|style|script|foreignObject|pattern|text)\b|\bhref\s*=|@import|data:""", RegexOption.IGNORE_CASE)

private fun svgIcon(source: String, name: String): PackIcon {
    require(!blockedSvg.containsMatchIn(source))
    if (!complexSvg.containsMatchIn(source)) return PackIcon.Vector(parseSvg(source).vector(name, false))
    val xml = Xml.newPullParser()
    xml.setInput(source.reader())
    var elements = 0
    while (xml.next() != XmlPullParser.END_DOCUMENT) {
        if (xml.eventType != XmlPullParser.START_TAG) continue
        require(++elements <= 128 && xml.depth <= 12)
        if (xml.name == "mask" || xml.name == "clipPath") require(xml.depth <= 3 && xml.getAttributeValue(null, "mask") == null)
        if (xml.depth > 3) require(xml.getAttributeValue(null, "mask") == null && xml.getAttributeValue(null, "clip-path") == null)
    }
    val svg = SVG.getFromString(source)
    svg.setDocumentWidth(RasterSide.toFloat())
    svg.setDocumentHeight(RasterSide.toFloat())
    val bitmap = Bitmap.createBitmap(RasterSide, RasterSide, Bitmap.Config.ARGB_8888)
    svg.renderToCanvas(android.graphics.Canvas(bitmap))
    return rasterIcon(bitmap)
}

private class SvgIcon(val x: Float, val y: Float, val size: Float, val paths: List<ImageVector.Builder.() -> Unit>) {
    fun vector(name: String, mirror: Boolean): ImageVector {
        val builder = ImageVector.Builder(name, 24.dp, 24.dp, size, size, autoMirror = mirror)
        builder.addGroup(translationX = x, translationY = y)
        paths.forEach { add -> builder.add() }
        builder.clearGroup()
        return builder.build()
    }
}

private val separators = Regex("[\\s,]+")
private val ink = SolidColor(Color.Black)

private fun parseSvg(source: String): SvgIcon {
    require(!source.contains("<!DOCTYPE", ignoreCase = true))
    val xml = Xml.newPullParser()
    xml.setInput(source.reader())
    require(xml.nextTag() == XmlPullParser.START_TAG && xml.name == "svg")
    fun attr(name: String) = xml.getAttributeValue(null, name)
    val box = attr("viewBox")?.trim()?.split(separators)?.map { it.toFloat() }
        ?: listOf(0f, 0f, attr("width").orEmpty().removeSuffix("px").toFloat(), attr("height").orEmpty().removeSuffix("px").toFloat())
    require(box.size == 4 && box.all { it.isFinite() } && box[2] > 0 && box[3] > 0)
    val size = maxOf(box[2], box[3])
    val rootFill = attr("fill")
    val rootStroke = attr("stroke")
    val rootWidth = attr("stroke-width")
    val rootCap = attr("stroke-linecap")
    val rootJoin = attr("stroke-linejoin")
    val rootRule = attr("fill-rule")
    val paths = mutableListOf<ImageVector.Builder.() -> Unit>()
    var nodesLeft = 2048
    while (xml.next() != XmlPullParser.END_DOCUMENT) {
        if (xml.eventType != XmlPullParser.START_TAG) continue
        if (xml.name == "g") require(attr("transform") == null)
        if (xml.name != "path") continue
        require(attr("transform") == null && paths.size < 64)
        val fill = ink.takeUnless { (attr("fill") ?: rootFill) == "none" }
        val stroke = ink.takeIf { (attr("stroke") ?: rootStroke)?.let { it != "none" } == true }
        if (fill == null && stroke == null) continue
        val width = (attr("stroke-width") ?: rootWidth ?: "1").toFloat()
        require(width.isFinite() && width >= 0)
        val cap = when (attr("stroke-linecap") ?: rootCap) {
            "round" -> StrokeCap.Round
            "square" -> StrokeCap.Square
            else -> StrokeCap.Butt
        }
        val join = when (attr("stroke-linejoin") ?: rootJoin) {
            "round" -> StrokeJoin.Round
            "bevel" -> StrokeJoin.Bevel
            else -> StrokeJoin.Miter
        }
        val rule = if ((attr("fill-rule") ?: rootRule) == "evenodd") PathFillType.EvenOdd else PathFillType.NonZero
        val parser = PathParser().parsePathString(requireNotNull(attr("d")))
        val nodes = parser.toNodes()
        nodesLeft -= nodes.size
        require(nodesLeft >= 0 && !parser.toPath().isEmpty)
        paths.add {
            addPath(nodes, pathFillType = rule, fill = fill, stroke = stroke, strokeLineWidth = width, strokeLineCap = cap, strokeLineJoin = join)
        }
    }
    require(paths.isNotEmpty())
    return SvgIcon((size - box[2]) / 2 - box[0], (size - box[3]) / 2 - box[1], size, paths)
}
