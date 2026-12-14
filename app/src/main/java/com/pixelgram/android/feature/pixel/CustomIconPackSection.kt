package com.pixelgram.android.feature.pixel

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
    var importing by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<android.net.Uri?>(null) }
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
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            error = null
            importing = uri
        }
    }
    importing?.let { uri -> com.pixelgram.android.ui.components.IconPackInstaller(uri) { importing = null } }
    SettingsGroup(stringResource(R.string.pixel_custom_packs)) {
        val installed = packs.installed
        val items = remember(installed) { installed.values.sortedBy { it.name.lowercase() } }
        items.forEachIndexed { index, pack ->
            key(pack.id) {
                SegmentedListItem(
                    selected = selected == pack,
                    onClick = { onSelect(pack.id) },
                    enabled = !busy,
                    shapes = ListItemDefaults.segmentedShapes(index, items.size),
                    leadingContent = { RadioButton(selected = selected == pack, onClick = null) },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (pack.author.isNotBlank()) Text(pack.author, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(Modifier.padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                pack.preview.forEach { com.pixelgram.android.ui.components.Icon(it, null, Modifier.size(20.dp)) }
                            }
                        }
                    },
                    trailingContent = {
                        IconButton(onClick = { removing = pack }, enabled = !busy) {
                            Icon(Icons.Rounded.Delete, stringResource(R.string.pixel_remove_icons, pack.name))
                        }
                    },
                ) { Text(pack.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        FilledTonalButton(
            onClick = { picker.launch(arrayOf("*/*")) },
            enabled = !busy && importing == null,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        ) {
            Icon(Icons.Rounded.FolderOpen, null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.pixel_import_icons))
        }
        if (busy || importing != null) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(stringResource(it), Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
    removing?.let { pack ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.pixel_remove_icons, pack.name)) },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    runAction(R.string.pixel_remove_icons_failed) { packs.remove(pack) }
                }) { Text(stringResource(R.string.action_remove)) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}
