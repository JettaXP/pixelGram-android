package com.pixelgram.android.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.compose.ui.graphics.toArgb
import com.pixelgram.android.MainActivity
import com.pixelgram.android.PixelApp
import com.pixelgram.android.R
import com.pixelgram.android.td.TdClient
import com.pixelgram.android.td.TdStore
import com.pixelgram.android.td.contentPreview
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import java.util.concurrent.ConcurrentHashMap

internal fun acceptPush(account: Int, active: Int, expected: Long, receiver: Long) =
    account == active && expected != 0L && expected == receiver

internal class DeliveredMessages {
    private val recent = LinkedHashSet<Pair<Long, Long>>()

    fun firstDelivery(chatId: Long, messageId: Long): Boolean {
        if (!recent.add(chatId to messageId)) return false
        if (recent.size > 512) recent.remove(recent.first())
        return true
    }
}

object AppVisibility {
    @Volatile var foreground = false
    @Volatile var openChat = 0L
}

class Notifier(private val context: Context, private val td: TdClient, private val store: TdStore, scope: CoroutineScope) {
    private val manager = NotificationManagerCompat.from(context)
    private val history = ConcurrentHashMap<Long, MutableList<Line>>()
    private val scopes = ConcurrentHashMap<Class<*>, TdApi.ScopeNotificationSettings>()
    private val delivered = DeliveredMessages()

    private class Line(val text: String, val time: Long, val sender: String, val senderId: Long, val preview: android.net.Uri? = null, val topic: Int = 0, val source: Long = 0L)

    init {
        createChannels(context)
        scope.launch {
            td.updates.collect { update ->
                when (update) {
                    is TdApi.UpdateNewMessage -> runCatching { onMessage(update.message) }
                    is TdApi.UpdateNotificationGroup -> update.addedNotifications.orEmpty().forEach { notification ->
                        runCatching {
                            val silent = notification.isSilent || update.notificationSoundId == 0L
                            when (val type = notification.type) {
                                is TdApi.NotificationTypeNewPushMessage -> onPush(update.chatId, type, notification.date, silent)
                                is TdApi.NotificationTypeNewMessage -> onMessage(type.message, silent)
                                else -> Unit
                            }
                        }
                    }
                    is TdApi.UpdateScopeNotificationSettings -> scopes[update.scope.javaClass] = update.notificationSettings
                    is TdApi.UpdateChatReadInbox -> if (update.unreadCount == 0) clear(update.chatId)
                    else -> Unit
                }
            }
        }
    }

    private suspend fun scopeSettings(chat: TdApi.Chat): TdApi.ScopeNotificationSettings? {
        val scope: TdApi.NotificationSettingsScope = when (val type = chat.type) {
            is TdApi.ChatTypePrivate, is TdApi.ChatTypeSecret -> TdApi.NotificationSettingsScopePrivateChats()
            is TdApi.ChatTypeSupergroup -> if (type.isChannel) TdApi.NotificationSettingsScopeChannelChats() else TdApi.NotificationSettingsScopeGroupChats()
            else -> TdApi.NotificationSettingsScopeGroupChats()
        }
        scopes[scope.javaClass]?.let { return it }
        return runCatching { td.send(TdApi.GetScopeNotificationSettings(scope)) }.getOrNull()?.also { scopes[scope.javaClass] = it }
    }

    private suspend fun onPush(chatId: Long, push: TdApi.NotificationTypeNewPushMessage, date: Int, silent: Boolean) {
        if (push.isOutgoing || push.messageId == 0L) return
        if (AppVisibility.foreground && AppVisibility.openChat == chatId) return
        if (System.currentTimeMillis() / 1000 - date > StaleSeconds) return
        if (!manager.areNotificationsEnabled()) return
        val chat = store.chat(chatId) ?: td.send(TdApi.GetChat(chatId))
        if (chat.lastReadInboxMessageId >= push.messageId) return
        val content = push.content as? TdApi.PushMessageContentText
        if (content?.isPinned == true && chat.type is TdApi.ChatTypeSupergroup) return
        val media = push.content
        val photo = (media as? TdApi.PushMessageContentPhoto)?.takeUnless { it.isSecret }
        val video = (media as? TdApi.PushMessageContentVideo)?.takeUnless { it.isSecret }
        val preview = if (chat.type is TdApi.ChatTypeSecret) null else thumbnail(photo?.photo, video?.video)
        val body = (content?.text ?: photo?.caption ?: video?.caption).orEmpty().ifBlank {
            if (preview == null) context.getString(R.string.notify_message) else ""
        }
        val sender = if (chat.type is TdApi.ChatTypePrivate) store.displayTitle(chat) else push.senderName.orEmpty().ifBlank { chat.title }
        val senderId = (push.senderId as? TdApi.MessageSenderUser)?.userId ?: chatId
        deliver(chat, push.messageId, Line(body, date * 1000L, sender, senderId, preview, source = push.messageId), silent)
    }

