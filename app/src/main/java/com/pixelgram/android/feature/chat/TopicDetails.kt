package com.pixelgram.android.feature.chat

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.feature.profile.TopicMedia
import com.pixelgram.android.nav.Navigator
import com.pixelgram.android.nav.ProfileKey
import com.pixelgram.android.ui.components.CustomEmojiView
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

@Composable
internal fun NewTopic(graph: AppGraph, chatId: Long, close: () -> Unit, open: (Int) -> Unit) {
    var name by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val snapshot by graph.store.snapshot.collectAsState()
    val premium = snapshot.users[snapshot.meId]?.premium == true
    val icons by produceState(emptyList<String>(), graph) {
        value = runCatching { graph.td.send(TdApi.GetForumTopicDefaultIcons()).stickers.customKeys() }.getOrDefault(emptyList())
    }
    val allowed = selected.isEmpty() || premium || selected in icons
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(R.string.new_topic)) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it.take(128) }, enabled = !busy, singleLine = true,
                label = { Text(stringResource(R.string.topic_title)) }, trailingIcon = {
                    if (selected.isNotEmpty()) ReactionGlyph(selected, 28.dp)
                })
            Text(stringResource(R.string.topic_icon), style = MaterialTheme.typography.labelLarge)
            EmojiChoices(icons, premium, setOf(selected)) { selected = if (selected == it) "" else it }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        Button(enabled = allowed && name.isNotBlank() && !busy, onClick = {
            busy = true
            val icon = TdApi.ForumTopicIcon(0x6FB9F0, selected.removePrefix("ce:").toLongOrNull() ?: 0L)
            scope.launch {
                runCatching { graph.td.send(TdApi.CreateForumTopic(chatId, name.trim(), false, icon)) }
                    .onSuccess { open(it.forumTopicId) }.onFailure { error = it.message }
                busy = false
            }
        }) { Text(stringResource(R.string.topic_create)) }
    }, dismissButton = { OutlinedButton(onClick = close) { Text(stringResource(R.string.action_cancel)) } })
}

@Composable
internal fun TopicIcon(info: TdApi.ForumTopicInfo, size: Dp) {
    val emoji = info.icon?.customEmojiId ?: 0L
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        when {
            info.isGeneral -> Icon(Icons.Rounded.Tag, null, Modifier.fillMaxSize())
            emoji != 0L -> CustomEmojiView(emoji, "", size = size)
            else -> {
                Icon(Icons.Rounded.ChatBubble, null, Modifier.fillMaxSize(), tint = Color(0xFF000000.toInt() or (info.icon?.color ?: 0x6FB9F0)))
                Text(info.name.trim().take(1).uppercase(), color = Color.White, modifier = Modifier.padding(bottom = size / 10))
            }
        }
    }
}

@Composable
internal fun TopicGreeting(info: TdApi.ForumTopicInfo, modifier: Modifier) {
    Card(modifier, shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TopicIcon(info, 64.dp)
            Text(stringResource(R.string.topic_started), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.topic_start_hint))
        }
    }
}

internal suspend fun topicCount(graph: AppGraph, chatId: Long, topicId: Int): Int? {
    val result = graph.td.send(TdApi.SearchChatMessages(chatId, TdApi.MessageTopicForum(topicId), "", null, 0, 0, 1, TdApi.SearchMessagesFilterEmpty()))
    return result.totalCount.takeIf { it >= 0 }
}

@Composable
internal fun topicLabel(count: Int?): String = when (count) {
    null -> "…"
    0 -> stringResource(R.string.topic_no_messages)
    else -> pluralStringResource(R.plurals.topic_messages, count, count)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TopicProfile(graph: AppGraph, navigator: Navigator, chatId: Long, topicId: Int) {
    val info by produceState<TdApi.ForumTopicInfo?>(null, chatId, topicId) {
        value = runCatching { graph.td.send(TdApi.GetForumTopic(chatId, topicId)).info }.getOrNull()
    }
    val link by produceState("", chatId, topicId) {
        value = runCatching { graph.td.send(TdApi.GetForumTopicLink(chatId, topicId)).link }.getOrDefault("")
    }
    val count by produceState<Int?>(null, chatId, topicId) {
        value = runCatching { topicCount(graph, chatId, topicId) }.getOrNull()
    }
    Scaffold(topBar = {
        TopAppBar(title = {}, navigationIcon = {
            IconButton(onClick = navigator::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
        }, actions = {
            if (com.pixelgram.android.ui.theme.LocalAppearance.current.forumTabs) {
                val chat = graph.store.chat(chatId)
                val snapshot by graph.store.snapshot.collectAsState()
                val photo = chat?.photo?.small?.id ?: 0
                IconButton(onClick = { navigator.open(ProfileKey(0L, chatId)) }) {
                    com.pixelgram.android.ui.components.Avatar(
                        chat?.title.orEmpty(), chatId, snapshot.files[photo], chat?.photo?.minithumbnail?.data, 36.dp,
                        onNeedFile = { if (photo != 0) graph.store.requestFileAsync(photo) },
                        kind = com.pixelgram.android.td.ChatKind.Forum, official = graph.store.isOfficial(chatId),
                    )
                }
            }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            info?.let {
                TopicIcon(it, 88.dp)
                Text(it.name, style = MaterialTheme.typography.headlineSmall)
            }
            Text(topicLabel(count), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (link.isNotBlank()) {
                val clipboard = LocalClipboardManager.current
                TextButton(onClick = { clipboard.setText(AnnotatedString(link)) }) {
                    Text(link, Modifier.weight(1f, fill = false))
                    Icon(Icons.Rounded.ContentCopy, stringResource(R.string.action_copy), Modifier.padding(start = 8.dp))
                }
            }
            TopicMedia(graph, navigator, chatId, topicId)
        }
    }
}
