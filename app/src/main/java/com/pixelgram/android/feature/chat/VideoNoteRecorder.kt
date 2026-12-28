package com.pixelgram.android.feature.chat

import android.annotation.SuppressLint
import android.content.Context
import android.util.Rational
import android.view.Surface
import androidx.camera.core.CameraSelector
import androidx.camera.core.MirrorMode
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material3.FilledTonalIconButton
import com.pixelgram.android.ui.components.Icon
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File

class VideoNote(val path: String, val duration: Int, val length: Int)

class VideoNoteRecorder(private val context: Context, private val owner: LifecycleOwner, private val onDone: (VideoNote) -> Unit) : MediaRecorderUi {
    override var active by mutableStateOf(false)
        private set
    override var locked by mutableStateOf(false)
    override var drag by mutableFloatStateOf(0f)
    override var level by mutableFloatStateOf(0f)
        private set
    override var elapsed by mutableLongStateOf(0L)
        private set

    var preview: Preview? by mutableStateOf(null)
        private set
    var canFlip by mutableStateOf(false)
        private set
    private var selector = CameraSelector.DEFAULT_BACK_CAMERA
    private var capture: VideoCapture<Recorder>? = null
    private var provider: ProcessCameraProvider? = null
    private var recording: Recording? = null
    private var session = 0
    private var send = false
    private var finishing = false
    private val scope = CoroutineScope(Dispatchers.Main)

    fun prepare() {
        if (capture != null) return
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({ runCatching { provider = future.get() } }, ContextCompat.getMainExecutor(context))
    }

    private fun bind(camera: ProcessCameraProvider) {
        if (capture != null) return
        provider = camera
        val preview = Preview.Builder().build()
        val recorder = Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.SD, androidx.camera.video.FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))).build()
        val video = VideoCapture.Builder(recorder).setMirrorMode(MirrorMode.MIRROR_MODE_ON_FRONT_ONLY).build()
        val back = camera.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
        selector = if (back) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
        camera.bindToLifecycle(owner, selector, group(preview, video))
        this.preview = preview
        capture = video
        canFlip = back && camera.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
    }

    private fun group(preview: Preview, video: VideoCapture<Recorder>) =
        UseCaseGroup.Builder()
            .addUseCase(preview)
            .addUseCase(video)
            .setViewPort(ViewPort.Builder(Rational(1, 1), Surface.ROTATION_0).build())
            .build()

    fun flip() {
        if (!canFlip || !active || recording == null) return
        val camera = provider ?: return
        val view = preview ?: return
        val video = capture ?: return
        val next = if (selector == CameraSelector.DEFAULT_BACK_CAMERA) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        camera.unbind(view, video)
        try {
            camera.bindToLifecycle(owner, next, group(view, video))
            selector = next
        } catch (_: Exception) {
            canFlip = false
            runCatching { camera.bindToLifecycle(owner, selector, group(view, video)) }.onFailure {
                cancel()
                showError()
            }
        }
    }

    override fun start(): Boolean {
        if (active || finishing) return false
        active = true
        send = false
        locked = false
        val id = ++session
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (id != session || !active) return@addListener
            try {
                bind(future.get())
                record(requireNotNull(capture))
            } catch (_: Exception) {
                cancel()
                showError()
            }
        }, ContextCompat.getMainExecutor(context))
        return true
    }

    @androidx.annotation.OptIn(androidx.camera.video.ExperimentalPersistentRecording::class)
    @SuppressLint("MissingPermission")
    private fun record(video: VideoCapture<Recorder>) {
        val target = File(context.cacheDir, "round-${java.util.UUID.randomUUID()}.mp4")
        recording = video.output.prepareRecording(context, FileOutputOptions.Builder(target).build())
            .asPersistentRecording()
            .withAudioEnabled()
            .start(ContextCompat.getMainExecutor(context)) { event ->
                when (event) {
                    is VideoRecordEvent.Status -> if (active) {
                        elapsed = event.recordingStats.recordedDurationNanos / 1_000_000L
                        if (elapsed >= MaxMs) finish()
                    }
                    is VideoRecordEvent.Finalize -> complete(event, target)
                }
            }
    }

    private fun showError() {
        com.pixelgram.android.ui.components.Notice.show(context.getString(com.pixelgram.android.R.string.round_export_failed))
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun complete(event: VideoRecordEvent.Finalize, target: File) {
        val interrupted = active
        reset()
        idle()
        finishing = false
        val millis = event.recordingStats.recordedDurationNanos / 1_000_000L
        if (!send || event.hasError() || millis < 1000L) {
            target.delete()
            if (interrupted || send) showError()
            return
        }
        scope.launch {
            try {
                val path = exportVideo(context, target.absolutePath, VideoEdit(round = true, endMs = minOf(millis, MaxMs)))
                onDone(VideoNote(path, (millis / 1000L).toInt().coerceIn(1, 60), 480))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                showError()
            } finally {
                target.delete()
            }
        }
    }

    override fun finish() {
        if (!active) return
        send = true
        stop()
    }

    override fun cancel() {
        if (!active) return
        send = false
        stop()
    }

    private fun stop() {
        val current = recording
        finishing = current != null
        reset()
        if (current == null) idle() else current.stop()
    }

    private fun reset() {
        recording = null
        active = false
        locked = false
        drag = 0f
        elapsed = 0L
    }

    private fun idle() {
        val cases = listOfNotNull(preview, capture)
        if (cases.isNotEmpty()) provider?.unbind(*cases.toTypedArray())
        canFlip = false
        capture = null
        preview = null
    }

    fun release() {
        cancel()
        send = false
        session++
        idle()
        provider = null
        scope.cancel()
    }

    companion object {
        private const val MaxMs = 60_000L
    }
}

@Composable
fun VideoNoteOverlay(recorder: VideoNoteRecorder) {
    val preview = recorder.preview ?: return
    val shown = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(preview) { shown.animateTo(1f) }
    androidx.compose.ui.window.Popup(
        popupPositionProvider = CenterVideoPreview,
        properties = androidx.compose.ui.window.PopupProperties(focusable = false, dismissOnClickOutside = false),
    ) {
        Box(
            Modifier.size(280.dp).graphicsLayer {
                scaleX = 0.6f + 0.4f * shown.value
                scaleY = 0.6f + 0.4f * shown.value
                alpha = shown.value
            }.clip(CircleShape).border(3.dp, MaterialTheme.colorScheme.primary, CircleShape),
        ) {
            AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    }
                },
                update = { view -> preview.surfaceProvider = view.surfaceProvider },
                modifier = Modifier.fillMaxSize(),
            )
            if (recorder.canFlip && recorder.active) FilledTonalIconButton(
                onClick = recorder::flip,
                modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter).padding(bottom = 14.dp),
            ) {
                Icon(Icons.Rounded.Cameraswitch, androidx.compose.ui.res.stringResource(com.pixelgram.android.R.string.flip_camera))
            }
        }
    }
}


private object CenterVideoPreview : androidx.compose.ui.window.PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize,
    ) = IntOffset((windowSize.width - popupContentSize.width) / 2, (windowSize.height - popupContentSize.height) / 2)
}