    private suspend fun onMessage(message: TdApi.Message, silent: Boolean = false) {
        if (message.isOutgoing || message.sendingState != null) return
        if (AppVisibility.foreground && AppVisibility.openChat == message.chatId) return
        if (System.currentTimeMillis() / 1000 - message.date > StaleSeconds) return
        val chat = runCatching { td.send(TdApi.GetChat(message.chatId)) }.getOrNull() ?: store.chat(message.chatId) ?: return
        if (chat.positions.isEmpty() && chat.type !is TdApi.ChatTypePrivate && chat.type !is TdApi.ChatTypeSecret) return
        val settings = chat.notificationSettings
        val muted = if (settings.useDefaultMuteFor) (scopeSettings(chat)?.muteFor ?: 0) > 0 else settings.muteFor > 0
        if (muted) {
            val mentionsOff = if (settings.useDefaultDisableMentionNotifications) scopeSettings(chat)?.disableMentionNotifications ?: false else settings.disableMentionNotifications
            if (!message.containsUnreadMention || mentionsOff) return
        }
        if (message.content is TdApi.MessageChatJoinByLink || message.content is TdApi.MessagePinMessage && chat.type is TdApi.ChatTypeSupergroup) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && Build.VERSION.SDK_INT >= 33) return
        val senderId = (message.senderId as? TdApi.MessageSenderUser)?.userId ?: (message.senderId as? TdApi.MessageSenderChat)?.chatId ?: 0L
        val sender = store.snapshot.value.users[senderId]?.name ?: store.displayTitle(chat)
        val (kind, text) = contentPreview(message.content)
        val preview = if (chat.type is TdApi.ChatTypeSecret || message.selfDestructType != null) null else when (val media = message.content) {
            is TdApi.MessagePhoto -> if (media.hasSpoiler || media.isSecret) null else thumbnail(media.photo, null)
            is TdApi.MessageVideo -> if (media.hasSpoiler || media.isSecret) null else thumbnail(null, media.video)
            else -> null
        }
        val body = if (preview == null) text.ifBlank { context.getString(kindLabel(kind)) } else text
        deliver(chat, message.id, Line(body, message.date * 1000L, sender, senderId, preview, (message.topicId as? TdApi.MessageTopicForum)?.forumTopicId ?: 0), silent)
    }

    private fun thumbnail(photo: TdApi.Photo?, video: TdApi.Video?): android.net.Uri? = runCatching {
        val file = photo?.sizes?.minByOrNull { it.width }?.photo ?: video?.thumbnail?.file
        val data = photo?.minithumbnail?.data ?: video?.minithumbnail?.data
        val path = file?.let { store.snapshot.value.files[it.id] ?: it.local?.takeIf { local -> local.isDownloadingCompleted }?.path }
        val bitmap = path?.let { BitmapFactory.decodeFile(it, BitmapFactory.Options().apply { inSampleSize = 2 }) }
            ?: data?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } ?: return null
        val image = android.media.ThumbnailUtils.extractThumbnail(bitmap, 128, 128)
        val dir = java.io.File(context.cacheDir, "notification_thumbs").apply { mkdirs() }
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(80)?.forEach { it.delete() }
        val target = java.io.File.createTempFile("media-", ".jpg", dir)
        target.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", target)
    }.getOrNull()

    private fun deliver(chat: TdApi.Chat, messageId: Long, line: Line, silent: Boolean) {
        if (chat.id in store.hidden.value) return
        if (!delivered.firstDelivery(chat.id, messageId)) return
        val lines = history.getOrPut(chat.id) { mutableListOf() }
        val snapshot = synchronized(lines) {
            lines += line
            while (lines.size > MaxLines) lines.removeAt(0)
            lines.toList()
        }
        show(chat, snapshot, silent)
    }

    private fun show(chat: TdApi.Chat, lines: List<Line>, silent: Boolean = false) {
        val group = chat.type !is TdApi.ChatTypePrivate && chat.type !is TdApi.ChatTypeSecret
        val me = Person.Builder().setName(context.getString(R.string.notify_you)).build()
        val avatar = chatAvatar(chat) ?: letterAvatar(store.displayTitle(chat))
        val avatarIcon = IconCompat.createWithBitmap(avatar)
        val chatPerson = Person.Builder().setName(store.displayTitle(chat)).setKey(chat.id.toString()).setIcon(avatarIcon).setImportant(true).build()
        val shortcutIntent = Intent(context, MainActivity::class.java).setAction(OpenChatAction).putExtra(ExtraChat, chat.id).putExtra("forum_topic", lines.lastOrNull()?.topic ?: 0).putExtra("source_message", lines.lastOrNull()?.source ?: 0L)
        runCatching {
            androidx.core.content.pm.ShortcutManagerCompat.pushDynamicShortcut(
                context,
                androidx.core.content.pm.ShortcutInfoCompat.Builder(context, chat.id.toString())
                    .setShortLabel(store.displayTitle(chat).ifBlank { "Chat" })
                    .setLongLived(true)
                    .setIcon(avatarIcon)
                    .setIntent(shortcutIntent)
                    .setPerson(chatPerson)
                    .setCategories(setOf("android.shortcut.conversation"))
                    .build(),
            )
        }
        val style = NotificationCompat.MessagingStyle(me).setGroupConversation(group)
        if (group) style.conversationTitle = store.displayTitle(chat)
        lines.forEach { line ->
            val person = Person.Builder().setName(line.sender).setKey(line.senderId.toString())
                .apply { if (!group) setIcon(avatarIcon) }
                .build()
            val message = NotificationCompat.MessagingStyle.Message(line.text, line.time, person)
            line.preview?.let { message.setData("image/jpeg", it) }
            style.addMessage(message)
        }
        val id = chat.id.hashCode()
        val open = PendingIntent.getActivity(
            context, id,
            Intent(context, MainActivity::class.java).setAction(OpenChatAction).putExtra(ExtraChat, chat.id).putExtra("forum_topic", lines.lastOrNull()?.topic ?: 0).putExtra("source_message", lines.lastOrNull()?.source ?: 0L).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val replyInput = RemoteInput.Builder(KeyReply).setLabel(context.getString(R.string.notify_reply)).build()
        val reply = PendingIntent.getBroadcast(
            context, id,
            Intent(context, NotificationActions::class.java).setAction(ReplyAction).putExtra(ExtraChat, chat.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val read = PendingIntent.getBroadcast(
            context, id + 1,
            Intent(context, NotificationActions::class.java).setAction(ReadAction).putExtra(ExtraChat, chat.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, if (group) ChannelGroups else ChannelPrivate)
            .setSilent(silent)
            .setSmallIcon(R.drawable.ic_pixelgram)
            .setColor(accentColor(context))
            .setColorized(false)
            .setStyle(style)
            .setLargeIcon(avatar)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setGroup(GroupKey)
            .setShortcutId(chat.id.toString())
            .setBubbleMetadata(
                runCatching {
                    NotificationCompat.BubbleMetadata.Builder(
                        PendingIntent.getActivity(
                            context, id + 2,
                            Intent(context, com.pixelgram.android.BubbleActivity::class.java).setAction(OpenChatAction).putExtra(ExtraChat, chat.id).putExtra("forum_topic", lines.lastOrNull()?.topic ?: 0).putExtra("source_message", lines.lastOrNull()?.source ?: 0L).setData(android.net.Uri.parse("pixelgram://bubble/" + chat.id)),
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                        ),
                        avatarIcon,
                    ).setDesiredHeight(640).setSuppressNotification(com.pixelgram.android.notify.AppVisibility.openChat == chat.id).build()
                }.getOrNull(),
            )
            .setNumber(chat.unreadCount)
            .addAction(NotificationCompat.Action.Builder(R.drawable.ic_pixelgram, context.getString(R.string.notify_reply), reply).addRemoteInput(replyInput).setAllowGeneratedReplies(true).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY).build())
            .addAction(NotificationCompat.Action.Builder(R.drawable.ic_pixelgram, context.getString(R.string.notify_mark_read), read).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ).build())
            .build()
        runCatching { manager.notify(id, notification) }
        runCatching {
            manager.notify(
                SummaryId,
                NotificationCompat.Builder(context, if (group) ChannelGroups else ChannelPrivate)
                    .setSmallIcon(R.drawable.ic_pixelgram)
            .setColor(accentColor(context))
            .setColorized(false)
                    .setGroup(GroupKey)
                    .setGroupSummary(true)
                    .setSilent(true)
                    .setAutoCancel(true)
                    .build(),
            )
        }
    }

    private fun chatAvatar(chat: TdApi.Chat): Bitmap? {
        val file = chat.photo?.small ?: return null
        val path = store.snapshot.value.files[file.id] ?: file.local.path.takeIf { file.local.isDownloadingCompleted && it.isNotEmpty() }
        if (path == null) {
            store.requestFileAsync(file.id)
            return null
        }
        val bitmap = runCatching { BitmapFactory.decodeFile(path) }.getOrNull() ?: return null
        return circle(bitmap)
    }

    private fun letterAvatar(title: String): Bitmap {
        val size = 192
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = NotificationAccent.primary(context) ?: com.pixelgram.android.ui.theme.PixelLightScheme.primary.toArgb() }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.color = NotificationAccent.onPrimary(context) ?: com.pixelgram.android.ui.theme.PixelLightScheme.onPrimary.toArgb()
        paint.textSize = size * 0.42f
        paint.textAlign = android.graphics.Paint.Align.CENTER
        paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
        val letter = title.trim().firstOrNull()?.uppercase() ?: "?"
        val y = size / 2f - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(letter, size / 2f, y, paint)
        return out
    }

    private fun circle(source: Bitmap): Bitmap {
        val size = minOf(source.width, source.height)
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(source, ((size - source.width) / 2f), ((size - source.height) / 2f), paint)
        return out
    }

    fun clear(chatId: Long) {
        history.remove(chatId)
        val id = chatId.hashCode()
        val bubbles = if (Build.VERSION.SDK_INT >= 29) runCatching {
            context.getSystemService(NotificationManager::class.java).activeNotifications
                .filter { it.notification.group == GroupKey && it.notification.flags and android.app.Notification.FLAG_BUBBLE != 0 }
        }.getOrDefault(emptyList()) else emptyList()
        if (bubbles.none { it.id == id }) runCatching { manager.cancel(id) }
        if (history.isEmpty() && bubbles.isEmpty()) runCatching { manager.cancel(SummaryId) }
    }

    fun replied(chatId: Long, text: String) {
        val chat = store.chat(chatId) ?: return
        val lines = history.getOrPut(chatId) { mutableListOf() }
        synchronized(lines) { lines += Line(text, System.currentTimeMillis(), context.getString(R.string.notify_you), 0L) }
        show(chat, lines.toList())
    }

    private fun kindLabel(kind: com.pixelgram.android.td.PreviewKind): Int = when (kind) {
        com.pixelgram.android.td.PreviewKind.Photo -> R.string.preview_photo
        com.pixelgram.android.td.PreviewKind.Video -> R.string.notify_video
        com.pixelgram.android.td.PreviewKind.Voice -> R.string.notify_voice
        com.pixelgram.android.td.PreviewKind.Sticker -> R.string.notify_sticker
        else -> R.string.notify_message
    }

    companion object {
        const val ChannelPrivate = "messages_private"
        const val ChannelGroups = "messages_groups"
        const val ChannelService = "connection"
        const val OpenChatAction = "com.pixelgram.android.OPEN_CHAT"
        const val ReplyAction = "com.pixelgram.android.REPLY"
        const val ReadAction = "com.pixelgram.android.READ"
        const val ExtraChat = "chat_id"
        const val KeyReply = "reply"
        private const val GroupKey = "pixelgram_messages"
        private const val SummaryId = 1
        private const val MaxLines = 7
        private const val StaleSeconds = 300

        fun createChannels(context: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannel(NotificationChannel(ChannelPrivate, context.getString(R.string.notify_channel_private), NotificationManager.IMPORTANCE_HIGH))
            manager.createNotificationChannel(NotificationChannel(ChannelGroups, context.getString(R.string.notify_channel_groups), NotificationManager.IMPORTANCE_HIGH))
            manager.createNotificationChannel(NotificationChannel(ChannelService, context.getString(R.string.notify_channel_connection), NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) })
        }
    }
}

