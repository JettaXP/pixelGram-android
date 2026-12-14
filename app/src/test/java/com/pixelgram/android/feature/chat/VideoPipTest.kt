package com.pixelgram.android.feature.chat

import android.app.Application
import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.MainActivity
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class VideoPipTest {
    @Test fun onlyOrdinaryVideoInUnlockedChatIsEligible() {
        val chat = TdApi.ChatTypePrivate()
        val video = TdApi.MessageVideo()
        assertTrue(pipAllowed(video, chat, false))
        assertFalse(pipAllowed(TdApi.MessageVideoNote(), chat, false))
        assertFalse(pipAllowed(video, chat, true))
        assertFalse(pipAllowed(video, TdApi.ChatTypeSecret(), false))
        assertFalse(pipAllowed(video, null, false))
        video.isSecret = true
        assertFalse(pipAllowed(video, chat, false))
    }

    @Test fun viewerHandlesSizeChangesAndChatDoesNotEnterPip() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        fun info(type: Class<*>) = app.packageManager.getActivityInfo(ComponentName(app, type), 0)
        val viewer = info(VideoActivity::class.java)
        assertFalse(viewer.exported)
        val required = ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE
        assertEquals(required, viewer.configChanges and required)
        val pipFlag = ActivityInfo::class.java.getField("FLAG_SUPPORTS_PICTURE_IN_PICTURE").getInt(null)
        assertEquals(0, info(MainActivity::class.java).flags and pipFlag)
        assertEquals(pipFlag, viewer.flags and pipFlag)
    }

    @Test fun extremeRatiosStayWithinAndroidLimits() {
        for (ratio in listOf(Float.NaN, Float.POSITIVE_INFINITY, 0f, 0.01f, 8f, 1.8f)) {
            assertTrue(pipAspectRatio(ratio).toFloat() in (1f / 2.39f)..2.39f)
        }
        assertEquals(1.8f, pipAspectRatio(1.8f).toFloat(), 0.001f)
    }
}
