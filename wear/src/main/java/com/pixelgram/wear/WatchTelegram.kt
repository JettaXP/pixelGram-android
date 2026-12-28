package com.pixelgram.wear

import android.content.Context
import android.os.Build
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi as T
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class Folder(val id: Int, val title: String) {
    fun list(): T.ChatList = when (id) {
        0 -> T.ChatListMain()
        -1 -> T.ChatListArchive()
        else -> T.ChatListFolder(id)
    }
}
internal val allChats = Folder(0, "All Chats")
internal val archive = Folder(-1, "Archived Chats")

internal data class Room(val id: Long, val title: String, val preview: String = "", val photo: T.File? = null,
                         val thread: Long = 0, val writable: Boolean = true, val voice: Boolean = true, val saved: Boolean = false, val unread: Int = 0,
                         val pins: Set<Int> = emptySet(), val muted: Boolean = false,
                         val archived: Boolean = false, val marked: Boolean = false)

internal fun albums(messages: List<T.Message>): List<List<T.Message>> {
    val result = mutableListOf<MutableList<T.Message>>()
    for (m in messages) {
        if (m.mediaAlbumId != 0L && result.lastOrNull()?.first()?.mediaAlbumId == m.mediaAlbumId)
            result.last().add(m)
        else result.add(mutableListOf(m))
    }
    return result
}

internal class WatchTelegram private constructor(private val context: Context, val slot: Int) {
    companion object {
        private var instance: WatchTelegram? = null
        @Synchronized fun get(context: Context): WatchTelegram = instance ?: WatchTelegram(context.applicationContext,
            context.getSharedPreferences("watch", 0).getInt("account", 0)).also { instance = it }
    }

    val prefs = context.getSharedPreferences("watch", Context.MODE_PRIVATE)
    private val suffix = if (slot == 0) "" else "-$slot"
    val connectedKey = "connected$suffix"
    var me by mutableStateOf<T.User?>(null)
    var connection by mutableStateOf<T.ConnectionState?>(null)
    var activeChat = 0L
    private var switching = false
    private val notifications by lazy { WatchNotifications(context, this) }
    val available = BuildConfig.API_ID > 0 && BuildConfig.API_HASH.isNotBlank() &&
        runCatching { System.loadLibrary("tdjni") }.isSuccess
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var client: Client? = null
    var stage by mutableStateOf("demo")
        private set
    var qr by mutableStateOf("")
    var error by mutableStateOf("")
    var folders by mutableStateOf(listOf(allChats))
        private set
    val changes = MutableSharedFlow<Long>(extraBufferCapacity = 32)
    private var online = false

    private val cache = java.util.concurrent.ConcurrentHashMap<Long, Room>()
    val revisions = MutableStateFlow(0L)
    var archiveCount by mutableIntStateOf(-1)
    var archiveUnread by mutableIntStateOf(0)
    init { if (available && prefs.getBoolean(connectedKey, false)) start() }

    fun switchAccount(target: Int) {
        if (target == slot || switching || target !in 0..2) return
        switching = true
        foreground(false)
        notifications.clear()
        prefs.edit().putInt("account", target).apply()
        instance = null
        client?.send(T.Close(), null)
    }

    fun foreground(value: Boolean) {
        online = value
        if (stage == "ready") client?.send(T.SetOption("online", T.OptionValueBoolean(value)), null)
    }

    var cancelling by mutableStateOf(false)
        private set

    fun cancelLogin() {
        if (stage != "qr" && stage != "password") return
        cancelling = true
        qr = ""
        error = ""
        stage = "demo"
        // Close only this unauthenticated client. Do not log out an existing session.
        client?.send(T.Close(), null)
    }

    fun start() {
        if (cancelling) return
        error = ""
        stage = "loading"
        if (client != null) {
            client?.send(T.GetAuthorizationState(), ::update)
            return
        }
        Client.execute(T.SetLogVerbosityLevel(1))
        client = Client.create(::update, null, null)
        client!!.send(T.GetOption("version"), null)
    }

