package com.pixelgram.android.td

import android.content.Context
import android.os.Build
import com.pixelgram.android.BuildConfig
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi

internal const val LogBot = "pixelGramCI_bot"

internal class DebugLogs(enabled: Boolean) {
    @Volatile var enabled = enabled
        private set
    private val events = ArrayDeque<String>()

    @Synchronized fun recording(value: Boolean) {
        enabled = value
        if (value) events.clear()
    }

    @Synchronized fun record(request: TdApi.Object, error: TdApi.Error? = null) {
        if (!enabled) return
        if (events.size >= 1000) events.removeFirst()
        val status = error?.let { " error " + it.code } ?: ""
        events.addLast(System.currentTimeMillis().toString() + " " + request.javaClass.simpleName + status)
    }

    @Synchronized fun report(): String = events.joinToString("\n")
}

internal fun crashReport(error: Throwable): String = buildString {
    var cause: Throwable? = error
    repeat(8) {
        val current = cause ?: return@buildString
        appendLine(current.javaClass.name)
        current.stackTrace.take(64).forEach { frame ->
            appendLine("    at " + frame.className + "." + frame.methodName + "(" + frame.lineNumber + ")")
        }
        cause = current.cause
    }
}.take(40000)

internal fun pendingCrash(context: Context, account: Int) = File(context.filesDir, "pending-crash-$account.txt")

internal suspend fun sendReport(
    context: Context,
    td: TdClient,
    report: String,
    crash: Boolean = false,
    timeout: Long = 60000,
) = withContext(Dispatchers.IO) {
    require(report.isNotBlank())
    val receipt = UUID.randomUUID().toString().replace("-", "")
    val file = File(context.cacheDir, "pixelgram-$receipt.txt")
    val command = if (crash) "/crash" else "/logs"
    try {
        file.writeText("pixelGram " + BuildConfig.VERSION_NAME + " · Android " + Build.VERSION.SDK_INT + "\n" + report)
        val delivered = withTimeoutOrNull(timeout) {
            val chat = td.send(TdApi.SearchPublicChat(LogBot))
            val userId = (chat.type as? TdApi.ChatTypePrivate)?.userId ?: throw IOException()
            if (td.send(TdApi.GetUser(userId)).type !is TdApi.UserTypeBot) throw IOException()
            val receiptMessage = async(start = CoroutineStart.UNDISPATCHED) {
                td.updates.first { update ->
                    val msg = (update as? TdApi.UpdateNewMessage)?.message ?: return@first false
                    if (msg.chatId != chat.id || msg.isOutgoing || (msg.senderId as? TdApi.MessageSenderUser)?.userId != userId) return@first false
                    val text = (msg.content as? TdApi.MessageText)?.text?.text
                    if (text == "/logs_failed $receipt") throw IOException()
                    text == "/logs_ok $receipt"
                }
            }
            val sent = td.send(TdApi.SendMessage().apply {
                chatId = chat.id
                inputMessageContent = TdApi.InputMessageDocument(
                    TdApi.InputDocument(TdApi.InputFileLocal(file.absolutePath), null, true),
                    TdApi.FormattedText("$command $receipt", emptyArray()),
                )
            })
            val failed = sent.sendingState as? TdApi.MessageSendingStateFailed
            if (failed != null) throw TdException(failed.error)
            receiptMessage.await()
            true
        }
        if (delivered != true) throw IOException()
    } finally {
        file.delete()
    }
}
