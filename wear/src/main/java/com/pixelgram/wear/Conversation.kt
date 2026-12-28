package com.pixelgram.wear

import android.net.Uri
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.*
import coil.compose.AsyncImage
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.drinkless.tdlib.TdApi as T
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

@Composable
internal fun Conversation(bot: WatchTelegram, room: Room, reply: String, compose: () -> Unit,
                          clear: () -> Unit, comments: (Room) -> Unit) {
    val scope = rememberCoroutineScope()
    var messages by remember(room) { mutableStateOf(emptyList<T.Message>()) }
    var reload by remember { mutableIntStateOf(0) }
    var older by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var awaitingText by remember(room) { mutableStateOf(false) }
    fun write() {
        awaitingText = true
        compose()
    }
    val state = rememberScalingLazyListState(initialCenterItemIndex = 1)
    fun merge(page: List<T.Message>) {
        messages = (page + messages).distinctBy { it.id }.sortedByDescending { it.id }
    }
    suspend fun refresh() {
        val page = bot.history(room)
        messages = page + messages.filter { it.id < (page.lastOrNull()?.id ?: 0L) }
        if (messages.size in 1..4) merge(bot.history(room, messages.last().id))
    }
    LaunchedEffect(room, reload) {
        bot.attempt {
            bot.send(T.OpenChat(room.id))
            refresh()
        }
        try {
            bot.changes.filter { it == room.id }.conflate().collect {
                delay(250)
                bot.attempt { refresh() }
            }
        } finally {
            withContext(NonCancellable) { withTimeoutOrNull(1000) { runCatching { bot.send(T.CloseChat(room.id)) } } }
        }
    }
    fun submit(body: String) {
        if (body.isBlank()) return
        awaitingText = false
        scope.launch {
            bot.attempt {
                bot.post(room, body)
                state.scrollToItem(0)
            }
        }
    }
    LaunchedEffect(reply) {
        if (awaitingText && reply.isNotBlank()) { clear(); submit(reply) }
    }
    val groups = remember(messages) { albums(messages) }
    Box(Modifier.fillMaxSize().pointerInput(room) {
        if (!room.writable) return@pointerInput
        var distance = 0f
        detectHorizontalDragGestures(onDragStart = { distance = 0f },
            onDragEnd = { if (distance < -size.width * .2f) write() }) { change, dx ->
            distance += dx
            if (distance < 0) change.consume()
        }
    }) {
        Page(state, reverse = true) {
            if (room.writable) item { Spacer(Modifier.height(46.dp)) }
            else item { ChildButton(onClick = { reload++ }, label = { Text("Refresh") }) }
            if (bot.error.isNotEmpty()) item { Action(bot.error + " · Retry") { reload++ } }
            if (groups.isEmpty()) item { Text("No messages yet") }
            items(groups.size, key = { groups[it].first().id }) { index ->
                val group = groups[index].asReversed()
                val message = group.first()
                val post = group.firstOrNull { it.isChannelPost && it.interactionInfo?.replyInfo != null }
                val colors = MaterialTheme.colorScheme
                val container = if (message.isOutgoing) colors.primaryContainer else colors.surfaceContainer
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(container).padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val sender = message.senderId
                    if (!message.isOutgoing && !message.isChannelPost && sender is T.MessageSenderUser && room.id < 0) {
                        val name by produceState("", sender.userId) {
                            value = runCatching { bot.send(T.GetUser(sender.userId)).firstName }.getOrDefault("")
                        }
                        if (name.isNotBlank()) Text(name, color = colors.primary, style = MaterialTheme.typography.labelSmall)
                    }
                    val media = group.filter { it.content is T.MessagePhoto || it.content is T.MessageVideo }
                    if (media.isNotEmpty()) {
                        for (row in media.chunked(if (media.size == 1) 1 else 2)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                for (entry in row) Box(Modifier.weight(1f)) { Media(bot, entry.content) }
                            }
                        }
                        group.mapNotNull { when (val c = it.content) {
                            is T.MessagePhoto -> c.caption?.text
                            is T.MessageVideo -> c.caption?.text
                            else -> null
                        } }.filter(String::isNotBlank).distinct().forEach { Text(it) }
                    } else when (val content = message.content) {
                        is T.MessageVoiceNote -> {
                            Playback(bot, content.voiceNote.voice, false, content.voiceNote.duration)
                            content.caption?.text?.takeIf(String::isNotBlank)?.let { Text(it) }
                        }
                        is T.MessagePoll -> Poll(bot, message, content.poll) { reload++ }
                        is T.MessageText -> Text(content.text.text)
                        else -> Text(summary(content), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                    }
                    if (bot.prefs.getBoolean("time", true)) Text(
                        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.date * 1000L)),
                        style = MaterialTheme.typography.labelSmall)
                    if (post != null && room.thread == 0L) Action("Comments · ${post.interactionInfo?.replyInfo?.replyCount ?: 0}") {
                        scope.launch { bot.attempt {
                            val info = bot.send(T.GetMessageThread(room.id, post.id))
                            comments(Room(info.chatId, "Comments", thread = info.messageThreadId))
                        } }
                    }
                }
            }
            if (older && messages.isNotEmpty()) item {
                Action(if (loading) "Loading…" else "Earlier messages") {
                    if (!loading) scope.launch {
                        loading = true
                        bot.attempt {
                            val page = bot.history(room, messages.last().id)
                            older = page.isNotEmpty()
                            merge(page)
                        }
                        loading = false
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.TopCenter).padding(top = 24.dp).fillMaxWidth(.62f)
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(18.dp))
            .padding(horizontal = 9.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
            Text(room.title, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        if (room.writable) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp)) {
            ReplyControls(bot, room, ::write)
        }
    }
}

