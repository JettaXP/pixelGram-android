package com.pixelgram.android.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.account.Accounts
import com.pixelgram.android.feature.security.PasscodeLock
import com.pixelgram.android.ui.components.Avatar
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi

private data class SenderRow(
    val id: Long,
    val title: String,
    val photo: String?,
    val sender: TdApi.MessageSender? = null,
    val locked: Boolean = false,
    val fileId: Int? = null,
    val supergroupId: Long? = null,
    val owner: Long? = id.takeIf { it > 0 },
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SenderButton(graph: AppGraph, controller: ChatController, enabled: Boolean) {
    val context = LocalContext.current
    val chatId = controller.chatId
    val chat = graph.store.chat(chatId) ?: return
    if (chat.type !is TdApi.ChatTypeSupergroup && chat.type !is TdApi.ChatTypeBasicGroup) return
    val snapshot by graph.store.snapshot.collectAsState()
    val saved = remember(graph) { Accounts.all(context) }
    val others = saved.filter { it.id != graph.td.accountId && it.userId > 0 && it.userId != snapshot.meId }
    val scope = rememberCoroutineScope()
    var picking by remember(controller) { mutableStateOf(false) }
    var available by remember(controller) { mutableStateOf(false) }
    var loading by remember(controller) { mutableStateOf(false) }
    var profiles by remember(controller) { mutableStateOf(emptyList<PostingProfile>()) }
    var native by remember(controller) { mutableStateOf(emptyList<SenderRow>()) }
    var current by remember(controller) { mutableStateOf(0L) }
    var selected by controller.posting
    val mine = snapshot.users[snapshot.meId]
    val locked = PasscodeLock.locked
    LaunchedEffect(controller, snapshot.meId, picking, locked) {
        if (locked || snapshot.meId == 0L) return@LaunchedEffect
        if (!picking && native.isNotEmpty()) return@LaunchedEffect
        loading = picking
        val source = runCatching { graph.td.send(TdApi.GetChat(chatId)) }.getOrNull() ?: run {
            loading = false
            return@LaunchedEffect
        }
        val access = runCatching { graph.td.postingAccess(source) }.getOrNull()
        val options = if (source.type is TdApi.ChatTypeBasicGroup || (source.type as? TdApi.ChatTypeSupergroup)?.isChannel == true && access == null) emptyList() else runCatching {
            graph.td.send(TdApi.GetChatAvailableMessageSenders(chatId)).senders.toList()
        }.getOrDefault(emptyList())
        val fallback = if (access?.signatureOnly == true) TdApi.MessageSenderChat(chatId) else TdApi.MessageSenderUser(snapshot.meId)
        val active = source.messageSenderId ?: fallback
        fun key(sender: TdApi.MessageSender) = when (sender) {
            is TdApi.MessageSenderUser -> sender.userId
            is TdApi.MessageSenderChat -> sender.chatId
            else -> 0L
        }
        current = key(active)
        native = (options + TdApi.ChatMessageSender().apply { sender = active }).distinctBy { key(it.sender) }
            .sortedBy { it.sender is TdApi.MessageSenderChat }.map { option ->
                val sender = option.sender
                val id = key(sender)
                val personal = sender is TdApi.MessageSenderUser ||
                    access?.signatureOnly == true && id == chatId && options.none { it.sender is TdApi.MessageSenderUser }
                val group = if (personal) null else graph.store.chat(id)
                    ?: runCatching { graph.td.send(TdApi.GetChat(id)) }.getOrNull()
                val photo = if (personal) saved.firstOrNull { it.userId == snapshot.meId }?.photo else group?.photo?.small?.local?.path
                SenderRow(id, if (personal) mine?.name ?: snapshot.meId.toString() else group?.title ?: id.toString(),
                    photo?.takeIf { it.isNotBlank() }, sender, option.needsPremium && mine?.premium != true,
                    fileId = if (personal) mine?.photoFileId else group?.photo?.small?.id,
                    supergroupId = (group?.type as? TdApi.ChatTypeSupergroup)?.supergroupId,
                    owner = if (personal) snapshot.meId else null)
            }
        available = access != null && others.isNotEmpty()
        if (!picking || !available) {
            loading = false
            return@LaunchedEffect
        }
        profiles = others.map { account ->
            async {
                runCatching {
                    withTimeoutOrNull(12_000) {
                        val client = graph.postingClient(account.id)
                        val auth = client.authorizationState.first { it != null && it !is TdApi.AuthorizationStateWaitTdlibParameters }
                        if (auth is TdApi.AuthorizationStateReady) client.postingProfile(chatId, account.userId) else null
                    }
                }.getOrNull()
            }
        }.awaitAll().filterNotNull()
        loading = false
    }
    if (locked || (!available && native.size < 2 && selected == null)) return
    fun row(profile: PostingProfile) = SenderRow(profile.userId, profile.name, saved.firstOrNull { it.userId == profile.userId }?.photo)
    val displayed = selected?.let(::row) ?: native.firstOrNull { it.id == current } ?: return
    val density = androidx.compose.ui.platform.LocalDensity.current
    val safeTop = WindowInsets.statusBars.getTop(density)
    var availableHeight by remember { mutableStateOf(440.dp) }
    Box(Modifier.onGloballyPositioned { coordinates ->
        availableHeight = with(density) { (coordinates.positionInWindow().y - safeTop).toDp().coerceIn(48.dp, 440.dp) }
    }) {
        IconButton(enabled = enabled, onClick = {
            if (!picking) {
                profiles = emptyList()
                if (available && PasscodeLock.enabled(context) && PasscodeLock.lockOnSwitch(context)) PasscodeLock.lockNow(context)
            }
            picking = !picking
        }) {
            AnimatedContent(picking, contentAlignment = androidx.compose.ui.Alignment.Center, modifier = Modifier.size(32.dp), label = "posting") { expanded ->
                if (expanded) Icon(Icons.Rounded.Close, stringResource(R.string.action_close))
                else Avatar(displayed.title, displayed.id, displayed.photo ?: snapshot.files[displayed.fileId], null, 30.dp,
                    onNeedFile = { displayed.fileId?.let(graph.store::requestFileAsync) })
            }
        }
        com.pixelgram.android.nav.BackHandler(enabled = picking) { picking = false }
        val transition = remember { androidx.compose.animation.core.MutableTransitionState(false) }
        transition.targetState = picking
        if (transition.currentState || transition.targetState || !transition.isIdle) androidx.compose.ui.window.Popup(
            popupPositionProvider = remember { SenderPosition },
            onDismissRequest = { picking = false },
            properties = androidx.compose.ui.window.PopupProperties(focusable = false),
        ) {
            androidx.compose.animation.AnimatedVisibility(
                visibleState = transition,
                enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.scaleIn(initialScale = .9f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 1f)),
                exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.scaleOut(targetScale = .9f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 1f)),
            ) {
                Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Column(Modifier.width(300.dp).heightIn(max = availableHeight).animateContentSize()
                        .verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                        Text(stringResource(R.string.posting_as), Modifier.padding(12.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                        val accountOrder = listOf(snapshot.meId) + others.map { it.userId }
                        val rows = orderedSenders(accountOrder, native + profiles.map(::row)) { it.owner }
                        rows.forEachIndexed { index, item ->
                            val checked = (selected?.userId ?: current) == item.id
                            SegmentedListItem(
                                shapes = ListItemDefaults.segmentedShapes(index, rows.size),
                                colors = com.pixelgram.android.ui.components.segmentedColors(MaterialTheme.colorScheme.surfaceContainerHigh),
                                enabled = !item.locked,
                                leadingContent = {
                                    Surface(
                                        color = androidx.compose.ui.graphics.Color.Transparent,
                                        border = if (checked) androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                                        shape = com.pixelgram.android.ui.theme.LocalAvatarShape.current,
                                    ) {
                                        Box(Modifier.padding(4.dp)) {
                                            Avatar(item.title, item.id, item.photo ?: snapshot.files[item.fileId], null, 32.dp,
                                                onNeedFile = { item.fileId?.let(graph.store::requestFileAsync) })
                                        }
                                    }
                                },
                                supportingContent = {
                                    val members by produceState(0, item.supergroupId) {
                                        item.supergroupId?.let { value = runCatching { graph.td.send(TdApi.GetSupergroup(it)).memberCount }.getOrDefault(0) }
                                    }
                                    Text(when {
                                        item.owner != null -> stringResource(R.string.posting_personal)
                                        members > 0 -> androidx.compose.ui.res.pluralStringResource(R.plurals.chat_subscribers, members, members)
                                        else -> stringResource(R.string.posting_channel)
                                    })
                                },
                                trailingContent = { if (item.locked) Icon(Icons.Rounded.Lock, "Premium", Modifier.size(16.dp)) },
                                onClick = {
                                    picking = false
                                    if (item.sender == null) {
                                        selected = profiles.first { it.userId == item.id }
                                    } else if (item.id == current) {
                                        selected = null
                                    } else scope.launch {
                                        runCatching {
                                            if (item.sender is TdApi.MessageSenderChat && item.id != chatId) {
                                                val status = runCatching { graph.td.send(TdApi.GetChatMember(chatId, item.sender)).status }.getOrNull()
                                                if (status is TdApi.ChatMemberStatusBanned || status is TdApi.ChatMemberStatusRestricted && !status.permissions.canSendBasicMessages) {
                                                    graph.postingError("USER_BANNED_IN_CHANNEL")
                                                    return@launch
                                                }
                                            }
                                            graph.td.send(TdApi.SetChatMessageSender(chatId, item.sender))
                                        }
                                            .onSuccess { current = item.id; selected = null }
                                            .onFailure { graph.postingError((it as? com.pixelgram.android.td.TdException)?.error?.message) }
                                    }
                                },
                            ) { Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
            }
        }
    }
}

internal object SenderPosition : androidx.compose.ui.window.PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: androidx.compose.ui.unit.IntRect,
        windowSize: androidx.compose.ui.unit.IntSize,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        popupContentSize: androidx.compose.ui.unit.IntSize,
    ): androidx.compose.ui.unit.IntOffset {
        val x = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr) anchorBounds.left else anchorBounds.right - popupContentSize.width
        return androidx.compose.ui.unit.IntOffset(x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            (anchorBounds.top - popupContentSize.height).coerceAtLeast(0))
    }
}
