package com.pixelgram.android.feature.chat

import androidx.compose.runtime.Immutable
import com.pixelgram.android.AppGraph
import com.pixelgram.android.td.contentPreview
import com.pixelgram.android.td.TdException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

@Immutable
data class UiMessage(
    val id: Long,
    val senderId: Long,
    val outgoing: Boolean,
    val date: Int,
    val text: String,
    val entities: List<TdApi.TextEntity>,
    val content: TdApi.MessageContent,
    val replyToId: Long,
    val replyQuote: String = "",
    val guestCallerId: Long = 0L,
    val senderTag: String = "",
    val pending: Boolean,
    val failed: Boolean,
    val edited: Boolean,
    val read: Boolean,
    val service: Boolean,
    val mediaFileId: Int,
    val mediaThumb: ByteArray?,
    val mediaWidth: Int,
    val mediaHeight: Int,
    val albumId: Long = 0,
    val localPath: String? = null,
    val parts: List<UiMessage> = emptyList(),
    val reactions: List<ReactionUi> = emptyList(),
    val views: Int = 0,
    val chatId: Long = 0,
    val comments: Int = -1,
    val commentsMessageId: Long = 0L,
    val commenters: List<Long> = emptyList(),
    val viaBotId: Long = 0,
    val markup: TdApi.ReplyMarkup? = null,
    val forwardFromId: Long = 0L,
    val forwardFromName: String = "",
    val forwardHidden: Boolean = false,
    val forwardChatId: Long = 0,
    val authorSignature: String = "",
    val forwardMessageId: Long = 0,
    val topicId: Int = 0,
    val effectId: Long = 0L,
)

@Immutable
data class ReactionUi(val emoji: String, val count: Int, val chosen: Boolean, val recent: List<Long> = emptyList())

@Immutable
data class ChatUi(
    val title: String = "",
    val topicInfo: TdApi.ForumTopicInfo? = null,
    val subtitle: String = "",
    val messages: List<UiMessage> = emptyList(),
    val loading: Boolean = true,
    val reachedEnd: Boolean = false,
    val replyTo: UiMessage? = null,
    val editing: UiMessage? = null,
    val replies: Map<Long, UiMessage> = emptyMap(),
    val writeAllowed: Boolean = true,
    val manageTopics: Boolean = false,
    val needsJoin: Boolean = false,
    val permissions: TdApi.ChatPermissions? = null,
    val restrictedUntil: Int = 0,
    val members: Int = 0,
    val online: Int = 0,
    val channel: Boolean = false,
    val pinned: UiMessage? = null,
    val pins: List<UiMessage> = emptyList(),
    val linkedChatId: Long = 0,
    val unreadAnchor: Long = 0,
    val lastReadInbox: Long = 0,
    val unreadCount: Int = 0,
    val moderator: Boolean = false,
    val commentCount: Int = 0,
    val threadRoots: Set<Long> = emptySet(),
    val threadFailed: Boolean = false,
    val effectMessages: Set<Long> = emptySet(),
) {
    internal fun readThrough(id: Long, remaining: Int = unreadCount) = copy(lastReadInbox = id, unreadCount = remaining)

    val topicClosed get() = topicInfo?.isClosed == true && !manageTopics
    val canSend get() = writeAllowed && !topicClosed
}

internal val TdApi.MessageContent.captionAbove: Boolean
    get() = when (this) {
        is TdApi.MessagePhoto -> showCaptionAboveMedia
        is TdApi.MessageVideo -> showCaptionAboveMedia
        is TdApi.MessageAnimation -> showCaptionAboveMedia
        is TdApi.MessagePaidMedia -> showCaptionAboveMedia
        else -> false
    }

@OptIn(ExperimentalCoroutinesApi::class)
class ChatController(private val graph: AppGraph, val chatId: Long, val topicId: Int = 0, val threadId: Long = 0) {
    private val topic: TdApi.MessageTopic? = when {
        threadId != 0L -> TdApi.MessageTopicThread(threadId)
        topicId != 0 -> TdApi.MessageTopicForum(topicId)
        else -> null
    }
    private val readSource: TdApi.MessageSource = when {
        threadId != 0L -> TdApi.MessageSourceMessageThreadHistory()
        topicId != 0 -> TdApi.MessageSourceForumTopicHistory()
        else -> TdApi.MessageSourceChatHistory()
    }

    fun translate(message: UiMessage, language: String, done: (String?) -> Unit) {
        scope.launch {
            done(runCatching { graph.td.send(TdApi.TranslateMessageText(message.chatId, message.id, language, "")) }.getOrNull()?.let { (it as? TdApi.FormattedText)?.text })
        }
    }

    private fun inTopic(message: TdApi.Message): Boolean = when {
        threadId != 0L -> message.id in threadMessages || (message.topicId as? TdApi.MessageTopicThread)?.messageThreadId == threadId
        topicId != 0 -> (message.topicId as? TdApi.MessageTopicForum)?.forumTopicId == topicId
        else -> true
    }
    private val scope = CoroutineScope(graph.scope.coroutineContext + Job())
    private val worker = Dispatchers.Default.limitedParallelism(1)
    private val messages = LinkedHashMap<Long, TdApi.Message>()
    private val threadMessages = LinkedHashMap<Long, TdApi.Message>()
    private val replies = HashMap<Long, TdApi.Message>()
    private val loadingReplies = HashSet<Long>()
    private var loadingHistoryPage = false
    internal val posting = androidx.compose.runtime.mutableStateOf<PostingProfile?>(null)

    private fun postMessage(reply: UiMessage?, action: suspend com.pixelgram.android.td.TdClient.(PostingProfile?) -> Unit) {
        val author = posting.value
        if (author == null) {
            scope.launch {
                runCatching { graph.td.action(null) }.onFailure {
                    if (it is TdException) graph.postingError(it.error.message)
                }
            }
            return
        }
        graph.scope.launch {
            try {
                check(graph.hasPostingAccount(author.client.accountId, author.userId))
                author.post(chatId, reply?.id ?: 0L) {
                    if (topicId == 0) action(author) else {
                        send(TdApi.OpenChat(chatId))
                        try {
                            send(TdApi.GetForumTopic(chatId, topicId))
                            action(author)
                        } finally {
                            fire(TdApi.CloseChat(chatId))
                        }
                    }
                }
            } catch (failure: Exception) {
                graph.postingError((failure as? TdException)?.error?.message)
            }
        }
    }