    private fun update(event: T.Object) {
        if (switching) return
        when (event) {
            is T.UpdateConnectionState -> scope.launch { connection = event.state }
            is T.UpdateNotificationGroup -> scope.launch { notifications.update(event) }
            is T.UpdateAuthorizationState -> update(event.authorizationState)
            is T.AuthorizationState -> scope.launch {
                if (cancelling && event !is T.AuthorizationStateClosed) return@launch
                try {
                    error = ""
                    when (event) {
                        is T.AuthorizationStateWaitTdlibParameters -> send(T.SetTdlibParameters().apply {
                            databaseDirectory = File(context.noBackupFilesDir, "td$suffix").absolutePath
                            filesDirectory = File(context.cacheDir, "media$suffix").absolutePath
                            databaseEncryptionKey = ByteArray(0)
                            useFileDatabase = true
                            useChatInfoDatabase = true
                            useMessageDatabase = true
                            apiId = BuildConfig.API_ID
                            apiHash = BuildConfig.API_HASH
                            systemLanguageCode = Locale.getDefault().language.ifBlank { "en" }
                            deviceModel = Build.MODEL
                            systemVersion = "Wear OS (Android ${Build.VERSION.RELEASE})"
                            applicationVersion = BuildConfig.VERSION_NAME
                        })
                        is T.AuthorizationStateWaitPhoneNumber -> send(T.RequestQrCodeAuthentication(longArrayOf()))
                        is T.AuthorizationStateWaitOtherDeviceConfirmation -> { qr = event.link; stage = "qr" }
                        is T.AuthorizationStateWaitPassword -> { qr = ""; stage = "password" }
                        is T.AuthorizationStateReady -> {
                            qr = ""
                            me = send(T.GetMe())
                            prefs.edit().putBoolean(connectedKey, true)
                                .putString("name$slot", me?.displayName()).apply()
                            stage = "ready"
                            foreground(online)
                        }
                        is T.AuthorizationStateLoggingOut, is T.AuthorizationStateClosing -> stage = "loading"
                        is T.AuthorizationStateClosed -> {
                            prefs.edit().remove(connectedKey).remove("name$slot").apply()
                            me = null
                            notifications.clear()
                            cache.clear()
                            folders = listOf(allChats)
                            cancelling = false
                            client = null
                            qr = ""
                            stage = "demo"
                        }
                        else -> error = "Finish signing in on your phone and retry"
                    }
                } catch (e: Exception) { error = e.message.orEmpty() }
            }
            is T.UpdateChatFolders -> scope.launch {
                folders = event.chatFolders.map { Folder(it.id, it.name.text.text) }.toMutableList().apply {
                    add(event.mainChatListPosition.coerceIn(0, size), allChats)
                }
            }
            is T.UpdateUnreadChatCount -> if (event.chatList is T.ChatListArchive) scope.launch {
                archiveCount = event.totalCount
                archiveUnread = event.unreadCount
            }
            is T.UpdateNewChat -> invalidate(event.chat.id)
            is T.UpdateChatPosition -> invalidate(event.chatId)
            is T.UpdateChatReadInbox -> invalidate(event.chatId)
            is T.UpdateChatTitle -> invalidate(event.chatId)
            is T.UpdateChatPhoto -> invalidate(event.chatId)
            is T.UpdateChatIsMarkedAsUnread -> invalidate(event.chatId)
            is T.UpdateChatNotificationSettings -> invalidate(event.chatId)
            is T.UpdateNewMessage -> changed(event.message.chatId)
            is T.UpdateChatLastMessage -> changed(event.chatId)
            is T.UpdateDeleteMessages -> changed(event.chatId)
            is T.UpdateMessageContent -> changed(event.chatId)
            is T.UpdateMessageSendSucceeded -> changed(event.message.chatId)
            is T.UpdateMessageSendFailed -> scope.launch { error = "Message failed to send" }
        }
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun <R : T.Object> send(request: T.Function<R>): R = suspendCancellableCoroutine { continuation ->
        val active = client ?: return@suspendCancellableCoroutine continuation.resumeWithException(IllegalStateException("Disconnected"))
        active.send(request) { result ->
            if (result is T.Error) continuation.resumeWithException(TdFailure(result.code, result.message))
            else continuation.resume(result as R)
        }
    }

    // Keep an inexpensive list index. Re-read only rows invalidated by TDLib.
    private fun invalidate(id: Long) {
        cache.remove(id)
        revisions.update { it + 1 }
    }
    private fun changed(id: Long) {
        invalidate(id)
        changes.tryEmit(id)
    }

    suspend fun room(id: Long): Room {
        cache[id]?.let { return it }
        val revision = revisions.value
        val chat = send(T.GetChat(id))
        val row = Room(id, chat.title, summary(chat.lastMessage?.content, context.watchRussian()), chat.photo?.small,
            voice = chat.permissions?.canSendVoiceNotes == true,
            writable = chat.permissions?.canSendBasicMessages == true && (chat.type as? T.ChatTypeSupergroup)?.isChannel != true,
            saved = id == me?.id, unread = chat.unreadCount, marked = chat.isMarkedAsUnread,
            muted = (chat.notificationSettings?.muteFor ?: 0) > 0,
            archived = chat.positions.any { it.order != 0L && it.list is T.ChatListArchive },
            pins = chat.positions.filter { it.order != 0L && it.isPinned }.map { it.list.folderId() }.toSet())
        if (revision == revisions.value) {
            if (cache.size >= 600) cache.clear()
            cache[id] = row
        }
        return row
    }

    fun languageChanged() { cache.clear(); revisions.update { it + 1 } }

    suspend fun chats(main: T.ChatList, limit: Int): List<Room> = withContext(Dispatchers.Default) {
        val ids = send(T.GetChats(main, limit)).chatIds
        ids.asList().chunked(8).flatMap { batch ->
            batch.map { id -> async { try { room(id) } catch (_: TdFailure) { null } } }.awaitAll().filterNotNull()
        }
    }

    suspend fun loadMore(list: T.ChatList): Boolean = try {
        send(T.LoadChats(list, 24))
        true
    } catch (e: TdFailure) {
        if (e.code == 404) false else throw e
    }

    suspend fun history(room: Room, from: Long = 0): List<T.Message> {
        val result = if (room.thread == 0L) send(T.GetChatHistory(room.id, from, 0, 30, false))
            else send(T.GetMessageThreadHistory(room.id, room.thread, from, 0, 30))
        return result.messages.filter { it.id != room.thread }
    }

    suspend fun path(file: T.File): String {
        if (file.local?.isDownloadingCompleted == true && File(file.local.path).exists()) return file.local.path
        val local = send(T.DownloadFile(file.id, 16, 0, 0, true)).local
        check(local.isDownloadingCompleted) { "Download failed" }
        return local.path
    }

    suspend fun post(room: Room, body: String, replyId: Long = 0) {
        send(T.SendMessage().apply {
            chatId = room.id
            if (room.thread != 0L) topicId = T.MessageTopicThread(room.thread)
            if (replyId != 0L) replyTo = T.InputMessageReplyToMessage().apply { messageId = replyId }
            inputMessageContent = T.InputMessageText(T.FormattedText(body, emptyArray()), null, true)
        })
    }
}

internal class TdFailure(val code: Int, message: String) : IllegalStateException(message)
internal fun T.User.displayName() = listOfNotNull(firstName, lastName).joinToString(" ").trim().ifBlank { id.toString() }

internal fun T.ChatList.folderId() = when (this) {
    is T.ChatListFolder -> chatFolderId
    is T.ChatListArchive -> -1
    else -> 0
}
