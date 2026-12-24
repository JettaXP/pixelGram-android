package com.pixelgram.android.feature.chat

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixelgram.android.LocalGraph
import com.pixelgram.android.R
import com.pixelgram.android.feature.chats.ConfirmChatAction
import com.pixelgram.android.ui.components.Avatar
import com.pixelgram.android.ui.components.Notice
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import java.text.DateFormat
import java.util.Date

internal val LocalPollController = staticCompositionLocalOf<ChatController?> { null }

internal fun UiMessage.pollOptionText(id: String): String = if (id.isBlank()) "" else
    (content as? TdApi.MessagePoll)?.poll?.options?.firstOrNull { it.id == id }?.text?.text.orEmpty()

private fun pollTime(seconds: Int) = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(seconds * 1000L))

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PollView(message: UiMessage, data: TdApi.MessagePoll, color: Color, files: Map<Int, String>, need: (Int) -> Unit, vote: (IntArray) -> Unit) {
    val poll = data.poll
    val quiz = poll.type as? TdApi.PollTypeQuiz
    val order = poll.optionOrder?.toList().orEmpty().ifEmpty { poll.options.indices.toList() }
    val chosen = poll.options.indices.filter { poll.options[it].isChosen }.toSet()
    var picked by remember(poll.id, chosen, poll.options.map { it.id }) { mutableStateOf(chosen) }
    var optionId by remember(poll.id) { mutableStateOf<String?>(null) }
    var results by remember(poll.id) { mutableStateOf(false) }
    var adding by remember(poll.id) { mutableStateOf(false) }
    val canVote = !poll.isClosed && poll.voteRestrictionReason == null && (chosen.isEmpty() || poll.allowsRevoting) && poll.options.none { it.isBeingChosen }
    Column(Modifier.widthIn(max = 312.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(poll.question.text, style = MaterialTheme.typography.titleMedium, color = color)
        Text(stringResource(when {
            poll.isClosed -> R.string.content_poll_closed
            quiz != null -> R.string.content_quiz
            poll.isAnonymous -> R.string.content_poll_anonymous
            else -> R.string.content_poll_public
        }), style = MaterialTheme.typography.labelMedium, color = color.copy(alpha = 0.75f))
        data.description?.text?.takeIf { it.isNotBlank() }?.let { Text(it, color = color) }
        PollMedia(message, data.media, files, need, color)
        order.forEach { index ->
            val option = poll.options.getOrNull(index) ?: return@forEach
            val selected = index in picked
            key(option.id, index) {
                Column(Modifier.fillMaxWidth().combinedClickable(onLongClick = { optionId = option.id }, onClick = {
                    when {
                        !canVote -> optionId = option.id
                        poll.allowsMultipleAnswers -> picked = if (selected) picked - index else picked + index
                        option.isChosen -> optionId = option.id
                        else -> vote(intArrayOf(index))
                    }
                }).padding(vertical = 6.dp)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (poll.canSeeResults) Text("${option.votePercentage}%", Modifier.widthIn(min = 42.dp), style = MaterialTheme.typography.labelLarge, color = color)
                        if (!poll.canSeeResults && (canVote || chosen.isNotEmpty())) {
                            if (poll.allowsMultipleAnswers) Checkbox(selected, null, enabled = canVote || selected)
                            else RadioButton(selected, null, enabled = canVote || selected)
                        }
                        if (poll.canSeeResults && selected) Icon(Icons.Rounded.CheckCircle, stringResource(R.string.action_select), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(option.text.text, Modifier.weight(1f), color = color, style = MaterialTheme.typography.bodyLarge)
                        if (quiz != null && index in quiz.correctOptionIds) Icon(Icons.Rounded.Check, stringResource(R.string.poll_correct), tint = color)
                    }
                    PollMedia(message, option.media, files, need, color)
                    if (poll.canSeeResults) LinearWavyProgressIndicator(
                        progress = { option.votePercentage / 100f },
                        modifier = Modifier.padding(start = 50.dp).fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = color.copy(alpha = 0.12f),
                        amplitude = { if (option.votePercentage == 100) 0f else 1f },
                        wavelength = 16.dp, waveSpeed = 0.dp, stopSize = 0.dp,
                    )
                }
            }
        }
        quiz?.explanation?.text?.takeIf { it.isNotBlank() }?.let { Text(it, color = color) }
        PollMedia(message, quiz?.explanationMedia, files, need, color)
        if (!poll.isClosed && poll.closeDate > 0) Text(stringResource(R.string.poll_ends, pollTime(poll.closeDate)), style = MaterialTheme.typography.labelSmall, color = color)
        val count = pluralStringResource(R.plurals.content_poll_votes, poll.totalVoterCount, poll.totalVoterCount)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (poll.canGetVoters && poll.canSeeResults && poll.totalVoterCount > 0) {
                TextButton({ results = true }, Modifier.weight(1f)) { Text(count) }
            } else Text(count, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = color)
            if (canVote && chosen.isNotEmpty()) IconButton({ vote(intArrayOf()) }) {
                Icon(Icons.Rounded.RemoveCircleOutline, stringResource(R.string.poll_withdraw))
            }
            if (data.canAddOption && !poll.isClosed) IconButton({ adding = true }) {
                Icon(Icons.Rounded.Add, stringResource(R.string.poll_add))
            }
            if (canVote && poll.allowsMultipleAnswers && picked.isNotEmpty() && picked != chosen) {
                FilledIconButton({ vote(picked.sorted().toIntArray()) }) { Icon(Icons.Rounded.Check, stringResource(R.string.content_poll_vote)) }
            }
        }
    }
    if (results) AlertDialog(
        onDismissRequest = { results = false },
        title = { Text(poll.question.text, maxLines = 3, overflow = TextOverflow.Ellipsis) },
        text = {
            LazyColumn {
                items(order) { index ->
                    val option = poll.options.getOrNull(index) ?: return@items
                    TextButton(
                        onClick = { results = false; optionId = option.id },
                        enabled = option.voterCount > 0,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(option.text.text, Modifier.weight(1f))
                        Text(option.voterCount.toString())
                    }
                }
            }
        },
        confirmButton = { Button({ results = false }) { Text(stringResource(R.string.action_close)) } },
    )
    if (adding) AddAnswer(message) { adding = false }
    val index = if (optionId.isNullOrEmpty()) -1 else poll.options.indexOfFirst { it.id == optionId }
    if (index >= 0) key(optionId) { OptionDetails(message, poll, index) { optionId = null } }
}