    internal val composerActivity = MutableStateFlow(0)

    internal fun sendAction(action: TdApi.ChatAction) {
        if (chatId == graph.store.snapshot.value.meId || ui.value.channel || !ui.value.canSend) return
        (posting.value?.client ?: graph.td).fire(TdApi.SendChatAction(chatId, topic, null, action))
    }
    private var readOutbox = 0L
    private val ui = MutableStateFlow(ChatUi())
    val state: StateFlow<ChatUi> = ui.asStateFlow()

    init {
        require(topicId == 0 || threadId == 0L)
        if (topicId == 0 && threadId == 0L) {
            com.pixelgram.android.notify.AppVisibility.openChat = chatId
            graph.notifier.clear(chatId)
        }
        val chat = graph.store.chat(chatId)
        readOutbox = chat?.lastReadOutboxMessageId ?: 0
        ui.value = ui.value.copy(title = chat?.title.orEmpty())
        graph.td.fire(TdApi.OpenChat(chatId))
        if (topicId != 0) scope.launch(worker) {
            val forum = runCatching { graph.td.send(TdApi.GetForumTopic(chatId, topicId)) }.getOrNull()
            if (forum != null) {
                readOutbox = forum.lastReadOutboxMessageId
                ui.value = ui.value.copy(title = forum.info.name, topicInfo = forum.info)
            }
            if (forum != null && forum.unreadCount > 0 && forum.lastReadInboxMessageId != 0L) {
                loadAround(forum.lastReadInboxMessageId, forum.unreadCount.coerceAtMost(59))
            } else loadMore()
        }
        scope.launch(worker) { graph.td.updates.collect(::onUpdate) }
        if (topicId != 0) scope.launch(worker, start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            graph.topicDeliveries.collect { (target, id) ->
                if (target != chatId || id in messages) return@collect
                val delivered = runCatching { graph.td.send(TdApi.GetMessage(chatId, id)) }.getOrNull()
                if (delivered != null && inTopic(delivered) && id !in messages) {
                    messages[id] = delivered
                    publish()
                }
            }
        }
        scope.launch(worker) {
            val members = runCatching {
                when (val type = chat?.type) {
                    is TdApi.ChatTypeSupergroup -> graph.td.send(TdApi.GetSupergroupFullInfo(type.supergroupId)).memberCount
                    is TdApi.ChatTypeBasicGroup -> graph.td.send(TdApi.GetBasicGroupFullInfo(type.basicGroupId)).members.size
                    else -> 0
                }
            }.getOrDefault(0)
            ui.value = ui.value.copy(members = members, channel = (chat?.type as? TdApi.ChatTypeSupergroup)?.isChannel == true)
            (chat?.type as? TdApi.ChatTypeBasicGroup)?.let { type ->
                val status = runCatching { graph.td.send(TdApi.GetBasicGroup(type.basicGroupId)).status }.getOrNull()
                val admin = status is TdApi.ChatMemberStatusCreator || status is TdApi.ChatMemberStatusAdministrator
                ui.value = ui.value.copy(moderator = admin)
                if (!admin) ui.value = ui.value.copy(permissions = chat.permissions, writeAllowed = chat.permissions.canSendBasicMessages)
            }
            (chat?.type as? TdApi.ChatTypeSupergroup)?.let { type ->
                val group = runCatching { graph.td.send(TdApi.GetSupergroup(type.supergroupId)) }.getOrNull()
                val full = runCatching { graph.td.send(TdApi.GetSupergroupFullInfo(type.supergroupId)) }.getOrNull()
                val canPost = when (val status = group?.status) {
                    is TdApi.ChatMemberStatusCreator -> true
                    is TdApi.ChatMemberStatusAdministrator -> !type.isChannel || status.rights.canPostMessages
                    is TdApi.ChatMemberStatusRestricted -> !type.isChannel && status.permissions.canSendBasicMessages
                    is TdApi.ChatMemberStatusLeft, is TdApi.ChatMemberStatusBanned -> !type.isChannel && chat.permissions.canSendBasicMessages
                    else -> !type.isChannel && chat.permissions.canSendBasicMessages
                }
                val status = group?.status
                val permissions = when (status) {
                    is TdApi.ChatMemberStatusCreator, is TdApi.ChatMemberStatusAdministrator -> null
                    is TdApi.ChatMemberStatusRestricted -> status.permissions
                    else -> if (type.isChannel) null else chat.permissions
                }
                val outside = status is TdApi.ChatMemberStatusLeft || (status is TdApi.ChatMemberStatusRestricted && !status.isMember)
                val discussion = !type.isChannel && full?.linkedChatId?.let { it != 0L } == true && group?.joinToSendMessages == false
                ui.value = ui.value.copy(
                    writeAllowed = canPost,
                    manageTopics = status is TdApi.ChatMemberStatusCreator || (status as? TdApi.ChatMemberStatusAdministrator)?.rights?.canManageTopics == true,
                    needsJoin = outside && !discussion,
                    moderator = type.isChannel && canPost || !type.isChannel && (status is TdApi.ChatMemberStatusCreator || status is TdApi.ChatMemberStatusAdministrator),
                    permissions = permissions,
                    restrictedUntil = (status as? TdApi.ChatMemberStatusRestricted)?.restrictedUntilDate ?: 0,
                    linkedChatId = if (type.isChannel) full?.linkedChatId ?: 0 else 0,
                )
            }
        }
        loadPinned()
        val anchor = chat?.lastReadInboxMessageId ?: 0L
        val unread = chat?.unreadCount ?: 0
        if (topicId == 0 && threadId == 0L) ui.value = ui.value.readThrough(anchor, unread)
        if (threadId != 0L) loadThread()
        else if (topicId == 0) {
            if (unread > 0 && anchor != 0L) loadAround(anchor, unread) else loadMore()
        }
    }

