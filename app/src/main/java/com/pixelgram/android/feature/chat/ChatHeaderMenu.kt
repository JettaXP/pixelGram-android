package com.pixelgram.android.feature.chat

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.feature.chats.*
import com.pixelgram.android.nav.ChatKey
import com.pixelgram.android.nav.Navigator
import com.pixelgram.android.nav.PremiumKey
import com.pixelgram.android.td.ChatKind
import com.pixelgram.android.td.UserInfo
import com.pixelgram.android.td.contentPreviewLabel
import com.pixelgram.android.ui.components.ExpressiveMenu
import com.pixelgram.android.ui.components.MenuEntry
import com.pixelgram.android.ui.components.Notice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.io.File

internal suspend fun cacheAttachment(context: Context, uri: Uri): File = withContext(Dispatchers.IO) {
    val mime = context.contentResolver.getType(uri)
    val suffix = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "bin"
    val target = File.createTempFile("upload-", ".$suffix", context.cacheDir)
    requireNotNull(context.contentResolver.openInputStream(uri)).use { stream -> target.outputStream().use { stream.copyTo(it) } }
    target
}

internal fun telegramCall(context: Context, user: UserInfo, video: Boolean) {
    val uri = Uri.parse("tg://call").buildUpon().appendQueryParameter("format", if (video) "video" else "audio")
        .appendQueryParameter("name", listOf(user.firstName, user.lastName).joinToString(" ").trim())
    if (user.phone.isNotBlank()) uri.appendQueryParameter("phone", user.phone)
    for (app in listOf("org.telegram.messenger", "org.telegram.messenger.web", "org.telegram.messenger.beta")) {
        if (runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri.build()).setPackage(app)) }.isSuccess) return
    }
    Notice.show(context.getString(R.string.call_telegram_required))
}

@Composable
internal fun ChatHeaderMenu(graph: AppGraph, controller: ChatController, chat: TdApi.Chat, navigator: Navigator, saved: Boolean, jump: (Long) -> Unit, scheduled: Boolean, showScheduled: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val id = chat.id
    val snapshot by graph.store.snapshot.collectAsState()
    val type = chat.type
    val ui by controller.state.collectAsState()
    val channel = type is TdApi.ChatTypeSupergroup && type.isChannel
    val privateChat = type is TdApi.ChatTypePrivate || type is TdApi.ChatTypeSecret
    val user = snapshot.users[(type as? TdApi.ChatTypePrivate)?.userId]
    val error = stringResource(R.string.pg_error)
    var menu by remember(id) { mutableIntStateOf(0) }
    var dialog by remember(id) { mutableIntStateOf(0) }
    val clear by produceState(false, id, menu) {
        value = menu == 1 && runCatching { graph.mayClear(chat) }.getOrDefault(false)
    }
    val direct by produceState(0L, id, menu) {
        value = if (menu == 1 && type is TdApi.ChatTypeSupergroup && type.isChannel) runCatching {
            if (graph.td.send(TdApi.GetSupergroup(type.supergroupId)).hasDirectMessagesGroup)
                graph.td.send(TdApi.GetSupergroupFullInfo(type.supergroupId)).directMessagesChatId else 0L
        }.getOrDefault(0L) else 0L
    }
    fun perform(action: suspend () -> Unit) {
        scope.launch { runCatching { action() }.onFailure { if (it !is kotlinx.coroutines.CancellationException) Notice.show(error) } }
    }
    fun mute(seconds: Int) = perform {
        val settings = graph.td.send(TdApi.GetChat(id)).notificationSettings
        settings.useDefaultMuteFor = false
        settings.muteFor = seconds
        graph.td.send(TdApi.SetChatNotificationSettings(id, settings))
    }
    val wallpaper = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) perform {
            val file = cacheAttachment(context, uri)
            graph.td.send(TdApi.SetChatBackground(id, TdApi.InputBackgroundLocal(TdApi.InputFileLocal(file.path)), TdApi.BackgroundTypeWallpaper(false, false), 0, true))
        }
    }
    Box {
        IconButton(onClick = { menu = 1 }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.action_more)) }
        if (menu == 1) ExpressiveMenu(true, { menu = 0 }, listOf(buildList {
            if (!saved) add(MenuEntry(Icons.Rounded.Notifications, stringResource(R.string.pg_notifications)) { menu = 2 })
            if (scheduled) add(MenuEntry(Icons.Rounded.Schedule, stringResource(R.string.scheduled_title), onClick = showScheduled))
            if (!saved && user != null && !user.bot && !user.deleted) {
                add(MenuEntry(Icons.Rounded.Call, stringResource(R.string.profile_call)) { telegramCall(context, user, false) })
                add(MenuEntry(Icons.Rounded.Videocam, stringResource(R.string.profile_video)) { telegramCall(context, user, true) })
            }
            if (direct != 0L) add(MenuEntry(Icons.Rounded.Mail, stringResource(R.string.pg_direct)) { navigator.open(ChatKey(direct)) })
            add(MenuEntry(Icons.Rounded.Search, stringResource(R.string.pg_search)) { dialog = R.string.pg_search })
            if (channel) add(MenuEntry(Icons.Rounded.Bolt, stringResource(R.string.pg_boost)) { dialog = R.string.pg_boost })
            add(MenuEntry(Icons.Rounded.VerticalAlignTop, stringResource(R.string.pg_start)) { perform { jump(requireNotNull(controller.beginning())) } })
            if (privateChat && !saved) add(MenuEntry(Icons.Rounded.Wallpaper, stringResource(R.string.chat_wallpaper)) { wallpaper.launch("image/*") })
        }, buildList {
            if (ui.canLeaveChannel) add(MenuEntry(Icons.Rounded.ExitToApp, stringResource(R.string.leave_channel), true) { dialog = R.string.leave_channel })
            if (clear) add(MenuEntry(Icons.Rounded.DeleteSweep, stringResource(R.string.pg_clear), true) { dialog = R.string.pg_clear })
            if (privateChat && !saved) add(MenuEntry(Icons.Rounded.Delete, stringResource(R.string.action_delete), true) { dialog = R.string.action_delete })
        }))
        if (menu == 2) ExpressiveMenu(true, { menu = 0 },
            MenuEntry(Icons.Rounded.Notifications, stringResource(R.string.chat_unmute)) { mute(0) },
            MenuEntry(Icons.Rounded.Schedule, stringResource(R.string.pg_mute_hour)) { mute(3600) },
            MenuEntry(Icons.Rounded.Schedule, stringResource(R.string.pg_mute_day)) { mute(86400) },
            MenuEntry(Icons.Rounded.NotificationsOff, stringResource(R.string.chat_mute)) { mute(Int.MAX_VALUE) })
    }
    val close = { dialog = 0 }
    when (dialog) {
        R.string.pg_search -> ChatSearch(graph, controller, type is TdApi.ChatTypeSecret, close) { close(); jump(it) }
        R.string.leave_channel -> ConfirmChatAction(dialog, chat.title, close) {
            perform { graph.td.send(TdApi.LeaveChat(id)); navigator.back() }
        }
        R.string.pg_clear -> ConfirmChatAction(dialog, chat.title, close) { perform { graph.clearHistory(id) } }
        R.string.action_delete -> ChatRemovalDialog(listOf(if (type is TdApi.ChatTypeSecret) ChatKind.Secret else if (user?.bot == true) ChatKind.Bot else ChatKind.Private), chat.title, close) { revoke ->
            close()
            perform { graph.td.send(TdApi.DeleteChatHistory(id, true, revoke)); navigator.back() }
        }
        R.string.pg_boost -> ConfirmChatAction(dialog, chat.title, close) {
            perform {
                val slot = graph.td.send(TdApi.GetAvailableChatBoostSlots()).slots.firstOrNull { it.currentlyBoostedChatId == 0L }
                if (slot == null) navigator.open(PremiumKey) else graph.td.send(TdApi.BoostChat(id, intArrayOf(slot.slotId)))
            }
        }
    }
}

