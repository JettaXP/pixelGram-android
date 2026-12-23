package com.pixelgram.android.update

import androidx.compose.material3.Button
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pixelgram.android.AppGraph
import com.pixelgram.android.BuildConfig
import com.pixelgram.android.R

@Composable
fun ChangelogHost(graph: AppGraph) {
    if (graph.offline) return
    val context = LocalContext.current
    LaunchedEffect(Unit) { Updater.checkChangelog(context, graph.scope); Updater.resume(context, graph.scope); if (Updater.state is UpdateState.Idle) Updater.check(context, graph.scope) }
    val notes = Updater.changelog ?: return
    AlertDialog(
        onDismissRequest = { Updater.dismissChangelog() },
        title = { Text(stringResource(R.string.changelog_title, BuildConfig.VERSION_NAME)) },
        text = {
            Text(
                notes,
                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(vertical = 4.dp),
            )
        },
        confirmButton = {
            Button(onClick = { Updater.dismissChangelog() }) { Text(stringResource(R.string.action_close)) }
        },
    )
}
