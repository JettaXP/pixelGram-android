package com.pixelgram.android

import android.content.Context
import com.pixelgram.android.settings.AppearanceStore
import com.pixelgram.android.td.TdClient
import com.pixelgram.android.td.TdStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppGraph(context: Context, val offline: Boolean = false) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val td = TdClient(context.applicationContext, scope, offline)
    internal val topicDeliveries = kotlinx.coroutines.flow.MutableSharedFlow<Pair<Long, Long>>(extraBufferCapacity = 32)
    private val postingClients = mutableMapOf<Int, TdClient>()

    @Synchronized
    internal fun postingClient(id: Int): TdClient {
        if (id == td.accountId) return td
        require(id in com.pixelgram.android.account.Accounts.ids(appContext))
        return postingClients.getOrPut(id) {
            TdClient(appContext, scope, offline, accountId = id).also { client ->
                scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                    client.updates.collect { update ->
                        if (update is org.drinkless.tdlib.TdApi.UpdateMessageSendFailed) postingError(update.error.message)
                        if (update is org.drinkless.tdlib.TdApi.UpdateMessageSendSucceeded && update.message.topicId is org.drinkless.tdlib.TdApi.MessageTopicForum) {
                            topicDeliveries.emit(update.message.chatId to update.message.id)
                        }
                    }
                }
            }
        }
    }

    internal fun hasPostingAccount(id: Int, userId: Long) =
        com.pixelgram.android.account.Accounts.all(appContext).any { it.id == id && it.userId == userId }

    internal fun replyUnavailable() {
        com.pixelgram.android.ui.components.Notice.show(appContext.getString(R.string.reply_unavailable))
    }

    internal fun postingError(reason: String? = null) {
        if (reason == "USER_BANNED_IN_CHANNEL") {
            com.pixelgram.android.ui.components.Notice.show(appContext.getString(R.string.posting_restricted))
            return
        }
        val message = appContext.getString(R.string.posting_failed)
        com.pixelgram.android.ui.components.Notice.show(if (reason.isNullOrBlank()) message else "$message · $reason")
    }

    internal val drafts = mutableMapOf<Triple<Long, Int, Long>, com.pixelgram.android.feature.chat.RichDraft>()
    internal val channelReplyDrafts = mutableMapOf<Long, com.pixelgram.android.feature.chat.UiMessage>()
    val store = TdStore(td, scope, context.applicationContext)
    internal val calls = com.pixelgram.android.calls.VoiceCalls(context.applicationContext, this)
    val appearance = AppearanceStore(context.applicationContext, scope)
    private val appContext = context.applicationContext
    private val variableStores = mutableMapOf<Long, com.pixelgram.android.settings.ChatVariableStore>()
    internal fun variables(userId: Long) = variableStores.getOrPut(userId) {
        com.pixelgram.android.settings.ChatVariableStore(appContext, userId)
    }
    internal val iconPacks = com.pixelgram.android.ui.icons.CustomIconPacks(context.applicationContext, scope, appearance)
    val auth = com.pixelgram.android.feature.auth.AuthController(td, scope)
    val remote = com.pixelgram.android.pixel.PixelRemote(context.applicationContext, scope)
    val music = com.pixelgram.android.music.MusicPlayer(context.applicationContext, td)
    val covers = com.pixelgram.android.music.CoverArt(context.applicationContext).also { music.bindArtwork(it, appearance.state) }
    val notifier = com.pixelgram.android.notify.Notifier(context.applicationContext, td, store, scope)
}

val LocalGraph = androidx.compose.runtime.staticCompositionLocalOf<AppGraph> { error("No AppGraph") }
