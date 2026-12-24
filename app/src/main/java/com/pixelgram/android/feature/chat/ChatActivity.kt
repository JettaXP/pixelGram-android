package com.pixelgram.android.feature.chat

import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.pixelgram.android.R
import com.pixelgram.android.td.StoreSnapshot
import kotlinx.coroutines.delay
import org.drinkless.tdlib.TdApi

internal fun StoreSnapshot.chatActivity(chatId: Long, topicId: Int, peerId: Long = 0L) = activities[chatId]?.lastOrNull {
    val sender = (it.senderId as? TdApi.MessageSenderUser)?.userId
    sender != meId && (peerId == 0L || sender == peerId) &&
        (topicId == 0 || (it.topicId as? TdApi.MessageTopicForum)?.forumTopicId == topicId)
}

@Composable
internal fun activityLabel(action: TdApi.ChatAction): String = when (action) {
    is TdApi.ChatActionRecordingVoiceNote -> stringResource(R.string.activity_voice_record)
    is TdApi.ChatActionRecordingVideoNote -> stringResource(R.string.activity_round_record)
    is TdApi.ChatActionRecordingVideo -> stringResource(R.string.activity_video_record)
    is TdApi.ChatActionUploadingVideoNote -> stringResource(R.string.activity_round)
    is TdApi.ChatActionUploadingVoiceNote -> stringResource(R.string.activity_voice)
    is TdApi.ChatActionUploadingVideo -> stringResource(R.string.activity_video)
    is TdApi.ChatActionUploadingPhoto -> stringResource(R.string.activity_photo)
    is TdApi.ChatActionUploadingDocument -> stringResource(R.string.activity_file)
    is TdApi.ChatActionChoosingSticker -> stringResource(R.string.activity_choosing)
    is TdApi.ChatActionChoosingLocation -> stringResource(R.string.activity_location)
    is TdApi.ChatActionChoosingContact -> stringResource(R.string.activity_contact)
    is TdApi.ChatActionWatchingAnimations -> stringResource(R.string.activity_watching, action.emoji)
    is TdApi.ChatActionStartPlayingGame -> stringResource(R.string.activity_game)
    else -> stringResource(R.string.chat_typing)
}

internal fun List<UiMessage>.uploadLabel(): Int {
    for (message in this) {
        if (message.parts.isNotEmpty()) {
            val label = message.parts.uploadLabel()
            if (label != 0) return label
        }
        if (!message.outgoing || !message.pending) continue
        return when (message.content) {
            is TdApi.MessageVoiceNote -> R.string.own_voice
            is TdApi.MessageVideoNote -> R.string.own_round
            is TdApi.MessageVideo -> R.string.own_video
            is TdApi.MessagePhoto -> R.string.own_photo
            is TdApi.MessageAudio, is TdApi.MessageDocument -> R.string.own_file
            is TdApi.MessageAnimation -> R.string.own_gif
            else -> continue
        }
    }
    return 0
}

@Composable
internal fun ComposerActivity(controller: ChatController, text: String, panel: PanelTab?, voice: Boolean, round: Boolean, editing: Boolean) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var typing by remember(controller) { mutableStateOf(false) }
    LaunchedEffect(controller, text, editing) {
        typing = text.isNotBlank() && !editing
        if (typing) {
            delay(4500)
            typing = false
        }
    }
    val label = when {
        lifecycle != Lifecycle.State.RESUMED -> 0
        round -> R.string.own_round_record
        voice -> R.string.own_voice_record
        panel == PanelTab.Emoji -> 0
        panel == PanelTab.Stickers -> R.string.own_choose_sticker
        panel == PanelTab.Gifs -> R.string.own_choose_gif
        typing -> R.string.chat_typing
        else -> 0
    }
    val action = when (label) {
        R.string.own_round_record -> TdApi.ChatActionRecordingVideoNote()
        R.string.own_voice_record -> TdApi.ChatActionRecordingVoiceNote()
        R.string.chat_typing -> TdApi.ChatActionTyping()
        0 -> null
        else -> TdApi.ChatActionChoosingSticker()
    }
    DisposableEffect(controller, label) {
        controller.composerActivity.value = when (label) {
            R.string.own_round_record, R.string.own_voice_record -> label
            else -> 0
        }
        onDispose { controller.composerActivity.value = 0 }
    }
    LaunchedEffect(controller, action?.javaClass) {
        if (action == null) return@LaunchedEffect
        try {
            while (true) {
                controller.sendAction(action)
                delay(4000)
            }
        } finally {
            controller.sendAction(TdApi.ChatActionCancel())
        }
    }
}
