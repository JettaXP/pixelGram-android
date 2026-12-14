package com.pixelgram.android

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.view.drawToBitmap
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.feature.chat.*
import com.pixelgram.android.feature.chats.ChatRemovalDialog
import com.pixelgram.android.feature.main.MainNavigationLayout
import com.pixelgram.android.feature.main.MainTab
import com.pixelgram.android.feature.main.MainTabItem
import com.pixelgram.android.settings.NavBarStyle
import com.pixelgram.android.settings.ThemeMode
import com.pixelgram.android.td.ChatKind
import com.pixelgram.android.ui.components.SegmentPosition
import com.pixelgram.android.ui.components.SettingsSwitch
import com.pixelgram.android.ui.theme.PixelTheme
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-w320dp-h700dp-xhdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MaterialAccessibilityTest {
    @get:Rule val rule = createComposeRule()
    private val graph by lazy { AppGraph(ApplicationProvider.getApplicationContext<Application>(), offline = true) }

    private fun show(content: @Composable () -> Unit) {
        rule.setContent {
            PixelTheme(graph.appearance.state.value.copy(themeMode = ThemeMode.Dark, dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph, content = content)
            }
        }
    }

    private fun captureDialog(name: String) {
        rule.mainClock.advanceTimeBy(600)
        val bitmap = rule.runOnIdle { requireNotNull(ShadowDialog.getLatestDialog().window).decorView.drawToBitmap() }
        val directory = File(System.getProperty("screens.dir") ?: "build/screens").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun leaveAndDeleteHaveDistinctPromptsAndActions() {
        var kinds by mutableStateOf(listOf(ChatKind.Channel))
        var confirmed = 0
        var cancelled = 0
        show { ChatRemovalDialog(kinds, "extraIcons", { cancelled++ }) { confirmed++ } }
        rule.onNodeWithText("Leave this channel?").assertIsDisplayed()
        rule.onNodeWithText("extraIcons").assertIsDisplayed()
        rule.onNodeWithText("Delete").assertDoesNotExist()
        captureDialog("leave-channel")
        rule.onNodeWithText("Cancel").performClick()
        rule.runOnIdle {
            assertEquals(1, cancelled)
            assertEquals(0, confirmed)
            kinds = listOf(ChatKind.Forum)
        }
        rule.onNodeWithText("Leave this group?").assertIsDisplayed()
        rule.onNodeWithText("Leave").performClick()
        rule.runOnIdle {
            assertEquals(1, confirmed)
            kinds = listOf(ChatKind.Private)
        }
        rule.onNodeWithText("Delete this chat?").assertIsDisplayed()
        rule.onNodeWithText("Delete").assertHasClickAction()
        rule.runOnIdle { kinds = listOf(ChatKind.Private, ChatKind.Channel) }
        rule.onNodeWithText("Leave and delete").assertIsDisplayed()
    }

    @Test fun settingsRowHasOneToggleActionAndReportsState() {
        var changes = 0
        show {
            var enabled by remember { mutableStateOf(false) }
            SettingsSwitch("Alerts", enabled, { enabled = it; changes++ }, SegmentPosition.Single)
        }
        rule.onAllNodes(hasClickAction()).assertCountEquals(1)
        val row = rule.onNodeWithText("Alerts")
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)).assertIsOff().performClick()
        row.assertIsOn()
        assertEquals(1, changes)
    }

    @Test fun editorHasNamedToolsAndAccessibleColorChoices() {
        val path = File(ApplicationProvider.getApplicationContext<Application>().cacheDir, "preview.jpg").path
        show { MediaEditScreen(path, PhotoEdit(), false, "", {}, {}, {}, {}, {}) }
        for (name in listOf("Crop", "Draw", "Adjust photo", "Send")) {
            rule.onNodeWithContentDescription(name).assertIsDisplayed().assertHasClickAction().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        }
        rule.onNodeWithContentDescription("Draw").performClick()
        rule.mainClock.advanceTimeBy(600)
        rule.onNodeWithContentDescription("Color palette").performClick()
        rule.onNodeWithContentDescription("Orange").performClick().assertIsOn()
        rule.onNodeWithContentDescription("Red").assertIsOff()
        rule.onNodeWithContentDescription("Text").assertIsDisplayed()
        rule.onNodeWithContentDescription("Sticker").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "en-w800dp-h700dp-xhdpi")
    fun navigationPreservesSelectionWhenTheWindowChangesSize() {
        var width by mutableStateOf(320.dp)
        var visible by mutableStateOf(true)
        val tabs = MainTab.entries.map {
            val icon = if (it == MainTab.Settings) Icons.Rounded.Settings else Icons.Rounded.Chat
            MainTabItem(it, icon, icon, it.name, if (it == MainTab.Chats) 5 else 0)
        }
        show {
            var selected by remember { mutableStateOf(MainTab.Chats) }
            Box(Modifier.width(width)) {
                MainNavigationLayout(tabs, selected, { selected = it }, NavBarStyle.Expressive, visible, 12, 4, 64) { Text("Content") }
            }
        }
        val compact = rule.onAllNodes(hasClickAction()).assertCountEquals(4)
        for (i in 0..3) compact[i].assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.onNodeWithText("Settings").assertIsSelected()
        rule.runOnIdle { width = 600.dp }
        val settings = rule.onNodeWithText("Settings").assertIsSelected().fetchSemanticsNode().boundsInRoot
        val chats = rule.onNodeWithText("Chats").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(settings.top >= chats.bottom && settings.left == chats.left)
        rule.onNodeWithText("Chats").performClick().assertIsSelected()
        rule.runOnIdle { visible = false }
        rule.onAllNodes(hasClickAction()).assertCountEquals(0)
    }

    @Test @Config(qualifiers = "en-w320dp-h320dp-xhdpi")
    fun shortWindowCanScrollToTheLastMessageAction() {
        val controller = ChatController(graph, 73)
        val message = UiMessage(1, 42, false, 0, "Hello", emptyList(), TdApi.MessageText(), 0,
            pending = false, failed = false, edited = false, read = true, service = false,
            mediaFileId = 0, mediaThumb = null, mediaWidth = 0, mediaHeight = 0)
        try {
            show {
                Box(Modifier.fillMaxSize()) {
                    MessageMenu(message, Rect(16f, 60f, 180f, 100f), controller, listOf("👍"), {}, {}, {}, null,
                        onSelect = {}, onShot = {}, onMultiSelect = {}, pinned = false, onPin = {})
                }
            }
            rule.mainClock.advanceTimeBy(800)
            val context = ApplicationProvider.getApplicationContext<Application>()
            rule.onNodeWithContentDescription(context.getString(R.string.admin_reactions_all)).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            rule.onNodeWithText(context.getString(R.string.action_select)).performScrollTo().assertIsDisplayed().assertHasClickAction()
        } finally {
            controller.close()
        }
    }
}
