package com.pixelgram.android

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import com.pixelgram.android.td.MessagePreview
import com.pixelgram.android.td.PreviewKind
import com.pixelgram.android.ui.theme.PixelTheme
import org.robolectric.annotation.GraphicsMode
import java.io.File
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.feature.chats.ChatListItem
import com.pixelgram.android.td.ChatKind
import com.pixelgram.android.td.ChatRow
import com.pixelgram.android.td.previewOf
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-w320dp-h740dp-xhdpi", application = Application::class)
class CallPreviewTest {
    @get:Rule val rule = createComposeRule()

    private fun row(outgoing: Boolean, reason: TdApi.CallDiscardReason, seconds: Int = 0, video: Boolean = false): ChatRow {
        val message = TdApi.Message().apply {
            isOutgoing = outgoing
            content = TdApi.MessageCall(1, video, reason, seconds)
        }
        val chat = TdApi.Chat().apply { type = TdApi.ChatTypePrivate(42) }
        return ChatRow(42, "Alex", ChatKind.Private, 42, 0, null, null, previewOf(message, chat, emptyMap()),
            0, outgoing, 0, 0, false, false, false, false, 1)
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun forwardedPreviewFitsBeforeEmojiAndAfterSender() {
        val graph = AppGraph(ApplicationProvider.getApplicationContext<Application>(), offline = true)
        val saved = row(true, TdApi.CallDiscardReasonMissed()).copy(
            kind = ChatKind.Saved, title = "Избранное",
            preview = MessagePreview(null, PreviewKind.Text, "💎 Пример", forwarded = true),
        )
        val rows = listOf(saved, saved.copy(id = 43, title = "Группа", kind = ChatKind.Group, outgoing = false,
            preview = saved.preview!!.copy(sender = "Анна")))
        rule.setContent {
            PixelTheme(graph.appearance.state.value.copy(dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    Column { rows.forEachIndexed { i, item -> ChatListItem(item, i, rows.size, {}, {}) } }
                }
            }
        }
        val screen = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File(System.getProperty("screens.dir") ?: "build/screens").apply { mkdirs() }
        File(dir, "forwarded-preview.png").outputStream().use { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val previews = rule.onAllNodesWithText("💎 Пример", substring = true, useUnmergedTree = true)
        previews.assertCountEquals(rows.size)
        rows.indices.forEach { index ->
            val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            previews[index].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(results) }
            val layout = results.single()
            val icon = requireNotNull(layout.placeholderRects.single())
            val emoji = layout.getBoundingBox(layout.layoutInput.text.text.indexOf("💎"))
            assertTrue(icon.left >= 0f && icon.top >= 0f && icon.bottom <= layout.size.height)
            assertTrue(icon.width >= icon.height && icon.right < emoji.left)
            if (index == 1) assertTrue(icon.left > layout.getBoundingBox(4).right)
        }
    }

    @Test fun chatRowsShowDirectionAndElapsedTimeWithoutSenderPrefix() {
        val rows = listOf(
            row(true, TdApi.CallDiscardReasonMissed()),
            row(true, TdApi.CallDiscardReasonDeclined()),
            row(false, TdApi.CallDiscardReasonMissed()),
            row(false, TdApi.CallDiscardReasonDeclined()),
            row(true, TdApi.CallDiscardReasonHungUp(), 83),
            row(false, TdApi.CallDiscardReasonHungUp()),
            row(true, TdApi.CallDiscardReasonHungUp(), 3723, true),
            row(false, TdApi.CallDiscardReasonHungUp(), 8, true),
        )
        val graph = AppGraph(ApplicationProvider.getApplicationContext<Application>(), offline = true)
        rule.setContent {
            CompositionLocalProvider(LocalGraph provides graph) {
                Column { rows.forEachIndexed { i, row -> ChatListItem(row, i, rows.size, {}, {}) } }
            }
        }
        rule.onAllNodesWithText("Canceled call").assertCountEquals(2)
        for (text in listOf("Missed call", "Declined call", "Outgoing call (01:23)", "Incoming call",
            "Outgoing video call (1:02:03)", "Incoming video call (00:08)")) {
            rule.onNodeWithText(text).assertIsDisplayed()
        }
    }
}
