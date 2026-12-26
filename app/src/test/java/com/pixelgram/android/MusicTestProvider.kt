package com.pixelgram.android

import android.content.ContentProvider
import android.content.ContentValues
import android.database.MatrixCursor
import android.net.Uri

internal class MusicTestProvider : ContentProvider() {
    @Volatile var added = false

    override fun onCreate() = true
    override fun getType(uri: Uri) = "audio/mpeg"
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?) =
        MatrixCursor(requireNotNull(projection)).apply {
            if (added) addRow(arrayOf<Any>(12L, "Horizon", "Lightfield", 192000L, "Horizon.mp3"))
            addRow(arrayOf<Any>(11L, "Morning", "Waves", 207000L, "Morning.mp3"))
        }
}
