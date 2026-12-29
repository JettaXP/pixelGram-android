package com.pixelgram.android.feature.chats

import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.conflate
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.DpSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.pixelgram.android.ui.components.Icon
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
    LaunchedEffect(row.id) { graph.store.ensureChatCommunity(row.id) }
    val topics = forumTopics(graph, row.id)
    val preview = row.preview
    val topic = topics?.firstOrNull { it.info.forumTopicId == preview?.topicId }
    val jump = topic != null && preview != null && !selecting && !row.outgoing && row.unread > 0 &&
        topic.unreadCount > 0 && preview.messageId > topic.lastReadInboxMessageId
    ChatListItem(
        row, index, count,
        onClick = { if (selecting) toggle() else navigator.open(ForumKey(row.id)) },
        onNeedPhoto = onNeedPhoto,
        modifier = modifier,
        onLongClick = toggle,
        selected = selected,
    ) {
        if (preview == null) return@ChatListItem
        val highlight = if (jump) Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
            .combinedClickable(onLongClick = toggle, onClick = {
                navigator.openAll(listOf(ForumKey(row.id), ChatKey(row.id, preview.topicId)))
                PendingNav.jump = row.id to preview.messageId
            })
            .padding(horizontal = 6.dp, vertical = 2.dp)
        else Modifier
        val config = LocalViewConfiguration.current
        val previewConfig = remember(config) {
            object : ViewConfiguration by config {
                override val minimumTouchTargetSize = DpSize(config.minimumTouchTargetSize.width, 36.dp)
            }
        }
        CompositionLocalProvider(LocalViewConfiguration provides previewConfig) {
            Row(highlight, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val service = com.pixelgram.android.feature.chat.serviceLabel(preview.service, preview.senderId, preview.sender.orEmpty())
                val sender = if (row.outgoing) stringResource(R.string.preview_you) else preview.sender.orEmpty()
                val body = service ?: preview.text.ifBlank { previewLabel(preview.kind).orEmpty() }.replace('\n', ' ')
                val label = listOfNotNull(topic?.info?.name, sender.takeIf { service == null && it.isNotBlank() }).joinToString(" · ")
                if (label.isNotBlank()) Text(
                    "$label:", modifier = Modifier.widthIn(max = 104.dp),
                    fontWeight = if (jump) FontWeight.SemiBold else FontWeight.Medium,
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                com.pixelgram.android.ui.components.OverlayEmojiText(
                    androidx.compose.ui.text.AnnotatedString(body),
                    com.pixelgram.android.ui.components.customEmojiSlots(preview.entities, body, clickable = false),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (jump) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
