package com.pixelgram.wear

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.core.content.FileProvider
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.net.URL

private const val repo = "JettaXP/pixelGram-android"
private const val tag = "wear-preview"

private fun readUrl(address: String) = URL(address).openConnection().apply {
    connectTimeout = 10000
    readTimeout = 30000
    setRequestProperty("User-Agent", "pixelGram-Wear")
}.getInputStream()

private fun latest(): Int {
    val json = readUrl("https://api.github.com/repos/$repo/releases/tags/$tag").bufferedReader().use { it.readText() }
    val assets = JSONObject(json).getJSONArray("assets")
    return (0 until assets.length()).mapNotNull { i ->
        Regex("pixelGram-Wear-(\\d+)\\.apk").matchEntire(assets.getJSONObject(i).getString("name"))?.groupValues?.get(1)?.toInt()
    }.maxOrNull() ?: error("No APK")
}

@Suppress("DEPRECATION")
private fun fetch(context: Context, version: Int): File {
    val file = File(File(context.cacheDir, "updates").apply { mkdirs() }, "wear.apk")
    readUrl("https://github.com/$repo/releases/download/$tag/pixelGram-Wear-$version.apk").use { input ->
        file.outputStream().use { output -> input.copyTo(output) }
    }
    val pm = context.packageManager
    val apk = requireNotNull(pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES))
    val current = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    check(apk.packageName == current.packageName && apk.longVersionCode == version.toLong() && apk.longVersionCode > current.longVersionCode)
    check(apk.signingInfo!!.apkContentsSigners.toSet() == current.signingInfo!!.apkContentsSigners.toSet())
    return file
}

@Composable
internal fun UpdatePage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val code = version
    Page {
        item { Text("pixelGram ${BuildConfig.VERSION_NAME} · ${BuildConfig.VERSION_CODE}", textAlign = TextAlign.Center) }
        if (failed) item { Text(tr("Update unavailable", "Обновление недоступно")) }
        if (busy) item { Text(tr("Loading…", "Загрузка…")) }
        else if (code == null || code <= BuildConfig.VERSION_CODE) {
            if (code != null) item { Text(tr("Up to date", "Установлена последняя версия")) }
            item { Entry(Icons.Rounded.Refresh, tr("Check for updates", "Проверить обновления")) {
                scope.launch {
                    busy = true
                    failed = false
                    try { version = withContext(Dispatchers.IO) { latest() } }
                    catch (_: Exception) { failed = true }
                    finally { busy = false }
                }
            } }
        } else item {
            Entry(Icons.Rounded.Download, tr("Install build $code", "Установить сборку $code")) {
                scope.launch {
                    busy = true
                    failed = false
                    try {
                        val target = if (!context.packageManager.canRequestPackageInstalls())
                            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                        else {
                            val file = withContext(Dispatchers.IO) { fetch(context, code) }
                            Intent(Intent.ACTION_VIEW).setDataAndType(FileProvider.getUriForFile(context, "${context.packageName}.updates", file),
                                "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) { failed = true }
                    finally { busy = false }
                }
            }
        }
    }
}
