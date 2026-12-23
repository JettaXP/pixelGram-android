package com.pixelgram.android.update

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.pixelgram.android.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object Latest : UpdateState
    data class Available(val build: Int, val notes: String, val url: String, val size: Long, val version: String = build.toString()) : UpdateState
    data class Downloading(val build: Int, val progress: Float, val version: String = build.toString()) : UpdateState
    data class Ready(val build: Int, val file: File, val version: String = build.toString()) : UpdateState
    data class Failed(val message: String) : UpdateState
}

object Updater {
    private const val Release = "https://api.github.com/repos/JettaXP/pixelGram-android/releases/latest"
    private const val ReleaseTag = "https://api.github.com/repos/JettaXP/pixelGram-android/releases/tags/v"
    private const val ReleasePage = "https://github.com/JettaXP/pixelGram-android/releases"
    private val BuildPattern = Regex("build (\\d+)(?![.\\d])")

    var state by mutableStateOf<UpdateState>(UpdateState.Idle)
        private set
    var changelog by mutableStateOf<String?>(null)
        private set
    private var job: Job? = null

    private fun prefs(context: Context) = context.getSharedPreferences("updater", Context.MODE_PRIVATE)

    fun checkChangelog(context: Context, scope: CoroutineScope) {
        val p = prefs(context)
        if (p.getInt("seen", 0) >= BuildConfig.VERSION_CODE) return
        p.edit().putInt("seen", BuildConfig.VERSION_CODE).apply()
        scope.launch {
            val body = withContext(Dispatchers.IO) {
                runCatching { JSONObject(get(ReleaseTag + BuildConfig.VERSION_NAME)).optString("body").trim() }.getOrNull()
            }
            if (body.isNullOrBlank()) return@launch
            val cut = body.indexOf("Changes since")
            changelog = (if (cut >= 0) body.substring(cut).substringAfter('\n') else body).trim().ifBlank { body }
        }
    }

    fun dismissChangelog() {
        changelog = null
    }

    fun check(context: Context, scope: CoroutineScope) {
        if (state is UpdateState.Ready || state is UpdateState.Checking || state is UpdateState.Downloading) return
        state = UpdateState.Checking
        job = scope.launch {
            val started = System.currentTimeMillis()
            val result = withContext(Dispatchers.IO) {
                val arm64 = Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a"
                runCatching { release(JSONObject(get(Release)), arm64) }
                    .recoverCatching { webRelease(get("$ReleasePage/latest"), arm64, ::get) }
                    .getOrElse { UpdateState.Failed(it.message ?: "error") }
            }
            kotlinx.coroutines.delay((MinCheckMs - (System.currentTimeMillis() - started)).coerceAtLeast(0))
            state = result
            if (result is UpdateState.Available) download(context.applicationContext, scope, automatic = true)
        }
    }

    private const val MinCheckMs = 700L

    private fun apk(arm64: Boolean, exists: (String) -> Boolean): String {
        if (arm64 && exists("pixelGram-android-arm64.apk")) return "pixelGram-android-arm64.apk"
        check(exists("pixelGram-android.apk")) { "Missing Android APK" }
        return "pixelGram-android.apk"
    }

    internal fun release(json: JSONObject, arm64: Boolean): UpdateState {
        val body = json.getString("body")
        val build = requireNotNull(BuildPattern.find(body)).groupValues[1].toInt()
        if (build <= BuildConfig.VERSION_CODE) return UpdateState.Latest
        val version = json.getString("tag_name").removePrefix("v")
        require(version.matches(Regex("""\d+\.\d+\.\d+""")))
        val assets = json.getJSONArray("assets")
        val sizes = (0 until assets.length()).map { assets.getJSONObject(it) }.associate { it.getString("name") to it.optLong("size") }
        val name = apk(arm64, sizes::containsKey)
        return UpdateState.Available(build, body.substringAfter('\n', "").trim(), "$ReleasePage/download/v$version/$name", sizes.getValue(name), version)
    }

    internal fun webRelease(page: String, arm64: Boolean, fetch: (String) -> String): UpdateState {
        val match = requireNotNull(Regex("""build (\d+) · pixelGram Android (\d+\.\d+\.\d+) \(""").find(page))
        val build = match.groupValues[1].toInt()
        if (build <= BuildConfig.VERSION_CODE) return UpdateState.Latest
        val version = match.groupValues[2]
        val assets = fetch("$ReleasePage/expanded_assets/v$version")
        val name = apk(arm64) { assets.contains("href=\"/JettaXP/pixelGram-android/releases/download/v$version/$it\"") }
        return UpdateState.Available(build, "", "$ReleasePage/download/v$version/$name", 0, version)
    }

