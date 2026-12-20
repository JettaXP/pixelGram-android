package com.pixelgram.android

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.view.drawToBitmap
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.feature.chat.*
import com.pixelgram.android.feature.chats.ChatRemovalDialog
import com.pixelgram.android.feature.settings.SettingsSection
import com.pixelgram.android.feature.main.MainNavigationLayout
import com.pixelgram.android.feature.main.MainTab
import com.pixelgram.android.feature.main.MainTabItem
import com.pixelgram.android.settings.NavBarStyle
import com.pixelgram.android.settings.ThemeMode
import com.pixelgram.android.td.ChatKind
import com.pixelgram.android.ui.components.SegmentPosition
import com.pixelgram.android.ui.components.SettingsSwitch
import com.pixelgram.android.ui.theme.PixelTheme
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-w320dp-h700dp-xhdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MaterialAccessibilityTest {
    @get:Rule val rule = createComposeRule()
    private val graph by lazy { AppGraph(ApplicationProvider.getApplicationContext<Application>(), offline = true) }

    private fun show(content: @Composable () -> Unit) {
        rule.setContent {
            PixelTheme(graph.appearance.state.value.copy(themeMode = ThemeMode.Dark, dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph, content = content)
            }
        }
    }

    private fun captureDialog(name: String) {
        rule.mainClock.advanceTimeBy(600)
        val bitmap = rule.runOnIdle { requireNotNull(ShadowDialog.getLatestDialog().window).decorView.drawToBitmap() }
        val directory = File(System.getProperty("screens.dir") ?: "build/screens").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun settingsNavigationUsesDistinctSectionColors() {
        val expected = mutableListOf<Int>()
        show {
            val scheme = MaterialTheme.colorScheme
            androidx.compose.runtime.LaunchedEffect(scheme) {
                expected.clear()
                expected.addAll(SettingsSection.entries.map { it.tone.container(scheme).toArgb() })
            }
        }
        rule.waitForIdle()
        assertEquals(8, expected.distinct().size)
    }

    @Test fun leaveAndDeleteHaveDistinctPromptsAndActions() {
        var kinds by mutableStateOf(listOf(ChatKind.Channel))
        var confirmed = 0
        var cancelled = 0
        show { ChatRemovalDialog(kinds, "extraIcons", { cancelled++ }) { confirmed++ } }
        rule.onNodeWithText("Leave this channel?").assertIsDisplayed()
        rule.onNodeWithText("extraIcons").assertIsDisplayed()
        rule.onNodeWithText("Delete").assertDoesNotExist()
        captureDialog("leave-channel")
        rule.onNodeWithText("Cancel").performClick()
        rule.runOnIdle {
            assertEquals(1, cancelled)
            assertEquals(0, confirmed)
            kinds = listOf(ChatKind.Forum)
        }
        rule.onNodeWithText("Leave this group?").assertIsDisplayed()
        rule.onNodeWithText("Leave").performClick()
        rule.runOnIdle {
            assertEquals(1, confirmed)
            kinds = listOf(ChatKind.Private)
        }
        rule.onNodeWithText("Delete this chat?").assertIsDisplayed()
        rule.onNodeWithText("Delete").assertHasClickAction()
        rule.runOnIdle { kinds = listOf(ChatKind.Private, ChatKind.Channel) }
        rule.onNodeWithText("Leave and delete").assertIsDisplayed()
    }

    @Test fun settingsRowHasOneToggleActionAndReportsState() {
        var changes = 0
        show {
            var enabled by remember { mutableStateOf(false) }
            SettingsSwitch("Alerts", enabled, { enabled = it; changes++ }, SegmentPosition.Single)
        }
        rule.onAllNodes(hasClickAction()).assertCountEquals(1)
        val row = rule.onNodeWithText("Alerts")
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)).assertIsOff().performClick()
        row.assertIsOn()
        assertEquals(1, changes)
    }

    @Test fun videoSettingsKeepOneRowAndHighlightBothEndsOfLoop() {
        var scale by mutableStateOf(1f)
        var changes = 0
        show {
            var speed by remember { mutableStateOf(1f) }
            var loop by remember { mutableStateOf(false) }
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                androidx.compose.foundation.layout.Column { VideoSettings(speed, loop, { speed = it }, { loop = it; changes++ }) }
            }
        }
        val labels = listOf("0.5×", "1×", "1.5×", "2×")
        for (fontScale in listOf(1f, 2f)) {
            rule.runOnIdle { scale = fontScale }
            val buttons = labels.map { rule.onNodeWithText(it).assertIsDisplayed() }
            val bounds = buttons.map { it.fetchSemanticsNode().boundsInRoot }
            assertTrue(bounds.all { it.center.y == bounds.first().center.y })
            assertTrue(bounds.zipWithNext().all { (a, b) -> a.center.x < b.center.x })
            buttons.forEachIndexed { index, button ->
                val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                val label = rule.onNodeWithText(labels[index], useUnmergedTree = true)
                label.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(results) }
                val layout = results.single()
                val rect = label.fetchSemanticsNode().boundsInRoot
                val last = layout.getBoundingBox(layout.layoutInput.text.length - 1)
                assertEquals(1, layout.lineCount)
                assertTrue(!layout.isLineEllipsized(0) && last.right <= rect.width + 1 && last.bottom <= rect.height + 1)
                assertTrue(rect.left >= bounds[index].left && rect.right <= bounds[index].right)
                button.performClick().assertIsSelected()
            }
        }
        val row = rule.onNodeWithText("Loop").assertIsOff()
        fun pixels() = row.captureToImage().asAndroidBitmap()
        val idle = pixels()
        row.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(500)
        val held = pixels()
        for (x in listOf(4, held.width - 5)) assertTrue(idle.getPixel(x, idle.height / 2) != held.getPixel(x, held.height / 2))
        val directory = File(System.getProperty("screens.dir") ?: "build/screens").apply { mkdirs() }
        File(directory, "video-settings-held.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        row.performTouchInput { up() }.assertIsOn()
        assertEquals(1, changes)
    }

    @Test fun noteWaveFlattensGraduallyOnPause() {
        var paused by mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        show { Box(Modifier.size(220.dp).background(Color.Black)) { NoteProgress(paused) { 0.75f } } }
        fun waveHeight(elapsed: Long): Double {
            rule.mainClock.advanceTimeBy(elapsed)
            val image = rule.onRoot().captureToImage().asAndroidBitmap()
            val center = (image.width - 1) / 2.0
            var inner = center
            var outer = 0.0
            val pixels = IntArray(image.width * image.height)
            image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
            for (i in pixels.indices) {
                if (android.graphics.Color.red(pixels[i]) <= 180) continue
                val radius = kotlin.math.hypot(i % image.width - center, i / image.width - center)
                inner = minOf(inner, radius)
                outer = maxOf(outer, radius)
            }
            assertTrue(outer > center * 0.8)
            return outer - inner
        }
        val active = waveHeight(600)
        rule.runOnIdle { paused = true }
        waveHeight(32)
        val transition = List(10) { waveHeight(64) }
        val flat = waveHeight(600)
        assertTrue(active > flat * 2)
        assertTrue(transition.zipWithNext().count { (a, b) -> a - b > 0.5 } >= 3)
        rule.runOnIdle { paused = false }
        waveHeight(32)
        waveHeight(64)
        assertEquals(active, waveHeight(650), active * 0.15)
    }

    @Test fun editorHasNamedToolsAndAccessibleColorChoices() {
        val path = File(ApplicationProvider.getApplicationContext<Application>().cacheDir, "preview.jpg").path
        show { MediaEditScreen(path, PhotoEdit(), false, "", {}, {}, {}, {}, {}) }
        for (name in listOf("Crop", "Draw", "Adjust photo", "Send")) {
            rule.onNodeWithContentDescription(name).assertIsDisplayed().assertHasClickAction().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        }
        rule.onNodeWithContentDescription("Draw").performClick()
        rule.mainClock.advanceTimeBy(600)
        rule.onNodeWithContentDescription("Color palette").performClick()
        rule.onNodeWithContentDescription("Orange").performClick().assertIsOn()
        rule.onNodeWithContentDescription("Red").assertIsOff()
        rule.onNodeWithContentDescription("Text").assertIsDisplayed()
        rule.onNodeWithContentDescription("Sticker").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "en-w800dp-h700dp-xhdpi")
    fun navigationPreservesSelectionWhenTheWindowChangesSize() {
        var width by mutableStateOf(320.dp)
        var style by mutableStateOf(NavBarStyle.Expressive)
        var visible by mutableStateOf(true)
        val tabs = MainTab.entries.map {
            val icon = if (it == MainTab.Settings) Icons.Rounded.Settings else Icons.Rounded.Chat
            MainTabItem(it, icon, icon, it.name, if (it == MainTab.Chats) 5 else 0)
        }
        show {
            var selected by remember { mutableStateOf(MainTab.Chats) }
            Box(Modifier.width(width)) {
                MainNavigationLayout(tabs, selected, { selected = it }, style, visible, 12, 4, 64) { Text("Content") }
            }
        }
        val compact = rule.onAllNodes(hasClickAction()).assertCountEquals(4)
        for (i in 0..3) compact[i].assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsEqualTo(40.dp)
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.onNodeWithText("Settings").assertIsSelected()
        rule.runOnIdle { width = 600.dp }
        val active = rule.onNodeWithText("Settings").assertIsSelected().fetchSemanticsNode().boundsInRoot
        val inactive = rule.onNodeWithContentDescription("Chats").fetchSemanticsNode().boundsInRoot
        assertTrue(active.left >= inactive.right && active.top == inactive.top)
        rule.runOnIdle { style = NavBarStyle.Classic }
        val settings = rule.onNodeWithText("Settings").assertIsSelected().fetchSemanticsNode().boundsInRoot
        val chats = rule.onNodeWithText("Chats").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(settings.top >= chats.bottom && settings.left == chats.left)
        rule.onNodeWithText("Chats").performClick().assertIsSelected()
        rule.runOnIdle { visible = false }
        rule.onAllNodes(hasClickAction()).assertCountEquals(0)
    }

    @Test @Config(qualifiers = "en-w320dp-h320dp-xhdpi")
    fun shortWindowCanScrollToTheLastMessageAction() {
        graph.td.offlineReply = { request ->
            if (request is TdApi.GetMessageAvailableReactions) TdApi.AvailableReactions(
                arrayOf("👍", "🔥", "❤", "👎", "🎉", "🤔").map { TdApi.AvailableReaction(TdApi.ReactionTypeEmoji(it), false) }.toTypedArray(),
                emptyArray(), emptyArray(), false, false, null,
            ) else null
        }
        val controller = ChatController(graph, 73)
        val message = UiMessage(1, 42, false, 0, "Hello", emptyList(), TdApi.MessageText(), 0,
            pending = false, failed = false, edited = false, read = true, service = false,
            mediaFileId = 0, mediaThumb = null, mediaWidth = 0, mediaHeight = 0)
        try {
            show {
                Box(Modifier.fillMaxSize()) {
                    MessageMenu(message, Rect(16f, 60f, 180f, 100f), controller, listOf("👍"), {}, {}, {}, null,
                        onSelect = {}, onShot = {}, onMultiSelect = {}, pinned = false, onPin = {})
                }
            }
            rule.mainClock.advanceTimeBy(800)
            val context = ApplicationProvider.getApplicationContext<Application>()
            rule.onNodeWithContentDescription(context.getString(R.string.admin_reactions_all)).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            rule.onNodeWithText(context.getString(R.string.action_select)).performScrollTo().assertIsDisplayed().assertHasClickAction()
            rule.onNodeWithContentDescription("🤔").assertDoesNotExist()
            rule.onNodeWithContentDescription(context.getString(R.string.admin_reactions_all)).performClick()
            rule.onNodeWithContentDescription("🤔").assertIsDisplayed()
            rule.onNodeWithText(context.getString(R.string.action_close)).performClick()
            rule.onNodeWithContentDescription("🤔").assertDoesNotExist()
        } finally {
            controller.close()
        }
    }

    @Test fun serviceEventsDistinguishPeopleWithIdenticalNames() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        fun label(event: TdApi.MessageContent) = serviceText(context, event, "Alex", 42L) { "Alex" }
        assertEquals("Alex left the group", label(TdApi.MessageChatDeleteMember(42)))
        assertEquals(context.getString(R.string.service_removed, "Alex", "Alex"), label(TdApi.MessageChatDeleteMember(43)))
        assertEquals("Alex added Alex", label(TdApi.MessageChatAddMembers(longArrayOf(43))))
        assertEquals("Alex joined via the community", label(TdApi.MessageChatJoinFromCommunity(3)))
    }

    @Test fun topicMediaUsesSelectedTopicForCountsAndResults() {
        val calls = java.util.concurrent.CopyOnWriteArrayList<Pair<String, Int>>()
        graph.td.offlineReply = { request ->
            when (request) {
                is TdApi.GetChatMessageCount -> {
                    calls.add("count" to (request.topicId as TdApi.MessageTopicForum).forumTopicId)
                    TdApi.Count(0)
                }
                is TdApi.SearchChatMessages -> {
                    calls.add("media" to (request.topicId as TdApi.MessageTopicForum).forumTopicId)
                    TdApi.FoundChatMessages().apply { messages = emptyArray() }
                }
                else -> null
            }
        }
        var id by mutableStateOf(11)
        show { com.pixelgram.android.feature.profile.TopicMedia(graph, remember { com.pixelgram.android.nav.Navigator(mutableListOf()) }, -73, id) }
        rule.waitForIdle()
        assertTrue("media" to 11 in calls && "count" to 11 in calls)
        rule.runOnIdle { calls.clear(); id = 12 }
        rule.waitForIdle()
        assertTrue("media" to 12 in calls && "count" to 12 in calls && calls.all { it.second == 12 })
    }

    @Test fun repeatedTapNeedsBothProximityAndTime() {
        val first = androidx.compose.ui.geometry.Offset(80f, 120f)
        assertTrue(isRepeatTap(first, first.copy(x = 84f), 225, 300, 32f))
        assertTrue(!isRepeatTap(first, first.copy(x = 160f), 150, 300, 32f))
        assertTrue(!isRepeatTap(first, first, 302, 300, 32f))
    }

    @Test fun themeModePickerIsIndependentOfThePalette() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        show {
            com.pixelgram.android.feature.settings.SettingsSectionScreen(graph, "Chats", remember { com.pixelgram.android.nav.Navigator(mutableListOf()) })
        }
        fun mode(label: Int) = rule.onNodeWithText(context.getString(label)).performScrollTo()
        mode(R.string.theme_system).assertIsDisplayed()
        mode(R.string.theme_light).assertIsDisplayed()
        mode(R.string.theme_dark).performClick()
        rule.waitUntil(5000) { graph.appearance.state.value.themeMode == ThemeMode.Dark }
        rule.onNodeWithContentDescription(context.getString(R.string.pixel_dynamic_color)).performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(ThemeMode.Dark, graph.appearance.state.value.themeMode)
        rule.onNodeWithText(context.getString(R.string.pixel_monochrome)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(context.getString(R.string.pixel_snow)).performScrollTo().assertIsDisplayed()
    }

    @Test fun liveLocationOpensMapPreviewAndStopsOwnShare() {
        val point = TdApi.Location(51.5, -0.1, 0.0)
        val message = TdApi.Message().apply {
            chatId = 123
            id = 456
            isOutgoing = true
            senderId = TdApi.MessageSenderUser(1)
            content = TdApi.MessageLiveLocation(TdApi.LiveLocation(point, Int.MAX_VALUE, 0, 0), Int.MAX_VALUE)
        }
        val requests = java.util.concurrent.CopyOnWriteArrayList<TdApi.Function<*>>()
        graph.td.offlineReply = { request ->
            requests.add(request)
            if (request is TdApi.EditMessageLiveLocation) message else null
        }
        show {
            RichContent(message.toUi(0), emptyMap(), {}, Color.White, {}, {})
        }
        rule.onNodeWithText("Real-time Location").assertIsDisplayed()
        rule.onNodeWithText("Stop sharing").performClick()
        rule.waitUntil(5000) { requests.any { it is TdApi.EditMessageLiveLocation } }
        val map = requests.filterIsInstance<TdApi.GetMapThumbnailFile>().single()
        assertEquals(message.chatId, map.chatId)
        assertEquals(point, map.location)
        val stop = requests.filterIsInstance<TdApi.EditMessageLiveLocation>().single()
        assertEquals(message.chatId, stop.chatId)
        assertEquals(message.id, stop.messageId)
        assertTrue(stop.location == null)
    }

    @Test fun firstThemeRestoresSystemColorsAfterRapidSelections() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val wallpaper = android.net.Uri.fromFile(File(context.cacheDir, "theme-test.png").apply {
            outputStream().use { Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }).toString()
        val store = graph.appearance
        store.update { it.copy(chatWallpaper = wallpaper, themeMode = ThemeMode.Dark, monochrome = true, dynamicColor = false) }
        rule.waitUntil(5000) { store.state.value.themeMode == ThemeMode.Dark && store.state.value.monochrome }
        store.selectChatTheme("🌊", 0xff336699.toInt(), 0xff5577bb.toInt())
        rule.waitUntil(5000) { store.state.value.telegramTheme == "🌊" }
        assertEquals(wallpaper, store.state.value.chatWallpaper)
        store.selectChatTheme("🍊", 0xffff9944.toInt(), 0xffcc6611.toInt())
        store.selectChatTheme("", 0, 0)
        rule.waitUntil(5000) { store.state.value.telegramTheme.isEmpty() && store.state.value.dynamicColor }
        assertEquals(wallpaper, store.state.value.chatWallpaper)
        assertEquals(0, store.state.value.themeSeed)
        assertEquals(0, store.state.value.telegramDarkSeed)
        assertEquals(ThemeMode.Dark, store.state.value.themeMode)
        assertTrue(!store.state.value.monochrome)
        store.update { it.copy(chatWallpaper = "") }
        rule.waitUntil(5000) { store.state.value.chatWallpaper.isEmpty() }
    }

    @Test fun webLinkOpensWithoutWaitingForTelegram() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val opener = com.pixelgram.android.nav.LinkOpener(graph, com.pixelgram.android.nav.Navigator(mutableListOf()), context) {
            error("Unexpected Telegram lookup")
        }
        opener.url("example.org/hello")
        val intent = org.robolectric.Shadows.shadowOf(context).nextStartedActivity
        assertEquals(android.content.Intent.ACTION_VIEW, intent.action)
        assertEquals("https://example.org/hello", intent.dataString)
    }

    @Test fun themePreviewOnlyPersistsAfterApply() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val initial = graph.appearance.state.value.themeSeed
        val seed = if (initial == 0xff2376cc.toInt()) 0xff008570.toInt() else 0xff2376cc.toInt()
        val label = "🌊"
        val light = TdApi.ThemeSettings().apply { accentColor = seed }
        val dark = TdApi.ThemeSettings().apply { accentColor = 0xff123456.toInt() }
        val update = TdApi.UpdateEmojiChatThemes(arrayOf(TdApi.EmojiChatTheme(label, light, dark)))
        rule.waitUntil(5000) {
            graph.td.emit(update)
            graph.store.chatThemes.value.any { it.name == label }
        }
        show {
            com.pixelgram.android.feature.settings.SettingsSectionScreen(graph, "Chats", remember { com.pixelgram.android.nav.Navigator(mutableListOf()) })
        }
        fun preview() {
            rule.onNodeWithText(context.getString(R.string.chat_themes)).performScrollTo().performClick()
            rule.onNode(hasContentDescription(label) and hasAnyAncestor(isDialog())).performScrollTo().performClick().assertIsSelected()
        }
        preview()
        rule.onNodeWithText(context.getString(R.string.action_cancel)).performClick()
        rule.waitForIdle()
        assertEquals(initial, graph.appearance.state.value.themeSeed)
        preview()
        rule.onNodeWithText(context.getString(R.string.action_apply)).performClick()
        rule.waitUntil(5000) { graph.appearance.state.value.themeSeed == seed }
        assertEquals(label, graph.appearance.state.value.telegramTheme)
        assertEquals(dark.accentColor, graph.appearance.state.value.telegramDarkSeed)
        assertTrue(!graph.appearance.state.value.dynamicColor && !graph.appearance.state.value.wallpaperColors)
    }

    @Test fun reactionPermissionsAndDuplicatesApplyAcrossAllSections() {
        val regular = TdApi.AvailableReaction(TdApi.ReactionTypeEmoji("🔥"), false)
        val custom = TdApi.AvailableReaction(TdApi.ReactionTypeCustomEmoji(81), true)
        val allowed = TdApi.AvailableReactions(arrayOf(regular), arrayOf(custom), arrayOf(regular, custom), true, false, null)
        assertEquals(listOf("🔥"), allowed.keysFor(false))
        assertEquals(listOf("🔥", "ce:81"), allowed.keysFor(true))
    }

    @Test fun activityChangesAndCancellationAreScopedToTheForumTopic() {
        val sender = TdApi.MessageSenderUser(8)
        val snapshot = graph.store.snapshot
        fun emit(id: Int, action: TdApi.ChatAction) {
            graph.td.emit(TdApi.UpdateChatAction(-73L, TdApi.MessageTopicForum(id), sender, action))
        }
        show {
            val state by snapshot.collectAsState()
            state.chatActivity(-73L, 12)?.let { Text(activityLabel(it.action)) }
        }
        emit(12, TdApi.ChatActionUploadingPhoto(41))
        emit(13, TdApi.ChatActionRecordingVideoNote())
        rule.waitUntil(5000) { snapshot.value.chatActivity(-73L, 13) != null }
        rule.onNodeWithText("sending a photo…").assertIsDisplayed()
        emit(12, TdApi.ChatActionWatchingAnimations("❤️"))
        rule.waitUntil(5000) { snapshot.value.chatActivity(-73L, 12)?.action is TdApi.ChatActionWatchingAnimations }
        rule.onNodeWithText("watching ❤️").assertIsDisplayed()
        emit(12, TdApi.ChatActionCancel())
        rule.waitUntil(5000) { snapshot.value.chatActivity(-73L, 12) == null }
        assertTrue(snapshot.value.chatActivity(-73L, 13)?.action is TdApi.ChatActionRecordingVideoNote)
    }
}
