package com.pixelgram.android.feature.chat

import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixelgram.android.R
import com.pixelgram.android.ui.components.Icon
import java.io.File

@Composable
internal fun MinimizeButton(action: () -> Unit) {
    IconButton(onClick = action) { Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.minimize_panel)) }
}

@Composable
internal fun MinimizedPanels() {
    val document = DocumentViewer.path
    val app = WebApps.open
    val python = PythonConsole.session
    val visible = DocumentViewer.minimized || WebApps.minimized || python?.minimized == true
    AnimatedVisibility(visible, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (document != null && DocumentViewer.minimized) Panel(File(document).name, { DocumentViewer.path = null }) { DocumentViewer.minimized = false }
                if (app != null && WebApps.minimized) Panel(app.first, { WebApps.open = null }) { WebApps.minimized = false }
                if (python?.minimized == true) Panel("Python", { PythonConsole.close() }) { python.minimized = false }
            }
        }
    }
}

@Composable
private fun Panel(title: String, close: () -> Unit, restore: () -> Unit) {
    Surface(onClick = restore, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.secondaryContainer) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
            leadingContent = { IconButton(onClick = close) { Icon(Icons.Rounded.Close, stringResource(R.string.action_close)) } },
            trailingContent = { Icon(Icons.Rounded.KeyboardArrowUp, null) },
        ) { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
internal fun PanelDialog(minimized: Boolean, dismiss: () -> Unit, edgeToEdge: Boolean = false, content: @Composable () -> Unit) {
    if (com.pixelgram.android.feature.security.PasscodeLock.locked) return
    val visibility = androidx.compose.runtime.remember { androidx.compose.animation.core.MutableTransitionState(false) }
    visibility.targetState = !minimized
    if (!visibility.currentState && !visibility.targetState && visibility.isIdle) return
    androidx.compose.ui.window.Dialog(
        onDismissRequest = dismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = !edgeToEdge),
    ) {
        AnimatedVisibility(
            visibleState = visibility,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) { content() }
    }
}
