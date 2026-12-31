package com.pixelgram.android.calls

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import com.pixelgram.android.AppGraph
import com.pixelgram.android.PixelApp
import com.pixelgram.android.R

class EndVoiceCall : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val calls = (context.applicationContext as PixelApp).graph.calls
        calls.current?.takeIf { it.id == intent.getIntExtra("end", -1) || it.user == intent.getLongExtra("outgoing", -1) && it.outgoing }
            ?.let { calls.end(it) }
    }
}

class VoiceService : Service() {
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val graph = (application as PixelApp).graph
        val session = graph.calls.current
        if (session == null || session.finished) stopSelf()
        else {
            cancel(this)
            active = this
            try {
                promote(session, session.cameraRequested, false)
            } catch (_: SecurityException) {
                graph.calls.end(session, true)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    internal fun promote(session: VoiceSession, camera: Boolean, screen: Boolean) {
        val note = notification(this, (application as PixelApp).graph, session, false)
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (camera) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            if (screen) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            startForeground(4252, note, types)
        } else startForeground(4252, note)
    }

    override fun onDestroy() {
        if (active === this) active = null
        super.onDestroy()
    }

    companion object {
        internal var active: VoiceService? = null
            private set
        internal fun ring(context: Context, graph: AppGraph, session: VoiceSession) {
            val manager = context.getSystemService(NotificationManager::class.java)
            runCatching { manager.notify(4251, notification(context, graph, session, true)) }
        }

        fun cancel(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(4251)

        private fun notification(context: Context, graph: AppGraph, session: VoiceSession, incoming: Boolean): Notification {
            val channel = if (incoming) "incoming_voice" else "ongoing_voice"
            val importance = if (incoming) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_LOW
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(channel, context.getString(R.string.voice_calls), importance).apply {
                if (incoming) {
                    setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
                    enableVibration(true)
                }
            })
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val open = PendingIntent.getActivity(context, 1, VoiceActivity.intent(context), flags)
            val hang = PendingIntent.getBroadcast(context, session.id, Intent(context, EndVoiceCall::class.java)
                .putExtra("end", session.id).putExtra("outgoing", if (session.outgoing) session.user else -1L), flags)
            val person = Person.Builder().setName(graph.store.snapshot.value.users[session.user]?.name ?: "pixelGram").build()
            return NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_pixelgram)
                .setContentIntent(open).setOngoing(true).setCategory(NotificationCompat.CATEGORY_CALL)
                .apply {
                    if (incoming) {
                        val accept = PendingIntent.getActivity(context, session.id, VoiceActivity.intent(context)
                            .setAction("answer").putExtra("answer", session.id), flags)
                        setFullScreenIntent(open, true)
                        setStyle(NotificationCompat.CallStyle.forIncomingCall(person, hang, accept).setIsVideo(session.video))
                    } else setStyle(NotificationCompat.CallStyle.forOngoingCall(person, hang))
                }.build()
        }
    }
}
