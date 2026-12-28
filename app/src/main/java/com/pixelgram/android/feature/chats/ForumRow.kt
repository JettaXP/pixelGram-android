package com.pixelgram.android.feature.chats

import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.conflate
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.nav.ChatKey
import com.pixelgram.android.nav.ForumKey
import com.pixelgram.android.nav.Navigator
import com.pixelgram.android.nav.PendingNav
import com.pixelgram.android.td.ChatRow
import com.pixelgram.android.ui.components.Avatar
import com.pixelgram.android.ui.components.Icon
import com.pixelgram.android.ui.components.segmentPosition
import com.pixelgram.android.ui.components.segmentShape
import com.pixelgram.android.ui.theme.LocalAppearance
import com.pixelgram.android.ui.theme.countLabel
import com.pixelgram.android.util.messageTime
import org.drinkless.tdlib.TdApi

@Composable
internal fun forumTopics(graph: AppGraph, chatId: Long, revision: Int = 0): List<TdApi.ForumTopic>? {
    val topics by produceState<List<TdApi.ForumTopic>?>(null, graph, chatId, revision) {
        val readThrough = mutableMapOf<Int, Long>()
        var forumRead = 0L
        suspend fun refresh() {
            runCatching { graph.td.send(TdApi.GetForumTopics(chatId, "", 0, 0, 0, 100)).topics.toList() }
                .onSuccess { page ->
                    value = page.map { topic ->
                        val cursor = maxOf(forumRead, readThrough[topic.info.forumTopicId] ?: 0L, topic.lastReadInboxMessageId)
                        // A cached page can trail the read event. Never clear a newer message.
                        if (topic.unreadCount == 0 || cursor == 0L || (topic.lastMessage?.id ?: Long.MAX_VALUE) > cursor) topic
                        else with(topic) {
                            TdApi.ForumTopic(info, lastMessage, order, isPinned, 0, cursor,
                                lastReadOutboxMessageId, unreadMentionCount, unreadReactionCount, unreadPollVoteCount,
                                notificationSettings, draftMessage)
                        }
                    }
                }.onFailure { if (value == null) value = emptyList() }
        }
        val changes = graph.td.updates.onSubscription { refresh() }.filter { update ->
            when (update) {
                is TdApi.UpdateForumTopic -> update.chatId == chatId
                is TdApi.UpdateForumTopicInfo -> update.info.chatId == chatId
                is TdApi.UpdateNewMessage -> update.message.chatId == chatId
                is TdApi.UpdateChatReadInbox -> update.chatId == chatId
                is TdApi.UpdateDeleteMessages -> update.chatId == chatId
                else -> false
            }
        }.onEach { event ->
            when (event) {
                is TdApi.UpdateForumTopic -> readThrough[event.forumTopicId] = maxOf(
                    readThrough[event.forumTopicId] ?: 0L, event.lastReadInboxMessageId)
                is TdApi.UpdateChatReadInbox -> if (event.unreadCount == 0) {
                    forumRead = maxOf(forumRead, event.lastReadInboxMessageId)
                }
            }
        }
        kotlinx.coroutines.flow.merge(changes, graph.store.mentionRefreshes.filter { it == chatId })
            .conflate().collect {
                kotlinx.coroutines.delay(150)
                refresh()
            }
    }
    return topics
}

