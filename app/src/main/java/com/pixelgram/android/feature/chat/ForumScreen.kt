package com.pixelgram.android.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.runtime.*
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import com.pixelgram.android.ui.components.PressIconButton as IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.nav.ChatKey
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import com.pixelgram.android.nav.Navigator
import com.pixelgram.android.nav.ProfileKey
import com.pixelgram.android.td.contentPreview
import com.pixelgram.android.ui.components.Avatar
import com.pixelgram.android.ui.components.Icon
import com.pixelgram.android.util.chatListTime
import org.drinkless.tdlib.TdApi

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ForumScreen(graph: AppGraph, chatId: Long, navigator: Navigator, initialTopic: Int = 0) {
    val snapshot by graph.store.snapshot.collectAsState()
    val chat = graph.store.chat(chatId)
    var creating by remember(chatId) { mutableStateOf(false) }
    var revision by remember(chatId) { mutableIntStateOf(0) }
    val group = (chat?.type as? TdApi.ChatTypeSupergroup)?.supergroupId
    val canManage by produceState(false, group) {
        if (group != null) value = when (val status = runCatching { graph.td.send(TdApi.GetSupergroup(group)).status }.getOrNull()) {
            is TdApi.ChatMemberStatusCreator -> true
            is TdApi.ChatMemberStatusAdministrator -> status.rights.canManageTopics
            else -> false
        }
    }
    if (creating) NewTopic(graph, chatId, { creating = false }) { id ->
        creating = false
        revision++
        navigator.open(ChatKey(chatId, id))
    }
    val topics = com.pixelgram.android.feature.chats.forumTopics(graph, chatId, revision)
    val tabs = topics.orEmpty()
    val useTabs = com.pixelgram.android.ui.theme.LocalAppearance.current.forumTabs
    if (initialTopic != 0 && (!useTabs || topics != null && tabs.none { it.info.forumTopicId == initialTopic })) {
        ChatScreen(graph, chatId, navigator, initialTopic)
        return
    }
    if (useTabs && topics == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) { LoadingIndicator() }
        return
    }
    if (useTabs && tabs.isNotEmpty()) {
        var picked by androidx.compose.runtime.saveable.rememberSaveable(chatId, initialTopic) { mutableStateOf(initialTopic) }
        val index = tabs.indexOfFirst { it.info.forumTopicId == picked }.coerceAtLeast(0)
        val current = tabs[index].info.forumTopicId
        val latestIndex by androidx.compose.runtime.rememberUpdatedState(index)
        val latestTabs by androidx.compose.runtime.rememberUpdatedState(tabs)
        var travel by remember { mutableStateOf(0f) }
        val threshold = with(androidx.compose.ui.platform.LocalDensity.current) { 64.dp.toPx() }
        val drag = androidx.compose.foundation.gestures.rememberDraggableState { travel += it }
        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
            PrimaryScrollableTabRow(selectedTabIndex = index, edgePadding = 8.dp, modifier = Modifier.background(MaterialTheme.colorScheme.surface).statusBarsPadding()) {
                tabs.forEachIndexed { i, topic ->
                    Tab(selected = index == i, onClick = { picked = topic.info.forumTopicId },
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(topic.info.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                com.pixelgram.android.feature.chats.ActivityBadges(topic.unreadMentionCount, topic.unreadReactionCount, topic.notificationSettings.muteFor > 0)
                                if (topic.unreadCount > 0) Badge { Text(topic.unreadCount.toString()) }
                            }
                        })
                }
            }
            androidx.compose.foundation.layout.Box(Modifier.weight(1f).consumeWindowInsets(WindowInsets.statusBars)
                .draggable(drag, androidx.compose.foundation.gestures.Orientation.Horizontal,
                    onDragStarted = { travel = 0f },
                    onDragStopped = {
                        if (kotlin.math.abs(travel) >= threshold) {
                            latestTabs.getOrNull(latestIndex + if (travel < 0) 1 else -1)?.let { picked = it.info.forumTopicId }
                        }
                    })) {
                androidx.compose.runtime.key(current) { ChatScreen(graph, chatId, navigator, current, forumTab = tabs[index]) }
            }
        }
        return
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { com.pixelgram.android.ui.components.MarqueeText(chat?.title.orEmpty(), Modifier.clickable { navigator.open(ProfileKey(0, chatId)) }) },
                navigationIcon = { IconButton(onClick = navigator::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) } },
                actions = {
                    if (canManage || chat?.permissions?.canCreateTopics == true) {
                        IconButton(onClick = { creating = true }) { Icon(Icons.Rounded.Add, stringResource(R.string.new_topic)) }
                    }
                    IconButton(onClick = { navigator.open(ProfileKey(0, chatId)) }, shape = androidx.compose.ui.graphics.RectangleShape) {
                        val photo = chat?.photo?.small?.id ?: 0
                        Avatar(chat?.title.orEmpty(), chatId, snapshot.files[photo], chat?.photo?.minithumbnail?.data, 36.dp,
                            onNeedFile = { if (photo != 0) graph.store.requestFileAsync(photo) },
                            kind = com.pixelgram.android.td.ChatKind.Forum, official = graph.store.isOfficial(chatId))
                    }
                },
            )
        },
    ) { padding ->
        val list = topics
        if (list == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { LoadingIndicator() }
            return@Scaffold
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 4.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            itemsIndexed(list, key = { _, it -> it.info.forumTopicId }) { index, topic ->
                SegmentedListItem(
                    onClick = { navigator.open(ChatKey(chatId, topic.info.forumTopicId)) },
                    shapes = ListItemDefaults.segmentedShapes(index, list.size),
                    colors = com.pixelgram.android.ui.components.segmentedColors(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    leadingContent = {
                        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                            val icon = topic.info.icon
                            when {
                                icon.customEmojiId != 0L -> com.pixelgram.android.ui.components.CustomEmojiView(icon.customEmojiId, "", size = 36.dp)
                                topic.info.isGeneral -> Icon(Icons.Rounded.Tag, null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                else -> {
                                    val tint = androidx.compose.ui.graphics.Color(0xFF000000.toInt() or icon.color)
                                    Icon(Icons.Rounded.ChatBubble, null, Modifier.size(38.dp), tint = tint)
                                    Text(
                                        topic.info.name.trim().take(1).uppercase(),
                                        color = androidx.compose.ui.graphics.Color.White,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                        modifier = Modifier.padding(bottom = 3.dp),
                                    )
                                }
                            }
                            if (topic.info.isClosed) Box(
                                Modifier.align(Alignment.BottomEnd).size(18.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer).padding(2.dp),
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.Lock, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    },
                    supportingContent = topic.lastMessage?.let { msg ->
                        @Composable {
                            val last = msg
                        val senderUser = (last?.senderId as? TdApi.MessageSenderUser)?.userId
                        val senderChat = (last?.senderId as? TdApi.MessageSenderChat)?.chatId
                        val user = senderUser?.let { snapshot.users[it] }
                        if (senderUser != null && user == null) androidx.compose.runtime.LaunchedEffect(senderUser) { runCatching { graph.td.send(TdApi.GetUser(senderUser)) } }
                        val senderTitle = when {
                            last == null -> null
                            last.isOutgoing -> stringResource(R.string.preview_you)
                            user != null -> user.firstName
                            senderChat != null -> graph.store.chat(senderChat)?.title
                            else -> null
                        }
                        val (kind, text) = last?.let { contentPreview(it.content) } ?: (com.pixelgram.android.td.PreviewKind.Text to "")
                        val service = if (kind == com.pixelgram.android.td.PreviewKind.Service) serviceLabel(msg.content, senderUser ?: senderChat ?: 0L, senderTitle.orEmpty()) else null
                        val label = service ?: if (kind == com.pixelgram.android.td.PreviewKind.Text || text.isNotBlank()) text else contentPreviewLabelFor(kind)
                        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (senderTitle != null && service == null) {
                                val id = senderUser ?: senderChat ?: 0L
                                val photoId = user?.photoFileId ?: senderChat?.let { graph.store.chat(it)?.photo?.small?.id } ?: 0
                                if (last?.isOutgoing != true) Avatar(senderTitle, id, user?.localPhoto ?: snapshot.files[photoId], user?.minithumb, 18.dp, onNeedFile = { if (photoId != 0) graph.store.requestFileAsync(photoId) })
                                Text(
                                    senderTitle,
                                    color = user?.let { com.pixelgram.android.td.AccentColors.colors(it.accentColorId, com.pixelgram.android.ui.theme.LocalDarkTheme.current).first() } ?: MaterialTheme.colorScheme.primary,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                                Text(":", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(label.replace('\n', ' '), maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        }
                    },
                    trailingContent = {
                        androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            topic.lastMessage?.let { Text(chatListTime(it.date), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                com.pixelgram.android.feature.chats.ActivityBadges(topic.unreadMentionCount, topic.unreadReactionCount, topic.notificationSettings.muteFor > 0)
                                if (topic.unreadCount > 0) Badge(
                                    containerColor = if (topic.notificationSettings.muteFor > 0) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary,
                                    contentColor = if (topic.notificationSettings.muteFor > 0) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onPrimary,
                                ) { com.pixelgram.android.ui.components.AnimatedCounter(topic.unreadCount, androidx.compose.material3.LocalTextStyle.current, format = { n -> com.pixelgram.android.ui.theme.countLabel(n, com.pixelgram.android.ui.theme.LocalAppearance.current.exactNumbers) }) }
                                else if (topic.isPinned && topic.unreadMentionCount == 0 && topic.unreadReactionCount == 0) Icon(Icons.Rounded.PushPin, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.outline)
                            }
                        }
                    },
                ) {
                    com.pixelgram.android.ui.components.MarqueeText(topic.info.name, scroll = com.pixelgram.android.ui.theme.LocalAppearance.current.scrollChatTitles,)
                }
            }
        }
    }
}

@Composable
private fun contentPreviewLabelFor(kind: com.pixelgram.android.td.PreviewKind): String = when (kind) {
    com.pixelgram.android.td.PreviewKind.Photo -> stringResource(R.string.preview_photo)
    com.pixelgram.android.td.PreviewKind.Video -> stringResource(R.string.preview_video)
    com.pixelgram.android.td.PreviewKind.Gif -> stringResource(R.string.preview_gif)
    com.pixelgram.android.td.PreviewKind.Sticker -> stringResource(R.string.preview_sticker)
    com.pixelgram.android.td.PreviewKind.Voice -> stringResource(R.string.preview_voice)
    com.pixelgram.android.td.PreviewKind.VideoNote -> stringResource(R.string.preview_video_note)
    com.pixelgram.android.td.PreviewKind.Audio -> stringResource(R.string.preview_audio)
    com.pixelgram.android.td.PreviewKind.File -> stringResource(R.string.preview_file)
    com.pixelgram.android.td.PreviewKind.Poll -> stringResource(R.string.preview_poll)
    com.pixelgram.android.td.PreviewKind.Location -> stringResource(R.string.preview_location)
    com.pixelgram.android.td.PreviewKind.Contact -> stringResource(R.string.preview_contact)
    else -> stringResource(R.string.preview_service)
}
