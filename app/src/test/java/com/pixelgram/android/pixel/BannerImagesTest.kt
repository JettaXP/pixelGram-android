package com.pixelgram.android.pixel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.exifinterface.media.ExifInterface as AndroidxExifInterface
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BannerImagesTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Test fun sliderMovesAcrossTheExcessAxisAndClampsInvalidPositions() {
        assertEquals(BannerCrop(0, 0, 600, 200), bannerCrop(600, 1200, BannerFraming(y = 0f)))
        assertEquals(BannerCrop(0, 500, 600, 200), bannerCrop(600, 1200))
        assertEquals(BannerCrop(0, 1000, 600, 200), bannerCrop(600, 1200, BannerFraming(y = 1f)))
        assertEquals(BannerCrop(0, 0, 600, 200), bannerCrop(1200, 200, BannerFraming(x = 0f)))
        assertEquals(BannerCrop(300, 0, 600, 200), bannerCrop(1200, 200))
        assertEquals(BannerCrop(600, 0, 600, 200), bannerCrop(1200, 200, BannerFraming(x = 1f)))
        assertEquals(bannerCrop(600, 1200, BannerFraming(y = 0f)), bannerCrop(600, 1200, BannerFraming(y = -2f)))
        assertEquals(bannerCrop(600, 1200, BannerFraming(y = 1f)), bannerCrop(600, 1200, BannerFraming(y = 4f)))
        assertEquals(bannerCrop(600, 1200), bannerCrop(600, 1200, BannerFraming(y = Float.NaN)))
        assertEquals(BannerCrop(0, 0, 1, 1), bannerCrop(1, 1))
    }

    @Test fun decodeBoundsLimitMemoryWithoutStretchingTheImage() {
        assertEquals(BannerSize(2400, 1200), bannerDecodeSize(12000, 6000))
        assertEquals(BannerSize(1200, 2400), bannerDecodeSize(6000, 12000))
        assertEquals(BannerSize(180, 60), bannerDecodeSize(180, 60))
        assertEquals(BannerSize(2400, 1), bannerDecodeSize(Int.MAX_VALUE, 1))
        assertTrue(runCatching { bannerDecodeSize(-1, 100) }.isFailure)
    }

    @Test fun highDetailImageBecomesAValidJpegBelowTheByteLimit() = runBlocking {
        val random = Random(37)
        val pixels = IntArray(1500 * 500) { Color.rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256)) }
        val image = Bitmap.createBitmap(pixels, 1500, 500, Bitmap.Config.ARGB_8888)
        val result = BannerImages.prepare(context, image)
        try {
            assertFalse(image.isRecycled)
            assertTrue(result.length() in 1 until BannerImages.MaxBytes.toLong())
            assertEquals(0xff, result.inputStream().use { it.read() })
            val decoded = requireNotNull(BitmapFactory.decodeFile(result.path))
            try {
                assertEquals(1500, decoded.width)
                assertEquals(500, decoded.height)
            } finally {
                decoded.recycle()
            }
        } finally {
            result.delete()
            image.recycle()
        }
    }

    @Test fun preparedPixelsMatchBothEndsOfThePortraitAndWidePreview() = runBlocking {
        for ((width, height) in listOf(600 to 1200, 1200 to 200)) {
            val portrait = height > width
            val image = Bitmap.createBitmap(IntArray(width * height) { index ->
                if ((if (portrait) index / width else index % width) < (if (portrait) height else width) / 2) Color.RED else Color.BLUE
            }, width, height, Bitmap.Config.ARGB_8888)
            try {
                for ((position, expected) in listOf(0f to Color.RED, 1f to Color.BLUE)) {
                    val result = BannerImages.prepare(context, image, if (portrait) BannerFraming(y = position) else BannerFraming(x = position))
                    try {
                        val decoded = requireNotNull(BitmapFactory.decodeFile(result.path))
                        assertColor(expected, decoded.getPixel(750, 250))
                        decoded.recycle()
                    } finally {
                        result.delete()
                    }
                }
            } finally {
                image.recycle()
            }
        }
    }

    @Test fun zoomedExportKeepsTheChosenRegionAndFitRestoresTheWholeWidth() = runBlocking {
        val image = Bitmap.createBitmap(IntArray(900 * 600) { index ->
            val x = index % 900
            val y = index / 900
            if (x < 450) { if (y < 300) Color.RED else Color.GREEN } else { if (y < 300) Color.BLUE else Color.YELLOW }
        }, 900, 600, Bitmap.Config.ARGB_8888)
        try {
            for ((frame, color) in listOf(BannerFraming(3f, 0f, 0f) to Color.RED, BannerFraming(3f, 1f, 1f) to Color.YELLOW)) {
                val crop = bannerCrop(image.width, image.height, frame)
                assertEquals(300, crop.width)
                assertEquals(100, crop.height)
                val result = BannerImages.prepare(context, image, frame)
                try {
                    val decoded = requireNotNull(BitmapFactory.decodeFile(result.path))
                    assertColor(color, decoded.getPixel(750, 250))
                    decoded.recycle()
                } finally { result.delete() }
            }
            assertEquals(900, bannerCrop(900, 600, BannerFraming(0.1f)).width)
            assertEquals(BannerFraming(), BannerFraming(Float.NaN, Float.NaN, Float.NaN).bounded())
        } finally { image.recycle() }
    }

    @Test
    @Config(sdk = [26])
    fun imageLoadUsesExifRotationAndMirroring() = runBlocking {
        val colors = listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW)
        val image = Bitmap.createBitmap(IntArray(120 * 60) { index ->
            colors[(if (index / 120 >= 30) 2 else 0) + if (index % 120 >= 60) 1 else 0]
        }, 120, 60, Bitmap.Config.ARGB_8888)
        val source = File.createTempFile("banner-exif-test-", ".jpg", context.cacheDir)
        try {
            source.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 100, it) }
            val expectedCorners = listOf(Color.RED, Color.GREEN, Color.YELLOW, Color.BLUE, Color.RED, Color.BLUE, Color.YELLOW, Color.GREEN)
            for (orientation in 1..8) {
                source.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 100, it) }
                AndroidxExifInterface(source.path).apply {
                    setAttribute(AndroidxExifInterface.TAG_ORIENTATION, orientation.toString())
                    saveAttributes()
                }
                val detected = AndroidxExifInterface(source.path).getAttributeInt(AndroidxExifInterface.TAG_ORIENTATION, -1)
                assertEquals(orientation, detected)
                val loaded = BannerImages.load(context, Uri.fromFile(source))
                try {
                    assertEquals(if (orientation >= 5) 60 else 120, loaded.width)
                    assertEquals(if (orientation >= 5) 120 else 60, loaded.height)
                    assertNotEquals(Bitmap.Config.HARDWARE, loaded.config)
                    assertColor(expectedCorners[orientation - 1], loaded.getPixel(loaded.width / 4, loaded.height / 4))
                } finally {
                    loaded.recycle()
                }
            }
        } finally {
            source.delete()
            image.recycle()
        }
    }

    @Test fun emptyAndBrokenImagesFailWithoutLeavingSourceFiles() = runBlocking {
        val source = File.createTempFile("banner-invalid-test-", ".jpg", context.cacheDir)
        try {
            for (bytes in listOf(byteArrayOf(), "not an image".toByteArray())) {
                source.writeBytes(bytes)
                assertTrue(runCatching { BannerImages.load(context, Uri.fromFile(source)) }.isFailure)
                assertTrue(context.cacheDir.listFiles { file -> file.name.startsWith("banner-source-") }.orEmpty().isEmpty())
            }
        } finally {
            source.delete()
        }
    }

    private fun assertColor(expected: Int, actual: Int) {
        assertEquals(Color.red(expected).toDouble(), Color.red(actual).toDouble(), 25.0)
        assertEquals(Color.green(expected).toDouble(), Color.green(actual).toDouble(), 25.0)
        assertEquals(Color.blue(expected).toDouble(), Color.blue(actual).toDouble(), 25.0)
    }

}
