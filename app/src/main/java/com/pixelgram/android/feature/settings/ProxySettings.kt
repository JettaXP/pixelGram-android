package com.pixelgram.android.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.ui.components.Icon
import com.pixelgram.android.ui.components.PressIconButton as IconButton
import com.pixelgram.android.ui.components.SettingsGroup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

internal object ProxyLink {
    var pending by mutableStateOf<TdApi.Proxy?>(null)
    var revision by mutableIntStateOf(0)
}

private fun TdApi.Proxy.protocol() = when (type) {
    is TdApi.ProxyTypeSocks5 -> "SOCKS5"
    is TdApi.ProxyTypeHttp -> "HTTP"
    is TdApi.ProxyTypeMtproto -> "MTProto"
    else -> "Web"
}

internal fun proxyAddressValid(host: String, port: String) =
    host.isNotBlank() && host.none { it.isWhitespace() || it in "/?#@" } && (port.toIntOrNull() ?: 0) in 1..65535

@Composable
internal fun ProxySection(graph: AppGraph) {
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<TdApi.AddedProxy>?>(null) }
    var error by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<TdApi.AddedProxy?>(null) }
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<TdApi.AddedProxy?>(null) }
    val delays = remember { mutableStateMapOf<Int, Int>() }
    fun refresh(action: suspend () -> Unit = {}) {
        if (busy) return
        busy = true
        error = false
        scope.launch {
            try {
                action()
                entries = graph.td.send(TdApi.GetProxies()).proxies.toList()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = true
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(ProxyLink.revision) { refresh() }
    SettingsGroup {
        Text(stringResource(R.string.proxy_note), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error) {
            Text(stringResource(R.string.proxy_error), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { refresh() }) { Text(stringResource(R.string.username_details_retry)) }
        }
        entries?.let { proxies ->
            val active = proxies.any { it.isEnabled }
            ListItem(
                headlineContent = { Text(stringResource(R.string.proxy_use)) },
                trailingContent = {
                    Switch(checked = active, enabled = !busy, onCheckedChange = { enable ->
                        if (!enable) refresh { graph.td.send(TdApi.DisableProxy()) }
                        else if (proxies.isEmpty()) adding = true
                        else refresh { graph.td.send(TdApi.EnableProxy(proxies.maxBy { it.lastUsedDate }.id)) }
                    })
                },
            )
            proxies.forEach { item ->
                val proxy = item.proxy
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = item.isEnabled, enabled = !busy, onClick = {
                                refresh { graph.td.send(TdApi.EnableProxy(item.id)) }
                            })
                            Column(Modifier.weight(1f)) {
                                Text("${proxy.server}:${proxy.port}", style = MaterialTheme.typography.titleMedium)
                                Text(proxy.protocol(), style = MaterialTheme.typography.bodySmall)
                            }
                            if (proxy.type !is TdApi.ProxyTypeWeb) IconButton(onClick = { editing = item }, enabled = !busy) {
                                Icon(Icons.Rounded.Edit, stringResource(R.string.action_edit))
                            }
                            IconButton(onClick = { removing = item }, enabled = !busy) {
                                Icon(Icons.Rounded.Delete, stringResource(R.string.action_delete))
                            }
                        }
                        TextButton(enabled = !busy, onClick = {
                            delays.remove(item.id)
                            refresh { delays[item.id] = (graph.td.send(TdApi.PingProxy(proxy)).seconds * 1000).toInt() }
                        }) {
                            Text(delays[item.id]?.let { stringResource(R.string.proxy_latency, it) } ?: stringResource(R.string.proxy_test))
                        }
                    }
                }
            }
        }
        FilledTonalButton(onClick = { adding = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.proxy_add))
        }
    }
    if (adding || editing != null) {
        ProxyEditor(graph, editing, null, onDismiss = { adding = false; editing = null }) {
            adding = false
            editing = null
            delays.clear()
            refresh()
        }
    }
    removing?.let { item ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.proxy_delete)) },
            text = { Text("${item.proxy.server}:${item.proxy.port}") },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.action_cancel)) } },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    refresh { graph.td.send(TdApi.RemoveProxy(item.id)) }
                }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
            },
        )
    }
}

