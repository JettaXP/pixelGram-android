package com.pixelgram.android.feature.chat

import androidx.compose.runtime.Immutable
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.td.TdClient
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
    val selectedQuote: TdApi.InputTextQuote? = null,
    val replySourceChatId: Long = 0L,
    val replyToChatId: Long = 0L,
    val canBeSaved: Boolean = false,
    val pollOptionId: String = "",
    val replyPollOptionId: String = "",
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

internal fun canReadChat(state: androidx.lifecycle.Lifecycle.State, focused: Boolean, locked: Boolean) =
    state == androidx.lifecycle.Lifecycle.State.RESUMED && focused && !locked

@Immutable
data class ChatUi(
    val title: String = "",
    val topicMentions: Int = 0,
    val topicReactions: Int = 0,
    val canLeaveChannel: Boolean = false,
    val topicInfo: TdApi.ForumTopicInfo? = null,
    val subtitle: String = "",
    val messages: List<UiMessage> = emptyList(),
    val loading: Boolean = true,
    val reachedEnd: Boolean = false,
    val detached: Boolean = false,
    val replyTo: UiMessage? = null,
    val editing: UiMessage? = null,
    val replies: Map<Pair<Long, Long>, UiMessage> = emptyMap(),
    val writeAllowed: Boolean = true,
    val manageTopics: Boolean = false,
    val needsJoin: Boolean = false,
    val permissions: TdApi.ChatPermissions? = null,
    val restrictedUntil: Int = 0,
    val members: Int = 0,
    val online: Int = 0,
    val channel: Boolean = false,
    val directMessages: Boolean = false,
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

internal suspend fun TdClient.joinChatNotice(chatId: Long): Int? {
    val result = try {
        send(TdApi.JoinChat(chatId))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: TdException) {
        return if (failure.error.message == "INVITE_REQUEST_SENT") R.string.chat_join_requested else R.string.chat_join_failed
    }
    return when (result) {
        is TdApi.ChatJoinResultSuccess -> null
        is TdApi.ChatJoinResultRequestSent -> R.string.chat_join_requested
        is TdApi.ChatJoinResultGuardBotApprovalRequired -> R.string.chat_join_verification
        else -> R.string.chat_join_failed
    }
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
    private val replies = HashMap<Pair<Long, Long>, TdApi.Message>()
    private val loadingReplies = HashSet<Pair<Long, Long>>()
    private var loadingHistoryPage = false
    private var generation = 0
    internal val posting = androidx.compose.runtime.mutableStateOf<PostingProfile?>(null)

    private fun postMessage(reply: UiMessage?, action: suspend com.pixelgram.android.td.TdClient.(PostingProfile?) -> Unit) {
        val author = posting.value
        if (author == null) {
            graph.scope.launch {
                runCatching { graph.td.action(null) }.onFailure {
                    if (it is TdException) graph.postingError(it.error.message)
                }
            }
            return
        }
        graph.scope.launch {
            try {
                check(graph.hasPostingAccount(author.client.accountId, author.userId))
                author.post(chatId, reply?.takeIf { it.replySourceChatId == 0L }?.id ?: 0L) {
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
                ui.value = ui.value.copy(title = forum.info.name, topicInfo = forum.info, topicMentions = forum.unreadMentionCount, topicReactions = forum.unreadReactionCount).readThrough(forum.lastReadInboxMessageId, forum.unreadCount)
            }
            if (forum != null && forum.unreadCount > 0 && forum.lastReadInboxMessageId != 0L) {
                loadAround(forum.lastReadInboxMessageId, forum.unreadCount)
            } else loadMore()
        }
        scope.launch(worker) { graph.td.updates.collect(::onUpdate) }
        if (topicId != 0) scope.launch(worker) {
            graph.store.mentionRefreshes.collect { if (it == chatId) refreshTopicCount() }
        }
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
                    directMessages = group?.isDirectMessagesGroup == true,
                    manageTopics = status is TdApi.ChatMemberStatusCreator || (status as? TdApi.ChatMemberStatusAdministrator)?.rights?.canManageTopics == true,
                    needsJoin = outside && !discussion,
                    canLeaveChannel = type.isChannel && (status is TdApi.ChatMemberStatusMember || status is TdApi.ChatMemberStatusAdministrator),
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
            if (info.unreadMessageCount > 0 && anchor != 0L) loadAround(anchor, info.unreadMessageCount) else loadMore()
        }
    }

    private suspend fun history(from: Long, offset: Int, limit: Int): TdApi.Messages = when {
        threadId != 0L -> graph.td.send(TdApi.GetMessageThreadHistory(chatId, threadId, from, offset, limit))
        topicId != 0 -> graph.td.send(TdApi.GetForumTopicHistory(chatId, topicId, from, offset, limit))
        else -> graph.td.send(TdApi.GetChatHistory(chatId, from, offset, limit, false))
    }

    private fun loadAround(anchor: Long, unread: Int) {
        val version = generation
        ui.value = ui.value.copy(unreadAnchor = anchor, lastReadInbox = anchor, unreadCount = unread, loading = true)
        scope.launch(worker) {
            val page = runCatching {
                history(anchor, -unread.coerceAtMost(59), 60)
            }.getOrNull()
            if (generation != version) return@launch
            val list = page?.messages.orEmpty()
            for (message in list) messages[message.id] = message
            ui.value = ui.value.copy(loading = false, detached = list.isNotEmpty())
            if (list.isEmpty()) {
                loadMore()
            } else {
                publish()
                if (list.size <= unread) loadMore()
            }
        }
    }

    fun join(onNotice: (Int) -> Unit = {}) {
        scope.launch(Dispatchers.Main.immediate) {
            graph.td.joinChatNotice(chatId)?.let {
                onNotice(it)
                return@launch
            }
            val allowed = graph.store.chat(chatId)?.permissions?.canSendBasicMessages ?: true
            ui.value = ui.value.copy(needsJoin = false, canLeaveChannel = ui.value.channel, writeAllowed = !ui.value.channel && allowed)
        }
    }

    private var pinLoad: Job? = null

    private fun loadPinned() {
        if (topicId != 0 || threadId != 0L) return
        pinLoad?.cancel()
        pinLoad = scope.launch(worker) {
            val pins = linkedMapOf<Long, UiMessage>()
            val cursors = mutableSetOf<Long>()
            var cursor = 0L
            do {
                val page = try {
                    graph.td.send(TdApi.SearchChatMessages(chatId, null, "", null, cursor, 0, 100, TdApi.SearchMessagesFilterPinned()))
                } catch (failure: TdException) {
                    if (ui.value.pins.isNotEmpty()) return@launch
                    if (pins.isEmpty()) runCatching { graph.td.send(TdApi.GetChatPinnedMessage(chatId)) }.getOrNull()?.let { pins[it.id] = it.toUi(readOutbox) }
                    break
                }
                page.messages.filterNotNull().forEach { pins[it.id] = it.toUi(readOutbox) }
                if (cursor == 0L && ui.value.pins.isEmpty()) ui.value = ui.value.copy(pinned = pins.values.firstOrNull(), pins = pins.values.toList())
                cursor = page.nextFromMessageId
            } while (cursor != 0L && cursors.add(cursor))
            if (coroutineContext[Job]?.isActive == true) ui.value = ui.value.copy(pinned = pins.values.firstOrNull(), pins = pins.values.toList())
        }
    }

    private var topicRefresh: Job? = null

    private fun refreshTopicCount() {
        if (topicId == 0) return
        topicRefresh?.cancel()
        topicRefresh = scope.launch(worker) {
            delay(150)
            val forum = try {
                graph.td.send(TdApi.GetForumTopic(chatId, topicId))
            } catch (_: TdException) { return@launch }
            val cursor = ui.value.lastReadInbox
            // A topic cursor can trail a forum-wide read even after a new message arrives.
            val newest = forum.lastMessage?.id
            if (forum.lastReadInboxMessageId >= cursor || (newest != null && newest > cursor)) {
                ui.value = ui.value.copy(topicMentions = forum.unreadMentionCount, topicReactions = forum.unreadReactionCount)
                    .readThrough(maxOf(cursor, forum.lastReadInboxMessageId),
                        if (newest != null && newest <= cursor) 0 else forum.unreadCount)
            }
        }
    }

    private fun onUpdate(update: TdApi.Object) {
        when (update) {
            is TdApi.UpdateChatHasProtectedContent -> {
                if (update.chatId == chatId && update.hasProtectedContent && ui.value.replyTo?.selectedQuote != null) reply(null)
                return
            }
            is TdApi.UpdateMessageIsPinned -> if (update.chatId == chatId) loadPinned()
            is TdApi.UpdateNewMessage -> if (update.message.chatId == chatId && update.message.schedulingState != null) {
                loadScheduled()
                return
            } else if (update.message.chatId == chatId && inTopic(update.message)) {
                if (!update.message.isOutgoing) refreshTopicCount()
                if (ui.value.detached) {
                    if (update.message.isOutgoing) scope.launch(worker) { latest() }
                    return
                }
                messages[update.message.id] = update.message
                if (update.message.effectId != 0L && update.message.sendingState == null) {
                    ui.value = ui.value.copy(effectMessages = ui.value.effectMessages + update.message.id)
                }
            } else return
            is TdApi.UpdateMessageSendSucceeded -> if (update.message.chatId == chatId && inTopic(update.message)) {
                if (ui.value.detached && update.oldMessageId !in messages) return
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
                refreshTopicCount()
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
                ui.value = ui.value.copy(topicMentions = update.unreadMentionCount, topicReactions = update.unreadReactionCount)
                    .readThrough(maxOf(ui.value.lastReadInbox, update.lastReadInboxMessageId))
                refreshTopicCount()
            } else return
            is TdApi.UpdateChatReadInbox -> if (threadId == 0L && update.chatId == chatId) {
                when {
                    topicId == 0 -> ui.value = ui.value.readThrough(update.lastReadInboxMessageId, update.unreadCount)
                    update.unreadCount == 0 -> {
                        topicRefresh?.cancel()
                        ui.value = ui.value.readThrough(maxOf(ui.value.lastReadInbox, update.lastReadInboxMessageId), 0)
                    }
                    // A nonzero forum total includes other topics.
                    else -> refreshTopicCount()
                }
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
                replyToChatId = parts.first().replyToChatId,
                comments = commentsPost?.comments ?: captioned.comments,
                commentsMessageId = commentsPost?.commentsMessageId ?: captioned.commentsMessageId,
                commenters = commentsPost?.commenters ?: captioned.commenters,
            )
            index = end + 1
        }
        val wanted = sorted.filter { it.replyToId != 0L && (it.replyToChatId != chatId || it.replyToId !in messages) }
        ui.value = ui.value.copy(messages = grouped, replies = replies.mapValues { it.value.toUi(readOutbox) }, loading = loading, reachedEnd = reachedEnd)
        for (item in wanted) loadReply(item)
    }

    suspend fun loadFullMessage(message: UiMessage) = kotlinx.coroutines.withContext(worker) {
        val preview = message.content as? TdApi.MessageRichMessage ?: return@withContext
        val original = messages[message.id] ?: threadMessages[message.id] ?: return@withContext
        if (preview.message.isFull || original.content !== preview) return@withContext
        val full = try {
            graph.td.send(TdApi.GetFullRichMessage(chatId, message.id))
        } catch (_: TdException) { return@withContext }
        if (full.isFull && original.content === preview && (messages[message.id] ?: threadMessages[message.id]) === original) {
            original.content = TdApi.MessageRichMessage(full)
            publish()
        }
    }

    private fun loadReply(item: UiMessage) {
        val key = item.replyToChatId to item.replyToId
        if (key in replies || !loadingReplies.add(key)) return
        scope.launch(worker) {
            val found = runCatching { graph.td.send(TdApi.GetRepliedMessage(chatId, item.id)) }.getOrNull()
            if (found != null) {
                replies[key] = found
                publish()
            }
        }
    }

    suspend fun reveal(id: Long): Boolean = kotlinx.coroutines.withContext(worker) {
        if (id in messages) return@withContext true
        val version = generation
        val around = runCatching { history(id, -20, 60) }.getOrNull()?.messages.orEmpty().filterNotNull()
        val page = if (around.any { it.id == id }) around else {
            val target = runCatching { graph.td.send(TdApi.GetMessage(chatId, id)) }.getOrNull()?.takeIf(::inTopic) ?: return@withContext false
            listOf(target)
        }
        if (version != generation) return@withContext false
        replaceHistory(page, true)
        true
    }

    private fun replaceHistory(page: List<TdApi.Message>, detached: Boolean) {
        generation++
        loadingHistoryPage = false
        messages.clear()
        page.associateByTo(messages) { it.id }
        ui.value = ui.value.copy(detached = detached, unreadAnchor = 0)
        publish(loading = false, reachedEnd = false)
    }

    suspend fun beginning(): Long? = kotlinx.coroutines.withContext(worker) {
        val version = generation
        val page = history(1, -59, 60).messages.filterNotNull()
        if (version != generation) return@withContext null
        if (page.isNotEmpty()) replaceHistory(page, true)
        page.minOfOrNull { it.id }
    }

    suspend fun latest() = kotlinx.coroutines.withContext(worker) {
        val version = generation
        val page = runCatching { history(0, 0, 60) }.getOrNull() ?: return@withContext false
        if (version != generation) return@withContext false
        replaceHistory(page.messages.filterNotNull(), false)
        true
    }

    suspend fun loadNewer() = kotlinx.coroutines.withContext(worker) {
        if (!ui.value.detached) return@withContext
        val version = generation
        val from = messages.keys.maxOrNull() ?: return@withContext
        val page = runCatching { history(from, -49, 50) }.getOrNull() ?: return@withContext
        if (version != generation) return@withContext
        val newer = page.messages.filterNotNull().filter { it.id > from }
        if (newer.isEmpty()) ui.value = ui.value.copy(detached = false)
        else {
            newer.associateByTo(messages) { it.id }
            publish()
        }
    }

    suspend fun search(query: String, cursor: Long): TdApi.FoundChatMessages {
        return graph.td.send(TdApi.SearchChatMessages(chatId, topic, query, null, cursor, 0, 50, null))
    }

    suspend fun oldestUnread(mention: Boolean): Long? {
        val filter = if (mention) TdApi.SearchMessagesFilterUnreadMention() else TdApi.SearchMessagesFilterUnreadReaction()
        var cursor = 0L
        var oldest: Long? = null
        do {
            val page = graph.td.send(TdApi.SearchChatMessages(chatId, topic, "", null, cursor, 0, 100, filter))
            page.messages.filterNotNull().minOfOrNull { it.id }?.let { oldest = it }
            if (cursor != 0L && page.nextFromMessageId >= cursor) break
            cursor = page.nextFromMessageId
        } while (cursor != 0L)
        return oldest
    }

    suspend fun markActivityRead(mention: Boolean) {
        graph.td.send(when {
            topicId != 0 && mention -> TdApi.ReadAllForumTopicMentions(chatId, topicId)
            topicId != 0 -> TdApi.ReadAllForumTopicReactions(chatId, topicId)
            mention -> TdApi.ReadAllChatMentions(chatId)
            else -> TdApi.ReadAllChatReactions(chatId)
        })
    }

    private val clearedUnreadMark = java.util.concurrent.atomic.AtomicBoolean()

    fun view(ids: List<Long>) {
        if (ids.isEmpty()) return
        val clearMark = topicId == 0 && threadId == 0L &&
            graph.store.chat(chatId)?.isMarkedAsUnread == true && clearedUnreadMark.compareAndSet(false, true)
        graph.scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            try {
                graph.td.send(TdApi.ViewMessages(chatId, ids.toLongArray(), readSource, true))
                if (clearMark) graph.td.send(TdApi.ToggleChatIsMarkedAsUnread(chatId, false))
            } catch (_: TdException) {
                if (clearMark) clearedUnreadMark.set(false)
            }
        }
    }

    fun loadMore() {
        val cursor = ui.value.messages.lastOrNull()?.id
        scope.launch(worker) {
            if (loadingHistoryPage || ui.value.reachedEnd || cursor != ui.value.messages.lastOrNull()?.id) return@launch
            loadingHistoryPage = true
            val version = generation
            var reachedEnd = false
            var continueHistory = false
            try {
                ui.value = ui.value.copy(loading = true)
                val from = messages.keys.minOrNull() ?: 0L
                val page = loadHistoryPage(from)
                if (version != generation) return@launch
                if (threadId != 0L) ui.value = ui.value.copy(threadFailed = page == null)
                val list = page?.messages.orEmpty().filterNotNull()
                val advanced = list.any { from == 0L || it.id < from }
                for (message in list) messages.putIfAbsent(message.id, message)
                reachedEnd = page != null && !advanced
                continueHistory = from == 0L && list.size in 1..9
            } finally {
                if (version == generation) {
                    loadingHistoryPage = false
                    publish(loading = false, reachedEnd = reachedEnd)
                }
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

    internal val quoteLengthMax get() = graph.store.quoteLengthMax

    fun quote(message: UiMessage, start: Int, end: Int) {
        val chat = graph.store.chat(chatId)
        if (chat?.type is TdApi.ChatTypeSecret || chat?.hasProtectedContent == true || end - start > quoteLengthMax) return
        val source = message.quoteSource() ?: return
        if (start < 0 || end > source.text.length || start >= end || source.text.substring(start, end).isBlank()) return
        val entities = source.content.messageBody()?.entities.orEmpty().mapNotNull {
            val from = maxOf(start, it.offset)
            val to = minOf(end, it.offset + it.length)
            if (from >= to) return@mapNotNull null
            when (it.type) {
                is TdApi.TextEntityTypeBold, is TdApi.TextEntityTypeItalic, is TdApi.TextEntityTypeUnderline,
                is TdApi.TextEntityTypeStrikethrough, is TdApi.TextEntityTypeSpoiler, is TdApi.TextEntityTypeCustomEmoji, is TdApi.TextEntityTypeDateTime ->
                    TdApi.TextEntity(from - start, to - from, it.type)
                else -> null
            }
        }
        val text = TdApi.FormattedText(source.text.substring(start, end), entities.toTypedArray())
        reply(source.copy(selectedQuote = TdApi.InputTextQuote(text, emptyArray(), start)))
    }

    val chooseReplyChat = androidx.compose.runtime.mutableStateOf<UiMessage?>(null)

    fun reply(message: UiMessage?) {
        if (message != null && message.replySourceChatId == 0L && ui.value.channel) {
            val chat = graph.store.chat(chatId) ?: return
            if (chat.hasProtectedContent || chatId in graph.store.snapshot.value.protectedChats) return
            scope.launch {
                if (properties(message)?.canBeRepliedInAnotherChat == true) {
                    chooseReplyChat.value = message.copy(replySourceChatId = chatId)
                } else graph.replyUnavailable()
            }
            return
        }
        ui.value = ui.value.copy(replyTo = message, editing = null)
    }

    fun startEdit(message: UiMessage?) {
        val album = message?.takeIf { it.albumId != 0L }?.let { part ->
            ui.value.messages.firstOrNull { it.albumId == part.albumId && it.parts.size > 1 }
        }
        ui.value = ui.value.copy(editing = album ?: message, replyTo = null)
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
                    replyTo = reply?.asInputReply()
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
        scope.launch {
            try { graph.td.send(TdApi.SetPollAnswer(chatId, message.id, options)) }
            catch (e: TdException) { com.pixelgram.android.ui.components.Notice.show(e.error.message) }
        }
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

    private fun videoContent(path: String, caption: TdApi.FormattedText, above: Boolean, animation: Boolean): TdApi.InputMessageContent {
        val retriever = android.media.MediaMetadataRetriever()
        var width = 0
        var height = 0
        var durationMs = 0L
        runCatching {
            retriever.setDataSource(path)
            val rotation = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val w = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) { width = h; height = w } else { width = w; height = h }
            durationMs = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        }
        runCatching { retriever.release() }
        val duration = (durationMs / 1000L).toInt()
        if (animation) {
            val media = TdApi.InputAnimation(TdApi.InputFileLocal(path), null, intArrayOf(), duration.coerceAtLeast(1), width, height)
            return TdApi.InputMessageAnimation(media, caption, above, false)
        }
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

    fun sendPhotos(paths: List<String>, caption: TdApi.FormattedText, captionAbove: Boolean = false, animation: Boolean = false) {
        if (paths.isEmpty() || ui.value.topicClosed) return
        val above = captionAbove && caption.text.isNotBlank() && graph.store.chat(chatId)?.type !is TdApi.ChatTypeSecret
        val reply = ui.value.replyTo
        ui.value = ui.value.copy(replyTo = null)
        val premium = posting.value?.premium ?: (graph.store.snapshot.value.let { it.users[it.meId]?.premium } == true)
        val contents = paths.mapIndexed { index, path ->
            val body = if (index == 0) TdApi.FormattedText(caption.text, com.pixelgram.android.td.LocalPremiumEmoji.outgoing(caption.entities, premium))
                else TdApi.FormattedText("", emptyArray())
            val aboveMedia = above && index < AlbumLimit
            if (isVideoPath(path)) return@mapIndexed videoContent(path, body, aboveMedia, animation && paths.size == 1)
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
            val replyTo = reply?.asInputReply()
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

    fun send(formatted: TdApi.FormattedText, markdown: Boolean = false, options: TdApi.MessageSendOptions? = null, skipPreview: Boolean = false, textFileRoot: java.io.File? = null) {
        if (ui.value.topicClosed) return
        if (formatted.text.isEmpty()) return
        val reply = ui.value.replyTo
        ui.value = ui.value.copy(replyTo = null)
        postMessage(reply) { profile ->
            suspend fun submit(content: TdApi.InputMessageContent, first: Boolean) {
                this.send(TdApi.SendMessage().apply {
                    chatId = this@ChatController.chatId
                    topicId = topic
                    if (first) replyTo = reply?.asInputReply()
                    this.options = options?.let { original ->
                        TdApi.MessageSendOptions().apply {
                            disableNotification = original.disableNotification
                            schedulingState = original.schedulingState
                            effectId = original.effectId
                        }
                    }
                    inputMessageContent = content
                })
            }
            if (textFileRoot != null) {
                val document = try {
                    kotlinx.coroutines.withContext(Dispatchers.IO) { messageDocument(textFileRoot, formatted.text) }
                } catch (_: java.io.IOException) {
                    graph.postingError()
                    return@postMessage
                }
                submit(document, true)
                return@postMessage
            }
            val parsed = if (markdown) runCatching { this.send(TdApi.ParseMarkdown(formatted)) }.getOrDefault(formatted) else formatted
            val premium = profile?.premium ?: (graph.store.snapshot.value.let { it.users[it.meId]?.premium } == true)
            val outgoing = TdApi.FormattedText(parsed.text, com.pixelgram.android.td.LocalPremiumEmoji.outgoing(parsed.entities, premium))
            outgoing.messageParts().forEachIndexed { index, part ->
                submit(TdApi.InputMessageText().apply {
                    text = part
                    if (skipPreview) linkPreviewOptions = TdApi.LinkPreviewOptions().apply { isDisabled = true }
                    clearDraft = profile == null && index == 0
                }, index == 0)
            }
        }
    }

    fun sendContent(content: TdApi.InputMessageContent, options: TdApi.MessageSendOptions? = null, saveAnimation: Boolean = false) {
        if (ui.value.topicClosed) return
        val reply = ui.value.replyTo
        ui.value = ui.value.copy(replyTo = null)
        postMessage(reply) { _ ->
            val request = TdApi.SendMessage().apply {
                chatId = this@ChatController.chatId
                topicId = topic
                replyTo = reply?.asInputReply()
                this.options = options
                inputMessageContent = content
            }
            if (saveAnimation && content is TdApi.InputMessageAnimation && graph.store.chat(chatId)?.type !is TdApi.ChatTypeSecret) {
                sendAndSaveAnimation(request)
            } else send(request)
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

    fun sendLocation(point: TdApi.Location, livePeriod: Int) {
        sendContent(
            if (livePeriod > 0) TdApi.InputMessageLiveLocation(TdApi.LiveLocation(point, livePeriod, 0, 0))
            else TdApi.InputMessageLocation(point),
        )
    }

    fun sendDocuments(paths: List<String>) {
        paths.forEach { path ->
            sendContent(TdApi.InputMessageDocument().apply {
                document = TdApi.InputDocument().apply { document = TdApi.InputFileLocal(path) }
                caption = TdApi.FormattedText("", emptyArray())
            })
        }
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

private fun TdApi.MessageContent.messageBody(): TdApi.FormattedText? = when (this) {
    is TdApi.MessageText -> text
    is TdApi.MessagePhoto -> caption
    is TdApi.MessageVideo -> caption
    is TdApi.MessageAnimation -> caption
    is TdApi.MessagePaidMedia -> caption
    is TdApi.MessageDocument -> caption
    is TdApi.MessageVoiceNote -> caption
    is TdApi.MessageAudio -> caption
    else -> null
}

internal fun UiMessage.asInputReply(): TdApi.InputMessageReplyTo =
    if (replySourceChatId != 0L) TdApi.InputMessageReplyToExternalMessage(replySourceChatId, id, selectedQuote, 0, pollOptionId)
    else TdApi.InputMessageReplyToMessage(id, selectedQuote, 0, pollOptionId)

internal fun UiMessage.quoteSource(): UiMessage? {
    val source = parts.firstOrNull { it.text == text } ?: this
    return source.takeIf { it.id > 0 && !it.service && !it.pending && !it.failed && text.isNotBlank() && it.content.messageBody()?.text == text }
}

internal fun TdApi.Message.toUi(readOutbox: Long): UiMessage {
    val (text, entities) = content.messageBody()?.let { it.text to it.entities.toList() } ?: when (val c = content) {
        is TdApi.MessageVideoNote, is TdApi.MessageSticker -> "" to emptyList()
        is TdApi.MessageRichMessage -> richMessageText(c) to emptyList()
        else -> (if (isRichContent(content) || isService(content)) "" else contentPreview(content).second) to emptyList()
    }
    val photo = (content as? TdApi.MessagePhoto)?.photo
    val size = photo?.displaySize()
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
        canBeSaved = canBeSaved,
        date = date,
        text = text,
        entities = com.pixelgram.android.td.LocalPremiumEmoji.incoming(text, entities),
        content = content,
        replyToId = (replyTo as? TdApi.MessageReplyToMessage)?.messageId ?: 0,
        replyToChatId = (replyTo as? TdApi.MessageReplyToMessage)?.chatId ?: 0,
        replyPollOptionId = (replyTo as? TdApi.MessageReplyToMessage)?.pollOptionId.orEmpty(),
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

object ChatUiMapper {
    fun TdApi.Message.ui(): UiMessage = toUi(Long.MAX_VALUE).copy(chatId = chatId)
}

internal fun isVideoPath(path: String): Boolean = path.substringAfterLast('.', "").lowercase() in setOf("mp4", "mov", "webm", "mkv", "3gp", "m4v")
