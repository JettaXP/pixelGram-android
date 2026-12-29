package com.pixelgram.android.music

import android.app.Application
import android.net.Uri
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp4.Mp4Extractor
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Test

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class AudioFilesTest {
    private fun document(name: String, type: String) = TdApi.MessageDocument().apply {
        document = TdApi.Document().apply {
            fileName = name
            mimeType = type
            document = TdApi.File().apply { id = 42 }
        }
        caption = TdApi.FormattedText("Caption", emptyArray())
    }

    @Test fun m4aDocumentBecomesPlayableWithoutChangingTheMessage() {
        for (type in listOf("", "application/octet-stream", "video/mp4", "audio/x-m4a", "audio/mpeg")) {
            val message = document("Mix.01.M4A", type)
            val playable = message.withAudioDocuments() as TdApi.MessageAudio
            assertSame(message.caption, playable.caption)
            assertSame(message.document.document, playable.audio.audio)
            assertEquals("Mix.01", playable.audio.title)
            assertEquals("audio/mp4", playable.audio.playbackMime())
            assertEquals(type, message.document.mimeType)
        }
    }

    @Test fun nativeTrackKeepsMetadataAndRecognizesAliases() {
        val message = TdApi.MessageAudio().apply {
            audio = TdApi.Audio().apply { fileName = "recording"; mimeType = "Audio/X-M4A; codecs=mp4a.40.2" }
        }
        assertSame(message, message.withAudioDocuments())
        assertEquals("audio/mp4", message.audio.playbackMime())
        assertEquals("audio/mp4", (document("track", "application/x-m4a").withAudioDocuments() as TdApi.MessageAudio).audio.playbackMime())
    }

    @Test fun otherFormatsStayDistinct() {
        val video = document("video.mp4", "video/mp4")
        assertSame(video, video.withAudioDocuments())
        val icons = document("theme.icons", "audio/mp4")
        assertSame(icons, icons.withAudioDocuments())
        val mp3 = document("song.mp3", "audio/mpeg").withAudioDocuments() as TdApi.MessageAudio
        assertEquals("audio/mpeg", mp3.audio.playbackMime())
    }

    @Test fun media3RecognizesAacInM4aStreamWithoutFileExtension() {
        val audio = (document("silence.m4a", "application/octet-stream").withAudioDocuments() as TdApi.MessageAudio).audio
        val bytes = requireNotNull(javaClass.getResourceAsStream("/music/silence.m4a")).use { it.readBytes() }
        val candidates = DefaultExtractorsFactory().createExtractors(
            Uri.parse("tdfile://42"), mapOf("Content-Type" to listOf(audio.playbackMime())),
        )
        val extractor = candidates.filterIsInstance<Mp4Extractor>().single()
        val stream = bytes.inputStream()
        val input = DefaultExtractorInput(stream::read, 0L, bytes.size.toLong())
        try {
            assertTrue(extractor.sniff(input))
        } finally {
            candidates.forEach { it.release() }
        }
    }
}
