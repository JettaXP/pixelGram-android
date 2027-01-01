package com.pixelgram.android.feature.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.rounded.Star
import kotlinx.coroutines.launch
import androidx.compose.material3.toShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import com.pixelgram.android.ui.components.Icon
import com.pixelgram.android.ui.components.PressIconButton as IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.nav.Navigator
import com.pixelgram.android.nav.PixelSettingsKey
import com.pixelgram.android.nav.ProfileKey
import com.pixelgram.android.nav.SettingsSectionKey
import com.pixelgram.android.ui.components.Avatar
import com.pixelgram.android.ui.components.HiddenPhone
import com.pixelgram.android.ui.components.SegmentPosition
import com.pixelgram.android.ui.components.SettingsGroup
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Favorite
import com.pixelgram.android.ui.components.SettingsItem
import com.pixelgram.android.ui.components.segmentPosition
import com.pixelgram.android.util.formatPhone
import org.drinkless.tdlib.TdApi

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsTab(graph: AppGraph, navigator: Navigator, onOpenDrawer: (() -> Unit)?, onBack: (() -> Unit)? = null) {
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val snapshot by graph.store.snapshot.collectAsState()
    val appearance by graph.appearance.state.collectAsState()
    val me = snapshot.users[snapshot.meId]
    var confirmLogout by remember { mutableStateOf(false) }
    var showQr by remember { mutableStateOf(false) }
    me?.username?.takeIf { showQr }?.let { name -> com.pixelgram.android.feature.profile.ProfileQrSheet(name) { showQr = false } }
    val pickAvatar = com.pixelgram.android.feature.profile.rememberAvatarPicker(graph)
    val scroll = rememberScrollState()
    val scrolled by remember { androidx.compose.runtime.derivedStateOf { scroll.value > 0 } }
    Scaffold(
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
        topBar = {
            androidx.compose.material3.TopAppBar(
                title = {
                    androidx.compose.animation.AnimatedVisibility(scrolled) {
                        Text(stringResource(R.string.tab_settings))
                    }
                },
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = if (scrolled) MaterialTheme.colorScheme.surfaceContainer else androidx.compose.ui.graphics.Color.Transparent,
                ),
                navigationIcon = {
                    if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
                    else if (onOpenDrawer != null) IconButton(onClick = onOpenDrawer) { Icon(Icons.Rounded.Menu, stringResource(R.string.action_menu)) }
                },
                actions = {
                    Row {
                        if (me?.username != null) IconButton(onClick = { showQr = true }) { Icon(Icons.Rounded.QrCode2, stringResource(R.string.profile_qr)) }
                        Box {
                            var more by remember { mutableStateOf(false) }
                            IconButton(onClick = { more = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.action_menu)) }
                            com.pixelgram.android.ui.components.ExpressiveMenu(more, { more = false },
                                com.pixelgram.android.ui.components.MenuEntry(Icons.AutoMirrored.Rounded.Logout, stringResource(R.string.settings_logout), error = true) {
                                    confirmLogout = true
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { _ ->
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            com.pixelgram.android.feature.profile.ProfileHeader(
                graph = graph,
                userId = snapshot.meId,
                title = me?.name.orEmpty(),
                subtitle = me?.username?.let { "@$it" },
                photoFileId = me?.bigPhotoFileId ?: 0,
                minithumb = me?.minithumb,
                verified = me?.verified == true,
                showCamera = true,
                onAvatarClick = pickAvatar,
            )
            if (me != null) {
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.Center) {
                    HiddenPhone("+" + formatPhone(me.phone), hidden = appearance.hidePhone)
                }
            }
            SettingsGroup {
                val openPixelSettings = remember(navigator) { { navigator.open(PixelSettingsKey()) } }
                Box(Modifier.pointerInput(scroll, navigator) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        if (!scroll.isScrollInProgress) return@awaitEachGesture
                        var movement = androidx.compose.ui.geometry.Offset.Zero
                        while (true) {
                            val touch = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                            if (touch.id != down.id || touch.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis) break
                            movement += touch.position - touch.previousPosition
                            if (movement.getDistance() > viewConfiguration.touchSlop) break
                            if (!touch.pressed) {
                                touch.consume()
                                openPixelSettings()
                                break
                            }
                        }
                    }
                }) {
                    SettingsItem(
                        title = stringResource(R.string.pixel_settings),
                        subtitle = stringResource(R.string.pixel_settings_sub),
                        painter = painterResource(R.drawable.ic_pixelgram),
                        iconBackground = MaterialTheme.colorScheme.primary,
                        iconTint = MaterialTheme.colorScheme.onPrimary,
                        iconShape = if (appearance.settingsShapes) androidx.compose.material3.MaterialShapes.Cookie12Sided.toShape() else androidx.compose.foundation.shape.CircleShape,
                        position = SegmentPosition.Single,
                        onClick = openPixelSettings,
                        link = "pg://pixel",
                    )
                }
            }
            SettingsGroup {
                val sections = SettingsSection.entries
                sections.forEachIndexed { index, section ->
                    SettingsItem(
                        title = stringResource(section.title),
                        subtitle = stringResource(section.subtitle),
                        icon = section.icon,
                        iconBackground = section.tone.container(MaterialTheme.colorScheme),
                        iconTint = section.tone.content(MaterialTheme.colorScheme),
                        iconShape = if (appearance.settingsShapes) section.shape() else androidx.compose.foundation.shape.CircleShape,
                        position = segmentPosition(index, sections.size),
                        onClick = { navigator.open(SettingsSectionKey(section.name)) },
                        link = "pg://settings/" + section.name.lowercase(),
                    )
                }
            }
            SettingsGroup {
                val balance by androidx.compose.runtime.produceState<org.drinkless.tdlib.TdApi.StarAmount?>(null) { value = com.pixelgram.android.feature.premium.starBalance(graph) }
                SettingsItem(
                    title = stringResource(R.string.premium_title),
                    painter = androidx.compose.ui.res.painterResource(R.drawable.tg_premium),
                    iconShape = if (appearance.settingsShapes) androidx.compose.material3.MaterialShapes.Cookie12Sided.toShape() else androidx.compose.foundation.shape.CircleShape,
                    iconBackground = Tone.Lavender.container(MaterialTheme.colorScheme),
                    iconTint = Tone.Lavender.content(MaterialTheme.colorScheme),
                    position = SegmentPosition.Top,
                    onClick = { navigator.open(com.pixelgram.android.nav.PremiumKey) },
                    link = "pg://premium",
                )
                SettingsItem(
                    title = stringResource(R.string.stars_title),
                    painter = androidx.compose.ui.res.painterResource(R.drawable.tg_stars),
                    iconShape = if (appearance.settingsShapes) androidx.compose.material3.MaterialShapes.Cookie9Sided.toShape() else androidx.compose.foundation.shape.CircleShape,
                    iconBackground = Tone.Gold.container(MaterialTheme.colorScheme),
                    iconTint = Tone.Gold.content(MaterialTheme.colorScheme),
                    position = SegmentPosition.Middle,
                    onClick = { navigator.open(com.pixelgram.android.nav.StarsKey) },
                    link = "pg://stars",
                ) { balance?.let { Text(com.pixelgram.android.feature.premium.stars(it), color = MaterialTheme.colorScheme.onSurfaceVariant) } }
                SettingsItem(
                    title = stringResource(R.string.business_title),
                    painter = androidx.compose.ui.res.painterResource(R.drawable.tg_business),
                    iconShape = if (appearance.settingsShapes) androidx.compose.material3.MaterialShapes.Clover4Leaf.toShape() else androidx.compose.foundation.shape.CircleShape,
                    iconBackground = Tone.Blue.container(MaterialTheme.colorScheme),
                    iconTint = Tone.Blue.content(MaterialTheme.colorScheme),
                    position = SegmentPosition.Bottom,
                    onClick = { navigator.open(com.pixelgram.android.nav.BusinessKey) },
                    link = "pg://business",
                )
            }
            HelpGroup(appearance.settingsShapes)
            Spacer(Modifier.height(24.dp + (if (onBack != null) 0.dp else com.pixelgram.android.ui.components.LocalBottomBarPadding.current)).let { if (onBack != null) it.navigationBarsPadding() else it })
        }
    }
    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text(stringResource(R.string.settings_logout)) },
            text = { Text(stringResource(R.string.settings_logout_confirm)) },
            confirmButton = {
                Button(
                    onClick = {
                        confirmLogout = false
                        graph.scope.launch {
                            runCatching { graph.td.send(TdApi.LogOut()) }
                            kotlinx.coroutines.delay(LogoutSettleMs)
                            com.pixelgram.android.account.Accounts.forgetActive(appContext, graph.td.accountId)
                        }
                    },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.settings_logout)) }
            },
            dismissButton = {
                OutlinedButton(onClick = { confirmLogout = false }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

private const val LogoutSettleMs = 1_500L

private data class HelpItem(
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val title: Int,
    val url: String,
    val shape: androidx.compose.ui.graphics.Shape,
    val tone: Tone,
)

@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HelpGroup(varied: Boolean) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val open: (String) -> Unit = { url -> com.pixelgram.android.nav.PendingNav.external = url }
    androidx.compose.material3.Text(
        stringResource(R.string.help_header),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 28.dp, top = 12.dp, bottom = 4.dp),
    )
    SettingsGroup {
        val colors = MaterialTheme.colorScheme
        val rows = listOf(
            HelpItem(Icons.Rounded.Forum, R.string.help_ask, "https://t.me/pixelGramForum", androidx.compose.material3.MaterialShapes.Pill.toShape(), Tone.Teal),
            HelpItem(Icons.Rounded.Public, R.string.help_site, "https://pixelgram.jettax.xyz/", androidx.compose.material3.MaterialShapes.Clover4Leaf.toShape(), Tone.Cyan),
            HelpItem(Icons.Rounded.Code, R.string.help_source, "https://github.com/JettaXP/pixelGram-android", androidx.compose.material3.MaterialShapes.Cookie9Sided.toShape(), Tone.Indigo),
            HelpItem(Icons.Rounded.Favorite, R.string.help_support, "pg://support", androidx.compose.material3.MaterialShapes.Heart.toShape(), Tone.Coral),
        )
        rows.forEachIndexed { i, item ->
            SettingsItem(
                title = stringResource(item.title),
                icon = item.icon,
                iconShape = if (varied) item.shape else androidx.compose.foundation.shape.CircleShape,
                iconBackground = item.tone.container(colors),
                iconTint = item.tone.content(colors),
                position = segmentPosition(i, rows.size),
                onClick = { if (item.url.startsWith("pg://")) com.pixelgram.android.nav.PendingNav.link = item.url else open(item.url) },
            )
        }
    }
    var taps by remember { mutableStateOf(0) }
    var debug by remember { mutableStateOf(false) }
    val version = remember {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val code = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
            "pixelGram ${info.versionName} ($code)"
        }.getOrDefault("pixelGram")
    }
    androidx.compose.material3.Text(
        version,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .androidx_combinedClick(onLongClick = { debug = true }) {
                taps++
                if (taps >= 5) {
                    taps = 0
                    debug = true
                }
            }
            .padding(vertical = 8.dp),
    )
    if (debug) DebugMenu { debug = false }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Modifier.androidx_combinedClick(onLongClick: () -> Unit, onClick: () -> Unit): Modifier =
    this.then(Modifier.combinedClickable(interactionSource = null, indication = null, onLongClick = onLongClick, onClick = onClick))
