package com.pixelgram.android.feature.community

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.nav.ChatKey
import com.pixelgram.android.nav.Navigator
import com.pixelgram.android.td.ChatKind
import com.pixelgram.android.ui.components.Avatar
import com.pixelgram.android.ui.components.index
import com.pixelgram.android.ui.components.segmentedColors
import com.pixelgram.android.ui.components.segmentPosition
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

object TdCommunityWindows {
    var open by mutableStateOf<Long?>(null)
}

@Composable
fun TdCommunityHost(graph: AppGraph, navigator: Navigator) {
    TdCommunityWindows.open?.let { id ->
        TdCommunitySheet(graph, id, navigator) { TdCommunityWindows.open = null }
    }
}

@Composable
internal fun CommunityAvatar(graph: AppGraph, communityId: Long, size: androidx.compose.ui.unit.Dp) {
    val snapshot by graph.store.snapshot.collectAsState()
    val info = snapshot.communities[communityId]
    val fileId = info?.photoFileId?.takeIf { it != 0 }
    val path = fileId?.let { snapshot.files[it] }?.takeIf { it.isNotBlank() }
    LaunchedEffect(fileId, path) {
        if (fileId != null && path == null) graph.store.requestFileAsync(fileId)
    }
    Avatar(
        title = info?.name.orEmpty(),
        seed = communityId,
        path = path,
        minithumb = info?.minithumb,
        size = size,
        icon = if (path == null && info?.minithumb == null) Icons.Rounded.Groups else null,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TdCommunitySheet(graph: AppGraph, communityId: Long, navigator: Navigator, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val snapshot by graph.store.snapshot.collectAsState()
    val info = snapshot.communities[communityId]
    var chats by remember(communityId) { mutableStateOf<List<TdApi.CommunityChat>?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { state.hide() }.invokeOnCompletion { onDismiss() } }
    LaunchedEffect(communityId) {
        chats = runCatching { graph.td.send(TdApi.GetCommunityFullInfo(communityId)) }.getOrNull()?.chats?.toList()
    }
    val loaded by produceState<Map<Long, TdApi.Chat>>(emptyMap(), chats) {
        val result = mutableMapOf<Long, TdApi.Chat>()
        chats.orEmpty().forEach { entry ->
            runCatching { graph.td.send(TdApi.GetChat(entry.chatId)) }.getOrNull()?.let { chat ->
                result[chat.id] = chat
                chat.photo?.small?.id?.takeIf { it != 0 }?.let { graph.store.requestFileAsync(it) }
            }
        }
        value = result
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding(),
        ) {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                CommunityAvatar(graph, communityId, 88.dp)
                Text(
                    info?.name ?: stringResource(R.string.community_title),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 10.dp),
                )
                chats?.let { list ->
                    Text(
                        pluralStringResource(R.plurals.community_chats_count, list.size, list.size),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            val list = chats
            val entries = list.orEmpty().mapNotNull { entry -> loaded[entry.chatId]?.let { entry to it } }
            val joined = entries.filter { (_, chat) -> chat.positions.isNotEmpty() }
            val viewable = entries.filter { (entry, chat) -> chat.positions.isEmpty() && !entry.isHidden }
            val hidden = entries.filter { (entry, chat) -> chat.positions.isEmpty() && entry.isHidden }
            listOf(
                R.string.community_chats_in to joined,
                R.string.community_chats_view to viewable,
                R.string.community_hidden_chats to hidden,
            ).forEach { (title, group) ->
                if (group.isEmpty()) return@forEach
                Text(
                    stringResource(title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 6.dp),
                )
                group.forEachIndexed { index, (entry, chat) ->
                        if (index > 0) androidx.compose.foundation.layout.Spacer(Modifier.height(ListItemDefaults.SegmentedGap))
                    val (position, count) = segmentPosition(index, group.size).index()
                    SegmentedListItem(
                        onClick = {
                            scope.launch {
                                val key = com.pixelgram.android.feature.pixel.communityDestination(graph, entry.chatId)
                                close()
                                navigator.open(key)
                            }
                        },
                        shapes = ListItemDefaults.segmentedShapes(position, count),
                        colors = segmentedColors(),
                        leadingContent = {
                            Avatar(
                                title = chat.title,
                                seed = chat.id,
                                path = chat.photo?.small?.id?.takeIf { it != 0 }?.let { snapshot.files[it] },
                                minithumb = chat.photo?.minithumbnail?.data,
                                size = 44.dp,
                                onNeedFile = chat.photo?.small?.id?.takeIf { it != 0 }?.let { id -> { graph.store.requestFileAsync(id) } },
                                kind = kindOf(chat),
                            )
                        },
                        supportingContent = {
                            chat.lastMessage?.let { last ->
                                Text(
                                    com.pixelgram.android.td.contentPreview(last.content).second,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                    ) {
                        Text(chat.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (chats == null) {
                Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    androidx.compose.material3.LoadingIndicator(Modifier.size(32.dp))
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun kindOf(chat: TdApi.Chat): ChatKind? = when (val type = chat.type) {
    is TdApi.ChatTypeSupergroup -> if (type.isChannel) ChatKind.Channel else ChatKind.Group
    else -> null
}
