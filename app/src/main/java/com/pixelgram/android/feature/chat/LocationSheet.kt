package com.pixelgram.android.feature.chat

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.location.LocationManagerCompat
import coil.compose.AsyncImage
import com.pixelgram.android.LocalGraph
import com.pixelgram.android.R
import com.pixelgram.android.ui.components.Icon
import kotlinx.coroutines.*
import org.drinkless.tdlib.TdApi
import kotlin.coroutines.resume
import kotlin.math.*

private val permissions = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

private fun Context.authorized() = permissions.any { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

@Suppress("DEPRECATION")
@android.annotation.SuppressLint("MissingPermission")
private suspend fun currentPoint(context: Context): TdApi.Location? {
    val manager = context.getSystemService(LocationManager::class.java) ?: return null
    if (!context.authorized()) return null
    val fine = context.checkSelfPermission(permissions.first()) == PackageManager.PERMISSION_GRANTED
    val providers = listOfNotNull(LocationManager.GPS_PROVIDER.takeIf { fine }, LocationManager.NETWORK_PROVIDER)
    for (provider in providers) {
        if (!runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)) continue
        val fix = withTimeoutOrNull(10000L) {
            suspendCancellableCoroutine<android.location.Location?> { continuation ->
                val signal = androidx.core.os.CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                try {
                    LocationManagerCompat.getCurrentLocation(manager, provider, signal, androidx.core.content.ContextCompat.getMainExecutor(context)) {
                        continuation.resume(it)
                    }
                } catch (_: SecurityException) {
                    continuation.resume(null)
                } catch (_: IllegalArgumentException) {
                    continuation.resume(null)
                }
            }
        }
        if (fix != null) return TdApi.Location(fix.latitude, fix.longitude, fix.accuracy.toDouble())
    }
    return null
}

internal fun mapPoint(center: TdApi.Location, dx: Double, dy: Double): TdApi.Location {
    val world = 256.0 * (1 shl 15)
    val x = center.longitude + dx * 360 / world
    val y = asinh(tan(Math.toRadians(center.latitude))) - dy * 2 * PI / world
    return TdApi.Location(Math.toDegrees(atan(sinh(y))).coerceIn(-85.051129, 85.051129), (x + 540) % 360 - 180, 0.0)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LocationSheet(controller: ChatController, dismiss: () -> Unit) {
    val context = LocalContext.current
    var request by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<TdApi.Location?>(null) }
    var dialog by remember { mutableStateOf(false) }
    var livePeriod by remember { mutableIntStateOf(0) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it.values.any { allowed -> allowed }) request++ else {
            busy = false
            failed = true
            livePeriod = 0
        }
    }
    LaunchedEffect(request) {
        busy = true
        failed = false
        if (!context.authorized()) {
            permission.launch(permissions)
            return@LaunchedEffect
        }
        val point = currentPoint(context)
        if (point == null) failed = true
        else if (livePeriod > 0) {
            controller.sendLocation(point, livePeriod)
            dismiss()
        } else selected = point
        livePeriod = 0
        busy = false
    }
    val point = selected
    val address by produceState<String?>(null, point) {
        value = null
        if (point != null) {
            delay(350)
            value = withContext(Dispatchers.IO) {
                runCatching {
                    @Suppress("DEPRECATION")
                    Geocoder(context).getFromLocation(point.latitude, point.longitude, 1)?.firstOrNull()?.getAddressLine(0)
                }.getOrNull()
            }
        }
    }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(400f / 280f), contentAlignment = Alignment.Center) {
                if (busy) CircularProgressIndicator()
                else if (failed || point == null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.geo_unavailable), Modifier.padding(16.dp))
                        TextButton(onClick = { request++ }) { Text(stringResource(R.string.username_details_retry)) }
                    }
                } else {
                    LocationMap(controller.chatId, point) { selected = it }
                    FilledTonalIconButton(onClick = { request++ }, modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp)) {
                        Icon(Icons.Rounded.MyLocation, stringResource(R.string.geo_center))
                    }
                }
            }
            Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val ready = !busy && !failed && point != null
                LocationAction(false, ready, stringResource(R.string.geo_point),
                    if (ready) address ?: "%.5f, %.5f".format(point.latitude, point.longitude) else null) {
                    if (point != null) {
                        controller.sendLocation(point, 0)
                        dismiss()
                    }
                }
                LocationAction(true, ready, stringResource(R.string.geo_share), stringResource(R.string.geo_updates)) { dialog = true }
            }
        }
    }
    if (dialog) {
        val ui by controller.state.collectAsState()
        LivePeriodDialog(ui.title, { dialog = false }) {
            dialog = false
            livePeriod = it
            busy = true
            request++
        }
    }
}

@Composable
private fun LocationMap(chatId: Long, point: TdApi.Location, choose: (TdApi.Location) -> Unit) {
    val graph = LocalGraph.current
    var file by remember(point) { mutableStateOf<TdApi.File?>(null) }
    var failed by remember(point) { mutableStateOf(false) }
    LaunchedEffect(point) {
        file = runCatching { graph.td.send(TdApi.GetMapThumbnailFile(point, 15, 400, 280, 2, chatId)) }.getOrNull()
        failed = file == null
    }
    val path = rememberFilePath(file)
    LaunchedEffect(file, path) {
        if (path == null && file != null) {
            graph.store.requestFileAsync(file!!.id)
            delay(12000)
            failed = true
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (path != null) {
            AsyncImage(path, stringResource(R.string.geo_map), contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize().pointerInput(point) {
                    detectTapGestures { tap ->
                        choose(mapPoint(point, (tap.x / size.width - 0.5) * 400, (tap.y / size.height - 0.5) * 280))
                    }
                })
            Icon(Icons.Rounded.Place, null, Modifier.offset(y = (-19).dp).size(44.dp), tint = MaterialTheme.colorScheme.error)
        } else if (failed) Text(stringResource(R.string.geo_no_map))
        else CircularProgressIndicator()
    }
}

@Composable
private fun LocationAction(live: Boolean, enabled: Boolean, title: String, subtitle: String?, click: () -> Unit) {
    val small = 4.dp
    val big = 20.dp
    val shape = if (live) androidx.compose.foundation.shape.RoundedCornerShape(small, small, big, big)
        else androidx.compose.foundation.shape.RoundedCornerShape(big, big, small, small)
    Surface(onClick = click, enabled = enabled, shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(shape = androidx.compose.foundation.shape.CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Icon(if (live) Icons.Rounded.MyLocation else Icons.Rounded.Place, null, Modifier.padding(10.dp))
            }
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun LivePeriodDialog(title: String, dismiss: () -> Unit, share: (Int) -> Unit) {
    val options = listOf(900 to R.string.live_15m, 3600 to R.string.live_1h, 28800 to R.string.live_8h, Int.MAX_VALUE to R.string.live_forever)
    var period by remember { mutableIntStateOf(900) }
    AlertDialog(
        onDismissRequest = dismiss,
        icon = { Icon(Icons.Rounded.MyLocation, null, Modifier.size(40.dp)) },
        title = { Text(stringResource(R.string.attach_live_location)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                Text(stringResource(R.string.geo_duration, title))
                options.forEach { (seconds, label) ->
                    Row(Modifier.fillMaxWidth().selectable(period == seconds, role = Role.RadioButton, onClick = { period = seconds }).heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(period == seconds, onClick = null)
                        Text(stringResource(label), Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.action_cancel)) } },
        confirmButton = { TextButton(onClick = { share(period) }) { Text(stringResource(R.string.action_share)) } },
    )
}
