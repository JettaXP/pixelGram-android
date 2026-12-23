package com.pixelgram.android

import android.app.Application
import com.pixelgram.android.feature.settings.DebugFlags
import com.pixelgram.android.td.crashReport
import com.pixelgram.android.td.pendingCrash
import com.pixelgram.android.td.sendReport
import kotlinx.coroutines.flow.first
import org.drinkless.tdlib.TdApi
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

open class PixelApp : Application() {
    protected open fun createGraph() = AppGraph(this)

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
            runCatching {
                val account = com.pixelgram.android.account.Accounts.active(this)
                if (DebugFlags.get(this, "bot_crash_$account")) pendingCrash(this, account).writeText(crashReport(error))
            }
            previous?.uncaughtException(thread, error)
        }
        graph = createGraph()
        if (graph.offline) return
        graph.scope.launch {
            val account = graph.td.accountId
            val pending = pendingCrash(this@PixelApp, account)
            if (!pending.isFile) return@launch
            graph.td.authorizationState.first { it is TdApi.AuthorizationStateReady }
            if (!DebugFlags.get(this@PixelApp, "bot_crash_$account")) return@launch
            runCatching {
                val report = pending.readText()
                sendReport(this@PixelApp, graph.td, report, crash = true)
                if (pending.readText() == report) pending.delete()
            }
        }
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
}

const val CrashFile = "last_crash.txt"
