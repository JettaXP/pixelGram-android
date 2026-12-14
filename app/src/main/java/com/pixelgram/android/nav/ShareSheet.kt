package com.pixelgram.android.nav

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import com.pixelgram.android.ui.components.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import com.pixelgram.android.R
import com.pixelgram.android.td.LIST_ARCHIVE
import com.pixelgram.android.td.LIST_MAIN
import com.pixelgram.android.td.folderKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi

object PendingShare {
    var text by mutableStateOf<String?>(null)
    var uris by mutableStateOf<List<android.net.Uri>>(emptyList())
    fun active() = text != null || uris.isNotEmpty()
    fun clear() {
        text = null
        uris = emptyList()
    }
}

private suspend fun copyToCache(context: android.content.Context, uri: android.net.Uri): java.io.File = withContext(Dispatchers.IO) {
    val name = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: "file"
    val out = java.io.File(context.cacheDir, "share-" + System.currentTimeMillis() + "-" + name)
    context.contentResolver.openInputStream(uri)!!.use { input -> out.outputStream().use { input.copyTo(it) } }
    out
}

private suspend fun sendShared(graph: com.pixelgram.android.AppGraph, context: android.content.Context, chatId: Long) {
    val text = PendingShare.text
    if (!text.isNullOrBlank()) {
        runCatching { graph.td.send(TdApi.SendMessage().apply {
            this.chatId = chatId
            inputMessageContent = TdApi.InputMessageText().apply { this.text = TdApi.FormattedText(text, emptyArray()) }
        }) }
    }
    for (uri in PendingShare.uris) {
        val file = runCatching { copyToCache(context, uri) }.getOrNull() ?: continue
        runCatching { graph.td.send(TdApi.SendMessage().apply {
            this.chatId = chatId
            inputMessageContent = TdApi.InputMessageDocument().apply {
                document = TdApi.InputDocument().apply {
                    document = TdApi.InputFileLocal(file.absolutePath)
                    disableContentTypeDetection = false
                }
                caption = TdApi.FormattedText("", emptyArray())
            }
        }) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShareSheet(onClose: () -> Unit) {
    val graph = com.pixelgram.android.LocalGraph.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val snapshot by graph.store.snapshot.collectAsState()
    var folder by remember { mutableStateOf<Int?>(null) }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var sending by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val rows = (if (folder == null) snapshot.lists[LIST_MAIN].orEmpty() + snapshot.lists[LIST_ARCHIVE].orEmpty() else snapshot.lists[folderKey(folder!!)].orEmpty())
        .filter { it.title.contains(query, ignoreCase = true) || query.isBlank() }
    val done = stringResource(R.string.share_done)
    com.pixelgram.android.feature.security.FullDialog(
        stringResource(R.string.share_title),
        { PendingShare.clear(); onClose() },
        fab = {
            if (selected.isNotEmpty() && !sending) FloatingActionButton(
                onClick = {
                    sending = true
                    scope.launch {
                        for (chatId in selected) sendShared(graph, context, chatId)
                        PendingShare.clear()
                        com.pixelgram.android.ui.components.Notice.show(done)
                        onClose()
                    }
                },
                modifier = Modifier.padding(end = 20.dp, bottom = 20.dp),
            ) {
                Image(painterResource(R.drawable.ic_pixelgram), stringResource(R.string.action_send), Modifier.size(26.dp))
            }
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            OutlinedTextField(
                query,
                { query = it },
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = folder == null, onClick = { folder = null }, label = { Text(stringResource(R.string.folder_all)) })
                    snapshot.folders.forEach { info ->
                        FilterChip(selected = folder == info.id, onClick = { folder = if (folder == info.id) null else info.id }, label = { Text(info.title) })
                    }
                }
            }
            LazyColumn(Modifier.weight(1f)) {
                items(rows, key = { it.id }) { row ->
                    ListItem(
                        modifier = Modifier.fillMaxWidth().clickable { selected = if (row.id in selected) selected - row.id else selected + row.id },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        leadingContent = {
                            com.pixelgram.android.ui.components.Avatar(
                                title = row.title,
                                seed = row.id,
                                path = row.photoPath,
                                minithumb = row.minithumb,
                                size = 44.dp,
                                onNeedFile = { row.photoFileId.let(graph.store::requestFileAsync) },
                            )
                        },
                        headlineContent = { Text(row.title, maxLines = 1) },
                        supportingContent = row.preview?.let { p -> { Text(p.call?.label(androidx.compose.ui.platform.LocalContext.current) ?: p.text.ifBlank { stringResource(R.string.preview_service) }, maxLines = 1) } },
                        trailingContent = { Checkbox(checked = row.id in selected, onCheckedChange = { selected = if (row.id in selected) selected - row.id else selected + row.id }) },
                    )
                }
            }
        }
    }
}
