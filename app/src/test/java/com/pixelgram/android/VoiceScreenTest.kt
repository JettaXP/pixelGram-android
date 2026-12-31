package com.pixelgram.android

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.calls.*
import com.pixelgram.android.feature.auth.Intro
import com.pixelgram.android.ui.theme.PixelTheme
import java.io.File
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import kotlinx.coroutines.cancel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-w412dp-h800dp-xhdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VoiceScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun capture(name: String) {
        val dir = File(System.getProperty("screens.dir") ?: "build/screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun incomingModesAndOutgoing() {
        val graph = AppGraph(ApplicationProvider.getApplicationContext<Application>(), true)
        val session = VoiceSession(55, false, 1)
        var buttons by mutableStateOf(false)
        var action = ""
        rule.setContent {
            PixelTheme(graph.appearance.state.collectAsState().value) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    VoiceScreen(session, "Alex Morgan", null, null, buttons, { action = "answer" }, { action = "end" }, {}, {})
                }
            }
        }
        capture("incoming")
        rule.onNodeWithText("Answer").performTouchInput { swipeLeft() }
        rule.onRoot().performTouchInput { swipe(androidx.compose.ui.geometry.Offset(width*.5f, height*.89f), androidx.compose.ui.geometry.Offset(width*.9f, height*.89f)) }
        rule.runOnIdle { assertEquals("answer", action); buttons = true }
        capture("buttons")
        rule.onNodeWithContentDescription("Decline").performClick()
        rule.runOnIdle { assertEquals("end", action); session.phase = Phase.Calling }
        capture("outgoing")
        rule.onNodeWithText("Calling…").assertExists()
    }

    @Test fun videoUpdatesRequireAcceptanceAndMatchTheSession() {
        val graph = AppGraph(ApplicationProvider.getApplicationContext<Application>(), true)
        fun update(id: Int, state: TdApi.CallState) {
            graph.td.emit(TdApi.UpdateCall(TdApi.Call(id, 1, 55, false, true, state)))
            rule.waitForIdle()
        }
        try {
            update(18, TdApi.CallStatePending(true, true))
            val session = requireNotNull(graph.calls.current)
            assertEquals(true, session.video)
            update(19, TdApi.CallStateDiscarded())
            update(18, TdApi.CallStateExchangingKeys())
            update(18, TdApi.CallStateReady())
            assertEquals(Phase.Incoming, session.phase)
            assertEquals(null, session.engine)
            update(18, TdApi.CallStateDiscarded())
            assertEquals(Phase.Ended, session.phase)
        } finally {
            graph.scope.cancel()
        }
    }

    @Test fun cookiePlayback() {
        var playing by mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            com.pixelgram.android.feature.player.MorphControls(
                playing, {}, { playing = !playing }, {}, cookie = true,
            )
        }
        rule.mainClock.advanceTimeBy(32)
        rule.onNodeWithContentDescription("Play").performTouchInput { click() }
        rule.mainClock.advanceTimeBy(1000)
        rule.onNodeWithContentDescription("Pause").assertIsDisplayed()
        capture("cookie")
        rule.onNodeWithContentDescription("Pause").performTouchInput { click() }
        rule.mainClock.advanceTimeBy(1000)
        rule.onNodeWithContentDescription("Play").assertIsDisplayed()
        capture("circle")
    }

    @Test fun welcome() {
        var page by mutableIntStateOf(0)
        rule.setContent { Intro(page, false, "Sign in") { page++ } }
        capture("welcome")
        repeat(2) { rule.onNodeWithText("Continue").performClick() }
        rule.onNodeWithText("Sign in").assertExists()
    }
}
