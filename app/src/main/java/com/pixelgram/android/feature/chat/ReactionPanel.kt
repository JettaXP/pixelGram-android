package com.pixelgram.android.feature.chat

import androidx.compose.material3.Button
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pixelgram.android.LocalGraph
import com.pixelgram.android.R
import org.drinkless.tdlib.TdApi

internal fun isRepeatTap(first: Offset, second: Offset, elapsed: Long, timeout: Long, slop: Float) =
    elapsed in 0..timeout && (second - first).getDistance() <= slop

internal fun TdApi.AvailableReactions.keysFor(premium: Boolean): List<String> {
    if (unavailabilityReason != null) return emptyList()
    return (topReactions.orEmpty().asList() + recentReactions.orEmpty() + popularReactions.orEmpty())
        .filter { premium || !it.needsPremium }
        .mapNotNull {
            when (val type = it.type) {
                is TdApi.ReactionTypeEmoji -> type.emoji
                is TdApi.ReactionTypeCustomEmoji -> "ce:${type.customEmojiId}"
                is TdApi.ReactionTypePaid -> PaidStar
                else -> null
            }
        }.distinct()
}

internal fun Array<out TdApi.Sticker>.customKeys() = mapNotNull { sticker ->
    (sticker.fullType as? TdApi.StickerFullTypeCustomEmoji)?.customEmojiId?.let { "ce:$it" }
}.distinct()

@Composable
internal fun EmojiChoices(base: List<String>, custom: Boolean, chosen: Set<String>, pick: (String) -> Unit) {
    val graph = LocalGraph.current
    var pack by remember(custom) { mutableLongStateOf(0L) }
    var query by remember(custom) { mutableStateOf("") }
    if (custom) {
        val sets by produceState(emptyList<TdApi.StickerSetInfo>(), graph) {
            val type = TdApi.StickerTypeCustomEmoji()
            value = runCatching { graph.td.send(TdApi.GetInstalledStickerSets(type)).sets.toList() }.getOrDefault(emptyList())
            val featured = runCatching { graph.td.send(TdApi.GetTrendingStickerSets(type, 0, 24)).sets.toList() }.getOrDefault(emptyList())
            value = (value + featured).distinctBy { it.id }
        }
        OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.action_search)) })
        if (query.isBlank()) SetHeader(sets, pack, listOf(0L to Icons.Rounded.EmojiEmotions)) { pack = it }
    }
    key(pack, query.trim()) {
        val options = when {
            custom && query.isNotBlank() -> {
                val results by produceState(emptyList<String>()) {
                    val text = query.trim()
                    kotlinx.coroutines.delay(250)
                    val emoji = text.none { it.isLetterOrDigit() }
                    val request = TdApi.SearchStickers(TdApi.StickerTypeCustomEmoji(), if (emoji) text else "",
                        if (emoji) "" else text, arrayOf(java.util.Locale.getDefault().toLanguageTag()), 0, 100)
                    value = runCatching { graph.td.send(request).stickers.customKeys() }.getOrDefault(emptyList())
                }
                results
            }
            pack == 0L -> base
            else -> rememberSet(pack).toTypedArray().customKeys()
        }
        LazyVerticalGrid(GridCells.Adaptive(48.dp), Modifier.fillMaxWidth().heightIn(max = 264.dp)) {
            items(options, key = { it }) { emoji -> ReactionOption(emoji, emoji in chosen, pick) }
        }
    }
}

@Composable
private fun ReactionOption(emoji: String, chosen: Boolean, pick: (String) -> Unit) {
    if (emoji == PaidStar) return StarChip(null, pick)
    IconToggleButton(checked = chosen, onCheckedChange = { pick(emoji) },
        modifier = Modifier.size(48.dp).semantics { contentDescription = emoji },
        colors = IconButtonDefaults.iconToggleButtonColors(checkedContainerColor = MaterialTheme.colorScheme.primaryContainer)) {
        ReactionGlyph(emoji, 28.dp)
    }
}

@Composable
internal fun ReactionPanel(chatId: Long, message: UiMessage, quick: List<String>, pick: (String) -> Unit) {
    val graph = LocalGraph.current
    val snapshot by graph.store.snapshot.collectAsState()
    val premium = snapshot.users[snapshot.meId]?.premium == true
    val available by produceState<TdApi.AvailableReactions?>(null, chatId, message.id) {
        value = runCatching { graph.td.send(TdApi.GetMessageAvailableReactions(chatId, message.id, 5)) }.getOrNull()
    }
    val choices = remember(available, premium, quick) {
        val keys = available?.keysFor(premium).orEmpty()
        val preferred = quick.firstOrNull()?.takeIf { it in keys }
        (if (preferred == null) keys else listOf(preferred) + (keys - preferred)).sortedByDescending { it == PaidStar }
    }
    val custom = premium && available?.allowCustomEmoji == true && available?.unavailabilityReason == null
    if (choices.isEmpty() && !custom) return
    val chosen = message.reactions.filter { it.chosen }.mapTo(mutableSetOf()) { it.emoji }
    var expanded by remember(message.id) { mutableStateOf(false) }
    val label = stringResource(R.string.admin_reactions_all)
    BoxWithConstraints(Modifier.widthIn(max = 300.dp).padding(horizontal = 6.dp, vertical = 4.dp)) {
        val slots = ((maxWidth / 48.dp).toInt() - 1).coerceIn(0, 5)
        Row {
            choices.take(slots).forEach { ReactionOption(it, it in chosen, pick) }
            IconButton(onClick = { expanded = true }, modifier = Modifier.size(48.dp)) { Icon(Icons.Rounded.ExpandMore, label) }
        }
    }
    if (expanded) AlertDialog(onDismissRequest = { expanded = false }, title = { Text(label) }, text = {
        Column { EmojiChoices(choices, custom, chosen) { expanded = false; pick(it) } }
    }, confirmButton = { Button(onClick = { expanded = false }) { Text(stringResource(R.string.action_close)) } })
}
