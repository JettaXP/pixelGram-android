package com.pixelgram.android.feature.chat

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.focusRequester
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
        val idle = PythonEngine.progress == null && PythonConsole.session == null
        var remove by remember { mutableStateOf(false) }
        if (PythonEngine.directory(context).list().orEmpty().isNotEmpty()) {
            OutlinedButton(enabled = idle, onClick = { remove = true }) { Text(stringResource(R.string.action_delete) + " Python") }
        }
        if (remove) AlertDialog(
            onDismissRequest = { remove = false },
            title = { Text(stringResource(R.string.python_remove)) },
            confirmButton = { Button(enabled = idle, onClick = {
                remove = false
                PythonEngine.remove(context, null)
            }) { Text(stringResource(R.string.action_delete)) } },
            dismissButton = { OutlinedButton(onClick = { remove = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
        for ((key, title) in listOf("command" to R.string.python_command, "skip" to R.string.python_skip)) {
            var checked by remember(key, PythonEngine.revision) { mutableStateOf(prefs.getBoolean(key, false)) }
            ListItem(trailingContent = { Switch(checked = checked, onCheckedChange = {
                prefs.edit().putBoolean(key, it).apply()
                checked = it
            }) }) { Text(stringResource(title)) }
        }
        if (ready) {
            val libraries by produceState(emptyList<PythonEngine.Library>(), PythonEngine.revision) {
                value = withContext(Dispatchers.IO) { runCatching { PythonEngine.libraries(context) }.getOrDefault(emptyList()) }
            }
            val installed = libraries.filter { it.installed }
            Text(stringResource(R.string.python_libraries) + " · " + installed.size, style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.python_package)) })
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                items(libraries.filter { it.name.contains(name.trim(), true) }, key = { it.name }) { lib ->
                    val required = installed.filter { lib.name in it.dependencies }
                    ListItem(
                        supportingContent = { Text(listOf(lib.version, required.joinToString { it.name }).filter { it.isNotBlank() }.joinToString(" · ")) },
                        trailingContent = {
                            IconButton(enabled = idle && (!lib.installed || required.isEmpty()), onClick = {
                                if (lib.installed) PythonEngine.remove(context, lib) else PythonEngine.packages(context, listOf(lib.name))
                            }) {
                                Icon(if (lib.installed) Icons.Rounded.Delete else Icons.Rounded.Add,
                                    stringResource(if (lib.installed) R.string.action_delete else R.string.update_install))
                            }
                        },
                    ) { Text(lib.name) }
                }
            }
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
            dismissButton = { OutlinedButton(onClick = { PythonConsole.pending = null }) { Text(stringResource(R.string.action_cancel)) } },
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
            val focus = remember { androidx.compose.ui.focus.FocusRequester() }
            val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
            val editable = session.ready || session.reading
            Box(Modifier.weight(1f).fillMaxWidth().clickable {
                focus.requestFocus()
                keyboard?.show()
            }.verticalScroll(scroll)) {
                androidx.compose.foundation.text.BasicTextField(
                    value = input,
                    onValueChange = { value ->
                        if (editable && '\n' in value) {
                            session.submit(value.substringBefore('\n'))
                            input = ""
                        } else input = value
                    },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    textStyle = style,
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = {
                        if (session.ready || session.reading) {
                            session.submit(input)
                            input = ""
                        }
                    }),
                    decorationBox = { field -> Column {
                        Text(session.output, style = style)
                        field()
                    } },
                )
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
        dismissButton = { OutlinedButton(onClick = { PythonConsole.close() }) { Text(stringResource(R.string.action_cancel)) } },
    )
}
