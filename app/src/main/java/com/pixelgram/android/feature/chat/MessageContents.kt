package com.pixelgram.android.feature.chat

import androidx.compose.foundation.layout.ime
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.produceState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.PlayerSurface
import coil.compose.AsyncImage
import com.pixelgram.android.R
import com.pixelgram.android.td.callPreview
import com.pixelgram.android.ui.components.Icon
import com.pixelgram.android.ui.components.StarText
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import java.io.File

internal fun isRichContent(content: TdApi.MessageContent): Boolean = when (content) {
    is TdApi.MessageVideo, is TdApi.MessageVoiceNote, is TdApi.MessageVideoNote, is TdApi.MessageSticker,
    is TdApi.MessageAnimatedEmoji, is TdApi.MessageLocation, is TdApi.MessageLiveLocation, is TdApi.MessageVenue, is TdApi.MessageContact, is TdApi.MessagePoll,
    is TdApi.MessageDice, is TdApi.MessageGame, is TdApi.MessageInvoice, is TdApi.MessageStory,
    is TdApi.MessageCall, is TdApi.MessageGift, is TdApi.MessageUpgradedGift, is TdApi.MessageChecklist,
    is TdApi.MessageGiveaway, is TdApi.MessagePaidMedia, is TdApi.MessageExpiredPhoto, is TdApi.MessageExpiredVideo,
    is TdApi.MessageUnsupported -> true
    else -> false
}

private fun localPath(file: TdApi.File?, files: Map<Int, String>): String? =
    file?.let { files[it.id] ?: it.local.path.takeIf { _ -> it.local.isDownloadingCompleted && it.local.path.isNotEmpty() } }

internal fun duration(seconds: Int): String = "%d:%02d".format(seconds / 60, seconds % 60)

@Composable
internal fun RichContent(
    message: UiMessage,
    files: Map<Int, String>,
    onNeedFile: (Int) -> Unit,
    content: Color,
    onOpenUser: (Long) -> Unit,
    onVote: (IntArray) -> Unit,
    onPay: () -> Unit = {},
    meta: (@Composable () -> Unit)? = null,
    wide: Boolean = false,
) {
    when (val c = message.content) {
        is TdApi.MessageVideo -> VideoBubble(message, c.video, files, onNeedFile, wide)
        is TdApi.MessageVoiceNote -> VoiceRow(message, c.voiceNote, files, onNeedFile, content, meta)
        is TdApi.MessageVideoNote -> androidx.compose.runtime.key(message.id, c.videoNote.video.id) {
            VideoNoteView(c.videoNote, files, onNeedFile)
        }
        is TdApi.MessageSticker -> StickerContent(c.sticker, files, onNeedFile, com.pixelgram.android.ui.theme.LocalAppearance.current.stickerRadius, meta)
        is TdApi.MessageAnimatedEmoji -> AnimatedEmojiContent(message, c, files, onNeedFile)
        is TdApi.MessageLocation -> PlaceCard(message, c.location, content)
        is TdApi.MessageLiveLocation -> PlaceCard(message, c.location.location, content, live = c)
        is TdApi.MessageVenue -> PlaceCard(message, c.venue.location, content, venue = c.venue)
        is TdApi.MessageContact -> ContactCard(c.contact, content, onOpenUser)
        is TdApi.MessagePoll -> PollView(message, c, content, files, onNeedFile, onVote)
        is TdApi.MessageDice -> DiceView(c.emoji, c.value, content)
        is TdApi.MessageGame -> InfoCard(Icons.Rounded.SportsEsports, c.game.title, c.game.description, content)
        is TdApi.MessageInvoice -> InfoCard(Icons.Rounded.ShoppingBag, c.productInfo.title, (if (c.currency == "XTR") "⭐ ${c.totalAmount}" else price(c.totalAmount, c.currency)) + " · " + c.productInfo.description.text, content, onClick = if (c.receiptMessageId == 0L) onPay else null)
        is TdApi.MessageStory -> StoryCard(c, content)
        is TdApi.MessageCall -> CallRow(c, message.outgoing, content)
        is TdApi.MessageGift, is TdApi.MessageUpgradedGift -> GiftMessageCard(c, message.date, message.outgoing, content)
        is TdApi.MessageChecklist -> ChecklistView(c.list, content)
        is TdApi.MessageGiveaway -> InfoCard(Icons.Rounded.CardGiftcard, stringResource(R.string.content_giveaway), stringResource(R.string.content_giveaway_winners, c.winnerCount), content)
        is TdApi.MessagePaidMedia -> InfoCard(Icons.Rounded.ShoppingBag, stringResource(R.string.content_paid_media), stringResource(R.string.content_gift_stars, c.starCount), content, onClick = onPay)
        is TdApi.MessageExpiredPhoto -> InfoCard(Icons.Rounded.HelpOutline, stringResource(R.string.content_expired_photo), null, content)
        is TdApi.MessageExpiredVideo -> InfoCard(Icons.Rounded.HelpOutline, stringResource(R.string.content_expired_video), null, content)
        else -> InfoCard(Icons.Rounded.HelpOutline, stringResource(R.string.content_unsupported), stringResource(R.string.content_unsupported_sub), content)
    }
}

private fun price(amount: Long, currency: String): String = runCatching {
    val format = java.text.NumberFormat.getCurrencyInstance()
    val cur = java.util.Currency.getInstance(currency)
    format.currency = cur
    format.format(amount / Math.pow(10.0, cur.defaultFractionDigits.toDouble()))
}.getOrDefault("$amount $currency")