    fun loadThread() {
        if (threadId == 0L) return
        ui.value = ui.value.copy(loading = true, threadFailed = false)
        scope.launch(worker) {
            val info = try {
                graph.td.send(TdApi.GetMessageThread(chatId, threadId))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ui.value = ui.value.copy(loading = false, threadFailed = true)
                return@launch
            }
            if (info.chatId != chatId || info.messageThreadId != threadId) {
                ui.value = ui.value.copy(loading = false, threadFailed = true)
                return@launch
            }
            info.messages.orEmpty().forEach { threadMessages[it.id] = it }
            readOutbox = info.replyInfo?.lastReadOutboxMessageId ?: 0L
            ui.value = ui.value.copy(commentCount = info.replyInfo?.replyCount ?: 0, threadRoots = setOf(threadId))
            val anchor = info.replyInfo?.lastReadInboxMessageId ?: 0L
            if (info.unreadMessageCount > 0 && anchor != 0L) loadAround(anchor, info.unreadMessageCount.coerceAtMost(59)) else loadMore()
        }
    }

    private suspend fun history(from: Long, offset: Int, limit: Int): TdApi.Messages = when {
        threadId != 0L -> graph.td.send(TdApi.GetMessageThreadHistory(chatId, threadId, from, offset, limit))
        topicId != 0 -> graph.td.send(TdApi.GetForumTopicHistory(chatId, topicId, from, offset, limit))
        else -> graph.td.send(TdApi.GetChatHistory(chatId, from, offset, limit, false))
    }

    private fun loadAround(anchor: Long, unread: Int) {
        ui.value = ui.value.copy(unreadAnchor = anchor, lastReadInbox = anchor, unreadCount = unread, loading = true)
        scope.launch(worker) {
            val page = runCatching {
                history(anchor, -unread, 60)
            }.getOrNull()
            val list = page?.messages.orEmpty()
            for (message in list) messages[message.id] = message
            ui.value = ui.value.copy(loading = false)
            if (list.isEmpty()) {
                loadMore()
            } else {
                publish()
                if (list.size <= unread) loadMore()
                val newest = runCatching {
                    history(0, 0, 60)
                }.getOrNull()?.messages.orEmpty()
                if (newest.isNotEmpty()) {
                    for (message in newest) messages[message.id] = message
                    publish()
                }
            }
        }
    }

    fun join(onFailure: (String?) -> Unit = {}) {
        scope.launch {
            runCatching { graph.td.send(TdApi.JoinChat(chatId)) }
                .onSuccess {
                    val channel = ui.value.channel
                    val allowed = graph.store.chat(chatId)?.permissions?.canSendBasicMessages ?: true
                    ui.value = ui.value.copy(needsJoin = false, writeAllowed = !channel && allowed)
                }
                .onFailure { onFailure(it.message) }
        }
    }

    private fun loadPinned() {
        if (topicId != 0 || threadId != 0L) return
        scope.launch(worker) {
            val message = runCatching { graph.td.send(TdApi.GetChatPinnedMessage(chatId)) }.getOrNull()
            val all = runCatching { graph.td.send(TdApi.SearchChatMessages(chatId, null, "", null, 0, 0, 100, TdApi.SearchMessagesFilterPinned())).messages.toList() }.getOrDefault(emptyList())
            val pins = (all.ifEmpty { listOfNotNull(message) }).sortedByDescending { it.id }.map { it.toUi(readOutbox) }
            ui.value = ui.value.copy(pinned = message?.toUi(readOutbox), pins = pins)
        }
    }

    private fun onUpdate(update: TdApi.Object) {
        when (update) {
            is TdApi.UpdateMessageIsPinned -> if (update.chatId == chatId) loadPinned()
            is TdApi.UpdateNewMessage -> if (update.message.chatId == chatId && update.message.schedulingState != null) {
                loadScheduled()
                return
            } else if (update.message.chatId == chatId && inTopic(update.message)) {
                messages[update.message.id] = update.message
                if (update.message.effectId != 0L && update.message.sendingState == null) {
                    ui.value = ui.value.copy(effectMessages = ui.value.effectMessages + update.message.id)
                }
                if (update.message.isOutgoing) graph.td.fire(TdApi.ViewMessages(chatId, longArrayOf(update.message.id), readSource, true))
            } else return
            is TdApi.UpdateMessageSendSucceeded -> if (update.message.chatId == chatId && inTopic(update.message)) {
                messages.remove(update.oldMessageId)
                messages[update.message.id] = update.message
                if (update.message.effectId != 0L) {
                    ui.value = ui.value.copy(effectMessages = ui.value.effectMessages - update.oldMessageId + update.message.id)
                }
            } else return
            is TdApi.UpdateMessageSendFailed -> if (update.message.chatId == chatId && inTopic(update.message)) {
                if (update.error.message == "USER_BANNED_IN_CHANNEL") graph.postingError(update.error.message)
                messages.remove(update.oldMessageId)
                messages[update.message.id] = update.message
            } else return
            is TdApi.UpdateDeleteMessages -> if (update.chatId == chatId && update.isPermanent) {
                update.messageIds.forEach { messages.remove(it) }
            } else return
            is TdApi.UpdateMessageContent -> if (update.chatId == chatId) {
                messages[update.messageId]?.content = update.newContent
                threadMessages[update.messageId]?.content = update.newContent
            } else return
            is TdApi.UpdateMessageInteractionInfo -> if (update.chatId == chatId) {
                messages[update.messageId]?.interactionInfo = update.interactionInfo
                threadMessages[update.messageId]?.let {
                    it.interactionInfo = update.interactionInfo
                    update.interactionInfo?.replyInfo?.takeIf { threadId != 0L && update.messageId == threadId }?.let { replies ->
                        readOutbox = replies.lastReadOutboxMessageId
                        ui.value = ui.value.copy(commentCount = replies.replyCount)
                    }
                }
            } else return
            is TdApi.UpdateMessageEdited -> if (update.chatId == chatId) {
                messages[update.messageId]?.editDate = update.editDate
                messages[update.messageId]?.replyMarkup = update.replyMarkup
            } else return
            is TdApi.UpdateChatOnlineMemberCount -> if (update.chatId == chatId) {
                ui.value = ui.value.copy(online = update.onlineMemberCount)
                return
            } else return
            is TdApi.UpdateForumTopicInfo -> if (topicId != 0 && update.info.chatId == chatId && update.info.forumTopicId == topicId) {
                ui.value = ui.value.copy(title = update.info.name, topicInfo = update.info)
                return
            } else return
            is TdApi.UpdateForumTopic -> if (topicId != 0 && update.chatId == chatId && update.forumTopicId == topicId) {
                readOutbox = update.lastReadOutboxMessageId
                ui.value = ui.value.readThrough(update.lastReadInboxMessageId)
            } else return
            is TdApi.UpdateChatReadInbox -> if (topicId == 0 && threadId == 0L && update.chatId == chatId) {
                ui.value = ui.value.readThrough(update.lastReadInboxMessageId, update.unreadCount)
            } else return
            is TdApi.UpdateChatReadOutbox -> if (topicId == 0 && threadId == 0L && update.chatId == chatId) {
                readOutbox = update.lastReadOutboxMessageId
            } else return
            else -> return
        }
        publish()
    }

