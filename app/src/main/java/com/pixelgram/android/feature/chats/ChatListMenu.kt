package com.pixelgram.android.feature.chats

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.feature.settings.FolderEditor
import com.pixelgram.android.nav.Navigator
import com.pixelgram.android.nav.ProfileKey
import com.pixelgram.android.td.*
import com.pixelgram.android.ui.components.ExpressiveMenu
import com.pixelgram.android.ui.components.FolderIconView
import com.pixelgram.android.ui.components.MenuEntry
import com.pixelgram.android.ui.components.Notice
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

internal suspend fun AppGraph.mayClear(chat: TdApi.Chat): Boolean {
    val status = when (val type = chat.type) {
        is TdApi.ChatTypeBasicGroup -> td.send(TdApi.GetBasicGroup(type.basicGroupId)).status
        is TdApi.ChatTypeSupergroup -> td.send(TdApi.GetSupergroup(type.supergroupId)).status
        else -> return true
    }
    return status is TdApi.ChatMemberStatusCreator || (status as? TdApi.ChatMemberStatusAdministrator)?.rights?.canDeleteMessages == true
}

internal suspend fun AppGraph.clearHistory(id: Long) {
    val chat = td.send(TdApi.GetChat(id))
    check(mayClear(chat))
    td.send(TdApi.DeleteChatHistory(id, false, chat.type is TdApi.ChatTypeSupergroup || chat.type is TdApi.ChatTypeBasicGroup))
}

@Composable
internal fun ConfirmChatAction(label: Int, name: String, close: () -> Unit, action: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(label)) }, text = { Text(name) },
        confirmButton = { Button(onClick = { close(); action() }) { Text(stringResource(label)) } },
        dismissButton = { OutlinedButton(onClick = close) { Text(stringResource(R.string.action_cancel)) } })
}

@Composable
internal fun ChatListMenu(graph: AppGraph, navigator: Navigator, rows: List<ChatRow>, clear: () -> Unit, delete: () -> Unit) {
    val single = rows.singleOrNull()
    val ids = rows.map { it.id }
    val error = stringResource(R.string.pg_error)
    var open by remember(ids) { mutableStateOf(false) }
    var folders by remember(ids) { mutableStateOf(false) }
    var confirm by remember(ids) { mutableIntStateOf(0) }
    val mayClear by produceState(false, open, single?.id) {
        value = open && single != null && runCatching { graph.mayClear(graph.td.send(TdApi.GetChat(single.id))) }.getOrDefault(false)
    }
    val user = single?.takeIf { it.kind in listOf(ChatKind.Private, ChatKind.Secret, ChatKind.Bot) }?.userId?.takeIf { it > 0 }
    val blocked by produceState<Boolean?>(null, open, user) {
        value = if (open && user != null) runCatching { graph.td.send(TdApi.GetUserFullInfo(user)).blockList != null }.getOrNull() else null
    }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.action_more)) }
        if (open) ExpressiveMenu(true, { open = false }, listOf(listOfNotNull(
            MenuEntry(Icons.Rounded.Folder, stringResource(R.string.profile_add_folder)) { folders = true },
            single?.let { MenuEntry(Icons.Rounded.Info, stringResource(R.string.pg_info)) { clear(); navigator.open(ProfileKey(it.userId, it.id)) } },
            MenuEntry(Icons.Rounded.CleaningServices, stringResource(R.string.pg_cache)) { confirm = R.string.pg_cache },
        ), listOfNotNull(
            if (mayClear) MenuEntry(Icons.Rounded.DeleteSweep, stringResource(R.string.pg_clear), true) { confirm = R.string.pg_clear } else null,
            blocked?.let { isBlocked ->
                val label = if (isBlocked) R.string.profile_unblock else R.string.profile_block
                MenuEntry(Icons.Rounded.Block, stringResource(label), !isBlocked) { confirm = label }
            },
            MenuEntry(Icons.Rounded.Delete, stringResource(if (rows.all { it.kind.canLeave }) R.string.chat_leave else R.string.action_delete), true, delete),
        )))
    }
    if (folders) FolderMembership(graph, ids, { folders = false }, clear)
    if (confirm != 0) {
        val action = confirm
        ConfirmChatAction(action, rows.joinToString { it.title }, { confirm = 0 }) {
            graph.scope.launch {
                runCatching {
                    when (action) {
                        R.string.pg_cache -> graph.td.send(TdApi.OptimizeStorage(0, -1, -1, 0, emptyArray(), ids.toLongArray(), longArrayOf(), false, 0))
                        R.string.pg_clear -> graph.clearHistory(ids.single())
                        else -> graph.td.send(TdApi.SetMessageSenderBlockList(TdApi.MessageSenderUser(requireNotNull(user)), if (action == R.string.profile_block) TdApi.BlockListMain() else null))
                    }
                }.onFailure { Notice.show(error) }
            }
            clear()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FolderMembership(graph: AppGraph, ids: List<Long>, close: () -> Unit, done: () -> Unit) {
    val snapshot by graph.store.snapshot.collectAsState()
    var create by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val error = stringResource(R.string.pg_error)
    if (create) {
        FolderEditor(graph, null, {}, ids, onSaved = { close(); done() }) { create = false }
        return
    }
    ModalBottomSheet(onDismissRequest = close) {
        Text(stringResource(R.string.section_folders), Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
        LazyColumn {
            item {
                TextButton(onClick = { create = true }, enabled = !saving) {
                    Icon(Icons.Rounded.CreateNewFolder, null)
                    Text(stringResource(R.string.folders_create), Modifier.padding(start = 12.dp))
                }
            }
            items(snapshot.folders, key = { it.id }) { info ->
                val remove = ids.all { id -> graph.store.chat(id)?.positions.orEmpty().any {
                    it.order != 0L && (it.list as? TdApi.ChatListFolder)?.chatFolderId == info.id
                } }
                ListItem(leadingContent = { FolderIconView(info.icon ?: "Custom", true, modifier = Modifier.size(28.dp)) },
                    headlineContent = { Text(info.title) },
                    trailingContent = {
                        TextButton(enabled = !saving, onClick = {
                            saving = true
                            scope.launch {
                                runCatching {
                                    val folder = graph.td.send(TdApi.GetChatFolder(info.id))
                                    folder.changeMembership(ids, remove)
                                    graph.td.send(TdApi.EditChatFolder(info.id, folder))
                                }.onSuccess { close(); done() }.onFailure { Notice.show(error) }
                                saving = false
                            }
                        }) { Text(stringResource(if (remove) R.string.folders_remove_chats else R.string.folders_add)) }
                    })
            }
        }
    }
}

internal fun TdApi.ChatFolder.changeMembership(ids: List<Long>, remove: Boolean) {
    val pinned = pinnedChatIds.toMutableSet()
    val included = includedChatIds.toMutableSet()
    val excluded = excludedChatIds.toMutableSet()
    if (remove) {
        pinned.removeAll(ids.toSet())
        included.removeAll(ids.toSet())
        if (!isShareable && (includeContacts || includeNonContacts || includeGroups || includeChannels || includeBots)) excluded.addAll(ids)
    } else {
        excluded.removeAll(ids.toSet())
        included.addAll(ids.filterNot { it in pinned })
    }
    pinnedChatIds = pinned.toLongArray()
    includedChatIds = included.toLongArray()
    excludedChatIds = excluded.toLongArray()
}
