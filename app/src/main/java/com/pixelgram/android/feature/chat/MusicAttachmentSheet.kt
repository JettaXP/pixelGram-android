package com.pixelgram.android.feature.chat

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.pixelgram.android.LocalGraph
import com.pixelgram.android.R
import com.pixelgram.android.music.toInput
import com.pixelgram.android.ui.components.MarqueeText
import com.pixelgram.android.ui.components.Notice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi

private data class Song(val title: String, val artist: String, val seconds: Int, val uri: Uri? = null, val remote: TdApi.Audio? = null) {
    val key = uri?.toString() ?: "profile-${remote!!.audio.id}"

    fun matches(query: String) = title.contains(query, true) || artist.contains(query, true)

    suspend fun input(context: Context): TdApi.InputMessageAudio {
        val audio = remote?.toInput() ?: TdApi.InputAudio().also {
            val file = cacheAttachment(context, requireNotNull(uri))
            it.audio = TdApi.InputFileLocal(file.absolutePath)
            it.title = title
            it.performer = artist
            it.duration = seconds
        }
        return TdApi.InputMessageAudio(audio, TdApi.FormattedText("", emptyArray()))
    }
}

private fun pickedSong(context: Context, uri: Uri): Song {
    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }.orEmpty()
    val reader = MediaMetadataRetriever()
    try {
        reader.setDataSource(context, uri)
        val title = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty().ifBlank { name }
        val artist = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty()
        val ms = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        return Song(title, artist, (ms / 1000).toInt(), uri)
    } finally { reader.release() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicAttachmentSheet(controller: ChatController, dismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        MusicAttachmentContent(controller, dismiss)
    }
}

