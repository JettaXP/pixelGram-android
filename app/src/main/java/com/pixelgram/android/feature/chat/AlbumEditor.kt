package com.pixelgram.android.feature.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.pixelgram.android.LocalGraph
import com.pixelgram.android.R
import com.pixelgram.android.ui.components.Notice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.io.File

@Composable
internal fun AlbumEditor(controller: ChatController, editing: UiMessage, remove: (UiMessage) -> Unit) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val snapshot by graph.store.snapshot.collectAsState()
    val state by controller.state.collectAsState()
    val album = state.messages.firstOrNull { it.albumId == editing.albumId } ?: editing
    val scope = rememberCoroutineScope()
    var replacing by androidx.compose.runtime.saveable.rememberSaveable(editing.albumId) { mutableLongStateOf(0L) }
    var busy by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        val part = album.parts.firstOrNull { it.id == replacing }
        val original = part?.content as? TdApi.MessagePhoto
        replacing = 0L
        if (uri != null && part != null && original != null) scope.launch {
            busy = true
            try {
                val input = withContext(Dispatchers.IO) {
                    val source = File.createTempFile("replacement-", ".jpg", context.cacheDir)
                    requireNotNull(context.contentResolver.openInputStream(uri)).use { stream ->
                        source.outputStream().use { stream.copyTo(it) }
                    }
                    val path = PhotoRenderer.export(context, source.absolutePath, PhotoEdit(), true)
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeFile(path, bounds)
                    require(bounds.outWidth > 0 && bounds.outHeight > 0)
                    TdApi.InputMessagePhoto().apply {
                        photo = TdApi.InputPhoto().apply {
                            photo = TdApi.InputFileLocal(path)
                            addedStickerFileIds = IntArray(0)
                            width = bounds.outWidth
                            height = bounds.outHeight
                        }
                        caption = original.caption
                        showCaptionAboveMedia = original.showCaptionAboveMedia
                        hasSpoiler = original.hasSpoiler
                    }
                }
                graph.td.send(TdApi.EditMessageMedia(controller.chatId, part.id, null, input))
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Notice.show(context.getString(R.string.pg_error))
            } finally {
                busy = false
            }
        }
    }
    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(album.parts, key = { it.id }) { part ->
            val rights by produceState<TdApi.MessageProperties?>(null, part.id) { value = controller.properties(part) }
            LaunchedEffect(part.mediaFileId) { graph.store.requestFileAsync(part.mediaFileId) }
            Surface(shape = MaterialTheme.shapes.medium) {
                Box(Modifier.size(112.dp)) {
                    AsyncImage((part.localPath ?: snapshot.files[part.mediaFileId])?.let(::File) ?: part.mediaThumb,
                        stringResource(R.string.preview_photo), Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Row(Modifier.align(Alignment.BottomCenter)) {
                        if (part.content is TdApi.MessagePhoto && rights?.canEditMedia == true) {
                            FilledTonalIconButton(enabled = !busy, onClick = {
                                replacing = part.id
                                picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                            }) { Icon(Icons.Rounded.SwapHoriz, stringResource(R.string.replace_album_photo)) }
                        }
                        if (rights?.canBeDeletedForAllUsers == true || rights?.canBeDeletedOnlyForSelf == true) {
                            FilledTonalIconButton(enabled = !busy, onClick = { remove(part) }) {
                                Icon(Icons.Rounded.Delete, stringResource(R.string.action_delete))
                            }
                        }
                    }
                }
            }
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
}
