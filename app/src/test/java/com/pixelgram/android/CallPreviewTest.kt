package com.pixelgram.android

import android.app.Application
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
