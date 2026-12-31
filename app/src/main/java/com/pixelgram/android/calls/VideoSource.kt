package com.pixelgram.android.calls

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.*
import org.webrtc.*

internal class Frames : VideoSink {
    private var target: VideoSink? = null
    var visible by mutableStateOf(false)
    private val main = Handler(Looper.getMainLooper())
    private val hide = Runnable { visible = false }
    @Synchronized fun attach(sink: VideoSink?) { target = sink }
    @Synchronized override fun onFrame(frame: VideoFrame) {
        if (!visible) main.post { visible = true }
        main.removeCallbacks(hide)
        main.postDelayed(hide, 3200)
        val sink = target ?: return
        if (frame.buffer is VideoFrame.TextureBuffer) {
            val buffer = frame.buffer.toI420() ?: return
            try { sink.onFrame(VideoFrame(buffer, frame.rotation, frame.timestampNs)) } finally { buffer.release() }
        } else sink.onFrame(frame)
    }
}

internal class VideoSource(
    private val context: Context,
    private val projection: Intent?,
    val frames: Frames,
    private val stopped: (VideoSource) -> Unit
) {
    val screen = projection != null
    var front by mutableStateOf(true)
    private val main = Handler(Looper.getMainLooper())
    private var capturer: VideoCapturer? = null
    private var helper: SurfaceTextureHelper? = null
    @Volatile private var closed = false

    private fun camera(): VideoCapturer {
        val cameras = if (Camera2Enumerator.isSupported(context)) Camera2Enumerator(context) else Camera1Enumerator(true)
        val id = cameras.deviceNames.firstOrNull { cameras.isFrontFacing(it) } ?: cameras.deviceNames.first()
        front = cameras.isFrontFacing(id)
        return checkNotNull(cameras.createCapturer(id, null))
    }

    private fun failed() {
        main.post { if (!closed) stopped(this) }
    }

    fun start(observer: CapturerObserver) {
        main.post {
            if (closed) return@post
            runCatching {
                val device = if (projection == null) camera() else ScreenCapturerAndroid(projection, object : MediaProjection.Callback() {
                    override fun onStop() = failed()
                })
                capturer = device
                helper = SurfaceTextureHelper.create("pixelGram capture", null)
                device.initialize(checkNotNull(helper), context, object : CapturerObserver {
                    override fun onCapturerStarted(success: Boolean) {
                        observer.onCapturerStarted(success)
                        if (!success) failed()
                    }
                    override fun onCapturerStopped() = observer.onCapturerStopped()
                    override fun onFrameCaptured(frame: VideoFrame) {
                        if (closed) return
                        if (!screen) frames.onFrame(frame)
                        observer.onFrameCaptured(frame)
                    }
                })
                if (screen) {
                    val metrics = context.resources.displayMetrics
                    val scale = minOf(1f, 1280f / maxOf(metrics.widthPixels, metrics.heightPixels))
                    device.startCapture((metrics.widthPixels * scale).toInt() and -2, (metrics.heightPixels * scale).toInt() and -2, 20)
                } else device.startCapture(1280, 720, 30)
            }.onFailure { failed() }
        }
    }

    fun flip() {
        val device = capturer as? CameraVideoCapturer ?: return
        val cameras = if (Camera2Enumerator.isSupported(context)) Camera2Enumerator(context) else Camera1Enumerator(true)
        val id = cameras.deviceNames.firstOrNull { if (front) cameras.isBackFacing(it) else cameras.isFrontFacing(it) } ?: return
        device.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(isFrontCamera: Boolean) { main.post { front = isFrontCamera } }
            override fun onCameraSwitchError(errorDescription: String?) = Unit
        }, id)
    }

    fun close() {
        closed = true
        if (Looper.myLooper() == Looper.getMainLooper()) release() else main.post { release() }
    }

    private fun release() {
        val device = capturer ?: return
        capturer = null
        runCatching { device.stopCapture() }
        device.dispose()
        helper?.dispose()
        helper = null
    }
}
