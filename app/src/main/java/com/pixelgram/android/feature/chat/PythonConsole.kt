package com.pixelgram.android.feature.chat

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.ui.components.Icon
import java.io.File
import kotlinx.coroutines.*

internal object PythonConsole {
    var session by mutableStateOf<PythonSession?>(null)
    var pending by mutableStateOf<String?>(null)
    private val command = Regex("""\.py\s+"(.*)"$""", RegexOption.DOT_MATCHES_ALL)
    fun code(value: String) = command.matchEntire(value.trim())?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
    fun close() {
        session?.close()
        session = null
    }
    fun request(context: Context, code: String) {
        if (session != null) {
            session?.minimized = false
            if (DocumentViewer.path != null) DocumentViewer.minimized = true
            return
        }
        pending = code
        if (PythonEngine.ready(context) && PythonEngine.prefs(context).getBoolean("skip", false)) accept()
    }
    fun accept() {
        session = PythonSession(pending ?: return)
        if (DocumentViewer.path != null) DocumentViewer.minimized = true
        pending = null
    }
}

@Composable
internal fun RunPythonButton(path: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    IconButton(onClick = {
        scope.launch {
            val text = withContext(Dispatchers.IO) { runCatching { File(path).also { require(it.length() <= 2097152) }.readText() }.getOrNull() }
            if (text != null) PythonConsole.request(context, text)
        }
    }) { Icon(Icons.Rounded.PlayArrow, stringResource(R.string.python_run)) }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun InstallStatus() {
    PythonEngine.progress?.let {
        LinearWavyProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
    }
    PythonEngine.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

@Composable
internal fun PythonSettings(graph: AppGraph) {
    val context = LocalContext.current.applicationContext
    val prefs = remember { PythonEngine.prefs(context) }
    var name by remember { mutableStateOf("") }
    val ready = remember(PythonEngine.revision) { PythonEngine.ready(context) }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Python 3.14 · Pyodide " + PythonEngine.release, style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.python_description))
        Button(enabled = PythonEngine.progress == null && PythonConsole.session == null, onClick = { PythonEngine.install(context) }) {
            Text(stringResource(if (ready) R.string.python_refresh else R.string.update_download))
        }
        InstallStatus()
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.pixelgram.android.update.UpdateButton(graph)
            Text(stringResource(R.string.python_updates))
        }
        for ((key, title) in listOf("command" to R.string.python_command, "skip" to R.string.python_skip)) {
            var checked by remember(key) { mutableStateOf(prefs.getBoolean(key, false)) }
            ListItem(trailingContent = { Switch(checked = checked, onCheckedChange = {
                prefs.edit().putBoolean(key, it).apply()
                checked = it
            }) }) { Text(stringResource(title)) }
        }
        if (ready) {
            OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(stringResource(R.string.python_package)) })
            Button(enabled = name.isNotBlank() && PythonEngine.progress == null, onClick = { PythonEngine.packages(context, name.split(",")) }) {
                Text(stringResource(R.string.update_install))
            }
            val installed = remember(PythonEngine.revision) { PythonEngine.directory(context).list().orEmpty().filter { it.endsWith(".whl") } }
            installed.sorted().forEach { Text(it.substringBefore("-cp").substringBefore("-py3")) }
        }
    }
}

@Composable
internal fun PythonHost(graph: AppGraph) {
    val context = LocalContext.current.applicationContext
    if (PythonConsole.pending != null && !com.pixelgram.android.feature.security.PasscodeLock.locked) {
        var skip by remember { mutableStateOf(false) }
        val ready = remember(PythonEngine.revision) { PythonEngine.ready(context) }
        AlertDialog(
            onDismissRequest = { PythonConsole.pending = null },
            icon = { Icon(androidx.compose.ui.res.painterResource(R.drawable.python_logo), null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text(stringResource(R.string.python_run)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(if (ready) R.string.python_warning else R.string.python_description), style = MaterialTheme.typography.bodyMedium)
                    InstallStatus()
                    if (ready) Row(
                        Modifier.fillMaxWidth()
                            .toggleable(skip, role = androidx.compose.ui.semantics.Role.Checkbox, onValueChange = { skip = it })
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Checkbox(checked = skip, onCheckedChange = null)
                        Text(stringResource(R.string.python_skip))
                    }
                }
            },
            confirmButton = {
                Button(enabled = PythonEngine.progress == null, onClick = {
                    if (ready) {
                        PythonEngine.prefs(context).edit().putBoolean("skip", skip).apply()
                        PythonConsole.accept()
                    } else PythonEngine.install(context)
                }) { Text(stringResource(if (ready) R.string.python_run else R.string.update_download)) }
            },
            dismissButton = { TextButton(onClick = { PythonConsole.pending = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    val session = PythonConsole.session ?: return
    LaunchedEffect(session) {
        session.start(context)
        while (isActive) {
            session.poll()
            delay(if (session.minimized) 500 else 100)
        }
    }
    var request by remember(session) { mutableStateOf<Int?>(null) }
    LaunchedEffect(PythonEngine.revision, request) {
        if (request != null && request != PythonEngine.revision && session.missing.isNotEmpty()) {
            request = null
            session.resume()
        }
    }
    val scroll = rememberScrollState()
    var input by remember(session) { mutableStateOf("") }
    PanelDialog(session.minimized, { session.minimized = true }, edgeToEdge = false) {
        Column(Modifier.fillMaxSize().background(Color.Black).imePadding().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Python", Modifier.weight(1f), color = Color.White)
                CompositionLocalProvider(LocalContentColor provides Color.White) { MinimizeButton { session.minimized = true } }
                IconButton(onClick = { PythonConsole.close() }) { Icon(Icons.Rounded.Close, stringResource(R.string.action_close), tint = Color.White) }
            }
            val style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily(Font(R.font.terminal_mono)), color = Color.White)
            LaunchedEffect(session.output, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
            Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)) {
                SelectionContainer { Text(session.output, style = style) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(input, { input = it }, Modifier.weight(1f), textStyle = style, enabled = session.ready || session.reading,
                    colors = OutlinedTextFieldDefaults.colors(cursorColor = Color.White, focusedBorderColor = Color.White))
                IconButton(enabled = session.ready || session.reading, onClick = { session.submit(input); input = "" }) {
                    Icon(Icons.Rounded.PlayArrow, stringResource(R.string.python_run), tint = Color.White)
                }
            }
        }
    }
    if (!session.minimized && !com.pixelgram.android.feature.security.PasscodeLock.locked && session.missing.isNotEmpty()) AlertDialog(
        onDismissRequest = { PythonConsole.close() },
        title = { Text(stringResource(R.string.python_package)) },
        text = { Column { Text(session.missing.joinToString()); InstallStatus() } },
        confirmButton = {
            Button(enabled = PythonEngine.progress == null, onClick = {
                request = PythonEngine.revision
                PythonEngine.packages(context, session.missing)
            }) { Text(stringResource(R.string.update_install)) }
        },
        dismissButton = { TextButton(onClick = { PythonConsole.close() }) { Text(stringResource(R.string.action_cancel)) } },
    )
}
