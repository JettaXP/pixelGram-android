package com.pixelgram.android.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.datastore.preferences.core.Preferences
import com.pixelgram.android.util.fixEmoji
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pixelgram.android.R
import com.pixelgram.android.ui.theme.AvatarShape
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class ThemeMode { System, Light, Dark }

enum class NavBarStyle { Expressive, Classic }

enum class DrawerEntry { Saved, Archive, NewGroup, Contacts, Pixel, Settings, Theme, Lock }

enum class IconPack { Material, Telegram, Solar, Remix }

enum class FolderTitle { NamesAndIcons, Names, Icons, ActiveName }

enum class LauncherIcon(val label: Int, val icon: Int, val logo: Int?, val alias: String) {
    Google(R.string.pixel_icon_google, R.drawable.ic_launcher_google, null, "LauncherGoogle"),
    Beatblock(R.string.pixel_icon_beatblock, R.drawable.ic_launcher_beatblock, R.drawable.pixelgram_beatblock12, "LauncherBeatblock"),
    Terminal(R.string.pixel_icon_terminal, R.drawable.ic_launcher_terminal, R.drawable.pixelgram_terminal12, "LauncherTerminal"),
    Glitch(R.string.pixel_icon_glitch, R.drawable.ic_launcher_glitch, R.drawable.pixelgram_glitch12, "LauncherGlitch"),
}

enum class Holiday(val label: Int) {
    Automatic(R.string.holiday_auto),
    Default(R.string.holiday_default),
    NewYear(R.string.holiday_newyear),
    Valentine(R.string.holiday_valentine),
    Halloween(R.string.holiday_halloween);

    fun resolve(now: java.time.LocalDateTime = java.time.LocalDateTime.now()): Holiday {
        if (this != Automatic) return this
        val month = now.monthValue
        val day = now.dayOfMonth
        return when {
            month == 12 && day >= 24 || month == 1 && day == 1 -> NewYear
            month == 2 && day == 14 -> Valentine
            month == 10 && day >= 30 || month == 11 && day == 1 && now.hour < 12 -> Halloween
            else -> Default
        }
    }

    fun icon(entry: DrawerEntry): Int? = when (this) {
        NewYear -> when (entry) {
            DrawerEntry.NewGroup -> R.drawable.msg_groups_ny
            DrawerEntry.Settings -> R.drawable.msg_settings_ny
            DrawerEntry.Saved -> R.drawable.msg_saved_ny
            DrawerEntry.Contacts -> R.drawable.msg_contacts_ny
            else -> null
        }
        Valentine -> when (entry) {
            DrawerEntry.NewGroup -> R.drawable.msg_groups_14
            DrawerEntry.Settings -> R.drawable.msg_settings_14
            DrawerEntry.Saved -> R.drawable.msg_saved_14
            DrawerEntry.Contacts -> R.drawable.msg_contacts_14
            else -> null
        }
        Halloween -> when (entry) {
            DrawerEntry.NewGroup -> R.drawable.msg_groups_hw
            DrawerEntry.Settings -> R.drawable.msg_settings_hw
            DrawerEntry.Saved -> R.drawable.msg_saved_hw
            DrawerEntry.Contacts -> R.drawable.msg_contacts_hw
            else -> null
        }
        Automatic, Default -> null
    }
}

