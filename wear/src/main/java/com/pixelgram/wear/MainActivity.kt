package com.pixelgram.wear

import android.app.RemoteInput
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.wear.input.RemoteInputIntentHelper
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.*
import androidx.wear.compose.navigation.*

import android.view.WindowManager
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import coil.compose.AsyncImage
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.drinkless.tdlib.TdApi as T
import java.io.File

private data class DemoChat(val title: String, val preview: String, val avatar: Int? = null)

@Composable
private fun ChatAvatar(chat: DemoChat, size: androidx.compose.ui.unit.Dp = 32.dp) {
    val colors = MaterialTheme.colorScheme
    val background = when (chat.avatar) {
        R.drawable.ic_bookmark -> colors.secondaryContainer
        R.drawable.ic_pixelgram -> colors.primaryContainer
        else -> when (Math.floorMod(chat.title.hashCode(), 5)) {
            0 -> Color(0xFFAD4D61)
            1 -> Color(0xFF227B70)
            2 -> Color(0xFF6556B3)
            3 -> Color(0xFFB05D2F)
            else -> Color(0xFF236DA5)
        }
    }
    Box(Modifier.size(size).background(background, CircleShape), contentAlignment = Alignment.Center) {
        if (chat.avatar == null) {
            Text(chat.title.take(1), color = Color.White, style = MaterialTheme.typography.labelSmall)
        } else {
            Icon(
                painterResource(chat.avatar), null, Modifier.size(size * .625f),
                tint = if (chat.avatar == R.drawable.ic_bookmark) colors.onSecondaryContainer else colors.onPrimaryContainer,
            )
        }
    }
}

