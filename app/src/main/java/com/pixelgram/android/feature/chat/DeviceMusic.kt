package com.pixelgram.android.feature.chat

import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.MediaStore.Audio.Media
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

internal data class DeviceTrack(val uri: Uri, val title: String, val artist: String, val duration: Int)

internal object DeviceMusic {
    private val collection = Media.EXTERNAL_CONTENT_URI
    private var memory: Pair<String, List<DeviceTrack>>? = null

    fun observe(context: Context) = callbackFlow {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) { trySend(true) }
        }
        context.contentResolver.registerContentObserver(collection, true, observer)
        trySend(false)
        awaitClose { context.contentResolver.unregisterContentObserver(observer) }
    }.conflate().map { changed -> load(context, changed) }.flowOn(Dispatchers.IO)

    @Synchronized
    private fun load(context: Context, changed: Boolean): List<DeviceTrack> {
        val revision = if (Build.VERSION.SDK_INT >= 30) runCatching {
            MediaStore.getExternalVolumeNames(context).sorted().joinToString {
                "$it/${MediaStore.getVersion(context, it)}/${MediaStore.getGeneration(context, it)}"
            }.takeIf { it.isNotBlank() }
        }.getOrNull() else null
        val cache = File(context.cacheDir, "device-music-v1")
        if (revision != null && !changed) {
            memory?.takeIf { it.first == revision }?.let { return it.second }
            val saved = runCatching {
                DataInputStream(cache.inputStream().buffered()).use { input ->
                    if (input.readUTF() != revision) return@use null
                    List(input.readInt()) { DeviceTrack(Uri.parse(input.readUTF()), input.readUTF(), input.readUTF(), input.readInt()) }
                }
            }.getOrNull()
            if (saved != null) {
                memory = revision to saved
                return saved
            }
        }
        val fields = arrayOf(Media._ID, Media.TITLE, Media.ARTIST, Media.DURATION, Media.DISPLAY_NAME)
        val tracks = buildList {
            context.contentResolver.query(collection, fields, "${Media.IS_MUSIC} != 0", null, "${Media.TITLE} COLLATE NOCASE ASC")?.use { cursor ->
                while (cursor.moveToNext()) {
                    val title = cursor.getString(1).orEmpty().ifBlank { cursor.getString(4).orEmpty() }
                    val artist = cursor.getString(2).orEmpty().takeUnless { it == MediaStore.UNKNOWN_STRING }.orEmpty()
                    add(DeviceTrack(ContentUris.withAppendedId(collection, cursor.getLong(0)), title, artist, (cursor.getLong(3) / 1000).toInt()))
                }
            } ?: error("MediaStore")
        }
        if (revision != null) {
            memory = revision to tracks
            runCatching {
                DataOutputStream(cache.outputStream().buffered()).use { output ->
                    output.writeUTF(revision)
                    output.writeInt(tracks.size)
                    tracks.forEach { track ->
                        output.writeUTF(track.uri.toString())
                        output.writeUTF(track.title)
                        output.writeUTF(track.artist)
                        output.writeInt(track.duration)
                    }
                }
            }.onFailure { cache.delete() }
        }
        return tracks
    }
}