@Composable
private fun InfoCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String?, content: Color, onClick: (() -> Unit)? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .padding(4.dp)
            .widthIn(min = 200.dp, max = 300.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(content.copy(alpha = 0.08f))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(12.dp),
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimary)
        }
        Column(Modifier.weight(1f, fill = false)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) {
                StarText(subtitle, style = MaterialTheme.typography.bodySmall, color = content.copy(alpha = 0.7f), maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun VideoBubble(message: UiMessage, video: TdApi.Video, files: Map<Int, String>, onNeedFile: (Int) -> Unit, wide: Boolean = false) {
    val open = LocalOpenVideo.current
    val thumb = localPath(video.thumbnail?.file, files)
    val store = com.pixelgram.android.LocalGraph.current.store
    video.thumbnail?.file?.takeIf { thumb == null }?.let { LaunchedEffect(it.id) { store.requestPreview(it.id) } }
    val path = localPath(video.video, files)
    val context = LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val autoplay = remember(path, context) { path != null && inlineAutoplayAllowed(context) }
    var visible by remember { mutableStateOf(false) }
    var ready by remember(path) { mutableStateOf(false) }
    LaunchedEffect(path, visible, lifecycle, autoplay) {
        ready = false
        if (visible && autoplay && lifecycle == Lifecycle.State.RESUMED) {
            delay(250)
            ready = true
        }
    }
    Box(Modifier.onGloballyPositioned { visible = !it.boundsInWindow().isEmpty }) {
    if (ready && path != null) {
        InlineAutoplayVideo(message, video, path, thumb, wide)
        return@Box
    }
    val ratio = videoAspectRatio(video.width, video.height)
    Box(
        Modifier
            .padding(2.dp)
            .inlineVideoSize(ratio, wide)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable { open(message) },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(model = thumb?.let(::File) ?: video.minithumbnail?.data, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        TransferOverlay(video.video.id, Modifier.padding(top = 28.dp))
        Box(Modifier.size(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(32.dp))
        }
        Surface(shape = RoundedCornerShape(8.dp), color = Color.Black.copy(alpha = 0.45f), contentColor = Color.White, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
            Text(duration(video.duration), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
        }
    }
    }
}

@Composable
internal fun Modifier.inlineVideoSize(ratio: Float, wide: Boolean = false): Modifier {
    if (wide) return fillMaxWidth().aspectRatio(ratio)
    val height = with(androidx.compose.ui.platform.LocalDensity.current) {
        androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp()
    }
    val limit = (height * 0.34f).coerceIn(144.dp, 280.dp)
    return widthIn(max = limit * ratio).fillMaxWidth().aspectRatio(ratio)
}

internal fun videoAspectRatio(width: Int, height: Int, pixelRatio: Float = 1f): Float =
    if (width > 0 && height > 0 && pixelRatio.isFinite() && pixelRatio > 0f) width * pixelRatio / height else 1.6f

private fun inlineAutoplayAllowed(context: android.content.Context): Boolean {
    return runCatching {
        val connectivity = context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        val power = context.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
        val dataSaver = connectivity?.restrictBackgroundStatus == android.net.ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
        val batterySaver = power?.isPowerSaveMode == true
        val metered = connectivity?.isActiveNetworkMetered == true
        !dataSaver && !batterySaver && !metered
    }.getOrDefault(false)
}

@Composable
private fun InlineAutoplayVideo(message: UiMessage, video: TdApi.Video, path: String, thumb: String?, wide: Boolean) {
    val open = LocalOpenVideo.current
    val context = LocalContext.current
    val player = remember(path) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    var muted by remember(player) { mutableStateOf(true) }
    androidx.lifecycle.compose.LifecycleStartEffect(player) {
        player.play()
        onStopOrDispose { player.pause() }
    }
    LaunchedEffect(player, muted) { player.volume = if (muted) 0f else 1f }
    var remaining by remember(player) { mutableStateOf(video.duration) }
    LaunchedEffect(player) {
        while (true) {
            val total = player.duration.takeIf { it > 0 } ?: (video.duration * 1000L).toLong()
            remaining = (((total - player.currentPosition) / 1000.0).coerceAtLeast(0.0)).toInt()
            kotlinx.coroutines.delay(200)
        }
    }
    var rendered by remember(player) { mutableStateOf(false) }
    var ratio by remember(player) { mutableStateOf(videoAspectRatio(video.width, video.height)) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() { rendered = true }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) ratio = videoAspectRatio(videoSize.width, videoSize.height, videoSize.pixelWidthHeightRatio)
            }
        }
        player.addListener(listener)
        listener.onVideoSizeChanged(player.videoSize)
        onDispose { player.removeListener(listener) }
    }
    Box(
        Modifier
            .padding(2.dp)
            .inlineVideoSize(ratio, wide)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable { muted = true; open(message) },
    ) {
        PlayerSurface(player, Modifier.fillMaxSize(), surfaceType = androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW)
        if (!rendered) AsyncImage(thumb?.let(::File) ?: video.minithumbnail?.data, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Surface(onClick = { muted = !muted }, shape = CircleShape, color = Color.Black.copy(alpha = 0.45f),
            contentColor = Color.White, modifier = Modifier.align(Alignment.TopStart).padding(8.dp).semantics { role = androidx.compose.ui.semantics.Role.Button }) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) {
                Icon(if (muted) Icons.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    stringResource(if (muted) R.string.chat_unmute else R.string.chat_mute), Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(duration(remaining), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
internal fun VideoPlayer(path: String, muted: Boolean, loop: Boolean, controls: Boolean, modifier: Modifier, placeholder: (@Composable () -> Unit)? = null) {
    val context = LocalContext.current
    val player = remember(path) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))))
            repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            volume = if (muted) 0f else 1f
            prepare()
            playWhenReady = true
        }
    }
    LaunchedEffect(muted) { player.volume = if (muted) 0f else 1f }
    var rendered by remember(player) { mutableStateOf(false) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() { rendered = true }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) { rendered = false }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.release() }
    }
    var playing by remember { mutableStateOf(true) }
    Box(modifier.then(if (controls) Modifier.clickable { playing = !playing; player.playWhenReady = playing; if (player.playbackState == Player.STATE_ENDED) player.seekTo(0) } else Modifier)) {
        PlayerSurface(player, Modifier.fillMaxSize(), surfaceType = androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW)
        if (!rendered) placeholder?.invoke()
        if (controls && !playing) {
            Box(Modifier.align(Alignment.Center).size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(40.dp))
            }
        }
    }
}

object VoicePlayer {
    private var player: ExoPlayer? = null
    private val state = MutableStateFlow<Pair<Int, Boolean>>(0 to false)
    val playing = state.asStateFlow()

    var speed by mutableStateOf(1f)
        private set
    private var onStarted: (() -> Unit)? = null

    fun cycleSpeed() {
        speed = when (speed) {
            1f -> 1.5f
            1.5f -> 2f
            else -> 1f
        }
        player?.setPlaybackSpeed(speed)
    }

    fun seek(fileId: Int, fraction: Float, seconds: Int) {
        val exo = player ?: return
        val duration = exo.duration.takeIf { it > 0 } ?: (seconds * 1000L)
        if (state.value.first == fileId && duration > 0) {
            exo.seekTo((duration * fraction.coerceIn(0f, 1f)).toLong())
        }
    }

    fun toggle(context: Context, fileId: Int, path: String, opened: () -> Unit) {
        ActiveNote.current = null
        val current = state.value
        val exo = player ?: ExoPlayer.Builder(context.applicationContext).build().also { created ->
            player = created
            created.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    state.value = state.value.first to isPlaying
                    if (isPlaying) {
                        onStarted?.invoke()
                        onStarted = null
                    }
                }
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) state.value = 0 to false
                }
            })
        }
        if (current.first == fileId) {
            if (exo.isPlaying) exo.pause() else {
                onStarted = opened
                exo.play()
            }
            return
        }
        exo.stop()
        state.value = fileId to false
        onStarted = opened
        exo.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))))
        exo.prepare()
        exo.setPlaybackSpeed(speed)
        exo.play()
    }

    fun togglePlayback() { player?.let { if (it.isPlaying) it.pause() else it.play() } }
    fun stop() { player?.stop(); state.value = 0 to false }

    fun pause() { player?.pause() }

    fun progress(fileId: Int): Float {
        val exo = player ?: return 0f
        if (state.value.first != fileId || exo.duration <= 0) return 0f
        return (exo.currentPosition.toFloat() / exo.duration).coerceIn(0f, 1f)
    }
}

