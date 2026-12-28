package com.pixelgram.wear

import androidx.compose.foundation.layout.fillMaxSize
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.drinkless.tdlib.TdApi as T
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w204dp-h204dp-round-301dpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WatchContentTest {
    @get:Rule val rule = createComposeRule()

    @Test fun swipeLeftOpensProfileAndAaOpensSystemInput() {
        var requests = 0
        var profile = 0L
        rule.setContent {
            OledTheme {
                androidx.wear.compose.material3.AppScaffold {
                    Conversation(WatchTelegram.get(androidx.compose.ui.platform.LocalContext.current),
                        Room(42, "Demo"), "", { requests++ }, {}, { profile = it }, {})
                }
            }
        }
        rule.onNodeWithText("Aa").assertIsDisplayed().performClick()
        rule.onNodeWithContentDescription("Record voice").assertIsDisplayed().assertIsNotEnabled()
        rule.onRoot().performTouchInput { swipeLeft() }
        rule.runOnIdle { Assert.assertEquals(1, requests); Assert.assertEquals(42L, profile) }
        val file = File("build/screens/wear-reply.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun folderSwipeAndArrow() {
        val folders = listOf(allChats, Folder(4, "DM"))
        val selected = androidx.compose.runtime.mutableStateOf(allChats)
        rule.setContent {
            OledTheme {
                FolderPicker(folders, selected.value, { id -> selected.value = folders.first { it.id == id } }) {}
            }
        }
        rule.onRoot().performTouchInput { swipeLeft() }
        rule.onNodeWithText("DM").assertIsDisplayed()
        rule.onNodeWithContentDescription("Previous folder").performClick()
        rule.onNodeWithText("All Chats").assertIsDisplayed()
    }

    @Test fun savedAndChatIndicators() {
        var held = false
        rule.setContent {
            OledTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    RoomRow(WatchTelegram.get(androidx.compose.ui.platform.LocalContext.current),
                        Room(1L, "Owner", "Note", saved = true, unread = 12, pins = setOf(0), muted = true),
                        allChats, {}, { held = true })
                }
            }
        }
        rule.onNodeWithText("Saved Messages").assertIsDisplayed()
        rule.onNodeWithText("12").assertIsDisplayed()
        rule.onNodeWithContentDescription("Pinned").assertExists()
        rule.onNodeWithContentDescription("Muted").assertExists()
        rule.onNodeWithText("Saved Messages").performTouchInput { longClick() }
        rule.runOnIdle { Assert.assertTrue(held) }
        val file = File("build/screens/wear-indicators.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun loginQr() {
        rule.mainClock.autoAdvance = false
        var cancelled = false
        rule.setContent { OledTheme { LoginCode("tg://login?token=0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefg") { cancelled = true } } }
        rule.mainClock.advanceTimeBy(3000)
        val file = File("build/screens/wear-qr.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        rule.onNodeWithText("Cancel").assertIsDisplayed().performClick()
        Assert.assertTrue(cancelled)
    }

    @Test fun albumsAndSummaries() {
        val messages = listOf(0L, 3L, 3L, 0L, 0L, 5L).map { T.Message().apply { mediaAlbumId = it } }
        Assert.assertEquals(listOf(1,2,1,1,1), albums(messages).map { it.size })
        Assert.assertEquals("Caption", summary(T.MessagePhoto().apply { caption = T.FormattedText("Caption", emptyArray()) }))
        Assert.assertEquals("Message pinned", summary(T.MessagePinMessage(4)))
        Assert.assertEquals("Question", summary(T.MessagePoll().apply { poll = T.Poll().apply { question = T.FormattedText("Question", emptyArray()) } }))
    }
}
