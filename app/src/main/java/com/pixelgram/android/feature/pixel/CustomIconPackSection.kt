package com.pixelgram.android.feature.pixel

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixelgram.android.R
import com.pixelgram.android.ui.components.SettingsGroup
import com.pixelgram.android.ui.icons.CustomIconPack
import com.pixelgram.android.ui.icons.CustomIconPacks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CustomIconPackSection(packs: CustomIconPacks, selected: CustomIconPack?, onSelect: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var removing by remember { mutableStateOf<CustomIconPack?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    fun runAction(message: Int, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = message
            } finally {
                busy = false
            }
        }
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val names = remember { context.getSharedPreferences("pack_names", android.content.Context.MODE_PRIVATE) }
    var editing by remember { mutableStateOf<CustomIconPack?>(null) }
    var revision by remember { mutableStateOf(0) }
    editing?.let { pack ->
        var name by remember(pack) { mutableStateOf(names.getString(pack.id, pack.name).orEmpty()) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(stringResource(R.string.action_edit)) },
            text = { androidx.compose.material3.OutlinedTextField(name, { name = it.take(64) }, singleLine = true) },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    names.edit().putString(pack.id, name.trim()).apply()
                    revision++
                    editing = null
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                OutlinedButton(onClick = {
                    removing = pack
                    editing = null
                }) { Text(stringResource(R.string.action_delete)) }
            },
        )
    }
    SettingsGroup(stringResource(R.string.pixel_custom_packs)) {
        val installed = packs.installed
        val items = remember(installed) { installed.values.sortedBy { it.name.lowercase() } }
        items.forEachIndexed { index, pack ->
            key(pack.id) {
                SegmentedListItem(
                    colors = com.pixelgram.android.ui.components.segmentedColors(),
                    selected = selected == pack,
                    onClick = { onSelect(pack.id) },
                    trailingContent = { androidx.compose.material3.RadioButton(selected == pack, null) },
                    enabled = !busy,
                    shapes = ListItemDefaults.segmentedShapes(index, items.size),
                    onLongClick = { editing = pack },
                    leadingContent = {
                        PackGrid { i -> pack.preview.getOrNull(i)?.let { com.pixelgram.android.ui.components.Icon(it, null, Modifier.size(18.dp)) } }
                    },
                    supportingContent = if (pack.author.isBlank()) null else {
                        { Text(pack.author, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.tertiary) }
                    },
                ) { Text(remember(pack.id, revision) { names.getString(pack.id, pack.name) ?: pack.name }, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        Text(stringResource(R.string.pack_hint), Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(stringResource(it), Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
    removing?.let { pack ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.pixel_remove_icons, pack.name)) },
            confirmButton = {
                Button(onClick = {
                    removing = null
                    runAction(R.string.pixel_remove_icons_failed) { packs.remove(pack) }
                }) { Text(stringResource(R.string.action_remove)) }
            },
            dismissButton = { OutlinedButton(onClick = { removing = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}