data class AppearanceSettings(
    val settingsShapes: Boolean = true,
    val themeReplies: Boolean = false,
    val themeWallpapers: Boolean = false,
    val threeLines: Boolean = false,
    val wallpaperColors: Boolean = false,
    val wallpaperSeed: Int = 0,
    val themeSeed: Int = 0,
    val importedTheme: String = "",
    val telegramTheme: String = "",
    val telegramDarkSeed: Int = 0,
    val chatWallpaper: String = "",
    val themeMode: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = Build.VERSION.SDK_INT >= 31,
    val dynamicIcon: Boolean = false,
    val customIcon: LauncherIcon? = null,
    val monochrome: Boolean = false,
    val avatarShape: AvatarShape = AvatarShape.Circle,
    val avatarCorner: Int = 50,
    val kindShapes: Map<String, AvatarShape> = emptyMap(),
    val hidePhone: Boolean = true,
    val phoneDetails: Boolean = true,
    val navBarStyle: NavBarStyle = NavBarStyle.Expressive,
    val drawerHoliday: Holiday = Holiday.Automatic,
    val iconPack: IconPack = IconPack.Material,
    val customIconPack: String? = null,
    val materialRounded: Boolean = true,
    val folderTitle: FolderTitle = FolderTitle.NamesAndIcons,
    val capsuleInset: Int = 12,
    val capsuleSpacing: Int = 4,
    val capsuleHeight: Int = 64,
    val navTabs: List<com.pixelgram.android.feature.main.MainTab> = com.pixelgram.android.feature.main.MainTab.entries,
    val navOrder: List<com.pixelgram.android.feature.main.MainTab> = com.pixelgram.android.feature.main.MainTab.entries,
    val drawerItems: List<DrawerEntry> = DrawerEntry.entries,
    val drawerOrder: List<DrawerEntry> = DrawerEntry.entries,
    val messageSeconds: Boolean = false,
    val largeEmoji: Boolean = true,
    val inlineMath: Boolean = true,
    val previewsAboveText: Boolean = false,
    val conversions: com.pixelgram.android.util.ConversionPrefs = com.pixelgram.android.util.ConversionPrefs(),
    val chatRates: Boolean = true,
    val inlineRates: Boolean = true,
    val archivePull: Boolean = true,
    val exactNumbers: Boolean = false,
    val zalgoFilter: Boolean = false,
    val relativeLastSeen: Boolean = false,
    val haptics: Boolean = true,
    val inAppBackGesture: Boolean = true,
    val communityOneChat: Boolean = false,
    val hideAllChats: Boolean = false,
    val centerTitle: Boolean = false,
    val scrollChatTitles: Boolean = true,
    val hideSearch: Boolean = false,
    val hideStories: Boolean = false,
    val showDrawer: Boolean = true,
    val typingBubble: Boolean = true,
    val wideChannelPosts: Boolean = false,
    val photoCarousel: Boolean = false,
    val keepAlive: Boolean = true,
    val callButtons: Boolean = false,
    val searchArtwork: Boolean = false,
    val touchWizArtworks: Boolean = true,
    val lyricsBlur: Boolean = true,
    val playerCoverColors: Boolean = true,
    val cookiePlay: Boolean = false,
    val playerAnimatedBackground: Boolean = true,
    val snow: Boolean = false,
    val backgroundSnow: Boolean = false,
    val fixedWallpaper: Boolean = false,
    val customHeader: String = "",
    val chatHeader: String = "",
    val translator: Boolean = true,
    val channelButton: String = "notifications",
    val channelSwipe: String = "reply",
    val aiProvider: String = "OpenAI",
    val aiProviders: String = "OpenAI;https://api.openai.com/v1|Gemini;https://generativelanguage.googleapis.com/v1beta/openai|Groq;https://api.groq.com/openai/v1|OpenRouter;https://openrouter.ai/api/v1|Mistral;https://api.mistral.ai/v1|DeepSeek;https://api.deepseek.com/v1|xAI;https://api.x.ai/v1|Together;https://api.together.xyz/v1",
    val aiModel: String = "",
    val aiApiKey: String = "",
    val aiProviderKeys: String = "",
    val aiPrompt: String = "",
    val aiTarget: String = "",
    val showBottomBar: Boolean = true,
    val bubbleRadius: Int = 18,
    val stickerRadius: Int = 16,
    val bubbleTailRadius: Int = 4,
    val messageFontSize: Int = 16,
    val doubleTapAction: String = "reaction",
    val forumTabs: Boolean = false,
    val doubleTapEmoji: String = "❤",
    val composerStyle: String = "messages",
    val appFont: String = "google_sans",
    val emojiStyle: String = "system",
    val fontStamp: Int = 0,
    val composerLeft: String = "",
    val composerRight: String = "",
    val composerExtra: String = "",
    val liquidCursor: Boolean = true,
    val smoothCursor: Boolean = true,
    val cursorBlink: Boolean = true,
    val kittyCursor: Boolean = false,
    val trailFast: Int = 100,
    val trailSlow: Int = 400,
    val trailThreshold: Int = 2,
    val cursorStretch: Int = 40,
    val handleStretch: Int = 60,
    val sidePull: Int = 45,
    val cursorSpeed: Int = 25,
    val cursorWidth: Int = 2,
    val blinkCycle: Int = 1000,
    val blinkSmoothness: Int = 100,
)

private val Context.store by preferencesDataStore("appearance")

