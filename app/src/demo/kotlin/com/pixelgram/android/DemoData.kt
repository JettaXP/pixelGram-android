package com.pixelgram.android

import org.drinkless.tdlib.TdApi

class DemoApp : PixelApp() {
    override fun createGraph(): AppGraph = AppGraph(this, offline = true).also {
        DemoData.fill(it)
        it.td.emit(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateReady()))
    }
}

object DemoData {
    fun fill(graph: AppGraph) {
        val td = graph.td
        td.emit(TdApi.UpdateOption("my_id", TdApi.OptionValueInteger(1)))
        val names = listOf("Jetta", "Alice", "Bob", "Material Design", "Family", "Kotlin", "News", "Compose", "Weekend", "Music")
        names.forEachIndexed { i, name ->
            val id = (i + 1).toLong()
            td.emit(TdApi.UpdateUser(user(id, name)))
        }
        val now = (System.currentTimeMillis() / 1000).toInt()
        val texts = listOf("Saved", "See you tomorrow 😀", "Rocket launch at 9 🚀", "Expressive shapes 💜", "Dinner at 7? 🍕", "Coroutines are neat", "Breaking news", "Recomposition 🤔", "Party time 🥳", "New track")
        names.forEachIndexed { i, name ->
            val id = (i + 1).toLong()
            val chat = TdApi.Chat().apply {
                this.id = id
                title = name
                type = TdApi.ChatTypePrivate(id)
                notificationSettings = TdApi.ChatNotificationSettings().apply { muteFor = if (i == 6) Int.MAX_VALUE else 0 }
                positions = emptyArray()
                unreadCount = listOf(0, 0, 2, 4, 0, 0, 7, 0, 1, 0)[i]
            }
            td.emit(TdApi.UpdateNewChat(chat))
            val message = TdApi.Message().apply {
                this.id = 100L
                chatId = id
                senderId = TdApi.MessageSenderUser(if (i % 3 == 0) 1 else id)
                isOutgoing = i % 3 == 0
                date = now - i * 3600
                content = TdApi.MessageText(TdApi.FormattedText(texts[i], emptyArray()), null, null)
                if (i == 1) {
                    content = TdApi.MessageDocument(TdApi.Document("TikTok You 5.2-userbeta (47.9.3).apk", "application/vnd.android.package-archive", null, null, TdApi.File().apply { this.id = 9001; remote = TdApi.RemoteFile() ; local = TdApi.LocalFile() }), TdApi.FormattedText("", emptyArray()))
                    forwardInfo = TdApi.MessageForwardInfo(TdApi.MessageOriginUser(2), now, null, "")
                }
            }
            td.emit(TdApi.UpdateChatLastMessage(id, message, arrayOf(TdApi.ChatPosition(TdApi.ChatListMain(), 1000L - i, i == 0, null))))
        }
        td.emit(TdApi.UpdateChatFolders(arrayOf(
            TdApi.ChatFolderInfo(1, TdApi.ChatFolderName(TdApi.FormattedText("Personal", emptyArray()), false), TdApi.ChatFolderIcon("Private"), 0, false, false),
            TdApi.ChatFolderInfo(2, TdApi.ChatFolderName(TdApi.FormattedText("Work", emptyArray()), false), TdApi.ChatFolderIcon("Work"), 0, false, false),
        ), 0, false))
        listOf(1L, 2L, 3L, 6L).forEachIndexed { i, id ->
            td.emit(TdApi.UpdateChatActiveStories(TdApi.ChatActiveStories(id, TdApi.StoryListMain(), 100L - i, true, if (i == 3) 2 else 0, arrayOf(TdApi.StoryInfo(1, now, false, false), TdApi.StoryInfo(2, now, false, false)))))
        }
        td.emit(TdApi.UpdateUnreadChatCount(TdApi.ChatListMain(), 10, 5, 3, 2, 1))
    }

    private fun user(id: Long, name: String) = TdApi.User().apply {
        this.id = id
        firstName = name
        lastName = ""
        phoneNumber = "7999000000$id"
        status = if (id == 2L) TdApi.UserStatusOnline(0) else TdApi.UserStatusOffline(0)
        if (id == 1L) usernames = TdApi.Usernames().apply { activeUsernames = arrayOf("pixelgramclient"); disabledUsernames = emptyArray(); editableUsername = "pixelgramclient" }
        if (id == 2L) usernames = TdApi.Usernames().apply { activeUsernames = arrayOf("alice", "alice_md"); disabledUsernames = arrayOf(); editableUsername = "alice" }
        type = TdApi.UserTypeRegular()
    }
}
