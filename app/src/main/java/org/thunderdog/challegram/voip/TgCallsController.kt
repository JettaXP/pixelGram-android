package org.thunderdog.challegram.voip

import org.drinkless.tdlib.TdApi

internal class CallConfiguration(
    @JvmField val state: TdApi.CallStateReady,
    @JvmField val isOutgoing: Boolean,
    @JvmField val persistentStateFilePath: String
) {
    @JvmField val connectTimeoutMs = 30000L
    @JvmField val packetTimeoutMs = 20000L
    @JvmField val dataSavingOption = 0
    @JvmField val logFilePath = ""
    @JvmField val statsLogFilePath = ""
    @JvmField val enableAcousticEchoCanceler = true
    @JvmField val enableNoiseSuppressor = true
    @JvmField val enableAutomaticGainControl = true
    @JvmField val enableStunMarking = false
    @JvmField val forceTcp = false
    @JvmField val proxy: Socks5Proxy? = null
}

internal class Socks5Proxy
internal class NetworkStats(val sent: Long, val received: Long, val mobileSent: Long, val mobileReceived: Long)

internal class CallOptions(@JvmField val isMicDisabled: Boolean) {
    @JvmField val networkType = 0
    @JvmField val audioGainControlEnabled = true
    @JvmField val echoCancellationStrength = 1
}

internal class TgCallsController(
    @JvmField val configuration: CallConfiguration,
    private val state: (Int) -> Unit,
    private val emit: (ByteArray) -> Unit
) {
    private var ptr = 0L
    private external fun newInstance(version: String, config: CallConfiguration, options: CallOptions): Long
    private external fun processIncomingSignalingData(ptr: Long, data: ByteArray)
    private external fun updateMicrophoneDisabled(ptr: Long, muted: Boolean)
    private external fun setReceiver(ptr: Long, sink: org.webrtc.VideoSink)
    private external fun setCapture(ptr: Long, source: com.pixelgram.android.calls.VideoSource?, screen: Boolean)
    fun receiveVideo(sink: org.webrtc.VideoSink) = setReceiver(ptr, sink)
    fun publish(source: com.pixelgram.android.calls.VideoSource?) = setCapture(ptr, source, source?.screen == true)
    private external fun destroyInstance(ptr: Long)
    private fun handleStateChange(value: Int) = state(value)
    private fun handleEmittedSignalingData(data: ByteArray) = emit(data)
    private fun handleSignalBarsChange(value: Int) = Unit
    private fun handleAudioLevelChange(value: Float) = Unit
    private fun handleRemoteMediaStateChange(audio: Int, video: Int) = Unit
    private fun handleStop(stats: NetworkStats?, log: String?) = Unit

    fun start(muted: Boolean) {
        ptr = newInstance(configuration.state.protocol.libraryVersions.first(), configuration, CallOptions(muted))
        check(ptr != 0L)
    }

    fun receive(data: ByteArray) = processIncomingSignalingData(ptr, data)
    fun mute(value: Boolean) = updateMicrophoneDisabled(ptr, value)
    fun close() {
        if (ptr != 0L) destroyInstance(ptr)
        ptr = 0L
    }
}
