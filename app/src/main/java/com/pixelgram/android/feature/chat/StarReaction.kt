package com.pixelgram.android.feature.chat

import androidx.compose.material3.Button
import com.pixelgram.android.R
import com.pixelgram.android.AppGraph
import androidx.compose.ui.res.stringResource
import org.drinkless.tdlib.TdApi
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val starSending = Mutex()

internal suspend fun sendStarReaction(td: com.pixelgram.android.td.TdClient, chatId: Long, messageId: Long, count: Long, type: TdApi.PaidReactionType?) = starSending.withLock {
    require(count in 1L..10000L)
    val available = td.send(TdApi.GetMessageAvailableReactions(chatId, messageId, 5))
    check(PaidStar in available.keysFor(true))
    var committed = false
    try {
        td.send(TdApi.AddPendingPaidMessageReaction(chatId, messageId, count, type))
        td.send(TdApi.CommitPendingPaidMessageReactions(chatId, messageId)).also { committed = true }
    } finally {
        if (!committed) kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            runCatching { td.send(TdApi.RemovePendingPaidMessageReactions(chatId, messageId)) }
        }
    }
}

internal const val PaidStar = "paid:star"
internal const val ChooseStars = "paid:choose"

@Composable
internal fun StarChip(count: Int?, pick: (String) -> Unit) {
    Surface(shape = CircleShape, color = if (count == null) androidx.compose.ui.graphics.Color.Transparent else MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.combinedClickable(onClick = { pick(PaidStar) }, onLongClick = { pick(ChooseStars) })
            .then(if (count == null) Modifier.size(48.dp) else Modifier.padding(horizontal = 8.dp, vertical = 4.dp)),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            StarMark(Modifier.size(if (count == null) 24.dp else 20.dp))
            if (count != null) Text(count.toString(), Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun StarMark(modifier: Modifier) {
    Image(androidx.compose.ui.res.painterResource(R.drawable.tg_star_small), stringResource(R.string.reaction_star), modifier)
}

@Composable
internal fun StarWave(version: Int) {
    if (version == 0) return
    val progress = remember(version) { Animatable(0f) }
    LaunchedEffect(version) { progress.animateTo(1f, tween(780)) }
    if (progress.value < 1f) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(160.dp).graphicsLayer {
            scaleX = 0.2f + progress.value * 12f
            scaleY = scaleX
            alpha = (1f - progress.value) * 0.24f
        }) {}
        StarMark(Modifier.size(86.dp).graphicsLayer {
            scaleX = 0.6f + progress.value
            scaleY = scaleX
            rotationZ = 40f * (progress.value - 0.5f)
            alpha = 1f - progress.value * progress.value
        })
    }
}

internal data class StarLeader(val sender: TdApi.MessageSender?, val stars: Long, val mine: Boolean, val anonymous: Boolean)

internal fun starLeaders(reactors: List<TdApi.PaidReactor>, sender: TdApi.MessageSender, count: Long, show: Boolean): List<StarLeader> {
    val previous = reactors.firstOrNull { it.isMe }?.starCount ?: 0L
    val others = reactors.filterNot { it.isMe }.map { StarLeader(it.senderId, it.starCount, false, it.isAnonymous) }
    return (others + StarLeader(sender, previous + count, true, !show)).sortedByDescending { it.stars }.take(3)
}

@OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
@Composable
internal fun StarDialog(graph: AppGraph, chatId: Long, messageId: Long, close: () -> Unit, send: (Long, TdApi.PaidReactionType) -> Unit) {
    val title = stringResource(R.string.reaction_star)
    val anonymous = stringResource(R.string.reaction_anon)
    val me = graph.store.snapshot.collectAsState().value.meId
    val self = remember(me) { TdApi.MessageSenderUser(me) }
    var reactors by remember { mutableStateOf(emptyList<TdApi.PaidReactor>()) }
    var channels by remember { mutableStateOf(emptyList<TdApi.MessageSenderChat>()) }
    var sender by remember(self) { mutableStateOf<TdApi.MessageSender>(self) }
    var expanded by remember { mutableStateOf(false) }
    var amount by remember { mutableIntStateOf(1) }
    var show by remember { mutableStateOf(true) }
    var allowed by remember { mutableStateOf(false) }
    var limit by remember { mutableIntStateOf(10000) }
    LaunchedEffect(chatId, messageId) {
        val available = runCatching { graph.td.send(TdApi.GetMessageAvailableReactions(chatId, messageId, 5)) }.getOrNull()
        val maximum = runCatching { graph.td.send(TdApi.GetOption("paid_reaction_star_count_max")) as? TdApi.OptionValueInteger }.getOrNull()?.value
        limit = maximum?.coerceIn(1L, 10000L)?.toInt() ?: 10000
        reactors = runCatching { graph.td.send(TdApi.GetMessage(chatId, messageId)).interactionInfo?.reactions?.paidReactors?.toList().orEmpty() }.getOrDefault(emptyList())
        reactors.firstOrNull { it.isMe }?.let { own ->
            show = !own.isAnonymous
            sender = own.senderId ?: self
        }
        channels = runCatching { graph.td.send(TdApi.GetChatAvailablePaidMessageReactionSenders(chatId)).senders.filterIsInstance<TdApi.MessageSenderChat>() }.getOrDefault(emptyList())
        allowed = available?.keysFor(true)?.contains(PaidStar) == true
    }
    fun label(id: TdApi.MessageSender?): String = when (id) {
        is TdApi.MessageSenderUser -> graph.store.snapshot.value.users[id.userId]?.name
        is TdApi.MessageSenderChat -> graph.store.chat(id.chatId)?.title
        else -> null
    } ?: anonymous
    @Composable fun face(id: TdApi.MessageSender?, hidden: Boolean, large: Boolean) {
        val size = if (large) 44.dp else 28.dp
        if (hidden || id == null) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(size)) {
                Image(androidx.compose.ui.res.painterResource(R.drawable.tg_anonymous), anonymous, Modifier.padding(5.dp))
            }
        } else {
            val snapshot by graph.store.snapshot.collectAsState()
            val user = (id as? TdApi.MessageSenderUser)?.let { snapshot.users[it.userId] }
            val chat = (id as? TdApi.MessageSenderChat)?.let { graph.store.chat(it.chatId) }
            val file = user?.photoFileId ?: chat?.photo?.small?.id
            com.pixelgram.android.ui.components.Avatar(label(id), chat?.id ?: (id as? TdApi.MessageSenderUser)?.userId ?: 0, file?.let(snapshot.files::get), user?.minithumb ?: chat?.photo?.minithumbnail?.data, size, onNeedFile = { file?.let(graph.store::requestFileAsync) })
        }
    }
    AlertDialog(onDismissRequest = close, title = {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(title, Modifier.padding(horizontal = 52.dp), style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Box(Modifier.align(Alignment.CenterStart)) {
                Surface(onClick = { expanded = true }, enabled = channels.isNotEmpty(), shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        face(sender, false, false)
                        if (channels.isNotEmpty()) Icon(Icons.Rounded.ExpandMore, null, Modifier.size(16.dp))
                    }
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    (listOf<TdApi.MessageSender>(self) + channels).forEach { option ->
                        DropdownMenuItem(text = { Text(label(option)) }, leadingIcon = { face(option, false, false) },
                            onClick = { sender = option; expanded = false; show = true })
                    }
                }
            }
        }
    }, text = {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StarMark(Modifier.size(28.dp))
                Text(amount.toString(), style = MaterialTheme.typography.headlineMedium)
            }
            Slider(value = amount.toFloat(), onValueChange = { amount = it.roundToInt().coerceIn(1, limit) }, valueRange = 1f..maxOf(2, limit).toFloat(), enabled = allowed && limit > 1)
            BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                val leaders = starLeaders(reactors, sender, amount.toLong(), show)
                val leaderWidth = maxWidth / maxOf(1, leaders.size)
                LazyRow(userScrollEnabled = false) {
                    itemsIndexed(leaders, key = { index, leader -> if (leader.mine) "mine" else when (val id = leader.sender) {
                        is TdApi.MessageSenderUser -> "user:${id.userId}"
                        is TdApi.MessageSenderChat -> "chat:${id.chatId}"
                        else -> "anonymous:$index"
                    } }) { _, leader ->
                            Column(Modifier.width(leaderWidth).animateItem(), horizontalAlignment = Alignment.CenterHorizontally) {
                                face(leader.sender, leader.anonymous, true)
                                Text(if (leader.anonymous) anonymous else label(leader.sender), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    StarMark(Modifier.size(16.dp))
                                    Text(leader.stars.toString(), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(show, { show = it })
                Text(stringResource(R.string.reaction_top))
            }
        }
    }, confirmButton = {
        Button(modifier = Modifier.fillMaxWidth(), enabled = allowed, onClick = {
            val channel = sender as? TdApi.MessageSenderChat
            val type = when {
                !show -> TdApi.PaidReactionTypeAnonymous()
                channel != null -> TdApi.PaidReactionTypeChat(channel.chatId)
                else -> TdApi.PaidReactionTypeRegular()
            }
            close()
            send(amount.toLong(), type)
        }) {
            Text(stringResource(R.string.action_send))
            StarMark(Modifier.padding(horizontal = 6.dp).size(20.dp))
            Text(amount.toString())
        }
    })
}
