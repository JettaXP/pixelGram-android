package com.pixelgram.android.feature.pixel

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import com.pixelgram.android.ui.components.Icon
import com.pixelgram.android.ui.components.PressIconButton as IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.toShape
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.nav.ChatKey
import com.pixelgram.android.nav.Navigator
import com.pixelgram.android.td.ChatRow
import com.pixelgram.android.td.Community
import com.pixelgram.android.util.chatListTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

object CommunityWindows {
    var open by mutableStateOf(false)
    var search by mutableStateOf(false)
}

private data class Resolved(val chatId: Long, val supergroupId: Long)

private data class CommunityChatInfo(val title: String, val count: Int, val isChannel: Boolean)

private suspend fun resolveCommunity(graph: AppGraph): Map<String, Resolved> {
    val result = mutableMapOf<String, Resolved>()
    listOf("pixelgramclient" to "channel", "pixelgramforum" to "chat").forEach { (username, kind) ->
        runCatching { graph.td.send(TdApi.SearchPublicChat(username)) }.getOrNull()?.let { chat ->
            val supergroupId = (chat.type as? TdApi.ChatTypeSupergroup)?.supergroupId ?: return@let
            result[kind] = Resolved(chat.id, supergroupId)
        }
    }
    return result
}

private fun joinedRows(snapshot: com.pixelgram.android.td.StoreSnapshot, channelId: Long, chatId: Long): List<ChatRow> =
    snapshot.lists.values.asSequence().flatten()
        .filter { it.id == channelId || it.id == chatId }
        .distinctBy { it.id }
        .toList()

