package com.pixelgram.android.pixel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

object BannerImages {
    const val Width = 1500
    const val Height = 500
    const val MaxBytes = 500 * 1024
    private const val MaxSourceBytes = 40 * 1024 * 1024L
    private const val MaxSide = 2400

    suspend fun load(context: Context, uri: Uri): Bitmap = withContext(Dispatchers.IO) {
        val source = File.createTempFile("banner-source-", ".image", context.cacheDir)
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Image is unavailable")
            input.use {
                source.outputStream().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var size = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = it.read(buffer)
                        if (count < 0) break
                        size += count
                        if (size > MaxSourceBytes) throw IOException("Image is too large")
                        output.write(buffer, 0, count)
                    }
                    if (size == 0L) throw IOException("Image is empty")
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(source)) { decoder, info, _ ->
                    val size = bannerDecodeSize(info.size.width, info.size.height, MaxSide)
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                    decoder.setTargetSize(size.width, size.height)
                }
            } else {
                decodeLegacy(source)
            }
        } finally {
            source.delete()
        }
    }

    suspend fun prepare(context: Context, image: Bitmap, framing: BannerFraming = BannerFraming()): File = withContext(Dispatchers.Default) {
        require(!image.isRecycled)
        val crop = bannerCrop(image.width, image.height, framing)
        val cropped = Bitmap.createBitmap(image, crop.x, crop.y, crop.width, crop.height)
        var scaled: Bitmap? = null
        try {
            val output = Bitmap.createScaledBitmap(cropped, Width, Height, true)
            scaled = output
            val bytes = jpeg(output)
            withContext(Dispatchers.IO) {
                File.createTempFile("banner-upload-", ".jpg", context.cacheDir).also { target ->
                    try {
                        target.writeBytes(bytes)
                    } catch (error: Throwable) {
                        target.delete()
                        throw error
                    }
                }
            }
        } finally {
            scaled?.takeIf { it !== image && it !== cropped }?.recycle()
            if (cropped !== image) cropped.recycle()
        }
    }

    private suspend fun jpeg(image: Bitmap): ByteArray {
        for (quality in 90 downTo 10 step 5) {
            currentCoroutineContext().ensureActive()
            val bytes = ByteArrayOutputStream().use { output ->
                if (!image.compress(Bitmap.CompressFormat.JPEG, quality, output)) throw IOException("Could not encode banner")
                output.toByteArray()
            }
            if (bytes.size < MaxBytes) return bytes
        }
        throw IOException("Banner exceeds the upload size limit")
    }

    private fun decodeLegacy(source: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Could not decode image")
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight).toLong() / sample > MaxSide) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
        }
        val raw = BitmapFactory.decodeFile(source.path, options) ?: throw IOException("Could not decode image")
        val orientation = runCatching { ExifInterface(source.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
            .getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    setRotate(90f)
                    postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    setRotate(270f)
                    postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(270f)
            }
        }
        val oriented = try {
            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        } catch (error: Throwable) {
            raw.recycle()
            throw error
        }
        if (oriented !== raw) raw.recycle()
        return if (max(oriented.width, oriented.height) > MaxSide) {
            val size = bannerDecodeSize(oriented.width, oriented.height, MaxSide)
            Bitmap.createScaledBitmap(oriented, size.width, size.height, true).also { if (it !== oriented) oriented.recycle() }
        } else oriented
    }
}

internal data class BannerCrop(val x: Int, val y: Int, val width: Int, val height: Int)

data class BannerFraming(val zoom: Float = 1f, val x: Float = 0.5f, val y: Float = 0.5f) {
    fun bounded() = BannerFraming(
        if (zoom.isFinite()) zoom.coerceIn(1f, 6f) else 1f,
        if (x.isFinite()) x.coerceIn(0f, 1f) else 0.5f,
        if (y.isFinite()) y.coerceIn(0f, 1f) else 0.5f,
    )

    fun transform(imageWidth: Int, imageHeight: Int, frameWidth: Float, frameHeight: Float, zoomChange: Float, panX: Float, panY: Float): BannerFraming {
        if (frameWidth <= 0f || frameHeight <= 0f) return this
        val old = bounded()
        val next = old.copy(zoom = old.zoom * zoomChange).bounded()
        val scale = max(frameWidth / imageWidth, frameHeight / imageHeight)
        val ratio = next.zoom / old.zoom
        fun position(fraction: Float, image: Int, frame: Float, pan: Float): Float {
            val before = (image * scale * old.zoom - frame).coerceAtLeast(0f)
            val after = (image * scale * next.zoom - frame).coerceAtLeast(0f)
            return if (after < 0.5f) 0.5f else 0.5f - ((0.5f - fraction) * before * ratio + pan) / after
        }
        return next.copy(x = position(old.x, imageWidth, frameWidth, panX), y = position(old.y, imageHeight, frameHeight, panY)).bounded()
    }
}

internal fun bannerCrop(width: Int, height: Int, framing: BannerFraming = BannerFraming()): BannerCrop {
    require(width > 0 && height > 0)
    val frame = framing.bounded()
    val wide = width.toLong() > height.toLong() * 3
    val cropWidth = max(1, ((if (wide) height * 3 else width) / frame.zoom).roundToInt()).coerceAtMost(width)
    val cropHeight = max(1, ((if (wide) height.toFloat() else width / 3f) / frame.zoom).roundToInt()).coerceAtMost(height)
    return BannerCrop(
        x = ((width - cropWidth) * frame.x).roundToInt(),
        y = ((height - cropHeight) * frame.y).roundToInt(),
        width = cropWidth,
        height = cropHeight,
    )
}

internal data class BannerSize(val width: Int, val height: Int)

internal fun bannerDecodeSize(width: Int, height: Int, maxSide: Int = 2400): BannerSize {
    require(width > 0 && height > 0 && maxSide > 0)
    val scale = minOf(1.0, maxSide.toDouble() / max(width, height))
    return BannerSize(max(1, (width * scale).roundToInt()), max(1, (height * scale).roundToInt()))
}
