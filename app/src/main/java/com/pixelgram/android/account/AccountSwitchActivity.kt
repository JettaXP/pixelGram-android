package com.pixelgram.android.account

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.os.RemoteException
import com.pixelgram.android.MainActivity

class AccountSwitchActivity : Activity() {
    private val previousExited = IBinder.DeathRecipient { runOnUiThread { launchMain() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val previous = intent.extras?.getBinder("previous")
        try {
            if (previous == null) launchMain() else previous.linkToDeath(previousExited, 0)
        } catch (_: RemoteException) {
            launchMain()
        }
    }

    private fun launchMain() {
        if (isFinishing || isDestroyed) return
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: Intent(this, MainActivity::class.java)
        startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    companion object {
        fun inSwitchProcess(context: Context): Boolean {
            val name = if (android.os.Build.VERSION.SDK_INT >= 28) Application.getProcessName()
            else java.io.File("/proc/self/cmdline").readText().substringBefore('\u0000')
            return name == "${context.packageName}:switch"
        }
    }
}
