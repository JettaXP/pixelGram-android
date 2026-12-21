package com.pixelgram.android.feature.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.account.Accounts
import com.pixelgram.android.feature.security.PasscodeLock
import com.pixelgram.android.ui.components.Avatar
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi

private data class SenderRow(
    val id: Long,
    val title: String,
    val photo: String?,
    val sender: TdApi.MessageSender? = null,
    val locked: Boolean = false,
    val owner: Long? = id.takeIf { it > 0 },
)

@Composable
internal fun SenderButton(graph: AppGraph, controller: ChatController, enabled: Boolean) {
    val context = LocalContext.current
    val chatId = controller.chatId
    val chat = graph.store.chat(chatId) ?: return
    if (chat.type !is TdApi.ChatTypeSupergroup && chat.type !is TdApi.ChatTypeBasicGroup) return
    val snapshot by graph.store.snapshot.collectAsState()
    val saved = remember(graph) { Accounts.all(context) }
    val others = saved.filter { it.id != graph.td.accountId && it.userId > 0 && it.userId != snapshot.meId }
    val scope = rememberCoroutineScope()
    var picking by remember(controller) { mutableStateOf(false) }
    var available by remember(controller) { mutableStateOf(false) }
    var loading by remember(controller) { mutableStateOf(false) }
    var profiles by remember(controller) { mutableStateOf(emptyList<PostingProfile>()) }
    var native by remember(controller) { mutableStateOf(emptyList<SenderRow>()) }
    var current by remember(controller) { mutableStateOf(0L) }
    var selected by controller.posting
    val mine = snapshot.users[snapshot.meId]
    val locked = PasscodeLock.locked
    LaunchedEffect(controller, snapshot.meId, picking, locked) {
        if (locked || snapshot.meId == 0L) return@LaunchedEffect
        val source = runCatching { graph.td.send(TdApi.GetChat(chatId)) }.getOrNull() ?: return@LaunchedEffect
        val access = runCatching { graph.td.postingAccess(source) }.getOrNull()
        val options = if (source.type is TdApi.ChatTypeBasicGroup || (source.type as? TdApi.ChatTypeSupergroup)?.isChannel == true && access == null) emptyList() else runCatching {
            graph.td.send(TdApi.GetChatAvailableMessageSenders(chatId)).senders.toList()
        }.getOrDefault(emptyList())
        val fallback = if (access?.signatureOnly == true) TdApi.MessageSenderChat(chatId) else TdApi.MessageSenderUser(snapshot.meId)
        val active = source.messageSenderId ?: fallback
        fun key(sender: TdApi.MessageSender) = when (sender) {
            is TdApi.MessageSenderUser -> sender.userId
            is TdApi.MessageSenderChat -> sender.chatId
            else -> 0L
        }
        current = key(active)
        native = (options + TdApi.ChatMessageSender().apply { sender = active }).distinctBy { key(it.sender) }
            .sortedBy { it.sender is TdApi.MessageSenderChat }.map { option ->
                val sender = option.sender
                val id = key(sender)
                val group = if (sender is TdApi.MessageSenderChat && access?.signatureOnly != true) graph.store.chat(id)
                    ?: runCatching { graph.td.send(TdApi.GetChat(id)) }.getOrNull() else null
                SenderRow(id, group?.title ?: mine?.name ?: id.toString(),
                    if (sender is TdApi.MessageSenderChat) group?.photo?.small?.local?.path else saved.firstOrNull { it.userId == id }?.photo,
                    sender, option.needsPremium && mine?.premium != true,
                    owner = when {
                        sender is TdApi.MessageSenderUser -> sender.userId
                        access?.signatureOnly == true && id == current -> snapshot.meId
                        else -> null
                    })
            }
        available = access != null && others.isNotEmpty()
        if (!picking || !available) return@LaunchedEffect
        loading = true
        profiles = others.map { account ->
            async {
                runCatching {
                    withTimeoutOrNull(12_000) {
                        val client = graph.postingClient(account.id)
                        val auth = client.authorizationState.first { it != null && it !is TdApi.AuthorizationStateWaitTdlibParameters }
                        if (auth is TdApi.AuthorizationStateReady) client.postingProfile(chatId, account.userId) else null
                    }
                }.getOrNull()
            }
        }.awaitAll().filterNotNull()
        loading = false
    }
    if (locked || (!available && native.size < 2 && selected == null)) return
    fun row(profile: PostingProfile) = SenderRow(profile.userId, profile.name, saved.firstOrNull { it.userId == profile.userId }?.photo)
    val displayed = selected?.let(::row) ?: native.firstOrNull { it.id == current } ?: return
    IconButton(enabled = enabled, onClick = {
        profiles = emptyList()
        if (available && PasscodeLock.enabled(context) && PasscodeLock.lockOnSwitch(context)) PasscodeLock.lockNow(context)
        picking = true
    }) {
        Avatar(displayed.title, displayed.id, displayed.photo, null, 30.dp)
    }
    if (picking) AlertDialog(
        onDismissRequest = { picking = false },
        title = { Text(stringResource(R.string.posting_as)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (loading) LinearProgressIndicator()
                val accountOrder = listOf(snapshot.meId) + others.map { it.userId }
                orderedSenders(accountOrder, native + profiles.map(::row)) { it.owner }.forEach { item ->
                    val checked = (selected?.userId ?: current) == item.id
                    ListItem(
                        leadingContent = { Avatar(item.title, item.id, item.photo, null, 36.dp) },
                        trailingContent = {
                            if (item.locked) Text("Premium")
                            else RadioButton(selected = checked, onClick = null)
                        },
                        modifier = Modifier.clickable(enabled = !item.locked) {
                            picking = false
                            if (item.sender == null) {
                                selected = profiles.first { it.userId == item.id }
                            } else if (item.id == current) {
                                selected = null
                            } else scope.launch {
                                runCatching { graph.td.send(TdApi.SetChatMessageSender(chatId, item.sender)) }
                                    .onSuccess { current = item.id; selected = null }
                                    .onFailure { graph.postingError() }
                            }
                        },
                    ) { Text(item.title) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { picking = false }) { Text(stringResource(R.string.action_done)) } },
    )
}
