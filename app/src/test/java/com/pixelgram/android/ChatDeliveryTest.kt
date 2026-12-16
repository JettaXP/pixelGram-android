package com.pixelgram.android

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.feature.chat.*
import com.pixelgram.android.td.PaidMessages
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ChatDeliveryTest {
    @Test fun cancelledStarSendClearsPendingBeforeNextCommit() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val graph = AppGraph(context, offline = true)
        val confirmation = com.pixelgram.android.td.SensitiveRequests.enabled(context)
        com.pixelgram.android.td.SensitiveRequests.setEnabled(context, false)
        try {
            for (cancelAt in listOf("add", "commit")) {
                val pending = java.util.concurrent.atomic.AtomicLong()
                val spent = java.util.concurrent.atomic.AtomicLong()
                val requests = java.util.concurrent.CopyOnWriteArrayList<String>()
                val cleanupStarted = java.util.concurrent.CountDownLatch(1)
                val finishCleanup = java.util.concurrent.CountDownLatch(1)
                lateinit var firstSend: kotlinx.coroutines.Job
                graph.td.offlineReply = { request ->
                    requests += request.javaClass.simpleName
                    when (request) {
                        is TdApi.GetMessageAvailableReactions -> TdApi.AvailableReactions(
                            arrayOf(TdApi.AvailableReaction(TdApi.ReactionTypePaid(), false)), emptyArray(), emptyArray(), false, false, null)
                        is TdApi.AddPendingPaidMessageReaction -> {
                            pending.addAndGet(request.starCount)
                            if (request.starCount == 7L && cancelAt == "add") firstSend.cancel()
                            TdApi.Ok()
                        }
                        is TdApi.CommitPendingPaidMessageReactions -> {
                            if (pending.get() == 7L && cancelAt == "commit") {
                                firstSend.cancel()
                                TdApi.Error(500, "TIMEOUT")
                            } else {
                                spent.addAndGet(pending.getAndSet(0L))
                                TdApi.Ok()
                            }
                        }
                        is TdApi.RemovePendingPaidMessageReactions -> {
                            cleanupStarted.countDown()
                            check(finishCleanup.await(5, TimeUnit.SECONDS))
                            pending.set(0L)
                            TdApi.Ok()
                        }
                        else -> null
                    }
                }
                firstSend = launch(kotlinx.coroutines.Dispatchers.Default, start = kotlinx.coroutines.CoroutineStart.LAZY) {
                    sendStarReaction(graph.td, -999, 42, 7, null)
                }
                try {
                    firstSend.start()
                    assertTrue("Cleanup must run after cancellation during $cancelAt", cleanupStarted.await(5, TimeUnit.SECONDS))
                    val nextSend = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                        sendStarReaction(graph.td, -999, 42, 1, null)
                    }
                    assertFalse(nextSend.isCompleted)
                    assertEquals(7L, pending.get())
                    assertEquals(1, requests.count { it == "AddPendingPaidMessageReaction" })
                    finishCleanup.countDown()
                    withTimeout(5000) {
                        firstSend.join()
                        nextSend.join()
                    }
                    assertTrue(firstSend.isCancelled)
                    assertEquals(0L, pending.get())
                    assertEquals(1L, spent.get())
                    val cleaned = requests.indexOf("RemovePendingPaidMessageReactions")
                    assertTrue(requests.lastIndexOf("AddPendingPaidMessageReaction") > cleaned)
                } finally {
                    finishCleanup.countDown()
                    firstSend.cancel()
                    firstSend.join()
                }
            }
        } finally {
            com.pixelgram.android.td.SensitiveRequests.setEnabled(context, confirmation)
            graph.scope.cancel()
        }
    }

    @Test fun failedStarCommitClearsPendingBeforeAnotherSend() = runBlocking {
        val graph = AppGraph(ApplicationProvider.getApplicationContext(), offline = true)
        com.pixelgram.android.td.SensitiveRequests.setEnabled(ApplicationProvider.getApplicationContext(), false)
        val requests = mutableListOf<TdApi.Function<*>>()
        var failCommit = true
        graph.td.offlineReply = { request ->
            requests += request
            when (request) {
                is TdApi.GetMessageAvailableReactions -> TdApi.AvailableReactions(
                    arrayOf(TdApi.AvailableReaction(TdApi.ReactionTypePaid(), false)), emptyArray(), emptyArray(), false, false, null)
                is TdApi.CommitPendingPaidMessageReactions -> if (failCommit) TdApi.Error(400, "BALANCE_TOO_LOW") else TdApi.Ok()
                is TdApi.AddPendingPaidMessageReaction, is TdApi.RemovePendingPaidMessageReactions -> TdApi.Ok()
                else -> null
            }
        }
        try {
            assertTrue(runCatching { sendStarReaction(graph.td, -999, 42, 1, null) }.isFailure)
            assertTrue(requests.last() is TdApi.RemovePendingPaidMessageReactions)
            failCommit = false
            sendStarReaction(graph.td, -999, 42, 1, null)
            assertTrue(requests.last() is TdApi.CommitPendingPaidMessageReactions)
        } finally {
            com.pixelgram.android.td.SensitiveRequests.setEnabled(ApplicationProvider.getApplicationContext(), true)
            graph.scope.cancel()
        }
    }

    @Test fun starReactionKeepsChannelAndAnonymousSenders() = runBlocking {
        val graph = AppGraph(ApplicationProvider.getApplicationContext(), offline = true)
        com.pixelgram.android.td.SensitiveRequests.setEnabled(ApplicationProvider.getApplicationContext(), false)
        val requests = mutableListOf<TdApi.Function<*>>()
        graph.td.offlineReply = { request ->
            requests += request
            when (request) {
                is TdApi.GetMessageAvailableReactions -> TdApi.AvailableReactions(
                    arrayOf(TdApi.AvailableReaction(TdApi.ReactionTypePaid(), false)), emptyArray(), emptyArray(), false, false, null)
                is TdApi.AddPendingPaidMessageReaction, is TdApi.CommitPendingPaidMessageReactions -> TdApi.Ok()
                else -> null
            }
        }
        try {
            for (type in listOf(TdApi.PaidReactionTypeChat(-777), TdApi.PaidReactionTypeAnonymous())) {
                requests.clear()
                withTimeout(5000) { sendStarReaction(graph.td, -999, 42, 7191, type) }
                assertEquals(3, requests.size)
                val pending = requests[1] as TdApi.AddPendingPaidMessageReaction
                assertSame(type, pending.type)
                assertEquals(7191L, pending.starCount)
                assertTrue(requests[2] is TdApi.CommitPendingPaidMessageReactions)
            }
        } finally {
            com.pixelgram.android.td.SensitiveRequests.setEnabled(ApplicationProvider.getApplicationContext(), true)
            graph.scope.cancel()
        }
    }

    @Test fun channelPostsAndStarReactionsAreIndependent() = runBlocking {
        val price = PaidMessages.price(-999) { request ->
            when (request) {
                is TdApi.GetChat -> TdApi.Chat().apply { type = TdApi.ChatTypeSupergroup(99, true) }
                is TdApi.GetSupergroupFullInfo -> TdApi.SupergroupFullInfo().apply { outgoingPaidMessageStarCount = 1 }
                else -> null
            }
        }
        assertEquals(0L, price)
        val reactors = listOf(100L, 80L, 30L, 10L).mapIndexed { index, count ->
            TdApi.PaidReactor(TdApi.MessageSenderUser(index + 1L), count, index < 3, index == 3, false)
        }
        val channel = TdApi.MessageSenderChat(-42)
        assertFalse(starLeaders(reactors, channel, 20, true).any { it.mine })
        val visible = starLeaders(reactors, channel, 21, true)
        assertEquals(listOf(100L, 80L, 31L), visible.map { it.stars })
        assertEquals(channel, visible.last().sender)
        assertTrue(starLeaders(reactors, channel, 10000, false).first().anonymous)
    }

    @Test fun captionPositionReachesTdlibForSingleMixedAlbumAndEdits() {
        val graph = AppGraph(ApplicationProvider.getApplicationContext(), offline = true)
        val outgoing = LinkedBlockingQueue<TdApi.Function<*>>()
        graph.td.offlineReply = { request ->
            when (request) {
                is TdApi.SendMessage, is TdApi.EditMessageCaption -> TdApi.Message().also { outgoing.add(request) }
                is TdApi.SendMessageAlbum -> TdApi.Messages().also { outgoing.add(request) }
                else -> null
            }
        }
        val chat = ChatController(graph, 242, 17)
        try {
            for (above in listOf(false, true)) {
                val text = TdApi.FormattedText("Caption", emptyArray())
                chat.sendPhotos(listOf("example.jpg"), text, above)
                val single = outgoing.poll(5, TimeUnit.SECONDS) as TdApi.SendMessage
                assertEquals(17, (single.topicId as TdApi.MessageTopicForum).forumTopicId)
                assertEquals(above, (single.inputMessageContent as TdApi.InputMessagePhoto).showCaptionAboveMedia)
                chat.sendPhotos(listOf("example.jpg", "clip.mp4"), text, above)
                val album = outgoing.poll(5, TimeUnit.SECONDS) as TdApi.SendMessageAlbum
                val photo = album.inputMessageContents[0] as TdApi.InputMessagePhoto
                val video = album.inputMessageContents[1] as TdApi.InputMessageVideo
                assertEquals(above, photo.showCaptionAboveMedia)
                assertEquals(above, video.showCaptionAboveMedia)
                assertEquals("Caption", photo.caption.text)
                assertTrue(video.caption.text.isEmpty())
                chat.startEdit(UiMessage(42, 1, true, 3600, "old", emptyList(),
                    TdApi.MessageAnimation().apply { showCaptionAboveMedia = above }, 0,
                    pending = false, failed = false, edited = false, read = true, service = false,
                    mediaFileId = 1, mediaThumb = null, mediaWidth = 640, mediaHeight = 480))
                chat.submitEdit(text)
                val edit = outgoing.poll(5, TimeUnit.SECONDS) as TdApi.EditMessageCaption
                assertEquals(above, edit.showCaptionAboveMedia)
            }
        } finally {
            chat.close()
        }
    }

    @Test fun rapidHistoryRequestsStaySingleFlight() = runBlocking {
        val graph = AppGraph(ApplicationProvider.getApplicationContext(), offline = true)
        val historyRequests = java.util.concurrent.atomic.AtomicInteger()
        val started = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val chatData = TdApi.Chat().apply {
            id = 624
            type = TdApi.ChatTypePrivate(625)
            title = "History"
            positions = emptyArray()
            notificationSettings = TdApi.ChatNotificationSettings()
            permissions = TdApi.ChatPermissions()
        }
        graph.td.offlineReply = { request ->
            when (request) {
                is TdApi.GetChatHistory -> {
                    historyRequests.incrementAndGet()
                    started.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    val cursor = request.fromMessageId.takeIf { it != 0L } ?: 201L
                    TdApi.Messages(200, Array(minOf(50, cursor.toInt() - 1)) { index ->
                        TdApi.Message().apply {
                            id = cursor - index - 1
                            chatId = chatData.id
                            senderId = TdApi.MessageSenderUser(625)
                            date = 1000 - index
                            content = TdApi.MessageText(TdApi.FormattedText("$index", emptyArray()), null, null)
                        }
                    })
                }
                is TdApi.GetChat -> chatData
                is TdApi.GetChatPinnedMessage -> TdApi.Error(404, "No pinned message")
                is TdApi.SearchChatMessages -> TdApi.Messages(0, emptyArray())
                else -> null
            }
        }
        graph.td.emit(TdApi.UpdateNewChat(chatData))
        val controller = ChatController(graph, chatData.id)
        try {
            check(started.await(5, TimeUnit.SECONDS))
            repeat(100) { controller.loadMore() }
            assertEquals(1, historyRequests.get())
            release.countDown()
            for (size in 50..200 step 50) {
                val state = withTimeout(5000) { controller.state.first { !it.loading && it.messages.size >= size } }
                assertEquals((200L downTo (201L - size)).toList(), state.messages.map { it.id })
                controller.loadMore()
            }
            withTimeout(5000) { controller.state.first { it.reachedEnd && !it.loading } }
            assertEquals(5, historyRequests.get())
        } finally {
            release.countDown()
            controller.close()
            graph.scope.cancel()
        }
    }

    @Test fun failedHistoryRetriesAreBoundedAndDoNotMarkTheChatComplete() = runBlocking {
        val graph = AppGraph(ApplicationProvider.getApplicationContext(), offline = true)
        val attempts = java.util.concurrent.atomic.AtomicInteger()
        var fail = true
        graph.td.offlineReply = { request ->
            if (request is TdApi.GetChatHistory) {
                attempts.incrementAndGet()
                if (fail) TdApi.Error(500, "TIMEOUT") else TdApi.Messages(0, emptyArray())
            } else null
        }
        val controller = ChatController(graph, 624)
        try {
            val failed = withTimeout(10000) { controller.state.first { !it.loading } }
            assertEquals(3, attempts.get())
            assertFalse(failed.reachedEnd)
            fail = false
            controller.loadMore()
            withTimeout(5000) { controller.state.first { it.reachedEnd && !it.loading } }
            assertEquals(4, attempts.get())
        } finally {
            controller.close()
            graph.scope.cancel()
        }
    }
}
