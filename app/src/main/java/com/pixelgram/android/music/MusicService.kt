package com.pixelgram.android.music

import android.content.Intent
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

class MusicService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onCreate() {
        super.onCreate()
        val music = (application as? com.pixelgram.android.PixelApp)?.graph?.music
        if (music != null) {
            session = runCatching { MediaSession.Builder(this, music.sessionPlayer()).build() }.getOrNull()
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // keep playing when the app task is swiped away
    }

    override fun onDestroy() {
        // release the session only; the player belongs to MusicPlayer
        session?.let { runCatching { it.release() } }
        session = null
        startedService = false
        super.onDestroy()
    }

    companion object {
        @Volatile private var startedService = false
        fun start(context: android.content.Context) {
            if (startedService) return
            startedService = true
            runCatching { context.startService(Intent(context, MusicService::class.java)) }
        }
    }
}