    private fun publish(loading: Boolean = ui.value.loading, reachedEnd: Boolean = ui.value.reachedEnd) {
        val source = messages.values.filter { it.id !in threadMessages } + if (reachedEnd) threadMessages.values else emptyList()
        val sorted = source.sortedByDescending { it.id }.map { it.toUi(readOutbox) }
        val grouped = ArrayList<UiMessage>(sorted.size)
        var index = 0
        while (index < sorted.size) {
            val message = sorted[index]
            if (message.albumId == 0L) {
                grouped += message
                index++
                continue
            }
            var end = index
            while (end + 1 < sorted.size && sorted[end + 1].albumId == message.albumId) end++
            val parts = sorted.subList(index, end + 1).reversed()
            val captioned = parts.firstOrNull { it.text.isNotBlank() } ?: parts.first()
            val commentsPost = parts.firstOrNull { it.comments >= 0 }
            grouped += captioned.copy(
                id = parts.last().id,
                parts = parts,
                replyToId = parts.first().replyToId,
                comments = commentsPost?.comments ?: captioned.comments,
                commentsMessageId = commentsPost?.commentsMessageId ?: captioned.commentsMessageId,
                commenters = commentsPost?.commenters ?: captioned.commenters,
            )
            index = end + 1
        }
        val wanted = sorted.map { it.replyToId }.filter { it != 0L && it !in messages && it !in replies }
        ui.value = ui.value.copy(messages = grouped, replies = replies.mapValues { it.value.toUi(readOutbox) }, loading = loading, reachedEnd = reachedEnd)
        for (id in wanted) loadReply(id)
    }

    private fun loadReply(id: Long) {
        if (!loadingReplies.add(id)) return
        val source = messages.values.firstOrNull { (it.replyTo as? TdApi.MessageReplyToMessage)?.messageId == id } ?: return
        scope.launch(worker) {
            val found = runCatching { graph.td.send(TdApi.GetRepliedMessage(chatId, source.id)) }.getOrNull()
            if (found != null) {
                replies[id] = found
                publish()
            }
        }
    }

    suspend fun reveal(id: Long): Boolean = kotlinx.coroutines.withContext(worker) {
        var pages = 0
        while (messages.keys.none { it == id } && pages < RevealPages) {
            val from = messages.keys.minOrNull() ?: 0L
            val page = runCatching {
                history(from, 0, 100)
            }.getOrNull()
            val list = page?.messages.orEmpty()
            if (list.isEmpty()) break
            for (message in list) messages[message.id] = message
            pages++
        }
        if (id !in messages) {
            val around = runCatching {
                history(id, -20, 60)
            }.getOrNull()?.messages.orEmpty()
            for (message in around) messages[message.id] = message
            if (id !in messages) runCatching { graph.td.send(TdApi.GetMessage(chatId, id)) }.getOrNull()?.takeIf(::inTopic)?.let { messages[it.id] = it }
        }
        publish()
        id in messages
    }

    fun view(ids: List<Long>) {
        if (ids.isEmpty()) return
        graph.td.fire(TdApi.ViewMessages(chatId, ids.toLongArray(), readSource, true))
    }

    fun loadMore() {
        val cursor = ui.value.messages.lastOrNull()?.id
        scope.launch(worker) {
            if (loadingHistoryPage || ui.value.reachedEnd || cursor != ui.value.messages.lastOrNull()?.id) return@launch
            loadingHistoryPage = true
            var reachedEnd = false
            var continueHistory = false
            try {
                ui.value = ui.value.copy(loading = true)
                val from = messages.keys.minOrNull() ?: 0L
                val page = loadHistoryPage(from)
                if (threadId != 0L) ui.value = ui.value.copy(threadFailed = page == null)
                val list = page?.messages.orEmpty().filterNotNull()
                val advanced = list.any { from == 0L || it.id < from }
                for (message in list) messages.putIfAbsent(message.id, message)
                if (from == 0L && list.isNotEmpty()) {
                    graph.td.fire(TdApi.ViewMessages(chatId, list.map { it.id }.toLongArray(), readSource, true))
                }
                reachedEnd = page != null && !advanced
                continueHistory = from == 0L && list.size in 1..9
            } finally {
                loadingHistoryPage = false
                publish(loading = false, reachedEnd = reachedEnd)
            }
            if (continueHistory) loadMore()
        }
    }

    fun effectPlayed(messageId: Long) {
        ui.value = ui.value.copy(effectMessages = ui.value.effectMessages - messageId)
    }

    private suspend fun loadHistoryPage(from: Long): TdApi.Messages? {
        repeat(3) { attempt ->
            try {
                return history(from, 0, 50)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (failure is TdException && failure.error.code in 400..499) return null
                if (attempt < 2) delay(1000L * (attempt + 1))
            }
        }
        return null
    }