@Composable
internal fun ProxyLinkHost(graph: AppGraph) {
    ProxyLink.pending?.let { proxy ->
        key(proxy) {
            ProxyEditor(graph, null, proxy, { ProxyLink.pending = null }) {
                ProxyLink.pending = null
                ProxyLink.revision++
            }
        }
    }
}

@Composable
private fun ProxyEditor(graph: AppGraph, item: TdApi.AddedProxy?, link: TdApi.Proxy?, onDismiss: () -> Unit, saved: () -> Unit) {
    val initial = link ?: item?.proxy
    val socks = initial?.type as? TdApi.ProxyTypeSocks5
    val http = initial?.type as? TdApi.ProxyTypeHttp
    var protocol by remember { mutableStateOf(initial?.protocol() ?: "SOCKS5") }
    var host by remember { mutableStateOf(initial?.server.orEmpty()) }
    var port by remember { mutableStateOf(initial?.port?.toString().orEmpty()) }
    var user by remember { mutableStateOf((socks?.username ?: http?.username).orEmpty()) }
    var password by remember { mutableStateOf((socks?.password ?: http?.password).orEmpty()) }
    var secret by remember { mutableStateOf((initial?.type as? TdApi.ProxyTypeMtproto)?.secret.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        icon = { Icon(Icons.Rounded.Public, null) },
        title = { Text(stringResource(if (item == null) R.string.proxy_add else R.string.action_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (link != null) {
                    Text("$protocol · $host:$port", style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.proxy_note))
                } else {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("SOCKS5", "MTProto", "HTTP").forEach { name ->
                            FilterChip(selected = protocol == name, onClick = { protocol = name }, label = { Text(name) })
                        }
                    }
                    OutlinedTextField(host, { host = it.trim() }, singleLine = true, label = { Text(stringResource(R.string.proxy_host)) })
                    OutlinedTextField(port, { port = it.filter(Char::isDigit) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text(stringResource(R.string.proxy_port)) })
                    if (protocol == "MTProto") {
                        OutlinedTextField(secret, { secret = it.trim() }, singleLine = true, visualTransformation = PasswordVisualTransformation(), label = { Text(stringResource(R.string.proxy_secret)) })
                    } else {
                        OutlinedTextField(user, { user = it }, singleLine = true, label = { Text(stringResource(R.string.proxy_user)) })
                        OutlinedTextField(password, { password = it }, singleLine = true, visualTransformation = PasswordVisualTransformation(), label = { Text(stringResource(R.string.proxy_password)) })
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (failed) Text(stringResource(R.string.proxy_error), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        confirmButton = {
            TextButton(enabled = !busy && proxyAddressValid(host, port) && (protocol != "MTProto" || secret.isNotBlank()), onClick = {
                val proxy = link ?: TdApi.Proxy(host, port.toInt(), when (protocol) {
                    "MTProto" -> TdApi.ProxyTypeMtproto(secret)
                    "HTTP" -> TdApi.ProxyTypeHttp(user, password, http?.httpOnly ?: false)
                    else -> TdApi.ProxyTypeSocks5(user, password)
                })
                busy = true
                failed = false
                scope.launch {
                    try {
                        if (item == null) graph.td.send(TdApi.AddProxy(proxy, true, ""))
                        else graph.td.send(TdApi.EditProxy(item.id, proxy, item.isEnabled, item.comment))
                        saved()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failed = true
                    } finally {
                        busy = false
                    }
                }
            }) { Text(stringResource(if (item == null) R.string.proxy_connect else R.string.action_save)) }
        },
    )
}