@Composable
private fun Poll(bot: WatchTelegram, message: T.Message, poll: T.Poll, reload: () -> Unit) {
    Text(poll.question.text)
    val scope = rememberCoroutineScope()
    val voted = poll.options.any { it.isChosen }
    var selected by remember(poll) { mutableStateOf(poll.options.indices.filter { poll.options[it].isChosen }) }
    val canVote = !poll.isClosed && (!voted || poll.allowsRevoting) && poll.voteRestrictionReason == null
    for ((i, option) in poll.options.withIndex()) {
        val text = (if (i in selected) "✓ " else "") + option.text.text +
            if (poll.canSeeResults) " · ${option.votePercentage}%" else ""
        if (canVote) Action(text) {
            selected = if (!poll.allowsMultipleAnswers) listOf(i) else if (i in selected) selected - i else selected + i
        } else Text(text)
    }
    if (canVote && selected.isNotEmpty()) Action("Vote") {
        scope.launch { bot.attempt {
            bot.send(T.SetPollAnswer(message.chatId, message.id, selected.sorted().toIntArray()))
            reload()
        } }
    }
    Text("${poll.totalVoterCount} votes", style = MaterialTheme.typography.labelSmall)
}

@Composable
private fun Media(bot: WatchTelegram, content: T.MessageContent) {
    if (content is T.MessageVideo) {
        if (content.isSecret) Text("Open on phone")
        else Playback(bot, content.video.video, true, content.video.duration)
        return
    }
    val photo = content as T.MessagePhoto
    if (photo.isSecret) { Text("Open on phone"); return }
    val file = photo.photo.sizes.minByOrNull { kotlin.math.abs(it.width - 480) }?.photo ?: return
    var load by remember(file.id) { mutableStateOf(bot.prefs.getBoolean("pictures", true) && !photo.hasSpoiler) }
    var path by remember(file.id) { mutableStateOf<String?>(null) }
    if (!load) Action("Photo") { load = true }
    else {
        LaunchedEffect(file.id) {
            try { path = bot.path(file) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { load = false }
        }
        if (path == null) Text("Loading…")
        else {
            var zoom by remember { mutableStateOf(false) }
            AsyncImage(File(path!!), "Photo", Modifier.fillMaxWidth().aspectRatio(1f).clickable { zoom = true })
            if (zoom) androidx.compose.ui.window.Dialog(onDismissRequest = { zoom = false },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
                AsyncImage(File(path!!), "Photo", Modifier.fillMaxSize().clickable { zoom = false })
            }
        }
    }
}

@Composable
private fun Playback(bot: WatchTelegram, file: T.File, video: Boolean, duration: Int) {
    val context = LocalContext.current
    var open by remember(file.id) { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    if (open) {
        val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        DisposableEffect(file.id, owner) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) open = false
            }
            owner.lifecycle.addObserver(observer)
            onDispose {
                owner.lifecycle.removeObserver(observer)
                player?.release()
                player = null
            }
        }
        LaunchedEffect(file.id) {
            bot.attempt {
                val path = bot.path(file)
                player = ExoPlayer.Builder(context).build().apply {
                    addListener(object : Player.Listener {
                        override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                        override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) open = false }
                        override fun onPlayerError(error: androidx.media3.common.PlaybackException) { open = false; bot.error = "Playback failed" }
                    })
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))))
                    prepare()
                    play()
                }
            }
            if (player == null) open = false
        }
        if (video) AndroidView(factory = { SurfaceView(it) }, modifier = Modifier.fillMaxWidth().aspectRatio(1f),
            update = { player?.setVideoSurfaceView(it) })
    }
    Action(when {
        playing -> "Pause"
        open && player == null -> "Cancel"
        else -> (if (video) "Video" else "Voice") + " · ${duration}s"
    }) {
        val current = player
        if (current == null) open = !open else if (playing) current.pause() else current.play()
    }
}
