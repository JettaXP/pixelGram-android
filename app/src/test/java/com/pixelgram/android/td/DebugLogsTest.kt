package com.pixelgram.android.td

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class DebugLogsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val td = TdClient(app, scope, offline = true)
    private lateinit var file: File

    @After fun close() = scope.cancel()

    @Test fun recordsOnlyOperationNamesAndCodes() {
        val logs = DebugLogs(false)
        logs.record(TdApi.GetContacts())
        assertEquals("", logs.report())
        logs.recording(true)
        repeat(1002) { logs.record(TdApi.SearchPublicChat("privateName"), TdApi.Error(400, "privateError")) }
        val text = logs.report()
        assertEquals(1000, text.lines().size)
        assertTrue(text.contains("SearchPublicChat error 400"))
        assertFalse(text.contains("private"))
        assertFalse(crashReport(IllegalStateException("privateError")).contains("privateError"))
    }

    private fun respond(action: String, chat: Long = 42L, command: String = "/logs") {
        td.offlineReply = { request ->
            when (request) {
                is TdApi.SearchPublicChat -> {
                    assertEquals("pixelGramCI_bot", request.username)
                    TdApi.Chat().apply {
                        id = 42L
                        type = TdApi.ChatTypePrivate(42L)
                    }
                }
                is TdApi.GetUser -> TdApi.User().apply { type = TdApi.UserTypeBot() }
                is TdApi.SendMessage -> {
                    assertEquals(42L, request.chatId)
                    val doc = request.inputMessageContent as TdApi.InputMessageDocument
                    file = File((doc.document.document as TdApi.InputFileLocal).path)
                    val token = doc.caption.text.substringAfter(" ")
                    assertEquals("$command $token", doc.caption.text)
                    assertEquals("pixelgram-$token.txt", file.name)
                    assertTrue(file.readText().endsWith("example"))
                    td.emit(TdApi.UpdateNewMessage(TdApi.Message().apply {
                        chatId = chat
                        senderId = TdApi.MessageSenderUser(chat)
                        content = TdApi.MessageText().apply { text = TdApi.FormattedText("$action $token", emptyArray()) }
                    }))
                    TdApi.Message()
                }
                else -> null
            }
        }
    }

    @Test fun sendsDocumentAndCleansUpAfterReceipt() = runBlocking {
        respond("/logs_ok")
        sendReport(app, td, "example", timeout = 3000)
        assertFalse(file.exists())
    }

    @Test fun failedForwardIsNotSuccess() = runBlocking {
        respond("/logs_failed", command = "/crash")
        assertTrue(runCatching { sendReport(app, td, "example", true, 3000) }.exceptionOrNull() is IOException)
        assertFalse(file.exists())
    }

    @Test fun receiptFromDifferentChatIsIgnored() = runBlocking {
        respond("/logs_ok", 43L)
        assertTrue(runCatching { sendReport(app, td, "example", timeout = 500) }.exceptionOrNull() is IOException)
        assertFalse(file.exists())
    }
}