class AppearanceStore(private val context: Context, private val scope: CoroutineScope) {
    private object Keys {
        val Theme = stringPreferencesKey("theme")
        val Dynamic = booleanPreferencesKey("dynamic")
        val DynamicIcon = booleanPreferencesKey("dynamic_icon")
        val CustomIcon = booleanPreferencesKey("custom_icon")
        val CustomLauncher = stringPreferencesKey("custom_launcher")
        val K_settingsShapes = booleanPreferencesKey("settings_shapes")
        val K_themeReplies = booleanPreferencesKey("theme_replies")
        val K_themeWallpapers = booleanPreferencesKey("theme_wallpapers")
        val K_threeLines = booleanPreferencesKey("three_lines")
        val K_wallpaperColors = booleanPreferencesKey("wallpaper_colors")
        val K_wallpaperSeed = intPreferencesKey("wallpaper_seed")
        val Imported = stringPreferencesKey("imported_theme")
        val K_telegramTheme = stringPreferencesKey("telegram_theme")
        val K_telegramDarkSeed = intPreferencesKey("telegram_dark_seed")
        val K_themeSeed = intPreferencesKey("theme_seed")
        val K_chatWallpaper = stringPreferencesKey("chat_wallpaper")
        val Mono = booleanPreferencesKey("monochrome")
        val Shape = stringPreferencesKey("avatar_shape")
        val Corner = intPreferencesKey("avatar_corner")
        val KindShapes = stringPreferencesKey("avatar_kind_shapes")
        val HidePhone = booleanPreferencesKey("hide_phone")
        val PhoneDetails = booleanPreferencesKey("phone_details")
        val NavBar = stringPreferencesKey("nav_bar")
        val DrawerHoliday = stringPreferencesKey("drawer_holiday")
        val Pack = stringPreferencesKey("icon_pack")
        val CustomPack = stringPreferencesKey("custom_icon_pack")
        val FolderTitleMode = stringPreferencesKey("folder_title")
        val CapsuleInset = intPreferencesKey("capsule_inset")
        val CapsuleSpacing = intPreferencesKey("capsule_spacing")
        val CapsuleHeight = intPreferencesKey("capsule_height")
        val NavTabs = stringPreferencesKey("nav_tabs")
        val NavOrder = stringPreferencesKey("nav_order")
        val DrawerItems = stringPreferencesKey("drawer_items")
        val DrawerOrder = stringPreferencesKey("drawer_order")
        val K_messageSeconds = booleanPreferencesKey("message_seconds")
        val K_largeEmoji = booleanPreferencesKey("large_emoji")
        val K_inlineMath = booleanPreferencesKey("inline_math")
        val K_previewsAboveText = booleanPreferencesKey("previews_above_text")
        val Conversions = stringPreferencesKey("conversions")
        val K_chatRates = booleanPreferencesKey("chat_rates")
        val K_inlineRates = booleanPreferencesKey("inline_rates")
        val K_archivePull = booleanPreferencesKey("archive_pull")
        val K_materialRounded = booleanPreferencesKey("material_rounded")
        val K_exactNumbers = booleanPreferencesKey("exact_numbers")
        val K_zalgoFilter = booleanPreferencesKey("zalgo_filter")
        val K_relativeLastSeen = booleanPreferencesKey("relative_last_seen")
        val K_haptics = booleanPreferencesKey("haptics")
        val K_inAppBackGesture = booleanPreferencesKey("in_app_back_gesture")
        val K_communityOneChat = booleanPreferencesKey("community_one_chat")
        val K_hideAllChats = booleanPreferencesKey("hide_all_chats")
        val K_centerTitle = booleanPreferencesKey("list_center_title")
        val K_scrollChatTitles = booleanPreferencesKey("list_scroll_titles")
        val K_hideSearch = booleanPreferencesKey("list_hide_search")
        val K_hideStories = booleanPreferencesKey("hide_stories")
        val K_drawer = booleanPreferencesKey("show_drawer")
        val K_typingBubble = booleanPreferencesKey("typing_bubble")
        val WideChannelPosts = booleanPreferencesKey("wide_channel_posts")
        val PhotoCarousel = booleanPreferencesKey("photo_carousel")
        val K_keepAlive = booleanPreferencesKey("keep_alive")
        val CallButtons = booleanPreferencesKey("call_buttons")
        val SearchArtwork = booleanPreferencesKey("search_artwork")
        val K_touchWiz = booleanPreferencesKey("touchwiz_artworks")
        val K_lyricsBlur = booleanPreferencesKey("lyrics_blur")
        val K_playerCover = booleanPreferencesKey("player_cover_colors")
        val CookiePlay = booleanPreferencesKey("cookie_play")
        val K_playerBackground = booleanPreferencesKey("player_animated_background")
        val K_backgroundSnow = booleanPreferencesKey("background_snow")
    val K_fixedWallpaper = booleanPreferencesKey("fixed_wallpaper")
    val CustomHeader = stringPreferencesKey("custom_header")
    val K_chatHeader = stringPreferencesKey("chat_header")
    val K_snow = booleanPreferencesKey("snow")
        val K_translator = booleanPreferencesKey("translator")
        val K_aiProvider = stringPreferencesKey("ai_provider")
        val K_aiProviders = stringPreferencesKey("ai_providers")
        val K_aiModel = stringPreferencesKey("ai_model")
        val K_aiApiKey = stringPreferencesKey("ai_api_key")
        val K_aiProviderKeys = stringPreferencesKey("ai_provider_keys")
        val K_aiPrompt = stringPreferencesKey("ai_prompt")
        val K_aiTarget = stringPreferencesKey("ai_target")
        val K_channelButton = stringPreferencesKey("channel_button")
        val K_channelSwipe = stringPreferencesKey("channel_swipe")
        val K_bottomBar = booleanPreferencesKey("show_bottom_bar")
        val K_bubbleRadius = intPreferencesKey("bubble_radius")
        val StickerRadius = intPreferencesKey("sticker_radius")
        val K_bubbleTailRadius = intPreferencesKey("bubble_tail")
        val K_messageFontSize = intPreferencesKey("message_font_size")
        val TapAction = stringPreferencesKey("double_tap_action")
        val ForumTabs = stringPreferencesKey("forum_tabs")
        val K_doubleTapEmoji = stringPreferencesKey("double_tap_emoji")
        val K_composerStyle = stringPreferencesKey("composer_style")
        val K_appFont = stringPreferencesKey("app_font")
        val K_emojiStyle = stringPreferencesKey("emoji_style")
        val K_fontStamp = intPreferencesKey("font_stamp")
        val K_composerLeft = stringPreferencesKey("composer_left")
        val K_composerRight = stringPreferencesKey("composer_right")
        val K_composerExtra = stringPreferencesKey("composer_extra")
        val C_liquidCursor = booleanPreferencesKey("liquid_cursor")
        val C_smoothCursor = booleanPreferencesKey("smooth_cursor")
        val C_cursorBlink = booleanPreferencesKey("cursor_blink")
        val C_kittyCursor = booleanPreferencesKey("kitty_cursor")
        val C_trailFast = intPreferencesKey("trail_fast")
        val C_trailSlow = intPreferencesKey("trail_slow")
        val C_trailThreshold = intPreferencesKey("trail_threshold")
        val C_cursorStretch = intPreferencesKey("cursor_stretch")
        val C_handleStretch = intPreferencesKey("handle_stretch")
        val C_sidePull = intPreferencesKey("side_pull")
        val C_cursorSpeed = intPreferencesKey("cursor_speed")
        val C_cursorWidth = intPreferencesKey("cursor_width")
        val C_blinkCycle = intPreferencesKey("blink_cycle")
        val C_blinkSmoothness = intPreferencesKey("blink_smoothness")
        val booleans = listOf(K_fixedWallpaper, K_backgroundSnow, WideChannelPosts, PhotoCarousel, K_threeLines, K_themeReplies, K_themeWallpapers, K_settingsShapes, C_liquidCursor, C_smoothCursor, C_cursorBlink, C_kittyCursor, Dynamic, DynamicIcon, Mono, CustomIcon, HidePhone, K_materialRounded, PhoneDetails, K_messageSeconds, K_largeEmoji, K_inlineMath, K_previewsAboveText, K_chatRates, K_inlineRates, K_archivePull, K_exactNumbers, K_zalgoFilter, K_relativeLastSeen, K_haptics, K_inAppBackGesture, K_hideAllChats, K_centerTitle, K_scrollChatTitles, K_hideSearch, K_hideStories, K_drawer, K_bottomBar, K_typingBubble, K_keepAlive, CallButtons, SearchArtwork, K_touchWiz, K_lyricsBlur, K_playerCover, K_playerBackground, CookiePlay, K_snow, K_translator)
        val ints = listOf(K_themeSeed, K_telegramDarkSeed, C_trailFast, C_trailSlow, C_trailThreshold, C_cursorStretch, C_handleStretch, C_sidePull, C_cursorSpeed, C_cursorWidth, C_blinkCycle, C_blinkSmoothness, Corner, CapsuleInset, CapsuleSpacing, CapsuleHeight, K_bubbleRadius, StickerRadius, K_bubbleTailRadius, K_messageFontSize, K_fontStamp)
        val strings = listOf(Imported, CustomHeader, K_chatHeader, Conversions, K_telegramTheme, Theme, Shape, KindShapes, NavBar, Pack, DrawerHoliday, FolderTitleMode, NavTabs, NavOrder, DrawerItems, DrawerOrder, K_doubleTapEmoji, TapAction, ForumTabs, K_composerStyle, K_appFont, K_emojiStyle, K_composerLeft, K_composerRight, K_composerExtra, K_aiProvider, K_aiProviders, K_aiModel, K_aiApiKey, K_aiPrompt, K_aiTarget, K_channelButton, K_channelSwipe, CustomLauncher)
    }

