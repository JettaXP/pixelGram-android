package com.pixelgram.android

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore.Downloads
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.feature.chat.saveFileToDownloads
import com.pixelgram.android.feature.chat.saveVoice
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class VoiceDownloadTest {
    @get:Rule val temp = TemporaryFolder()

    private class TestDownloads(val file: File) : ContentProvider() {
        lateinit var metadata: ContentValues
        var publishedSize: Long? = null
        private val item = Uri.withAppendedPath(Downloads.EXTERNAL_CONTENT_URI, "1")

        override fun onCreate() = true
        override fun getType(uri: Uri) = "audio/ogg"
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?) = null
        override fun insert(uri: Uri, values: ContentValues?): Uri {
            assertEquals(Downloads.EXTERNAL_CONTENT_URI, uri)
            metadata = ContentValues(requireNotNull(values))
            assertEquals(1, metadata.getAsInteger(Downloads.IS_PENDING).toInt())
            return item
        }
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            assertEquals(item, uri)
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
        }
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int {
            assertEquals(item, uri)
            assertEquals(0, requireNotNull(values).getAsInteger(Downloads.IS_PENDING).toInt())
            publishedSize = file.length()
            return 1
        }
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int {
            assertEquals(item, uri)
            return if (file.delete()) 1 else 0
        }
    }

    private fun downloads(context: Application) = TestDownloads(temp.newFile()).apply {
        attachInfo(context, ProviderInfo().apply { authority = "media" })
        ShadowContentResolver.registerProviderInternal("media", this)
    }

    @Test fun publishesDownloadedVoiceOnlyAfterCopy() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val downloads = downloads(context)
        val source = temp.newFile().apply { writeBytes("OggS".toByteArray() + ByteArray(19000) { it.toByte() }) }
        val note = TdApi.VoiceNote().apply {
            mimeType = "audio/ogg; codecs=opus"
            voice = TdApi.File().apply { id = 6; local = TdApi.LocalFile().apply { path = "" } }
        }
        val graph = AppGraph(context, offline = true)
        try {
            graph.td.offlineReply = { request ->
                if (request is TdApi.DownloadFile && request.fileId == 6 && request.synchronous) {
                    TdApi.File().apply { local = TdApi.LocalFile().apply { path = source.path; isDownloadingCompleted = true } }
                } else null
            }
            assertTrue(saveVoice(context, graph, note, 1, 2))
            val values = downloads.metadata
            assertEquals("voice-1-2.ogg", values.getAsString(Downloads.DISPLAY_NAME))
            assertEquals("audio/ogg", values.getAsString(Downloads.MIME_TYPE))
            assertEquals("${Environment.DIRECTORY_DOWNLOADS}/pixelGram", values.getAsString(Downloads.RELATIVE_PATH))
            assertEquals(source.length(), downloads.publishedSize)
            assertArrayEquals(source.readBytes(), downloads.file.readBytes())
        } finally {
            graph.scope.cancel()
        }
    }

    @Test fun failedCopyRemovesPartialDownload() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val downloads = downloads(context)
        assertFalse(saveFileToDownloads(context, File(temp.root, "missing"), "voice.ogg", "audio/ogg"))
        assertFalse(downloads.file.exists())
        assertNull(downloads.publishedSize)
    }

    @Config(sdk = [28])
    @Test fun legacyDownloadPreservesExistingRecording() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val source = temp.newFile().apply { writeText("recording") }
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "pixelGram")
        dir.mkdirs()
        val original = File(dir, "voice.ogg").apply { writeText("existing") }
        assertTrue(saveFileToDownloads(context, source, original.name, "audio/ogg"))
        assertEquals("existing", original.readText())
        assertEquals("recording", File(dir, "voice (1).ogg").readText())
    }
}
