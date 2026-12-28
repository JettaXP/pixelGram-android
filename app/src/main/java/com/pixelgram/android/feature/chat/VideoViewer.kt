package com.pixelgram.android.feature.chat

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Forward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.Surface
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import com.pixelgram.android.ui.components.PressIconButton as IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.graphics.toAndroidRect
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.compose.PlayerSurface
import com.pixelgram.android.AppGraph
import com.pixelgram.android.LocalGraph
import com.pixelgram.android.R
import com.pixelgram.android.td.TdClient
import com.pixelgram.android.ui.components.Icon
import com.pixelgram.android.ui.components.ExpressiveMenu
import com.pixelgram.android.ui.components.PixelSwitch
import com.pixelgram.android.ui.components.MenuEntry
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import java.io.File
import java.io.RandomAccessFile

class VideoActions(
    val onReply: (UiMessage) -> Unit,
    val onForward: (UiMessage) -> Unit,
    val onDelete: (UiMessage) -> Unit,
    val onShowInChat: (UiMessage) -> Unit,
)

internal val LocalOpenVideo = androidx.compose.runtime.compositionLocalOf<(UiMessage) -> Unit> { {} }

@UnstableApi
internal class TdStreamSource(private val td: TdClient, private val fileId: Int) : BaseDataSource(true) {
    private var uri: Uri? = null
    private var file: RandomAccessFile? = null
    private var path: String = ""
    private var position = 0L
    private var remaining = 0L
    private var opened = false

    private fun info(): TdApi.File = try {
        runBlocking { td.send(TdApi.GetFile(fileId)) }
    } catch (e: Exception) {
        throw java.io.IOException("Media file unavailable", e)
    }

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        val current = info()
        val size = if (current.size > 0) current.size else current.expectedSize
        position = dataSpec.position
        remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else (size - position).coerceAtLeast(0L)
        if (!current.local.isDownloadingCompleted) runBlocking { runCatching { td.send(TdApi.DownloadFile(fileId, StreamPriority, position, 0, false)) } }
        opened = true
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        var available = 0L
        var waited = 0
        while (available <= 0L) {
            available = runBlocking { runCatching { td.send(TdApi.GetFileDownloadedPrefixSize(fileId, position)).size }.getOrDefault(0L) }
            if (available > 0L) break
            if (waited % 40 == 0) {
                val current = info()
                if (current.local.isDownloadingCompleted) {
                    available = File(current.local.path).length() - position
                    if (available <= 0) return C.RESULT_END_OF_INPUT
                    break
                }
                if (waited >= 1200) throw java.io.IOException("Timed out waiting for media data")
                runBlocking { runCatching { td.send(TdApi.DownloadFile(fileId, StreamPriority, position, 0, false)) } }
            }
            Thread.sleep(25)
            waited++
            if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException()
        }
        if (file == null || path.isEmpty()) {
            path = info().local.path
            file = try {
                RandomAccessFile(path, "r")
            } catch (e: java.io.FileNotFoundException) {
                val updated = info().local.path
                if (updated == path) throw e
                path = updated
                RandomAccessFile(path, "r")
            }
        }
        val chunk = minOf(length.toLong(), remaining, available).toInt()
        val raf = file ?: return C.RESULT_END_OF_INPUT
        raf.seek(position)
        val read = raf.read(buffer, offset, chunk)
        if (read <= 0) return C.RESULT_END_OF_INPUT
        position += read
        remaining -= read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        runCatching { file?.close() }
        file = null
        path = ""
        uri = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun streamingPlayer(context: Context, graph: AppGraph, fileId: Int): ExoPlayer {
    val factory = DataSource.Factory { TdStreamSource(graph.td, fileId) }
    return ExoPlayer.Builder(context).build().apply {
        setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, true)
        setMediaSource(ProgressiveMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri("tdfile://$fileId")))
        prepare()
        playWhenReady = true
    }
}