    suspend fun exportValues(): Map<String, String> =
        context.store.data.first().asMap().filterKeys { it != Keys.CustomPack && it != Keys.K_aiProviderKeys }.mapKeys { it.key.name }.mapValues { it.value.toString() }

    suspend fun importValues(values: Map<String, String>): Boolean {
        var applied = 0
        context.store.edit { p ->
            for (key in Keys.booleans) values[key.name]?.toBooleanStrictOrNull()?.let { p[key] = it; applied++ }
            for (key in Keys.ints) values[key.name]?.toIntOrNull()?.let { p[key] = it; applied++ }
            for (key in Keys.strings) values[key.name]?.let { p[key] = it; applied++ }
            if (Keys.Pack.name in values) p.remove(Keys.CustomPack)
            if (Keys.CustomLauncher.name !in values) p.remove(Keys.CustomLauncher)
        }
        read(context.store.data.first()).let { applyLauncherIcon(it.dynamicIcon, it.customIcon) }
        return applied > 0
    }

    private class ChatThemeChoice(val name: String, val light: Int, val dark: Int) {
        fun applyTo(settings: AppearanceSettings) = settings.copy(
            telegramTheme = name,
            importedTheme = "",
            themeSeed = light,
            telegramDarkSeed = dark,
            dynamicColor = name.isEmpty() && Build.VERSION.SDK_INT >= 31,
            monochrome = false,
            wallpaperColors = false,
        )
    }

    private val pendingTheme = MutableStateFlow<ChatThemeChoice?>(null)
    private val saved = context.store.data.map(::read).stateIn(scope, SharingStarted.Eagerly, AppearanceSettings())
    val state: StateFlow<AppearanceSettings> = saved.combine(pendingTheme) { settings, choice ->
        choice?.applyTo(settings) ?: settings
    }.stateIn(scope, SharingStarted.Eagerly, saved.value)

