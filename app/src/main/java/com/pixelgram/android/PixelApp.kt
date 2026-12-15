package com.pixelgram.android

import android.app.Application
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class PixelApp : Application() {
    lateinit var graph: AppGraph
        private set

    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    override fun onCreate() {
        androidx.compose.foundation.ComposeFoundationFlags.isNewContextMenuEnabled = false
        super.onCreate()
        if (com.pixelgram.android.account.AccountSwitchActivity.inSwitchProcess(this)) return
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val log = "pixelGram ${BuildConfig.VERSION_NAME} · Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MODEL}\n" + android.util.Log.getStackTraceString(error)
            runCatching { java.io.File(filesDir, CrashFile).writeText(log) }
            deliverCrash(log)
            previous?.uncaughtException(thread, error)
        }
        Thread {
            val saved = runCatching { java.io.File(filesDir, CrashFile).takeIf { it.isFile }?.readText() }.getOrNull()
            if (saved != null) deliverCrash(saved)
        }.start()
        graph = AppGraph(this)
        com.pixelgram.android.notify.startPush(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var started = 0
            override fun onActivityStarted(activity: android.app.Activity) {
                started++
                com.pixelgram.android.notify.AppVisibility.foreground = true
            }
            override fun onActivityStopped(activity: android.app.Activity) {
                started = (started - 1).coerceAtLeast(0)
                com.pixelgram.android.notify.AppVisibility.foreground = started > 0
            }
            override fun onActivityCreated(activity: android.app.Activity, state: android.os.Bundle?) = Unit
            override fun onActivityResumed(activity: android.app.Activity) = Unit
            override fun onActivityPaused(activity: android.app.Activity) = Unit
            override fun onActivitySaveInstanceState(activity: android.app.Activity, state: android.os.Bundle) = Unit
            override fun onActivityDestroyed(activity: android.app.Activity) = Unit
        })
        graph.scope.launch {
            graph.appearance.state.map { it.keepAlive }.distinctUntilChanged().collect { enabled ->
                com.pixelgram.android.notify.KeepAliveService.apply(this@PixelApp, enabled)
            }
        }
    }
    private fun deliverCrash(log: String) {
        if (CrashEndpoint.isBlank()) return
        if (!com.pixelgram.android.feature.settings.DebugFlags.get(this, "auto_send_crash")) return
        val sentFile = java.io.File(filesDir, CrashSentFile)
        val hash = log.hashCode()
        if (runCatching { sentFile.readText().toIntOrNull() }.getOrNull() == hash) return
        runCatching {
            val connection = java.net.URL(CrashEndpoint).openConnection() as java.net.HttpURLConnection
            connection.requestMethod = "POST"
            connection.connectTimeout = 1500
            connection.readTimeout = 1500
            connection.doOutput = true
            connection.setRequestProperty("X-Pixel-Crash", "pixelgram-crash")
            connection.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
            connection.outputStream.use { it.write(log.toByteArray()) }
            val code = connection.responseCode
            connection.disconnect()
            if (code in 200..299) {
                sentFile.writeText(hash.toString())
                java.io.File(filesDir, CrashFile).delete()
            }
        }
    }
}

const val CrashFile = "last_crash.txt"
private const val CrashSentFile = "crash_sent.txt"
private const val CrashEndpoint = "https://pixelgram-banners.j377ax.workers.dev/crash"