@kotlin.OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun VideoActivity.VideoViewerHost(player: ExoPlayer, video: VideoRequest) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val close = { finish() }
    androidx.activity.compose.BackHandler { close() }
    androidx.compose.runtime.key(player) {
        var playing by remember { mutableStateOf(player.playWhenReady) }
        var buffering by remember { mutableStateOf(player.playbackState == Player.STATE_BUFFERING) }
        var position by remember { mutableLongStateOf(0L) }
        var length by remember { mutableLongStateOf(video.duration * 1000L) }
        var speed by remember { mutableFloatStateOf(player.playbackParameters.speed) }
        var loop by remember { mutableStateOf(player.repeatMode == Player.REPEAT_MODE_ONE) }
        var chrome by remember { mutableStateOf(true) }
        var menu by remember { mutableStateOf(false) }
        var settings by remember { mutableStateOf(false) }
        LaunchedEffect(compact) {
            menu = false
            settings = false
            chrome = !compact
        }
        DisposableEffect(player) {
            val listener = object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) {
                    buffering = player.playbackState == Player.STATE_BUFFERING
                    playing = player.playWhenReady && (buffering || player.isPlaying)
                    if (player.duration > 0) length = player.duration
                }
            }
            player.addListener(listener)
            onDispose { player.removeListener(listener) }
        }
        LaunchedEffect(player) {
            while (true) {
                position = player.currentPosition
                delay(ProgressTickMs)
            }
        }
        LaunchedEffect(chrome, playing, menu, settings) {
            if (chrome && playing && !menu && !settings) {
                delay(ChromeHideMs)
                chrome = false
            }
        }
        val dc = video.dc
        val toggle = {
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(0)
                player.play()
            } else if (playing) player.pause() else player.play()
        }
        val dismissScope = rememberCoroutineScope()
        var dragY by remember { mutableFloatStateOf(0f) }
        val dismissLimit = with(LocalDensity.current) { 220.dp.toPx() }
        val dismissProgress = (kotlin.math.abs(dragY) / dismissLimit).coerceIn(0f, 1f)
        val settleVideo: (Boolean) -> Unit = { dismiss ->
            dismissScope.launch {
                val anim = androidx.compose.animation.core.Animatable(dragY)
                if (dismiss) {
                    anim.animateTo(if (dragY >= 0f) anim.value + dismissLimit * 2f else anim.value - dismissLimit * 2f, androidx.compose.animation.core.tween(180)) { dragY = value }
                    close()
                } else {
                    anim.animateTo(0f, androidx.compose.animation.core.spring(stiffness = 600f)) { dragY = value }
                }
            }
        }
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - dismissProgress }.background(Color.Black))
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = dragY
                    val shrink = 1f - dismissProgress * 0.18f
                    scaleX = shrink
                    scaleY = shrink
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { chrome = !chrome },
                        onDoubleTap = { point ->
                            val step = if (point.x < size.width / 2) -SeekStepMs else SeekStepMs
                            player.seekTo((player.currentPosition + step).coerceIn(0L, player.duration.coerceAtLeast(0L)))
                        },
                    )
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onVerticalDrag = { change, amount -> dragY += amount },
                        onDragEnd = { settleVideo(kotlin.math.abs(dragY) > dismissLimit * 0.3f) },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            PlayerSurface(player, Modifier.aspectRatio(videoRatio).onGloballyPositioned {
                if (!compact) updateVideoBounds(it.boundsInWindow().toAndroidRect())
            }, surfaceType = androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW)
            if (buffering) LoadingIndicator(color = Color.White)
            if (!compact) AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.35f))
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                    ) {
                        IconButton(onClick = close) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), tint = Color.White) }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(video.title, color = Color.White, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(viewerDate(context, video.date) + if (dc > 0) ", DC$dc" else "", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        }
                        Box {
                            IconButton(onClick = { settings = true }) { Icon(Icons.Rounded.Settings, stringResource(R.string.viewer_settings), tint = Color.White) }
                            DropdownMenuPopup(expanded = settings, onDismissRequest = { settings = false }) {
                                VideoSettings(speed, loop, onSpeed = {
                                    speed = it
                                    player.playbackParameters = PlaybackParameters(it)
                                }, onLoop = {
                                    loop = it
                                    player.repeatMode = if (it) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                                })
                            }
                        }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.action_menu), tint = Color.White) }
                            val saved = stringResource(R.string.viewer_saved)
                            val waiting = stringResource(R.string.viewer_wait)
                            ExpressiveMenu(menu, { menu = false }, listOf(
                                listOf(
                                    MenuEntry(Icons.Rounded.Download, stringResource(R.string.viewer_save)) {
                                        withVideo(graph, video.fileId, context, waiting) { path -> android.widget.Toast.makeText(context, if (saveVideo(context, File(path))) saved else waiting, android.widget.Toast.LENGTH_SHORT).show() }
                                    },
                                    MenuEntry(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.viewer_open_in)) {
                                        player.pause()
                                        withVideo(graph, video.fileId, context, waiting) { path -> openWith(context, path, Intent.ACTION_VIEW) }
                                    },
                                    MenuEntry(Icons.Rounded.Share, stringResource(R.string.action_share)) {
                                        player.pause()
                                        withVideo(graph, video.fileId, context, waiting) { path -> openWith(context, path, Intent.ACTION_SEND) }
                                    },
                                ),
                                listOf(
                                    MenuEntry(Icons.Rounded.Visibility, stringResource(R.string.viewer_show_in_chat)) { complete(VideoAction.Show) },
                                    MenuEntry(Icons.AutoMirrored.Rounded.Reply, stringResource(R.string.action_reply)) { complete(VideoAction.Reply) },
                                    MenuEntry(Icons.AutoMirrored.Rounded.Forward, stringResource(R.string.action_forward)) { complete(VideoAction.Forward) },
                                ),
                                listOf(MenuEntry(Icons.Rounded.Delete, stringResource(R.string.action_delete), error = true) { complete(VideoAction.Delete) }),
                            ))
                        }
                    }
                    Box(
                        Modifier.align(Alignment.Center).size(72.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.4f)).clickable { toggle() },
                        contentAlignment = Alignment.Center,
                    ) {
                        com.pixelgram.android.feature.player.PlayPauseMorph(playing, 44.dp, Color.White)
                    }
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.35f))
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        if (video.caption.isNotBlank()) Text(video.caption, color = Color.White, style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            com.pixelgram.android.feature.player.WavySeekBar(
                                fraction = if (length > 0) (position.toFloat() / length).coerceIn(0f, 1f) else 0f,
                                onSeek = {
                                    val target = (it * length).toLong()
                                    player.seekTo(target)
                                    position = target
                                },
                                modifier = Modifier.weight(1f),
                                playing = playing,
                                durationMs = length,
                            )
                            Text(
                                clock(position) + " / " + clock(length),
                                color = Color.White,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

private fun withVideo(graph: AppGraph, fileId: Int, context: Context, waiting: String, action: (String) -> Unit) {
    graph.scope.launchMain {
        val file = runCatching { graph.td.send(TdApi.GetFile(fileId)) }.getOrNull()
        if (file?.local?.isDownloadingCompleted == true) action(file.local.path)
        else {
            runCatching { graph.td.send(TdApi.DownloadFile(fileId, StreamPriority, 0, 0, false)) }
            android.widget.Toast.makeText(context, waiting, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

private fun kotlinx.coroutines.CoroutineScope.launchMain(block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) =
    this.launch(kotlinx.coroutines.Dispatchers.Main, block = block)

private fun openWith(context: Context, path: String, action: String) {
    runCatching {
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", File(path))
        val intent = Intent(action).apply {
            if (action == Intent.ACTION_SEND) {
                type = "video/*"
                putExtra(Intent.EXTRA_STREAM, uri)
            } else setDataAndType(uri, "video/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun saveVideo(context: Context, file: File): Boolean = runCatching {
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/pixelGram")
    }
    val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
    context.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } ?: return false
    true
}.getOrDefault(false)

private fun viewerDate(context: Context, seconds: Int): String {
    val date = java.util.Date(seconds * 1000L)
    val clockText = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(date)
    val day = java.util.Calendar.getInstance().apply { setTime(date) }
    val now = java.util.Calendar.getInstance()
    val sameDay = day.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR) && day.get(java.util.Calendar.DAY_OF_YEAR) == now.get(java.util.Calendar.DAY_OF_YEAR)
    return if (sameDay) context.getString(R.string.viewer_today_at, clockText)
    else context.getString(R.string.viewer_date_at, java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(date), clockText)
}

@kotlin.OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun VideoSettings(speed: Float, loop: Boolean, onSpeed: (Float) -> Unit, onLoop: (Boolean) -> Unit) {
    val width = Modifier.width(280.dp)
    DropdownMenuGroup(shapes = MenuDefaults.groupShape(0, 2), modifier = width) {
        MenuDefaults.DropdownMenuGroupLabel { Text(stringResource(R.string.viewer_speed)) }
        val measurer = rememberTextMeasurer()
        val style = MaterialTheme.typography.labelLarge
        val density = LocalDensity.current
        val labelSize = remember(measurer, style, density) {
            val limit = with(density) { 54.dp.roundToPx() }
            (14 downTo 8).firstOrNull { size ->
                Speeds.all { measurer.measure(speedLabel(it), style.copy(fontSize = size.sp), softWrap = false).size.width <= limit }
            } ?: 8
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            Speeds.forEachIndexed { index, value ->
                SegmentedButton(
                    selected = speed == value,
                    onClick = { onSpeed(value) },
                    shape = SegmentedButtonDefaults.itemShape(index, Speeds.size),
                    contentPadding = PaddingValues(vertical = 10.dp),
                    icon = {},
                ) {
                    Text(speedLabel(value), style = style, fontSize = labelSize.sp, lineHeight = (labelSize + 4).sp, maxLines = 1, softWrap = false)
                }
            }
        }
    }
    Spacer(Modifier.height(MenuDefaults.GroupSpacing))
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Surface(
        checked = loop,
        onCheckedChange = onLoop,
        interactionSource = interaction,
        shape = MenuDefaults.trailingGroupShape,
        modifier = width.semantics { role = Role.Switch },
        color = if (pressed) MaterialTheme.colorScheme.secondaryContainer else MenuDefaults.groupStandardContainerColor,
        shadowElevation = MenuDefaults.ShadowElevation,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Repeat, null)
            Text(stringResource(R.string.viewer_loop), Modifier.weight(1f).padding(horizontal = 12.dp))
            PixelSwitch(loop, null)
        }
    }
}

private fun speedLabel(value: Float): String = "${value.toString().removeSuffix(".0")}×"

private val Speeds = listOf(0.5f, 1f, 1.5f, 2f)

private fun clock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(total / 60, total % 60)
}


private const val StreamPriority = 32
private const val ProgressTickMs = 100L
private const val ChromeHideMs = 3000L
private const val SeekStepMs = 10_000L