class MainActivity : ComponentActivity() {
    private var reply by mutableStateOf("")
    private val input = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) reply = it.data?.let(RemoteInput::getResultsFromIntent)?.getCharSequence("reply")?.toString().orEmpty()
    }

    private val telegram by lazy { WatchTelegram.get(this) }
    override fun onStart() { super.onStart(); telegram.foreground(true) }
    override fun onStop() { telegram.foreground(false); super.onStop() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CompositionLocalProvider(androidx.activity.compose.LocalActivityResultRegistryOwner provides this@MainActivity) { WearLanguage { OledTheme {
                val bot = telegram
                val scope = rememberCoroutineScope()
                val nav = rememberSwipeDismissableNavController()
                val chats = listOf(DemoChat(tr("Saved Messages", "Избранное"), tr("A note for later", "Заметка на потом"), R.drawable.ic_bookmark), DemoChat("pixelGram", tr("Welcome to Wear", "Добро пожаловать на часы"), R.drawable.ic_pixelgram), DemoChat(tr("Alex", "Алекс"), tr("See you soon", "До скорого")))
                var selected by rememberSaveable { mutableIntStateOf(0) }
                var room by remember { mutableStateOf<Room?>(null) }
                var profileId by rememberSaveable { mutableLongStateOf(0L) }
                var thread by remember { mutableStateOf<Room?>(null) }
                var folderId by rememberSaveable { mutableIntStateOf(0) }
                val ready = bot.stage == "ready"
                val messageLabel = tr("Message", "Сообщение")
                LaunchedEffect(messageLabel) { bot.languageChanged() }
                fun openRoom(value: Room) {
                    room = value
                    reply = ""
                    nav.popBackStack("chats", false)
                    nav.navigate("room")
                }
                val notifications = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
                    bot.prefs.edit().putBoolean("messages", allowed).apply()
                }
                LaunchedEffect(ready) {
                    if (ready && android.os.Build.VERSION.SDK_INT >= 33 && !bot.prefs.contains("messages"))
                        notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
                fun compose() {
                    input.launch(RemoteInputIntentHelper.createActionRemoteInputIntent().also {
                        RemoteInputIntentHelper.putRemoteInputsExtra(it, listOf(RemoteInput.Builder("reply").setLabel(messageLabel).setAllowFreeFormInput(true).build()))
                    })
                }
                LaunchedEffect(bot.stage) {
                    if (ready || bot.stage == "demo") {
                        nav.popBackStack("chats", false)
                        reply = ""
                        val requested = intent.getLongExtra("openChat", 0)
                        if (ready && requested != 0L && intent.getLongExtra("owner", 0) == bot.me?.id) {
                            intent.removeExtra("openChat")
                            bot.attempt { openRoom(bot.room(requested)) }
                        }
                    }
                }
                AppScaffold {
                    SwipeDismissableNavHost(navController = nav, startDestination = "chats") {
                        composable("chats") {
                            if (ready) Rooms(bot, folderId, { folderId = it }, { nav.navigate("menu") }, ::openRoom)
                            else if (bot.stage != "demo") Login(bot)
                            else Box(Modifier.fillMaxSize().swipeLeft { nav.navigate("menu") }) { Page(rememberScalingLazyListState(initialCenterItemIndex = 2), wide = true) {
                                item { Text("pixelGram") }
                                item { Text(tr("Offline demo", "Демо без сети"), style = MaterialTheme.typography.labelSmall) }
                                if (bot.available) item { Button(enabled = !bot.cancelling, onClick = bot::start, label = { Text(tr("Sign in with QR", "Войти по QR-коду")) }) }
                                items(chats.size) { index ->
                                    val chat = chats[index]
                                    FilledTonalButton(
                                        onClick = { selected = index; reply = ""; nav.navigate("chat") },
                                        modifier = Modifier.fillMaxWidth(),
                                        icon = { ChatAvatar(chat) },
                                        label = { Line(chat.title) },
                                        secondaryLabel = { Line(chat.preview) },
                                    )
                                }
                                item { Entry(Icons.Rounded.Menu, tr("Menu", "Меню")) { nav.navigate("menu") } }
                            } }
                        }
                        composable("language") { LanguagePage() }
                        composable("updates") { UpdatePage() }
                        for (route in listOf("menu", "accounts", "folders", "settings", "chatSettings", "preferences")) {
                            composable(route) {
                                Options(bot, route, { dest ->
                                    when {
                                        dest.startsWith("folder/") -> {
                                            folderId = dest.substringAfter('/').toInt()
                                            nav.popBackStack("chats", false)
                                        }
                                        dest == "saved" -> scope.launch { bot.attempt {
                                            val me = bot.send(T.GetMe())
                                            openRoom(bot.room(bot.send(T.CreatePrivateChat(me.id, false)).id))
                                        } }
                                        else -> nav.navigate(dest)
                                    }
                                }, { id ->
                                    nav.popBackStack("chats", false)
                                    folderId = 0
                                    bot.switchAccount(id)
                                    val next = WatchTelegram.get(this@MainActivity)
                                    if (next.stage == "demo") next.start()
                                    recreate()
                                })
                            }
                        }
                        composable("profile") {
                            if (ready) ProfilePage(bot, profileId, ::openRoom)
                            else Page {
                                item { ChatAvatar(chats[selected]) }
                                item { Text(chats[selected].title) }
                            }
                        }
                        composable("chat") {
                            Box(Modifier.fillMaxSize().swipeLeft { nav.navigate("profile") }) {
                                val state = rememberScalingLazyListState(initialCenterItemIndex = 0)
                                Page(state) {
                                    item { Text(chats[selected].preview) }
                                    if (reply.isNotEmpty()) item { Text(tr("Draft: $reply", "Черновик: $reply")) }
                                    item { Spacer(Modifier.height(52.dp)) }
                                }
                                ChatPill(state, false, chats[selected].title, { nav.navigate("profile") }) {
                                    ChatAvatar(chats[selected], 20.dp)
                                }
                                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp)) { ReplyControls(::compose) }
                            }
                        }
                        for (route in listOf("room", "comments")) {
                            composable(route) {
                                val current = if (route == "room") room else thread
                                if (current == null || !ready) {
                                    LaunchedEffect(Unit) { nav.popBackStack("chats", false) }
                                } else Conversation(bot, current, reply, ::compose, { reply = "" }, { profileId = it; nav.navigate("profile") }) {
                                    thread = it
                                    reply = ""
                                    nav.navigate("comments")
                                }
                            }
                        }
                    }
                }
            }
        }
    } } }

    @Composable
    private fun Login(bot: WatchTelegram) {
        DisposableEffect(Unit) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
        }
        var password by remember { mutableStateOf("") }
        val scope = rememberCoroutineScope()
        androidx.activity.compose.BackHandler(bot.stage == "qr" || bot.stage == "password", bot::cancelLogin)
        if (bot.stage == "qr") {
            LoginCode(bot.qr, bot::cancelLogin)
        } else Page {
            item { Text("pixelGram") }
            if (bot.stage == "password") {
                item { Text(tr("Two-step password", "Пароль двухэтапной проверки")) }
                item {
                    BasicTextField(password, { password = it }, singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(.8f).background(Color.DarkGray, CircleShape).padding(14.dp))
                }
                item { Action(tr("Sign in", "Войти")) { scope.launch { bot.attempt { bot.send(T.CheckAuthenticationPassword(password)) } } } }
                item { ChildButton(onClick = bot::cancelLogin, label = { Text(androidx.compose.ui.res.stringResource(android.R.string.cancel)) }) }
            } else if (bot.error.isBlank()) item { Text(tr("Connecting…", "Подключение…")) }
            if (bot.error.isNotBlank()) {
                item { Text(bot.error) }
                item { Action(tr("Retry", "Повторить"), bot::start) }
            }
        }
    }
}

