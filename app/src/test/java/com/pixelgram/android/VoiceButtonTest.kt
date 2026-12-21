package com.pixelgram.android

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.feature.chat.MediaRecorderUi
import com.pixelgram.android.feature.chat.VoiceButton
import com.pixelgram.android.ui.theme.PixelTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class VoiceButtonTest {
    @get:Rule val rule = createComposeRule()

    private class Recorder : MediaRecorderUi {
        override var active = false
        override var locked = false
        override var drag = 0f
        override val level = 0f
        override val elapsed = 0L
        var sent = 0
        override fun start(): Boolean { active = true; return true }
        override fun finish() { if (active) sent++; active = false }
        override fun cancel() { active = false }
    }

    @Test fun tapChangesRecorderAndHoldRequestsCameraOnlyInVideoMode() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val video = mutableStateOf(false)
        val audio = Recorder()
        val camera = Recorder()
        var allowed = false
        val requests = mutableListOf<Boolean>()
        rule.setContent {
            PixelTheme(com.pixelgram.android.settings.AppearanceSettings()) {
                val mode = video.value
                VoiceButton(if (mode) camera else audio, mode,
                    hasPermission = { allowed },
                    onRequestPermission = { requests.add(mode) },
                    onTap = { video.value = !mode })
            }
        }
        val mic = rule.onNodeWithContentDescription(context.getString(R.string.voice_record))
        val cam = rule.onNodeWithContentDescription(context.getString(R.string.preview_video_note))
        mic.performTouchInput { click() }
        cam.performTouchInput { longClick(durationMillis = 700) }
        assertEquals(listOf(true), requests)
        allowed = true
        cam.performTouchInput { longClick(durationMillis = 700) }
        assertEquals(1, camera.sent)
        assertEquals(0, audio.sent)
        cam.performTouchInput { click() }
        mic.performTouchInput { longClick(durationMillis = 700) }
        assertEquals(1, audio.sent)
    }
}
