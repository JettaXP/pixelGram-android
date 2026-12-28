package com.pixelgram.wear

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.*
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi as T

@Composable
internal fun Entry(icon: ImageVector, label: String, click: () -> Unit) {
    FilledTonalButton(onClick = click, modifier = Modifier.fillMaxWidth(),
        icon = { Icon(icon, null, Modifier.size(22.dp)) }, label = { Text(label, maxLines = 2) })
}

@Composable
internal fun Options(bot: WatchTelegram, route: String, go: (String) -> Unit, switch: (Int) -> Unit) {
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    val ready = bot.stage == "ready"
    Page {
        item { Text(when (route) {
            "settings" -> tr("Settings", "Настройки")
            "accounts" -> tr("Accounts", "Аккаунты")
            "preferences" -> "pixelGram"
            "chatSettings" -> tr("Chat settings", "Настройки чатов")
            "folders" -> tr("Folders", "Папки")
            else -> "pixelGram"
        }) }
        when (route) {
            "menu" -> {
                item { Entry(Icons.Rounded.AccountCircle, bot.me?.displayName() ?: tr("Accounts", "Аккаунты")) { go("accounts") } }
                if (ready) {
                    item { Entry(Icons.Rounded.Bookmark, tr("Saved Messages", "Избранное")) { go("saved") } }
                    item { Entry(Icons.Rounded.Archive, tr("Archived chats", "Архив")) { go("folder/-1") } }
                    if (bot.folders.size > 1) item { Entry(Icons.Rounded.Folder, tr("Folders", "Папки")) { go("folders") } }
                }
                item { Entry(Icons.Rounded.Settings, tr("Settings", "Настройки")) { go("settings") } }
            }
            "folders" -> for (folder in bot.folders) item {
                Entry(Icons.Rounded.Folder, folder.label()) { go("folder/${folder.id}") }
            }
            "accounts" -> {
                for (id in 0..2) {
                    val name = bot.prefs.getString("name$id", null)
                    if (name != null) item { Entry(if (id == bot.slot) Icons.Rounded.Check else Icons.Rounded.Person, name) {
                        if (id != bot.slot) switch(id)
                    } }
                }
                val next = (0..2).firstOrNull { !bot.prefs.contains("name$it") }
                if (ready && next != null) item { Entry(Icons.Rounded.PersonAdd, tr("Add account", "Добавить аккаунт")) { switch(next) } }
                if (ready) item { Entry(Icons.Rounded.Logout, if (confirm) tr("Confirm sign out", "Подтвердить выход") else tr("Sign out", "Выйти")) {
                    if (confirm) scope.launch { bot.attempt { bot.send(T.LogOut()) } } else confirm = true
                } }
            }
            "settings" -> {
                item { Entry(Icons.Rounded.Chat, tr("Chat settings", "Настройки чатов")) { go("chatSettings") } }
                item { NotificationSwitch(bot) }
                item { Entry(Icons.Rounded.Tune, tr("Preferences", "Настройки pixelGram")) { go("preferences") } }
                item { Entry(Icons.Rounded.Language, tr("Language", "Язык")) { go("language") } }
                item { Entry(Icons.Rounded.SystemUpdate, tr("Updates", "Обновления")) { go("updates") } }
                item { Text("pixelGram ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelSmall) }
            }
            "chatSettings" -> {
                item { Toggle(bot, "previews", Icons.Rounded.ShortText, tr("Previews", "Текст сообщений")) }
                item { Toggle(bot, "pictures", Icons.Rounded.Photo, tr("Load photos", "Загружать фото")) }
                item { Toggle(bot, "time", Icons.Rounded.Schedule, tr("Time stamps", "Время сообщений")) }
            }
            "preferences" -> {
                item { Toggle(bot, "avatars", Icons.Rounded.AccountCircle, tr("Chat photos", "Аватарки")) }
                item { Toggle(bot, "dynamic", Icons.Rounded.Palette, tr("System colors", "Цвета системы")) }
            }
        }
        if (bot.error.isNotEmpty()) item { Text(bot.error) }
    }
}

@Composable
private fun Toggle(bot: WatchTelegram, key: String, icon: ImageVector, label: String) {
    var checked by remember(key) { mutableStateOf(bot.prefs.getBoolean(key, true)) }
    SwitchButton(checked, {
        checked = it
        bot.prefs.edit().putBoolean(key, it).apply()
    }, Modifier.fillMaxWidth(), icon = { Icon(icon, null) }, label = { Text(label) })
}

@Composable
internal fun Folder.label() = when (id) {
    0 -> tr("All Chats", "Все чаты")
    -1 -> tr("Archived Chats", "Архив")
    else -> title
}

@Composable
internal fun Room.label() = if (saved) tr("Saved Messages", "Избранное") else title

@Composable
internal fun ChatActions(bot: WatchTelegram, room: Room, folder: Folder, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    fun run(action: suspend (T.Chat) -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            bot.attempt { action(bot.send(T.GetChat(room.id))) }
            busy = false
            close()
        }
    }
    val read = room.unread > 0 || room.marked
    val pinned = folder.id in room.pins
    Page {
        item { Line(room.label()) }
        item { Entry(Icons.Rounded.DoneAll, if (read) tr("Mark as read", "Прочитано") else tr("Mark unread", "Не прочитано")) {
            run { chat ->
                if (read) chat.lastMessage?.let { bot.send(T.ViewMessages(room.id, longArrayOf(it.id), null, true)) }
                bot.send(T.ToggleChatIsMarkedAsUnread(room.id, !read))
            }
        } }
        item { Entry(Icons.Rounded.PushPin, if (pinned) tr("Unpin", "Открепить") else tr("Pin", "Закрепить")) {
            run { bot.send(T.ToggleChatIsPinned(folder.list(), room.id, !pinned)) }
        } }
        if (!room.saved) item { Entry(Icons.Rounded.Notifications, if (room.muted) tr("Unmute", "Включить звук") else tr("Mute", "Без звука")) {
            run { chat -> bot.send(T.SetChatNotificationSettings(room.id, chat.notificationSettings.apply {
                useDefaultMuteFor = false
                muteFor = if (room.muted) 0 else Int.MAX_VALUE
            })) }
        } }
        item { Entry(Icons.Rounded.Archive, if (room.archived) tr("Unarchive", "Из архива") else tr("Archive", "В архив")) {
            run { bot.send(T.AddChatToList(room.id, if (room.archived) allChats.list() else archive.list())) }
        } }
    }
}
