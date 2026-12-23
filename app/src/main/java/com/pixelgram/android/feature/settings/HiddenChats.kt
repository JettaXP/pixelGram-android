package com.pixelgram.android.feature.settings

import androidx.compose.material3.Button
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.ui.components.Icon
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

@Composable
internal fun HideChatAction(graph: AppGraph, chatId: Long, dismiss: () -> Unit) {
    val hidden by graph.store.hidden.collectAsState()
    if (chatId == 0L || chatId in hidden) return
    com.pixelgram.android.feature.player.PlayerMenuGroup(1) { segment ->
        com.pixelgram.android.feature.player.MenuRow(Icons.Rounded.VisibilityOff, stringResource(R.string.hide_conversation), segment(0)) {
            graph.store.setHidden(chatId, true)
            graph.notifier.clear(chatId)
            dismiss()
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun HiddenChats(graph: AppGraph, entry: @Composable (() -> Unit) -> Unit) {
    val hidden by graph.store.hidden.collectAsState()
    var open by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf(false) }
    if (hidden.isEmpty()) return
    entry { open = true }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.community_hidden_chats)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                if (error) Text(stringResource(R.string.hidden_block_failed))
                hidden.forEachIndexed { index, id -> key(id) {
                    var menu by remember { mutableStateOf(false) }
                    val chat by produceState(graph.store.chat(id), id) {
                        if (value == null) value = runCatching { graph.td.send(TdApi.GetChat(id)) }.getOrNull()
                    }
                    val user = (chat?.type as? TdApi.ChatTypePrivate)?.userId
                    SegmentedListItem(
                        shapes = ListItemDefaults.segmentedShapes(index, hidden.size),
                        onClick = { menu = true },
                        trailingContent = {
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.profile_more)) }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(text = { Text(stringResource(R.string.restore_conversation)) }, onClick = {
                                        menu = false
                                        graph.store.setHidden(id, false)
                                        if (hidden.size == 1) open = false
                                    })
                                    if (user != null) DropdownMenuItem(text = { Text(stringResource(R.string.profile_block)) }, onClick = {
                                        menu = false
                                        scope.launch {
                                            error = runCatching {
                                                graph.td.send(TdApi.SetMessageSenderBlockList(TdApi.MessageSenderUser(user), TdApi.BlockListMain()))
                                            }.isFailure
                                        }
                                    })
                                }
                            }
                        },
                    ) { Text(chat?.title ?: id.toString()) }
                } }
            }
        },
        confirmButton = { Button(onClick = { open = false }) { Text(stringResource(R.string.action_close)) } },
    )
}
