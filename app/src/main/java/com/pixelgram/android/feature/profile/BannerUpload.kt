package com.pixelgram.android.feature.profile

import com.pixelgram.android.AppGraph
import com.pixelgram.android.td.TdClient
import com.pixelgram.android.td.TdException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi
import java.io.IOException

private const val BannerBot = "pixelGramCI_bot"
private const val BannerSendTimeout = 120_000L

internal suspend fun sendBanner(graph: AppGraph, path: String?) {
    sendBanner(graph.td, path)
}

internal suspend fun sendBanner(td: TdClient, path: String?, timeoutMillis: Long = BannerSendTimeout) {
    val completed = withTimeoutOrNull(timeoutMillis) {
        submitBanner(td, path)
        true
    }
    if (completed == null) throw IOException("Banner send confirmation timed out")
}

private suspend fun submitBanner(td: TdClient, path: String?) = coroutineScope {
    val chat = td.send(TdApi.SearchPublicChat(BannerBot))
    val results = Channel<TdApi.Object>(Channel.UNLIMITED)
    val collector = launch(start = CoroutineStart.UNDISPATCHED) {
        td.updates.collect { update ->
            when (update) {
                is TdApi.UpdateMessageSendSucceeded -> if (update.message.chatId == chat.id) results.send(update)
                is TdApi.UpdateMessageSendFailed -> if (update.message.chatId == chat.id) results.send(update)
            }
        }
    }
    try {
        val sent = td.send(TdApi.SendMessage().apply {
            chatId = chat.id
            inputMessageContent = if (path == null) {
                TdApi.InputMessageText().apply { text = TdApi.FormattedText("/remove", emptyArray()) }
            } else {
                TdApi.InputMessageDocument(
                    TdApi.InputDocument(TdApi.InputFileLocal(path), null, true),
                    TdApi.FormattedText("/banner", emptyArray()),
                )
            }
        })
        val state = sent.sendingState
        if (state is TdApi.MessageSendingStateFailed) throw TdException(state.error)
        if (state != null) {
            var confirmed = false
            while (!confirmed) {
                when (val result = results.receive()) {
                    is TdApi.UpdateMessageSendSucceeded -> if (result.oldMessageId == sent.id) confirmed = true
                    is TdApi.UpdateMessageSendFailed -> if (result.oldMessageId == sent.id) throw TdException(result.error)
                }
            }
        }
    } finally {
        collector.cancelAndJoin()
        results.close()
    }
}