class NotificationActions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = (context.applicationContext as PixelApp).graph
        val chatId = intent.getLongExtra(Notifier.ExtraChat, 0L).takeIf { it != 0L } ?: return
        val pending = goAsync()
        graph.scope.launch {
            runCatching {
                when (intent.action) {
                    Notifier.ReplyAction -> {
                        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Notifier.KeyReply)?.toString()?.trim().orEmpty()
                        if (text.isNotEmpty()) {
                            graph.td.send(TdApi.SendMessage().apply {
                                this.chatId = chatId
                                inputMessageContent = TdApi.InputMessageText().apply { this.text = TdApi.FormattedText(text, emptyArray()) }
                            })
                            markRead(graph, chatId)
                            graph.notifier.clear(chatId)
                        }
                    }
                    Notifier.ReadAction -> {
                        markRead(graph, chatId)
                        graph.notifier.clear(chatId)
                    }
                }
            }
            pending.finish()
        }
    }

    private suspend fun markRead(graph: com.pixelgram.android.AppGraph, chatId: Long) {
        val last = graph.store.chat(chatId)?.lastMessage?.id ?: return
        graph.td.send(TdApi.OpenChat(chatId))
        graph.td.send(TdApi.ViewMessages(chatId, longArrayOf(last), null, true))
        graph.td.send(TdApi.CloseChat(chatId))
    }
}

