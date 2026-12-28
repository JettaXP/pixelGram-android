package com.pixelgram.wear

import android.net.Uri
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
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
                          clear: () -> Unit, profile: (Long) -> Unit = {}, comments: (Room) -> Unit) {
    val scope = rememberCoroutineScope()
    var messages by remember(room) { mutableStateOf(emptyList<T.Message>()) }
    var reload by remember { mutableIntStateOf(0) }
    var older by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var actions by remember(room) { mutableStateOf<T.Message?>(null) }
    var target by remember(room) { mutableLongStateOf(0L) }
    val russian = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language == "ru"
    val formatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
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
        if (room.thread == 0L && bot.activeChat == room.id && page.isNotEmpty() && state.centerItemIndex <= 2)
            bot.send(T.ViewMessages(room.id, longArrayOf(page.first().id), null, false))
        messages = page + messages.filter { it.id < (page.lastOrNull()?.id ?: 0L) }
        if (messages.size in 1..4) merge(bot.history(room, messages.last().id))
    }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(room, owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) bot.activeChat = room.id
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE && bot.activeChat == room.id) bot.activeChat = 0L
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); if (bot.activeChat == room.id) bot.activeChat = 0L }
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
                bot.post(room, body, target)
                target = 0
                state.scrollToItem(0)
            }
        }
    }
    LaunchedEffect(reply) {
        if (awaitingText && reply.isNotBlank()) { clear(); submit(reply) }
    }
    val groups = remember(messages) { albums(messages) }
    val selected = actions
    if (selected != null) {
        androidx.activity.compose.BackHandler { actions = null }
        MessageActions(bot, room, selected, { actions = null }, {
            actions = null
            target = selected.id
            write()
        }, profile) { messages = messages.filterNot { it.id == selected.id }; actions = null }
        return
    }
    Box(Modifier.fillMaxSize().swipeLeft { profile(room.id) }) {
        Page(state, reverse = true, wide = true) {
            if (room.writable) item { Spacer(Modifier.height(46.dp)) }
            else item { ChildButton(onClick = { reload++ }, label = { Text(tr("Refresh", "Обновить")) }) }
            if (bot.error.isNotEmpty()) item { Action(bot.error + tr(" · Retry", " · Повторить")) { reload++ } }
            if (groups.isEmpty()) item { Text(tr("No messages yet", "Нет сообщений")) }
            items(groups.size, key = { groups[it].first().id }) { index ->
                val group = groups[index].asReversed()
                val message = group.first()
                val post = group.firstOrNull { it.isChannelPost && it.interactionInfo?.replyInfo != null }
                val colors = MaterialTheme.colorScheme
                val mine = message.isOutgoing
                val container = if (mine) colors.primaryContainer else colors.surfaceContainer
                val shape = RoundedCornerShape(18.dp, 18.dp, if (mine) 5.dp else 18.dp, if (mine) 18.dp else 5.dp)
                Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
                Column(Modifier.widthIn(max = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp * .80f)
                    .clip(shape).background(container)
                    .combinedClickable(onClick = {}, onLongClick = { actions = message }).padding(9.dp),
                    horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val sender = message.senderProfile()
                    if (!mine && sender != null && room.id < 0 && !message.isChannelPost) {
                        val name by produceState("", sender) {
                            value = runCatching { if (sender > 0) bot.send(T.GetUser(sender)).displayName() else bot.room(sender).title }.getOrDefault("")
                        }
                        if (name.isNotBlank()) Text(name, Modifier.clickable { profile(sender) }, color = colors.primary, style = MaterialTheme.typography.labelSmall)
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
                        is T.MessageAudio -> {
                            val track = content.audio
                            Text(track.title.ifBlank { track.fileName }, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            if (track.performer.isNotBlank()) Line(track.performer)
                            Playback(bot, track.audio, false, track.duration)
                        }
                        is T.MessageVoiceNote -> {
                            Playback(bot, content.voiceNote.voice, false, content.voiceNote.duration)
                            content.caption?.text?.takeIf(String::isNotBlank)?.let { Text(it) }
                        }
                        is T.MessagePoll -> Poll(bot, message, content.poll) { reload++ }
                        is T.MessageText -> Text(content.text.text)
                        else -> Text(summary(content, russian), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                    }
                    if (bot.prefs.getBoolean("time", true)) Text(
                        formatter.format(Date(message.date * 1000L)) + if (mine) " ✓" else "",
                        style = MaterialTheme.typography.labelSmall)
                    if (post != null && room.thread == 0L) Action(tr("Comments", "Комментарии") + " · ${post.interactionInfo?.replyInfo?.replyCount ?: 0}") {
                        scope.launch { bot.attempt {
                            val info = bot.send(T.GetMessageThread(room.id, post.id))
                            comments(Room(info.chatId, if (russian) "Комментарии" else "Comments", thread = info.messageThreadId))
                        } }
                    }
                }
            }
            }
            if (older && messages.isNotEmpty()) item {
                Action(if (loading) tr("Loading…", "Загрузка…") else tr("Earlier messages", "Ранее")) {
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
        ChatPill(state, true, room.label(), { profile(room.id) }) {
            RoomAvatar(bot, room, 20.dp)
        }
        if (room.writable) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp)) {
            ReplyControls { target = 0; write() }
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
    if (canVote && selected.isNotEmpty()) Action(tr("Vote", "Голосовать")) {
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
        if (content.isSecret) Text(tr("Open on phone", "Открыть на телефоне"))
        else Playback(bot, content.video.video, true, content.video.duration)
        return
    }
    val photo = content as T.MessagePhoto
    if (photo.isSecret) { Text(tr("Open on phone", "Открыть на телефоне")); return }
    val file = photo.photo.sizes.minByOrNull { kotlin.math.abs(it.width - 480) }?.photo ?: return
    var load by remember(file.id) { mutableStateOf(bot.prefs.getBoolean("pictures", true) && !photo.hasSpoiler) }
    var path by remember(file.id) { mutableStateOf<String?>(null) }
    if (!load) Action(tr("Photo", "Фото")) { load = true }
    else {
        LaunchedEffect(file.id) {
            try { path = bot.path(file) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { load = false }
        }
        if (path == null) Text(tr("Loading…", "Загрузка…"))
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
    val pending = open && player == null
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilledIconButton(onClick = {
            val current = player
            if (current == null) open = !open else if (playing) current.pause() else current.play()
        }, modifier = Modifier.size(38.dp)) {
            Icon(when {
                pending -> Icons.Rounded.Close
                playing -> Icons.Rounded.Pause
                else -> Icons.Rounded.PlayArrow
            }, when {
                pending -> tr("Cancel", "Отмена")
                playing -> tr("Pause", "Пауза")
                else -> tr("Play", "Воспроизвести")
            })
        }
        Text("%d:%02d".format(duration / 60, duration % 60))
    }
}

@Composable
internal fun BoxScope.ChatPill(state: androidx.wear.compose.foundation.lazy.ScalingLazyListState,
                               reverse: Boolean, title: String, onClick: () -> Unit, avatar: @Composable () -> Unit) {
    var visible by remember(state) { mutableStateOf(false) }
    LaunchedEffect(state, reverse) {
        var index = state.centerItemIndex
        var offset = state.centerItemScrollOffset
        snapshotFlow { Triple(state.centerItemIndex, state.centerItemScrollOffset, state.isScrollInProgress) }
            .collectLatest { (next, shift, scrolling) ->
                val delta = if (index == next) shift - offset else next - index
                index = next
                offset = shift
                if (scrolling && (if (reverse) delta > 0 else delta < 0)) visible = true
                if (!scrolling && visible) {
                    delay(1000)
                    visible = false
                }
            }
    }
    androidx.compose.animation.AnimatedVisibility(visible, Modifier.align(Alignment.TopCenter).padding(top = 15.dp),
        enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()) {
        Row(Modifier.fillMaxWidth(.60f).clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onClick)
            .padding(start = 3.dp, end = 7.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            avatar()
            Text(title, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}
