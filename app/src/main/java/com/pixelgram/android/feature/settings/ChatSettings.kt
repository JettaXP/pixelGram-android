package com.pixelgram.android.feature.settings

import android.content.Context
import androidx.compose.foundation.clickable
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import com.pixelgram.android.feature.chat.palette
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.drinkless.tdlib.TdApi
import com.pixelgram.android.feature.chat.TelegramBackground
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.ContentFrame
import com.google.android.material.color.utilities.QuantizerCelebi
import com.google.android.material.color.utilities.Score
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.feature.pixel.*
import com.pixelgram.android.nav.*
import com.pixelgram.android.settings.AppearanceSettings
import com.pixelgram.android.settings.ThemeMode
import com.pixelgram.android.ui.components.*
import com.pixelgram.android.ui.theme.LocalDarkTheme
import com.pixelgram.android.ui.theme.chatScheme
import com.pixelgram.android.ui.theme.systemScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@android.annotation.SuppressLint("RestrictedApi")
private fun wallpaperColor(context: Context, uri: Uri): Int {
    val resolver = context.contentResolver
    val bitmap = if (resolver.getType(uri)?.startsWith("video/") == true) {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(context, uri)
            reader.getScaledFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 128, 128)
        } finally {
            reader.release()
        }
    } else {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        opts.inSampleSize = (maxOf(opts.outWidth, opts.outHeight) / 128).coerceAtLeast(1)
        opts.inJustDecodeBounds = false
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    } ?: error("wallpaper")
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    bitmap.recycle()
    return Score.score(QuantizerCelebi.quantize(pixels, 128)).first()
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun ChatWallpaper(value: String, modifier: Modifier) {
    if (value.isBlank()) return
    val context = LocalContext.current
    val uri = remember(value) { Uri.parse(value) }
    val video by produceState(false, uri) {
        this.value = withContext(Dispatchers.IO) { runCatching { context.contentResolver.getType(uri)?.startsWith("video/") == true }.getOrDefault(false) }
    }
    if (!video) {
        coil.compose.AsyncImage(uri, null, modifier = modifier, contentScale = ContentScale.Crop)
        return
    }
    var player by remember(uri) { mutableStateOf<ExoPlayer?>(null) }
    LifecycleResumeEffect(uri) {
        val active = ExoPlayer.Builder(context).build().apply {
            volume = 0f
            trackSelectionParameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, true).build()
            repeatMode = Player.REPEAT_MODE_ONE
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
            play()
        }
        player = active
        onPauseOrDispose { active.release(); player = null }
    }
    player?.let { ContentFrame(player = it, modifier = modifier, contentScale = ContentScale.Crop, surfaceType = androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW) }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ChatSettings(graph: AppGraph, navigator: Navigator) {
    val settings by graph.appearance.state.collectAsState()
    val dark = LocalDarkTheme.current
    val themes by graph.store.chatThemes.collectAsState()
    val store = graph.appearance
    LaunchedEffect(graph) { graph.store.restoreChatThemes() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            failed = false
            val seed = withContext(Dispatchers.IO) {
                runCatching {
                    val color = wallpaperColor(context, uri)
                    context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    color
                }.getOrNull()
            }
            if (seed == null) failed = true else store.update { it.copy(chatWallpaper = uri.toString(), wallpaperSeed = seed) }
        }
    }
    SettingsGroup(stringResource(R.string.pixel_font_size)) {
        ChatThemePreview(graph, settings, themes.firstOrNull { it.name == settings.telegramTheme })
        CapsuleSlider(stringResource(R.string.pixel_font_size), settings.messageFontSize, 12..24, SegmentPosition.Bottom, "sp", 16) { size -> store.update { it.copy(messageFontSize = size) } }
    }
    val hasWallpaper = settings.chatWallpaper.isNotEmpty()
    SettingsGroup(stringResource(R.string.pg_header)) {
        var input by remember(settings.chatHeader) { mutableStateOf(settings.chatHeader.substringAfter("text:", "")) }
        SettingsItem(stringResource(R.string.app_name), SegmentPosition.Top, onClick = { store.update { it.copy(chatHeader = "") } })
        SettingsItem(stringResource(R.string.profile_username), SegmentPosition.Middle, onClick = { store.update { it.copy(chatHeader = "user") } })
        androidx.compose.material3.OutlinedTextField(
            value = input,
            onValueChange = { input = it.take(50) }, singleLine = true,
            label = { Text(stringResource(R.string.pg_custom)) },
            trailingIcon = { androidx.compose.material3.TextButton(enabled = input.isNotBlank(), onClick = { store.update { it.copy(chatHeader = "text:${input.trim()}") } }) { Text(stringResource(R.string.action_save)) } },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
    }
    SettingsGroup(stringResource(R.string.chat_wallpaper)) {
        SettingsItem(stringResource(R.string.chat_pick_wallpaper), if (hasWallpaper) SegmentPosition.Top else SegmentPosition.Single, icon = Icons.Rounded.Wallpaper, onClick = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageAndVideo)) })
        if (failed) Text(stringResource(R.string.chat_bad_wallpaper), color = MaterialTheme.colorScheme.error)
        if (hasWallpaper) {
            SettingsSwitch(stringResource(R.string.chat_wallpaper_colors), settings.wallpaperColors, { enabled -> store.update { it.copy(wallpaperColors = enabled) } }, SegmentPosition.Middle)
            SettingsItem(stringResource(R.string.chat_reset_wallpaper), SegmentPosition.Bottom, icon = Icons.Rounded.Delete, onClick = { store.update { it.copy(chatWallpaper = "", wallpaperSeed = 0, wallpaperColors = false) } })
        }
    }
    val applyTheme = { theme: TdApi.EmojiChatTheme? ->
        store.selectChatTheme(theme?.name.orEmpty(), theme?.lightSettings?.accentColor ?: 0, theme?.darkSettings?.accentColor ?: 0)
    }
    var browse by remember { mutableStateOf(false) }
    if (browse) {
        var draft by remember { mutableStateOf(settings.telegramTheme) }
        val selected = themes.firstOrNull { it.name == draft }
        val seed = selected?.variant(dark)?.accentColor ?: 0
        val scheme = if (seed == 0) systemScheme(dark) else remember(seed, dark) { chatScheme(seed, dark) }
        AlertDialog(onDismissRequest = { browse = false }, title = { Text(stringResource(R.string.chat_themes)) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MaterialTheme(colorScheme = scheme) {
                    ChatThemePreview(graph, settings, selected)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ThemeChoice(graph, null, draft.isEmpty()) { draft = "" }
                    themes.forEach { theme -> ThemeChoice(graph, theme, draft == theme.name) { draft = theme.name } }
                }
                if (themes.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }, confirmButton = {
            TextButton(enabled = draft.isEmpty() || selected != null, onClick = { applyTheme(selected); browse = false }) {
                Text(stringResource(R.string.action_apply))
            }
        }, dismissButton = {
            TextButton(onClick = { browse = false }) { Text(stringResource(R.string.action_cancel)) }
        })
    }
    SettingsGroup(stringResource(R.string.pixel_theme)) {
        Surface(shape = segmentShape(SegmentPosition.Top), color = MaterialTheme.colorScheme.surfaceContainer) {
            LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                item { ThemeChoice(graph, null, settings.telegramTheme.isEmpty()) { applyTheme(null) } }
                items(themes.size, key = { themes[it].name }) { i ->
                    val theme = themes[i]
                    ThemeChoice(graph, theme, settings.telegramTheme == theme.name) { applyTheme(theme) }
                }
            }
        }
        SettingsItem(stringResource(R.string.chat_themes), SegmentPosition.Bottom, icon = Icons.Rounded.Palette, onClick = { browse = true })
        ThemeOptions(settings, store::update)
    }
    SettingsGroup(stringResource(R.string.chat_corners)) {
        CapsuleSlider(stringResource(R.string.pixel_bubble_radius), settings.bubbleRadius, 4..28, SegmentPosition.Top, default = 18) { v -> store.update { it.copy(bubbleRadius = v) } }
        CapsuleSlider(stringResource(R.string.pixel_bubble_tail), settings.bubbleTailRadius, 0..18, SegmentPosition.Bottom, default = 4) { v -> store.update { it.copy(bubbleTailRadius = v) } }
    }
    SettingsGroup(stringResource(R.string.pixel_chat_list)) {
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            repeat(2) { index ->
                val three = index == 1
                ToggleButton(
                    checked = settings.threeLines == three,
                    onCheckedChange = { store.update { it.copy(threeLines = three) } },
                    shapes = if (three) ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else ButtonGroupDefaults.connectedLeadingButtonShapes(),
                    colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) {
                    Icon(if (three) Icons.Rounded.ViewHeadline else Icons.Rounded.ViewList, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(ToggleButtonDefaults.IconSpacing))
                    Text(stringResource(if (three) R.string.chat_three else R.string.chat_two),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }
    SettingsGroup {
        var choosing by remember { mutableStateOf(false) }
        val choices = mapOf("reaction" to R.string.pixel_double_tap, "reply" to R.string.action_reply,
            "save" to R.string.drawer_saved, "none" to R.string.tap_none)
        SettingsItem(stringResource(R.string.tap_behavior), SegmentPosition.Top,
            stringResource(choices[settings.doubleTapAction] ?: R.string.pixel_double_tap), onClick = { choosing = true })
        if (choosing) AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text(stringResource(R.string.tap_behavior)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    choices.forEach { (action, label) ->
                        val pick = {
                            store.update { it.copy(doubleTapAction = action) }
                            choosing = false
                        }
                        ListItem(Modifier.clickable(onClick = pick),
                            leadingContent = { RadioButton(settings.doubleTapAction == action, null) }) { Text(stringResource(label)) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
        SettingsSwitch(stringResource(R.string.topic_tabs), settings.forumTabs, { enabled -> store.update { it.copy(forumTabs = enabled) } }, SegmentPosition.Middle)
        if (settings.doubleTapAction == "reaction") SettingsItem(stringResource(R.string.pixel_double_tap), SegmentPosition.Middle, stringResource(R.string.pixel_double_tap_sub), onClick = { navigator.open(QuickReactionKey) }) {
            com.pixelgram.android.feature.chat.ReactionGlyph(settings.doubleTapEmoji, 26.dp)
        }
        SettingsSwitch(stringResource(R.string.theme_replies), settings.themeReplies, { enabled -> store.update { it.copy(themeReplies = enabled) } }, SegmentPosition.Middle)
        SettingsSwitch(stringResource(R.string.theme_wallpapers), settings.themeWallpapers, { enabled -> store.update { it.copy(themeWallpapers = enabled) } }, SegmentPosition.Middle)
        SettingsItem(stringResource(R.string.stickers_title), SegmentPosition.Bottom, stringResource(R.string.stickers_sub), Icons.Rounded.EmojiEmotions, onClick = { navigator.open(StickersKey) })
    }
    AppIconSettings { navigator.open(it) }
    Spacer(Modifier.height(24.dp))
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ThemeOptions(settings: AppearanceSettings, update: ((AppearanceSettings) -> AppearanceSettings) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        val modes = ThemeMode.entries
        modes.forEachIndexed { index, mode ->
            ToggleButton(
                checked = settings.themeMode == mode,
                onCheckedChange = { update { it.copy(themeMode = mode) } },
                colors = androidx.compose.material3.ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    modes.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    stringResource(
                        when (mode) {
                            ThemeMode.System -> R.string.theme_system
                            ThemeMode.Light -> R.string.theme_light
                            ThemeMode.Dark -> R.string.theme_dark
                        },
                    ),
                )
            }
        }
    }
    Spacer(Modifier.height(4.dp))
    SettingsSwitch(
        stringResource(R.string.pixel_dynamic_color),
        settings.dynamicColor,
        { value -> update { it.copy(dynamicColor = value, monochrome = if (value) false else it.monochrome) } },
        SegmentPosition.Top,
        stringResource(R.string.pixel_dynamic_color_sub),
        Icons.Rounded.Wallpaper,
        enabled = android.os.Build.VERSION.SDK_INT >= 31,
    )
    SettingsSwitch(
        stringResource(R.string.pixel_monochrome),
        settings.monochrome,
        { value -> update { it.copy(monochrome = value, dynamicColor = if (value) false else it.dynamicColor) } },
        SegmentPosition.Middle,
        stringResource(R.string.pixel_monochrome_sub),
        Icons.Rounded.Contrast,
    )
    SettingsSwitch(
        stringResource(R.string.pixel_snow),
        settings.snow,
        { value -> update { it.copy(snow = value) } },
        SegmentPosition.Middle,
        stringResource(R.string.pixel_snow_sub),
        Icons.Rounded.AcUnit,
        link = "pg://settings/chats",
    )
    SettingsSwitch(stringResource(R.string.pg_background_snow), settings.backgroundSnow, { value -> update { it.copy(backgroundSnow = value) } }, SegmentPosition.Middle)
    SettingsSwitch(stringResource(R.string.pg_fixed_wallpaper), settings.fixedWallpaper, { value -> update { it.copy(fixedWallpaper = value) } }, SegmentPosition.Bottom)
}

private fun TdApi.EmojiChatTheme.variant(dark: Boolean) = if (dark) darkSettings else lightSettings

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ThemeChoice(graph: AppGraph, theme: TdApi.EmojiChatTheme?, selected: Boolean, pick: () -> Unit) {
    val dark = LocalDarkTheme.current
    val variant = theme?.variant(dark)
    val seed = variant?.accentColor ?: 0
    val scheme = if (seed == 0) systemScheme(dark) else remember(seed, dark) { chatScheme(seed, dark) }
    val label = theme?.name ?: stringResource(if (android.os.Build.VERSION.SDK_INT >= 31) R.string.pixel_dynamic_color else R.string.shot_theme_default)
    val frame by androidx.compose.animation.animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0f),
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "Theme selection",
    )
    val shape = MaterialTheme.shapes.medium
    Surface(
        selected = selected,
        onClick = pick,
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(2.dp, frame),
        modifier = Modifier.size(78.dp, 104.dp).semantics { contentDescription = label },
    ) {
        Surface(Modifier.padding(4.dp), shape = MaterialTheme.shapes.small, color = scheme.surface) {
            Box {
                variant?.background?.let { background ->
                    val snapshot by graph.store.snapshot.collectAsState()
                    MaterialTheme(colorScheme = scheme) {
                        TelegramBackground(graph, background, snapshot.files, Modifier.matchParentSize(), thumbnail = true)
                    }
                }
                Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val colors = remember(variant) { variant?.outgoingMessageFill?.palette().orEmpty() }
                    val bubble = Modifier.size(42.dp, 21.dp)
                    Surface(
                        modifier = bubble.align(Alignment.End),
                        shape = CircleShape,
                        color = colors.firstOrNull() ?: scheme.primary,
                    ) {
                        if (colors.size > 1) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(colors)))
                    }
                    Surface(modifier = bubble, shape = CircleShape, color = scheme.surfaceContainerHighest) {}
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (theme == null) {
                            Surface(Modifier.size(25.dp), shape = CircleShape, color = scheme.primary) {
                                Column {
                                    Spacer(Modifier.weight(1f))
                                    Row(Modifier.weight(1f)) {
                                        Spacer(Modifier.weight(1f).fillMaxHeight().background(scheme.secondary))
                                        Spacer(Modifier.weight(1f).fillMaxHeight().background(scheme.tertiary))
                                    }
                                }
                            }
                        } else {
                            Text(theme.name, fontSize = 21.sp, lineHeight = 26.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatThemePreview(graph: AppGraph, settings: AppearanceSettings, theme: TdApi.EmojiChatTheme?) {
    val background = theme?.variant(LocalDarkTheme.current)?.background
    if (background == null || settings.chatWallpaper.isNotEmpty()) {
        BubblePreview(settings)
    } else {
        val snapshot by graph.store.snapshot.collectAsState()
        BubblePreview(settings) { modifier ->
            androidx.compose.animation.Crossfade(background, modifier, label = "Chat wallpaper") { current ->
                TelegramBackground(graph, current, snapshot.files, Modifier.fillMaxSize(), preview = true)
            }
        }
    }
}