@Composable
private fun ChatSearch(graph: AppGraph, controller: ChatController, secret: Boolean, close: () -> Unit, pick: (Long) -> Unit) {
    var query by remember { mutableStateOf("") }
    var cursor by remember(query) { mutableStateOf("") }
    var next by remember(query) { mutableStateOf("") }
    var loading by remember(query) { mutableStateOf(false) }
    var failed by remember(query) { mutableStateOf(false) }
    var hits by remember(query) { mutableStateOf(emptyList<UiMessage>()) }
    LaunchedEffect(query, cursor) {
        if (query.isBlank()) return@LaunchedEffect
        loading = true
        if (cursor.isEmpty()) delay(250)
        try {
            val messages = if (secret) {
                val result = graph.td.send(TdApi.SearchSecretMessages(controller.chatId, query, cursor, 50, null))
                next = result.nextOffset.orEmpty()
                result.messages
            } else {
                val result = controller.search(query, cursor.toLongOrNull() ?: 0L)
                next = result.nextFromMessageId.takeIf { it != 0L }?.toString().orEmpty()
                result.messages
            }
            hits = (hits + messages.filterNotNull().map { it.toUi(0L) }).distinctBy { it.id }
        } catch (e: com.pixelgram.android.td.TdException) {
            failed = true
        } finally { loading = false }
    }
    com.pixelgram.android.feature.security.FullDialog(stringResource(R.string.pg_search), close) {
        Column(Modifier.padding(horizontal = 16.dp).imePadding()) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.action_search)) })
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if (failed || query.isNotBlank() && hits.isEmpty()) Text(stringResource(if (failed) R.string.pg_error else R.string.search_nothing), Modifier.padding(16.dp))
            LazyColumn {
                items(hits, key = { it.id }) { message ->
                    ListItem(headlineContent = { Text(message.text.ifBlank { contentPreviewLabel(message.content) }, maxLines = 3, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(message.date * 1000L))) },
                        modifier = Modifier.clickable { pick(message.id) })
                }
                if (!loading && next.isNotEmpty() && next != cursor) item { TextButton({ cursor = next }) { Text(stringResource(R.string.search_show_more)) } }
            }
        }
    }
}