@Composable
internal fun MusicAttachmentContent(controller: ChatController, dismiss: () -> Unit) {
    val context = LocalContext.current
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val error = stringResource(R.string.pg_error)
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    fun allowed() = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    var access by remember { mutableStateOf(allowed()) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { access = it }
    var requested by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!access && !requested) {
            requested = true
            request.launch(permission)
        }
    }
    LifecycleResumeEffect(context) {
        access = allowed()
        onPauseOrDispose { }
    }
    var local by remember(access) { mutableStateOf<List<Song>?>(null) }
    var localError by remember(access) { mutableStateOf(false) }
    LaunchedEffect(access) {
        if (access) DeviceMusic.observe(context.applicationContext)
            .catch { localError = true }
            .collect { list -> local = list.map { Song(it.title, it.artist, it.duration, it.uri) } }
    }
    var profile by remember(graph) { mutableStateOf(emptyList<Song>()) }
    var retry by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(graph, retry) {
        loading = true
        failed = false
        try {
            val me = graph.store.snapshot.value.meId.takeIf { it != 0L } ?: graph.td.send(TdApi.GetMe()).id
            var offset = 0
            val tracks = mutableListOf<Song>()
            do {
                val page = graph.td.send(TdApi.GetUserProfileAudios(me, offset, 100))
                if (page.audios.isEmpty()) break
                tracks += page.audios.map { Song(it.title.ifBlank { it.fileName }, it.performer, it.duration, remote = it) }
                profile = tracks.toList()
                offset += page.audios.size
            } while (offset < page.totalCount)
        } catch (_: com.pixelgram.android.td.TdException) { failed = true }
        finally { loading = false }
    }
    var query by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Song?>(null) }
    var picked by remember { mutableStateOf<Song?>(null) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                picked = withContext(Dispatchers.IO) { pickedSong(context, uri) }
                selected = picked
                query = ""
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Notice.show(error)
            }
        }
    }
    var preview by remember { mutableStateOf<Song?>(null) }
    DisposableEffect(preview) {
        val song = preview
        val player = if (song == null) null else {
            VoicePlayer.pause()
            if (graph.music.state.value.playing) graph.music.toggle()
            val exo = if (song.remote != null) streamingPlayer(context, graph, song.remote.audio.id)
            else ExoPlayer.Builder(context).build().apply {
                setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, true)
                setMediaItem(MediaItem.fromUri(requireNotNull(song.uri)))
                prepare()
                play()
            }
            exo.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) preview = null }
                override fun onPlayerError(e: PlaybackException) { preview = null; Notice.show(error) }
            })
            exo
        }
        onDispose { player?.release() }
    }
    LaunchedEffect(local) {
        if (selected?.uri != null && selected != picked && local?.none { it.key == selected?.key } == true) selected = null
    }
    val device = remember(local, query) { local.orEmpty().filter { it.matches(query.trim()) } }
    val saved = remember(profile, query) { profile.filter { it.matches(query.trim()) } }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(query, picked) { list.scrollToItem(0) }
    var sending by remember { mutableStateOf(false) }
    val select: (Song) -> Unit = { selected = if (selected?.key == it.key) null else it }
    val listen: (Song) -> Unit = { preview = if (preview?.key == it.key) null else it }
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).imePadding()) {
        OutlinedTextField(query, { query = it; selected = null }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, null) }, placeholder = { Text(stringResource(R.string.music_search)) })
        LazyColumn(state = list, modifier = Modifier.weight(1f)) {
            item {
                TextButton({ files.launch(arrayOf("audio/*")) }, Modifier.padding(start = 8.dp)) {
                    Icon(Icons.Rounded.FolderOpen, null)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.music_files))
                }
            }
            picked?.let { song -> item { SongRow(song, selected, preview, select, listen) } }
            if (!access) item {
                TextButton({ request.launch(permission) }, Modifier.padding(start = 8.dp)) { Text(stringResource(R.string.music_access)) }
            } else if (localError) item { Text(error, Modifier.padding(16.dp)) }
            else if (local == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            else if (device.isNotEmpty()) {
                item { MusicHeader(R.string.music_device) }
                items(if (expanded || query.isNotBlank()) device else device.take(10), key = { it.key }) { song ->
                    SongRow(song, selected, preview, select, listen)
                }
                if (!expanded && query.isBlank() && device.size > 10) item {
                    TextButton({ expanded = true }, Modifier.padding(start = 8.dp)) { Text(stringResource(R.string.music_all)) }
                }
            }
            item { MusicHeader(R.string.profile_music) }
            items(saved, key = { it.key }) { song -> SongRow(song, selected, preview, select, listen) }
            if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            else if (failed) item { TextButton({ retry++ }) { Text(stringResource(R.string.username_details_retry)) } }
            else if (saved.isEmpty()) item { Text(stringResource(R.string.search_nothing), Modifier.padding(16.dp)) }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End)) {
            OutlinedButton(dismiss) { Text(stringResource(R.string.action_cancel)) }
            Button(enabled = selected != null && !sending, onClick = {
                val song = selected ?: return@Button
                sending = true
                scope.launch {
                    try {
                        controller.sendContent(song.input(context))
                        dismiss()
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        Notice.show(error)
                    } finally { sending = false }
                }
            }) { Text(stringResource(R.string.action_send)) }
        }
    }
}

@Composable
private fun MusicHeader(label: Int) {
    Text(stringResource(label), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun SongRow(song: Song, selected: Song?, preview: Song?, select: (Song) -> Unit, listen: (Song) -> Unit) {
    val playing = preview?.key == song.key
    ListItem(
        modifier = Modifier.clickable { select(song) },
        headlineContent = { MarqueeText(song.title) },
        supportingContent = { MarqueeText(listOf(song.artist, duration(song.seconds)).filter { it.isNotBlank() }.joinToString(" · ")) },
        leadingContent = {
            FilledIconButton({ listen(song) }) {
                Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, stringResource(if (playing) R.string.player_pause else R.string.player_play))
            }
        },
        trailingContent = { RadioButton(selected = selected?.key == song.key, onClick = null) },
    )
}
