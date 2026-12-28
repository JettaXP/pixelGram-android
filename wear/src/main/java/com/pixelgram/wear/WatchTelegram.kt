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
                         val thread: Long = 0, val writable: Boolean = true, val voice: Boolean = true)

internal fun summary(content: T.MessageContent?): String = when (content) {
    is T.MessageText -> content.text.text
    is T.MessagePhoto -> content.caption?.text.orEmpty().ifBlank { "Photo" }
    is T.MessageVideo -> content.caption?.text.orEmpty().ifBlank { "Video" }
    is T.MessageVoiceNote -> "Voice · ${content.voiceNote.duration}s"
    is T.MessagePoll -> content.poll.question.text
    is T.MessagePinMessage -> "Message pinned"
    is T.MessageChatAddMembers -> "Members joined"
    is T.MessageChatDeleteMember -> "Member left or was removed"
    is T.MessageChatJoinByLink, is T.MessageChatJoinByRequest -> "New member joined"
    is T.MessageChatChangeTitle -> "Chat renamed to ${content.title}"
    is T.MessageChatChangePhoto -> "Chat photo changed"
    is T.MessageChatDeletePhoto -> "Chat photo removed"
    is T.MessageBasicGroupChatCreate -> "Group created"
    is T.MessageSupergroupChatCreate -> "Chat created"
    is T.MessageContactRegistered -> "Joined Telegram"
    is T.MessageCall -> "Call"
    is T.MessageScreenshotTaken -> "Screenshot taken"
    is T.MessageChatSetBackground -> "Background changed"
    is T.MessageChatSetTheme -> "Theme changed"
    is T.MessageChatSetMessageAutoDeleteTime -> "Auto-delete settings changed"
    is T.MessageChatUpgradeTo, is T.MessageChatUpgradeFrom -> "Group upgraded"
    is T.MessageVideoChatStarted -> "Video chat started"
    is T.MessageVideoChatEnded -> "Video chat ended"
    is T.MessageSticker -> "Sticker ${content.sticker.emoji}"
    is T.MessageDocument -> content.document.fileName
    is T.MessageAudio -> content.audio.title
    is T.MessageAnimation -> "GIF"
    is T.MessageVideoNote -> "Video message"
    null -> ""
    else -> "Open on phone"
}

internal fun albums(messages: List<T.Message>): List<List<T.Message>> {
    val result = mutableListOf<MutableList<T.Message>>()
    for (m in messages) {
        if (m.mediaAlbumId != 0L && result.lastOrNull()?.first()?.mediaAlbumId == m.mediaAlbumId)
            result.last().add(m)
        else result.add(mutableListOf(m))
    }
    return result
}

internal class WatchTelegram private constructor(private val context: Context) {
    companion object {
        private var instance: WatchTelegram? = null
        fun get(context: Context) = instance ?: WatchTelegram(context.applicationContext).also { instance = it }
    }

    val prefs = context.getSharedPreferences("watch", Context.MODE_PRIVATE)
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

    init { if (available && prefs.getBoolean("connected", false)) start() }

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
        when (event) {
            is T.UpdateAuthorizationState -> update(event.authorizationState)
            is T.AuthorizationState -> scope.launch {
                if (cancelling && event !is T.AuthorizationStateClosed) return@launch
                try {
                    error = ""
                    when (event) {
                        is T.AuthorizationStateWaitTdlibParameters -> send(T.SetTdlibParameters().apply {
                            databaseDirectory = File(context.noBackupFilesDir, "td").absolutePath
                            filesDirectory = File(context.cacheDir, "media").absolutePath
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
                            prefs.edit().putBoolean("connected", true).apply()
                            stage = "ready"
                            foreground(online)
                        }
                        is T.AuthorizationStateLoggingOut, is T.AuthorizationStateClosing -> stage = "loading"
                        is T.AuthorizationStateClosed -> {
                            prefs.edit().remove("connected").apply()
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
            is T.UpdateNewMessage -> changes.tryEmit(event.message.chatId)
            is T.UpdateChatLastMessage -> changes.tryEmit(event.chatId)
            is T.UpdateDeleteMessages -> changes.tryEmit(event.chatId)
            is T.UpdateMessageContent -> changes.tryEmit(event.chatId)
            is T.UpdateMessageSendSucceeded -> changes.tryEmit(event.message.chatId)
            is T.UpdateMessageSendFailed -> scope.launch { error = "Message failed to send" }
        }
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun <R : T.Object> send(request: T.Function<R>): R = suspendCancellableCoroutine { continuation ->
        val active = client ?: return@suspendCancellableCoroutine continuation.resumeWithException(IllegalStateException("Disconnected"))
        active.send(request) { result ->
            if (result is T.Error) continuation.resumeWithException(IllegalStateException(result.message))
            else continuation.resume(result as R)
        }
    }

    suspend fun chats(main: T.ChatList, limit: Int): List<Room> = coroutineScope {
        val ids = send(T.GetChats(main, limit)).chatIds
        ids.map { id -> async {
            val chat = send(T.GetChat(id))
            Room(id, chat.title, summary(chat.lastMessage?.content), chat.photo?.small,
                voice = chat.permissions?.canSendVoiceNotes == true,
                writable = chat.permissions?.canSendBasicMessages == true && (chat.type as? T.ChatTypeSupergroup)?.isChannel != true)
        } }.awaitAll()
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

    suspend fun post(room: Room, body: String) {
        send(T.SendMessage().apply {
            chatId = room.id
            if (room.thread != 0L) topicId = T.MessageTopicThread(room.thread)
            inputMessageContent = T.InputMessageText(T.FormattedText(body, emptyArray()), null, true)
        })
    }
}
