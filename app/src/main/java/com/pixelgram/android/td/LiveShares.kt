package com.pixelgram.android.td

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import com.pixelgram.android.AppGraph
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi

internal data class LiveShare(val chatId: Long, val id: Long, val end: Long, val period: Int, val radius: Int)

internal fun TdApi.Message.liveShare(): LiveShare? {
    val live = content as? TdApi.MessageLiveLocation ?: return null
    if (!isOutgoing || live.expiresIn <= 0 || sendingState != null) return null
    val period = live.location.livePeriod
    val end = if (period == Int.MAX_VALUE) Long.MAX_VALUE else date.toLong() + period
    return LiveShare(chatId, id, end, period, live.location.proximityAlertRadius)
}

@Suppress("DEPRECATION")
@android.annotation.SuppressLint("MissingPermission")
private fun fixes(context: Context) = callbackFlow<Location> {
    val manager = context.getSystemService(LocationManager::class.java) ?: run {
        close()
        return@callbackFlow
    }
    val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val provider = listOfNotNull(
        LocationManager.GPS_PROVIDER.takeIf { fine },
        LocationManager.NETWORK_PROVIDER.takeIf { fine || coarse },
    ).firstOrNull { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
    if (provider == null) {
        close()
        return@callbackFlow
    }
    val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            trySend(location)
        }
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
        @Deprecated("Deprecated in Android")
        override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
    }
    try {
        manager.requestLocationUpdates(provider, 15_000L, 5f, listener, Looper.getMainLooper())
    } catch (_: SecurityException) {
        close()
        return@callbackFlow
    }
    awaitClose { manager.removeUpdates(listener) }
}.conflate()

internal suspend fun updateLiveShares(context: Context, graph: AppGraph) {
    graph.store.activeShares.collectLatest { shares ->
        val end = shares.maxOfOrNull { it.end } ?: return@collectLatest
        val timeout = if (end == Long.MAX_VALUE) Long.MAX_VALUE else end * 1000 - System.currentTimeMillis()
        withTimeoutOrNull(timeout) {
            fixes(context).collect { fix ->
                val point = TdApi.Location(fix.latitude, fix.longitude, fix.accuracy.toDouble())
                val heading = if (fix.hasBearing()) fix.bearing.toInt().let { if (it == 0) 360 else it } else 0
                for (share in shares) {
                    if (share.end <= System.currentTimeMillis() / 1000 || share !in graph.store.activeShares.value) continue
                    val live = TdApi.LiveLocation(point, share.period, heading, share.radius)
                    try {
                        graph.td.send(TdApi.EditMessageLiveLocation(share.chatId, share.id, null, live))
                    } catch (_: TdException) {
                        continue
                    }
                }
            }
        }
    }
}
