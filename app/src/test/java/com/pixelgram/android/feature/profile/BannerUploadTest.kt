package com.pixelgram.android.feature.profile

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.td.TdClient
import com.pixelgram.android.td.TdException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class BannerUploadTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val td = TdClient(ApplicationProvider.getApplicationContext<Application>(), scope, offline = true)
    private val requests = mutableListOf<TdApi.Function<*>>()

    @After fun close() {
        scope.cancel()
    }

    @Test fun uploadUsesTheBotAndUnmodifiedDocumentWithTheBannerCaption() = runBlocking {
        respond { TdApi.Message() }
        sendBanner(td, "/private/cache/banner-upload.jpg")
        assertEquals("pixelGramCI_bot", (requests.first() as TdApi.SearchPublicChat).username)
        val send = requests.filterIsInstance<TdApi.SendMessage>().single()
        assertEquals(842L, send.chatId)
        val content = send.inputMessageContent as TdApi.InputMessageDocument
        assertEquals("/private/cache/banner-upload.jpg", (content.document.document as TdApi.InputFileLocal).path)
        assertTrue(content.document.disableContentTypeDetection)
        assertNull(content.document.thumbnail)
        assertEquals("/banner", content.caption.text)
        assertTrue(content.caption.entities.isEmpty())
        assertTrue(requests.all { it is TdApi.SearchPublicChat || it is TdApi.GetChat || it is TdApi.SendMessage })
    }

    @Test fun removalSendsOnlyTheRemoveCommand() = runBlocking {
        respond { TdApi.Message() }
        sendBanner(td, null)
        val send = requests.filterIsInstance<TdApi.SendMessage>().single()
        assertEquals("/remove", (send.inputMessageContent as TdApi.InputMessageText).text.text)
        assertTrue(requests.none { it is TdApi.DeleteChat || it is TdApi.SetChatNotificationSettings || it is TdApi.AddChatToList })
    }

    @Test fun queuedSendWaitsForTheMatchingServerConfirmation() = runBlocking {
        respond { pending() }
        val send = async(start = CoroutineStart.UNDISPATCHED) { sendBanner(td, "local.jpg") }
        try {
            assertFalse(send.isCompleted)
            td.emit(TdApi.UpdateMessageSendSucceeded(message(100, 999), -14))
            td.emit(TdApi.UpdateMessageSendSucceeded(message(100, 842), -15))
            yield()
            assertFalse(send.isCompleted)
            td.emit(TdApi.UpdateMessageSendSucceeded(message(100, 842), -14))
            withTimeout(5000) { send.await() }
        } finally {
            send.cancel()
        }
    }

    @Test fun successBeforeTheSendReplyIsStillObserved() = runBlocking {
        respond {
            td.emit(TdApi.UpdateMessageSendSucceeded(message(100, 842), -14))
            pending()
        }
        withTimeout(5000) { sendBanner(td, "local.jpg") }
    }

    @Test fun asynchronousFailureIsReturnedToTheCaller() = runBlocking {
        respond { pending() }
        val result = async(start = CoroutineStart.UNDISPATCHED) { runCatching { sendBanner(td, "local.jpg") } }
        td.emit(TdApi.UpdateMessageSendFailed(message(100, 842), -14, TdApi.Error(400, "UPLOAD_FAILED")))
        val error = withTimeout(5000) { result.await() }.exceptionOrNull() as TdException
        assertEquals("UPLOAD_FAILED", error.error.message)
    }

    @Test fun lookupAndImmediateSendFailuresAreReturnedWithoutRetrying() = runBlocking {
        td.offlineReply = { TdApi.Error(404, "BOT_NOT_FOUND") }
        assertEquals("BOT_NOT_FOUND", (runCatching { sendBanner(td, null) }.exceptionOrNull() as TdException).error.message)
        respond { TdApi.Error(400, "CANNOT_SEND") }
        assertEquals("CANNOT_SEND", (runCatching { sendBanner(td, null) }.exceptionOrNull() as TdException).error.message)
        assertEquals(1, requests.filterIsInstance<TdApi.SendMessage>().size)
    }

    @Test fun missingSendConfirmationReturnsARetryableError() = runBlocking {
        respond { pending() }
        val error = runCatching { sendBanner(td, "local.jpg", timeoutMillis = 100) }.exceptionOrNull()
        assertTrue(error is IOException)
        assertEquals(1, requests.filterIsInstance<TdApi.SendMessage>().size)
    }

    @Test fun callerTimeoutKeepsItsCancellation() = runBlocking {
        respond { pending() }
        val error = runCatching {
            withTimeout(100) { sendBanner(td, "local.jpg", timeoutMillis = 5000) }
        }.exceptionOrNull()
        assertTrue(error is TimeoutCancellationException)
    }

    private fun respond(send: () -> TdApi.Object) {
        td.offlineReply = { request ->
            requests += request
            when (request) {
                is TdApi.SearchPublicChat -> TdApi.Chat().apply { id = 842 }
                is TdApi.SendMessage -> send()
                else -> null
            }
        }
    }

    private fun message(messageId: Long, target: Long) = TdApi.Message().apply {
        id = messageId
        chatId = target
    }

    private fun pending() = message(-14, 842).apply { sendingState = TdApi.MessageSendingStatePending() }
}
