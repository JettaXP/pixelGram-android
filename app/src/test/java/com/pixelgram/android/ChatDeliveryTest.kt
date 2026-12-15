package com.pixelgram.android

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.feature.chat.*
import com.pixelgram.android.td.PaidMessages
import kotlinx.coroutines.runBlocking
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
}