@Composable
internal fun LoginCode(link: String, onCancel: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        androidx.compose.material3.MaterialTheme(colorScheme = androidx.compose.material3.lightColorScheme(secondaryContainer = Color.White, primary = Color.Black, onSurfaceVariant = Color.Black, tertiary = Color.DarkGray)) {
            com.pixelgram.android.ui.components.ExpressiveQrCode(link, Modifier.align(Alignment.TopCenter).fillMaxSize(.79f))
        }
        ChildButton(
            onClick = onCancel,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).height(48.dp),
            label = { Text(androidx.compose.ui.res.stringResource(android.R.string.cancel)) },
        )
    }
}

@Composable
internal fun Line(text: String) = Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
internal fun Action(label: String, click: () -> Unit) {
    FilledTonalButton(onClick = click, modifier = Modifier.fillMaxWidth(), label = { Text(label) })
}

@Composable
internal fun Page(state: ScalingLazyListState = rememberScalingLazyListState(initialCenterItemIndex = 1),
                  reverse: Boolean = false, wide: Boolean = false, content: ScalingLazyListScope.() -> Unit) {
    ScreenScaffold(scrollState = state) {
        ScalingLazyColumn(state = state, reverseLayout = reverse, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = if (wide) 7.dp else 14.dp, vertical = 32.dp), content = content)
    }
}

internal suspend fun WatchTelegram.attempt(action: suspend () -> Unit) {
    try { error = ""; action() }
    catch (e: CancellationException) { throw e }
    catch (e: Exception) { error = e.message ?: "Please retry" }
}

@Composable
private fun Rooms(bot: WatchTelegram, selected: Int, select: (Int) -> Unit, menu: () -> Unit, open: (Room) -> Unit) {
    val folders = bot.folders
    val folder = if (selected == archive.id) archive else folders.find { it.id == selected } ?: allChats
    androidx.activity.compose.BackHandler(selected != 0) { select(0) }
    key(folder.id) {
        FolderPage(bot, folder, folders, select, menu, open)
    }
}

