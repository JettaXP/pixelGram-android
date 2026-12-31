package com.pixelgram.android.calls

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import androidx.compose.runtime.*
import com.pixelgram.android.AppGraph
import com.pixelgram.android.notify.AppVisibility
import kotlinx.coroutines.*
import org.drinkless.tdlib.TdApi
import org.thunderdog.challegram.N
import org.thunderdog.challegram.voip.*

internal enum class Phase { Incoming, Calling, Ringing, Connecting, Active, Failed, Ended }

internal class VoiceSession(val user: Long, val outgoing: Boolean, var id: Int = 0, val video: Boolean = false) {
    var phase by mutableStateOf(if (outgoing) Phase.Calling else Phase.Incoming)
    var accepted = outgoing
    var cameraRequested = video && outgoing
    val remote = Frames()
    var source by mutableStateOf<VideoSource?>(null)
    var started = 0L
    var muted by mutableStateOf(false)
    var speaker by mutableStateOf(video)
    var engine: TgCallsController? = null
    val buffered = ArrayDeque<ByteArray>()
    val finished get() = phase == Phase.Failed || phase == Phase.Ended
    fun seconds() = if (started == 0L) 0 else ((SystemClock.elapsedRealtime() - started) / 1000).toInt()
}

internal class VoiceCalls(private val context: Context, private val graph: AppGraph) {
    private val td = graph.td
    private val main = CoroutineScope(graph.scope.coroutineContext + Dispatchers.Main)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val service = Intent(context, VoiceService::class.java)
    private var routing = false
    var current by mutableStateOf<VoiceSession?>(null)
        private set

    init {
        main.launch(start = CoroutineStart.UNDISPATCHED) {
            td.updates.collect { update ->
                when (update) {
                    is TdApi.UpdateCall -> updateCall(update.call)
                    is TdApi.UpdateNewCallSignalingData -> current?.takeIf { it.id == update.callId && !it.finished }?.let {
                        it.engine?.receive(update.data) ?: it.buffered.addLast(update.data)
                    }
                    is TdApi.UpdateAuthorizationState -> if (update.authorizationState is TdApi.AuthorizationStateClosing ||
                        update.authorizationState is TdApi.AuthorizationStateLoggingOut) current?.let { end(it) }
                }
            }
        }
    }

    private val protocol by lazy {
        System.loadLibrary("tgcallsjni")
        org.webrtc.ContextUtils.initialize(context)
        val versions = N.getTgCallsVersions()
        check(versions.isNotEmpty())
        TdApi.CallProtocol(false, true, 65, 92, versions)
    }

    fun dial(user: Long, video: Boolean) {
        if (current != null) return
        val session = VoiceSession(user, true, video = video)
        current = session
        connect(session)
    }

    fun accept(session: VoiceSession) {
        if (session === current && session.phase == Phase.Incoming) connect(session)
    }

    private fun connect(session: VoiceSession) {
        session.accepted = true
        if (!session.outgoing) session.phase = Phase.Connecting
        main.launch {
            try {
                context.startForegroundService(service)
                val offered = withContext(Dispatchers.IO) { protocol }
                if (session !== current || session.finished) return@launch
                if (session.outgoing) {
                    val call = td.send(TdApi.CreateCall(session.user, offered, session.video))
                    if (session !== current || session.finished) discard(call.id, 0, false, session.video)
                    else if (session.id == 0) session.id = call.id
                } else td.send(TdApi.AcceptCall(session.id, offered))
            } catch (_: Exception) {
                end(session, true)
            } catch (_: LinkageError) {
                end(session, true)
            }
        }
    }

    private fun updateCall(call: TdApi.Call) {
        var session = current
        if (session == null) {
            if (call.isOutgoing || call.state !is TdApi.CallStatePending) return
            session = VoiceSession(call.userId, false, call.id, call.isVideo)
            current = session
            VoiceService.ring(context, graph, session)
            if (AppVisibility.foreground) context.startActivity(VoiceActivity.intent(context))
            return
        }
        if (session.finished || call.isOutgoing != session.outgoing || call.userId != session.user) return
        if (session.id == 0) session.id = call.id
        if (call.id != session.id) return
        when (val state = call.state) {
            is TdApi.CallStatePending -> if (session.outgoing && state.isReceived) session.phase = Phase.Ringing
            is TdApi.CallStateExchangingKeys -> if (session.accepted) session.phase = Phase.Connecting
            is TdApi.CallStateReady -> if (session.engine == null && session.accepted) {
                runCatching { startAudio(session, state) }.onFailure { end(session, true) }
            }
            is TdApi.CallStateError -> finish(session, true)
            is TdApi.CallStateDiscarded, is TdApi.CallStateHangingUp -> finish(session, false)
        }
    }

    private fun startAudio(session: VoiceSession, ready: TdApi.CallStateReady) {
        session.phase = Phase.Connecting
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        routing = true
        audio.isSpeakerphoneOn = session.speaker
        val config = CallConfiguration(ready, session.outgoing, context.cacheDir.resolve("voice-${td.accountId}").path)
        val engine = TgCallsController(config, { value ->
            main.launch {
                if (session === current && !session.finished) when (value) {
                    3 -> {
                        if (session.started == 0L) session.started = SystemClock.elapsedRealtime()
                        session.phase = Phase.Active
                    }
                    4 -> end(session, true)
                    5 -> session.phase = Phase.Connecting
                }
            }
        }, { bytes ->
            main.launch {
                if (session === current && !session.finished) td.fire(TdApi.SendCallSignalingData(session.id, bytes))
            }
        })
        engine.start(session.muted)
        session.engine = engine
        engine.receiveVideo(session.remote)
        if (session.cameraRequested) publish(session, null)
        while (session.buffered.isNotEmpty()) engine.receive(session.buffered.removeFirst())
    }

    fun publish(session: VoiceSession, projection: Intent?) {
        if (session !== current || session.finished) return
        val engine = session.engine ?: return
        stopVideo(session)
        val source = VideoSource(context, projection, Frames()) { failed ->
            if (session.source === failed) stopVideo(session)
        }
        runCatching {
            checkNotNull(VoiceService.active).promote(session, !source.screen, source.screen)
            session.source = source
            engine.publish(source)
        }.onFailure { stopVideo(session) }
    }

    fun stopVideo(session: VoiceSession) {
        if (session.source == null) return
        session.source?.close()
        session.source = null
        session.engine?.publish(null)
        VoiceService.active?.promote(session, false, false)
    }

    fun toggleSpeaker(session: VoiceSession) {
        session.speaker = !session.speaker
        if (routing) audio.isSpeakerphoneOn = session.speaker
    }

    fun end(session: VoiceSession, failed: Boolean = false) {
        if (session !== current || session.finished) return
        if (session.id != 0) discard(session.id, session.seconds(), failed, session.video)
        finish(session, failed)
    }

    private fun discard(id: Int, duration: Int, failed: Boolean, video: Boolean) {
        td.fire(TdApi.DiscardCall(id, failed, "", duration, video, 0))
    }

    private fun finish(session: VoiceSession, failed: Boolean) {
        session.phase = if (failed) Phase.Failed else Phase.Ended
        session.source?.close()
        session.source = null
        session.buffered.clear()
        session.engine?.close()
        session.engine = null
        if (routing) {
            audio.isSpeakerphoneOn = false
            audio.mode = AudioManager.MODE_NORMAL
            routing = false
        }
        context.stopService(service)
        VoiceService.cancel(context)
        main.launch {
            delay(if (failed) 2200L else 850L)
            if (current === session) current = null
        }
    }
}