@Composable
private fun PollMedia(message: UiMessage, media: TdApi.PollMedia?, files: Map<Int, String>, need: (Int) -> Unit, color: Color) {
    when (media) {
        is TdApi.PollMediaPhoto -> {
            val photo = message.withPhoto(media.photo, false) ?: return
            var viewing by remember { mutableStateOf(false) }
            PhotoGrid(listOf(photo), files, need, { _, _ -> viewing = true })
            if (viewing) PhotoViewer(listOf(photo), 0, files, need) { viewing = false }
        }
        is TdApi.PollMediaVideo -> VideoBubble(message.copy(content = TdApi.MessageVideo(media.video, media.alternativeVideos, media.storyboards, media.cover, media.startTimestamp, "".pollText(), false, false, false)), media.video, files, need)
        is TdApi.PollMediaAnimation -> GifView(media.animation, files, need)
        is TdApi.PollMediaSticker -> StickerView(media.sticker, files, need, Modifier.size(112.dp))
        is TdApi.PollMediaLink -> {
            val handler = LocalUriHandler.current
            TextButton({ handler.openUri(media.url) }) { Text(media.url) }
        }
        is TdApi.PollMediaDocument -> DocumentRow(media.document, color)
        is TdApi.PollMediaAudio -> Text(media.audio.title.ifBlank { media.audio.fileName }, color = color)
        is TdApi.PollMediaVenue -> Text(media.venue.address, color = color)
        is TdApi.PollMediaLocation -> Text("${media.location.latitude}, ${media.location.longitude}", color = color)
    }
}

@Composable
private fun AddAnswer(message: UiMessage, close: () -> Unit) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var media by remember { mutableStateOf<TdApi.InputPollMedia?>(null) }
    var sending by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val error = stringResource(R.string.pg_error)
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(R.string.poll_add)) }, text = {
        OutlinedTextField(text, { text = it.take(100) }, trailingIcon = { PollAttachment(media, busy, { busy = it }) { media = it } })
    }, confirmButton = {
        Button(enabled = !busy && !sending && text.isNotBlank(), onClick = {
            sending = true
            scope.launch {
                runCatching { graph.td.send(TdApi.AddPollOption(message.chatId, message.id, TdApi.InputPollOption(text.pollText(), media))) }
                    .onSuccess { close() }.onFailure { sending = false; Notice.show(error) }
            }
        }) { Text(stringResource(R.string.poll_add)) }
    }, dismissButton = { OutlinedButton(close) { Text(stringResource(R.string.action_cancel)) } })
}

