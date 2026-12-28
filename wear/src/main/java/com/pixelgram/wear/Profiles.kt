package com.pixelgram.wear

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.*
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi as T
import java.io.File

@Composable
internal fun ProfilePage(bot: WatchTelegram, id: Long, open: (Room) -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember(id) { mutableStateOf("") }
    var handle by remember(id) { mutableStateOf("") }
    var bio by remember(id) { mutableStateOf("") }
    var photo by remember(id) { mutableStateOf<String?>(null) }
    LaunchedEffect(id) {
        bot.attempt {
            val file = if (id > 0) {
                val user = bot.send(T.GetUser(id))
                name = user.displayName()
                handle = user.usernames?.activeUsernames?.firstOrNull().orEmpty()
                launch { bio = runCatching { bot.send(T.GetUserFullInfo(id)).bio?.text }.getOrNull().orEmpty() }
                user.profilePhoto?.small
            } else {
                val chat = bot.send(T.GetChat(id))
                name = chat.title
                val type = chat.type
                if (type is T.ChatTypeSupergroup) {
                    launch { bio = runCatching { bot.send(T.GetSupergroupFullInfo(type.supergroupId)).description }.getOrNull().orEmpty() }
                }
                chat.photo?.small
            }
            if (file != null) photo = runCatching { bot.path(file) }.getOrNull()
        }
    }
    Page {
        item { if (photo != null) AsyncImage(File(photo!!), null, Modifier.size(60.dp).clip(CircleShape))
            else Icon(Icons.Rounded.AccountCircle, null, Modifier.size(54.dp)) }
        item { Text(name.ifBlank { "…" }) }
        if (handle.isNotBlank()) item { Text("@$handle", color = MaterialTheme.colorScheme.primary) }
        if (bio.isNotBlank()) item { Text(bio, style = MaterialTheme.typography.bodySmall) }
        if (id > 0 && name.isNotEmpty()) item { Entry(Icons.Rounded.Chat, tr("Message", "Написать")) {
            scope.launch { bot.attempt { open(bot.room(bot.send(T.CreatePrivateChat(id, false)).id)) } }
        } }
        if (bot.error.isNotEmpty()) item { Text(bot.error) }
    }
}

internal fun T.Message.senderProfile(): Long? = when (val from = senderId) {
    is T.MessageSenderUser -> from.userId
    is T.MessageSenderChat -> from.chatId
    else -> null
}

@Composable
internal fun MessageActions(bot: WatchTelegram, room: Room, message: T.Message, close: () -> Unit,
                            reply: () -> Unit, profile: (Long) -> Unit, deleted: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val props by produceState<T.MessageProperties?>(null, message.id) {
        value = runCatching { bot.send(T.GetMessageProperties(room.id, message.id)) }.getOrNull()
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val text = (message.content as? T.MessageText)?.text?.text
    val sender = message.senderProfile()
    Page {
        item { Line(summary(message.content, tr("en","ru") == "ru")) }
        if (room.writable) item { Entry(Icons.Rounded.Reply, tr("Reply", "Ответить"), reply) }
        if (sender != null) item { Entry(Icons.Rounded.Person, tr("Profile", "Профиль")) { close(); profile(sender) } }
        if (text != null && props?.canBeSaved == true) item { Entry(Icons.Rounded.ContentCopy, tr("Copy", "Копировать")) {
            context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("pixelGram", text))
            close()
        } }
        if (props?.canBeDeletedOnlyForSelf == true) item {
            Entry(Icons.Rounded.Delete, if (confirm) tr("Confirm deletion", "Подтвердить") else tr("Delete for me", "Удалить у меня")) {
                if (!confirm) confirm = true else scope.launch {
                    bot.attempt { bot.send(T.DeleteMessages(room.id, longArrayOf(message.id), false)); deleted() }
                }
            }
        }
        item { ChildButton(onClick = close, label = { Text(tr("Cancel", "Отмена")) }) }
    }
}