    fun selectChatTheme(name: String, light: Int, dark: Int) {
        val choice = ChatThemeChoice(name, light, dark)
        pendingTheme.value = choice
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            try {
                context.store.edit { p ->
                    if (pendingTheme.value !== choice) return@edit
                    val next = choice.applyTo(read(p))
                    p.remove(Keys.Imported)
                    p[Keys.K_telegramTheme] = name
                    p[Keys.K_themeSeed] = light
                    p[Keys.K_telegramDarkSeed] = dark
                    p[Keys.Dynamic] = next.dynamicColor
                    p[Keys.Mono] = false
                    p[Keys.K_wallpaperColors] = false
                }
                saved.combine(pendingTheme) { settings, latest ->
                    latest !== choice || choice.applyTo(settings) == settings
                }.first { it }
            } finally {
                pendingTheme.compareAndSet(choice, null)
            }
        }
    }

    private fun read(p: Preferences) = AppearanceSettings(
        settingsShapes = p[Keys.K_settingsShapes] ?: true,
        themeReplies = p[Keys.K_themeReplies] ?: false,
        themeWallpapers = p[Keys.K_themeWallpapers] ?: false,
        threeLines = p[Keys.K_threeLines] ?: false,
        wallpaperColors = p[Keys.K_wallpaperColors] ?: false,
        wallpaperSeed = p[Keys.K_wallpaperSeed] ?: 0,
        importedTheme = p[Keys.Imported].orEmpty(),
        telegramTheme = p[Keys.K_telegramTheme].orEmpty(),
        telegramDarkSeed = p[Keys.K_telegramDarkSeed] ?: 0,
        themeSeed = p[Keys.K_themeSeed] ?: 0,
        chatWallpaper = p[Keys.K_chatWallpaper] ?: "",
        themeMode = ThemeMode.entries.firstOrNull { it.name == p[Keys.Theme] } ?: ThemeMode.System,
        dynamicColor = p[Keys.Dynamic] ?: (Build.VERSION.SDK_INT >= 31),
        dynamicIcon = p[Keys.DynamicIcon] ?: false,
        customIcon = p[Keys.CustomLauncher]?.let { stored -> LauncherIcon.entries.firstOrNull { it.name == stored } }
            ?: (if (p[Keys.CustomIcon] == true) LauncherIcon.Google else null),
        monochrome = p[Keys.Mono] ?: false,
        avatarShape = AvatarShape.entries.firstOrNull { it.name == p[Keys.Shape] } ?: AvatarShape.Circle,
        avatarCorner = p[Keys.Corner] ?: 50,
        kindShapes = p[Keys.KindShapes].orEmpty().split(',').mapNotNull { entry ->
            val parts = entry.split('=')
            val shape = AvatarShape.entries.firstOrNull { it.name == parts.getOrNull(1) }
            if (parts.size == 2 && shape != null) parts[0] to shape else null
        }.toMap(),
        hidePhone = p[Keys.HidePhone] ?: true,
        phoneDetails = p[Keys.PhoneDetails] ?: true,
        navBarStyle = NavBarStyle.entries.firstOrNull { it.name == p[Keys.NavBar] } ?: NavBarStyle.Expressive,
        drawerHoliday = Holiday.entries.firstOrNull { it.name == p[Keys.DrawerHoliday] } ?: Holiday.Automatic,
        iconPack = IconPack.entries.firstOrNull { it.name == p[Keys.Pack] } ?: IconPack.Material,
        customIconPack = p[Keys.CustomPack],
        materialRounded = p[Keys.K_materialRounded] ?: true,
        folderTitle = FolderTitle.entries.firstOrNull { it.name == p[Keys.FolderTitleMode] } ?: FolderTitle.NamesAndIcons,
        capsuleInset = p[Keys.CapsuleInset] ?: 12,
        capsuleSpacing = p[Keys.CapsuleSpacing] ?: 4,
        capsuleHeight = p[Keys.CapsuleHeight] ?: 64,
        navTabs = p[Keys.NavTabs]?.split(',')?.mapNotNull { name -> com.pixelgram.android.feature.main.MainTab.entries.firstOrNull { it.name == name } }
            ?.let { if (com.pixelgram.android.feature.main.MainTab.Chats in it) it else listOf(com.pixelgram.android.feature.main.MainTab.Chats) + it }
            ?: com.pixelgram.android.feature.main.MainTab.entries,
        navOrder = (p[Keys.NavOrder] ?: p[Keys.NavTabs])?.split(',')?.mapNotNull { name -> com.pixelgram.android.feature.main.MainTab.entries.firstOrNull { it.name == name } }
            ?.let { saved -> saved + com.pixelgram.android.feature.main.MainTab.entries.filterNot { it in saved } } ?: com.pixelgram.android.feature.main.MainTab.entries,
        drawerItems = p[Keys.DrawerItems]?.split(',')?.mapNotNull { name -> DrawerEntry.entries.firstOrNull { it.name == name } }
            ?.let { if (DrawerEntry.Settings in it) it else it + DrawerEntry.Settings }
            ?.let { items -> if (p[Keys.DrawerOrder]?.split(',')?.contains(DrawerEntry.Lock.name) == true || DrawerEntry.Lock in items) items else items + DrawerEntry.Lock }
            ?.let { items -> if (p[Keys.DrawerOrder]?.split(',')?.contains(DrawerEntry.NewGroup.name) == true || DrawerEntry.NewGroup in items) items else items + DrawerEntry.NewGroup } ?: DrawerEntry.entries,
        drawerOrder = p[Keys.DrawerOrder]?.split(',')?.mapNotNull { name -> DrawerEntry.entries.firstOrNull { it.name == name } }
            ?.let { saved -> saved + DrawerEntry.entries.filterNot { it in saved } } ?: DrawerEntry.entries,
        messageSeconds = p[Keys.K_messageSeconds] ?: false,
        largeEmoji = p[Keys.K_largeEmoji] ?: true,
        inlineMath = p[Keys.K_inlineMath] ?: true,
        previewsAboveText = p[Keys.K_previewsAboveText] ?: false,
        conversions = com.pixelgram.android.util.ConversionPrefs.decode(p[Keys.Conversions].orEmpty()),
        chatRates = p[Keys.K_chatRates] ?: true,
        inlineRates = p[Keys.K_inlineRates] ?: true,
        archivePull = p[Keys.K_archivePull] ?: true,
        exactNumbers = p[Keys.K_exactNumbers] ?: false,
        zalgoFilter = p[Keys.K_zalgoFilter] ?: false,
        relativeLastSeen = p[Keys.K_relativeLastSeen] ?: false,
        haptics = p[Keys.K_haptics] ?: true,
        inAppBackGesture = p[Keys.K_inAppBackGesture] ?: true,
        communityOneChat = p[Keys.K_communityOneChat] ?: false,
        hideAllChats = p[Keys.K_hideAllChats] ?: false,
        centerTitle = p[Keys.K_centerTitle] ?: false,
        scrollChatTitles = p[Keys.K_scrollChatTitles] ?: true,
        hideSearch = p[Keys.K_hideSearch] ?: false,
        hideStories = p[Keys.K_hideStories] ?: false,
        showDrawer = p[Keys.K_drawer] ?: true,
        typingBubble = p[Keys.K_typingBubble] ?: true,
        wideChannelPosts = p[Keys.WideChannelPosts] ?: false,
        photoCarousel = p[Keys.PhotoCarousel] ?: false,
        keepAlive = p[Keys.K_keepAlive] ?: true,
        callButtons = p[Keys.CallButtons] ?: false,
        searchArtwork = p[Keys.SearchArtwork] ?: false,
        touchWizArtworks = p[Keys.K_touchWiz] ?: true,
        lyricsBlur = p[Keys.K_lyricsBlur] ?: true,
        playerCoverColors = p[Keys.K_playerCover] ?: true,
        cookiePlay = p[Keys.CookiePlay] ?: false,
        playerAnimatedBackground = p[Keys.K_playerBackground] ?: true,
        backgroundSnow = p[Keys.K_backgroundSnow] ?: false,
        fixedWallpaper = p[Keys.K_fixedWallpaper] ?: false,
        customHeader = p[Keys.CustomHeader] ?: p[Keys.K_chatHeader]?.substringAfter("text:", "").orEmpty(),
        chatHeader = p[Keys.K_chatHeader] ?: "",
        snow = p[Keys.K_snow] ?: false,
        translator = p[Keys.K_translator] ?: true,
        aiProvider = p[Keys.K_aiProvider] ?: "OpenAI",
        aiProviders = p[Keys.K_aiProviders] ?: "OpenAI;https://api.openai.com/v1|Gemini;https://generativelanguage.googleapis.com/v1beta/openai|Groq;https://api.groq.com/openai/v1|OpenRouter;https://openrouter.ai/api/v1|Mistral;https://api.mistral.ai/v1|DeepSeek;https://api.deepseek.com/v1|xAI;https://api.x.ai/v1|Together;https://api.together.xyz/v1",
        aiModel = p[Keys.K_aiModel] ?: "",
        aiApiKey = p[Keys.K_aiApiKey] ?: "",
        aiProviderKeys = p[Keys.K_aiProviderKeys] ?: "",
        aiPrompt = p[Keys.K_aiPrompt] ?: "",
        aiTarget = p[Keys.K_aiTarget] ?: "",
        channelButton = p[Keys.K_channelButton] ?: "notifications",
        channelSwipe = p[Keys.K_channelSwipe] ?: "reply",
        showBottomBar = p[Keys.K_bottomBar] ?: true,
        bubbleRadius = p[Keys.K_bubbleRadius] ?: 18,
        stickerRadius = p[Keys.StickerRadius]?.coerceIn(0, 48) ?: 16,
        bubbleTailRadius = p[Keys.K_bubbleTailRadius] ?: 4,
        messageFontSize = p[Keys.K_messageFontSize] ?: 16,
        doubleTapAction = p[Keys.TapAction] ?: "reaction",
        forumTabs = p[Keys.ForumTabs] == "true",
        doubleTapEmoji = (p[Keys.K_doubleTapEmoji] ?: "❤").let { it.fixEmoji() },
        composerStyle = p[Keys.K_composerStyle] ?: "messages",
        appFont = p[Keys.K_appFont] ?: "google_sans",
        emojiStyle = p[Keys.K_emojiStyle] ?: "system",
        fontStamp = p[Keys.K_fontStamp] ?: 0,
        composerLeft = p[Keys.K_composerLeft] ?: "",
        composerRight = p[Keys.K_composerRight] ?: "",
        composerExtra = p[Keys.K_composerExtra] ?: "",
        liquidCursor = p[Keys.C_liquidCursor] ?: true,
        smoothCursor = p[Keys.C_smoothCursor] ?: true,
        cursorBlink = p[Keys.C_cursorBlink] ?: true,
        kittyCursor = p[Keys.C_kittyCursor] ?: false,
        trailFast = p[Keys.C_trailFast] ?: 100,
        trailSlow = p[Keys.C_trailSlow] ?: 400,
        trailThreshold = p[Keys.C_trailThreshold] ?: 2,
        cursorStretch = p[Keys.C_cursorStretch] ?: 40,
        handleStretch = p[Keys.C_handleStretch] ?: 60,
        sidePull = p[Keys.C_sidePull] ?: 45,
        cursorSpeed = p[Keys.C_cursorSpeed] ?: 25,
        cursorWidth = p[Keys.C_cursorWidth] ?: 2,
        blinkCycle = p[Keys.C_blinkCycle] ?: 1000,
        blinkSmoothness = p[Keys.C_blinkSmoothness] ?: 100,
    )

    fun update(change: (AppearanceSettings) -> AppearanceSettings) {
        scope.launch {
            var pending: AppearanceSettings? = null
            context.store.edit { p ->
                val previous = read(p)
                val requested = change(previous)
                val next = when {
                    requested.wallpaperColors && !previous.wallpaperColors -> requested.copy(dynamicColor = false, monochrome = false)
                    requested.dynamicColor || requested.monochrome -> requested.copy(wallpaperColors = false)
                    else -> requested
                }
                p[Keys.Imported] = if (next.dynamicColor || next.monochrome || next.wallpaperColors) "" else next.importedTheme
                p[Keys.Theme] = next.themeMode.name
                p[Keys.K_settingsShapes] = next.settingsShapes
                p[Keys.K_themeReplies] = next.themeReplies
                p[Keys.K_themeWallpapers] = next.themeWallpapers
                p[Keys.K_threeLines] = next.threeLines
                p[Keys.K_wallpaperColors] = next.wallpaperColors
                p[Keys.K_wallpaperSeed] = next.wallpaperSeed
                p[Keys.K_telegramTheme] = next.telegramTheme
                p[Keys.K_telegramDarkSeed] = next.telegramDarkSeed
                p[Keys.K_themeSeed] = next.themeSeed
                p[Keys.K_chatWallpaper] = next.chatWallpaper
                p[Keys.Dynamic] = next.dynamicColor
                p[Keys.DynamicIcon] = next.dynamicIcon
                p[Keys.CustomIcon] = next.customIcon != null
                if (next.customIcon == null) p.remove(Keys.CustomLauncher) else p[Keys.CustomLauncher] = next.customIcon.name
                p[Keys.Mono] = next.monochrome
                p[Keys.Shape] = next.avatarShape.name
                p[Keys.Corner] = next.avatarCorner
                p[Keys.KindShapes] = next.kindShapes.entries.joinToString(",") { "${it.key}=${it.value.name}" }
                p[Keys.HidePhone] = next.hidePhone
                p[Keys.PhoneDetails] = next.phoneDetails
                p[Keys.NavBar] = next.navBarStyle.name
                p[Keys.DrawerHoliday] = next.drawerHoliday.name
                p[Keys.Pack] = next.iconPack.name
                if (next.customIconPack == null) p.remove(Keys.CustomPack) else p[Keys.CustomPack] = next.customIconPack
                p[Keys.K_materialRounded] = next.materialRounded
                p[Keys.FolderTitleMode] = next.folderTitle.name
                p[Keys.CapsuleInset] = next.capsuleInset
                p[Keys.CapsuleSpacing] = next.capsuleSpacing
                p[Keys.CapsuleHeight] = next.capsuleHeight
                p[Keys.NavTabs] = next.navTabs.joinToString(",") { it.name }
                p[Keys.NavOrder] = next.navOrder.joinToString(",") { it.name }
                p[Keys.DrawerItems] = next.drawerItems.joinToString(",") { it.name }
                p[Keys.DrawerOrder] = next.drawerOrder.joinToString(",") { it.name }
                p[Keys.K_messageSeconds] = next.messageSeconds
                p[Keys.K_largeEmoji] = next.largeEmoji
                p[Keys.K_inlineMath] = next.inlineMath
                p[Keys.K_previewsAboveText] = next.previewsAboveText
                p[Keys.Conversions] = next.conversions.encode()
                p[Keys.K_chatRates] = next.chatRates
                p[Keys.K_inlineRates] = next.inlineRates
                p[Keys.K_archivePull] = next.archivePull
                p[Keys.K_exactNumbers] = next.exactNumbers
                p[Keys.K_zalgoFilter] = next.zalgoFilter
                p[Keys.K_relativeLastSeen] = next.relativeLastSeen
                p[Keys.K_haptics] = next.haptics
                p[Keys.K_inAppBackGesture] = next.inAppBackGesture
                p[Keys.K_communityOneChat] = next.communityOneChat
                p[Keys.K_hideAllChats] = next.hideAllChats
                p[Keys.K_centerTitle] = next.centerTitle
                p[Keys.K_scrollChatTitles] = next.scrollChatTitles
                p[Keys.K_hideSearch] = next.hideSearch
                p[Keys.K_hideStories] = next.hideStories
                p[Keys.K_drawer] = next.showDrawer
                p[Keys.K_typingBubble] = next.typingBubble
                p[Keys.WideChannelPosts] = next.wideChannelPosts
                p[Keys.PhotoCarousel] = next.photoCarousel
                p[Keys.K_keepAlive] = next.keepAlive
                p[Keys.CallButtons] = next.callButtons
                p[Keys.SearchArtwork] = next.searchArtwork
                p[Keys.K_touchWiz] = next.touchWizArtworks
                p[Keys.K_lyricsBlur] = next.lyricsBlur
                p[Keys.K_playerCover] = next.playerCoverColors
                p[Keys.CookiePlay] = next.cookiePlay
                p[Keys.K_playerBackground] = next.playerAnimatedBackground
                p[Keys.K_snow] = next.snow
            p[Keys.K_backgroundSnow] = next.backgroundSnow
            p[Keys.K_fixedWallpaper] = next.fixedWallpaper
                p[Keys.CustomHeader] = next.customHeader
                p[Keys.K_chatHeader] = next.chatHeader
                p[Keys.K_translator] = next.translator
                p[Keys.K_aiProvider] = next.aiProvider
                p[Keys.K_aiProviders] = next.aiProviders
                p[Keys.K_aiModel] = next.aiModel
                p[Keys.K_aiApiKey] = next.aiApiKey
                p[Keys.K_aiProviderKeys] = next.aiProviderKeys
                p[Keys.K_aiPrompt] = next.aiPrompt
                p[Keys.K_aiTarget] = next.aiTarget
                p[Keys.K_channelButton] = next.channelButton
                p[Keys.K_channelSwipe] = next.channelSwipe
                p[Keys.K_bottomBar] = next.showBottomBar
                p[Keys.K_bubbleRadius] = next.bubbleRadius
                p[Keys.StickerRadius] = next.stickerRadius
                p[Keys.K_bubbleTailRadius] = next.bubbleTailRadius
                p[Keys.K_messageFontSize] = next.messageFontSize
                p[Keys.TapAction] = next.doubleTapAction
                p[Keys.ForumTabs] = next.forumTabs.toString()
                p[Keys.K_doubleTapEmoji] = next.doubleTapEmoji
                p[Keys.K_composerStyle] = next.composerStyle
                p[Keys.K_appFont] = next.appFont
                p[Keys.K_emojiStyle] = next.emojiStyle
                p[Keys.K_fontStamp] = next.fontStamp
                p[Keys.K_composerLeft] = next.composerLeft
                p[Keys.K_composerRight] = next.composerRight
                p[Keys.K_composerExtra] = next.composerExtra
                p[Keys.C_liquidCursor] = next.liquidCursor
                p[Keys.C_smoothCursor] = next.smoothCursor
                p[Keys.C_cursorBlink] = next.cursorBlink
                p[Keys.C_kittyCursor] = next.kittyCursor
                p[Keys.C_trailFast] = next.trailFast
                p[Keys.C_trailSlow] = next.trailSlow
                p[Keys.C_trailThreshold] = next.trailThreshold
                p[Keys.C_cursorStretch] = next.cursorStretch
                p[Keys.C_handleStretch] = next.handleStretch
                p[Keys.C_sidePull] = next.sidePull
                p[Keys.C_cursorSpeed] = next.cursorSpeed
                p[Keys.C_cursorWidth] = next.cursorWidth
                p[Keys.C_blinkCycle] = next.blinkCycle
                p[Keys.C_blinkSmoothness] = next.blinkSmoothness
                if (previous.dynamicIcon != next.dynamicIcon || previous.customIcon != next.customIcon) pending = next
            }
            pending?.let { applyLauncherIcon(it.dynamicIcon, it.customIcon) }
        }
    }

    internal suspend fun savedLauncherAlias(): String {
        val settings = read(context.store.data.first())
        return if (settings.dynamicIcon) "LauncherDynamic" else settings.customIcon?.alias ?: "LauncherDefault"
    }

    private fun applyLauncherIcon(dynamic: Boolean, custom: LauncherIcon?) {
        val pm = context.packageManager
        val preferred = if (dynamic) "LauncherDynamic" else custom?.alias ?: "LauncherDefault"
        val aliases = listOf("LauncherDefault", "LauncherDynamic") + LauncherIcon.entries.map { it.alias }
        val changes = (listOf(preferred) + (aliases - preferred)).mapNotNull { alias ->
            val component = ComponentName(context, "com.pixelgram.android.$alias")
            val wanted = if (alias == preferred) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            if (pm.getComponentEnabledSetting(component) == wanted) null else component to wanted
        }
        if (changes.isEmpty()) return
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            pm.setComponentEnabledSettings(changes.map { (component, state) ->
                PackageManager.ComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
            })
        } else changes.forEach { (component, state) -> pm.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP) }
    }
}
