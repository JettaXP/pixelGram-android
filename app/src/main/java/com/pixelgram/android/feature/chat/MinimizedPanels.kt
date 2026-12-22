package com.pixelgram.android.feature.chat

import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

private class Panel(val id: String, val title: String, val close: () -> Unit, val restore: () -> Unit)

@Composable
internal fun PanelStack(content: @Composable () -> Unit) {
    val document = DocumentViewer.path
    val app = WebApps.open
    val python = PythonConsole.session
    val panels = buildList {
        if (document != null && DocumentViewer.minimized) add(Panel("file", File(document).name, { DocumentViewer.path = null }) { DocumentViewer.minimized = false })
        if (app != null && WebApps.minimized) add(Panel("web", app.first, { WebApps.open = null }) { WebApps.minimized = false })
        if (python?.minimized == true) add(Panel("python", "Python", { PythonConsole.close() }) { python.minimized = false })
    }
    var overview by remember { mutableStateOf(false) }
    val locked = com.pixelgram.android.feature.security.PasscodeLock.locked
    LaunchedEffect(locked, panels.size) { if (locked || panels.isEmpty()) overview = false }
    val expanded = overview && panels.isNotEmpty() && !locked
    com.pixelgram.android.nav.BackHandler(enabled = expanded) { overview = false }
    val radius by androidx.compose.animation.core.animateDpAsState(if (expanded) 22.dp else 0.dp, label = "overview")
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().blur(radius)) {
            val insets = if (panels.isNotEmpty() && !locked) WindowInsets.navigationBars else WindowInsets(0)
            Box(Modifier.weight(1f).consumeWindowInsets(insets)) { content() }
            AnimatedVisibility(panels.isNotEmpty() && !locked, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                val last = panels.lastOrNull() ?: return@AnimatedVisibility
                Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Surface(
                        onClick = { if (panels.size == 1) last.restore() else overview = true },
                        modifier = Modifier.navigationBarsPadding().padding(horizontal = 10.dp, vertical = 4.dp),
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = last.close) { Icon(Icons.Rounded.Close, stringResource(R.string.action_close)) }
                            Text(last.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (panels.size > 1) Badge { Text("+${panels.size - 1}") }
                            IconButton(onClick = { overview = true }) { Icon(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.minimize_panel)) }
                        }
                    }
                }
            }
        }
        AnimatedVisibility(expanded, enter = fadeIn() + scaleIn(initialScale = .94f), exit = fadeOut() + scaleOut(targetScale = .94f)) {
            Surface(onClick = { overview = false }, modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.scrim.copy(alpha = .46f)) {
                Column(Modifier.safeDrawingPadding().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    FilledTonalButton(onClick = { overview = false; panels.forEach { it.close() } }) { Text(stringResource(R.string.panel_clear)) }
                    val state = rememberPagerState(initialPage = panels.lastIndex.coerceAtLeast(0)) { panels.size }
                    HorizontalPager(state, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 38.dp), pageSpacing = 10.dp,
                        key = { panels[it].id }) { index ->
                        val panel = panels[index]
                        ElevatedCard(onClick = { overview = false; panel.restore() }, shape = MaterialTheme.shapes.extraLarge,
                            modifier = Modifier.fillMaxWidth().fillMaxHeight(.85f).graphicsLayer {
                                val distance = kotlin.math.abs(state.currentPage - index + state.currentPageOffsetFraction).coerceAtMost(1f)
                                scaleX = 1f - .08f * distance
                                scaleY = scaleX
                            }) {
                            Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = panel.close) { Icon(Icons.Rounded.Close, stringResource(R.string.action_close)) }
                                Text(panel.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                            }
                            when (panel.id) {
                                "python" -> Surface(Modifier.fillMaxSize(), color = Color.Black) {
                                    Text(python?.output.orEmpty().takeLast(1200), Modifier.padding(12.dp), color = Color.White, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                                }
                                "file" -> if (document != null) FileThumbnail(document)
                                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    val preview = WebApps.preview
                                    if (preview == null) Text(android.net.Uri.parse(app?.second.orEmpty()).host.orEmpty(), style = MaterialTheme.typography.titleMedium)
                                    else androidx.compose.foundation.Image(preview.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Fit)

                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileThumbnail(path: String) {
    val colors = com.pixelgram.android.ui.components.codeColors()
    val preview by produceState(AnnotatedString(""), path, colors) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val text = File(path).bufferedReader().use { reader ->
                    val buffer = CharArray(4096)
                    String(buffer, 0, reader.read(buffer).coerceAtLeast(0))
                }
                val kind = DocumentViewer.kind(path)
                if (kind == "text" || kind == "md") AnnotatedString(text)
                else com.pixelgram.android.ui.components.highlightCode(text, kind, colors)
            }.getOrDefault(AnnotatedString(""))
        }
    }
    Text(preview, Modifier.fillMaxSize().padding(12.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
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