    fun reply(message: UiMessage?) {
        ui.value = ui.value.copy(replyTo = message, editing = null)
    }

    fun startEdit(message: UiMessage?) {
        ui.value = ui.value.copy(editing = message, replyTo = null)
    }

    fun submitEdit(formatted: TdApi.FormattedText) {
        val target = ui.value.editing ?: return
        ui.value = ui.value.copy(editing = null)
        if (formatted.text.isEmpty()) return
        scope.launch {
            runCatching {
                if (target.content is TdApi.MessageText) {
                    graph.td.send(TdApi.EditMessageText().apply {
                        chatId = this@ChatController.chatId
                        messageId = target.id
                        inputMessageContent = TdApi.InputMessageText().apply { this.text = formatted }
                    })
                } else {
                    graph.td.send(TdApi.EditMessageCaption().apply {
                        chatId = this@ChatController.chatId
                        messageId = target.parts.firstOrNull { it.text.isNotBlank() }?.id ?: target.id
                        caption = formatted
                        showCaptionAboveMedia = target.content.captionAbove
                    })
                }
            }
        }
    }

    fun deleteAll(messages: List<UiMessage>, everyone: Boolean) {
        val ids = messages.flatMap { m -> m.parts.map { it.id }.ifEmpty { listOf(m.id) } }.distinct().toLongArray()
        if (ids.isEmpty()) return
        scope.launch { runCatching { graph.td.send(TdApi.DeleteMessages(chatId, ids, everyone)) } }
    }

    fun forwardAll(messages: List<UiMessage>, toChatId: Long) {
        val ids = messages.flatMap { m -> m.parts.map { it.id }.ifEmpty { listOf(m.id) } }.distinct().sorted().toLongArray()
        if (ids.isEmpty()) return
        scope.launch {
            runCatching {
                graph.td.send(TdApi.ForwardMessages().apply {
                    chatId = toChatId
                    fromChatId = this@ChatController.chatId
                    messageIds = ids
                })
            }
        }
    }

    fun sendInline(queryId: Long, resultId: String) {
        if (posting.value != null) return graph.postingError()
        val reply = ui.value.replyTo
        ui.value = ui.value.copy(replyTo = null)
        scope.launch {
            runCatching {
                graph.td.send(TdApi.SendInlineQueryResultMessage().apply {
                    chatId = this@ChatController.chatId
                    topicId = topic
                    replyTo = reply?.let { TdApi.InputMessageReplyToMessage().apply { messageId = it.id } }
                    this.queryId = queryId
                    this.resultId = resultId
                })
            }
        }
    }

    fun forwardDraft(draft: ForwardDraft) {
        scope.launch { runCatching { sendForward(graph, chatId, draft, topic) } }
    }

    fun delete(message: UiMessage, everyone: Boolean) {
        val ids = (message.parts.map { it.id }.ifEmpty { listOf(message.id) }).toLongArray()
        scope.launch { runCatching { graph.td.send(TdApi.DeleteMessages(chatId, ids, everyone)) } }
    }

    fun forward(message: UiMessage, toChatId: Long) {
        val ids = (message.parts.map { it.id }.ifEmpty { listOf(message.id) }).toLongArray()
        scope.launch {
            runCatching {
                graph.td.send(TdApi.ForwardMessages().apply {
                    chatId = toChatId
                    fromChatId = this@ChatController.chatId
                    messageIds = ids
                })
            }
        }
    }

    fun openComments(message: UiMessage, open: (Long, Long) -> Unit, onFailure: () -> Unit = {}) {
        scope.launch {
            try {
                val messageId = message.commentsMessageId.takeIf { it != 0L } ?: message.id
                val info = graph.td.send(TdApi.GetMessageThread(chatId, messageId))
                if (info.chatId != 0L && info.messageThreadId != 0L) open(info.chatId, info.messageThreadId) else onFailure()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                onFailure()
            }
        }
    }

    private val reacting = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()

    fun react(message: UiMessage, emoji: String) {
        if (emoji.isBlank() || emoji.startsWith("paid:")) return
        if (!reacting.add(message.id)) return
        val type: TdApi.ReactionType = emoji.removePrefix("ce:").toLongOrNull()?.takeIf { emoji.startsWith("ce:") }?.let { TdApi.ReactionTypeCustomEmoji(it) } ?: TdApi.ReactionTypeEmoji(emoji)
        scope.launch {
            try {
                val current = ui.value.messages.firstOrNull { it.id == message.id } ?: message
                runCatching {
                    if (current.reactions.any { it.emoji == emoji && it.chosen }) {
                        graph.td.send(TdApi.RemoveMessageReaction(chatId, message.id, type))
                    } else graph.td.send(TdApi.AddMessageReaction().apply {
                        chatId = this@ChatController.chatId
                        messageId = message.id
                        reactionType = type
                        isBig = false
                        updateRecentReactions = true
                    })
                }
            } finally {
                reacting.remove(message.id)
            }
        }
    }

    suspend fun link(message: UiMessage): String? = runCatching {
        graph.td.send(TdApi.GetMessageLink().apply {
            chatId = this@ChatController.chatId
            messageId = message.id
            forAlbum = message.parts.size > 1
            inMessageThread = threadId != 0L || topicId != 0
        }).link
    }.getOrNull()

    fun vote(message: UiMessage, options: IntArray) {
        scope.launch { runCatching { graph.td.send(TdApi.SetPollAnswer(chatId, message.id, options)) } }
    }

    fun pin(message: UiMessage) {
        scope.launch { runCatching { graph.td.send(TdApi.PinChatMessage(chatId, message.id, true, false)) } }
    }

    fun unpin(message: UiMessage) {
        scope.launch { runCatching { graph.td.send(TdApi.UnpinChatMessage(chatId, message.id)) } }
    }

    fun faveSticker(sticker: TdApi.Sticker, add: Boolean) {
        scope.launch {
            runCatching {
                val file = TdApi.InputFileId(sticker.sticker.id)
                graph.td.send(if (add) TdApi.AddFavoriteSticker(file) else TdApi.RemoveFavoriteSticker(file))
            }
        }
    }

