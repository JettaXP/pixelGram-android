package com.pixelgram.android.td

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

enum class ChatKind { Private, Bot, Group, Forum, Channel, Secret, Saved }

@Immutable
data class ChatRow(
    val id: Long,
    val title: String,
    val kind: ChatKind,
    val userId: Long,
    val photoFileId: Int,
    val photoPath: String?,
    val minithumb: ByteArray?,
    val preview: MessagePreview?,
    val date: Int,
    val outgoing: Boolean,
    val unread: Int,
    val mentions: Int,
    val pinned: Boolean,
    val muted: Boolean,
    val verified: Boolean,
    val online: Boolean,
    val order: Long,
    val lastMessageId: Long = 0,
    val outbox: Int = 0,
    val unreadReactions: Int = 0,
    val list: String = LIST_MAIN,
    val activity: TdApi.ChatAction? = null,
    val deleted: Boolean = false,
    val scam: Boolean = false,
    val fake: Boolean = false,
    val forum: Boolean = false,
    val official: Boolean = false,
    val communityId: Long = 0L,
)

@Immutable
data class CommunityInfo(val id: Long, val name: String, val photoFileId: Int = 0, val minithumb: ByteArray? = null)

@Immutable
data class FolderInfo(val id: Int, val title: String, val icon: String?, val colorId: Int = -1, val shareable: Boolean = false, val hasLinks: Boolean = false)

@Immutable
data class UnreadInfo(val chats: Int, val unmuted: Int)

enum class Seen { Online, Offline, Recently, Week, Month, LongAgo }

@Immutable
data class UserInfo(
    val id: Long,
    val firstName: String,
    val lastName: String,
    val username: String?,
    val phone: String,
    val online: Boolean,
    val lastSeen: Int,
    val photoFileId: Int,
    val bigPhotoFileId: Int = 0,
    val minithumb: ByteArray? = null,
    val premium: Boolean,
    val verified: Boolean,
    val bot: Boolean,
    val localPhoto: String? = null,
    val contact: Boolean = false,
    val scam: Boolean = false,
    val fake: Boolean = false,
    val usernames: List<String> = emptyList(),
    val deleted: Boolean = false,
    val support: Boolean = false,
    val seen: Seen = Seen.Recently,
    val emojiStatus: Long = 0L,
    val accentColorId: Int = 0,
    val backgroundEmojiId: Long = 0L,
    val profileAccentColorId: Int = -1,
    val profileEmojiId: Long = 0L,
) {
    val name: String get() = if (deleted) "Deleted Account" else listOf(firstName, lastName).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Deleted Account" }
}

@Immutable
data class StoryOwner(val chatId: Long, val storyIds: List<Int>, val maxRead: Int, val order: Long, val archived: Boolean) {
    val unread: Boolean get() = storyIds.any { it > maxRead }
}

@Immutable
data class FileProgress(val downloaded: Long, val total: Long, val active: Boolean, val done: Boolean, val uploaded: Boolean = false)

@Immutable
data class StoreSnapshot(
    val lists: Map<String, List<ChatRow>> = emptyMap(),
    val folders: List<FolderInfo> = emptyList(),
    val users: Map<Long, UserInfo> = emptyMap(),
    val files: Map<Int, String> = emptyMap(),
    val meId: Long = 0,
    val unread: Map<String, UnreadInfo> = emptyMap(),
    val stories: List<StoryOwner> = emptyList(),
    val progress: Map<Int, FileProgress> = emptyMap(),
    val communities: Map<Long, CommunityInfo> = emptyMap(),
    val chatCommunities: Map<Long, Long> = emptyMap(),
    val activities: Map<Long, List<TdApi.UpdateChatAction>> = emptyMap(),
    val protectedChats: Set<Long> = emptySet(),
    val mentions: Map<Long, Int> = emptyMap(),
    val pendingJoinRequests: Map<Long, Int> = emptyMap(),
)

private val OfficialSupergroupIds = setOf(4378271602L, 5852511357L)
private const val OfficialChannel = "pixelgramclient"
private val OfficialChatIds = setOf(-1005852511357L, 8792845690L)