@Composable
fun ForumRow(graph: AppGraph, navigator: Navigator, row: ChatRow, index: Int, count: Int, selected: Boolean, selecting: Boolean, toggle: () -> Unit, onNeedPhoto: () -> Unit, modifier: Modifier = Modifier) {
    val snapshot by graph.store.snapshot.collectAsState()
    LaunchedEffect(row.id) { graph.store.ensureChatCommunity(row.id) }
    val topics = forumTopics(graph, row.id)
    val general = topics?.firstOrNull { it.info.isGeneral }
    val second = topics?.filterNot { it.info.isGeneral }?.maxByOrNull { it.lastMessage?.date ?: 0 }
    val preview = row.preview
    val senderUser = preview?.senderId?.takeIf { it != 0L && it != snapshot.meId }?.let { snapshot.users[it] }
    if (preview != null && preview.senderId != 0L && senderUser == null && !row.outgoing) LaunchedEffect(preview.senderId) {
        runCatching { graph.td.send(TdApi.GetUser(preview.senderId)) }
    }
    val container = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer
    val pillBackground = if (row.outgoing) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHighest
    Row(
        modifier
            .fillMaxWidth()
            .clip(segmentShape(segmentPosition(index, count)))
            .background(container)
            .combinedClickable(onLongClick = toggle, onClick = { if (selecting) toggle() else navigator.open(ForumKey(row.id)) })
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            Avatar(
                title = row.title,
                seed = row.id,
                path = row.photoPath,
                minithumb = row.minithumb,
                size = 48.dp,
                onNeedFile = onNeedPhoto,
                kind = row.kind,
                official = row.official,
            )
            val communityId = snapshot.chatCommunities[row.id] ?: row.communityId
            if (!selected && communityId != 0L) {
                CommunityArrow(communityId, snapshot.communities[communityId]?.name, Modifier.align(Alignment.BottomEnd))
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                com.pixelgram.android.ui.components.MarqueeText(
                    row.title,
                    scroll = com.pixelgram.android.ui.theme.LocalAppearance.current.scrollChatTitles,
                    fontWeight = if (row.unread > 0) FontWeight.SemiBold else FontWeight.Medium,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (row.muted) Icon(Icons.Rounded.VolumeOff, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.outline)
                Text(
                    messageTime(row.date, seconds = true),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 4.dp).fillMaxWidth(),
            ) {
                Row(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(pillBackground)
                        .combinedClickable(onLongClick = toggle, onClick = {
                    if (selecting) return@combinedClickable toggle()
                    val topicId = preview?.topicId ?: 0
                            if (topicId != 0) {
                                navigator.openAll(listOf(ForumKey(row.id), ChatKey(row.id, topicId)))
                                PendingNav.jump = row.id to preview!!.messageId
                            } else navigator.open(ForumKey(row.id))
                })
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val communityPhoto = snapshot.communities[row.communityId]?.photoFileId ?: 0
                    val communityPath = if (communityPhoto != 0) snapshot.files[communityPhoto] else null
                    if (communityPhoto != 0) LaunchedEffect(communityPhoto) { graph.store.requestFileAsync(communityPhoto) }
                    if (communityPath != null) {
                        coil.compose.AsyncImage(
                            model = java.io.File(communityPath),
                            contentDescription = null,
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.size(14.dp).clip(androidx.compose.foundation.shape.CircleShape),
                        )
                        Spacer(Modifier.width(4.dp))
                    } else {
                        Icon(Icons.Rounded.Tag, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        general?.info?.name.orEmpty(),
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    if (second != null) {
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.size(14.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFF000000.toInt() or (second.info.icon.color and 0xFFFFFF))), contentAlignment = Alignment.Center) {
                            Text(
                                second.info.name.trim().take(1).uppercase(),
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        Spacer(Modifier.width(3.dp))
                        Text(
                            second.info.name,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (preview != null) {
                        Spacer(Modifier.width(6.dp))
                        val you = stringResource(R.string.preview_you)
                        val service = com.pixelgram.android.feature.chat.serviceLabel(preview.service, preview.senderId, preview.sender.orEmpty())
                        val senderTitle = if (row.outgoing) you else (senderUser?.firstName ?: preview.sender.orEmpty())
                        if (service == null && !row.outgoing) {
                            Avatar(
                                title = senderTitle,
                                seed = preview.senderId,
                                path = senderUser?.localPhoto ?: snapshot.files[senderUser?.photoFileId ?: 0],
                                minithumb = senderUser?.minithumb,
                                size = 18.dp,
                                onNeedFile = { senderUser?.photoFileId?.takeIf { it != 0 }?.let(graph.store::requestFileAsync) },
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        if (service == null) Text("$senderTitle:", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                        Spacer(Modifier.width(4.dp))
                        val body = service ?: preview.text.ifBlank { previewLabel(preview.kind).orEmpty() }.replace('\n', ' ')
                        com.pixelgram.android.ui.components.OverlayEmojiText(
                            androidx.compose.ui.text.AnnotatedString(body),
                            com.pixelgram.android.ui.components.customEmojiSlots(preview.entities, body, clickable = false),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = true),
                        )
                        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.width(8.dp))
                ActivityBadges(row.mentions, row.unreadReactions, row.muted)
                if (row.unread > 0) {
                    TailedBadge(row.unread, row.muted)
                }
            }
        }
    }
}

@Composable
private fun TailedBadge(count: Int, muted: Boolean) {
    val container = if (muted) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary
    val content = if (muted) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onPrimary
    Box(
        Modifier
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(container)
            .padding(horizontal = 10.dp, vertical = 2.dp),
    ) {
        Text(
            countLabel(count, LocalAppearance.current.exactNumbers),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = content,
        )
    }
}
