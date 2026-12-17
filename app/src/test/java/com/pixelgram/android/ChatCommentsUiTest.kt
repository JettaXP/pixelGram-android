package com.pixelgram.android

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.nav.AppNavigation
import com.pixelgram.android.nav.ChatKey
import com.pixelgram.android.settings.AppearanceSettings
import com.pixelgram.android.ui.theme.PixelTheme
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-w412dp-h850dp-xhdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatCommentsUiTest {
    @get:Rule val rule = createComposeRule()
    private val graph = AppGraph(ApplicationProvider.getApplicationContext<Application>(), offline = true)
    @After fun close() { graph.scope.cancel() }

    @Test fun channelCommentButtonOpensOnlyTheSelectedPostAndBackReturnsToTheChannel() {
        fun chat(id: Long, channel: Boolean) = TdApi.Chat().apply {
            this.id = id
            title = if (channel) "Test channel" else "General discussion"
            type = TdApi.ChatTypeSupergroup(-id, channel)
            positions = emptyArray()
            permissions = TdApi.ChatPermissions().apply { canSendBasicMessages = true }
            notificationSettings = TdApi.ChatNotificationSettings()
        }
        fun message(id: Long, chat: Long, text: String, thread: Long = 0) = TdApi.Message().apply {
            this.id = id
            chatId = chat
            senderId = TdApi.MessageSenderUser(42)
            date = 1800000000
            content = TdApi.MessageText(TdApi.FormattedText(text, emptyArray()), null, null)
            if (thread != 0L) topicId = TdApi.MessageTopicThread(thread)
        }
        val post = message(90, -625, "Channel post").apply {
            isChannelPost = true
            interactionInfo = TdApi.MessageInteractionInfo().apply { replyInfo = TdApi.MessageReplyInfo(2, emptyArray(), 0, 0, 111) }
        }
        val histories = CopyOnWriteArrayList<TdApi.GetChatHistory>()
        graph.td.offlineReply = { request ->
            when (request) {
                is TdApi.GetChatHistory -> {
                    histories += request
                    TdApi.Messages(1, if (request.chatId == -625L && request.fromMessageId == 0L) arrayOf(post) else emptyArray())
                }
                is TdApi.GetMessageThread -> TdApi.MessageThreadInfo(-624, 101, TdApi.MessageReplyInfo(2, emptyArray(), 0, 0, 111), 0,
                    arrayOf(message(110, -624, "Earlier comment", 101), message(101, -624, "Original channel post", 101)), null)
                is TdApi.GetMessageThreadHistory -> TdApi.Messages(1,
                    if (request.fromMessageId == 0L) arrayOf(message(111, -624, "Comment on this post", 101)) else emptyArray())
                is TdApi.GetSupergroup -> TdApi.Supergroup().apply { status = TdApi.ChatMemberStatusMember() }
                is TdApi.GetSupergroupFullInfo -> TdApi.SupergroupFullInfo().apply { memberCount = 2; linkedChatId = if (request.supergroupId == 625L) -624 else -625 }
                else -> null
            }
        }
        graph.td.emit(TdApi.UpdateNewChat(chat(-625, true)))
        graph.td.emit(TdApi.UpdateNewChat(chat(-624, false)))
        rule.waitUntil(5000) { graph.store.chat(-625) != null && graph.store.chat(-624) != null }
        rule.setContent {
            PixelTheme(AppearanceSettings(dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    Surface { AppNavigation(graph, listOf(ChatKey(-625))) }
                }
            }
        }
        rule.waitUntil(5000) { rule.onAllNodesWithText("2 comments").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("2 comments").performClick()
        rule.waitUntil(5000) { rule.onAllNodesWithText("Comment on this post").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Comments").assertIsDisplayed()
        rule.onNodeWithText("Original channel post").assertIsDisplayed()
        rule.onNodeWithText("Earlier comment").assertIsDisplayed()
        rule.onNodeWithText("Discussion started").assertIsDisplayed()
        rule.onNodeWithText("Leave a comment").assertIsDisplayed()
        assertFalse(histories.any { it.chatId == -624L })
        val folder = File(System.getProperty("screens.dir"), "comments").apply { mkdirs() }
        File(folder, "post-thread.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Test channel").assertIsDisplayed()
        rule.onNodeWithText("Channel post").assertIsDisplayed()
    }
}
