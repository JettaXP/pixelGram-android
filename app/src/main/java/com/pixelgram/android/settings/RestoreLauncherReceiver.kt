package com.pixelgram.android.settings

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.pixelgram.android.PixelApp
import kotlinx.coroutines.launch

class RestoreLauncherReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val graph = (context.applicationContext as PixelApp).graph
        val pending = goAsync()
        graph.scope.launch {
            try {
                restoreIfMissing(context, graph.appearance)
            } finally {
                pending.finish()
            }
        }
    }

    internal suspend fun restoreIfMissing(context: Context, appearance: AppearanceStore) {
        val pm = context.packageManager
        val aliases = listOf("LauncherDefault", "LauncherDynamic") + LauncherIcon.entries.map { it.alias }
        fun component(alias: String) = ComponentName(context, "com.pixelgram.android.$alias")
        if (aliases.all { pm.getComponentEnabledSetting(component(it)) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED }) {
            val preferred = runCatching { appearance.savedLauncherAlias() }.getOrDefault("LauncherDefault")
            pm.setComponentEnabledSetting(component(preferred), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        }
    }
}
