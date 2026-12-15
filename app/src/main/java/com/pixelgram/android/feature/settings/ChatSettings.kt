package com.pixelgram.android.feature.settings

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.pixelgram.android.settings.ThemeMode
import com.pixelgram.android.ui.components.*
import com.pixelgram.android.ui.theme.LocalDarkTheme
import com.pixelgram.android.ui.theme.PixelDarkScheme
import com.pixelgram.android.ui.theme.PixelLightScheme
import com.pixelgram.android.feature.player.schemeFromSeed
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatSettings(graph: AppGraph, navigator: Navigator) {
    val settings by graph.appearance.state.collectAsState()
    val dark = LocalDarkTheme.current
    val store = graph.appearance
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
        BubblePreview(settings)
        CapsuleSlider(stringResource(R.string.pixel_font_size), settings.messageFontSize, 12..24, SegmentPosition.Bottom, "sp", 16) { size -> store.update { it.copy(messageFontSize = size) } }
    }
    val hasWallpaper = settings.chatWallpaper.isNotEmpty()
    SettingsGroup(stringResource(R.string.chat_wallpaper)) {
        SettingsItem(stringResource(R.string.chat_pick_wallpaper), if (hasWallpaper) SegmentPosition.Top else SegmentPosition.Single, icon = Icons.Rounded.Wallpaper, onClick = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageAndVideo)) })
        if (failed) Text(stringResource(R.string.chat_bad_wallpaper), color = MaterialTheme.colorScheme.error)
        if (hasWallpaper) {
            SettingsSwitch(stringResource(R.string.chat_wallpaper_colors), settings.wallpaperColors, { enabled -> store.update { it.copy(wallpaperColors = enabled) } }, SegmentPosition.Middle)
            SettingsItem(stringResource(R.string.chat_reset_wallpaper), SegmentPosition.Bottom, icon = Icons.Rounded.Delete, onClick = { store.update { it.copy(chatWallpaper = "", wallpaperSeed = 0, wallpaperColors = false) } })
        }
    }
    val themes by graph.store.chatThemes.collectAsState()
    val colors = remember(themes, settings.themeSeed) {
        buildList {
            add(0)
            addAll(listOf(0x2376cc, 0x008570, 0x7252b9, 0xbd4065, 0xb46916, 0x88564a, 0x336672).map { it or 0xff000000.toInt() })
            themes.forEach { theme ->
                listOfNotNull(theme.lightSettings, theme.darkSettings).forEach { add(it.accentColor or 0xff000000.toInt()) }
            }
            add(settings.themeSeed)
        }.distinct()
    }
    val active = settings.themeSeed.takeUnless { settings.dynamicColor || settings.monochrome || settings.wallpaperColors }
    val applySeed = { seed: Int -> store.update { it.copy(themeSeed = seed, dynamicColor = false, monochrome = false, wallpaperColors = false) } }
    var browse by remember { mutableStateOf(false) }
    if (browse) {
        var draft by remember { mutableIntStateOf(active ?: 0) }
        val scheme = remember(draft, dark) {
            if (draft != 0) schemeFromSeed(draft, dark) else if (dark) PixelDarkScheme else PixelLightScheme
        }
        AlertDialog(onDismissRequest = { browse = false }, title = { Text(stringResource(R.string.chat_themes)) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MaterialTheme(colorScheme = scheme) { BubblePreview(settings.copy(chatWallpaper = "")) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    colors.forEach { seed -> PaletteChoice(seed, draft == seed) { draft = seed } }
                }
            }
        }, confirmButton = {
            TextButton(onClick = { applySeed(draft); browse = false }) { Text(stringResource(R.string.action_apply)) }
        }, dismissButton = {
            TextButton(onClick = { browse = false }) { Text(stringResource(R.string.action_cancel)) }
        })
    }
    SettingsGroup(stringResource(R.string.pixel_theme)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(8.dp)) {
            items(colors.size) { i ->
                val seed = colors[i]
                PaletteChoice(seed, active == seed) { applySeed(seed) }
            }
        }
        SettingsItem(stringResource(if (dark) R.string.chat_day else R.string.chat_night), SegmentPosition.Top, icon = if (dark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode, onClick = { store.update { it.copy(themeMode = if (dark) ThemeMode.Light else ThemeMode.Dark) } })
        SettingsItem(stringResource(R.string.chat_themes), SegmentPosition.Bottom, icon = Icons.Rounded.Palette, onClick = { browse = true })
    }
    SettingsGroup(stringResource(R.string.chat_corners)) {
        CapsuleSlider(stringResource(R.string.pixel_bubble_radius), settings.bubbleRadius, 4..28, SegmentPosition.Top, default = 18) { v -> store.update { it.copy(bubbleRadius = v) } }
        CapsuleSlider(stringResource(R.string.pixel_bubble_tail), settings.bubbleTailRadius, 0..18, SegmentPosition.Bottom, default = 4) { v -> store.update { it.copy(bubbleTailRadius = v) } }
    }
    SettingsGroup(stringResource(R.string.pixel_chat_list)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(false, true).forEach { three ->
                FilterChip(selected = settings.threeLines == three, onClick = { store.update { it.copy(threeLines = three) } }, modifier = Modifier.weight(1f),
                    label = { Text(stringResource(if (three) R.string.chat_three else R.string.chat_two)) }, leadingIcon = { Icon(if (three) Icons.Rounded.ViewHeadline else Icons.Rounded.ViewList, null) })
            }
        }
    }
    SettingsGroup {
        SettingsItem(stringResource(R.string.pixel_double_tap), SegmentPosition.Top, stringResource(R.string.pixel_double_tap_sub), onClick = { navigator.open(QuickReactionKey) }) {
            com.pixelgram.android.feature.chat.ReactionGlyph(settings.doubleTapEmoji, 26.dp)
        }
        SettingsSwitch(stringResource(R.string.theme_replies), settings.themeReplies, { enabled -> store.update { it.copy(themeReplies = enabled) } }, SegmentPosition.Middle)
        SettingsSwitch(stringResource(R.string.theme_wallpapers), settings.themeWallpapers, { enabled -> store.update { it.copy(themeWallpapers = enabled) } }, SegmentPosition.Middle)
        SettingsItem(stringResource(R.string.stickers_title), SegmentPosition.Bottom, stringResource(R.string.stickers_sub), Icons.Rounded.EmojiEmotions, onClick = { navigator.open(StickersKey) })
    }
    AppIconSettings { navigator.open(it) }
    Spacer(Modifier.height(24.dp))
}

@Composable
private fun PaletteChoice(seed: Int, selected: Boolean, pick: () -> Unit) {
    val color = if (seed == 0) PixelLightScheme.primary else Color(seed)
    val label = if (seed == 0) stringResource(R.string.shot_theme_default) else "#%06X".format(seed and 0xffffff)
    Surface(selected = selected, onClick = pick, shape = CircleShape, color = color,
        modifier = Modifier.size(48.dp).semantics { contentDescription = label }) {
        Box(contentAlignment = Alignment.Center) {
            if (selected) Icon(Icons.Rounded.Check, null, tint = if (color.luminance() > 0.18f) Color.Black else Color.White)
        }
    }
}
