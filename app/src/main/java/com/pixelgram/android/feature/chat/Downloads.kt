package com.pixelgram.android.feature.chat

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.ui.components.Notice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.io.File

@Composable
internal fun rememberVoiceSaver(graph: AppGraph): (UiMessage) -> Unit {
    val context = LocalContext.current.applicationContext
    var pending by remember { mutableStateOf<UiMessage?>(null) }
    fun save(message: UiMessage) {
        val note = (message.content as TdApi.MessageVoiceNote).voiceNote
        graph.scope.launch(Dispatchers.IO) {
            val saved = try {
                saveVoice(context, graph, note, message.chatId, message.id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            withContext(Dispatchers.Main) {
                Notice.show(context.getString(if (saved) R.string.voice_saved else R.string.voice_save_failed))
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) pending?.let(::save) else Notice.show(context.getString(R.string.voice_save_failed))
        pending = null
    }
    return { message ->
        if (Build.VERSION.SDK_INT < 29 && context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pending = message
            permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else save(message)
    }
}

internal suspend fun saveVoice(context: Context, graph: AppGraph, note: TdApi.VoiceNote, chatId: Long, id: Long): Boolean {
    val file = note.voice
    val cached = graph.store.snapshot.value.files[file.id] ?: file.local.path.takeIf { file.local.isDownloadingCompleted }
    val source = cached?.let(::File)?.takeIf { it.isFile } ?: run {
        val local = graph.td.send(TdApi.DownloadFile(file.id, 32, 0, 0, true)).local
        if (!local.isDownloadingCompleted || local.path.isBlank()) return false
        File(local.path)
    }
    val (extension, mime) = when (note.mimeType.orEmpty().substringBefore(';').lowercase()) {
        "audio/mpeg", "audio/mp3" -> "mp3" to "audio/mpeg"
        "audio/mp4", "audio/x-m4a", "audio/m4a" -> "m4a" to "audio/mp4"
        else -> "ogg" to "audio/ogg"
    }
    return saveFileToDownloads(context, source, "voice-$chatId-$id.$extension", mime)
}

internal fun saveFileToDownloads(context: Context, file: File, name: String, mime: String = "*/*"): Boolean = runCatching {
    if (Build.VERSION.SDK_INT < 29) {
        @Suppress("DEPRECATION")
        val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "pixelGram")
        folder.mkdirs()
        val safeName = File(name).name
        require(safeName.isNotBlank() && safeName != "." && safeName != "..")
        var target = File(folder, safeName)
        var index = 1
        while (!target.createNewFile()) {
            val base = safeName.substringBeforeLast('.')
            target = File(folder, "$base (${index++})${safeName.removePrefix(base)}")
        }
        try {
            file.inputStream().use { input -> target.outputStream().use { input.copyTo(it) } }
        } catch (e: Exception) {
            target.delete()
            throw e
        }
        MediaScannerConnection.scanFile(context, arrayOf(target.path), arrayOf(mime), null)
        return true
    }
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, name)
        put(MediaStore.Downloads.MIME_TYPE, mime)
        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/pixelGram")
        put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
    try {
        requireNotNull(resolver.openOutputStream(uri)).use { out -> file.inputStream().use { it.copyTo(out) } }
        val ready = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
        check(resolver.update(uri, ready, null, null) > 0)
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
    true
}.getOrDefault(false)
