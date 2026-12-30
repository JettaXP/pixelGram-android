package com.pixelgram.android.feature.chat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Movie
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.SystemClock
import java.io.File
import kotlin.math.roundToInt
import org.drinkless.tdlib.TdApi

private const val GifFps = 25

@Suppress("DEPRECATION")
internal fun encodeKeyboardGif(source: File): KeyboardMedia {
    val movie = requireNotNull(Movie.decodeFile(source.path))
    val duration = movie.duration().coerceAtLeast(100)
    val scale = minOf(1f, 480f / maxOf(movie.width(), movie.height()))
    fun dimension(value: Int) = (value * scale / 16).roundToInt().coerceAtLeast(2) * 16
    val width = dimension(movie.width())
    val height = dimension(movie.height())
    val output = File(source.parentFile, "${source.nameWithoutExtension}.mp4")
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap).apply { scale(width.toFloat() / movie.width(), height.toFloat() / movie.height()) }
    val pixels = IntArray(width * height)
    val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    try {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 1200000)
            setInteger(MediaFormat.KEY_FRAME_RATE, GifFps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val muxer = MediaMuxer(output.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val info = MediaCodec.BufferInfo()
            var track = -1
            var frame = 0L
            var ended = false
            var lastProgress = SystemClock.elapsedRealtime()
            while (true) {
                check(SystemClock.elapsedRealtime() - lastProgress < 10000)
                val index = if (ended) -1 else codec.dequeueInputBuffer(5000)
                if (index >= 0) {
                    val time = frame * 1000000 / GifFps
                    if (time >= duration * 1000L) {
                        codec.queueInputBuffer(index, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        ended = true
                    } else {
                        bitmap.eraseColor(Color.BLACK)
                        movie.setTime((time / 1000).toInt())
                        movie.draw(canvas, 0f, 0f)
                        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
                        fillYuv(requireNotNull(codec.getInputImage(index)), pixels, width, height)
                        codec.queueInputBuffer(index, 0, width * height * 3 / 2, time, 0)
                        frame++
                    }
                    lastProgress = SystemClock.elapsedRealtime()
                }
                val out = codec.dequeueOutputBuffer(info, if (index < 0) 5000 else 0)
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                } else if (out >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        muxer.writeSampleData(track, requireNotNull(codec.getOutputBuffer(out)), info)
                    }
                    codec.releaseOutputBuffer(out, false)
                    lastProgress = SystemClock.elapsedRealtime()
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            muxer.stop()
        } finally {
            muxer.release()
        }
    } catch (failure: Exception) {
        output.delete()
        throw failure
    } finally {
        codec.release()
        bitmap.recycle()
    }
    val animation = TdApi.InputAnimation().apply {
        animation = TdApi.InputFileLocal(output.path)
        this.width = width
        this.height = height
        this.duration = (duration / 1000).coerceAtLeast(1)
        addedStickerFileIds = IntArray(0)
    }
    return KeyboardMedia(output, TdApi.InputMessageAnimation(animation, TdApi.FormattedText("", emptyArray()), false, false))
}

private fun fillYuv(image: Image, pixels: IntArray, width: Int, height: Int) {
    val planes = image.planes
    val buffers = planes.map { it.buffer }
    val rows = planes.map { it.rowStride }.toIntArray()
    val strides = planes.map { it.pixelStride }.toIntArray()
    for (y in 0 until height) {
        for (x in 0 until width) {
            val pixel = pixels[y * width + x]
            val r = Color.red(pixel)
            val g = Color.green(pixel)
            val b = Color.blue(pixel)
            buffers[0].put(y * rows[0] + x * strides[0], (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).toByte())
            if (x % 2 == 0 && y % 2 == 0) {
                buffers[1].put(y / 2 * rows[1] + x / 2 * strides[1], (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).toByte())
                buffers[2].put(y / 2 * rows[2] + x / 2 * strides[2], (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).toByte())
            }
        }
    }
}