private fun waveform(data: ByteArray, bars: Int): List<Float> {
    if (data.isEmpty()) return List(bars) { 0.3f }
    val count = data.size * 8 / 5
    val values = IntArray(count) { i ->
        val bit = i * 5
        val byte = bit / 8
        val shift = bit % 8
        val bits = minOf(5, 8 - shift)
        var sample = (data[byte].toInt() ushr shift) and ((1 shl bits) - 1)
        val rest = 5 - bits
        if (rest > 0 && byte + 1 < data.size) {
            sample = (sample shl rest) or (data[byte + 1].toInt() and ((1 shl rest) - 1))
        }
        sample
    }
    return List(bars) { b ->
        val from = b * count / bars
        val to = ((b + 1) * count / bars).coerceAtLeast(from + 1).coerceAtMost(count)
        ((from until to).maxOfOrNull { values[it] } ?: 0) / 31f
    }
}

@Composable
private fun VoiceRow(message: UiMessage, voice: TdApi.VoiceNote, files: Map<Int, String>, onNeedFile: (Int) -> Unit, content: Color, meta: (@Composable () -> Unit)? = null) {
    val context = LocalContext.current
    val graph = com.pixelgram.android.LocalGraph.current
    fun play(path: String) {
        VoicePlayer.toggle(context, voice.voice.id, path) {
            graph.store.voiceStarted(message.chatId, message.id, message.outgoing)
        }
    }
    val path = localPath(voice.voice, files)
    val state by VoicePlayer.playing.collectAsState()
    val active = state.first == voice.voice.id
    val playing = active && state.second
    var progress by remember(voice.voice.id) { mutableStateOf(0f) }
    var seeking by remember(voice.voice.id) { mutableStateOf<Float?>(null) }
    LaunchedEffect(voice.voice.id, active, playing) {
        do {
            progress = VoicePlayer.progress(voice.voice.id)
            if (playing) delay(50)
        } while (playing)
    }
    var wanted by remember { mutableStateOf(false) }
    LaunchedEffect(path, wanted) { if (wanted && path != null) { wanted = false; play(path) } }
    val bars = remember(voice.waveform) { waveform(voice.waveform, VoiceBars) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp).widthIn(min = 220.dp),
    ) {
        androidx.compose.material3.FilledIconButton(
            onClick = {
                if (path != null) play(path) else {
                    onNeedFile(voice.voice.id)
                    wanted = true
                }
            },
            shape = CircleShape,
            modifier = Modifier.size(44.dp).clip(CircleShape),
        ) { Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null) }
        Column(Modifier.weight(1f, fill = false)) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(32.dp).pointerInput(voice.voice.id, path) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (path == null) return@awaitEachGesture
                    if (VoicePlayer.playing.value.first != voice.voice.id) play(path)
                    fun seek(x: Float) {
                        val fraction = (x / size.width).coerceIn(0f, 1f)
                        seeking = fraction
                        progress = fraction
                        VoicePlayer.seek(voice.voice.id, fraction, voice.duration)
                    }
                    down.consume()
                    try {
                        seek(down.position.x)
                        drag(down.id) { change -> seek(change.position.x); change.consume() }
                    } finally {
                        seeking = null
                    }
                }
            }) {
                bars.forEachIndexed { i, v ->
                    val lit = (i + 0.5f) / bars.size <= (seeking ?: progress)
                    Box(
                        Modifier
                            .width(3.dp)
                            .fillMaxHeight(0.15f + 0.85f * v)
                            .clip(CircleShape)
                            .background(if (lit) MaterialTheme.colorScheme.primary else content.copy(alpha = 0.35f)),
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                Text(if (active) duration(((seeking ?: progress) * voice.duration).toInt()) + " / " + duration(voice.duration) else duration(voice.duration), style = MaterialTheme.typography.labelSmall, color = content.copy(alpha = 0.7f))
                if (meta != null) {
                    Spacer(Modifier.weight(1f).widthIn(min = 12.dp))
                    meta()
                }
            }
        }
    }
}

private object ActiveNote {
    var current by mutableStateOf<Any?>(null)
}

