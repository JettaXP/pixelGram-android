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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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

@Composable
fun CommunityHost(graph: AppGraph, navigator: Navigator) {
    if (CommunityWindows.open) CommunitySheet(graph, navigator) { CommunityWindows.open = false }
    if (CommunityWindows.search) CommunitySearchScreen(graph, navigator) { CommunityWindows.search = false }
}

private data class CommunityChatInfo(val title: String, val count: Int, val isChannel: Boolean)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommunitySheet(graph: AppGraph, navigator: Navigator, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { state.hide() }.invokeOnCompletion { onDismiss() } }
    val snapshot by graph.store.snapshot.collectAsState()
    val appearance by graph.appearance.state.collectAsState()
    val rows = remember(snapshot) {
        snapshot.lists.values.asSequence().flatten()
            .filter { it.id == Community.CHANNEL_CHAT_ID || it.id == Community.CHAT_CHAT_ID }
            .distinctBy { it.id }
            .toList()
    }
    val channelRow = rows.firstOrNull { it.id == Community.CHANNEL_CHAT_ID }
    val chatRow = rows.firstOrNull { it.id == Community.CHAT_CHAT_ID }
    val info by produceState(mapOf<Long, CommunityChatInfo>()) {
        val result = mutableMapOf<Long, CommunityChatInfo>()
        listOf(
            Community.CHANNEL_CHAT_ID to Community.CHANNEL_SUPERGROUP_ID,
            Community.CHAT_CHAT_ID to Community.CHAT_SUPERGROUP_ID,
        ).forEach { (_, supergroupId) ->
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
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                CommunityLogo(24.dp)
                Text(
                    stringResource(R.string.app_name),
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 12.dp, end = 12.dp),
                )
                IconButton(onClick = { CommunityWindows.search = true }) {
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
                    val supergroupId = if (row.id == Community.CHANNEL_CHAT_ID) Community.CHANNEL_SUPERGROUP_ID else Community.CHAT_SUPERGROUP_ID
                    val entry = info[supergroupId]
                    JoinedChatCard(
                        row,
                        count = entry?.count,
                        isChannel = entry?.isChannel ?: (row.id == Community.CHANNEL_CHAT_ID),
                        onClick = { close(); navigator.open(ChatKey(row.id)) },
                    )
                }
            }
            if (channelRow == null || chatRow == null) {
                SectionTitle(stringResource(R.string.community_chats_view))
                val cards = buildList {
                    if (channelRow == null) add(Community.CHANNEL_CHAT_ID to Community.CHANNEL_SUPERGROUP_ID)
                    if (chatRow == null) add(Community.CHAT_CHAT_ID to Community.CHAT_SUPERGROUP_ID)
                }
                cards.forEachIndexed { index, (chatId, supergroupId) ->
                    val entry = info[supergroupId]
                    ViewableChatCard(
                        title = entry?.title ?: if (chatId == Community.CHANNEL_CHAT_ID) Community.CHANNEL_TITLE else Community.CHAT_TITLE,
                        count = entry?.count,
                        isChannel = entry?.isChannel ?: (chatId == Community.CHANNEL_CHAT_ID),
                        topCorners = index == 0,
                        bottomCorners = index == cards.lastIndex,
                        onClick = {
                            close()
                            scope.launch { openPublicChat(graph, navigator, if (chatId == Community.CHANNEL_CHAT_ID) "pixelgramclient" else "pixelgramchat") }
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

private suspend fun openPublicChat(graph: AppGraph, navigator: Navigator, username: String) {
    val chat = runCatching { graph.td.send(TdApi.SearchPublicChat(username)) }.getOrNull() ?: return
    navigator.open(ChatKey(chat.id))
}

@Composable
private fun CommunityLogo(size: androidx.compose.ui.unit.Dp, chat: Boolean = false) {
    Icon(
        painterResource(if (chat) R.drawable.ic_pixelchat else R.drawable.ic_pixelgram),
        null,
        tint = logoTint(),
        modifier = Modifier.size(size),
    )}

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
        CommunityLogo(40.dp, chat = row.id == Community.CHAT_CHAT_ID)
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
private fun ViewableChatCard(title: String, count: Int?, isChannel: Boolean, topCorners: Boolean, bottomCorners: Boolean, onClick: () -> Unit) {
    val chat = !isChannel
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
        CommunityLogo(40.dp, chat = chat)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                com.pixelgram.android.ui.components.OfficialBadge(18.dp)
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
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<CommunityHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    BackHandler { onDismiss() }
    LaunchedEffect(query) {
        if (query.isBlank()) {
            hits = emptyList()
            searching = false
            searched = false
            return@LaunchedEffect
        }
        searching = true
        delay(300)
        val snapshot = graph.store.snapshot.value
        val joined = snapshot.lists.values.asSequence().flatten()
            .filter { it.id == Community.CHANNEL_CHAT_ID || it.id == Community.CHAT_CHAT_ID }
            .distinctBy { it.id }
            .toList()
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
    androidx.compose.runtime.LaunchedEffect(Unit) { appear.animateTo(1f, androidx.compose.animation.core.tween(280, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f))) }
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
            IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            ) {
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
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.community_search_hint), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier.weight(1f),
                )
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                    Icon(Icons.Rounded.Close, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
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
                        .clickable { onDismiss(); navigator.open(ChatKey(hit.chatId)) }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    CommunityLogo(32.dp, chat = hit.chatId == Community.CHAT_CHAT_ID)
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
