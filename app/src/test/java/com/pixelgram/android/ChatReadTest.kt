package com.pixelgram.android

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.feature.chat.ChatController
import com.pixelgram.android.feature.chat.positionAtUnread
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.LinkedBlockingQueue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ChatReadTest {
    @get:Rule val rule = createComposeRule()

    private fun openAt(firstUnread: Int): List<Any> {
        lateinit var state: LazyListState
        rule.setContent {
            state = rememberLazyListState()
            LazyColumn(Modifier.height(240.dp), state = state, reverseLayout = true) {
                item(key = "typing") { Box(Modifier.height(0.dp)) }
                items(20, key = { 100L - it }) { Box(Modifier.height(60.dp)) }
            }
            LaunchedEffect(state) { state.positionAtUnread(100L - firstUnread, firstUnread + 1) }
        }
        return rule.runOnIdle { state.layoutInfo.visibleItemsInfo.map { it.key } }
    }

    @Test fun smallUnreadBatchStaysVisible() {
        assertTrue(openAt(2).containsAll(listOf(100L, 99L, 98L)))
    }

    @Test fun longUnreadHistoryStartsAtBoundary() {
        val visible = openAt(12)
        assertTrue(88L in visible)
        assertFalse(100L in visible)
    }

    @Test fun visibleMessagesAreReadEvenIfTheChatImmediatelyCloses() = runBlocking {
        val graph = AppGraph(ApplicationProvider.getApplicationContext(), offline = true)
        val chat = TdApi.Chat().apply {
            id = 700
            type = TdApi.ChatTypePrivate(7)
            title = "Chat"
            positions = emptyArray()
            permissions = TdApi.ChatPermissions()
            notificationSettings = TdApi.ChatNotificationSettings()
            isMarkedAsUnread = true
        }
        val requests = LinkedBlockingQueue<TdApi.Function<*>>()
        graph.td.offlineReply = {
            if (it is TdApi.ViewMessages || it is TdApi.ToggleChatIsMarkedAsUnread) {
                requests.add(it)
                TdApi.Ok()
            } else null
        }
        try {
            withTimeout(5000) {
                while (graph.store.chat(chat.id) == null) {
                    graph.td.emit(TdApi.UpdateNewChat(chat))
                    delay(20)
                }
            }
            val controller = ChatController(graph, chat.id)
            controller.view(emptyList())
            assertTrue(requests.isEmpty())
            controller.view(listOf(49L, 50L))
            controller.close()
            val read = requests.remove() as TdApi.ViewMessages
            assertTrue(read.forceRead)
            assertTrue(read.source is TdApi.MessageSourceChatHistory)
            assertArrayEquals(longArrayOf(49L, 50L), read.messageIds)
            assertFalse((requests.remove() as TdApi.ToggleChatIsMarkedAsUnread).isMarkedAsUnread)
            val topic = ChatController(graph, chat.id, topicId = 3)
            topic.view(listOf(51L))
            topic.close()
            assertTrue((requests.remove() as TdApi.ViewMessages).source is TdApi.MessageSourceForumTopicHistory)
            assertTrue(requests.isEmpty())
        } finally {
            graph.scope.cancel()
        }
    }
}
