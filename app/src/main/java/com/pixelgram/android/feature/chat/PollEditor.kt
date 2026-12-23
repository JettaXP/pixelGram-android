package com.pixelgram.android.feature.chat

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pixelgram.android.LocalGraph
import com.pixelgram.android.R
import com.pixelgram.android.feature.security.FullDialog
import com.pixelgram.android.ui.components.Notice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.io.File

internal fun String.pollText() = TdApi.FormattedText(trim(), emptyArray())

private fun pollMedia(file: File, video: Boolean): TdApi.InputPollMedia {
    val input = TdApi.InputFileLocal(file.path)
    if (!video) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        require(file.length() <= 10 * 1024 * 1024 && bounds.outWidth > 0 && bounds.outHeight > 0 && bounds.outWidth + bounds.outHeight <= 10000)
        return TdApi.InputPollMediaPhoto(TdApi.InputPhoto(input, null, null, intArrayOf(), bounds.outWidth, bounds.outHeight))
    }
    val reader = MediaMetadataRetriever()
    try {
        reader.setDataSource(file.path)
        fun number(key: Int) = reader.extractMetadata(key)?.toIntOrNull() ?: 0
        return TdApi.InputPollMediaVideo(TdApi.InputVideo(input, null, null, 0, intArrayOf(),
            number(MediaMetadataRetriever.METADATA_KEY_DURATION) / 1000, number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH),
            number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT), true))
    } finally { reader.release() }
}

@Composable
internal fun PollAttachment(media: TdApi.InputPollMedia?, busy: Boolean, onBusy: (Boolean) -> Unit, change: (TdApi.InputPollMedia?) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            onBusy(true)
            try {
                change(withContext(Dispatchers.IO) {
                    pollMedia(cacheAttachment(context, uri), context.contentResolver.getType(uri)?.startsWith("video/") == true)
                })
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Notice.show(context.getString(R.string.pg_error))
            } finally { onBusy(false) }
        }
    }
    IconButton(enabled = !busy, onClick = { if (media == null) pick.launch(arrayOf("image/*", "video/mp4")) else change(null) }) {
        when {
            busy -> CircularProgressIndicator(Modifier.size(20.dp))
            media != null -> Icon(Icons.Rounded.RemoveCircle, stringResource(R.string.action_remove), tint = MaterialTheme.colorScheme.primary)
            else -> Icon(Icons.Rounded.AddPhotoAlternate, stringResource(R.string.attach_gallery))
        }
    }
}

private class Answer {
    var busy by mutableStateOf(false)
    var text by mutableStateOf("")
    var media by mutableStateOf<TdApi.InputPollMedia?>(null)
    var correct by mutableStateOf(false)
}

