package com.pixelgram.android.feature.chat

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.pixelgram.android.LocalGraph
import com.pixelgram.android.PixelApp
import com.pixelgram.android.feature.profile.DataCenters
import com.pixelgram.android.feature.security.ChatLock
import com.pixelgram.android.feature.security.PasscodeLock
import com.pixelgram.android.ui.theme.PixelTheme
import org.drinkless.tdlib.TdApi
import kotlin.math.roundToInt

internal enum class VideoAction { Reply, Forward, Show, Delete }

internal class VideoRequest(intent: Intent) {
    val fileId = intent.getIntExtra("file", 0)
    val title = intent.getStringExtra("title").orEmpty()
    val caption = intent.getStringExtra("caption").orEmpty()
    val date = intent.getIntExtra("date", 0)
    val dc = intent.getIntExtra("dc", 0)
    val duration = intent.getIntExtra("duration", 0)
    val ratio = intent.getFloatExtra("ratio", 16f / 9f)
    val allowPip = intent.getBooleanExtra("pip", false)
}

internal fun pipAllowed(content: TdApi.MessageContent, chatType: TdApi.ChatType?, locked: Boolean) =
    content is TdApi.MessageVideo && !content.isSecret && chatType != null && chatType !is TdApi.ChatTypeSecret && !locked

@Composable
internal fun rememberVideoLauncher(chat: TdApi.Chat?, title: (UiMessage) -> String, actions: VideoActions): (UiMessage) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<UiMessage?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val message = pending
        pending = null
        if (result.resultCode == Activity.RESULT_OK && message != null) {
            when (result.data?.action) {
                VideoAction.Show.name -> actions.onShowInChat(message)
                VideoAction.Forward.name -> actions.onForward(message)
                VideoAction.Reply.name -> actions.onReply(message)
                VideoAction.Delete.name -> actions.onDelete(message)
            }
        }
    }
    return open@{ message ->
        val content = message.content as? TdApi.MessageVideo ?: return@open
        val video = content.video
        val intent = Intent(context, VideoActivity::class.java).apply {
            putExtra("file", video.video.id)
            putExtra("title", title(message))
            putExtra("caption", message.text)
            putExtra("date", message.date)
            putExtra("dc", DataCenters.fromRemoteId(video.video.remote?.id))
            putExtra("duration", video.duration)
            putExtra("pip", pipAllowed(content, chat?.type, ChatLock.enabled(context, chat?.id ?: message.chatId)))
            if (video.width > 0 && video.height > 0) putExtra("ratio", video.width.toFloat() / video.height)
        }
        VoicePlayer.pause()
        pending = message
        launcher.launch(intent)
    }
}

internal fun pipAspectRatio(ratio: Float): Rational =
    Rational(((ratio.takeIf { it.isFinite() && it > 0f } ?: 1f).coerceIn(0.42f, 2.38f) * 1000).roundToInt(), 1000)

class VideoActivity : ComponentActivity(), Player.Listener {
    internal var compact by mutableStateOf(false)
        private set
    internal var videoRatio by mutableFloatStateOf(1f)
        private set
    private var player: ExoPlayer? = null
    private var supportsPip = false
    private var bounds: Rect? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(com.pixelgram.android.feature.settings.AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val request = VideoRequest(intent)
        if (request.fileId == 0 || PasscodeLock.locked || (savedInstanceState != null && PasscodeLock.enabled(this))) {
            finish()
            return
        }
        enableEdgeToEdge()
        compact = isInPictureInPictureMode
        supportsPip = request.allowPip && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        videoRatio = request.ratio.takeIf { it.isFinite() && it > 0f } ?: 1f
        val graph = (application as PixelApp).graph
        val playback = streamingPlayer(this, graph, request.fileId)
        player = playback
        playback.addListener(this)
        if (savedInstanceState != null) {
            playback.seekTo(savedInstanceState.getLong("position"))
            playback.playWhenReady = savedInstanceState.getBoolean("playing")
        }
        setContent {
            val appearance by graph.appearance.state.collectAsState()
            PixelTheme(appearance) {
                CompositionLocalProvider(LocalGraph provides graph) { VideoViewerHost(playback, request) }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        player?.let {
            outState.putLong("position", it.currentPosition)
            outState.putBoolean("playing", it.isPlaying)
        }
        super.onSaveInstanceState(outState)
    }

    internal fun complete(action: VideoAction) {
        setResult(RESULT_OK, Intent(action.name))
        finish()
    }

    internal fun updateVideoBounds(rect: Rect) {
        if (rect.isEmpty || bounds == rect) return
        bounds = rect
        updatePip()
    }

    private fun canEnter() = supportsPip && !isFinishing && !PasscodeLock.locked && player?.isPlaying == true

    private fun params() = PictureInPictureParams.Builder().apply {
        setAspectRatio(pipAspectRatio(videoRatio))
        bounds?.let { setSourceRectHint(it) }
        if (Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(canEnter())
    }.build()

    private fun updatePip() {
        if (supportsPip && !isFinishing && !compact) runCatching { setPictureInPictureParams(params()) }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) = updatePip()

    override fun onVideoSizeChanged(videoSize: VideoSize) {
        if (videoSize.width <= 0 || videoSize.height <= 0) return
        videoRatio = (videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height).takeIf { it.isFinite() && it > 0f } ?: return
        updatePip()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < 31 && canEnter()) runCatching { enterPictureInPictureMode(params()) }
    }

    override fun onPictureInPictureModeChanged(inPip: Boolean, config: Configuration) {
        super.onPictureInPictureModeChanged(inPip, config)
        compact = inPip
        if (!inPip) updatePip()
    }

    override fun onStart() {
        super.onStart()
        if (PasscodeLock.locked) finish()
    }

    override fun onStop() {
        player?.pause()
        if (compact || PasscodeLock.enabled(this)) finish()
        super.onStop()
    }

    override fun onDestroy() {
        player?.removeListener(this)
        player?.release()
        player = null
        super.onDestroy()
    }
}