class KeepAliveService : android.app.Service() {
    private var wakeLock: android.os.PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        Thread {
            if (!goForeground()) stopSelf()
        }.start()
    }

    override fun onDestroy() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        super.onDestroy()
    }

    private fun goForeground(): Boolean {
        Notifier.createChannels(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, Notifier.ChannelService)
            .setSmallIcon(R.drawable.ic_pixelgram)
            .setColor(accentColor(this))
            .setColorized(false)
            .setContentTitle(getString(R.string.notify_connected))
            .setContentText(getString(R.string.notify_connected_sub))
            .setContentIntent(open)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
        val shown = runCatching {
            if (Build.VERSION.SDK_INT >= 34) startForeground(ServiceId, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING)
            else startForeground(ServiceId, notification)
        }.isSuccess || runCatching {
            if (Build.VERSION.SDK_INT >= 34) startForeground(ServiceId, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(ServiceId, notification)
        }.isSuccess
        return shown
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!goForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (wakeLock == null) {
            wakeLock = runCatching {
                (getSystemService(POWER_SERVICE) as android.os.PowerManager).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "pixelgram:keepalive").apply { setReferenceCounted(false); acquire(12 * 60 * 60 * 1000L) }
            }.getOrNull()
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val ServiceId = 7

        fun apply(context: Context, enabled: Boolean) {
            val intent = Intent(context, KeepAliveService::class.java)
            if (enabled) {
                runCatching { context.startService(intent) }
                    .onFailure { runCatching { ContextCompat.startForegroundService(context, intent) } }
            } else {
                runCatching { context.stopService(intent) }
            }
        }
    }
}

object NotificationAccent {
    @Volatile private var cachedPrimary: Int? = null
    @Volatile private var cachedOnPrimary: Int? = null

    fun save(context: Context, primary: Int, onPrimary: Int) {
        if (cachedPrimary == primary && cachedOnPrimary == onPrimary) return
        cachedPrimary = primary
        cachedOnPrimary = onPrimary
        context.getSharedPreferences("notify_accent", Context.MODE_PRIVATE).edit().putInt("color", primary).putInt("on_color", onPrimary).apply()
    }

    fun primary(context: Context): Int? = cachedPrimary ?: context.getSharedPreferences("notify_accent", Context.MODE_PRIVATE).getInt("color", 0).takeIf { it != 0 }?.also { cachedPrimary = it }

    fun onPrimary(context: Context): Int? = cachedOnPrimary ?: context.getSharedPreferences("notify_accent", Context.MODE_PRIVATE).getInt("on_color", 0).takeIf { it != 0 }?.also { cachedOnPrimary = it }
}

internal fun accentColor(context: Context): Int = 0xFF000000.toInt()
