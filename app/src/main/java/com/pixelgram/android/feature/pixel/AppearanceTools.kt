package com.pixelgram.android.feature.pixel

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pixelgram.android.LocalGraph
import com.pixelgram.android.R
import com.pixelgram.android.nav.PixelSettingsKey
import com.pixelgram.android.settings.*
import com.pixelgram.android.ui.components.*
import com.pixelgram.android.ui.components.Icon
import com.pixelgram.android.ui.theme.LocalAppearance

internal typealias AppearanceChange = ((AppearanceSettings) -> AppearanceSettings) -> Unit

@Composable
internal fun AppIconSettings(open: (androidx.navigation3.runtime.NavKey) -> Unit) {
    val settings = LocalAppearance.current
    val customPack = currentCustomIcons()
    val packName = customPack?.let {
        LocalContext.current.getSharedPreferences("pack_names", android.content.Context.MODE_PRIVATE).getString(it.id, it.name)
    } ?: settings.iconPack.name
    SettingsGroup {
        SettingsItem(
            stringResource(R.string.pixel_app_icon), SegmentPosition.Top,
            stringResource(if (settings.dynamicIcon) R.string.pixel_dynamic_icon else settings.customIcon?.label ?: R.string.app_name),
            Icons.Rounded.Palette, link = "pg://pixel/icons", onClick = { open(PixelSettingsKey("icons")) },
        ) {
            LauncherPreview(settings, Modifier.size(36.dp))
        }
        SettingsItem(stringResource(R.string.pixel_icon_pack), SegmentPosition.Middle, icon = Icons.Rounded.Category,
            subtitle = packName, link = "pg://pixel/packs", onClick = { open(PixelSettingsKey("packs")) })
        SettingsItem(stringResource(R.string.font_title), SegmentPosition.Bottom, fontLabel(settings.appFont),
            Icons.Rounded.TextFields, link = "pg://pixel/fonts", onClick = { open(PixelSettingsKey("fonts")) })
    }
}

@Composable
internal fun LauncherPreview(settings: AppearanceSettings, modifier: Modifier) {
    val context = LocalContext.current
    if (!settings.dynamicIcon && settings.customIcon == LauncherIcon.Terminal) {
        Icon(androidx.compose.ui.res.painterResource(R.drawable.pixelgram_terminal12), null, modifier, tint = Color.Unspecified)
        return
    }
    val resource = when {
        settings.dynamicIcon -> R.mipmap.ic_launcher_dynamic
        settings.customIcon == LauncherIcon.Google -> R.mipmap.ic_launcher_google
        settings.customIcon == LauncherIcon.Glitch -> R.mipmap.ic_launcher_glitch
        settings.customIcon == LauncherIcon.Beatblock -> R.mipmap.ic_launcher_beatblock
        else -> R.mipmap.ic_launcher
    }
    val bitmap = remember(context, resource) {
        requireNotNull(context.getDrawable(resource)).toBitmap(256, 256).asImageBitmap()
    }
    Icon(bitmap, null, modifier, tint = Color.Unspecified)
}

private val Holiday.symbol get() = when (this) {
    Holiday.Automatic -> Icons.Rounded.CalendarMonth
    Holiday.Default -> Icons.Rounded.Block
    Holiday.NewYear -> Icons.Rounded.AcUnit
    Holiday.Valentine -> Icons.Rounded.FavoriteBorder
    Holiday.Halloween -> Icons.Rounded.Nightlight
}