    suspend fun isFavoriteSticker(sticker: TdApi.Sticker): Boolean = runCatching {
        graph.td.send(TdApi.GetFavoriteStickers()).stickers.any { it.sticker.id == sticker.sticker.id }
    }.getOrDefault(false)

    suspend fun canDeleteForEveryone(message: UiMessage): Boolean = runCatching {
        graph.td.send(TdApi.GetMessageProperties(chatId, message.id)).canBeDeletedForAllUsers
    }.getOrDefault(false)

    suspend fun properties(message: UiMessage): TdApi.MessageProperties? = runCatching { graph.td.send(TdApi.GetMessageProperties(chatId, message.id)) }.getOrNull()

    fun pin(message: UiMessage, notify: Boolean, onlyForSelf: Boolean) {
        scope.launch { runCatching { graph.td.send(TdApi.PinChatMessage(chatId, message.id, !notify, onlyForSelf)) } }
    }

    suspend fun canEdit(message: UiMessage): Boolean = runCatching {
        graph.td.send(TdApi.GetMessageProperties(chatId, message.id)).canBeEdited
    }.getOrDefault(false)

    fun launch(block: suspend () -> Unit) {
        scope.launch { block() }
    }

    private fun videoContent(path: String, caption: TdApi.FormattedText, above: Boolean): TdApi.InputMessageContent {
        val retriever = android.media.MediaMetadataRetriever()
        var width = 0
        var height = 0
        var duration = 0
        runCatching {
            retriever.setDataSource(path)
            val rotation = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val w = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) { width = h; height = w } else { width = w; height = h }
            duration = ((retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000L).toInt()
        }
        runCatching { retriever.release() }
        return TdApi.InputMessageVideo().apply {
            video = TdApi.InputVideo().apply {
                video = TdApi.InputFileLocal(path)
                addedStickerFileIds = IntArray(0)
                this.duration = duration
                this.width = width
                this.height = height
                supportsStreaming = true
            }
            this.caption = caption
            showCaptionAboveMedia = above
        }
    }

    fun sendPhotos(paths: List<String>, caption: TdApi.FormattedText, captionAbove: Boolean = false) {
        if (paths.isEmpty() || ui.value.topicClosed) return
        val above = captionAbove && caption.text.isNotBlank() && graph.store.chat(chatId)?.type !is TdApi.ChatTypeSecret
        val reply = ui.value.replyTo
        ui.value = ui.value.copy(replyTo = null)
        val premium = posting.value?.premium ?: (graph.store.snapshot.value.let { it.users[it.meId]?.premium } == true)
        val contents = paths.mapIndexed { index, path ->
            val body = if (index == 0) TdApi.FormattedText(caption.text, com.pixelgram.android.td.LocalPremiumEmoji.outgoing(caption.entities, premium))
                else TdApi.FormattedText("", emptyArray())
            val aboveMedia = above && index < AlbumLimit
            if (isVideoPath(path)) return@mapIndexed videoContent(path, body, aboveMedia)
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            runCatching { android.graphics.BitmapFactory.decodeFile(path, bounds) }
            TdApi.InputMessagePhoto().apply {
                photo = TdApi.InputPhoto().apply {
                    photo = TdApi.InputFileLocal(path)
                    addedStickerFileIds = IntArray(0)
                    width = bounds.outWidth.coerceAtLeast(0)
                    height = bounds.outHeight.coerceAtLeast(0)
                }
                this.caption = body
                showCaptionAboveMedia = aboveMedia
            }
        }
        postMessage(reply) { _ ->
            val replyTo = reply?.let { TdApi.InputMessageReplyToMessage().apply { messageId = it.id } }
            if (contents.size == 1) {
                this.send(TdApi.SendMessage().apply {
                    chatId = this@ChatController.chatId
                    topicId = topic
                    this.replyTo = replyTo
                    inputMessageContent = contents.first()
                })
            } else {
                for (chunk in contents.chunked(AlbumLimit)) {
                    this.send(TdApi.SendMessageAlbum().apply {
                        chatId = this@ChatController.chatId
                        topicId = topic
                        this.replyTo = replyTo
                        inputMessageContents = chunk.toTypedArray()
                    })
                }
            }
        }
    }

    fun send(text: String) = send(TdApi.FormattedText(text.trim(), emptyArray()))

    fun send(formatted: TdApi.FormattedText, markdown: Boolean = false, options: TdApi.MessageSendOptions? = null, skipPreview: Boolean = false) {
        if (ui.value.topicClosed) return
        if (formatted.text.isEmpty()) return
        val reply = ui.value.replyTo
        ui.value = ui.value.copy(replyTo = null)
        postMessage(reply) { profile ->
            val formatted = if (markdown) runCatching { this.send(TdApi.ParseMarkdown(formatted)) }.getOrDefault(formatted) else formatted
            this.send(TdApi.SendMessage().apply {
                chatId = this@ChatController.chatId
                topicId = topic
                replyTo = reply?.let { TdApi.InputMessageReplyToMessage().apply { messageId = it.id } }
                this.options = options
                inputMessageContent = TdApi.InputMessageText().apply {
                    val premium = profile?.premium ?: (graph.store.snapshot.value.let { it.users[it.meId]?.premium } == true)
                    this.text = TdApi.FormattedText(formatted.text, com.pixelgram.android.td.LocalPremiumEmoji.outgoing(formatted.entities, premium))
                    if (skipPreview) linkPreviewOptions = TdApi.LinkPreviewOptions().apply { isDisabled = true }
                    clearDraft = profile == null
                }
            })
        }
    }

    fun sendContent(content: TdApi.InputMessageContent, options: TdApi.MessageSendOptions? = null) {
        if (ui.value.topicClosed) return
        val reply = ui.value.replyTo
        ui.value = ui.value.copy(replyTo = null)
        postMessage(reply) { _ ->
            this.send(TdApi.SendMessage().apply {
                chatId = this@ChatController.chatId
                topicId = topic
                replyTo = reply?.let { TdApi.InputMessageReplyToMessage().apply { messageId = it.id } }
                this.options = options
                inputMessageContent = content
            })
        }
    }

