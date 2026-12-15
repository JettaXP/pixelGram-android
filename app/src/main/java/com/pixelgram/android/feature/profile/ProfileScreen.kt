package com.pixelgram.android.feature.profile

import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Share
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.withLink
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.automirrored.rounded.Forward
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.blur
import androidx.compose.material3.toShape
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import com.pixelgram.android.ui.components.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.feature.chats.ChatRemovalDialog
import com.pixelgram.android.td.ChatKind
import com.pixelgram.android.nav.ChatKey
import com.pixelgram.android.nav.Navigator
import com.pixelgram.android.ui.components.Avatar
import com.pixelgram.android.ui.components.ExpressiveQrCode
import com.pixelgram.android.ui.components.HiddenPhone
import com.pixelgram.android.ui.components.SegmentPosition
import com.pixelgram.android.ui.components.SettingsGroup
import com.pixelgram.android.ui.components.SettingsItem
import com.pixelgram.android.util.Phones
import com.pixelgram.android.util.formatPhone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.produceState
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.NotificationsActive
import com.pixelgram.android.nav.ProfilePhotosKey
import com.pixelgram.android.nav.SettingsSectionKey

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ProfileScreen(graph: AppGraph, userId: Long, chatId: Long, navigator: Navigator, onOpenDrawer: (() -> Unit)? = null, onOpenSettings: (() -> Unit)? = null) {
    val snapshot by graph.store.snapshot.collectAsState()
    val appearance by graph.appearance.state.collectAsState()
    val user = snapshot.users[userId]
    val chat = remember(chatId, snapshot) { if (chatId != 0L) graph.store.chat(chatId) else null }
    var full by remember { mutableStateOf<TdApi.UserFullInfo?>(null) }
    var showQr by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var ratingOpen by remember { mutableStateOf(false) }
    var groupQr by remember { mutableStateOf<String?>(null) }
    var collectible by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(userId) {
        if (userId != 0L) full = runCatching { graph.td.send(TdApi.GetUserFullInfo(userId)) }.getOrNull()
    }
    LaunchedEffect(userId) {
        if (userId != 0L) graph.td.updates.collect { u -> if (u is TdApi.UpdateUserFullInfo && u.userId == userId) full = u.userFullInfo }
    }
    val bio = full?.bio?.text.orEmpty()
    val opener = com.pixelgram.android.nav.rememberLinkOpener(graph, navigator)
    val self = userId != 0L && userId == snapshot.meId
    val pickAvatar = rememberAvatarPicker(graph)
    val title = user?.name ?: chat?.title.orEmpty()
    val username = user?.username
    val group = (chat?.type as? TdApi.ChatTypeSupergroup)?.takeIf { userId == 0L }
    val supergroup by produceState<TdApi.Supergroup?>(null, group?.supergroupId) {
        value = group?.let { runCatching { graph.td.send(TdApi.GetSupergroup(it.supergroupId)) }.getOrNull() }
        val id = group?.supergroupId ?: return@produceState
        graph.td.updates.collect { u -> if (u is TdApi.UpdateSupergroup && u.supergroup.id == id) value = u.supergroup }
    }
    val groupFull by produceState<TdApi.SupergroupFullInfo?>(null, group?.supergroupId) {
        value = group?.let { runCatching { graph.td.send(TdApi.GetSupergroupFullInfo(it.supergroupId)) }.getOrNull() }
        val id = group?.supergroupId ?: return@produceState
        graph.td.updates.collect { u -> if (u is TdApi.UpdateSupergroupFullInfo && u.supergroupId == id) value = u.supergroupFullInfo }
    }
    val channelMembers = groupFull?.memberCount ?: supergroup?.memberCount ?: 0
    val channelSubtitle = if (group != null && channelMembers > 0) {
        androidx.compose.ui.res.pluralStringResource(if (group.isChannel) R.plurals.chat_subscribers else R.plurals.chat_members, channelMembers, channelMembers)
    } else {
        null
    }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
    Box {
    Scaffold(
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        val density = androidx.compose.ui.platform.LocalDensity.current
        val expandDistance = with(density) { 220.dp.toPx() }
        val loaderDistance = with(density) { 120.dp.toPx() }
        val pull = remember { androidx.compose.animation.core.Animatable(0f) }
        var expanded by remember { mutableStateOf(false) }
        var refreshing by remember { mutableStateOf(false) }
        val scroll = rememberScrollState()
        val refresh: () -> Unit = {
            refreshing = true
            scope.launch {
                runCatching {
                    if (userId != 0L) {
                        graph.td.send(TdApi.GetUser(userId))
                        full = graph.td.send(TdApi.GetUserFullInfo(userId))
                        graph.td.send(TdApi.GetUserProfilePhotos(userId, 0, 1))
                    } else if (chatId != 0L) {
                        graph.td.send(TdApi.GetChat(chatId))
                        group?.let { graph.td.send(TdApi.GetSupergroupFullInfo(it.supergroupId)) }
                    }
                }
                kotlinx.coroutines.delay(600)
                refreshing = false
            }
        }
        val connection = remember(expanded) {
            object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
                override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                    if (available.y < 0 && pull.value > 0f) {
                        val used = maxOf(available.y, -pull.value)
                        scope.launch { pull.snapTo(pull.value + used) }
                        return androidx.compose.ui.geometry.Offset(0f, used)
                    }
                    if (available.y < 0 && expanded) {
                        expanded = false
                        return androidx.compose.ui.geometry.Offset(0f, available.y)
                    }
                    return androidx.compose.ui.geometry.Offset.Zero
                }

                override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                    if (available.y > 0 && source == androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput && !refreshing && !expanded) {
                        val next = pull.value + available.y * 0.5f
                        if (!expanded && next > expandDistance * 0.25f) {
                            expanded = true
                            scope.launch { pull.snapTo(0f) }
                        } else {
                            scope.launch { pull.snapTo(next) }
                        }
                        return androidx.compose.ui.geometry.Offset(0f, available.y)
                    }
                    return androidx.compose.ui.geometry.Offset.Zero
                }

                override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                    if (pull.value <= 0f) return androidx.compose.ui.unit.Velocity.Zero
                    if (!expanded && pull.value / expandDistance > 0.4f) expanded = true
                    pull.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 400f))
                    return available
                }
            }
        }
        val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
        LaunchedEffect(scroll) { androidx.compose.runtime.snapshotFlow { scroll.value }.collect { if (it > 0 && expanded) expanded = false } }
        val expandedAmount by androidx.compose.animation.core.animateFloatAsState(if (expanded) 1f else 0f, androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 380f), label = "avatar-expand")
        val ptr = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()
        Box(
            Modifier.fillMaxSize().pullToRefresh(
                isRefreshing = refreshing,
                state = ptr,
                enabled = !refreshing,
                onRefresh = refresh,
            ),
        ) {
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(scroll),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val status = user?.let { com.pixelgram.android.ui.components.statusLine(it) } ?: channelSubtitle
            val serverName = if (userId != 0L) graph.store.originalName(userId) ?: (if (graph.store.localName(userId) != null) graph.store.rawName(userId) else null) else null
            val selfNick = if (userId != 0L) graph.store.snapshot.value.users[userId]?.usernames?.firstOrNull()?.let { "@$it" } else null
            val alternate = listOfNotNull(serverName, selfNick).firstOrNull { it != title }
            var showServerName by remember(userId) { mutableStateOf(false) }
            val orbitGifts by androidx.compose.runtime.produceState(emptyList<TdApi.UpgradedGift>(), userId) {
                if (userId == 0L) return@produceState
                value = runCatching {
                    graph.td.send(TdApi.GetReceivedGifts("", TdApi.MessageSenderUser(userId), 0, false, false, false, false, false, false, false, false, false, "", 20)).gifts
                        .filter { it.isPinned }.mapNotNull { (it.gift as? TdApi.SentGiftUpgraded)?.gift }.take(6)
                }.getOrDefault(emptyList())
            }
            val openAvatarPhotos: (() -> Unit)? =
                if (userId != 0L && user != null && user.deleted != true && (user.bigPhotoFileId != 0 || user.minithumb != null || user.localPhoto != null)) {
                    { navigator.open(ProfilePhotosKey(userId)) }
                } else if (userId == 0L && chat?.photo != null) {
                    { navigator.open(ProfilePhotosKey(chatId)) }
                } else null
            ProfileHeader(
                graph = graph,
                userId = if (userId != 0L) userId else chatId,
                title = if (showServerName && alternate != null) alternate else title,
                onTitleClick = alternate?.let { { showServerName = !showServerName } },
                subtitleLeading = full?.rating?.takeIf { !self || it.level > 0 }?.let { r -> { LevelBadge(r.level) { ratingOpen = true } } },
                belowSubtitle = full?.tonWalletCard?.let { card -> { BalanceChip(card, title, self) } },
                orbit = orbitGifts,
                subtitle = status,
                photoFileId = user?.bigPhotoFileId ?: chat?.photo?.big?.id ?: 0,
                minithumb = user?.minithumb ?: chat?.photo?.minithumbnail?.data,
                verified = user?.verified == true || supergroup?.verificationStatus?.isVerified == true,
                official = chatId != 0L && graph.store.isOfficial(chatId),
                showCamera = false,
                onAvatarClick = openAvatarPhotos,
                icon = if (user?.deleted == true) com.pixelgram.android.ui.icons.GhostIcon else null,
                localPhoto = user?.localPhoto,
                expand = { expandedAmount },

                topStart = {
                    if (onOpenDrawer != null) IconButton(onClick = onOpenDrawer) { Icon(Icons.Rounded.Menu, stringResource(R.string.action_menu)) }
                    else IconButton(onClick = navigator::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
                },
                topEnd = {
                    if (self && username != null) IconButton(onClick = { showQr = true }) { Icon(Icons.Rounded.QrCode2, stringResource(R.string.profile_qr)) }
                    if (!self && userId != 0L && user?.deleted != true) {
                        Box {
                            var more by remember { mutableStateOf(false) }
                            IconButton(onClick = { more = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.profile_more)) }
                            ProfileMoreMenu(graph, navigator, userId, username, full, more, onDismiss = { more = false }, onQr = { showQr = true }, chatId = chatId)
                        }
                    } else if (userId == 0L && group != null && chat != null) {
                        Box {
                            var groupMore by remember { mutableStateOf(false) }
                            IconButton(onClick = { groupMore = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.profile_more)) }
                            GroupProfileMoreMenu(graph, navigator, chatId, group, supergroup, groupFull, groupMore, onDismiss = { groupMore = false }, onLeave = { confirmLeave = true })
                        }
                    }
                },
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (self) {
                    ProfileAction(Icons.Rounded.AddAPhoto, stringResource(R.string.profile_set_photo), onClick = pickAvatar)
                    ProfileAction(Icons.Rounded.Edit, stringResource(R.string.profile_edit)) { navigator.open(com.pixelgram.android.nav.SettingsSectionKey(com.pixelgram.android.feature.settings.SettingsSection.Account.name)) }
                    if (onOpenSettings != null) ProfileAction(Icons.Rounded.Settings, stringResource(R.string.profile_settings), onClick = onOpenSettings)
                } else if (userId != 0L) {
                    ProfileAction(Icons.AutoMirrored.Rounded.Chat, stringResource(R.string.profile_message)) {
                        scope.launch {
                            val created = runCatching { graph.td.send(TdApi.CreatePrivateChat(userId, false)) }.getOrNull()
                            created?.let { navigator.open(ChatKey(it.id)) }
                        }
                    }
                    val context = LocalContext.current
                    val soon = stringResource(R.string.profile_calls_soon)
                    ProfileAction(Icons.Rounded.Call, stringResource(R.string.profile_call)) { android.widget.Toast.makeText(context, soon, android.widget.Toast.LENGTH_SHORT).show() }
                    ProfileAction(Icons.Rounded.Videocam, stringResource(R.string.profile_video)) { android.widget.Toast.makeText(context, soon, android.widget.Toast.LENGTH_SHORT).show() }
                    val privateChat = graph.store.chat(userId)
                    MuteAction(graph, userId, (privateChat?.notificationSettings?.muteFor ?: 0) > 0)
                }
            }
            if (group != null && chat != null) {
                val effectiveMuted by androidx.compose.runtime.produceState(chat.notificationSettings.muteFor > 0, chatId, chat.notificationSettings.useDefaultMuteFor, chat.notificationSettings.muteFor) {
                    value = if (!chat.notificationSettings.useDefaultMuteFor) chat.notificationSettings.muteFor > 0 else {
                        val scopeKind: TdApi.NotificationSettingsScope = if (group.isChannel) TdApi.NotificationSettingsScopeChannelChats() else TdApi.NotificationSettingsScopeGroupChats()
                        runCatching { graph.td.send(TdApi.GetScopeNotificationSettings(scopeKind)).muteFor > 0 }.getOrDefault(chat.notificationSettings.muteFor > 0)
                    }
                }
                val publicName = supergroup?.usernames?.activeUsernames?.firstOrNull()
                val shareLink = publicName?.let { "https://t.me/$it" } ?: groupFull?.inviteLink?.inviteLink
                val shareContext = LocalContext.current
                var joined by remember(chatId) { mutableStateOf<Boolean?>(null) }
                val member = joined ?: (supergroup?.status?.let { it !is TdApi.ChatMemberStatusLeft && it !is TdApi.ChatMemberStatusBanned } == true)
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val shareText = listOfNotNull(groupFull?.description?.takeIf { it.isNotBlank() }, shareLink).joinToString("\n\n")
                    if (!member) ProfileAction(Icons.Rounded.PersonAdd, stringResource(if (group.isChannel) R.string.profile_subscribe else R.string.profile_join)) {
                        joined = true
                        scope.launch { runCatching { graph.td.send(TdApi.JoinChat(chatId)) }.onFailure { joined = false } }
                    }
                    if (!group.isChannel) ProfileAction(Icons.AutoMirrored.Rounded.Chat, stringResource(R.string.profile_message)) { navigator.open(ChatKey(chatId)) }
                    if (member) androidx.compose.runtime.key(effectiveMuted) { MuteAction(graph, chatId, effectiveMuted) }
                    groupFull?.linkedChatId?.takeIf { it != 0L }?.let { linked ->
                        ProfileAction(if (group.isChannel) Icons.Rounded.Forum else Icons.Rounded.Campaign, stringResource(if (group.isChannel) R.string.profile_discussion else R.string.profile_channel)) { navigator.open(ChatKey(linked)) }
                    }
                    if (shareLink != null) ProfileAction(Icons.Rounded.Share, stringResource(if (group.isChannel) R.string.profile_link else R.string.profile_share)) {
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, shareText)
                        shareContext.startActivity(android.content.Intent.createChooser(send, null))
                    }
                    if (com.pixelgram.android.feature.admin.canManage(supergroup?.status)) ProfileAction(Icons.Rounded.Settings, stringResource(R.string.admin_manage)) { navigator.open(com.pixelgram.android.nav.ManageChatKey(chatId)) }
                    else if (member) ProfileAction(Icons.AutoMirrored.Rounded.Logout, stringResource(R.string.chat_leave)) { confirmLeave = true }
                }
                Spacer(Modifier.height(8.dp))
                val context = LocalContext.current
                val copiedText = stringResource(R.string.profile_copied)
                val copy: (String) -> Unit = { value ->
                    context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText(null, value))
                    android.widget.Toast.makeText(context, copiedText, android.widget.Toast.LENGTH_SHORT).show()
                }
                val about = groupFull?.description.orEmpty()
                val names = supergroup?.usernames?.activeUsernames?.toList().orEmpty()
                val rows = buildList {
                    if (about.isNotBlank()) add("about")
                    if (names.isNotEmpty()) add("u:" + names.first())
                    groupFull?.inviteLink?.inviteLink?.takeIf { names.isEmpty() }?.let { add("link:$it") }
                    add("id")
                }
                SettingsGroup {
                    rows.forEachIndexed { index, row ->
                        val position = com.pixelgram.android.ui.components.segmentPosition(index, rows.size)
                        when {
                            row == "about" -> SettingsItem(about, position, stringResource(R.string.profile_description), Icons.Rounded.Info, pill = true, onLongClick = { copy(about) }, headlineContent = {
                                com.pixelgram.android.ui.components.PricedText(androidx.compose.ui.text.AnnotatedString(about), MaterialTheme.colorScheme.primary)
                            })
                            row.startsWith("u:") -> {
                                val name = row.removePrefix("u:")
                                val extra = names.drop(1)
                                SettingsItem(
                                    "t.me/$name",
                                    position,
                                    stringResource(R.string.profile_link),
                                    Icons.Rounded.Link,
                                    pill = true,
                                    onClick = { collectible = name },
                                    onLongClick = { copy("https://t.me/$name") },
                                    headlineContent = {
                                        Column {
                                            Text("t.me/$name")
                                            if (extra.isNotEmpty()) {
                                                val also = stringResource(R.string.profile_also)
                                                val accent = MaterialTheme.colorScheme.primary
                                                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                                                val text = androidx.compose.ui.text.buildAnnotatedString {
                                                    withStyle(androidx.compose.ui.text.SpanStyle(color = muted)) { append("$also ") }
                                                    extra.forEachIndexed { i, other ->
                                                        if (i > 0) withStyle(androidx.compose.ui.text.SpanStyle(color = muted)) { append(", ") }
                                                        withLink(androidx.compose.ui.text.LinkAnnotation.Clickable(other) { collectible = other }) {
                                                            withStyle(androidx.compose.ui.text.SpanStyle(color = accent)) { append("@$other") }
                                                        }
                                                    }
                                                }
                                                Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp))
                                            }
                                        }
                                    },
                                    trailing = { androidx.compose.material3.IconButton(onClick = { groupQr = name }) { Icon(Icons.Rounded.QrCode2, stringResource(R.string.profile_share)) } },
                                )
                            }
                            row.startsWith("link:") -> {
                                val link = row.removePrefix("link:")
                                SettingsItem(link, position, stringResource(R.string.profile_link), Icons.Rounded.Link, pill = true, onLongClick = { copy(link) })
                            }
                            row == "id" -> SettingsItem(chatId.toString(), position, "ID", Icons.Rounded.Tag, pill = true, onLongClick = { copy(chatId.toString()) })
                        }
                    }
                }
            }
            CommunityProfileCard(graph, chatId)
            full?.rating?.takeIf { !self || it.level > 0 }?.let { rating ->
                if (ratingOpen) RatingSheet(rating, user?.firstName.orEmpty()) { ratingOpen = false }
            }
            val npContext = LocalContext.current
            val badgeMap by graph.remote.badges.collectAsState()
            val supporter = self && (snapshot.meId in badgeMap || snapshot.meId in com.pixelgram.android.pixel.PixelRemote.BadgeOwners)
            val scrobbled by androidx.compose.runtime.produceState<NowPlayingTrack?>(null, self, userId) {
                if (!self) {
                    value = NowPlayingFeed.shared(userId, npContext)
                    return@produceState
                }
                while (true) {
                    value = NowPlayingFeed.current(npContext)
                    kotlinx.coroutines.delay(30_000)
                }
            }
            scrobbled?.let { track ->
                Spacer(Modifier.height(16.dp))
                NowPlayingCard(track) { com.pixelgram.android.nav.PendingNav.external = track.trackUrl ?: track.profileUrl }
            }
            if (scrobbled == null) full?.firstProfileAudio?.let { audio ->
                Spacer(Modifier.height(16.dp))
                val playlist = stringResource(R.string.player_playlist_of, playlistName(user))
                ProfileMusicCard(audio, onOpen = {
                    com.pixelgram.android.feature.player.FullPlayer.view = com.pixelgram.android.feature.player.PlayerView.Queue
                    scope.launch {
                        val st = graph.music.state.value
                        if (st.source == playlist && st.track != null) {
                            com.pixelgram.android.feature.player.FullPlayer.open = true
                        } else {
                            val all = runCatching { graph.td.send(TdApi.GetUserProfileAudios(userId, 0, 100)).audios.toList() }.getOrNull()
                            graph.music.queue(all?.takeIf { it.isNotEmpty() } ?: listOf(audio), playlist)
                            com.pixelgram.android.feature.player.FullPlayer.open = true
                        }
                    }
                }, onPlay = {
                    scope.launch {
                        val all = runCatching { graph.td.send(TdApi.GetUserProfileAudios(userId, 0, 100)).audios.toList() }.getOrNull()
                        graph.music.play(all?.takeIf { it.isNotEmpty() } ?: listOf(audio), 0, playlist)
                    }
                })
            }
            val phone = user?.phone.orEmpty()
            val showDetails = appearance.phoneDetails && !self && phone.isNotBlank()
            val phoneDetails by produceState<String?>(null, phone, showDetails) {
                value = if (!showDetails) null else withContext(Dispatchers.Default) {
                    runCatching { Phones.details(phone) }.getOrNull()?.let { d ->
                        listOfNotNull("${d.flag} ${d.country}", d.carrier).joinToString(" · ")
                    }
                }
            }
            val birthday = full?.birthdate
            full?.personalChatId?.takeIf { it != 0L }?.let { personal ->
                Spacer(Modifier.height(16.dp))
                PersonalChannelCard(graph, personal) { navigator.open(ChatKey(personal)) }
            }
            Spacer(Modifier.height(8.dp))
            if (userId != 0L) {
                val linkColor = MaterialTheme.colorScheme.primary
                val bioText = remember(full, linkColor) { full?.bio?.let { com.pixelgram.android.nav.linkedText(it, linkColor, opener) } }
                UserInfoRows(
                    graph = graph,
                    userId = userId,
                    user = user,
                    full = full,
                    self = self,
                    names = user?.usernames?.takeIf { it.isNotEmpty() } ?: listOfNotNull(username),
                    phoneDetails = phoneDetails,
                    hidePhone = appearance.hidePhone,
                    bioText = bioText,
                    onUsername = { if (self) navigator.open(com.pixelgram.android.nav.UsernameKey) else collectible = it },
                    onQr = { showQr = true },
                    onNoteChanged = { scope.launch { full = runCatching { graph.td.send(TdApi.GetUserFullInfo(userId)) }.getOrNull() } },
                )
            }
            if (user?.deleted != true) {
                ProfileTabs(
                    graph,
                    navigator,
                    userId,
                    chatId,
                    full,
                    supergroupId = group?.supergroupId ?: 0L,
                    isChannel = group?.isChannel == true,
                    onOpenUser = { navigator.open(com.pixelgram.android.nav.ProfileKey(it)) },
                )
            }
            Spacer(Modifier.height(24.dp + com.pixelgram.android.ui.components.LocalBottomBarPadding.current))
        }
        androidx.compose.material3.pulltorefresh.PullToRefreshDefaults.LoadingIndicator(
            state = ptr,
            isRefreshing = refreshing,
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding(),
        )
        }
    }
    }
    }
    MediaSelectionBar(graph, navigator)
    collectible?.let { name -> UsernameSheet(graph, name, if (userId != 0L) userId else chatId) { collectible = null } }
    if (showQr && username != null) ProfileQrSheet(username) { showQr = false }
    if (confirmLeave && group != null) {
        ChatRemovalDialog(
            kinds = listOf(if (group.isChannel) ChatKind.Channel else ChatKind.Group),
            names = title,
            onDismiss = { confirmLeave = false },
        ) {
            confirmLeave = false
            scope.launch {
                runCatching { graph.td.send(TdApi.LeaveChat(chatId)) }
                navigator.back()
            }
        }
    }
    groupQr?.let { name -> ProfileQrSheet(name) { groupQr = null } }
}

