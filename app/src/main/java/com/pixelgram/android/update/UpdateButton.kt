package com.pixelgram.android.update

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.ui.components.Icon

@Composable
internal fun UpdateButton(graph: AppGraph) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val state = Updater.state
    IconButton(onClick = {
        if (state !is UpdateState.Available && state !is UpdateState.Ready) Updater.check(graph.scope)
        open = true
    }) {
        BadgedBox(badge = { if (state is UpdateState.Available || state is UpdateState.Ready) Badge() }) {
            Icon(Icons.Rounded.SystemUpdate, stringResource(R.string.update_check))
        }
    }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.pixel_updates)) },
        text = {
            when (state) {
                is UpdateState.Available -> Text(stringResource(R.string.update_available, state.version))
                is UpdateState.Ready -> Text(stringResource(R.string.update_ready, state.version))
                is UpdateState.Downloading -> LinearProgressIndicator(progress = { state.progress })
                is UpdateState.Failed -> Text(stringResource(R.string.update_failed))
                UpdateState.Latest -> Text(stringResource(R.string.update_latest))
                else -> LinearProgressIndicator()
            }
        },
        confirmButton = {
            when (state) {
                is UpdateState.Available -> Button(onClick = { Updater.download(context, graph.scope) }) { Text(stringResource(R.string.update_download)) }
                is UpdateState.Ready -> Button(onClick = { Updater.install(context, state.file) }) { Text(stringResource(R.string.update_install)) }
                is UpdateState.Failed -> TextButton(onClick = { Updater.check(graph.scope) }) { Text(stringResource(R.string.update_check)) }
                else -> Unit
            }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.action_close)) } },
    )
}