object Community {
    const val CHANNEL_CHAT_ID = -1004378271602L
    const val CHAT_CHAT_ID = -1005852511357L
    const val CHANNEL_SUPERGROUP_ID = 4378271602L
    const val CHAT_SUPERGROUP_ID = 5852511357L
    const val CHANNEL_TITLE = "pixelGram Client"
    const val CHAT_TITLE = "pixelGram Chat"
}

const val LIST_MAIN = "main"
const val LIST_ARCHIVE = "archive"
fun folderKey(id: Int) = "folder:$id"

private fun TdApi.ChatList.key(): String = when (this) {
    is TdApi.ChatListMain -> LIST_MAIN
    is TdApi.ChatListArchive -> LIST_ARCHIVE
    is TdApi.ChatListFolder -> folderKey(chatFolderId)
    else -> "other"
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class TdStore(private val td: TdClient, private val scope: CoroutineScope, context: android.content.Context? = null) {
    private val local = context?.getSharedPreferences("local_profiles", android.content.Context.MODE_PRIVATE)

    private val hiddenKey = "hidden_chats_${td.accountId}"
    private val hiddenIds = kotlinx.coroutines.flow.MutableStateFlow(local?.getStringSet(hiddenKey, null).orEmpty().mapNotNull { it.toLongOrNull() }.toSet())
    val hidden: kotlinx.coroutines.flow.StateFlow<Set<Long>> = hiddenIds

    fun setHidden(chatId: Long, hide: Boolean) {
        if (chatId == 0L) return
        val ids = if (hide) hiddenIds.value + chatId else hiddenIds.value - chatId
        local?.edit()?.putStringSet(hiddenKey, ids.map { it.toString() }.toSet())?.apply()
        hiddenIds.value = ids
        touch()
    }

    fun displayTitle(chat: TdApi.Chat): String = (chat.type as? TdApi.ChatTypePrivate)?.let { displayOverride(it.userId) } ?: chat.title

    private fun displayOverride(id: Long): String? =
        if (showServerName(id)) originalName(id) ?: rawName(id) else localName(id)

    fun localName(userId: Long): String? = local?.getString("name_$userId", null)

    fun originalName(userId: Long): String? = local?.getString("orig_$userId", null)

    fun showServerName(userId: Long): Boolean = local?.getBoolean("server_name_$userId", false) ?: false

    fun setShowServerName(userId: Long, show: Boolean) {
        local?.edit()?.putBoolean("server_name_$userId", show)?.apply()
        touch()
    }

    fun rememberOriginalName(userId: Long, name: String) {
        if (originalName(userId) == null && name.isNotBlank()) local?.edit()?.putString("orig_$userId", name.trim())?.apply()
    }

    fun setOriginalName(userId: Long, name: String) {
        if (name.isNotBlank()) local?.edit()?.putString("orig_$userId", name.trim())?.apply()
    }

    fun rawName(userId: Long): String? = users[userId]?.let { listOf(it.firstName, it.lastName).filter { p -> p.isNotBlank() }.joinToString(" ") }

    fun refreshUser(userId: Long) {
        if (userId == 0L) return
        scope.launch(worker) {
            val user = runCatching { td.send(TdApi.GetUser(userId)) }.getOrNull() ?: return@launch
            users[user.id] = user
            publish()
        }
    }

    fun localPhoto(userId: Long): String? = local?.getString("photo_$userId", null)?.takeIf { java.io.File(it).isFile }

    fun setLocalName(userId: Long, name: String?) {
        local?.edit()?.apply { if (name.isNullOrBlank()) remove("name_$userId") else putString("name_$userId", name.trim()) }?.apply()
        touch()
    }

    fun setLocalPhoto(userId: Long, path: String?) {
        local?.edit()?.apply { if (path == null) remove("photo_$userId") else putString("photo_$userId", path) }?.apply()
        touch()
    }

    private val worker = Dispatchers.Default.limitedParallelism(1)
    private val chats = HashMap<Long, TdApi.Chat>()
    private val users = HashMap<Long, TdApi.User>()
    private val files = HashMap<Int, String>()
    private var folders: List<FolderInfo> = emptyList()
    private val requested = HashSet<Int>()
    private var meId = 0L
    private val unread = HashMap<String, UnreadInfo>()
    private val stories = HashMap<Long, StoryOwner>()
    private val localPhotos = HashMap<Long, String>()
    private val progress = HashMap<Int, FileProgress>()
    private val supergroups = HashMap<Long, TdApi.Supergroup>()
    private val activities = HashMap<Long, LinkedHashMap<Pair<Long, Int>, TdApi.UpdateChatAction>>()
    private val communities = HashMap<Long, TdApi.Community>()
    private val supergroupCommunity = HashMap<Long, Long>()
    private val supergroupRequests = HashSet<Long>()

    private val mentionChanges = kotlinx.coroutines.flow.MutableSharedFlow<Long>(extraBufferCapacity = 32, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    internal val mentionRefreshes: kotlinx.coroutines.flow.SharedFlow<Long> = mentionChanges

    private val forumRefreshes = mutableMapOf<Long, kotlinx.coroutines.Job>()

    private fun refreshForumUnread(chatId: Long) {
        val chat = chats[chatId] ?: return
        if (chat.unreadCount == 0) return
        forumRefreshes.remove(chatId)?.cancel()
        forumRefreshes[chatId] = scope.launch(worker) {
            kotlinx.coroutines.delay(180)
            forumRefreshes.remove(chatId)
            val before = chat.unreadCount
            val cursor = chat.lastReadInboxMessageId
            val latest = try { td.send(TdApi.GetChat(chatId)) } catch (_: TdException) { return@launch }
            if (chats[chatId] !== chat || chat.unreadCount != before || chat.lastReadInboxMessageId != cursor ||
                latest.lastReadInboxMessageId < cursor) return@launch
            chat.lastReadInboxMessageId = latest.lastReadInboxMessageId
            chat.unreadCount = latest.unreadCount
            if (before != chat.unreadCount) touch()
        }
    }

    internal fun voiceStarted(chatId: Long, messageId: Long, outgoing: Boolean) {
        if (outgoing || chatId == 0L || messageId <= 0L) return
        scope.launch(worker) {
            try {
                td.send(TdApi.OpenMessageContent(chatId, messageId))
                mentionChanges.emit(chatId)
                val chat = chats[chatId] ?: return@launch
                val before = chat.unreadMentionCount
                if (before == 0) return@launch
                val count = td.send(TdApi.GetChat(chatId)).unreadMentionCount
                if (chats[chatId] === chat && chat.unreadMentionCount == before && count != before) {
                    chat.unreadMentionCount = count
                    touch()
                }
            } catch (_: TdException) {
                return@launch
            }
        }
    }

    private val dirty = MutableStateFlow(0L)
    private val snapshotFlow = MutableStateFlow(StoreSnapshot())
    val snapshot: StateFlow<StoreSnapshot> = snapshotFlow.asStateFlow()
    private val activeSharesFlow = MutableStateFlow<List<LiveShare>>(emptyList())
    internal val activeShares = activeSharesFlow.asStateFlow()
    private val chatThemesFlow = MutableStateFlow<List<TdApi.EmojiChatTheme>>(emptyList())
    val chatThemes = chatThemesFlow.asStateFlow()
    private val backgroundChanges = MutableStateFlow(0L)
    val backgroundVersion = backgroundChanges.asStateFlow()
    private val savedTopicsFlow = kotlinx.coroutines.flow.MutableStateFlow<Map<Long, TdApi.SavedMessagesTopic>>(emptyMap())
    val savedTopics: StateFlow<Map<Long, TdApi.SavedMessagesTopic>> = savedTopicsFlow.asStateFlow()
    private val connectionFlow = MutableStateFlow<TdApi.ConnectionState>(TdApi.ConnectionStateReady())
    val connection: StateFlow<TdApi.ConnectionState> = connectionFlow.asStateFlow()
    val unconfirmedSession = MutableStateFlow<TdApi.UnconfirmedSession?>(null)
    @Volatile var giftSellPeriod: Int = DefaultGiftSellPeriod
        private set
    @Volatile var quoteLengthMax: Int = 1024
        private set

    fun canSellGift(sellStarCount: Long, date: Int): Boolean =
        sellStarCount > 0 && date > 0 && date.toLong() + giftSellPeriod > System.currentTimeMillis() / 1000L

    init {
        scope.launch(worker) { td.updates.collect(::apply) }
        scope.launch(worker) { dirty.sample(50).collect { publish() } }
    }

    private fun touch() {
        dirty.value = dirty.value + 1
    }

    private fun apply(update: TdApi.Object) {
        when (update) {
            is TdApi.UpdateSavedMessagesTopic -> savedTopicsFlow.value = savedTopicsFlow.value + (update.topic.id to update.topic)
            is TdApi.UpdateConnectionState -> connectionFlow.value = update.state
            is TdApi.UpdateAccentColors -> AccentColors.update(update.colors)
            is TdApi.UpdateProfileAccentColors -> ProfileAccentColors.update(update.colors)
            is TdApi.UpdateNewChat -> chats[update.chat.id] = update.chat
            is TdApi.UpdateAvailableMessageEffects -> MessageEffects.ids = update.reactionEffectIds.toList() + update.stickerEffectIds.toList()
            is TdApi.UpdateChatPendingJoinRequests -> chats[update.chatId]?.pendingJoinRequests = update.pendingJoinRequests
            is TdApi.UpdateChatTitle -> chats[update.chatId]?.title = update.title
            is TdApi.UpdateChatHasProtectedContent -> chats[update.chatId]?.hasProtectedContent = update.hasProtectedContent
            is TdApi.UpdateChatPhoto -> chats[update.chatId]?.photo = update.photo
            is TdApi.UpdateChatLastMessage -> chats[update.chatId]?.let {
                it.lastMessage = update.lastMessage
                for (position in update.positions) setPosition(it, position)
            }
            is TdApi.UpdateChatPosition -> chats[update.chatId]?.let { setPosition(it, update.position) }
            is TdApi.UpdateForumTopic -> { refreshForumUnread(update.chatId); return }
            is TdApi.UpdateChatIsMarkedAsUnread -> chats[update.chatId]?.isMarkedAsUnread = update.isMarkedAsUnread
            is TdApi.UpdateChatReadInbox -> chats[update.chatId]?.let {
                forumRefreshes.remove(update.chatId)?.cancel()
                it.lastReadInboxMessageId = update.lastReadInboxMessageId
                it.unreadCount = update.unreadCount
            }
            is TdApi.UpdateChatBusinessBotManageBar -> chats[update.chatId]?.businessBotManageBar = update.businessBotManageBar
            is TdApi.UpdateChatReadOutbox -> chats[update.chatId]?.lastReadOutboxMessageId = update.lastReadOutboxMessageId
            is TdApi.UpdateChatUnreadReactionCount -> chats[update.chatId]?.unreadReactionCount = update.unreadReactionCount
            is TdApi.UpdateMessageUnreadReactions -> chats[update.chatId]?.unreadReactionCount = update.unreadReactionCount
            is TdApi.UpdateMessageMentionRead -> {
                chats[update.chatId]?.unreadMentionCount = update.unreadMentionCount
                mentionChanges.tryEmit(update.chatId)
            }
            is TdApi.UpdateChatUnreadMentionCount -> {
                chats[update.chatId]?.unreadMentionCount = update.unreadMentionCount
                mentionChanges.tryEmit(update.chatId)
            }
            is TdApi.UpdateChatNotificationSettings -> chats[update.chatId]?.notificationSettings = update.notificationSettings
            is TdApi.UpdateUser -> {
                users[update.user.id] = update.user
                if (!update.user.isContact) {
                    val fresh = listOf(update.user.firstName, update.user.lastName).filter { it.isNotBlank() }.joinToString(" ")
                    if (fresh.isNotBlank()) setOriginalName(update.user.id, fresh)
                }
            }
            is TdApi.UpdateUnconfirmedSession -> unconfirmedSession.value = update.session
            is TdApi.UpdateActiveLiveLocationMessages -> {
                activeSharesFlow.value = update.messages.mapNotNull { it.liveShare() }
                return
            }
            is TdApi.UpdateEmojiChatThemes -> chatThemesFlow.value = update.chatThemes.toList()
            is TdApi.UpdateChatBackground -> {
                chats[update.chatId]?.background = update.background
                backgroundChanges.value++
            }
            is TdApi.UpdateChatTheme -> {
                chats[update.chatId]?.theme = update.theme
                backgroundChanges.value++
            }
            is TdApi.UpdateSupergroup -> supergroups[update.supergroup.id] = update.supergroup
            is TdApi.UpdateCommunity -> {
                communities[update.community.id] = update.community
                update.community.photo?.small?.let { file ->
                    if (file.local.isDownloadingCompleted && file.local.path.isNotEmpty()) files[file.id] = file.local.path
                }
            }
            is TdApi.UpdateSupergroupFullInfo -> supergroupCommunity[update.supergroupId] = update.supergroupFullInfo.communityId
            is TdApi.UpdateUserStatus -> users[update.userId]?.status = update.status
            is TdApi.UpdateFile -> {
                val file = update.file
                progress[file.id] = if (file.remote.isUploadingActive) {
                    FileProgress(file.remote.uploadedSize, maxOf(file.size, file.expectedSize), true, false, uploaded = true)
                } else {
                    FileProgress(file.local.downloadedSize, maxOf(file.size, file.expectedSize), file.local.isDownloadingActive, file.local.isDownloadingCompleted)
                }
                if (!file.local.isDownloadingActive || file.local.isDownloadingCompleted) requested.remove(file.id)
                if (file.local.isDownloadingCompleted && file.local.path.isNotBlank()) files[file.id] = file.local.path else files.remove(file.id)
            }
            is TdApi.UpdateChatFolders -> folders = update.chatFolders.map {
                FolderInfo(it.id, it.name.text.text, it.icon?.name, it.colorId, it.isShareable, it.hasMyInviteLinks)
            }
            is TdApi.UpdateUnreadChatCount -> unread[update.chatList.key()] = UnreadInfo(update.unreadCount, update.unreadUnmutedCount)
            is TdApi.UpdateChatAction -> {
                val sender = when (val from = update.senderId) {
                    is TdApi.MessageSenderUser -> from.userId
                    is TdApi.MessageSenderChat -> from.chatId
                    else -> 0L
                }
                if (sender == 0L || sender == meId) return
                val key = sender to ((update.topicId as? TdApi.MessageTopicForum)?.forumTopicId ?: 0)
                val actions = activities.getOrPut(update.chatId) { linkedMapOf() }
                actions.remove(key)
                if (update.action !is TdApi.ChatActionCancel) {
                    actions[key] = update
                    scope.launch(worker) {
                        kotlinx.coroutines.delay(TypingTimeoutMs)
                        if (actions[key] !== update) return@launch
                        actions.remove(key)
                        if (actions.isEmpty()) activities.remove(update.chatId)
                        touch()
                    }
                }
                if (actions.isEmpty()) activities.remove(update.chatId)
            }
            is TdApi.UpdateChatActiveStories -> {
                val active = update.activeStories
                val list = active.list
                if (list == null || active.stories.isEmpty()) {
                    stories.remove(active.chatId)
                } else {
                    stories[active.chatId] = StoryOwner(active.chatId, active.stories.map { it.storyId }, active.maxReadStoryId, active.order, list is TdApi.StoryListArchive)
                }
            }
            is TdApi.UpdateAuthorizationState -> {
                if (update.authorizationState !is TdApi.AuthorizationStateReady) activeSharesFlow.value = emptyList()
                if (update.authorizationState is TdApi.AuthorizationStateReady) {
                    scope.launch(worker) {
                        runCatching {
                            (td.send(TdApi.GetOption("gift_sell_period")) as? TdApi.OptionValueInteger)?.value?.toInt()?.let {
                                giftSellPeriod = it
                            }
                        }
                    }
                }
                return
            }
            is TdApi.UpdateOption -> when (update.name) {
                "my_id" -> meId = (update.value as? TdApi.OptionValueInteger)?.value ?: 0
                "gift_sell_period" -> (update.value as? TdApi.OptionValueInteger)?.value?.toInt()?.let { giftSellPeriod = it }
                "message_reply_quote_length_max" -> (update.value as? TdApi.OptionValueInteger)?.value?.toInt()?.let { quoteLengthMax = it }
            }
            else -> return
        }
        touch()
    }

    private fun setPosition(chat: TdApi.Chat, position: TdApi.ChatPosition) {
        val key = position.list.key()
        val rest = chat.positions.filterNot { it.list.key() == key }
        chat.positions = if (position.order == 0L) rest.toTypedArray() else (rest + position).toTypedArray()
    }

    private fun publish() {
        localPhotos.clear()
        users.keys.forEach { id -> localPhoto(id)?.let { localPhotos[id] = it } }
        val lists = HashMap<String, MutableList<ChatRow>>()
        val pending = mutableMapOf<Long, Int>()
        val protectedChats = mutableSetOf<Long>()
        val mentions = mutableMapOf<Long, Int>()
        val hiddenChats = hiddenIds.value
        for (chat in chats.values) {
            chat.pendingJoinRequests?.totalCount?.takeIf { it > 0 }?.let { pending[chat.id] = it }
            if (chat.unreadMentionCount > 0) mentions[chat.id] = chat.unreadMentionCount
            if (chat.hasProtectedContent) protectedChats.add(chat.id)
            if (chat.id in hiddenChats) continue
            val privateUser = (chat.type as? TdApi.ChatTypePrivate)?.userId
            if (privateUser != null && users[privateUser]?.usernames?.activeUsernames?.any { it.equals(ServiceBot, ignoreCase = true) } == true) continue
            for (position in chat.positions) {
                if (position.order == 0L) continue
                lists.getOrPut(position.list.key()) { ArrayList() } += row(chat, position)
            }
        }
        val sorted = lists.mapValues { (_, rows) -> rows.sortedByDescending { it.order } }
        val userInfo = users.mapValues { (id, user) ->
            val info = user.info()
            val name = displayOverride(id)
            val named = if (name != null) info.copy(firstName = name, lastName = "") else info
            localPhoto(id)?.let { named.copy(localPhoto = it) } ?: named
        }

        val storyRow = stories.values.filter { !it.archived }.sortedWith(compareByDescending<StoryOwner> { it.chatId == meId }.thenByDescending { it.order })
        val communityInfos = communities.mapValues { (_, c) -> CommunityInfo(c.id, c.name, c.photo?.small?.id ?: 0, c.photo?.minithumbnail?.data) }
        val chatCommunities = HashMap<Long, Long>()
        for (chat in chats.values) {
            val supergroupId = (chat.type as? TdApi.ChatTypeSupergroup)?.supergroupId ?: continue
            val communityId = supergroupCommunity[supergroupId] ?: continue
            if (communityId != 0L) chatCommunities[chat.id] = communityId
        }
        snapshotFlow.value = StoreSnapshot(sorted, folders, userInfo, HashMap(files), meId, HashMap(unread), storyRow, HashMap(progress), communityInfos, chatCommunities, activities.mapValues { it.value.values.toList() }, protectedChats, mentions, pending)
        for (community in communityInfos.values) if (community.photoFileId != 0) requestFile(community.photoFileId)
        for (owner in storyRow.take(20)) chats[owner.chatId]?.photo?.small?.id?.let { requestFile(it) }
        val wanted = sorted[LIST_MAIN].orEmpty().take(60).mapNotNull { it.photoFileId.takeIf { id -> id != 0 } }
        for (id in wanted) requestFile(id)
    }

    private fun row(chat: TdApi.Chat, position: TdApi.ChatPosition): ChatRow {
        val type = chat.type
        val userId = when (type) {
            is TdApi.ChatTypePrivate -> type.userId
            is TdApi.ChatTypeSecret -> type.userId
            else -> 0L
        }
        val user = users[userId]
        val kind = when {
            userId != 0L && userId == meId -> ChatKind.Saved
            type is TdApi.ChatTypeSecret -> ChatKind.Secret
            type is TdApi.ChatTypePrivate && user?.type is TdApi.UserTypeBot -> ChatKind.Bot
            type is TdApi.ChatTypePrivate -> ChatKind.Private
            type is TdApi.ChatTypeSupergroup && type.isChannel -> ChatKind.Channel
            type is TdApi.ChatTypeSupergroup && supergroups[type.supergroupId]?.isForum == true -> ChatKind.Forum
            else -> ChatKind.Group
        }
        val photoId = chat.photo?.small?.id ?: 0
        val last = chat.lastMessage
        return ChatRow(
            id = chat.id,
            title = displayOverride(userId).takeIf { userId != 0L } ?: chat.title,
            kind = kind,
            userId = userId,
            photoFileId = photoId,
            photoPath = localPhotos[userId] ?: files[photoId],
            minithumb = chat.photo?.minithumbnail?.data,
            preview = last?.let { previewOf(it, chat, users) },
            date = last?.date ?: 0,
            outgoing = last?.isOutgoing == true && last.isChannelPost != true,
            unread = chat.unreadCount,
            mentions = chat.unreadMentionCount,
            unreadReactions = chat.unreadReactionCount,
            pinned = position.isPinned,
            muted = chat.notificationSettings.muteFor > 0,
            verified = user?.verificationStatus?.isVerified == true || (type as? TdApi.ChatTypeSupergroup)?.let { supergroups[it.supergroupId]?.verificationStatus?.isVerified } == true,
            scam = user?.verificationStatus?.isScam == true || (type as? TdApi.ChatTypeSupergroup)?.let { supergroups[it.supergroupId]?.verificationStatus?.isScam } == true,
            fake = user?.verificationStatus?.isFake == true || (type as? TdApi.ChatTypeSupergroup)?.let { supergroups[it.supergroupId]?.verificationStatus?.isFake } == true,
            online = user?.status is TdApi.UserStatusOnline && user.type !is TdApi.UserTypeBot,
            order = position.order,
            lastMessageId = last?.id ?: 0,
            outbox = when {
                last == null || !last.isOutgoing || last.isChannelPost -> 0
                last.sendingState is TdApi.MessageSendingStateFailed -> 4
                last.sendingState != null -> 3
                last.id <= chat.lastReadOutboxMessageId || chat.id == meId -> 2
                else -> 1
            },
            list = position.list.key(),
            activity = activities[chat.id]?.values?.lastOrNull()?.action,
            deleted = user?.type is TdApi.UserTypeDeleted,
            forum = (type as? TdApi.ChatTypeSupergroup)?.let { supergroups[it.supergroupId]?.isForum } == true,
            official = isOfficial(chat.id),
            communityId = (type as? TdApi.ChatTypeSupergroup)?.let { supergroupCommunity[it.supergroupId] } ?: 0L,
        )
    }

    fun requestFile(fileId: Int, priority: Int = 8) {
        if (fileId == 0 || fileId in files || !requested.add(fileId)) return
        scope.launch(worker) {
            val file = runCatching { td.send(TdApi.DownloadFile(fileId, priority, 0, 0, false)) }.getOrNull()
            if (file == null || !file.local.isDownloadingActive || file.local.isDownloadingCompleted) requested.remove(fileId)
            if (file != null && file.local.isDownloadingCompleted && file.local.path.isNotEmpty()) {
                files[file.id] = file.local.path
                touch()
            }
        }
    }

    suspend fun restoreChatThemes() {
        if (chatThemesFlow.value.isNotEmpty()) return
        val updates = try {
            td.send(TdApi.GetCurrentState()).updates
        } catch (_: TdException) {
            return
        }
        val latest = updates.filterIsInstance<TdApi.UpdateEmojiChatThemes>().lastOrNull() ?: return
        chatThemesFlow.compareAndSet(emptyList(), latest.chatThemes.toList())
    }

    fun requestPreview(fileId: Int) {
        scope.launch(worker) { requestFile(fileId, 32) }
    }

    fun requestFileAsync(fileId: Int) {
        scope.launch(worker) { requestFile(fileId, 16) }
    }

    fun chat(chatId: Long): TdApi.Chat? = chats[chatId]

    internal fun canReceiveExternalReply(chatId: Long): Boolean {
        val chat = chats[chatId] ?: return false
        if (chat.type is TdApi.ChatTypeSecret) return false
        val type = chat.type as? TdApi.ChatTypeSupergroup ?: return chat.permissions.canSendBasicMessages
        return when (val status = supergroups[type.supergroupId]?.status) {
            is TdApi.ChatMemberStatusCreator -> true
            is TdApi.ChatMemberStatusAdministrator -> !type.isChannel || status.rights.canPostMessages
            is TdApi.ChatMemberStatusRestricted -> !type.isChannel && status.isMember && status.permissions.canSendBasicMessages
            is TdApi.ChatMemberStatusBanned, is TdApi.ChatMemberStatusLeft -> false
            else -> !type.isChannel && chat.permissions.canSendBasicMessages
        }
    }

    fun isOfficial(chatId: Long): Boolean {
        if (chatId in OfficialChatIds) return true
        val id = (chats[chatId]?.type as? TdApi.ChatTypeSupergroup)?.supergroupId ?: return false
        if (id in OfficialSupergroupIds) return true
        return supergroups[id]?.usernames?.activeUsernames?.any { it.equals(OfficialChannel, ignoreCase = true) } == true
    }

    fun ensureChatCommunity(chatId: Long) {
        scope.launch(worker) {
            val supergroupId = (chats[chatId]?.type as? TdApi.ChatTypeSupergroup)?.supergroupId ?: return@launch
            if (supergroupId in supergroupCommunity || !supergroupRequests.add(supergroupId)) return@launch
            val full = runCatching { td.send(TdApi.GetSupergroupFullInfo(supergroupId)) }.getOrNull()
            supergroupRequests.remove(supergroupId)
            if (full == null) return@launch
            supergroupCommunity.putIfAbsent(supergroupId, full.communityId)
            touch()
        }
    }

    fun download(fileId: Int) {
        if (fileId == 0) return
        scope.launch(worker) {
            requested.remove(fileId)
            runCatching { td.send(TdApi.DownloadFile(fileId, 32, 0, 0, false)) }
        }
    }

    fun cancelDownload(fileId: Int) {
        scope.launch(worker) {
            runCatching { td.send(TdApi.CancelDownloadFile(fileId, false)) }
            progress[fileId]?.let { progress[fileId] = it.copy(active = false) }
            requested.remove(fileId)
            touch()
        }
    }

    fun markStoriesRead(chatId: Long, storyId: Int) {
        scope.launch(worker) {
            val owner = stories[chatId] ?: return@launch
            if (storyId > owner.maxRead) {
                stories[chatId] = owner.copy(maxRead = storyId)
                touch()
            }
        }
    }
}

private fun TdApi.User.info() = UserInfo(
    id = id,
    firstName = firstName,
    lastName = lastName,
    username = usernames?.activeUsernames?.firstOrNull(),
    phone = phoneNumber,
    online = status is TdApi.UserStatusOnline && type !is TdApi.UserTypeBot,
    lastSeen = (status as? TdApi.UserStatusOffline)?.wasOnline ?: 0,
    photoFileId = profilePhoto?.small?.id ?: 0,
    bigPhotoFileId = profilePhoto?.big?.id ?: 0,
    minithumb = profilePhoto?.minithumbnail?.data,
    premium = isPremium,
    verified = verificationStatus?.isVerified == true,
    bot = type is TdApi.UserTypeBot,
    deleted = type is TdApi.UserTypeDeleted,
    contact = isContact,
    scam = verificationStatus?.isScam == true,
    fake = verificationStatus?.isFake == true,
    usernames = usernames?.activeUsernames?.toList().orEmpty(),
    support = isSupport,
    emojiStatus = (emojiStatus?.type as? TdApi.EmojiStatusTypeCustomEmoji)?.customEmojiId ?: 0L,
    accentColorId = accentColorId,
    backgroundEmojiId = backgroundCustomEmojiId,
    profileAccentColorId = profileAccentColorId,
    profileEmojiId = profileBackgroundCustomEmojiId,
    seen = if (type is TdApi.UserTypeBot) Seen.LongAgo else when (status) {
        is TdApi.UserStatusOnline -> Seen.Online
        is TdApi.UserStatusOffline -> Seen.Offline
        is TdApi.UserStatusLastWeek -> Seen.Week
        is TdApi.UserStatusLastMonth -> Seen.Month
        is TdApi.UserStatusEmpty -> Seen.LongAgo
        else -> Seen.Recently
    },
)

private const val TypingTimeoutMs = 6_000L
private const val DefaultGiftSellPeriod = 7 * 24 * 60 * 60

private const val ServiceBot = "pixelGramCI_bot"