    fun download(context: Context, scope: CoroutineScope, automatic: Boolean = false) {
        val available = state as? UpdateState.Available ?: return
        val dm = context.getSystemService(DownloadManager::class.java) ?: run { state = UpdateState.Failed("no download manager"); return }
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val target = File(dir, "pixelGram-${available.build}.apk")
        val request = DownloadManager.Request(Uri.parse(available.url))
            .setTitle(context.getString(com.pixelgram.android.R.string.update_downloading, available.version))
            .setDescription(context.getString(com.pixelgram.android.R.string.update_notification_text))
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(!automatic)
            .setAllowedOverRoaming(!automatic)
        if (context.getExternalFilesDir(null) != null) request.setDestinationInExternalFilesDir(context, null, "updates/pixelGram-${available.build}.apk")
        else request.setDestinationUri(Uri.fromFile(target))
        val id = runCatching { dm.enqueue(request) }.getOrElse { state = UpdateState.Failed(it.message.orEmpty()); return }
        prefs(context).edit().remove("completed").putLong("id", id).putInt("build", available.build).putString("version", available.version).apply()
        state = UpdateState.Downloading(available.build, 0f, available.version)
        poll(context, scope)
    }

    fun resume(context: Context, scope: CoroutineScope) {
        if (state is UpdateState.Downloading || state is UpdateState.Ready) return
        val p = prefs(context)
        val build = p.getInt("build", 0)
        if (build <= BuildConfig.VERSION_CODE) return
        if (p.getLong("id", 0L) == 0L) {
            val file = File(context.getExternalFilesDir(null) ?: context.filesDir, "updates/pixelGram-$build.apk")
            if (p.getInt("completed", 0) == build && file.length() > 0) {
                state = UpdateState.Ready(build, file, p.getString("version", null) ?: build.toString())
            }
            return
        }
        val version = p.getString("version", build.toString()) ?: build.toString()
        state = UpdateState.Downloading(build, 0f, version)
        poll(context, scope)
    }

    private fun poll(context: Context, scope: CoroutineScope) {
        val p = prefs(context)
        val id = p.getLong("id", 0L)
        if (id == 0L) return
        val build = p.getInt("build", 0)
        val version = p.getString("version", build.toString()) ?: build.toString()
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "updates")
        val target = File(dir, "pixelGram-$build.apk")
        job = scope.launch {
            val dm = context.getSystemService(DownloadManager::class.java) ?: return@launch
            while (kotlinx.coroutines.currentCoroutineContext().isActive) {
                val query = withContext(Dispatchers.IO) {
                    runCatching {
                        val cursor = dm.query(DownloadManager.Query().setFilterById(id))
                        cursor.use {
                            if (!it.moveToFirst()) return@runCatching null
                            val status = it.getInt(it.getColumnIndex(DownloadManager.COLUMN_STATUS))
                            val done = it.getLong(it.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                            val total = it.getLong(it.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                            Triple(status, done, total)
                        }
                    }.getOrNull()
                }
                if (query == null) {
                    state = UpdateState.Failed("download lost")
                    p.edit().remove("id").apply()
                    break
                }
                val (status, done, total) = query
                if (status == DownloadManager.STATUS_SUCCESSFUL && target.length() > 0) {
                    state = UpdateState.Ready(build, target, version)
                    p.edit().remove("id").putInt("completed", build).apply()
                    break
                }
                if (status == DownloadManager.STATUS_FAILED || status == DownloadManager.STATUS_SUCCESSFUL) {
                    state = UpdateState.Failed("download failed")
                    p.edit().remove("id").apply()
                    dm.remove(id)
                    break
                }
                if (total > 0) state = UpdateState.Downloading(build, (done.toFloat() / total).coerceIn(0f, 1f), version)
                kotlinx.coroutines.delay(500)
            }
        }
    }

    fun install(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun cancel(context: Context) {
        val p = prefs(context)
        val id = p.getLong("id", 0L)
        if (id != 0L) context.getSystemService(DownloadManager::class.java)?.remove(id)
        File(context.getExternalFilesDir(null) ?: context.filesDir, "updates").listFiles()?.forEach { it.delete() }
        p.edit().remove("id").apply()
        job?.cancel()
        state = UpdateState.Idle
    }

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", if (url.startsWith(ReleasePage)) "text/html" else "application/vnd.github+json")
        conn.connectTimeout = 20_000
        conn.readTimeout = 20_000
        return try {
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
