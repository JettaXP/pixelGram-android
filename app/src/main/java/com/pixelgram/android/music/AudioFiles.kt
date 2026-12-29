package com.pixelgram.android.music

import androidx.media3.common.MimeTypes
import org.drinkless.tdlib.TdApi

private val audioExtensions = setOf("opus", "mp3", "m4a", "ogg", "flac", "wav")
private val m4aTypes = setOf("audio/mp4", "audio/x-m4a", "audio/m4a", "application/x-m4a")

private fun audioType(name: String, mime: String): String {
    val type = mime.substringBefore(';').trim().lowercase()
    return if (name.trimEnd().endsWith(".m4a", true) || type in m4aTypes) MimeTypes.AUDIO_MP4 else type
}

internal fun TdApi.Audio.playbackMime(): String =
    audioType(fileName.orEmpty(), mimeType.orEmpty()).ifBlank { MimeTypes.AUDIO_MPEG }

internal fun TdApi.MessageContent.withAudioDocuments(): TdApi.MessageContent {
    if (this !is TdApi.MessageDocument) return this
    val name = document.fileName.orEmpty().trimEnd()
    val extension = name.substringAfterLast('.', "").lowercase()
    val type = audioType(name, document.mimeType.orEmpty())
    if (extension in setOf("icons", "lang") || (!type.startsWith("audio/") && extension !in audioExtensions)) return this
    val track = TdApi.Audio().apply {
        title = name.substringBeforeLast('.')
        performer = ""
        fileName = name
        mimeType = type
        audio = document.document
        albumCoverThumbnail = document.thumbnail
        albumCoverMinithumbnail = document.minithumbnail
        externalAlbumCovers = emptyArray()
    }
    return TdApi.MessageAudio(track, caption)
}
