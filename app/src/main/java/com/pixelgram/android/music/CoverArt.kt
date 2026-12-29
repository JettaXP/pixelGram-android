package com.pixelgram.android.music

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

internal fun artworkQuery(audio: TdApi.Audio?): Pair<String, String>? {
    if (audio == null || audio.albumCoverThumbnail != null || audio.albumCoverMinithumbnail != null ||
        !audio.externalAlbumCovers.isNullOrEmpty()) return null
    val artist = audio.performer.orEmpty().trim()
    val title = audio.title.orEmpty().trim()
    return if (artist.isBlank() || title.isBlank()) null else artist to title
}

internal fun matchingArtwork(body: String, artist: String, title: String): String? {
    val songs = org.json.JSONObject(body).optJSONArray("results") ?: return null
    for (index in 0 until songs.length()) {
        val song = songs.optJSONObject(index) ?: continue
        if (!artist.equals(song.optString("artistName").trim(), true) ||
            !title.equals(song.optString("trackName").trim(), true)) continue
        val url = song.optString("artworkUrl100")
        val uri = runCatching { URI(url) }.getOrNull() ?: continue
        if (uri.scheme == "https" && uri.host?.endsWith(".mzstatic.com") == true) return url
    }
    return null
}

class CoverArt(context: Context) {
    private val dir = File(context.cacheDir, "covers").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val requested = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val foundFlow = MutableStateFlow<Map<String, String>>(emptyMap())
    val found: StateFlow<Map<String, String>> = foundFlow.asStateFlow()

    @androidx.compose.runtime.Composable
    fun key(audio: TdApi.Audio?): String? =
        if (com.pixelgram.android.ui.theme.LocalAppearance.current.searchArtwork) request(audio) else null

    internal fun request(audio: TdApi.Audio?): String? {
        val (artist, title) = artworkQuery(audio) ?: return null
        val key = "${artist.length}:$artist$title".lowercase()
        if (key !in foundFlow.value && requested.add(key)) {
            scope.launch { fetch(key, artist, title)?.let { path -> foundFlow.update { it + (key to path) } } }
        }
        return key
    }

    private fun fetch(key: String, artist: String, title: String): String? = runCatching {
        val file = File(dir, "match-" + java.util.UUID.nameUUIDFromBytes(key.toByteArray()) + ".jpg")
        if (file.length() > 0) return file.absolutePath
        val term = URLEncoder.encode("$artist $title".trim(), "UTF-8")
        val body = get("https://itunes.apple.com/search?term=$term&entity=song&limit=5")?.let { String(it) } ?: return null
        val art = matchingArtwork(body, artist, title) ?: return null
        val image = get(art.replace("100x100bb", "600x600bb")) ?: return null
        file.writeBytes(image)
        file.absolutePath
    }.onFailure { requested.remove(key) }.getOrNull()

    private fun get(url: String): ByteArray? {
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 8_000
        connection.readTimeout = 12_000
        return try {
            val code = connection.responseCode
            if (code >= 500 || code == 429) throw java.io.IOException("HTTP $code")
            if (code != 200) null else connection.inputStream.use { it.readBytes() }.takeIf { it.isNotEmpty() }
        } finally {
            connection.disconnect()
        }
    }
}
