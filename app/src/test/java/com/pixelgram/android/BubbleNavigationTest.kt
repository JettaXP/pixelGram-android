package com.pixelgram.android

import android.app.Application
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.nav.AppNavigation
import com.pixelgram.android.nav.ChatKey
import com.pixelgram.android.settings.ThemeMode
import com.pixelgram.android.ui.theme.PixelTheme
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-w412dp-h800dp-xhdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BubbleNavigationTest {
    @get:Rule val rule = createComposeRule()
    private val graph = AppGraph(ApplicationProvider.getApplicationContext<Application>(), offline = true)
    private lateinit var backOwner: OnBackPressedDispatcherOwner
    private var closes = 0

    @After fun close() {
        graph.scope.cancel()
    }

    private fun showBubble() {
        rule.mainClock.autoAdvance = false
        DemoData.fill(graph)
        rule.waitUntil(5000) {
            val snapshot = graph.store.snapshot.value
            snapshot.meId == 1L && snapshot.users[2L]?.name == "Alice" && graph.store.chat(2) != null
        }
        rule.setContent {
            backOwner = checkNotNull(LocalOnBackPressedDispatcherOwner.current)
            val appearance by graph.appearance.state.collectAsState()
            PixelTheme(appearance.copy(themeMode = ThemeMode.Dark, dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    AppNavigation(graph, start = listOf(ChatKey(2)), onBackAtRoot = { closes++ })
                }
            }
        }
        advanceLayout()
        assertChatDisplayed()
        rule.runOnIdle { assertEquals(0, closes) }
    }

    private fun advanceLayout() {
        repeat(20) {
            rule.mainClock.advanceTimeBy(50)
            rule.waitForIdle()
            rule.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes()
        }
    }

    private fun assertChatDisplayed() {
        rule.onNode(hasText("Alice") and hasClickAction()).assertIsDisplayed()
        rule.onNode(hasSetTextAction()).assertIsDisplayed()
        rule.onNodeWithText("Call").assertDoesNotExist()
    }

    @Test fun systemBackReturnsFromProfileThenClosesBubbleAtRoot() {
        showBubble()
        rule.onNode(hasText("Alice") and hasClickAction()).performClick()
        advanceLayout()
        rule.onNodeWithText("Call").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
        rule.runOnIdle { assertEquals(0, closes) }

        rule.runOnUiThread { backOwner.onBackPressedDispatcher.onBackPressed() }
        advanceLayout()
        assertChatDisplayed()
        rule.runOnIdle { assertEquals(0, closes) }

        rule.runOnUiThread { backOwner.onBackPressedDispatcher.onBackPressed() }
        advanceLayout()
        assertChatDisplayed()
        rule.runOnIdle { assertEquals(1, closes) }
    }

    @Test fun visibleHeaderBackAtRootClosesBubbleOnce() {
        showBubble()
        rule.onNodeWithContentDescription("Back").assertIsDisplayed().assertIsEnabled().performClick()
        advanceLayout()
        assertChatDisplayed()
        rule.runOnIdle { assertEquals(1, closes) }
    }

    @Test fun completedSystemGestureReturnsFromProfileAndKeepsChatOpen() {
        showBubble()
        rule.onNode(hasText("Alice") and hasClickAction()).performClick()
        advanceLayout()
        rule.onNodeWithText("Call").assertIsDisplayed()
        startBackGesture()
        rule.runOnUiThread { backOwner.onBackPressedDispatcher.onBackPressed() }
        advanceLayout()
        assertChatDisplayed()
        advanceLayout()
        assertChatDisplayed()
        rule.runOnIdle { assertEquals(0, closes) }
    }

    @Test fun cancelledSystemGestureKeepsProfileOpen() {
        showBubble()
        rule.onNode(hasText("Alice") and hasClickAction()).performClick()
        advanceLayout()
        startBackGesture()
        rule.runOnUiThread { backOwner.onBackPressedDispatcher.dispatchOnBackCancelled() }
        advanceLayout()
        rule.onNodeWithText("Call").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
        rule.runOnIdle { assertEquals(0, closes) }
    }

    private fun startBackGesture() {
        rule.runOnUiThread {
            backOwner.onBackPressedDispatcher.dispatchOnBackStarted(androidx.activity.BackEventCompat(5f, 600f, 0f, androidx.activity.BackEventCompat.EDGE_LEFT))
            backOwner.onBackPressedDispatcher.dispatchOnBackProgressed(androidx.activity.BackEventCompat(360f, 650f, 0.6f, androidx.activity.BackEventCompat.EDGE_LEFT))
        }
        rule.mainClock.advanceTimeBy(160)
        rule.waitForIdle()
    }
}
