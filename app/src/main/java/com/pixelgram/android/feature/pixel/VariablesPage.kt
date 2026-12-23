package com.pixelgram.android.feature.pixel

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixelgram.android.LocalGraph
import com.pixelgram.android.R
import com.pixelgram.android.feature.chat.StickerView
import com.pixelgram.android.feature.chat.VariableIcon
import com.pixelgram.android.settings.ChatVariable
import com.pixelgram.android.settings.ChatVariableStore
import com.pixelgram.android.settings.ChatVariables
import com.pixelgram.android.ui.components.Icon
import com.pixelgram.android.ui.components.SegmentPosition
import com.pixelgram.android.ui.components.SettingsGroup
import com.pixelgram.android.ui.components.SettingsItem
import com.pixelgram.android.ui.components.SettingsSwitch
import com.pixelgram.android.ui.components.segmentedColors
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun VariablesPage(store: ChatVariableStore) {
    val settings = store.state
    var triggerDialog by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    var deleting by rememberSaveable { mutableStateOf<Int?>(null) }
    SettingsGroup {
        SettingsItem(stringResource(R.string.variable_trigger), SegmentPosition.Top, icon = Icons.Rounded.Edit,
            onClick = { triggerDialog = true }, trailing = {
                Text(settings.trigger, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            })
        SettingsSwitch(stringResource(R.string.variables_icons), settings.showIcons,
            { store.update(settings.copy(showIcons = it)) }, SegmentPosition.Bottom)
        Text(stringResource(R.string.variables_hint, settings.trigger), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
    }
    SettingsGroup(stringResource(R.string.variables_list)) {
        settings.entries.forEachIndexed { index, entry ->
            SegmentedListItem(
                onClick = { editing = index },
                shapes = ListItemDefaults.segmentedShapes(index, settings.entries.size),
                colors = segmentedColors(),
                leadingContent = { VariableIcon(entry) },
                supportingContent = { Text(entry.text, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                trailingContent = {
                    IconButton(onClick = { deleting = index }) {
                        Icon(Icons.Rounded.Delete, stringResource(R.string.variable_delete, entry.name))
                    }
                },
            ) { Text(settings.trigger + entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        FilledTonalButton(onClick = { editing = -1 }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), shapes = ButtonDefaults.shapes()) {
            Icon(Icons.Rounded.Add, null, Modifier.size(ButtonDefaults.IconSize))
            Text(stringResource(R.string.variable_add), Modifier.padding(start = ButtonDefaults.IconSpacing))
        }
    }
    if (triggerDialog) {
        var trigger by rememberSaveable { mutableStateOf(settings.trigger) }
        val valid = remember(trigger) { ChatVariables.validTrigger(trigger) }
        AlertDialog(
            onDismissRequest = { triggerDialog = false },
            title = { Text(stringResource(R.string.variable_trigger)) },
            text = {
                OutlinedTextField(trigger, { trigger = it }, singleLine = true, isError = !valid,
                    label = { Text(stringResource(R.string.variable_symbol)) },
                    supportingText = { Text(stringResource(R.string.variable_trigger_hint)) })
            },
            confirmButton = {
                Button(enabled = valid, onClick = {
                    store.update(settings.copy(trigger = trigger))
                    triggerDialog = false
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = { OutlinedButton(onClick = { triggerDialog = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    editing?.let { index ->
        VariableEditor(settings, index, onDismiss = { editing = null }) { entry ->
            val entries = settings.entries.toMutableList()
            if (index == -1) entries.add(entry) else entries[index] = entry
            store.update(settings.copy(entries = entries))
            editing = null
        }
    }
    deleting?.let { index ->
        val entry = settings.entries.getOrNull(index) ?: return@let
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.variable_delete, entry.name)) },
            confirmButton = {
                Button(onClick = {
                    store.update(settings.copy(entries = settings.entries - entry))
                    deleting = null
                }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { OutlinedButton(onClick = { deleting = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VariableEditor(settings: ChatVariables, index: Int, onDismiss: () -> Unit, onSave: (ChatVariable) -> Unit) {
    val item = settings.entries.getOrNull(index)
    var name by rememberSaveable { mutableStateOf(item?.name.orEmpty()) }
    var text by rememberSaveable { mutableStateOf(item?.text.orEmpty()) }
    var mono by rememberSaveable { mutableStateOf(item?.mono == true) }
    var emojiId by rememberSaveable { mutableLongStateOf(item?.emojiId ?: 0L) }
    var emoji by rememberSaveable { mutableStateOf(item?.emoji.orEmpty()) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val duplicate = settings.entries.withIndex().any { it.index != index && it.value.name.equals(name.trim(), true) }
    val entry = ChatVariable(name.trim(), text.trim(), emojiId, emoji, mono)
    val iconLabel = stringResource(R.string.variable_icon)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(if (item == null) R.string.variable_add else R.string.variable_edit), style = MaterialTheme.typography.titleLargeEmphasized)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val labelInset = with(LocalDensity.current) { MaterialTheme.typography.bodySmall.lineHeight.toDp() / 2 }
                FilledTonalIconButton(onClick = { picking = true }, modifier = Modifier.padding(top = labelInset).size(56.dp).semantics { contentDescription = iconLabel }) {
                    if (emojiId == 0L) Icon(Icons.Rounded.EmojiEmotions, null) else VariableIcon(entry)
                }
                OutlinedTextField(name, { name = it }, singleLine = true, modifier = Modifier.weight(1f),
                    prefix = { Text(settings.trigger) }, label = { Text(stringResource(R.string.variable_name)) }, isError = duplicate)
            }
            if (duplicate) Text(stringResource(R.string.variable_duplicate), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(text, { text = it }, label = { Text(stringResource(R.string.variable_text)) },
                minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth(), isError = text.length > 4096,
                supportingText = { Text("${text.length}/4096") })
            SettingsSwitch(stringResource(R.string.variable_mono), mono, { mono = it }, SegmentPosition.Single)
            Button(onClick = { scope.launch { runCatching { sheet.hide() } }.invokeOnCompletion { onSave(entry) } }, enabled = !duplicate && entry.name.isNotEmpty() && entry.text.isNotEmpty() && text.length <= 4096,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.action_save))
            }
        }
    }
    if (picking) VariableEmojiSheet(onDismiss = { picking = false }) { id, alt ->
        emojiId = id
        emoji = alt
        picking = false
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VariableEmojiSheet(onDismiss: () -> Unit, onPick: (Long, String) -> Unit) {
    val graph = LocalGraph.current
    val sets by produceState(emptyList<TdApi.StickerSetInfo>(), graph) {
        value = runCatching { graph.td.send(TdApi.GetInstalledStickerSets(TdApi.StickerTypeCustomEmoji())).sets.toList() }.getOrDefault(emptyList())
    }
    var selected by rememberSaveable { mutableLongStateOf(0L) }
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    val pick: (Long, String) -> Unit = { id, alt ->
        scope.launch { runCatching { sheet.hide() } }.invokeOnCompletion { onPick(id, alt) }
    }
    val stickers by produceState<List<TdApi.Sticker>?>(null, graph, selected) {
        value = null
        value = runCatching {
            val pack = if (selected == 0L) graph.td.send(TdApi.GetDefaultProfilePhotoCustomEmojiStickers()).stickers
                else graph.td.send(TdApi.GetStickerSet(selected)).stickers
            pack.filter { it.fullType is TdApi.StickerFullTypeCustomEmoji }
        }.getOrDefault(emptyList())
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.variable_icon), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { pick(0, "") }) { Text(stringResource(R.string.action_reset)) }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(selected == 0L, { selected = 0L }, label = { Text(stringResource(R.string.variable_suggested)) }) }
                items(sets, key = { it.id }) { set ->
                    FilterChip(selected == set.id, { selected = set.id }, label = { Text(set.title) })
                }
            }
            val loaded = stickers
            when {
                loaded == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                loaded.isEmpty() -> Text(stringResource(R.string.variable_no_emoji), Modifier.padding(vertical = 24.dp))
                else -> key(selected) {
                    LazyVerticalGrid(GridCells.Adaptive(52.dp), Modifier.fillMaxWidth().heightIn(max = 360.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                        items(loaded) { sticker ->
                            val id = (sticker.fullType as TdApi.StickerFullTypeCustomEmoji).customEmojiId
                            val alt = sticker.emoji.ifBlank { "⭐" }
                            IconButton(onClick = { pick(id, alt) }, modifier = Modifier.size(52.dp).semantics { contentDescription = alt }) {
                                StickerView(sticker, Modifier.size(32.dp), video = false)
                            }
                        }
                    }
                }
            }
        }
    }
}
