package com.pixelgram.wear

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.*
import kotlinx.coroutines.*
import org.drinkless.tdlib.TdApi as T
import java.io.File

@Composable
internal fun ComposePanel(bot: WatchTelegram, room: Room, text: () -> Unit, send: (String) -> Unit, close: () -> Unit) {
    var mode by remember { mutableStateOf("choose") }
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        mode = if (it) "record" else "denied"
    }
    BackHandler { if (mode == "choose") close() else mode = "choose" }
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        when (mode) {
            "emoji" -> Page {
                item { Text("Emoji") }
                for (line in listOf("👍 ❤️ 😂", "🔥 😍 👏", "🙏 🤔 😢", "🎉 👋 😁")) item {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        line.split(" ").forEach { emoji ->
                            FilledTonalIconButton(onClick = { send(emoji) }) { Text(emoji) }
                        }
                    }
                }
            }
            "record" -> VoiceRecorder(bot, room, close)
            "denied" -> Text("Microphone access required", Modifier.padding(32.dp))
            else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Line("Reply")
                Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilledTonalIconButton(onClick = { mode = "emoji" }) { Icon(Icons.Rounded.EmojiEmotions, "Emoji") }
                    FilledTonalIconButton(enabled = room.voice, onClick = {
                        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                            mode = "record"
                        else permission.launch(Manifest.permission.RECORD_AUDIO)
                    }) { Icon(Icons.Rounded.Mic, "Record voice") }
                    FilledIconButton(onClick = text) { Icon(Icons.Rounded.Keyboard, "Write message") }
                }
                ChildButton(onClick = close, label = { Text("Cancel") })
            }
        }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun VoiceRecorder(bot: WatchTelegram, room: Room, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = remember { File.createTempFile("voice-", ".ogg", context.cacheDir) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var seconds by remember { mutableIntStateOf(0) }
    var sending by remember { mutableStateOf(false) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(Unit) {
        val audio = MediaRecorder()
        try {
            audio.setAudioSource(MediaRecorder.AudioSource.MIC)
            audio.setOutputFormat(MediaRecorder.OutputFormat.OGG)
            audio.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
            audio.setAudioSamplingRate(48000)
            audio.setAudioChannels(1)
            audio.setAudioEncodingBitRate(32000)
            audio.setOutputFile(file)
            audio.prepare()
            audio.start()
            recorder = audio
        } catch (_: Exception) {
            audio.release()
            bot.error = "Recording unavailable"
            close()
        }
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP && !sending) close()
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            recorder?.release()
            if (!sending) file.delete()
        }
    }
    LaunchedEffect(Unit) {
        val start = SystemClock.elapsedRealtime()
        while (seconds < 60 && !sending) {
            delay(200)
            seconds = ((SystemClock.elapsedRealtime() - start) / 1000).toInt()
        }
        if (!sending) {
            recorder?.let { runCatching { it.stop() }; it.release() }
            recorder = null
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (sending) "Sending…" else "Voice · ${seconds}s")
        Button(enabled = seconds > 0 && !sending, onClick = {
            sending = true
            scope.launch {
                bot.attempt {
                    recorder?.let { it.stop(); it.release() }
                    recorder = null
                    bot.send(T.SendMessage().apply {
                        chatId = room.id
                        if (room.thread != 0L) topicId = T.MessageTopicThread(room.thread)
                        inputMessageContent = T.InputMessageVoiceNote(
                            T.InputVoiceNote(T.InputFileLocal(file.path), seconds, byteArrayOf()), null, null)
                    })
                }
                if (bot.error.isNotEmpty()) sending = false
                close()
            }
        }, label = { Text("Send") })
        ChildButton(onClick = close, label = { Text("Cancel") })
    }
}
