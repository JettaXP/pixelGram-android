package com.pixelgram.android.nav

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.rounded.Link
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import com.pixelgram.android.AppGraph
import com.pixelgram.android.feature.pixel.Credits
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

private fun isTelegramUrl(url: String): Boolean {
    val uri = Uri.parse(url)
    val host = uri.host?.lowercase()?.removePrefix("www.") ?: return uri.scheme.equals("tg", true)
    return uri.scheme.equals("tg", true) || host == "t.me" || host.endsWith(".t.me") ||
        host == "telegram.me" || host == "telegram.dog"
}

class LinkOpener(private val graph: AppGraph, private val navigator: Navigator, private val context: Context, private val launch: (suspend () -> Unit) -> Unit) {
    fun url(url: String) {
        if (Credits.handles(url)) {
            Credits.open = true
            return
        }
        if (SettingsLinks.matches(url)) {
            SettingsLinks.resolve(context, url)?.let { navigator.open(it) }
            return
        }
        if (url.startsWith("mailto:") || url.startsWith("tel:")) {
            browser(url)
            return
        }
        val full = if (url.contains("://") || url.startsWith("tg:", true)) url else "https://$url"
        if (!isTelegramUrl(full)) {
            browser(full)
            return
        }
        com.pixelgram.android.feature.settings.languageLink(full)?.let {
            com.pixelgram.android.feature.settings.TelegramLanguages.request = it
            return
        }
        launch {
            val type = try {
                graph.td.send(TdApi.GetInternalLinkType(full))
            } catch (_: com.pixelgram.android.td.TdException) {
                null
            }
            when (type) {
                is TdApi.InternalLinkTypePublicChat -> openUsername(type.chatUsername)
                is TdApi.InternalLinkTypeUserPhoneNumber -> runCatching { graph.td.send(TdApi.SearchUserByPhoneNumber(type.phoneNumber, true)) }.getOrNull()?.let { navigator.open(ProfileKey(it.id)) } ?: browser(full)
                is TdApi.InternalLinkTypeMessage -> runCatching { graph.td.send(TdApi.GetMessageLinkInfo(type.url)) }.getOrNull()?.takeIf { it.chatId != 0L }?.let { info ->
                    navigator.open(ChatKey(info.chatId, (info.message?.topicId as? TdApi.MessageTopicForum)?.forumTopicId ?: 0))
                    val fallback = Regex("/(\\d+)(?:\\?.*)?$").find(type.url.substringBefore('#'))?.groupValues?.get(1)?.toLongOrNull()?.let { it shl 20 }
                    (info.message?.id ?: fallback)?.let { PendingNav.jump = info.chatId to it }
                } ?: browser(full)
                is TdApi.InternalLinkTypeStickerSet -> runCatching { graph.td.send(TdApi.SearchStickerSet(type.stickerSetName, false)) }.getOrNull()?.let { com.pixelgram.android.feature.chat.EmojiPreview.pack = it.id } ?: browser(full)
                is TdApi.InternalLinkTypeChatInvite -> {
                    val info = runCatching { graph.td.send(TdApi.CheckChatInviteLink(type.inviteLink)) }.getOrNull()
                    when {
                        info == null -> browser(full)
                        info.chatId != 0L && info.accessibleFor == 0 -> navigator.open(ChatKey(info.chatId))
                        else -> InviteJoin.pending = InviteRequest(type.inviteLink, info)
                    }
                }
                is TdApi.InternalLinkTypeProxy -> if (type.proxy != null) {
                    com.pixelgram.android.feature.settings.ProxyLink.pending = type.proxy
                } else com.pixelgram.android.ui.components.Notice.show(context.getString(com.pixelgram.android.R.string.proxy_error))
                is TdApi.InternalLinkTypeLanguagePack -> com.pixelgram.android.feature.settings.TelegramLanguages.request = type.languagePackId
                is TdApi.InternalLinkTypeTheme -> com.pixelgram.android.feature.chat.ThemePreview.open(type.themeName)
                is TdApi.InternalLinkTypeBotStart -> {
                    val chat = runCatching { graph.td.send(TdApi.SearchPublicChat(type.botUsername)) }.getOrNull()
                    val bot = (chat?.type as? TdApi.ChatTypePrivate)?.userId
                    if (chat != null && bot != null) {
                        runCatching { graph.td.send(TdApi.SendBotStartMessage(bot, chat.id, type.startParameter)) }
                        navigator.open(ChatKey(chat.id))
                    } else browser(full)
                }
                else -> browser(full)
            }
        }
    }

    fun username(name: String) = launch { openUsername(name.removePrefix("@")) }

    fun user(userId: Long) = navigator.open(ProfileKey(userId))

    private suspend fun openUsername(name: String) {
        val chat = runCatching { graph.td.send(TdApi.SearchPublicChat(name)) }.getOrNull()
        if (chat == null) {
            browser("https://t.me/$name")
            return
        }
        when (val type = chat.type) {
            is TdApi.ChatTypePrivate -> {
                if (graph.store.snapshot.value.users[type.userId]?.bot == true) navigator.open(ChatKey(chat.id))
                else navigator.open(ProfileKey(type.userId, chat.id))
            }
            else -> navigator.open(com.pixelgram.android.feature.pixel.communityDestination(graph, chat.id))
        }
    }

    private fun browser(url: String) {
        if (isTelegramUrl(url)) {
            com.pixelgram.android.ui.components.Notice.show(context.getString(com.pixelgram.android.R.string.link_failed))
            return
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }.onFailure {
            com.pixelgram.android.ui.components.Notice.show(context.getString(com.pixelgram.android.R.string.link_failed))
        }
    }
}

