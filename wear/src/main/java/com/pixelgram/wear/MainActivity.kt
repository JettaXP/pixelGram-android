package com.pixelgram.wear

import android.app.RemoteInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
private fun ChatAvatar(chat: DemoChat) {
    val colors = MaterialTheme.colorScheme
    val background = when (chat.avatar) {
        R.drawable.ic_bookmark -> colors.secondaryContainer
        R.drawable.ic_pixelgram -> colors.primaryContainer
        else -> colors.tertiaryContainer
    }
    Box(Modifier.size(32.dp).background(background, CircleShape), contentAlignment = Alignment.Center) {
        if (chat.avatar == null) {
            Text(chat.title.take(1), color = colors.onTertiaryContainer)
        } else {
            Icon(
                painterResource(chat.avatar), null, Modifier.size(20.dp),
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
            OledTheme {
                val bot = telegram
                val scope = rememberCoroutineScope()
                val nav = rememberSwipeDismissableNavController()
                val chats = remember { listOf(DemoChat("Saved Messages", "A note for later", R.drawable.ic_bookmark), DemoChat("pixelGram", "Welcome to Wear", R.drawable.ic_pixelgram), DemoChat("Alex", "See you soon")) }
                var selected by rememberSaveable { mutableIntStateOf(0) }
                var room by remember { mutableStateOf<Room?>(null) }
                var thread by remember { mutableStateOf<Room?>(null) }
                val ready = bot.stage == "ready"
                fun compose() {
                    input.launch(RemoteInputIntentHelper.createActionRemoteInputIntent().also {
                        RemoteInputIntentHelper.putRemoteInputsExtra(it, listOf(RemoteInput.Builder("reply").setLabel("Message").setAllowFreeFormInput(true).build()))
                    })
                }
                LaunchedEffect(ready) {
                    if (ready || bot.stage == "demo") {
                        nav.popBackStack("chats", false)
                        reply = ""
                    }
                }
                AppScaffold {
                    SwipeDismissableNavHost(navController = nav, startDestination = "chats") {
                        composable("chats") {
                            if (ready) Rooms(bot, { nav.navigate("settings") }) {
                                room = it
                                reply = ""
                                nav.navigate("room")
                            } else if (bot.stage != "demo") Login(bot)
                            else Page(rememberScalingLazyListState(initialCenterItemIndex = 2)) {
                                item { Text("pixelGram") }
                                item { Text("Offline demo", style = MaterialTheme.typography.labelSmall) }
                                if (bot.available) item { Button(enabled = !bot.cancelling, onClick = bot::start, label = { Text("Sign in with QR") }) }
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
                                item { Action("Settings") { nav.navigate("settings") } }
                            }
                        }
                        composable("settings") {
                            var confirm by remember { mutableStateOf(false) }
                            Page {
                                item { Text("Settings") }
                                for ((key, title) in listOf("avatars" to "Chat photos", "previews" to "Message previews", "pictures" to "Load photos", "time" to "Time stamps")) {
                                    item {
                                        var value by remember { mutableStateOf(bot.prefs.getBoolean(key, true)) }
                                        Action(title + if (value) " · On" else " · Off") {
                                            value = !value
                                            bot.prefs.edit().putBoolean(key, value).apply()
                                        }
                                    }
                                }
                                if (ready) item {
                                    Action(if (confirm) "Confirm sign out" else "Sign out") {
                                        if (confirm) scope.launch { bot.attempt { bot.send(T.LogOut()) } }
                                        else confirm = true
                                    }
                                }
                                item { Text(BuildConfig.VERSION_NAME, style = MaterialTheme.typography.labelSmall) }
                            }
                        }
                        composable("chat") {
                            Page(rememberScalingLazyListState(initialCenterItemIndex = 2)) {
                                item { ChatAvatar(chats[selected]) }
                                item { Text(chats[selected].title) }
                                item { Text(chats[selected].preview) }
                                item { Text("Replies stay on this watch.", textAlign = TextAlign.Center) }
                                if (reply.isNotEmpty()) item { Text("Draft: $reply") }
                                item { Button(onClick = ::compose, label = { Text("Reply") }) }
                                item { Action("On my way") { reply = "On my way" } }
                                item { ChildButton(onClick = { reply = "" }, label = { Text("Clear draft") }) }
                            }
                        }
                        for (route in listOf("room", "comments")) {
                            composable(route) {
                                val current = if (route == "room") room else thread
                                if (current == null || !ready) {
                                    LaunchedEffect(Unit) { nav.popBackStack("chats", false) }
                                } else Conversation(bot, current, reply, ::compose, { reply = "" }) {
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
    }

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
                item { Text("Two-step password") }
                item {
                    BasicTextField(password, { password = it }, singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(.8f).background(Color.DarkGray, CircleShape).padding(14.dp))
                }
                item { Action("Sign in") { scope.launch { bot.attempt { bot.send(T.CheckAuthenticationPassword(password)) } } } }
                item { ChildButton(onClick = bot::cancelLogin, label = { Text(androidx.compose.ui.res.stringResource(android.R.string.cancel)) }) }
            } else if (bot.error.isBlank()) item { Text("Connecting…") }
            if (bot.error.isNotBlank()) {
                item { Text(bot.error) }
                item { Action("Retry", bot::start) }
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
                  reverse: Boolean = false, content: ScalingLazyListScope.() -> Unit) {
    ScreenScaffold(scrollState = state) {
        ScalingLazyColumn(state = state, reverseLayout = reverse, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 32.dp), content = content)
    }
}

internal suspend fun WatchTelegram.attempt(action: suspend () -> Unit) {
    try { error = ""; action() }
    catch (e: CancellationException) { throw e }
    catch (e: Exception) { error = e.message ?: "Please retry" }
}

@Composable
private fun Rooms(bot: WatchTelegram, settings: () -> Unit, open: (Room) -> Unit) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val folders = bot.folders
    val folder = if (selected == archive.id) archive else folders.find { it.id == selected } ?: allChats
    androidx.activity.compose.BackHandler(selected != 0) { selected = 0 }
    key(folder.id) {
        FolderPage(bot, folder, folders, { selected = it }, settings, open)
    }
}

@Composable
internal fun FolderPicker(folders: List<Folder>, folder: Folder, select: (Int) -> Unit, content: @Composable () -> Unit) {
    val index = folders.indexOf(folder)
    fun move(step: Int) {
        if (folder == archive) select(0)
        else folders.getOrNull(index + step)?.let { select(it.id) }
    }
    Box(Modifier.fillMaxSize().pointerInput(folders, index) {
        var dx = 0f
        detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = {
            if (kotlin.math.abs(dx) >= size.width * .18f) move(if (dx < 0) 1 else -1)
        }) { change, amount -> dx += amount; change.consume() }
    }) {
        content()
        Row(Modifier.align(Alignment.TopCenter).padding(top = 23.dp).fillMaxWidth(.68f)
            .background(MaterialTheme.colorScheme.surfaceContainer, CircleShape),
            verticalAlignment = Alignment.CenterVertically) {
            if (folder == archive || folders.size > 1) IconButton(onClick = { move(-1) },
                enabled = index != 0, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.ChevronLeft, "Previous folder", Modifier.size(16.dp))
            }
            Text(folder.title, Modifier.weight(1f).padding(vertical = 5.dp), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (folders.size > 1 && folder != archive) IconButton(onClick = { move(1) },
                enabled = index < folders.lastIndex, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.ChevronRight, "Next folder", Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun FolderPage(bot: WatchTelegram, folder: Folder, folders: List<Folder>, select: (Int) -> Unit,
                       settings: () -> Unit, open: (Room) -> Unit) {
    var rooms by remember { mutableStateOf(emptyList<Room>()) }
    var limit by remember { mutableIntStateOf(20) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(limit, retry) {
        val list = folder.list()
        bot.attempt {
            runCatching { bot.send(T.LoadChats(list, limit)) }
            rooms = bot.chats(list, limit)
        }
        bot.changes.conflate().collect {
            delay(700)
            bot.attempt { rooms = bot.chats(list, limit) }
        }
    }
    FolderPicker(folders, folder, select) {
      Page {
        item { Spacer(Modifier.height(40.dp)) }
        if (folder == allChats) item {
            FilledTonalButton(onClick = { select(archive.id) }, modifier = Modifier.fillMaxWidth(),
                icon = { Icon(Icons.Rounded.Archive, null) }, label = { Line(archive.title) })
        }
        if (bot.error.isNotBlank()) item { Action("Retry · " + bot.error) { retry++ } }
        if (rooms.isEmpty()) item { Action("Refresh chats") { retry++ } }
        items(rooms.size, key = { rooms[it].id }) { i ->
            val room = rooms[i]
            FilledTonalButton(
                onClick = { open(room) }, modifier = Modifier.fillMaxWidth(),
                icon = {
                    var path by remember(room.photo?.id) { mutableStateOf<String?>(null) }
                    if (bot.prefs.getBoolean("avatars", true)) LaunchedEffect(room.photo?.id) {
                        path = room.photo?.let { runCatching { bot.path(it) }.getOrNull() }
                    }
                    if (path == null) ChatAvatar(DemoChat(room.title, ""))
                    else AsyncImage(File(path!!), null, Modifier.size(32.dp).clip(CircleShape))
                },
                label = { Line(room.title) },
                secondaryLabel = { if (bot.prefs.getBoolean("previews", true)) Line(room.preview) }
            )
        }
        if (rooms.size >= limit) item { Action("More chats") { limit += 20 } }
        item { ChildButton(onClick = settings, label = { Text("Settings") }) }
      }
    }
}
