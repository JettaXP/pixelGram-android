package com.pixelgram.android.account

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Immutable

@Immutable
data class SavedAccount(val id: Int, val name: String, val phone: String, val userId: Long, val photo: String? = null)

object Accounts {
    private const val Prefs = "accounts"

    private fun prefs(context: Context) = context.getSharedPreferences(Prefs, Context.MODE_PRIVATE)

    fun active(context: Context): Int = prefs(context).getInt("active", 0)

    fun ids(context: Context): List<Int> =
        prefs(context).getString("ids", null)?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.isNotEmpty() } ?: listOf(0)

    fun all(context: Context): List<SavedAccount> = ids(context).map { id ->
        val p = prefs(context)
        SavedAccount(id, p.getString("name_$id", "").orEmpty(), p.getString("phone_$id", "").orEmpty(), p.getLong("user_$id", 0L), p.getString("photo_$id", null)?.takeIf { java.io.File(it).exists() })
    }

    fun databaseDir(id: Int): String = if (id == 0) "tdlib" else "tdlib-$id"

    fun filesDir(id: Int): String = if (id == 0) "tdlib-files" else "tdlib-files-$id"

    fun remember(context: Context, id: Int, name: String, phone: String, userId: Long, photo: String? = null) {
        if (id !in ids(context)) return
        val edit = prefs(context).edit().putString("name_$id", name).putString("phone_$id", phone).putLong("user_$id", userId)
        if (photo != null) {
            val copy = java.io.File(context.filesDir, "account-photos/$id.jpg")
            val stored = runCatching {
                copy.parentFile?.mkdirs()
                java.io.File(photo).copyTo(copy, overwrite = true)
                copy.absolutePath
            }.getOrDefault(photo)
            edit.putString("photo_$id", stored)
        }
        edit.apply()
    }

    fun drawerOpen(context: Context): Boolean = prefs(context).getBoolean("drawer_open", true)

    fun setDrawerOpen(context: Context, open: Boolean) {
        prefs(context).edit().putBoolean("drawer_open", open).apply()
    }

    fun add(context: Context) {
        val ids = ids(context)
        val next = (ids.maxOrNull() ?: 0) + 1
        prefs(context).edit().putString("ids", (ids + next).joinToString(",")).putInt("previous", active(context)).apply()
        switchTo(context, next)
    }

    fun canCancelAdd(context: Context): Boolean {
        val id = active(context)
        return prefs(context).getLong("user_$id", 0L) == 0L && ids(context).any { it != id && prefs(context).getLong("user_$it", 0L) != 0L }
    }

    fun cancelAdd(context: Context) {
        if (!canCancelAdd(context)) return
        val id = active(context)
        val rest = ids(context) - id
        val previous = prefs(context).getInt("previous", rest.first()).takeIf { it in rest } ?: rest.first()
        prefs(context).edit().putString("ids", rest.joinToString(",")).apply()
        runCatching {
            java.io.File(context.filesDir, databaseDir(id)).deleteRecursively()
            java.io.File(context.filesDir, filesDir(id)).deleteRecursively()
        }
        switchTo(context, previous)
    }

    fun forgetActive(context: Context, id: Int) {
        if (active(context) != id) return
        val rest = ids(context) - id
        val p = prefs(context).edit().remove("name_$id").remove("phone_$id").remove("user_$id").remove("photo_$id")
        if (rest.isEmpty()) {
            p.putString("ids", "$id").apply()
        } else {
            p.putString("ids", rest.joinToString(",")).apply()
            switchTo(context, rest.first())
        }
    }

    @Synchronized
    fun switchTo(context: Context, id: Int) {
        if (id == active(context) || id !in ids(context)) return
        if (com.pixelgram.android.feature.security.PasscodeLock.enabled(context)) {
            if (com.pixelgram.android.feature.security.PasscodeLock.lockOnSwitch(context)) {
                com.pixelgram.android.feature.security.PasscodeLock.setLockNext(context, true)
            } else {
                com.pixelgram.android.feature.security.PasscodeLock.setSkipNext(context, true)
            }
        }
        prefs(context).edit().putInt("active", id).commit()
        val launch = Intent(context, AccountSwitchActivity::class.java)
            .putExtras(android.os.Bundle().apply { putBinder("previous", android.os.Binder()) })
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(launch)
        Runtime.getRuntime().exit(0)
    }
}