@Composable
fun rememberLinkOpener(graph: AppGraph, navigator: Navigator): LinkOpener {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return androidx.compose.runtime.remember(graph, navigator, context) { LinkOpener(graph, navigator, context) { block -> scope.launch { block() } } }
}

fun linkedText(text: TdApi.FormattedText, link: Color, opener: LinkOpener): AnnotatedString = buildAnnotatedString {
    val value = text.text
    append(value)
    val style = TextLinkStyles(SpanStyle(color = link, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline))
    for (entity in text.entities) {
        val start = entity.offset.coerceIn(0, value.length)
        val end = (entity.offset + entity.length).coerceIn(start, value.length)
        if (start == end) continue
        val part = value.substring(start, end)
        val action: (() -> Unit)? = when (val type = entity.type) {
            is TdApi.TextEntityTypeUrl -> ({ opener.url(part) })
            is TdApi.TextEntityTypeTextUrl -> ({ LinkConfirm.ask(type.url, part) })
            is TdApi.TextEntityTypeMention -> ({ opener.username(part) })
            is TdApi.TextEntityTypeMentionName -> ({ opener.user(type.userId) })
            is TdApi.TextEntityTypeEmailAddress -> ({ opener.url("mailto:$part") })
            is TdApi.TextEntityTypePhoneNumber -> ({ opener.url("tel:$part") })
            else -> null
        }
        if (action != null) addLink(LinkAnnotation.Clickable("link$start", style) { action() }, start, end)
    }
}

object LinkConfirm {
    var pending by androidx.compose.runtime.mutableStateOf<String?>(null)

    fun ask(url: String, shown: String) {
        val bare = { v: String -> v.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/') }
        val host = Uri.parse(url).host?.removePrefix("www.")
        if (host in setOf("t.me", "telegram.me", "telegram.dog") || url.startsWith("tg:")) {
            PendingNav.external = url
            return
        }
        if (bare(url).equals(bare(shown), ignoreCase = true) || SettingsLinks.matches(url) || com.pixelgram.android.feature.pixel.Credits.handles(url)) PendingNav.external = url else pending = url
    }
}

@androidx.compose.runtime.Composable
fun LinkConfirmHost(onOpen: (String) -> Unit) {
    val url = LinkConfirm.pending ?: return
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { LinkConfirm.pending = null },
        icon = { com.pixelgram.android.ui.components.Icon(androidx.compose.material.icons.Icons.Rounded.Link, null) },
        title = { androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(com.pixelgram.android.R.string.link_confirm_title)) },
        text = { androidx.compose.material3.Text(url, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Button(onClick = {
                LinkConfirm.pending = null
                onOpen(url)
            }) { androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(com.pixelgram.android.R.string.link_confirm_open)) }
        },
        dismissButton = {
            OutlinedButton(onClick = {
                context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText(null, url))
                LinkConfirm.pending = null
            }) { androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(com.pixelgram.android.R.string.action_copy)) }
        },
    )
}

class InviteRequest(val link: String, val info: TdApi.ChatInviteLinkInfo)

object InviteJoin {
    var pending by androidx.compose.runtime.mutableStateOf<InviteRequest?>(null)
}

@Composable
fun InviteJoinHost(graph: AppGraph, navigator: Navigator) {
    val request = InviteJoin.pending ?: return
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var busy by androidx.compose.runtime.remember(request) { androidx.compose.runtime.mutableStateOf(false) }
    val info = request.info
    val channel = (info.type as? TdApi.InviteLinkChatTypeChannel) != null
    val close = { InviteJoin.pending = null }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = close,
        title = { androidx.compose.material3.Text(info.title) },
        text = {
            androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.Text(
                    androidx.compose.ui.res.pluralStringResource(if (channel) com.pixelgram.android.R.plurals.chat_subscribers else com.pixelgram.android.R.plurals.chat_members, info.memberCount, info.memberCount),
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (info.description.isNotBlank()) androidx.compose.material3.Text(info.description, maxLines = 6)
                if (info.createsJoinRequest) androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(com.pixelgram.android.R.string.invite_request_note), color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Button(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    val joined = runCatching { graph.td.send(TdApi.JoinChatByInviteLink(request.link)) }
                    busy = false
                    close()
                    val result = joined.getOrNull()
                    when {
                        result is TdApi.ChatJoinResultSuccess -> navigator.open(ChatKey(result.chatId))
                        result is TdApi.ChatJoinResultRequestSent -> android.widget.Toast.makeText(context, context.getString(com.pixelgram.android.R.string.invite_request_note), android.widget.Toast.LENGTH_SHORT).show()
                        result != null -> Unit
                        else -> android.widget.Toast.makeText(context, joined.exceptionOrNull()?.message ?: context.getString(com.pixelgram.android.R.string.chat_join_failed), android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }) {
                androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(when {
                    info.createsJoinRequest -> com.pixelgram.android.R.string.invite_request
                    channel -> com.pixelgram.android.R.string.profile_subscribe
                    else -> com.pixelgram.android.R.string.profile_join
                }))
            }
        },
        dismissButton = {
            androidx.compose.foundation.layout.Row {
                if (info.chatId != 0L) OutlinedButton(onClick = {
                    close()
                    navigator.open(ChatKey(info.chatId))
                }) { androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(com.pixelgram.android.R.string.invite_preview)) }
                OutlinedButton(onClick = close) { androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(com.pixelgram.android.R.string.action_cancel)) }
            }
        },
    )
}
