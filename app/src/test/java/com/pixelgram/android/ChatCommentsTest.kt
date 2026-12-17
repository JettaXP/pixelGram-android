package com.pixelgram.android

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.feature.chat.ChatController
import com.pixelgram.android.feature.chat.UiMessage
import com.pixelgram.android.nav.ChatKey
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ChatCommentsTest {
    private fun message(id: Long, thread: Long, text: String = "Message $id") = TdApi.Message().apply {
        this.id = id
        chatId = -624
        senderId = TdApi.MessageSenderUser(42)
        date = 1800000000
        topicId = TdApi.MessageTopicThread(thread)
        content = TdApi.MessageText(TdApi.FormattedText(text, emptyArray()), null, null)
    }

    private fun post() = UiMessage(90, 42, false, 1, "Post", emptyList(), TdApi.MessageText(), 0,
        pending = false, failed = false, edited = false, read = true, service = false,
        mediaFileId = 0, mediaThumb = null, mediaWidth = 0, mediaHeight = 0)

    @Test fun openingCommentsPreservesTheThreadIdentifierRatherThanTheLastAlbumMessage() = runBlocking {
        val graph = AppGraph(ApplicationProvider.getApplicationContext(), offline = true)
        graph.td.offlineReply = { request ->
            if (request is TdApi.GetMessageThread) TdApi.MessageThreadInfo(-624, 101, null, 0,
                arrayOf(message(101, 101), message(100, 101)), null) else null
        }
        val controller = ChatController(graph, -625)
        val opened = kotlinx.coroutines.CompletableDeferred<ChatKey>()
        try {
            controller.openComments(post(), { chat, thread -> opened.complete(ChatKey(chat, threadId = thread)) })
            assertEquals(ChatKey(-624, threadId = 101), withTimeout(5000) { opened.await() })
            assertNotEquals(ChatKey(-624), opened.await())
            assertNotEquals(ChatKey(-624, 101), opened.await())
        } finally { controller.close(); graph.scope.cancel() }
    }

    @Test fun twoPostsLoadSeparateHistoriesReceiveOnlyTheirOwnUpdatesAndSendIntoTheRightThread() = runBlocking {
        val graph = AppGraph(ApplicationProvider.getApplicationContext(), offline = true)
        val histories = CopyOnWriteArrayList<TdApi.GetMessageThreadHistory>()
        val outgoing = LinkedBlockingQueue<TdApi.Function<*>>()
        val unexpected = CopyOnWriteArrayList<String>()
        graph.td.offlineReply = { request ->
            when (request) {
                is TdApi.GetMessageThread -> TdApi.MessageThreadInfo(-624, request.messageId,
                    TdApi.MessageReplyInfo(1, emptyArray(), 0, 0, request.messageId + 10), 0,
                    arrayOf(message(request.messageId + 5, request.messageId, "Initial comment ${request.messageId}"),
                        message(request.messageId, request.messageId, "Post ${request.messageId}")), null)
                is TdApi.GetMessageThreadHistory -> {
                    histories += request
                    TdApi.Messages(1, if (request.fromMessageId == 0L) arrayOf(message(request.messageId + 10, request.messageId)) else emptyArray())
                }
                is TdApi.GetChatHistory, is TdApi.GetForumTopicHistory -> {
                    unexpected += request.javaClass.simpleName
                    TdApi.Messages(0, emptyArray())
                }
                is TdApi.GetMessage -> message(request.messageId, 202)
                is TdApi.SendMessage, is TdApi.SendInlineQueryResultMessage -> TdApi.Message().also { outgoing += request }
                is TdApi.SendMessageAlbum -> TdApi.Messages(0, emptyArray()).also { outgoing += request }
                else -> null
            }
        }
        val first = ChatController(graph, -624, threadId = 101)
        val second = ChatController(graph, -624, threadId = 202)
        try {
            val a = withTimeout(5000) { first.state.first { it.reachedEnd && !it.loading } }
            val b = withTimeout(5000) { second.state.first { it.reachedEnd && !it.loading } }
            assertEquals(listOf(111L, 106L, 101L), a.messages.map { it.id })
            assertEquals(listOf(212L, 207L, 202L), b.messages.map { it.id })
            assertEquals(setOf(101L), a.threadRoots)
            assertEquals(1, a.commentCount)
            graph.td.emit(TdApi.UpdateNewMessage(message(213, 202)))
            withTimeout(5000) { second.state.first { it.messages.any { m -> m.id == 213L } } }
            graph.td.emit(TdApi.UpdateNewMessage(message(112, 101)))
            val updated = withTimeout(5000) { first.state.first { it.messages.any { m -> m.id == 112L } } }
            assertFalse(updated.messages.any { it.id in listOf(202L, 212L, 213L) })
            assertFalse(first.reveal(999))
            assertFalse(first.state.value.messages.any { it.id == 999L })
            first.send("A comment")
            val sent = outgoing.poll(5, TimeUnit.SECONDS) as TdApi.SendMessage
            assertEquals(-624L, sent.chatId)
            assertEquals(101L, (sent.topicId as TdApi.MessageTopicThread).messageThreadId)
            second.sendContent(TdApi.InputMessageSticker())
            val sticker = outgoing.poll(5, TimeUnit.SECONDS) as TdApi.SendMessage
            assertEquals(202L, (sticker.topicId as TdApi.MessageTopicThread).messageThreadId)
            first.sendInline(1, "inline")
            val inline = outgoing.poll(5, TimeUnit.SECONDS) as TdApi.SendInlineQueryResultMessage
            assertEquals(101L, (inline.topicId as TdApi.MessageTopicThread).messageThreadId)
            first.sendPhotos(listOf("test.jpg", "test2.jpg"), TdApi.FormattedText("Caption", emptyArray()))
            val album = outgoing.poll(5, TimeUnit.SECONDS) as TdApi.SendMessageAlbum
            assertEquals(101L, (album.topicId as TdApi.MessageTopicThread).messageThreadId)
            assertTrue(unexpected.toString(), unexpected.isEmpty())
            assertTrue(histories.any { it.messageId == 101L && it.fromMessageId == 111L })
        } finally { first.close(); second.close(); graph.scope.cancel() }
    }

    @Test fun emptyCommentsKeepThePostAndMetadataFailureCanBeRetried() = runBlocking {
        val graph = AppGraph(ApplicationProvider.getApplicationContext(), offline = true)
        var fail = true
        graph.td.offlineReply = { request ->
            when (request) {
                is TdApi.GetMessageThread -> if (fail) TdApi.Error(400, "THREAD_UNAVAILABLE") else
                    TdApi.MessageThreadInfo(-624, 101, TdApi.MessageReplyInfo(0, emptyArray(), 0, 0, 0), 0,
                        arrayOf(message(101, 101, "Original post")), null)
                is TdApi.GetMessageThreadHistory -> TdApi.Messages(0, emptyArray())
                else -> null
            }
        }
        val controller = ChatController(graph, -624, threadId = 101)
        try {
            withTimeout(5000) { controller.state.first { it.threadFailed && !it.loading } }
            fail = false
            controller.loadThread()
            val state = withTimeout(5000) { controller.state.first { !it.threadFailed && it.reachedEnd } }
            assertEquals(listOf("Original post"), state.messages.map { it.text })
            assertEquals(0, state.commentCount)
        } finally { controller.close(); graph.scope.cancel() }
    }
}
