package com.pixelgram.android.feature.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import com.pixelgram.android.ui.components.Icon
import com.pixelgram.android.ui.components.PressIconButton as IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.nav.Navigator
import com.pixelgram.android.util.fullDate
import org.drinkless.tdlib.TdApi

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ProfilePhotosScreen(graph: AppGraph, userId: Long, navigator: Navigator) {
    val snapshot by graph.store.snapshot.collectAsState()
    val photos by produceState<List<TdApi.ChatPhoto>?>(null, userId) {
        value = if (userId < 0) {
            val history = runCatching {
                graph.td.send(TdApi.SearchChatMessages(userId, null, "", null, 0, 0, 100, TdApi.SearchMessagesFilterChatPhoto())).messages.mapNotNull { (it.content as? TdApi.MessageChatChangePhoto)?.photo }
            }.getOrDefault(emptyList())
            if (history.isNotEmpty()) history else {
                val chat = runCatching { graph.td.send(TdApi.GetChat(userId)) }.getOrNull()
                val info = chat?.photo
                if (info == null) emptyList() else listOf(TdApi.ChatPhoto(info.small.id.toLong(), 0, info.minithumbnail, arrayOf(TdApi.PhotoSize("c", info.big, 640, 640, IntArray(0))), null, null, null))
            }
        } else {
            runCatching { graph.td.send(TdApi.GetUserProfilePhotos(userId, 0, 100)).photos.toList() }.getOrDefault(emptyList()).ifEmpty {
                val current = runCatching { graph.td.send(TdApi.GetUser(userId)).profilePhoto }.getOrNull()
                val file = current?.big ?: graph.store.chat(userId)?.photo?.big
                if (file == null) emptyList() else listOf(TdApi.ChatPhoto(current?.id ?: file.id.toLong(), 0, current?.minithumbnail,
                    arrayOf(TdApi.PhotoSize("c", file, 640, 640, IntArray(0))), null, null, null))
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val list = photos
        when {
            list == null -> LoadingIndicator(Modifier.align(Alignment.Center))
            list.isEmpty() && snapshot.users[userId]?.let { it.localPhoto != null || it.bigPhotoFileId != 0 || it.photoFileId != 0 } == true -> {
                val user = snapshot.users.getValue(userId)
                val id = user.bigPhotoFileId.takeIf { it != 0 } ?: user.photoFileId
                LaunchedEffect(id) { if (id != 0) graph.store.requestFileAsync(id) }
                AsyncImage((user.localPhoto ?: snapshot.files[id] ?: snapshot.files[user.photoFileId])?.let { java.io.File(it) } ?: user.minithumb,
                    null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                IconButton(onClick = navigator::back, modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), tint = Color.White)
                }
            }
            list.isEmpty() -> Text(stringResource(R.string.profile_no_photos), color = Color.White, modifier = Modifier.align(Alignment.Center))
            else -> {
                val pager = rememberPagerState { list.size }
                HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
                    val photo = list[page]
                    val best = photo.sizes.maxByOrNull { it.width * it.height }
                    val fileId = best?.photo?.id ?: 0
                    LaunchedEffect(fileId) { if (fileId != 0) graph.store.requestFileAsync(fileId) }
                    val path = snapshot.files[fileId]
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        AsyncImage(
                            model = path?.let { java.io.File(it) } ?: photo.minithumbnail?.data,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (path == null) LoadingIndicator()
                    }
                }
                Row(
                    Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = navigator::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), tint = Color.White) }
                    Text(
                        "${pager.currentPage + 1} / ${list.size}" + list[pager.currentPage].addedDate.takeIf { it > 0 }?.let { " · ${fullDate(it)}" }.orEmpty(),
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }
}