@Composable
internal fun HolidayPicker(settings: AppearanceSettings, update: AppearanceChange) {
    var expanded by remember { mutableStateOf(false) }
    SettingsGroup {
        Box {
            SettingsItem(stringResource(R.string.holiday_title), SegmentPosition.Single, stringResource(settings.drawerHoliday.label),
                settings.drawerHoliday.symbol, onClick = { expanded = true }) {
                Icon(Icons.Rounded.ArrowDropDown, null)
            }
            DropdownMenu(expanded, { expanded = false }) {
                Holiday.entries.forEach { mode ->
                    DropdownMenuItem(
                        text = { Text(stringResource(mode.label)) },
                        leadingIcon = {
                            val sample = mode.icon(DrawerEntry.Settings)
                            if (sample != null) Icon(painterResource(sample), null, Modifier.size(24.dp))
                            else Icon(mode.symbol, null)
                        },
                        trailingIcon = { if (settings.drawerHoliday == mode) Icon(Icons.Rounded.Check, null) },
                        onClick = {
                            expanded = false
                            update { it.copy(drawerHoliday = mode) }
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun PackGrid(content: @Composable (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(2) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                repeat(2) { column -> Box(Modifier.size(18.dp)) { content(row * 2 + column) } }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PacksPage(settings: AppearanceSettings, back: () -> Unit, update: AppearanceChange) {
    val packs = LocalGraph.current.iconPacks
    val custom = packs.installed[settings.customIconPack]
    val context = LocalContext.current
    var importing by remember { mutableStateOf<android.net.Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { importing = it }
    importing?.let { uri -> IconPackInstaller(uri) { importing = null } }
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(title = { Text(stringResource(R.string.pixel_icon_pack)) },
                navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) } })
        },
        bottomBar = {
            Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), contentAlignment = Alignment.CenterEnd) {
                FloatingActionButton(onClick = { picker.launch(arrayOf("*/*")) }) {
                    Icon(Icons.Rounded.Add, stringResource(R.string.pixel_import_icons))
                }
            }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 12.dp)) {
            item { HolidayPicker(settings, update) }
            item {
                SettingsGroup(stringResource(R.string.pack_base)) {
                    val examples = listOf(Icons.Rounded.Chat, Icons.Rounded.Link, Icons.Rounded.PushPin, Icons.Rounded.Image)
                    val filled = listOf(Icons.Filled.Chat, Icons.Filled.Link, Icons.Filled.PushPin, Icons.Filled.Image)
                    IconPack.entries.forEachIndexed { index, pack ->
                        val selected = custom == null && settings.iconPack == pack
                        SegmentedListItem(
                            colors = com.pixelgram.android.ui.components.segmentedColors(),
                            selected = selected,
                            onClick = { update { it.copy(iconPack = pack, customIconPack = null) } },
                            shapes = ListItemDefaults.segmentedShapes(index, IconPack.entries.size),
                            leadingContent = {
                                PackGrid { i ->
                                    if (pack == IconPack.Material) {
                                        Crossfade(settings.materialRounded, animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(), label = "materialIcon") { rounded ->
                                            androidx.compose.material3.Icon(if (rounded) examples[i] else filled[i], null, Modifier.size(18.dp))
                                        }
                                    } else if (pack == IconPack.Telegram) {
                                        com.pixelgram.android.ui.components.TelegramIcon(examples[i], null, Modifier.size(18.dp))
                                    } else {
                                        val glyph = remember(pack, i) { IconPacks.icon(context, pack, examples[i]) }
                                        androidx.compose.material3.Icon(glyph, null, Modifier.size(18.dp))
                                    }
                                }
                            },
                            supportingContent = { Text(when (pack) {
                                IconPack.Material -> "Google"
                                IconPack.Telegram -> "Telegram"
                                IconPack.Solar -> "@Design480"
                                IconPack.Remix -> "Remix-Design"
                            }) },
                            trailingContent = { RadioButton(selected, null) },
                        ) { Text(pack.name) }
                    }
                    Text(stringResource(R.string.pack_fallback), Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val motion = MaterialTheme.motionScheme
                AnimatedVisibility(
                    visible = custom == null && settings.iconPack == IconPack.Material,
                    enter = expandVertically(motion.defaultSpatialSpec(), expandFrom = Alignment.Top) + fadeIn(motion.defaultEffectsSpec()),
                    exit = shrinkVertically(motion.fastSpatialSpec(), shrinkTowards = Alignment.Top) + fadeOut(motion.fastEffectsSpec()),
                ) {
                    SettingsGroup {
                        SettingsSwitch(stringResource(R.string.pixel_icons_rounded), settings.materialRounded, { v -> update { it.copy(materialRounded = v) } }, SegmentPosition.Single, stringResource(R.string.pixel_icons_rounded_sub))
                    }
                }
            }
            item {
                CustomIconPackSection(packs, custom) { id -> update { it.copy(customIconPack = id) } }
            }
        }
    }
}
