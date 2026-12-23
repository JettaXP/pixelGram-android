package com.pixelgram.android.feature.chat

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkInfo
import android.net.Uri
import android.os.PowerManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.AppGraph
import com.pixelgram.android.LocalGraph
import com.pixelgram.android.settings.AppearanceSettings
import com.pixelgram.android.ui.theme.PixelTheme
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowNetworkInfo
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-w412dp-h800dp-xhdpi", application = Application::class, shadows = [VideoAutoplayTest.NoRemoteNetwork::class, VideoAutoplayTest.ObservedPlayerBuilder::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VideoAutoplayTest {
    @get:Rule val rule = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(context, offline = true)
    private val files = mutableStateMapOf<Int, String>()
    private val lifecycleOwner = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }
    private val muteButton = hasClickAction() and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
    private val firstPath get() = File(context.cacheDir, "autoplay-first.mp4").path
    private val secondPath get() = File(context.cacheDir, "autoplay-second.mp4").path

    @Implements(com.pixelgram.android.pixel.PixelRemote::class, isInAndroidSdk = false)
    class NoRemoteNetwork {
        @Implementation fun refresh() {}
    }

    @Implements(ExoPlayer.Builder::class, isInAndroidSdk = false)
    class ObservedPlayerBuilder {
        @RealObject lateinit var builder: ExoPlayer.Builder

        @Implementation fun build(): ExoPlayer =
            Shadow.directlyOn<ExoPlayer, ExoPlayer.Builder>(builder, ExoPlayer.Builder::class.java, "build").also { players.add(it) }

        companion object {
            val players = mutableListOf<ExoPlayer>()
        }
    }

    @Before fun allowAutoplay() {
        ObservedPlayerBuilder.players.clear()
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        shadowOf(connectivity).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, ConnectivityManager.TYPE_WIFI, 0, true, true))
        shadowOf(connectivity).setRestrictBackgroundStatus(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED)
        shadowOf(context.getSystemService(PowerManager::class.java)).setIsPowerSaveMode(false)
        assertFalse(connectivity.isActiveNetworkMetered)
        rule.runOnUiThread { lifecycleOwner.lifecycle.currentState = Lifecycle.State.RESUMED }
        rule.mainClock.autoAdvance = false
    }

    @After fun close() {
        rule.runOnUiThread { lifecycleOwner.lifecycle.currentState = Lifecycle.State.DESTROYED }
        graph.scope.cancel()
    }

    private fun showVideo() {
        val video = TdApi.Video().apply {
            width = 320
            height = 180
            duration = 12
            this.video = TdApi.File().apply {
                id = 7
                local = TdApi.LocalFile().apply { path = "" }
            }
        }
        val message = UiMessage(1, 42, false, 3600, "", emptyList(), TdApi.MessageVideo().apply { this.video = video }, 0,
            pending = false, failed = false, edited = false, read = true, service = false,
            mediaFileId = 7, mediaThumb = null, mediaWidth = 320, mediaHeight = 180)
        rule.setContent {
            PixelTheme(AppearanceSettings(dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph, LocalLifecycleOwner provides lifecycleOwner) {
                    Surface {
                        Box(Modifier.size(320.dp, 180.dp)) {
                            RichContent(message, files.toMap(), {}, MaterialTheme.colorScheme.onSurface, {}, {})
                        }
                    }
                }
            }
        }
        advanceAutoplay()
    }

    private fun advanceAutoplay() {
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
    }

    private fun activePlayer(path: String): ExoPlayer = rule.runOnIdle {
        val active = ObservedPlayerBuilder.players.filterNot { it.isReleased }
        assertEquals("Expected one active inline player for $path", 1, active.size)
        active.single().also {
            assertEquals(Uri.fromFile(File(path)), it.currentMediaItem?.localConfiguration?.uri)
            assertTrue(it.playWhenReady)
        }
    }

    @Test fun downloadedVideoStartsInlineWithoutMovingBubble() {
        showVideo()
        rule.onNode(muteButton).assertDoesNotExist()
        val preview = rule.onAllNodes(hasClickAction()).assertCountEquals(1)[0].assertIsDisplayed().fetchSemanticsNode().boundsInRoot

        rule.runOnIdle { files[7] = firstPath }
        advanceAutoplay()

        val pill = rule.onNode(muteButton).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(pill.center.x < preview.center.x && pill.center.y < preview.center.y)
        val player = activePlayer(firstPath)
        rule.runOnIdle { assertEquals(0f, player.volume, 0f) }
        rule.onNode(muteButton).performClick()
        advanceAutoplay()
        rule.runOnIdle { assertEquals(1f, player.volume, 0f) }
        assertEquals(preview, rule.onAllNodes(hasClickAction()).assertCountEquals(2)[0].fetchSemanticsNode().boundsInRoot)
    }

    @Test fun replacingLocalVideoRestartsInlineWithoutMovingBubble() {
        files[7] = firstPath
        showVideo()
        rule.onNode(muteButton).assertIsDisplayed()
        val firstPlayer = activePlayer(firstPath)
        rule.onNode(muteButton).performClick()
        advanceAutoplay()
        rule.runOnIdle { assertEquals(1f, firstPlayer.volume, 0f) }
        val playing = rule.onAllNodes(hasClickAction()).assertCountEquals(2)[0].fetchSemanticsNode().boundsInRoot

        rule.runOnIdle { files[7] = secondPath }
        advanceAutoplay()

        rule.onNode(muteButton).assertIsDisplayed()
        val secondPlayer = activePlayer(secondPath)
        rule.runOnIdle { assertEquals(0f, secondPlayer.volume, 0f) }
        assertNotSame(firstPlayer, secondPlayer)
        rule.runOnIdle { assertTrue("The replaced player must be released", firstPlayer.isReleased) }
        assertEquals(playing, rule.onAllNodes(hasClickAction()).assertCountEquals(2)[0].fetchSemanticsNode().boundsInRoot)
    }
}