@Composable
internal fun CommunityProfileCard(graph: AppGraph, chatId: Long) {
    val snapshot by graph.store.snapshot.collectAsState()
    androidx.compose.runtime.LaunchedEffect(chatId) { graph.store.ensureChatCommunity(chatId) }
    val communityId = snapshot.chatCommunities[chatId] ?: return
    val info = snapshot.communities[communityId] ?: return
    val chats by androidx.compose.runtime.produceState<Int?>(null, communityId) {
        value = runCatching { graph.td.send(TdApi.GetCommunityFullInfo(communityId)) }.getOrNull()?.chats?.size
    }
    androidx.compose.material3.Surface(
        onClick = { com.pixelgram.android.feature.community.TdCommunityWindows.open = communityId },
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(12.dp),
        ) {
            com.pixelgram.android.feature.community.CommunityAvatar(graph, communityId, 44.dp)
            Column {
                Text(info.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    chats?.let { count ->
                        androidx.compose.ui.res.stringResource(R.string.community_profile_sub, androidx.compose.ui.res.pluralStringResource(R.plurals.community_chats_count, count, count))
                    } ?: androidx.compose.ui.res.stringResource(R.string.community_title),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RowScope.ProfileAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    checked: Boolean = false,
    shake: Int = 0,
    onClick: () -> Unit,
) {
    val rotation = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(shake) {
        if (shake == 0) return@LaunchedEffect
        for (angle in floatArrayOf(-22f, 18f, -12f, 8f, -4f, 0f)) rotation.animateTo(angle, androidx.compose.animation.core.tween(70))
    }
    val container by androidx.compose.animation.animateColorAsState(
        if (checked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "action-container",
    )
    val content by androidx.compose.animation.animateColorAsState(
        if (checked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "action-content",
    )
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        androidx.compose.material3.Button(
            onClick = onClick,
            shapes = ButtonDefaults.shapes(),
            colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.fillMaxWidth().height(64.dp),
        ) {
            val spatial = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
            androidx.compose.animation.AnimatedContent(
                icon,
                transitionSpec = {
                    (androidx.compose.animation.scaleIn(spatial, initialScale = 0.4f) + androidx.compose.animation.fadeIn()) togetherWith
                        (androidx.compose.animation.scaleOut(targetScale = 0.4f) + androidx.compose.animation.fadeOut())
                },
                label = "action-icon",
            ) { current ->
                Icon(current, null, modifier = Modifier.size(26.dp).graphicsLayer { rotationZ = rotation.value; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.1f) })
            }
        }
        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

@Composable
private fun RowScope.MuteAction(graph: AppGraph, chatId: Long, initiallyMuted: Boolean) {
    val scope = rememberCoroutineScope()
    var muted by remember(chatId, initiallyMuted) { mutableStateOf(initiallyMuted) }
    var shake by remember { mutableStateOf(0) }
    ProfileAction(
        if (muted) Icons.Rounded.NotificationsOff else Icons.Rounded.NotificationsActive,
        stringResource(if (muted) R.string.profile_unmute else R.string.profile_mute),
        checked = muted,
        shake = shake,
    ) {
        muted = !muted
        shake++
        val target = muted
        scope.launch {
            runCatching {
                graph.td.send(TdApi.SetChatNotificationSettings(chatId, TdApi.ChatNotificationSettings().apply {
                    useDefaultMuteFor = false
                    muteFor = if (target) Int.MAX_VALUE else 0
                    useDefaultSound = true
                    useDefaultShowPreview = true
                    useDefaultMuteStories = true
                    useDefaultShowStoryPoster = true
                    useDefaultDisablePinnedMessageNotifications = true
                    useDefaultDisableMentionNotifications = true
                }))
            }.onFailure { muted = !target }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProfileMusicCard(audio: TdApi.Audio, onOpen: () -> Unit, onPlay: () -> Unit) {
    val graph = com.pixelgram.android.LocalGraph.current
    val snapshot by graph.store.snapshot.collectAsState()
    val covers by graph.covers.found.collectAsState()
    val coverId = audio.albumCoverThumbnail?.file?.id ?: audio.externalAlbumCovers?.maxByOrNull { it.width }?.file?.id ?: 0
    LaunchedEffect(coverId) { if (coverId != 0) graph.store.requestFileAsync(coverId) }
    val path = snapshot.files[coverId] ?: graph.covers.key(audio)?.let { covers[it] }
    val cover: Any? = path?.let { java.io.File(it) } ?: audio.albumCoverMinithumbnail?.data
    val dark = com.pixelgram.android.ui.theme.LocalDarkTheme.current
    val scheme by androidx.compose.runtime.produceState<androidx.compose.material3.ColorScheme?>(null, path, dark) {
        value = path?.let {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { com.pixelgram.android.feature.player.coverPalette(it) }.getOrNull()
                    ?.let { palette -> (palette.getOrNull(3) ?: palette.firstOrNull())?.let { seed -> com.pixelgram.android.feature.player.schemeFromSeed(seed.toArgb(), dark) } }
            }
        }
    }
    val container by androidx.compose.animation.animateColorAsState(scheme?.primaryContainer ?: MaterialTheme.colorScheme.primaryContainer, label = "card")
    val content by androidx.compose.animation.animateColorAsState(scheme?.onPrimaryContainer ?: MaterialTheme.colorScheme.onPrimaryContainer, label = "card-content")
    val music by graph.music.state.collectAsState()
    val current = music.track?.fileId == audio.audio.id
    val playing = current && music.playing
    androidx.compose.material3.Surface(
        onClick = onOpen,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
        color = container,
        contentColor = content,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) {
        Box {
            if (cover != null) {
                coil.compose.AsyncImage(
                    model = cover,
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.matchParentSize().graphicsLayer { alpha = 0.22f }.then(if (android.os.Build.VERSION.SDK_INT >= 31) Modifier.blur(28.dp) else Modifier),
                )
            }
            Column(
                Modifier
                    .padding(14.dp)
                    .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        Modifier.size(72.dp).clip(androidx.compose.material3.MaterialShapes.Cookie9Sided.toShape()).background(content.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.MusicNote, null, tint = content)
                        if (cover != null) coil.compose.AsyncImage(model = cover, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.matchParentSize())
                    }
                    Column(Modifier.weight(1f)) {
                        Text(audio.title.ifBlank { audio.fileName }, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        if (audio.performer.isNotBlank()) Text(audio.performer, style = MaterialTheme.typography.bodyMedium, color = content.copy(alpha = 0.8f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    androidx.compose.material3.FilledIconButton(
                        onClick = {
                            if (current) graph.music.toggle() else onPlay()
                        },
                        shapes = androidx.compose.material3.IconButtonDefaults.shapes(),
                        colors = androidx.compose.material3.IconButtonDefaults.filledIconButtonColors(containerColor = content, contentColor = container),
                        modifier = Modifier.size(52.dp),
                    ) { com.pixelgram.android.feature.player.PlayPauseMorph(playing, 26.dp) }
                }
                if (current && music.duration > 0) {
                    com.pixelgram.android.feature.player.WavySeekBar(
                        fraction = (music.position.toFloat() / music.duration).coerceIn(0f, 1f),
                        onSeek = { fraction -> graph.music.seekTo((fraction * music.duration).toLong()) },
                        modifier = Modifier.fillMaxWidth(),
                        playing = playing,
                        durationMs = music.duration,
                    )
                }
            }
            com.pixelgram.android.feature.chat.DownloadBadge(audio.audio.id, Modifier.align(Alignment.BottomEnd).padding(12.dp))
        }
    }
}

internal fun playlistName(user: com.pixelgram.android.td.UserInfo?): String {
    if (user == null) return ""
    val words = (user.firstName.split(' ') + user.lastName.split(' ')).map { it.trim() }.filter { word -> word.any { it.isLetterOrDigit() } }
    return words.firstOrNull() ?: user.name
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GroupProfileMoreMenu(graph: AppGraph, navigator: Navigator, chatId: Long, group: TdApi.ChatTypeSupergroup, supergroup: TdApi.Supergroup?, groupFull: TdApi.SupergroupFullInfo?, expanded: Boolean, onDismiss: () -> Unit, onLeave: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var folders by remember { mutableStateOf(false) }
    val chat = remember(chatId) { graph.store.chat(chatId) }
    val member = supergroup?.status?.let { it !is TdApi.ChatMemberStatusLeft && it !is TdApi.ChatMemberStatusBanned } ?: false
    val publicName = supergroup?.usernames?.activeUsernames?.firstOrNull()
    val shareLink = publicName?.let { "https://t.me/$it" } ?: groupFull?.inviteLink?.inviteLink
    val shareText = listOfNotNull(groupFull?.description?.takeIf { it.isNotBlank() }, shareLink).joinToString("\n\n")
    val title = chat?.title.orEmpty()
    androidx.compose.material3.DropdownMenuPopup(expanded = expanded, onDismissRequest = onDismiss) {
        androidx.compose.foundation.layout.Column(Modifier.width(240.dp), verticalArrangement = Arrangement.spacedBy(androidx.compose.material3.ListItemDefaults.SegmentedGap)) {
            var group1 = 1
            if (groupFull?.linkedChatId?.takeIf { it != 0L } != null) group1++
            com.pixelgram.android.feature.player.PlayerMenuGroup(group1) { segment ->
                var at = 0
                if (shareLink != null) {
                    at++
                    com.pixelgram.android.feature.player.MenuRow(Icons.Rounded.Share, stringResource(R.string.profile_share), segment(0)) {
                        onDismiss()
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, shareText)
                        context.startActivity(android.content.Intent.createChooser(send, null))
                    }
                }
                groupFull?.linkedChatId?.takeIf { it != 0L }?.let { linked ->
                    com.pixelgram.android.feature.player.MenuRow(Icons.Rounded.Forum, stringResource(R.string.profile_view_discussion), segment(at), trailing = true) { onDismiss(); navigator.open(ChatKey(linked)) }
                }
            }
            com.pixelgram.android.feature.player.PlayerMenuGroup(3) { segment ->
                com.pixelgram.android.feature.player.MenuRow(Icons.Rounded.AddToHomeScreen, stringResource(R.string.profile_shortcut), segment(0)) {
                    onDismiss()
                    runCatching {
                        val sm = context.getSystemService(android.content.pm.ShortcutManager::class.java) ?: return@runCatching
                        if (!sm.isRequestPinShortcutSupported) return@runCatching
                        val intent = android.content.Intent(context, com.pixelgram.android.MainActivity::class.java)
                            .setAction(com.pixelgram.android.notify.Notifier.OpenChatAction)
                            .putExtra(com.pixelgram.android.notify.Notifier.ExtraChat, chatId)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        val info = android.content.pm.ShortcutInfo.Builder(context, "chat_$chatId")
                            .setShortLabel(title.take(12).ifBlank { chatId.toString() })
                            .setLongLabel(title)
                            .setIcon(android.graphics.drawable.Icon.createWithResource(context, R.mipmap.ic_launcher))
                            .setIntent(intent)
                            .build()
                        sm.requestPinShortcut(info, null)
                    }
                }
                com.pixelgram.android.feature.player.MenuRow(Icons.Rounded.Folder, stringResource(R.string.profile_add_folder), segment(1)) { onDismiss(); folders = true }
                com.pixelgram.android.feature.player.MenuRow(Icons.Rounded.Lock, stringResource(R.string.chat_lock), segment(2), trailing = true) { onDismiss(); navigator.open(com.pixelgram.android.nav.ChatLockKey(chatId)) }
            }
            if (member && !com.pixelgram.android.feature.admin.canManage(supergroup?.status)) com.pixelgram.android.feature.player.PlayerMenuGroup(1) { segment ->
                com.pixelgram.android.feature.player.MenuRow(Icons.AutoMirrored.Rounded.Logout, stringResource(R.string.chat_leave), segment(0), error = true) { onDismiss(); onLeave() }
            }
        }
    }
    if (folders) {
        val list = graph.store.snapshot.collectAsState().value.folders
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { folders = false },
            title = { Text(stringResource(R.string.profile_add_folder)) },
            text = {
                Column {
                    list.forEach { folder ->
                        androidx.compose.material3.ListItem(
                            modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).clickable {
                                folders = false
                                scope.launch {
                                    runCatching {
                                        val current = graph.td.send(TdApi.GetChatFolder(folder.id))
                                        if (chatId !in current.includedChatIds) {
                                            current.includedChatIds = current.includedChatIds + chatId
                                            current.excludedChatIds = current.excludedChatIds.filter { it != chatId }.toLongArray()
                                            graph.td.send(TdApi.EditChatFolder(folder.id, current))
                                        }
                                    }
                                }
                            },
                            colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                            leadingContent = { Icon(Icons.Rounded.Folder, null) },
                            headlineContent = { Text(folder.title) },
                        )
                    }
                }
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { folders = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProfileMoreMenu(graph: AppGraph, navigator: Navigator, userId: Long, username: String?, full: TdApi.UserFullInfo?, expanded: Boolean, onDismiss: () -> Unit, onQr: () -> Unit, chatId: Long = 0L) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val photo = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val path = withContext(Dispatchers.IO) {
                runCatching {
                    val target = java.io.File(java.io.File(context.filesDir, "local-photos").apply { mkdirs() }, "$userId.jpg")
                    context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } }
                    target.absolutePath
                }.getOrNull()
            }
            graph.store.setLocalPhoto(userId, path)
        }
    }
    val blocked = full?.blockList != null
    val user = graph.store.snapshot.collectAsState().value.users[userId]
    var autoDelete by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var folders by remember { mutableStateOf(false) }
    androidx.compose.material3.DropdownMenuPopup(expanded = expanded, onDismissRequest = onDismiss) {
        androidx.compose.foundation.layout.Column(Modifier.width(240.dp), verticalArrangement = Arrangement.spacedBy(androidx.compose.material3.ListItemDefaults.SegmentedGap)) {
            com.pixelgram.android.feature.player.PlayerMenuGroup(3) { segment ->
                com.pixelgram.android.feature.player.MenuRow(Icons.Rounded.Timer, stringResource(R.string.profile_auto_delete), segment(0), trailing = true) { onDismiss(); autoDelete = true }
                com.pixelgram.android.feature.player.MenuRow(Icons.Rounded.Edit, stringResource(R.string.profile_edit), segment(1)) { onDismiss(); editing = true }
                if (user?.contact == true) {
                    com.pixelgram.android.feature.player.MenuRow(Icons.Rounded.Delete, stringResource(R.string.profile_delete_contact), segment(2)) {
                        onDismiss()
                        scope.launch { runCatching { graph.td.send(TdApi.RemoveContacts(longArrayOf(userId))) } }
                    }
                } else if (user != null && !user.bot) {
                    com.pixelgram.android.feature.player.MenuRow(Icons.Rounded.PersonAdd, stringResource(R.string.profile_add_contact), segment(2)) { onDismiss(); adding = true }
                }
            }
            com.pixelgram.android.feature.player.PlayerMenuGroup(2) { segment ->
                com.pixelgram.android.feature.player.MenuRow(Icons.Rounded.Lock, stringResource(R.string.profile_secret_chat), segment(0)) {
                    onDismiss()
                    scope.launch {
                        runCatching { graph.td.send(TdApi.CreateNewSecretChat(userId)) }.getOrNull()?.let { navigator.open(ChatKey(it.id)) }
                    }
                }
                com.pixelgram.android.feature.player.MenuRow(Icons.Rounded.Folder, stringResource(R.string.profile_add_folder), segment(1), trailing = true) { onDismiss(); folders = true }
            }
            if (chatId != 0L || username != null) com.pixelgram.android.feature.player.PlayerMenuGroup(if (chatId != 0L && username != null) 2 else 1) { segment ->
                var at = 0
                if (chatId != 0L) {
                    com.pixelgram.android.feature.player.MenuRow(Icons.Rounded.Lock, stringResource(R.string.chat_lock), segment(at)) { onDismiss(); navigator.open(com.pixelgram.android.nav.ChatLockKey(chatId)) }
                    at++
                }
                if (username != null) {
                    com.pixelgram.android.feature.player.MenuRow(Icons.Rounded.QrCode2, stringResource(R.string.profile_share), segment(at)) { onDismiss(); onQr() }
                }
            }
            com.pixelgram.android.feature.player.PlayerMenuGroup(1) { segment ->
                com.pixelgram.android.feature.player.MenuRow(Icons.Rounded.Block, stringResource(if (blocked) R.string.profile_unblock else R.string.profile_block), segment(0), error = true) {
                    onDismiss()
                    scope.launch { runCatching { graph.td.send(TdApi.SetMessageSenderBlockList(TdApi.MessageSenderUser(userId), if (blocked) null else TdApi.BlockListMain())) } }
                }
            }
        }
    }
    if (autoDelete) {
        val options = listOf(0 to R.string.auto_delete_off, 86_400 to R.string.auto_delete_day, 604_800 to R.string.auto_delete_week, 2_592_000 to R.string.auto_delete_month)
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { autoDelete = false },
            title = { Text(stringResource(R.string.profile_auto_delete)) },
            text = {
                Column {
                    options.forEach { (seconds, label) ->
                        androidx.compose.material3.ListItem(
                            modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).clickable {
                                autoDelete = false
                                scope.launch { runCatching { graph.td.send(TdApi.SetChatMessageAutoDeleteTime(userId, seconds)) } }
                            },
                            colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                            headlineContent = { Text(stringResource(label)) },
                        )
                    }
                }
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { autoDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    if ((editing || adding) && user != null) {
        val contactEdit = adding || user.contact
        val localName = graph.store.localName(userId)
        var first by remember { mutableStateOf(if (contactEdit) user.firstName else localName ?: user.firstName) }
        var last by remember { mutableStateOf(if (contactEdit) user.lastName else if (localName != null) "" else user.lastName) }
        val close = { editing = false; adding = false }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(if (adding) R.string.profile_add_contact else R.string.profile_edit), modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (!adding) {
                        Box {
                            com.pixelgram.android.ui.components.Avatar(user.name, userId, user.localPhoto ?: graph.store.snapshot.value.files[user.bigPhotoFileId] ?: graph.store.snapshot.value.files[user.photoFileId], user.minithumb, 112.dp)
                            androidx.compose.material3.FilledIconButton(
                                onClick = { photo.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                modifier = Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 4.dp).size(40.dp),
                            ) { Icon(Icons.Rounded.PhotoCamera, stringResource(R.string.profile_set_photo_for), Modifier.size(20.dp)) }
                        }
                        if (user.localPhoto != null) {
                            androidx.compose.material3.TextButton(onClick = { graph.store.setLocalPhoto(userId, null) }) { Text(stringResource(R.string.profile_remove_photo), color = MaterialTheme.colorScheme.error) }
                        }
                    }
                    androidx.compose.material3.OutlinedTextField(first, { first = it.take(64) }, label = { Text(stringResource(R.string.contact_first_name)) }, singleLine = true, shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                    androidx.compose.material3.OutlinedTextField(last, { last = it.take(64) }, label = { Text(stringResource(R.string.contact_last_name)) }, singleLine = true, shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(enabled = first.isNotBlank(), shapes = ButtonDefaults.shapes(), onClick = {
                    close()
                    if (contactEdit) {
                        graph.store.rememberOriginalName(userId, listOf(user.firstName, user.lastName).filter { it.isNotBlank() }.joinToString(" "))
                        scope.launch {
                            runCatching {
                                graph.td.send(TdApi.AddContact().apply {
                                    this.userId = userId
                                    contact = TdApi.ImportedContact().apply {
                                        phoneNumber = user.phone
                                        firstName = first.trim()
                                        lastName = last.trim()
                                    }
                                    sharePhoneNumber = false
                                })
                            }
                        }
                    } else {
                        val full = listOf(first.trim(), last.trim()).filter { it.isNotEmpty() }.joinToString(" ")
                        graph.store.setLocalName(userId, full.takeIf { it != listOf(user.firstName, user.lastName).filter { p -> p.isNotBlank() }.joinToString(" ") })
                    }
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = close) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    if (folders) {
        val list = graph.store.snapshot.collectAsState().value.folders
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { folders = false },
            title = { Text(stringResource(R.string.profile_add_folder)) },
            text = {
                Column {
                    list.forEach { folder ->
                        androidx.compose.material3.ListItem(
                            modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).clickable {
                                folders = false
                                scope.launch {
                                    runCatching {
                                        val current = graph.td.send(TdApi.GetChatFolder(folder.id))
                                        if (userId !in current.includedChatIds) {
                                            current.includedChatIds = current.includedChatIds + userId
                                            current.excludedChatIds = current.excludedChatIds.filter { it != userId }.toLongArray()
                                            graph.td.send(TdApi.EditChatFolder(folder.id, current))
                                        }
                                    }
                                }
                            },
                            colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                            leadingContent = { Icon(Icons.Rounded.Folder, null) },
                            headlineContent = { Text(folder.title) },
                        )
                    }
                }
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { folders = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RatingSheet(rating: TdApi.UserRating, name: String, onDismiss: () -> Unit) {
    var open by remember { mutableStateOf(true) }
    LaunchedEffect(open) { if (!open) onDismiss() }
    if (open) {
        val sheet = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val sheetScope = rememberCoroutineScope()
        ModalBottomSheet(onDismissRequest = { open = false }, sheetState = sheet) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                val span = (rating.nextLevelRating - rating.currentLevelRating).coerceAtLeast(1)
                val progress = if (rating.isMaximumLevelReached) 1f else ((rating.rating - rating.currentLevelRating).toFloat() / span).coerceIn(0f, 1f)
                Text("${rating.rating} / ${if (rating.isMaximumLevelReached) rating.rating else rating.nextLevelRating}", style = MaterialTheme.typography.titleLarge)
                androidx.compose.material3.LinearWavyProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.rating_level, rating.level), style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.weight(1f))
                    if (!rating.isMaximumLevelReached) Text(stringResource(R.string.rating_level, rating.level + 1), style = MaterialTheme.typography.labelLarge)
                }
                Text(stringResource(R.string.rating_title), style = MaterialTheme.typography.headlineSmallEmphasized)
                Text(stringResource(R.string.rating_text, name), textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = { sheetScope.launch { sheet.hide() }.invokeOnCompletion { open = false } }, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_understood)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UsernameSheet(graph: AppGraph, name: String, ownerId: Long, onDismiss: () -> Unit) {
    val info by produceState<TdApi.CollectibleItemInfo?>(null, name) {
        value = runCatching { graph.td.send(TdApi.GetCollectibleItemInfo(TdApi.CollectibleItemTypeUsername(name))) }.getOrNull()
    }
    val snapshot by graph.store.snapshot.collectAsState()
    val state = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { state.hide() }.invokeOnCompletion { onDismiss() } }
    val context = LocalContext.current
    val copiedText = stringResource(R.string.profile_copied)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(80.dp).clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.AlternateEmail, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onPrimary)
            }
            Spacer(Modifier.height(16.dp))
            val item = info
            val accent = MaterialTheme.colorScheme.primary
            val title = androidx.compose.ui.text.buildAnnotatedString {
                val template = stringResource(if (item != null) R.string.username_collectible_title else R.string.username_plain_title, "\u0000")
                val parts = template.split("\u0000")
                append(parts[0])
                withStyle(androidx.compose.ui.text.SpanStyle(color = accent)) { append("@$name") }
                if (parts.size > 1) append(parts[1])
            }
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(horizontal = 26.dp))
            val owner = snapshot.users[ownerId]
            if (owner != null) {
                Spacer(Modifier.height(12.dp))
                androidx.compose.material3.Surface(shape = androidx.compose.foundation.shape.CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 12.dp)) {
                        com.pixelgram.android.ui.components.Avatar(owner.name, ownerId, owner.localPhoto ?: snapshot.files[owner.photoFileId], owner.minithumb, 30.dp)
                        Spacer(Modifier.size(8.dp))
                        Text(owner.name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
            if (item != null) {
                Spacer(Modifier.height(16.dp))
                val date = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(item.purchaseDate * 1000L))
                val fiat = java.text.NumberFormat.getCurrencyInstance().apply { runCatching { currency = java.util.Currency.getInstance(item.currency) } }.format(java.math.BigDecimal.valueOf(item.amount, 2))
                val text = androidx.compose.ui.text.buildAnnotatedString {
                    append(stringResource(R.string.username_bought_on, date))
                    append(" ")
                    appendInlineContent("gram", "TON")
                    append(" ${formatAmount(item.cryptocurrencyAmount, 9)} ($fiat)")
                }
                Text(
                    text,
                    inlineContent = mapOf("gram" to androidx.compose.foundation.text.InlineTextContent(androidx.compose.ui.text.Placeholder(androidx.compose.ui.unit.TextUnit(16f, androidx.compose.ui.unit.TextUnitType.Sp), androidx.compose.ui.unit.TextUnit(16f, androidx.compose.ui.unit.TextUnitType.Sp), androidx.compose.ui.text.PlaceholderVerticalAlign.Center)) {
                        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.mini_gram_16), null)
                    }),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            Spacer(Modifier.height(20.dp))
            if (item != null) Button(
                onClick = { com.pixelgram.android.nav.PendingNav.external = item.url },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth().height(64.dp),
            ) { Text(stringResource(R.string.username_learn_more)) }
            Spacer(Modifier.height(8.dp))
            androidx.compose.material3.FilledTonalButton(
                onClick = {
                    context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText(null, "https://t.me/$name"))
                    android.widget.Toast.makeText(context, copiedText, android.widget.Toast.LENGTH_SHORT).show()
                    close()
                },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth().height(64.dp),
            ) { Text(stringResource(R.string.profile_copy_link)) }
        }
    }
}

private fun formatAmount(value: Long, decimals: Int): String {
    val scaled = java.math.BigDecimal.valueOf(value).movePointLeft(decimals).stripTrailingZeros()
    return java.text.NumberFormat.getNumberInstance().apply { maximumFractionDigits = decimals }.format(scaled)
}

internal fun birthdayText(context: android.content.Context, birthday: TdApi.Birthdate): String {
    val month = java.text.DateFormatSymbols.getInstance().months[birthday.month - 1]
    val base = if (birthday.year > 0) "${birthday.day} $month ${birthday.year}" else "${birthday.day} $month"
    if (birthday.year <= 0) return base
    val now = java.util.Calendar.getInstance()
    var age = now.get(java.util.Calendar.YEAR) - birthday.year
    val month0 = now.get(java.util.Calendar.MONTH) + 1
    if (month0 < birthday.month || (month0 == birthday.month && now.get(java.util.Calendar.DAY_OF_MONTH) < birthday.day)) age--
    return base + " (" + context.resources.getQuantityString(R.plurals.profile_age, age, age) + ")"
}

@Composable
private fun PersonalChannelCard(graph: AppGraph, chatId: Long, onOpen: () -> Unit) {
    val snapshot by graph.store.snapshot.collectAsState()
    val chat by produceState<TdApi.Chat?>(null, chatId) { value = runCatching { graph.td.send(TdApi.GetChat(chatId)) }.getOrNull() }
    val info by produceState<TdApi.Supergroup?>(null, chat) {
        value = (chat?.type as? TdApi.ChatTypeSupergroup)?.let { runCatching { graph.td.send(TdApi.GetSupergroup(it.supergroupId)) }.getOrNull() }
    }
    val c = chat ?: return
    val last = c.lastMessage
    val preview = last?.let { com.pixelgram.android.td.contentPreview(it.content).second }.orEmpty()
    androidx.compose.material3.Surface(
        onClick = onOpen,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.profile_personal_channel), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                info?.memberCount?.takeIf { it > 0 }?.let { count ->
                    androidx.compose.material3.Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                        Text(
                            androidx.compose.ui.res.pluralStringResource(R.plurals.chat_subscribers, count, count),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                val photo = c.photo?.small
                com.pixelgram.android.ui.components.Avatar(c.title, c.id, photo?.let { snapshot.files[it.id] }, c.photo?.minithumbnail?.data, 56.dp, onNeedFile = { photo?.let { graph.store.requestFileAsync(it.id) } })
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (last != null) Text(
                            java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT).format(java.util.Date(last.date * 1000L)),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val thumb = (last?.content as? TdApi.MessagePhoto)?.photo?.sizes?.minByOrNull { it.width }?.photo
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (thumb != null) {
                            LaunchedEffect(thumb.id) { graph.store.requestFileAsync(thumb.id) }
                            androidx.compose.material3.Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(4.dp), modifier = Modifier.size(24.dp)) {
                                coil.compose.AsyncImage(snapshot.files[thumb.id] ?: thumb.local.path, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                            }
                        }
                        val label = if (thumb == null) preview else stringResource(R.string.preview_photo)
                        if (label.isNotBlank()) Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProfileQrSheet(username: String, link: String = "https://t.me/$username", onDismiss: () -> Unit) {
        val context = LocalContext.current
        val qrSheet = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val qrScope = rememberCoroutineScope()
        ModalBottomSheet(onDismissRequest = { onDismiss() }, sheetState = qrSheet) {
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ExpressiveQrCode(link, Modifier.fillMaxWidth(0.85f).aspectRatio(1f))
                Text(if (link.startsWith("https://t.me/")) "@$username" else username, style = if (link.startsWith("https://t.me/")) MaterialTheme.typography.titleLargeEmphasized else MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { qrScope.launch { qrSheet.hide() }.invokeOnCompletion { onDismiss() } }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.action_close)) }
                    Button(
                        onClick = {
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
                            context.startActivity(Intent.createChooser(send, null))
                        },
                        shapes = ButtonDefaults.shapes(),
                    ) { Text(stringResource(R.string.action_share)) }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MediaSelectionBar(graph: AppGraph, navigator: Navigator) {
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { MediaSelection.items.clear() } }
    val items = MediaSelection.items
    com.pixelgram.android.nav.BackHandler(enabled = items.isNotEmpty()) { items.clear() }
    var forwarding by remember { mutableStateOf<List<TdApi.Message>?>(null) }
    var deleting by remember { mutableStateOf<List<TdApi.Message>?>(null) }
    val scope = rememberCoroutineScope()
    androidx.compose.animation.AnimatedVisibility(
        items.isNotEmpty(),
        enter = androidx.compose.animation.fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) + androidx.compose.animation.slideInVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { -it },
        exit = androidx.compose.animation.fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) + androidx.compose.animation.slideOutVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { -it },
    ) {
        androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp)) {
                IconButton(onClick = { items.clear() }) { Icon(Icons.Rounded.Close, stringResource(R.string.action_cancel)) }
                androidx.compose.animation.AnimatedContent(items.size, label = "sel-count") { n -> Text(n.toString(), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 8.dp)) }
                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                androidx.compose.animation.AnimatedVisibility(items.size == 1) {
                    IconButton(onClick = {
                        val m = items.first()
                        items.clear()
                        navigator.open(ChatKey(m.chatId))
                        com.pixelgram.android.nav.PendingNav.jump = m.chatId to m.id
                    }) { Icon(Icons.Rounded.Visibility, stringResource(R.string.media_show_in_chat)) }
                }
                IconButton(onClick = { forwarding = items.toList() }) { Icon(Icons.AutoMirrored.Rounded.Forward, stringResource(R.string.action_forward)) }
                IconButton(onClick = { deleting = items.toList() }) { Icon(Icons.Rounded.Delete, stringResource(R.string.action_delete)) }
            }
        }
    }
    forwarding?.let { list ->
        com.pixelgram.android.feature.chat.ForwardPicker(
            onPick = { target ->
                val ui = with(com.pixelgram.android.feature.chat.ChatUiMapper) { list.sortedBy { it.id }.map { it.ui() } }
                com.pixelgram.android.feature.chat.ForwardDrafts.map[target] = com.pixelgram.android.feature.chat.ForwardDraft(list.first().chatId, ui)
                forwarding = null
                items.clear()
                navigator.open(ChatKey(target))
            },
            onDismiss = { forwarding = null },
        )
    }
    deleting?.let { list ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(androidx.compose.ui.res.pluralStringResource(R.plurals.media_delete_title, list.size, list.size)) },
            confirmButton = {
                androidx.compose.material3.Button(
                    onClick = {
                        deleting = null
                        items.clear()
                        scope.launch { list.groupBy { it.chatId }.forEach { (chat, ms) -> runCatching { graph.td.send(TdApi.DeleteMessages(chat, ms.map { it.id }.toLongArray(), true)) } } }
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}