    val scheduled = kotlinx.coroutines.flow.MutableStateFlow<List<TdApi.Message>>(emptyList())

    fun loadScheduled() {
        scope.launch {
            scheduled.value = runCatching { graph.td.send(TdApi.GetChatScheduledMessages(chatId)).messages.toList() }.getOrDefault(emptyList()).sortedBy { (it.schedulingState as? TdApi.MessageSchedulingStateSendAtDate)?.sendDate ?: Int.MAX_VALUE }
        }
    }

    fun reschedule(messageId: Long, state: TdApi.MessageSchedulingState?) {
        scope.launch {
            runCatching { graph.td.send(TdApi.EditMessageSchedulingState(chatId, messageId, state)) }
            kotlinx.coroutines.delay(300)
            loadScheduled()
        }
    }

    fun deleteScheduled(messageId: Long) {
        scope.launch {
            runCatching { graph.td.send(TdApi.DeleteMessages(chatId, longArrayOf(messageId), true)) }
            loadScheduled()
        }
    }

    fun editScheduledText(messageId: Long, text: String) {
        scope.launch {
            runCatching { graph.td.send(TdApi.EditMessageText(chatId, messageId, null, TdApi.InputMessageText().apply { this.text = TdApi.FormattedText(text, emptyArray()) })) }
            loadScheduled()
        }
    }

