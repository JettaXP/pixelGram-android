package com.pixelgram.android.update

import androidx.compose.material3.OutlinedButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pixelgram.android.BuildConfig
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.ui.components.Icon

@Composable
internal fun UpdateButton(graph: AppGraph) {
    val state = Updater.state
    if (state is UpdateState.Available || state is UpdateState.Ready || state is UpdateState.Downloading) {
        var open by remember { mutableStateOf(false) }
        FilledTonalIconButton(onClick = { open = true }) {
            Icon(Icons.Outlined.SystemUpdate, stringResource(R.string.pixel_updates))
        }
        if (open) UpdateDialog(graph, state) { open = false }
    }
}

@Composable
private fun UpdateDialog(graph: AppGraph, state: UpdateState, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.SystemUpdate, null) },
        title = { Text(stringResource(R.string.pixel_updates)) },
        text = { UpdatePanel(state) },
        confirmButton = { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { UpdateActions(graph, state) } },
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UpdatePanel(state: UpdateState) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val build = stringResource(R.string.update_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
        Text(stringResource(R.string.pg_installed, build), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        when (state) {
            is UpdateState.Available -> Text(stringResource(R.string.update_available, state.version), style = MaterialTheme.typography.titleMedium)
            is UpdateState.Downloading -> {
                Text(stringResource(R.string.update_downloading, state.version) + "… ${(state.progress * 100).toInt()}%")
                LinearWavyProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
            }
            is UpdateState.Ready -> Text(stringResource(R.string.pg_downloaded, state.file.name))
            else -> Unit
        }
    }
}

@Composable
private fun UpdateActions(graph: AppGraph, state: UpdateState) {
    val context = LocalContext.current
    when (state) {
        is UpdateState.Available -> Button(onClick = { Updater.download(context, graph.scope) }) { Text(stringResource(R.string.update_download)) }
        is UpdateState.Ready -> Button(onClick = { Updater.install(context, state.file) }) { Text(stringResource(R.string.update_install)) }
        else -> Unit
    }
}