@Composable
internal fun PollDialog(controller: ChatController, close: () -> Unit) {
    val graph = LocalGraph.current
    val ui by controller.state.collectAsState()
    var maxAnswers by remember { mutableIntStateOf(10) }
    var maxDuration by remember { mutableIntStateOf(600) }
    var maxDescription by remember { mutableIntStateOf(1024) }
    LaunchedEffect(graph) {
        suspend fun limit(name: String, fallback: Int) = runCatching {
            (graph.td.send(TdApi.GetOption(name)) as TdApi.OptionValueInteger).value.toInt().takeIf { it > 0 }
        }.getOrNull() ?: fallback
        maxAnswers = limit("poll_answer_count_max", maxAnswers)
        maxDuration = limit("poll_open_period_max", maxDuration)
        maxDescription = limit("message_caption_length_max", maxDescription)
    }
    var question by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var explanation by remember { mutableStateOf("") }
    var explanationMedia by remember { mutableStateOf<TdApi.InputPollMedia?>(null) }
    var explanationBusy by remember { mutableStateOf(false) }
    var media by remember { mutableStateOf<TdApi.InputPollMedia?>(null) }
    val answers = remember { mutableStateListOf(Answer(), Answer()) }
    var busy by remember { mutableStateOf(false) }
    var anonymous by remember { mutableStateOf(true) }
    var multiple by remember { mutableStateOf(false) }
    var quiz by remember { mutableStateOf(false) }
    var revote by remember { mutableStateOf(true) }
    var shuffle by remember { mutableStateOf(false) }
    var hide by remember { mutableStateOf(false) }
    var allowAdding by remember { mutableStateOf(false) }
    var duration by remember { mutableStateOf("") }
    val filled = answers.filter { it.text.isNotBlank() }
    val correct = filled.indices.filter { filled[it].correct }
    val validTime = duration.isBlank() || (duration.toIntOrNull() ?: 0) in 1..maxDuration
    val canSend = !busy && !explanationBusy && answers.none { it.busy } && validTime && question.isNotBlank() && filled.size in 2..maxAnswers && (!quiz || correct.isNotEmpty()) &&
        answers.none { it.text.isBlank() && it.media != null } && filled.distinctBy { it.text.trim() }.size == filled.size
    FullDialog(stringResource(R.string.attach_poll), close, predictive = true) {
        Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(question, { question = it.take(255) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.poll_question)) },
                    trailingIcon = { PollAttachment(media, busy, { busy = it }) { media = it } })
                OutlinedTextField(description, { description = it.take(maxDescription) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.new_chat_description)) })
                answers.forEachIndexed { index, answer -> key(answer) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (quiz) Checkbox(answer.correct, { checked ->
                            if (!multiple) answers.forEach { it.correct = false }
                            answer.correct = checked
                        })
                        OutlinedTextField(answer.text, { answer.text = it.take(100) }, Modifier.weight(1f), label = { Text(stringResource(R.string.poll_option, index + 1)) },
                            trailingIcon = { PollAttachment(answer.media, answer.busy, { answer.busy = it }) { answer.media = it } })
                        if (answers.size > 2) IconButton({ answers.remove(answer) }) { Icon(Icons.Rounded.Close, stringResource(R.string.action_remove)) }
                    }
                } }
                if (answers.size < maxAnswers) TextButton({ answers.add(Answer()) }) { Text(stringResource(R.string.poll_add)) }
                if (quiz) {
                    Text(stringResource(R.string.poll_correct), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(explanation, { if (it.count { ch -> ch == '\n' } <= 2) explanation = it.take(200) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.poll_explain)) },
                        trailingIcon = { PollAttachment(explanationMedia, explanationBusy, { explanationBusy = it }) { explanationMedia = it } })
                }
                HorizontalDivider()
                PollSwitch(R.string.poll_anonymous, anonymous || ui.channel, !ui.channel) { anonymous = it }
                PollSwitch(R.string.poll_multiple, multiple) { enabled ->
                    multiple = enabled
                    if (!enabled) answers.filter { it.correct }.drop(1).forEach { it.correct = false }
                }
                PollSwitch(R.string.content_quiz, quiz) { quiz = it; revote = !it }
                PollSwitch(R.string.poll_revote, revote) { revote = it }
                PollSwitch(R.string.poll_shuffle, shuffle) { shuffle = it }
                if (!ui.channel && !anonymous && !quiz) PollSwitch(R.string.poll_allow_add, allowAdding) { allowAdding = it }
                PollSwitch(R.string.poll_hide, hide) { hide = it }
                OutlinedTextField(duration, { duration = it.filter(Char::isDigit).take(9) }, Modifier.fillMaxWidth(), singleLine = true,
                    isError = !validTime, label = { Text(stringResource(R.string.poll_seconds, maxDuration)) },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
            }
            Button(enabled = canSend, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), onClick = {
                val type = if (quiz) TdApi.InputPollTypeQuiz(correct.toIntArray(), explanation.pollText(), explanationMedia)
                    else TdApi.InputPollTypeRegular(allowAdding && !anonymous && !ui.channel)
                controller.sendContent(TdApi.InputMessagePoll(question.pollText(), filled.map { TdApi.InputPollOption(it.text.pollText(), it.media) }.toTypedArray(),
                    description.pollText(), media, anonymous || ui.channel, multiple, revote, false, emptyArray(), shuffle, hide, type, duration.toIntOrNull() ?: 0, 0, false))
                close()
            }) { Text(stringResource(R.string.action_send)) }
        }
    }
}

@Composable
private fun PollSwitch(label: Int, checked: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(checked, change, enabled = enabled)
    }
}
