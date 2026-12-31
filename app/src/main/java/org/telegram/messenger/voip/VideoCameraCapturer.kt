package org.telegram.messenger.voip

import com.pixelgram.android.calls.VideoSource
import org.webrtc.CapturerObserver

internal class VideoCameraCapturer {
    private lateinit var source: VideoSource
    fun bind(value: VideoSource) { source = value }
    fun init(ptr: Long, front: Boolean) = source.start(nativeGetJavaVideoCapturerObserver(ptr))
    fun onDestroy() = source.close()
    fun onStateChanged(ptr: Long, state: Int) = Unit
    fun onAspectRatioRequested(ratio: Float) = Unit
    private external fun nativeGetJavaVideoCapturerObserver(ptr: Long): CapturerObserver
}
