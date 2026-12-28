package com.pixelgram.wear

import android.app.*
import android.content.*
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.material3.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.drinkless.tdlib.TdApi as T

private const val CHANNEL = "messages"
private const val RESPONSE = "response"

@Composable
internal fun NotificationSwitch(bot: WatchTelegram) {
    val context = LocalContext.current
    val manager = context.getSystemService(NotificationManager::class.java)
    var enabled by remember { mutableStateOf(manager.areNotificationsEnabled() && bot.prefs.getBoolean(CHANNEL, true)) }
    fun set(value: Boolean) {
        enabled = value
        bot.prefs.edit().putBoolean(CHANNEL, value).apply()
        if (!value) manager.cancelAll()
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { set(it) }
    SwitchButton(enabled, { value ->
        if (value && !manager.areNotificationsEnabled()) {
            if (Build.VERSION.SDK_INT >= 33) request.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            else context.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else set(value)
    }, Modifier.fillMaxWidth(), icon = { Icon(Icons.Rounded.Notifications, null) },
        label = { Text(tr("Notifications", "Уведомления")) })
}

internal class WatchNotifications(private val context: Context, private val bot: WatchTelegram) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    fun clear() = manager.cancelAll()
    suspend fun update(event: T.UpdateNotificationGroup) {
        val group = event.notificationGroupId
        if (event.totalCount == 0) { manager.cancel(group); return }
        if (!manager.areNotificationsEnabled() || !bot.prefs.getBoolean(CHANNEL, true) ||
            event.chatId == bot.activeChat || event.addedNotifications.isEmpty()) return
        val latest = event.addedNotifications.last()
        val type = latest.type as? T.NotificationTypeNewMessage ?: return
        val message = type.message
        if (message.isOutgoing) return
        val owner = bot.me?.id ?: return
        val room = try { bot.room(event.chatId) } catch (_: Exception) { return }
        val ru = context.watchRussian()
        manager.createNotificationChannel(NotificationChannel(CHANNEL, if (ru) "Сообщения" else "Messages", NotificationManager.IMPORTANCE_DEFAULT))
        val intent = Intent(context, MainActivity::class.java).putExtra("openChat", room.id).putExtra("owner", owner)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val preview = if (type.showPreview && bot.prefs.getBoolean("previews", true) && message.selfDestructType == null)
            summary(message.content, ru).take(300) else if (ru) "Новое сообщение" else "New message"
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_pixelgram).setCategory(Notification.CATEGORY_MESSAGE)
            .setContentTitle(room.title).setContentText(preview).setStyle(Notification.BigTextStyle().bigText(preview))
            .setVisibility(Notification.VISIBILITY_PRIVATE).setNumber(event.totalCount)
            .setAutoCancel(true).setLocalOnly(true).setOnlyAlertOnce(latest.isSilent)
            .setContentIntent(PendingIntent.getActivity(context, group, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        if (room.writable && message.topicId == null) {
            val label = if (ru) "Ответить" else "Reply"
            val reply = Intent(context, NotificationReply::class.java)
                .putExtra("owner", owner).putExtra("chat", room.id).putExtra("message", message.id).putExtra("group", group)
            val action = PendingIntent.getBroadcast(context, group, reply, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            builder.addAction(Notification.Action.Builder(null, label, action)
                .addRemoteInput(RemoteInput.Builder(RESPONSE).setLabel(label).build())
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).build())
        }
        if (bot === WatchTelegram.get(context) && bot.activeChat != room.id) manager.notify(group, builder.build())
    }
}

class NotificationReply : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val body = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(RESPONSE)?.toString()?.trim().orEmpty()
        if (body.isEmpty()) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                val bot = WatchTelegram.get(context)
                withTimeout(8000) {
                    snapshotFlow { bot.stage }.first { it == "ready" }
                    if (bot.me?.id != intent.getLongExtra("owner", 0)) return@withTimeout
                    val room = bot.room(intent.getLongExtra("chat", 0))
                    if (!room.writable) return@withTimeout
                    bot.post(room, body, intent.getLongExtra("message", 0))
                    context.getSystemService(NotificationManager::class.java).cancel(intent.getIntExtra("group", 0))
                }
            } catch (_: Exception) {
                android.widget.Toast.makeText(context, if (context.watchRussian()) "Ответ не отправлен" else "Reply failed", android.widget.Toast.LENGTH_SHORT).show()
            } finally { pending.finish() }
        }
    }
}