    fun sendVideoAsNote(path: String) {
        val retriever = android.media.MediaMetadataRetriever()
        var duration = 0
        var side = 384
        runCatching {
            retriever.setDataSource(path)
            duration = ((retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000L).toInt()
            val w = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            if (w > 0 && h > 0) side = minOf(w, h, 640)
        }
        runCatching { retriever.release() }
        sendContent(TdApi.InputMessageVideoNote().apply {
            videoNote = TdApi.InputVideoNote().apply {
                videoNote = TdApi.InputFileLocal(path)
                this.duration = duration.coerceIn(1, 60)
                length = side
            }
        })
    }

    fun sendVideoNote(note: VideoNote) {
        sendContent(TdApi.InputMessageVideoNote().apply {
            videoNote = TdApi.InputVideoNote().apply {
                videoNote = TdApi.InputFileLocal(note.path)
                duration = note.duration
                length = note.length
            }
        })
    }

    fun sendVoice(recording: VoiceRecording) {
        sendContent(TdApi.InputMessageVoiceNote().apply {
            voiceNote = TdApi.InputVoiceNote().apply {
                voiceNote = TdApi.InputFileLocal(recording.path)
                duration = recording.duration
                waveform = recording.waveform
            }
            caption = TdApi.FormattedText("", emptyArray())
        })
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun sendLocation(context: android.content.Context, livePeriod: Int) {
        val manager = context.getSystemService(android.location.LocationManager::class.java) ?: return
        val provider = listOf(android.location.LocationManager.GPS_PROVIDER, android.location.LocationManager.NETWORK_PROVIDER).firstOrNull { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
            ?: android.location.LocationManager.PASSIVE_PROVIDER
        val send: (android.location.Location) -> Unit = { location ->
            val point = TdApi.Location(location.latitude, location.longitude, location.accuracy.toDouble())
            sendContent(
                if (livePeriod > 0) TdApi.InputMessageLiveLocation(TdApi.LiveLocation(point, livePeriod, 0, 0))
                else TdApi.InputMessageLocation(point),
            )
        }
        val last = runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            runCatching {
                manager.getCurrentLocation(provider, null, context.mainExecutor) { location -> (location ?: last)?.let(send) }
            }.onFailure { last?.let(send) }
        } else {
            last?.let(send) ?: runCatching {
                @Suppress("DEPRECATION")
                manager.requestSingleUpdate(provider, { location -> send(location) }, android.os.Looper.getMainLooper())
            }
        }
    }

    fun sendDocuments(paths: List<String>) {
        paths.forEach { path ->
            sendContent(TdApi.InputMessageDocument().apply {
                document = TdApi.InputDocument().apply { document = TdApi.InputFileLocal(path) }
                caption = TdApi.FormattedText("", emptyArray())
            })
        }
    }

    fun sendPoll(question: String, options: List<String>, anonymous: Boolean, multiple: Boolean) {
        sendContent(TdApi.InputMessagePoll().apply {
            this.question = TdApi.FormattedText(question.trim(), emptyArray())
            this.options = options.map { TdApi.InputPollOption().apply { text = TdApi.FormattedText(it.trim(), emptyArray()) } }.toTypedArray()
            isAnonymous = anonymous
            allowsMultipleAnswers = multiple
            allowsRevoting = true
            countryCodes = emptyArray()
            type = TdApi.InputPollTypeRegular()
        })
    }

    fun sendContact(user: com.pixelgram.android.td.UserInfo) {
        sendContent(TdApi.InputMessageContact(TdApi.Contact(user.phone, user.firstName, user.lastName, "", user.id)))
    }

    fun close() {
        if (com.pixelgram.android.notify.AppVisibility.openChat == chatId) com.pixelgram.android.notify.AppVisibility.openChat = 0L
        graph.td.fire(TdApi.CloseChat(chatId))
        scope.cancel()
    }
}

internal fun TdApi.Message.toUi(readOutbox: Long): UiMessage {
    val (text, entities) = when (val c = content) {
        is TdApi.MessageText -> c.text.text to c.text.entities.toList()
        is TdApi.MessagePhoto -> c.caption.text to c.caption.entities.toList()
        is TdApi.MessageVideo -> c.caption.text to c.caption.entities.toList()
        is TdApi.MessageAnimation -> c.caption.text to c.caption.entities.toList()
        is TdApi.MessagePaidMedia -> c.caption.text to c.caption.entities.toList()
        is TdApi.MessageDocument -> c.caption.text to c.caption.entities.toList()
        is TdApi.MessageVoiceNote -> c.caption.text to c.caption.entities.toList()
        is TdApi.MessageAudio -> c.caption.text to c.caption.entities.toList()
        is TdApi.MessageVideoNote, is TdApi.MessageSticker -> "" to emptyList()
        is TdApi.MessageRichMessage -> richMessageText(c) to emptyList()
        else -> (if (isRichContent(content) || isService(content)) "" else contentPreview(content).second) to emptyList()
    }
    val photo = (content as? TdApi.MessagePhoto)?.photo
    val size = photo?.sizes?.lastOrNull { it.width <= 1280 } ?: photo?.sizes?.lastOrNull()
    val video = (content as? TdApi.MessageVideo)?.video
    val mediaFile = size?.photo ?: video?.thumbnail?.file
    val sticker = (content as? TdApi.MessageSticker)?.sticker
    val sender = when (val from = senderId) {
        is TdApi.MessageSenderUser -> from.userId
        is TdApi.MessageSenderChat -> from.chatId
        else -> 0L
    }
    return UiMessage(
        id = id,
        senderId = sender,
        outgoing = isOutgoing && !isChannelPost,
        date = date,
        text = text,
        entities = com.pixelgram.android.td.LocalPremiumEmoji.incoming(text, entities),
        content = content,
        replyToId = (replyTo as? TdApi.MessageReplyToMessage)?.messageId ?: 0,
        replyQuote = (replyTo as? TdApi.MessageReplyToMessage)?.quote?.text?.text.orEmpty(),
        senderTag = senderTag.orEmpty(),
        guestCallerId = when (val caller = guestBotCallerId) {
            is TdApi.MessageSenderUser -> caller.userId
            is TdApi.MessageSenderChat -> caller.chatId
            else -> 0L
        },
        pending = sendingState is TdApi.MessageSendingStatePending,
        failed = sendingState is TdApi.MessageSendingStateFailed,
        edited = editDate > 0,
        read = isOutgoing && !isChannelPost && id <= readOutbox,
        service = isService(content),
        mediaFileId = mediaFile?.id ?: (sticker?.thumbnail?.file?.id ?: 0),
        mediaThumb = photo?.minithumbnail?.data ?: video?.minithumbnail?.data,
        mediaWidth = size?.width ?: video?.width ?: sticker?.width ?: 0,
        mediaHeight = size?.height ?: video?.height ?: sticker?.height ?: 0,
        albumId = if (photo != null || video != null) mediaAlbumId else 0L,
        localPath = mediaFile?.local?.takeIf { it.isDownloadingCompleted && it.path.isNotBlank() }?.path,
        reactions = interactionInfo?.reactions?.reactions.orEmpty().mapNotNull { reaction ->
            val key = when (val type = reaction.type) {
                is TdApi.ReactionTypeEmoji -> type.emoji
                is TdApi.ReactionTypeCustomEmoji -> "ce:" + type.customEmojiId
                is TdApi.ReactionTypePaid -> PaidStar
                else -> null
            }
            key?.let { ReactionUi(it, reaction.totalCount, reaction.isChosen, reaction.recentSenderIds.orEmpty().mapNotNull { sender ->
                when (sender) {
                    is TdApi.MessageSenderUser -> sender.userId
                    is TdApi.MessageSenderChat -> sender.chatId
                    else -> null
                }
            }.distinct()) }
        }.sortedByDescending { it.emoji == PaidStar },
        views = if (isChannelPost) interactionInfo?.viewCount ?: 0 else 0,
        comments = if (isChannelPost) interactionInfo?.replyInfo?.replyCount ?: -1 else -1,
        commentsMessageId = id.takeIf { isChannelPost } ?: 0L,
        commenters = interactionInfo?.replyInfo?.recentReplierIds?.mapNotNull { (it as? TdApi.MessageSenderUser)?.userId ?: (it as? TdApi.MessageSenderChat)?.chatId }.orEmpty(),
        viaBotId = viaBotUserId,
        markup = replyMarkup,
        chatId = chatId,
        topicId = (topicId as? TdApi.MessageTopicForum)?.forumTopicId ?: 0,
        effectId = effectId,
        forwardFromId = when (val origin = forwardInfo?.origin) {
            is TdApi.MessageOriginUser -> origin.senderUserId
            is TdApi.MessageOriginChat -> origin.senderChatId
            is TdApi.MessageOriginChannel -> origin.chatId
            else -> 0L
        },
        forwardFromName = when (val origin = forwardInfo?.origin) {
            is TdApi.MessageOriginHiddenUser -> origin.senderName
            is TdApi.MessageOriginChat -> origin.authorSignature
            else -> forwardInfo?.source?.senderName.orEmpty()
        },
        forwardHidden = forwardInfo?.origin is TdApi.MessageOriginHiddenUser,
        authorSignature = authorSignature.orEmpty(),
        forwardChatId = when (val origin = forwardInfo?.origin) {
            is TdApi.MessageOriginChannel -> origin.chatId
            is TdApi.MessageOriginChat -> origin.senderChatId
            else -> 0L
        },
        forwardMessageId = (forwardInfo?.origin as? TdApi.MessageOriginChannel)?.messageId ?: 0L,
    )
}

private fun isService(content: TdApi.MessageContent): Boolean = when (content) {
    is TdApi.MessageText, is TdApi.MessagePhoto, is TdApi.MessageVideo, is TdApi.MessageAnimation,
    is TdApi.MessageSticker, is TdApi.MessageVoiceNote, is TdApi.MessageVideoNote, is TdApi.MessageAudio,
    is TdApi.MessageDocument, is TdApi.MessagePoll, is TdApi.MessageLocation, is TdApi.MessageContact,
    is TdApi.MessageRichMessage, is TdApi.MessageUnsupported -> false
    else -> !isRichContent(content)
}

private const val AlbumLimit = 10
private const val RevealPages = 30

object ChatUiMapper {
    fun TdApi.Message.ui(): UiMessage = toUi(Long.MAX_VALUE).copy(chatId = chatId)
}

internal fun isVideoPath(path: String): Boolean = path.substringAfterLast('.', "").lowercase() in setOf("mp4", "mov", "webm", "mkv", "3gp", "m4v")
