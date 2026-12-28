package com.pixelgram.wear

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w227dp-h227dp-round-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WearPreviewTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun roundChatListAndReplyDraft() {
        rule.mainClock.autoAdvance = false
        repeat(30) { rule.mainClock.advanceTimeBy(50) }
        val dir = File(System.getProperty("wear.screensDir") ?: "build/screens").apply { mkdirs() }
        rule.onAllNodesWithText("pixelGram").onFirst().assertExists()
        File(dir, "wear-chats.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        rule.onNodeWithText("Saved Messages").performClick()
        repeat(30) { rule.mainClock.advanceTimeBy(50) }
        File(dir, "wear-chat.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        rule.onNodeWithText("Aa").assertIsDisplayed()
        rule.onNodeWithContentDescription("Record voice").assertIsNotEnabled()
    }
}