@Composable
internal fun FolderPicker(folders: List<Folder>, folder: Folder, select: (Int) -> Unit, menu: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val index = folders.indexOf(folder)
    fun move(step: Int) {
        if (folder == archive) select(0)
        else folders.getOrNull(index + step)?.let { select(it.id) }
    }
    Box(Modifier.fillMaxSize().swipeLeft { if (menu != null) menu() else move(1) }) {
        content()
        Row(Modifier.align(Alignment.TopCenter).padding(top = 23.dp).fillMaxWidth(.68f)
            .background(MaterialTheme.colorScheme.surfaceContainer, CircleShape),
            verticalAlignment = Alignment.CenterVertically) {
            if (folder == archive || folders.size > 1) IconButton(onClick = { move(-1) },
                enabled = index != 0, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.ChevronLeft, tr("Previous folder", "Предыдущая папка"), Modifier.size(16.dp))
            }
            Text(folder.label(), Modifier.weight(1f).then(if (menu != null) Modifier.clickable(onClick = menu) else Modifier).padding(vertical = 5.dp), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (folders.size > 1 && folder != archive) IconButton(onClick = { move(1) },
                enabled = index < folders.lastIndex, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.ChevronRight, tr("Next folder", "Следующая папка"), Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun FolderPage(bot: WatchTelegram, folder: Folder, folders: List<Folder>, select: (Int) -> Unit,
                       menu: () -> Unit, open: (Room) -> Unit) {
    var rooms by remember { mutableStateOf(emptyList<Room>()) }
    var limit by rememberSaveable { mutableIntStateOf(24) }
    var more by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var actions by remember { mutableStateOf<Room?>(null) }
    val list = remember(folder.id) { folder.list() }
    val state = rememberScalingLazyListState(initialCenterItemIndex = 1)
    LaunchedEffect(folder.id, retry) {
        if (folder == allChats) launch { runCatching { bot.send(T.LoadChats(archive.list(), 3)) } }
        bot.attempt {
            rooms = bot.chats(list, limit)
            if (rooms.size < limit) {
                loading = true
                try { more = bot.loadMore(list) } finally { loading = false }
            }
        }
        combine(bot.revisions, snapshotFlow { limit }) { _, count -> count }.conflate().collect { count ->
            if (rooms.isNotEmpty()) delay(300)
            try { rooms = bot.chats(list, count) } catch (e: TdFailure) { bot.error = e.message.orEmpty() }
        }
    }
    val selected = actions
    if (selected != null) {
        androidx.activity.compose.BackHandler { actions = null }
        ChatActions(bot, selected, folder) { actions = null }
        return
    }
    FolderPicker(folders, folder, select, menu) {
        Page(state, wide = true) {
            item { Spacer(Modifier.height(40.dp)) }
            if (folder == allChats && bot.archiveCount != 0) item {
                Entry(Icons.Rounded.Archive, archive.label() + if (bot.archiveUnread > 0) " · ${bot.archiveUnread}" else "") { select(-1) }
            }
            if (bot.error.isNotBlank()) item { Action(tr("Retry", "Повторить") + " · " + bot.error) { retry++ } }
            items(rooms.size, key = { rooms[it].id }) { i ->
                val room = rooms[i]
                RoomRow(bot, room, folder, { open(room) }, { actions = room })
            }
            if (rooms.isNotEmpty() && more && bot.error.isEmpty()) item {
                LaunchedEffect(rooms.size, retry) {
                    if (loading) return@LaunchedEffect
                    loading = true
                    try {
                        bot.attempt {
                            val before = rooms.size
                            if (limit <= before) limit += 24
                            if (bot.send(T.GetChats(list, limit)).chatIds.size <= before) {
                                more = bot.loadMore(list)
                                bot.revisions.update { it + 1 }
                            }
                        }
                    } finally { loading = false }
                }
                if (loading) Text(tr("Loading…", "Загрузка…"))
            }
            if (rooms.isEmpty() && !more) item { Text(tr("No chats", "Нет чатов")) }
        }
        val status = when (bot.connection) {
            is T.ConnectionStateWaitingForNetwork -> tr("Offline", "Нет сети")
            is T.ConnectionStateUpdating -> tr("Updating…", "Обновление…")
            is T.ConnectionStateReady -> if (loading) tr("Loading…", "Загрузка…") else ""
            else -> tr("Connecting…", "Подключение…")
        }
        if (status.isNotEmpty()) TimeText { timeTextCurvedText(status) }
    }
}

@Composable
internal fun RoomRow(bot: WatchTelegram, room: Room, folder: Folder, open: () -> Unit, actions: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(CircleShape).background(colors.surfaceContainer)
        .combinedClickable(onClick = open, onLongClick = actions)
        .heightIn(min = 45.dp).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        RoomAvatar(bot, room, 32.dp)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(room.label(), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (room.muted) Icon(Icons.Rounded.NotificationsOff, tr("Muted", "Без звука"), Modifier.size(12.dp))
                if (folder.id in room.pins) Icon(Icons.Rounded.PushPin, tr("Pinned", "Закреплено"), Modifier.size(12.dp))
            }
            if (bot.prefs.getBoolean("previews", true) && room.preview.isNotBlank())
                Text(room.preview, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (room.unread > 0 || room.marked) {
            val bg = if (room.muted) colors.surfaceContainerHigh else colors.primary
            Box(Modifier.background(bg, CircleShape).defaultMinSize(18.dp, 18.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                Text(if (room.unread == 0) "•" else if (room.unread > 99) "99+" else room.unread.toString(),
                    color = if (room.muted) colors.onSurface else colors.onPrimary, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
internal fun RoomAvatar(bot: WatchTelegram, room: Room, size: androidx.compose.ui.unit.Dp) {
    var path by remember(bot, room.photo?.id) { mutableStateOf<String?>(null) }
    if (!room.saved && bot.prefs.getBoolean("avatars", true)) LaunchedEffect(room.photo?.id) {
        path = room.photo?.let { runCatching { bot.path(it) }.getOrNull() }
    }
    if (path == null) ChatAvatar(DemoChat(room.title, "", if (room.saved) R.drawable.ic_bookmark else null), size)
    else AsyncImage(File(path!!), null, Modifier.size(size).clip(CircleShape))
}