private enum class NoteMode { Preview, Playing, Paused }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun VideoNoteView(note: TdApi.VideoNote, files: Map<Int, String>, onNeedFile: (Int) -> Unit) {
    val path = localPath(note.video, files)
    if (path == null) LaunchedEffect(note.video.id) { onNeedFile(note.video.id) }
    val thumb = localPath(note.thumbnail?.file, files)
    val owner = remember(note.video.id) { Any() }
    var mode by remember(owner) { mutableStateOf(NoteMode.Preview) }
    val active = ActiveNote.current === owner
    val paused = active && mode == NoteMode.Paused
    var seeking by remember(owner) { mutableStateOf(false) }
    var progress by remember(owner) { mutableStateOf(0f) }
    var position by remember(owner) { mutableStateOf(0L) }
    var failed by remember(path) { mutableStateOf(false) }
    val context = LocalContext.current
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    var visible by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) }
    var preferSoftware by remember(path, owner) { mutableStateOf(false) }
    val player = remember(path, owner, preferSoftware) {
        path?.let {
            localVideoPlayer(context, preferSoftware).apply {
                setMediaItem(MediaItem.fromUri(Uri.fromFile(File(it))))
            }
        }
    }
    DisposableEffect(owner, lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, _ ->
            visible = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
            if (!visible && ActiveNote.current === owner) mode = NoteMode.Paused
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (ActiveNote.current === owner) ActiveNote.current = null
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && ActiveNote.current === owner && !seeking) {
                    ActiveNote.current = null
                    mode = NoteMode.Preview
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                if (!preferSoftware && error.isDecoderFailure()) {
                    preferSoftware = true
                    return
                }
                failed = true
                if (ActiveNote.current === owner) ActiveNote.current = null
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && !seeking && ActiveNote.current === owner && reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
                    mode = NoteMode.Paused
                }
            }
        }
        player?.addListener(listener)
        onDispose {
            player?.removeListener(listener)
            player?.release()
        }
    }
    LaunchedEffect(player, active) {
        val p = player ?: return@LaunchedEffect
        if (!active) mode = NoteMode.Preview
        p.pause()
        p.volume = if (active) 1f else 0f
        p.setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, active)
        p.repeatMode = if (active) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
        p.seekTo(0)
        if (!failed && p.playbackState == Player.STATE_IDLE) p.prepare()
    }
    val play = visible && !failed && !seeking && (if (active) !paused else ActiveNote.current == null)
    LaunchedEffect(player, play, active) { player?.playWhenReady = play }
    LaunchedEffect(player, active, play) {
        val p = player ?: return@LaunchedEffect
        if (!active || !play) return@LaunchedEffect
        while (true) {
            androidx.compose.runtime.withFrameNanos { }
            val total = p.duration.takeIf { it > 0 } ?: (note.duration * 1000L).coerceAtLeast(1L)
            position = p.currentPosition
            progress = (position.toFloat() / total).coerceIn(0f, 1f)
        }
    }
    val toggle = {
        when {
            !active -> {
                VoicePlayer.pause()
                progress = 0f
                position = 0L
                failed = false
                ActiveNote.current = owner
                mode = NoteMode.Playing
            }
            paused -> mode = NoteMode.Playing
            else -> mode = NoteMode.Paused
        }
    }
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val enlarged = active && config.screenHeightDp > config.screenWidthDp && WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) == 0
    val diameter by androidx.compose.animation.core.animateDpAsState(
        if (enlarged) (config.screenWidthDp - 76).coerceIn(220, 302).dp else VideoNoteSize,
        animationSpec = androidx.compose.animation.core.tween(240, easing = androidx.compose.animation.core.LinearOutSlowInEasing),
        label = "video-note-size",
    )
    Box(
        Modifier
            .padding(4.dp)
            .size(diameter)
            .clip(CircleShape)
            .clickable(interactionSource = null, indication = null, enabled = player != null,
                role = androidx.compose.ui.semantics.Role.Button,
                onClickLabel = stringResource(if (active && !paused) R.string.player_pause else R.string.player_play), onClick = toggle)
            .pointerInput(player, active) {
                if (!active || player == null) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val radius = minOf(size.width, size.height) / 2f
                    val center = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f)
                    if ((down.position - center).getDistance() !in (radius - 32.dp.toPx())..radius) return@awaitEachGesture
                    val total = player.duration.takeIf { it > 0 } ?: return@awaitEachGesture
                    val first = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
                    fun seek(point: androidx.compose.ui.geometry.Offset) {
                        val delta = point - center
                        val angle = kotlin.math.atan2(delta.x, -delta.y) / (2f * kotlin.math.PI.toFloat())
                        progress = if (angle < 0f) angle + 1f else angle
                        position = (total * progress).toLong().coerceAtMost(total - 1)
                        player.seekTo(position)
                    }
                    seeking = true
                    try {
                        seek(first.position)
                        drag(first.id) { change -> change.consume(); seek(change.position) }
                    } finally {
                        seeking = false
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize().padding(4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
            AsyncImage(model = thumb?.let(::File) ?: note.minithumbnail?.data, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (failed) {
                Icon(Icons.Rounded.PlayArrow, stringResource(R.string.player_play), tint = Color.White, modifier = Modifier.size(36.dp))
            } else if (player != null) {
                PlayerSurface(
                    player,
                    modifier = Modifier.fillMaxSize(),
                    surfaceType = androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW,
                )
            } else LoadingIndicator()
            androidx.compose.animation.AnimatedVisibility(
                active && paused,
                enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.scaleIn(initialScale = 0.7f),
                exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.scaleOut(targetScale = 0.7f),
            ) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(36.dp))
                }
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = active,
            modifier = Modifier.fillMaxSize(),
            enter = androidx.compose.animation.fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(420)),
        ) {
            NoteProgress(paused || !active) { progress }
        }
        Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.55f), contentColor = Color.White, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp)) {
            Row(Modifier.padding(horizontal = 9.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.animation.AnimatedVisibility(!active) {
                    Icon(Icons.Rounded.VolumeOff, stringResource(R.string.video_muted), Modifier.padding(end = 4.dp).size(14.dp))
                }
                Text(if (active) duration((position / 1000).toInt()) else duration(note.duration), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NoteProgress(paused: Boolean, progress: () -> Float) {
    val trackAlpha by androidx.compose.animation.core.animateFloatAsState(
        if (paused) 0.32f else 0.14f,
        androidx.compose.animation.core.tween(420, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "video note track",
    )
    androidx.compose.material3.CircularWavyProgressIndicator(
        progress = progress,
        modifier = Modifier.fillMaxSize().padding(9.dp),
        color = Color.White,
        trackColor = Color.White.copy(alpha = trackAlpha),
        amplitude = { 0f },
        wavelength = 26.dp,
        waveSpeed = 0.dp,
    )
}

@Composable
private fun StickerContent(sticker: TdApi.Sticker, files: Map<Int, String>, onNeedFile: (Int) -> Unit, radius: Int? = null, meta: (@Composable () -> Unit)? = null) {
    val ratio = if (radius != null && sticker.width > 0 && sticker.height > 0) sticker.width.toFloat() / sticker.height else 1f
    val width = StickerSize * minOf(1f, ratio)
    val height = StickerSize / maxOf(1f, ratio)
    Box(Modifier.padding(4.dp), contentAlignment = Alignment.BottomEnd) {
        val image = Modifier.size(width, height).clip(RoundedCornerShape((radius ?: 0).dp))
        StickerView(sticker, files, onNeedFile, image.clickable(interactionSource = null, indication = null) {
            if (sticker.setId != 0L) EmojiPreview.pack = sticker.setId
        })
        if (meta != null) Box(Modifier.padding((radius ?: 0).dp / 5)) { meta() }
    }
}

object EmojiEffects {
    private var map: Map<String, List<TdApi.Sticker>>? = null
    private val lock = kotlinx.coroutines.sync.Mutex()
    private val hearts = listOf("🧡", "💛", "💚", "💙", "💜", "🖤", "🤍", "🤎")

    fun unwrap(emoji: String): String = emoji.replace("\uFE0F", "").replace(Regex("[\uD83C][\uDFFB-\uDFFF]"), "")

    suspend fun load(td: com.pixelgram.android.td.TdClient, emoji: String): TdApi.Sticker? {
        val stickers = lock.withLockOrLoad(td) ?: return null
        return stickers[unwrap(emoji)]?.randomOrNull()
    }

    private suspend fun kotlinx.coroutines.sync.Mutex.withLockOrLoad(td: com.pixelgram.android.td.TdClient): Map<String, List<TdApi.Sticker>>? {
        lock()
        try {
            map?.let { return it }
            val set = runCatching { td.send(TdApi.SearchStickerSet(InteractionsPack, false)) }.getOrNull() ?: return null
            val out = HashMap<String, MutableList<TdApi.Sticker>>()
            set.stickers.forEachIndexed { i, sticker ->
                val keys = set.emojis.getOrNull(i)?.emojis?.toList().orEmpty().ifEmpty { listOf(sticker.emoji) }
                keys.forEach { out.getOrPut(unwrap(it)) { mutableListOf() } += sticker }
            }
            out["\u2764"]?.let { heart -> hearts.forEach { out.getOrPut(it) { heart } } }
            return out.also { map = it }
        } finally {
            unlock()
        }
    }

    private const val InteractionsPack = "EmojiAnimations"
}

private class TapEffect(val id: Int, val sticker: TdApi.Sticker, val dx: Float, val dy: Float, val remote: Boolean)

@Composable
internal fun EmojiTapEffect(
    emoji: String,
    message: UiMessage,
    size: androidx.compose.ui.unit.Dp,
    files: Map<Int, String>,
    onNeedFile: (Int) -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    val graph = com.pixelgram.android.LocalGraph.current
    val outgoing = message.outgoing
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val window = androidx.compose.ui.platform.LocalWindowInfo.current
    var visible by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val effects = remember(graph, message.chatId, message.id) { androidx.compose.runtime.mutableStateListOf<TapEffect>() }
    var counter by remember(message.id) { mutableStateOf(0) }
    fun play(sticker: TdApi.Sticker, remote: Boolean) {
        if (effects.size >= MaxTapEffects || !visible || lifecycle != Lifecycle.State.RESUMED || !window.isWindowFocused) return
        val random = kotlin.random.Random
        effects += TapEffect(++counter, sticker, random.nextFloat() / 2f - 0.25f, random.nextFloat() / 2f - 0.25f, remote)
    }
    LaunchedEffect(graph, message.chatId, message.id, visible, lifecycle, window.isWindowFocused) {
        if (!visible || lifecycle != Lifecycle.State.RESUMED || !window.isWindowFocused) {
            effects.clear()
            return@LaunchedEffect
        }
        graph.td.updates.collect { event ->
            if (event is TdApi.UpdateAnimatedEmojiMessageClicked && event.chatId == message.chatId && event.messageId == message.id) {
                play(event.sticker, true)
            }
        }
    }
    Box(contentAlignment = Alignment.Center) {
        content(Modifier.onGloballyPositioned { visible = !it.boundsInWindow().isEmpty }.clickable(interactionSource = null, indication = null) {
            if (effects.size >= MaxTapEffects) return@clickable
            scope.launch {
                val interaction = if (message.chatId != 0L && !message.pending && !message.failed) runCatching {
                    graph.td.send(TdApi.ClickAnimatedEmojiMessage(message.chatId, message.id))
                }.getOrNull() else null
                val sticker = interaction ?: if (message.content is TdApi.MessageText) EmojiEffects.load(graph.td, emoji) else null
                if (sticker == null) return@launch
                play(sticker, false)
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
            }
        })
        val density = androidx.compose.ui.platform.LocalDensity.current
        effects.forEach { effect ->
            androidx.compose.runtime.key(effect.id) {
                LaunchedEffect(effect) { delay(8000); effects.remove(effect) }
                val w = with(density) { size.toPx() }
                val pad = with(density) { 24.dp.toPx() }
                val x = (if (outgoing) -2f * w + pad else -pad) + w * effect.dx
                val y = -w + w * effect.dy
                androidx.compose.ui.window.Popup(
                    alignment = Alignment.TopStart,
                    offset = androidx.compose.ui.unit.IntOffset(x.toInt(), y.toInt()),
                    properties = androidx.compose.ui.window.PopupProperties(focusable = false, clippingEnabled = false),
                ) {
                    OneShotSticker(
                        effect.sticker,
                        files,
                        onNeedFile,
                        1,
                        Modifier.size(size * EffectScale).graphicsLayer { if (!outgoing) scaleX = -1f },
                        fallback = null,
                        onStart = {
                            if (effect.remote && visible && window.isWindowFocused && lifecycle == Lifecycle.State.RESUMED) {
                                graph.td.fire(TdApi.SendChatAction(message.chatId, message.topicId.takeIf { it != 0 }?.let { TdApi.MessageTopicForum(it) }, null, TdApi.ChatActionWatchingAnimations(emoji)))
                            }
                        },
                    ) { effects.removeAll { it.id == effect.id } }
                }
            }
        }
    }
}

private const val MaxTapEffects = 4

@Composable
fun rememberFilePath(fileId: Int): String? {
    if (fileId == 0) return null
    val flow = com.pixelgram.android.LocalGraph.current.store.snapshot
    val path by remember(fileId) {
        flow.map { it.files[fileId] }.distinctUntilChanged()
    }.collectAsState(flow.value.files[fileId])
    return path
}

@Composable
fun rememberFilePath(file: TdApi.File?): String? {
    if (file == null) return null
    val ready = file.local.path.takeIf { file.local.isDownloadingCompleted && it.isNotEmpty() }
    return rememberFilePath(file.id) ?: ready
}

private fun isRasterThumbnail(sticker: TdApi.Sticker): Boolean =
    sticker.thumbnail?.format != null &&
        sticker.thumbnail?.format !is TdApi.ThumbnailFormatTgs &&
        sticker.thumbnail?.format !is TdApi.ThumbnailFormatMpeg4

@Composable
internal fun StickerView(sticker: TdApi.Sticker, modifier: Modifier, video: Boolean = true, still: Boolean = false, maxPx: Int = Int.MAX_VALUE) {
    val graph = com.pixelgram.android.LocalGraph.current
    val path = rememberFilePath(sticker.sticker)
    val thumb = if (isRasterThumbnail(sticker)) rememberFilePath(sticker.thumbnail?.file) else null
    StickerViewContent(sticker, path, thumb, { graph.store.requestFileAsync(it) }, modifier, video, still, maxPx)
}

@Composable
internal fun StickerView(sticker: TdApi.Sticker, files: Map<Int, String>, onNeedFile: (Int) -> Unit, modifier: Modifier, video: Boolean = true, still: Boolean = false, maxPx: Int = Int.MAX_VALUE) {
    val path = localPath(sticker.sticker, files)
    val thumb = if (isRasterThumbnail(sticker)) localPath(sticker.thumbnail?.file, files) else null
    StickerViewContent(sticker, path, thumb, onNeedFile, modifier, video, still, maxPx)
}

@Composable
private fun StickerViewContent(
    sticker: TdApi.Sticker,
    path: String?,
    thumb: String?,
    onNeedFile: (Int) -> Unit,
    modifier: Modifier,
    video: Boolean,
    still: Boolean,
    maxPx: Int,
) {
    if (path == null) LaunchedEffect(sticker.sticker.id) { onNeedFile(sticker.sticker.id) }
    val rasterThumb = isRasterThumbnail(sticker)
    val placeholder: @Composable () -> Unit = {
        if (thumb != null) AsyncImage(model = File(thumb), contentDescription = sticker.emoji, modifier = Modifier.fillMaxSize())
        else {
            if (rasterThumb) LaunchedEffect(sticker.thumbnail?.file?.id) { sticker.thumbnail?.file?.id?.let(onNeedFile) }
            Text(sticker.emoji, fontSize = 32.sp)
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        when {
            still && thumb != null -> AsyncImage(model = File(thumb), contentDescription = sticker.emoji, modifier = Modifier.fillMaxSize())
            path != null && sticker.format is TdApi.StickerFormatTgs -> com.pixelgram.android.ui.components.EmojiRenderer.Frame(path, Modifier.fillMaxSize(), null, maxPx, animate = !still, fallback = placeholder)
            still && sticker.format !is TdApi.StickerFormatWebp && rasterThumb -> LaunchedEffect(sticker.thumbnail?.file?.id) { sticker.thumbnail?.file?.id?.let(onNeedFile) }
            path != null && sticker.format is TdApi.StickerFormatWebm && !video -> {
                if (thumb != null) AsyncImage(model = File(thumb), contentDescription = sticker.emoji, modifier = Modifier.fillMaxSize())
                else if (rasterThumb) LaunchedEffect(sticker.thumbnail?.file?.id) { sticker.thumbnail?.file?.id?.let(onNeedFile) }
            }
            path != null && sticker.format is TdApi.StickerFormatWebm -> VideoPlayer(path, muted = true, loop = true, controls = false, modifier = Modifier.fillMaxSize(), placeholder = placeholder)
            path != null -> AsyncImage(model = File(path), contentDescription = sticker.emoji, modifier = Modifier.fillMaxSize())
            else -> placeholder()
        }
    }
}

@Composable
private fun TgsFrame(path: String, thumb: String?, emoji: String, animate: Boolean, modifier: Modifier) {
    val cached = remember(path) { com.pixelgram.android.ui.components.EmojiStickers.cachedTgs(path) }
    val json by androidx.compose.runtime.produceState(cached, path) {
        if (value == null) value = com.pixelgram.android.ui.components.EmojiStickers.tgs(path)
    }
    val text = json
    if (text == null) {
        if (thumb != null) AsyncImage(model = File(thumb), contentDescription = emoji, modifier = modifier)
        return
    }
    val composition by com.airbnb.lottie.compose.rememberLottieComposition(
        com.airbnb.lottie.compose.LottieCompositionSpec.JsonString(text),
        cacheKey = "tgs:$path",
    )
    if (composition == null) {
        if (thumb != null) AsyncImage(model = File(thumb), contentDescription = emoji, modifier = modifier)
        return
    }
    if (!animate) {
        com.airbnb.lottie.compose.LottieAnimation(composition = composition, progress = { 0f }, modifier = modifier)
        return
    }
    val progress by com.airbnb.lottie.compose.animateLottieCompositionAsState(
        composition,
        iterations = com.airbnb.lottie.compose.LottieConstants.IterateForever,
    )
    com.airbnb.lottie.compose.LottieAnimation(composition = composition, progress = { progress }, modifier = modifier)
}

internal fun liveSecondsLeft(date: Int, period: Int, expiresIn: Int, now: Long): Int {
    if (expiresIn <= 0 || period <= 0) return 0
    if (period == Int.MAX_VALUE) return Int.MAX_VALUE
    return (date.toLong() + period - now).coerceIn(0L, expiresIn.toLong()).toInt()
}

@Composable
private fun remainingTime(date: Int, live: TdApi.MessageLiveLocation): Int {
    val period = live.location.livePeriod
    fun remaining() = liveSecondsLeft(date, period, live.expiresIn, System.currentTimeMillis() / 1000)
    return androidx.compose.runtime.key(date, period, live.expiresIn) {
        produceState(remaining()) {
            while (value in 1 until Int.MAX_VALUE) {
                kotlinx.coroutines.delay(1000)
                value = remaining()
            }
        }.value
    }
}

private fun timeLeft(seconds: Int): String = when {
    seconds == Int.MAX_VALUE -> "∞"
    seconds >= 3600 -> "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    else -> "%d:%02d".format(seconds / 60, seconds % 60)
}

@Composable
private fun PlaceCard(
    message: UiMessage,
    point: TdApi.Location,
    content: Color,
    venue: TdApi.Venue? = null,
    live: TdApi.MessageLiveLocation? = null,
) {
    val context = LocalContext.current
    val graph = com.pixelgram.android.LocalGraph.current
    val lat = point.latitude
    val lon = point.longitude
    val coords = "%.5f, %.5f".format(lat, lon)
    val map = remember(graph, message.chatId, lat, lon) { mutableStateOf<TdApi.File?>(null) }
    LaunchedEffect(map) {
        map.value = runCatching { graph.td.send(TdApi.GetMapThumbnailFile(point, 15, 280, 150, 2, message.chatId)) }.getOrNull()
    }
    val path = rememberFilePath(map.value)
    LaunchedEffect(map.value?.id, path) {
        if (path == null) map.value?.let { graph.store.requestFileAsync(it.id) }
    }
    val left = if (live != null) remainingTime(message.date, live) else 0
    val title = venue?.title?.takeIf { it.isNotBlank() }
        ?: stringResource(if (live == null) R.string.content_location else R.string.attach_live_location)
    val detail = when {
        live != null -> if (left > 0) timeLeft(left) else stringResource(R.string.location_ended)
        else -> venue?.address?.takeIf { it.isNotBlank() } ?: coords
    }
    Column(Modifier.width(280.dp)) {
        Surface(
            onClick = {
                val label = Uri.encode(venue?.title ?: coords)
                fun open(url: String) = runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                if (open("geo:$lat,$lon?q=$lat,$lon($label)").isFailure) {
                    open("https://www.openstreetmap.org/?mlat=$lat&mlon=$lon#map=16/$lat/$lon")
                }
            },
            shape = MaterialTheme.shapes.medium,
            color = content.copy(alpha = 0.06f),
            contentColor = content,
        ) {
            Column {
                Box(Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) {
                    if (path != null) AsyncImage(File(path), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Icon(Icons.Rounded.LocationOn, null, Modifier.padding(bottom = 26.dp).size(32.dp), tint = MaterialTheme.colorScheme.error)
                }
                Column(Modifier.padding(10.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    Text(detail, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (left > 0 && message.outgoing) {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            var stopping by remember(message.id) { mutableStateOf(false) }
            androidx.compose.material3.TextButton(
                enabled = !stopping,
                onClick = {
                    stopping = true
                    scope.launch {
                        runCatching { graph.td.send(TdApi.EditMessageLiveLocation(message.chatId, message.id, null, null)) }
                            .onFailure { android.widget.Toast.makeText(context, R.string.location_stop_failed, android.widget.Toast.LENGTH_SHORT).show() }
                        stopping = false
                    }
                },
            ) { Text(stringResource(R.string.location_stop), color = content) }
        }
    }
}

@Composable
private fun ContactCard(contact: TdApi.Contact, content: Color, onOpenUser: (Long) -> Unit) {
    val name = listOf(contact.firstName, contact.lastName).filter { it.isNotBlank() }.joinToString(" ")
    InfoCard(Icons.Rounded.Person, name.ifBlank { contact.phoneNumber }, contact.phoneNumber.takeIf { it.isNotBlank() }?.let { if (it.startsWith("+")) it else "+$it" }, content) {
        if (contact.userId != 0L) onOpenUser(contact.userId)
    }
}

@Composable
private fun DiceView(emoji: String, value: Int, content: Color) {
    Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(emoji, fontSize = 64.sp)
        if (value > 0) Text(value.toString(), style = MaterialTheme.typography.titleLarge, color = content)
    }
}

@Composable
private fun StoryCard(story: TdApi.MessageStory, content: Color) {
    InfoCard(Icons.Rounded.AutoStories, stringResource(R.string.content_story), stringResource(R.string.content_story_open), content) {
        com.pixelgram.android.feature.stories.StoryViewer.open(story.storyPosterChatId, listOf(story.storyPosterChatId))
    }
}

@Composable
private fun CallRow(call: TdApi.MessageCall, outgoing: Boolean, content: Color) {
    val preview = call.callPreview(outgoing)
    InfoCard(
        if (preview.unanswered) Icons.AutoMirrored.Rounded.CallMissed else if (call.isVideo) Icons.Rounded.Videocam else Icons.Rounded.Call,
        stringResource(preview.title),
        preview.duration,
        content,
    )
}

@Composable
private fun GiftCard(sticker: TdApi.Sticker?, title: String, subtitle: String, text: String, files: Map<Int, String>, onNeedFile: (Int) -> Unit, content: Color) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(4.dp).width(220.dp).clip(RoundedCornerShape(18.dp)).background(content.copy(alpha = 0.08f)).padding(12.dp),
    ) {
        if (sticker != null) StickerContent(sticker, files, onNeedFile) else Icon(Icons.Rounded.CardGiftcard, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(64.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(subtitle, style = MaterialTheme.typography.labelMedium, color = content.copy(alpha = 0.7f))
        if (text.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun ChecklistView(list: TdApi.Checklist, content: Color) {
    Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp).widthIn(min = 220.dp, max = 300.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(list.title.text, style = MaterialTheme.typography.titleSmall)
        list.tasks.forEach { task ->
            val done = task.completedBy != null
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(if (done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, tint = if (done) MaterialTheme.colorScheme.primary else content.copy(alpha = 0.5f), modifier = Modifier.size(20.dp))
                Text(task.text.text, style = MaterialTheme.typography.bodyMedium, color = if (done) content.copy(alpha = 0.7f) else content)
            }
        }
        val done = list.tasks.count { it.completedBy != null }
        Text(stringResource(R.string.content_checklist_done, done, list.tasks.size), style = MaterialTheme.typography.labelSmall, color = content.copy(alpha = 0.7f))
    }
}

@Composable
internal fun TransferOverlay(fileId: Int, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    if (fileId == 0) return
    val graph = com.pixelgram.android.LocalGraph.current
    val state = graph.store.snapshot.collectAsState().value.progress[fileId] ?: return
    if (!state.active || state.done || state.total <= 0L) return
    val label = "%.1f / %.1f MB".format(state.downloaded / 1_000_000f, state.total / 1_000_000f)
    androidx.compose.foundation.layout.Box(modifier.fillMaxSize()) {
        androidx.compose.material3.Surface(
            shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
            color = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f),
            contentColor = androidx.compose.ui.graphics.Color.White,
            modifier = androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.TopStart).padding(6.dp),
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, modifier = androidx.compose.ui.Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
        }
        if (state.uploaded) {
            androidx.compose.material3.CircularProgressIndicator(
                progress = { (state.downloaded.toFloat() / state.total).coerceIn(0f, 1f) },
                color = androidx.compose.ui.graphics.Color.White,
                trackColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.3f),
                modifier = androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.Center).size(36.dp),
            )
        }
    }
}

@Composable
internal fun DownloadBadge(fileId: Int, modifier: Modifier = Modifier) {
    val graph = com.pixelgram.android.LocalGraph.current
    val state = graph.store.snapshot.collectAsState().value.progress[fileId] ?: return
    if (!state.active || state.done || state.total <= 0L) return
    androidx.compose.material3.Surface(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
        color = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f),
        contentColor = androidx.compose.ui.graphics.Color.White,
        modifier = modifier,
    ) {
        Text(
            "%.0f%%".format(state.downloaded * 100f / state.total),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

internal fun serviceText(context: Context, content: TdApi.MessageContent, sender: String, senderId: Long, name: (Long) -> String): String? {
    fun s(id: Int, vararg args: Any) = context.getString(id, *args)
    return when (content) {
        is TdApi.MessageChatAddMembers -> {
            val ids = content.memberUserIds.toList()
            if (ids.size == 1 && ids[0] == senderId) s(R.string.service_joined, sender) else s(R.string.service_added, sender, ids.joinToString(", ") { name(it) })
        }
        is TdApi.MessageChatJoinFromCommunity -> s(R.string.service_community, sender)
        is TdApi.MessageChatJoinByLink -> s(R.string.service_joined_link, sender)
        is TdApi.MessageChatJoinByRequest -> s(R.string.service_joined_request, sender)
        is TdApi.MessageChatDeleteMember -> if (content.userId == senderId) s(R.string.service_left, sender) else s(R.string.service_removed, sender, name(content.userId))
        is TdApi.MessageChatChangeTitle -> s(R.string.service_title, sender, content.title)
        is TdApi.MessageChatChangePhoto -> s(R.string.service_photo, sender)
        is TdApi.MessageChatDeletePhoto -> s(R.string.service_photo_removed, sender)
        is TdApi.MessagePinMessage -> s(R.string.service_pinned, sender)
        is TdApi.MessageBasicGroupChatCreate -> s(R.string.service_group_created, sender, content.title)
        is TdApi.MessageSupergroupChatCreate -> s(R.string.service_group_created, sender, content.title)
        is TdApi.MessageChatUpgradeTo, is TdApi.MessageChatUpgradeFrom -> s(R.string.service_upgraded)
        is TdApi.MessageScreenshotTaken -> s(R.string.service_screenshot, sender)
        is TdApi.MessageContactRegistered -> s(R.string.service_registered, sender)
        is TdApi.MessageChatSetMessageAutoDeleteTime -> if (content.messageAutoDeleteTime == 0) s(R.string.service_autodelete_off, sender) else s(R.string.service_autodelete, sender, autoDelete(context, content.messageAutoDeleteTime))
        is TdApi.MessageForumTopicCreated -> s(R.string.service_topic_created, sender, content.name)
        is TdApi.MessageForumTopicEdited -> s(R.string.service_topic_edited, sender)
        is TdApi.MessageCustomServiceAction -> content.text
        is TdApi.MessageVideoChatStarted -> s(R.string.service_video_chat_started, sender)
        is TdApi.MessageVideoChatEnded -> s(R.string.service_video_chat_ended, duration(content.duration))
        is TdApi.MessageVideoChatScheduled -> s(R.string.service_video_chat_scheduled, sender)
        is TdApi.MessageInviteVideoChatParticipants -> s(R.string.service_video_chat_invite, sender, content.userIds.joinToString(", ") { name(it) })
        is TdApi.MessageGameScore -> s(R.string.service_game_score, sender, content.score)
        is TdApi.MessagePaymentSuccessful -> s(R.string.service_payment, price(content.totalAmount, content.currency))
        is TdApi.MessageGiftedPremium -> s(R.string.service_premium_gift, name(content.gifterUserId), content.monthCount)
        is TdApi.MessageChatBoost -> s(R.string.service_boost, sender, content.boostCount)
        is TdApi.MessageChatSetTheme -> s(R.string.service_theme, sender)
        is TdApi.MessageChatSetBackground -> s(R.string.service_background, sender)
        is TdApi.MessageBotWriteAccessAllowed -> s(R.string.service_bot_access)
        is TdApi.MessageWebAppDataSent -> s(R.string.service_webapp_data)
        is TdApi.MessageProximityAlertTriggered -> s(R.string.service_proximity, content.distance)
        else -> null
    }
}

private fun autoDelete(context: Context, seconds: Int): String = when {
    seconds % 86400 == 0 -> context.resources.getQuantityString(R.plurals.time_days, seconds / 86400, seconds / 86400)
    seconds % 3600 == 0 -> context.resources.getQuantityString(R.plurals.time_hours, seconds / 3600, seconds / 3600)
    else -> context.resources.getQuantityString(R.plurals.time_minutes, (seconds / 60).coerceAtLeast(1), (seconds / 60).coerceAtLeast(1))
}

private const val VoiceBars = 32
private val VideoNoteSize = 220.dp
internal val StickerSize = 180.dp

@Composable
private fun AnimatedEmojiContent(message: UiMessage, content: TdApi.MessageAnimatedEmoji, files: Map<Int, String>, onNeedFile: (Int) -> Unit) {
    val sticker = content.animatedEmoji?.sticker
    EmojiTapEffect(content.emoji, message, EmojiSize, files, onNeedFile) { tap ->
        Box(tap.size(EmojiSize), contentAlignment = Alignment.Center) {
            if (sticker == null) Text(content.emoji, fontSize = 64.sp)
            else OneShotSticker(sticker, files, onNeedFile, 1, Modifier.fillMaxSize(), fallback = content.emoji) {}
        }
    }
}

@Composable
internal fun OneShotSticker(
    sticker: TdApi.Sticker,
    files: Map<Int, String>,
    onNeedFile: (Int) -> Unit,
    runs: Int,
    modifier: Modifier,
    fallback: String?,
    onStart: () -> Unit = {},
    onEnd: () -> Unit,
) {
    val path = localPath(sticker.sticker, files)
    if (path == null) LaunchedEffect(sticker.sticker.id) { onNeedFile(sticker.sticker.id) }
    if (path == null || sticker.format !is TdApi.StickerFormatTgs) {
        if (path != null) AsyncImage(model = File(path), contentDescription = sticker.emoji, modifier = modifier)
        else if (fallback != null) Box(modifier, contentAlignment = Alignment.Center) { Text(fallback, fontSize = 64.sp) }
        if (fallback == null && path != null) LaunchedEffect(runs) { onStart(); delay(1500); onEnd() }
        return
    }
    val cached = remember(path) { com.pixelgram.android.ui.components.EmojiStickers.cachedTgs(path) }
    val json by androidx.compose.runtime.produceState(cached, path) {
        if (value == null) value = com.pixelgram.android.ui.components.EmojiStickers.tgs(path)
    }
    val text = json ?: return
    val composition by com.airbnb.lottie.compose.rememberLottieComposition(com.airbnb.lottie.compose.LottieCompositionSpec.JsonString(text), cacheKey = "tgs:$path")
    val animatable = com.airbnb.lottie.compose.rememberLottieAnimatable()
    LaunchedEffect(composition, runs) {
        val loaded = composition ?: return@LaunchedEffect
        onStart()
        if (runs > 0) animatable.animate(loaded, iterations = 1, initialProgress = 0f)
        onEnd()
    }
    com.airbnb.lottie.compose.LottieAnimation(composition, { animatable.progress }, modifier = modifier)
}

private val EmojiSize = 128.dp
private const val EffectScale = 3f

@Composable
internal fun LinkPreviewCard(preview: TdApi.LinkPreview, files: Map<Int, String>, onNeedFile: (Int) -> Unit, content: Color) {
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    val accent = MaterialTheme.colorScheme.primary
    val overlay = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.10f)
    val photo: TdApi.Photo? = when (val type = preview.type) {
        is TdApi.LinkPreviewTypeArticle -> type.photo
        is TdApi.LinkPreviewTypePhoto -> type.photo
        is TdApi.LinkPreviewTypeApp -> type.photo
        is TdApi.LinkPreviewTypeWebApp -> type.photo
        is TdApi.LinkPreviewTypeVideo -> type.cover
        is TdApi.LinkPreviewTypeEmbeddedVideoPlayer -> type.thumbnail
        is TdApi.LinkPreviewTypeEmbeddedAudioPlayer -> type.thumbnail
        is TdApi.LinkPreviewTypeEmbeddedAnimationPlayer -> type.thumbnail
        else -> null
    }
    val size = photo?.sizes?.sortedBy { it.width }?.firstOrNull { it.width >= 320 } ?: photo?.sizes?.maxByOrNull { it.width }
    val path = size?.let { localPath(it.photo, files) }
    if (size != null && path == null) LaunchedEffect(size.photo.id) { onNeedFile(size.photo.id) }
    val large = preview.showLargeMedia && photo != null
    Column(
        Modifier
            .padding(start = 10.dp, end = 10.dp, top = 2.dp, bottom = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(overlay)
            .clickable {
                val theme = preview.type as? TdApi.LinkPreviewTypeTheme
                if (theme != null) ThemePreview.open(preview.title, theme)
                else runCatching { uri.openUri(preview.url) }
            }
            .drawBehind { drawRect(androidx.compose.ui.graphics.Color.White, size = androidx.compose.ui.geometry.Size(3.dp.toPx(), this.size.height)) }
            .padding(start = 11.dp, end = 8.dp, top = 6.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f, fill = false)) {
                val site = preview.siteName.ifBlank { preview.displayUrl }
                if (site.isNotBlank()) Text(site, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = content, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (preview.title.isNotBlank()) Text(preview.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = content, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (preview.description.text.isNotBlank()) Text(preview.description.text, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = content.copy(alpha = 0.85f), maxLines = 4, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            if (photo != null && !large) {
                AsyncImage(
                    model = path?.let(::File) ?: photo.minithumbnail?.data,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)),
                )
            }
        }
        androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(1.dp).background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.2f)))
        if (large) {
            val ratio = size?.let { if (it.width > 0 && it.height > 0) (it.width.toFloat() / it.height).coerceIn(0.8f, 2f) else null } ?: 1.6f
            AsyncImage(
                model = path?.let(::File) ?: photo?.minithumbnail?.data,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.padding(top = 4.dp).widthIn(max = 280.dp).fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(10.dp)),
            )
        }
    }
}