@Composable
fun CommunityHost(graph: AppGraph, navigator: Navigator) {
    if (CommunityWindows.open) CommunitySheet(graph, navigator) { CommunityWindows.open = false }
    if (CommunityWindows.search) CommunitySearchScreen(graph, navigator) { CommunityWindows.search = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommunitySheet(graph: AppGraph, navigator: Navigator, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { state.hide() }.invokeOnCompletion { onDismiss() } }
    val snapshot by graph.store.snapshot.collectAsState()
    val appearance by graph.appearance.state.collectAsState()
    val resolved by produceState(mapOf<String, Resolved>()) { value = resolveCommunity(graph) }
    val channelId = resolved["channel"]?.chatId ?: Community.CHANNEL_CHAT_ID
    val chatId = resolved["chat"]?.chatId ?: Community.CHAT_CHAT_ID
    val channelSuper = resolved["channel"]?.supergroupId ?: Community.CHANNEL_SUPERGROUP_ID
    val chatSuper = resolved["chat"]?.supergroupId ?: Community.CHAT_SUPERGROUP_ID
    val rows = remember(snapshot, channelId, chatId) { joinedRows(snapshot, channelId, chatId) }
    val channelRow = rows.firstOrNull { it.id == channelId }
    val chatRow = rows.firstOrNull { it.id == chatId }
    val info by produceState(mapOf<Long, CommunityChatInfo>(), resolved) {
        val result = mutableMapOf<Long, CommunityChatInfo>()
        listOf(channelSuper, chatSuper).forEach { supergroupId ->
            runCatching { graph.td.send(TdApi.GetSupergroup(supergroupId)) }.getOrNull()?.let { supergroup ->
                result[supergroupId] = CommunityChatInfo(
                    if (supergroup.isChannel) Community.CHANNEL_TITLE else Community.CHAT_TITLE,
                    supergroup.memberCount,
                    supergroup.isChannel,
                )
            }
        }
        value = result
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = MaterialTheme.colorScheme.surface,
        scrimColor = Color.Black.copy(alpha = 0.4f),
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding(),
        ) {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    CommunityLogo(28.dp)
                    Text(
                        stringResource(R.string.app_name),
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = {
                        CommunityWindows.open = false
                        CommunityWindows.search = true
                    },
                    modifier = Modifier.align(Alignment.CenterEnd),
                ) {
                    Icon(Icons.Rounded.Search, stringResource(R.string.community_search_hint), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .height(50.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 16.dp),
            ) {
                Text(stringResource(R.string.community_one_chat), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                com.pixelgram.android.ui.components.PixelSwitch(appearance.communityOneChat, { v -> graph.appearance.update { it.copy(communityOneChat = v) } })
            }
            Text(
                stringResource(R.string.community_one_chat_sub),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, top = 6.dp, bottom = 4.dp),
            )
            if (rows.isNotEmpty()) {
                SectionTitle(stringResource(R.string.community_chats_in))
                rows.forEach { row ->
                    val supergroupId = if (row.id == channelId) channelSuper else chatSuper
                    val entry = info[supergroupId]
                    JoinedChatCard(
                        row,
                        count = entry?.count,
                        isChannel = entry?.isChannel ?: (row.id == channelId),
                        onClick = { scope.launch { val key = communityDestination(graph, row.id); close(); navigator.open(key) } },
                    )
                }
            }
            if (channelRow == null || chatRow == null) {
                SectionTitle(stringResource(R.string.community_chats_view))
                val cards = buildList {
                    if (channelRow == null) add(channelId to true)
                    if (chatRow == null) add(chatId to false)
                }
                cards.forEachIndexed { index, (cardChatId, isChannel) ->
                    val supergroupId = if (isChannel) channelSuper else chatSuper
                    val entry = info[supergroupId]
                    ViewableChatCard(
                        title = entry?.title ?: if (isChannel) Community.CHANNEL_TITLE else Community.CHAT_TITLE,
                        count = entry?.count,
                        isChannel = isChannel,
                        chatId = cardChatId,
                        topCorners = index == 0,
                        bottomCorners = index == cards.lastIndex,
                        onClick = {
                            scope.launch {
                                val key = communityDestination(graph, cardChatId)
                                close()
                                navigator.open(key)
                            }
                        },
                    )
                }
            }
            Button(
                onClick = close,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 16.dp).height(46.dp),
            ) { Text("OK", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CommunityLogo(size: androidx.compose.ui.unit.Dp, chat: Boolean = false) {
    Box(
        Modifier
            .size(size)
            .clip(MaterialShapes.Cookie12Sided.toShape())
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(if (chat) R.drawable.ic_pixelchat else R.drawable.ic_pixelgram),
            null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(size * 0.55f),
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp),
    )
}

@Composable
private fun JoinedChatCard(row: ChatRow, count: Int?, isChannel: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        CommunityLogo(32.dp, chat = !isChannel)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(row.title, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (row.muted) Icon(Icons.Rounded.VolumeOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp).padding(start = 4.dp))
            }
            if (count != null) Text(
                if (isChannel) pluralStringResource(R.plurals.community_subscribers, count, count)
                else pluralStringResource(R.plurals.community_members, count, count),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(chatListTime(row.date), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (row.unread > 0) Box(
                Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 10.dp, vertical = 3.dp),
            ) {
                Text(
                    com.pixelgram.android.ui.theme.countLabel(row.unread, com.pixelgram.android.ui.theme.LocalAppearance.current.exactNumbers),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}

@Composable
private fun ViewableChatCard(title: String, count: Int?, isChannel: Boolean, chatId: Long, topCorners: Boolean, bottomCorners: Boolean, onClick: () -> Unit) {
    val top = if (topCorners) 15.dp else 4.dp
    val bottom = if (bottomCorners) 15.dp else 4.dp
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        CommunityLogo(32.dp, chat = !isChannel)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                com.pixelgram.android.ui.components.OfficialBadge(16.dp)
            }
            if (count != null) Text(
                if (isChannel) pluralStringResource(R.plurals.community_subscribers, count, count)
                else pluralStringResource(R.plurals.community_members, count, count),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private data class CommunityHit(val chatId: Long, val title: String, val messageId: Long, val text: String)

@Composable
private fun CommunitySearchScreen(graph: AppGraph, navigator: Navigator, onDismiss: () -> Unit) {
    val searchScope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<CommunityHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    val resolved by produceState(mapOf<String, Resolved>()) { value = resolveCommunity(graph) }
    BackHandler { onDismiss() }
    LaunchedEffect(query, resolved) {
        if (query.isBlank()) {
            hits = emptyList()
            searching = false
            searched = false
            return@LaunchedEffect
        }
        searching = true
        delay(300)
        val channelId = resolved["channel"]?.chatId ?: Community.CHANNEL_CHAT_ID
        val chatId = resolved["chat"]?.chatId ?: Community.CHAT_CHAT_ID
        val joined = joinedRows(graph.store.snapshot.value, channelId, chatId)
        val found = mutableListOf<CommunityHit>()
        joined.forEach { row ->
            val result = runCatching {
                graph.td.send(TdApi.SearchChatMessages(row.id, null, query, null, 0, 0, 20, null))
            }.getOrNull() ?: return@forEach
            result.messages.forEach { message ->
                val text = when (val content = message.content) {
                    is TdApi.MessageText -> content.text.text
                    is TdApi.MessagePhoto -> content.caption.text
                    is TdApi.MessageVideo -> content.caption.text
                    else -> null
                } ?: return@forEach
                found.add(CommunityHit(row.id, row.title, message.id, text))
            }
        }
        hits = found
        searching = false
        searched = true
    }
    val appear = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, androidx.compose.animation.core.tween(280, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f))) }
    Column(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = appear.value
                translationY = (1f - appear.value) * 48.dp.toPx()
            }
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), tint = MaterialTheme.colorScheme.onSurface) }
            TextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                leadingIcon = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Icon(painterResource(R.drawable.ic_pixelgram), null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(16.dp))
                        Text(
                            stringResource(R.string.app_name),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 6.dp).widthIn(max = 96.dp),
                        )
                    }
                },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                        Icon(Icons.Rounded.Close, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                placeholder = { Text(stringResource(R.string.community_search_hint), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                    cursorColor = MaterialTheme.colorScheme.primary,
                ),
                modifier = Modifier.weight(1f),
            )
        }
        if (searching) {
            repeat(6) { SkeletonRow() }
        } else if (searched && hits.isEmpty()) {
            Text(
                stringResource(R.string.community_no_results),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(24.dp),
            )
        } else {
            hits.forEach { hit ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { searchScope.launch { val key = communityDestination(graph, hit.chatId); onDismiss(); navigator.open(key) } }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    CommunityLogo(32.dp, chat = hit.chatId == (resolved["chat"]?.chatId ?: Community.CHAT_CHAT_ID))
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(hit.title, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                        Text(hit.text, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun SkeletonRow() {
    val alpha by animateFloatAsState(0.35f, tween(600), label = "skeleton")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Box(Modifier.size(50.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = alpha)))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Box(Modifier.fillMaxWidth(0.3f).height(14.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = alpha)))
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth(0.7f).height(14.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = alpha)))
        }
        Box(Modifier.width(48.dp).height(14.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = alpha)))
    }
}

internal suspend fun communityDestination(graph: AppGraph, id: Long): androidx.navigation3.runtime.NavKey {
    val chat = graph.store.chat(id) ?: runCatching { graph.td.send(TdApi.GetChat(id)) }.getOrNull()
    val group = chat?.type as? TdApi.ChatTypeSupergroup
    val forum = graph.store.snapshot.value.lists.values.any { rows -> rows.any { it.id == id && it.forum } } ||
        group != null && runCatching { graph.td.send(TdApi.GetSupergroup(group.supergroupId)).isForum }.getOrDefault(false)
    return if (forum) com.pixelgram.android.nav.ForumKey(id) else ChatKey(id)
}