@Composable
private fun OptionDetails(message: UiMessage, poll: TdApi.Poll, index: Int, close: () -> Unit) {
    val graph = LocalGraph.current
    val controller = LocalPollController.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val option = poll.options[index]
    val error = stringResource(R.string.pg_error)
    val properties by produceState<TdApi.PollOptionProperties?>(null, message.id, option.id) {
        value = runCatching { graph.td.send(TdApi.GetPollOptionProperties(message.chatId, message.id, option.id)) }.getOrNull()
    }
    var deleting by remember { mutableStateOf(false) }
    val showVoters = poll.canGetVoters && poll.canSeeResults && option.voterCount > 0
    var voters by remember(option.voterCount) { mutableStateOf(listOf<TdApi.PollVoter>()) }
    var offset by remember(option.voterCount) { mutableIntStateOf(0) }
    var more by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(index, offset, option.voterCount, showVoters) {
        if (!showVoters) return@LaunchedEffect
        loading = true
        try {
            val page = graph.td.send(TdApi.GetPollVoters(message.chatId, message.id, index, offset, 50))
            voters = voters.take(offset) + page.voters
            more = page.voters.isNotEmpty() && voters.size < page.totalCount
        } catch (e: com.pixelgram.android.td.TdException) { Notice.show(error) }
        finally { loading = false }
    }
    AlertDialog(onDismissRequest = close, title = { Text(option.text.text, maxLines = 3, overflow = TextOverflow.Ellipsis) }, text = {
        LazyColumn(Modifier.fillMaxWidth()) {
            item {
                Text(stringResource(R.string.poll_author), style = MaterialTheme.typography.labelLarge)
                val original = if (message.senderId > 0) TdApi.MessageSenderUser(message.senderId) else TdApi.MessageSenderChat(message.senderId)
                PollPerson(option.author ?: original, option.additionDate.takeIf { it > 0 } ?: message.date)
                if (properties?.canBeReplied == true && controller != null && controller.state.value.canSend) TextButton({
                    controller.reply(message.copy(pollOptionId = option.id, text = option.text.text, entities = option.text.entities.toList()))
                    close()
                }) { Text(stringResource(R.string.action_reply)) }
                if (properties?.canGetLink == true) TextButton({ scope.launch {
                    runCatching {
                        val link = graph.td.send(TdApi.GetMessageLink(message.chatId, message.id, 0, 0, option.id, false, message.topicId != 0)).link
                        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, link))
                    }.onSuccess { close() }.onFailure { Notice.show(error) }
                } }) { Text(stringResource(R.string.action_copy_link)) }
                if (properties?.canBeDeleted == true) TextButton({ deleting = true }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
                if (showVoters) Text(stringResource(R.string.poll_voters), style = MaterialTheme.typography.labelLarge)
            }
            if (showVoters) {
                items(voters) { PollPerson(it.voterId, it.date) }
                if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                else if (more) item { TextButton({ offset = voters.size }) { Text(stringResource(R.string.search_show_more)) } }
            }
        }
    }, confirmButton = { Button(close) { Text(stringResource(R.string.action_close)) } })
    if (deleting) ConfirmChatAction(R.string.action_delete, option.text.text, { deleting = false }) {
        scope.launch {
            runCatching { graph.td.send(TdApi.DeletePollOption(message.chatId, message.id, option.id)) }
                .onSuccess { close() }.onFailure { Notice.show(error) }
        }
    }
}

@Composable
private fun PollPerson(sender: TdApi.MessageSender, date: Int) {
    val graph = LocalGraph.current
    val snapshot by graph.store.snapshot.collectAsState()
    val id = when (sender) {
        is TdApi.MessageSenderUser -> sender.userId
        is TdApi.MessageSenderChat -> sender.chatId
        else -> return
    }
    val user = snapshot.users[id]
    val chat = graph.store.chat(id)
    val name = user?.name ?: chat?.title ?: id.toString()
    val file = user?.photoFileId ?: chat?.photo?.small?.id
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(name, id, user?.localPhoto ?: snapshot.files[file], user?.minithumb ?: chat?.photo?.minithumbnail?.data, 40.dp, onNeedFile = { file?.let(graph.store::requestFileAsync) })
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (date > 0) Text(pollTime(date), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
