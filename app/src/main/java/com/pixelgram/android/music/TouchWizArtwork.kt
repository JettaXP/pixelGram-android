package com.pixelgram.android.music

import android.media.MediaMetadataRetriever
import androidx.compose.runtime.collectAsState
import com.pixelgram.android.LocalGraph
import com.pixelgram.android.R
import com.pixelgram.android.ui.theme.LocalAppearance
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.drinkless.tdlib.TdApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private val albums = object : LinkedHashMap<String, String>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) = size > 256
}

@Composable
private fun rememberArtworkIndex(audio: TdApi.Audio, path: String?): Int {
    val album by androidx.compose.runtime.key(path) {
        produceState(synchronized(albums) { albums[path] }, path) {
            if (path == null || value != null) return@produceState
            val name = withContext(Dispatchers.IO) {
                val file = File(path)
                if (!file.isFile) return@withContext null
                runCatching { readAlbum(file).orEmpty() }.getOrNull()
            } ?: return@produceState
            synchronized(albums) { albums[path] = name }
            value = name
        }
    }
    return remember(album, audio.title, audio.fileName) { touchWizIndex(album, audio.title, audio.fileName) }
}

private fun readAlbum(file: File): String? {
    val reader = MediaMetadataRetriever()
    try {
        file.inputStream().use { reader.setDataSource(it.fd) }
        return reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
    } finally {
        reader.release()
    }
}

private val covers = intArrayOf(
    R.drawable.music_player_thumb_01,
    R.drawable.music_player_thumb_02,
    R.drawable.music_player_thumb_03,
    R.drawable.music_player_thumb_04,
    R.drawable.music_player_thumb_05,
    R.drawable.music_player_thumb_06,
    R.drawable.music_player_thumb_07,
    R.drawable.music_player_thumb_08
)
private val thumbnails = intArrayOf(
    R.drawable.music_play_grid_thumb_01,
    R.drawable.music_play_grid_thumb_02,
    R.drawable.music_play_grid_thumb_03,
    R.drawable.music_play_grid_thumb_04,
    R.drawable.music_play_grid_thumb_05,
    R.drawable.music_play_grid_thumb_06,
    R.drawable.music_play_grid_thumb_07,
    R.drawable.music_play_grid_thumb_08
)

@Composable
internal fun touchWizArtwork(audio: TdApi.Audio?, large: Boolean = false): Int? {
    if (audio == null || !LocalAppearance.current.touchWizArtworks) return null
    val store = LocalGraph.current.store
    val file = audio.audio
    val path = androidx.compose.runtime.key(store, file.id) {
        val updates = remember { store.snapshot.map { it.files[file.id] }.distinctUntilChanged() }
        val downloaded by updates.collectAsState(store.snapshot.value.files[file.id])
        downloaded ?: file.local?.takeIf { it.isDownloadingCompleted }?.path
    }
    val index = rememberArtworkIndex(audio, path)
    return if (large) covers[index] else thumbnails[index]
}
