package com.pixelgram.android.calls

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import com.pixelgram.android.*
import com.pixelgram.android.R
import com.pixelgram.android.ui.theme.PixelTheme

class VoiceActivity : ComponentActivity() {
    private val graph get() = (application as PixelApp).graph
    private val calls get() = graph.calls
    private var pending by mutableStateOf(false)
    private var answerId = 0
    private var videoFor: VoiceSession? = null
    private val screen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val session = videoFor
        if (session != null && session === calls.current && result.resultCode == RESULT_OK) {
            result.data?.let { calls.publish(session, it) }
        }
        videoFor = null
    }
    private val camera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val session = videoFor
        if (granted && session != null && session === calls.current) calls.publish(session, null)
        videoFor = null
    }
    private val microphone = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
        val granted = permissions[Manifest.permission.RECORD_AUDIO] == true
        pending = false
        if (granted) proceed()
        else {
            android.widget.Toast.makeText(this, R.string.voice_permission, android.widget.Toast.LENGTH_SHORT).show()
            if (calls.current == null) finish()
        }
    }

    private fun proceed() {
        val session = calls.current
        if (session != null) {
            if (session.id == answerId && session.phase == Phase.Incoming) {
                session.cameraRequested = session.video && cameraGranted()
                calls.accept(session)
            }
        } else if (answerId == 0) intent.getLongExtra("dial", 0).takeIf { it > 0 }?.let { calls.dial(it, intent.getBooleanExtra("video", false) && cameraGranted()) }
    }

    private fun cameraGranted() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun request(id: Int) {
        answerId = id
        val video = calls.current?.video ?: intent.getBooleanExtra("video", false)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED && (!video || cameraGranted())) proceed()
        else {
            pending = true
            microphone.launch(if (video) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
                else arrayOf(Manifest.permission.RECORD_AUDIO))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasExtra("answer")) request(intent.getIntExtra("answer", -1))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            if (calls.current == null && intent.hasExtra("dial")) request(0)
            else if (intent.hasExtra("answer")) request(intent.getIntExtra("answer", -1))
        } else {
            pending = savedInstanceState.getBoolean("pending")
            answerId = savedInstanceState.getInt("answer")
        }
        setContent {
            val session = calls.current
            if (session == null) {
                if (!pending) LaunchedEffect(Unit) { finish() }
                return@setContent
            }
            val appearance by graph.appearance.state.collectAsState()
            val snapshot by graph.store.snapshot.collectAsState()
            val user = snapshot.users[session.user]
            PixelTheme(appearance) {
                VoiceScreen(session, user?.name ?: "pixelGram", user?.localPhoto ?: snapshot.files[user?.photoFileId ?: 0],
                    user?.minithumb, appearance.callButtons, { request(session.id) }, { calls.end(session) },
                    { calls.toggleSpeaker(session) }, {
                        calls.end(session)
                        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                            .putExtra(com.pixelgram.android.notify.Notifier.ExtraChat, session.user))
                        finish()
                    }, camera = {
                        if (session.source != null) calls.stopVideo(session)
                        else if (cameraGranted()) calls.publish(session, null)
                        else {
                            videoFor = session
                            camera.launch(Manifest.permission.CAMERA)
                        }
                    }, share = {
                        if (session.source?.screen == true) calls.stopVideo(session)
                        else {
                            videoFor = session
                            screen.launch(getSystemService(android.media.projection.MediaProjectionManager::class.java).createScreenCaptureIntent())
                        }
                    })
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("pending", pending)
        outState.putInt("answer", answerId)
        super.onSaveInstanceState(outState)
    }

    companion object {
        fun intent(context: Context) = Intent(context, VoiceActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
