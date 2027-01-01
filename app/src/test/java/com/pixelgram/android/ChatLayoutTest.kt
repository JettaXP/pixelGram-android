package com.pixelgram.android

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation3.runtime.NavKey
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.feature.chat.*
import com.pixelgram.android.feature.profile.ProfileScreen
import com.pixelgram.android.nav.*
import com.pixelgram.android.settings.ThemeMode
import com.pixelgram.android.ui.theme.PixelTheme
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlinx.coroutines.flow.first
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-w412dp-h800dp-xhdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatLayoutTest {
    @get:Rule val rule = createComposeRule()
    private val graph = AppGraph(ApplicationProvider.getApplicationContext<Application>(), offline = true)

    @org.junit.After fun close() {
        TagSheets.current = null
        graph.appearance.update { com.pixelgram.android.settings.AppearanceSettings() }
        kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeout(5000) {
            graph.appearance.state.first { it == com.pixelgram.android.settings.AppearanceSettings() }
        } }
        graph.scope.cancel()
    }

    @Test fun reopeningProfileFromItsChatDoesNotDuplicateItOnTheBackStack() {
        val stack = mutableListOf<NavKey>(ChatKey(422))
        val navigator = Navigator(stack)
        navigator.open(ProfileKey(423, 422))
        navigator.open(ProfileKey(423))
        assertEquals(listOf(ChatKey(422), ProfileKey(423, 422)), stack)
        navigator.back()
        assertEquals(listOf(ChatKey(422)), stack)
    }

    @Implements(android.widget.Magnifier::class)
    class HeadlessMagnifier {
        @Implementation fun dismiss() {}
    }

    private fun fillDemoAndWait() {
        DemoData.fill(graph)
        rule.waitUntil(5000) {
            val snapshot = graph.store.snapshot.value
            snapshot.meId == 1L && snapshot.users.keys.containsAll(listOf(1L, 2L)) && graph.store.chat(2) != null
        }
    }

    private fun advanceLayout() {
        repeat(20) {
            rule.mainClock.advanceTimeBy(50)
            rule.waitForIdle()
            rule.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes()
        }
    }

    private fun SemanticsNode.screenBounds(): Rect = Rect(
        positionOnScreen.x,
        positionOnScreen.y,
        positionOnScreen.x + size.width,
        positionOnScreen.y + size.height,
    )

    private fun assertFitsWindow(label: String, bounds: Rect, window: Rect) {
        assertTrue("$label has no width: $bounds", bounds.width > 0f)
        assertTrue("$label has no height: $bounds", bounds.height > 0f)
        assertTrue("$label starts left of $window: $bounds", bounds.left >= window.left)
        assertTrue("$label ends right of $window: $bounds", bounds.right <= window.right)
        assertTrue("$label starts above $window: $bounds", bounds.top >= window.top)
        assertTrue("$label ends below $window: $bounds", bounds.bottom <= window.bottom)
    }

    private fun show(content: @Composable () -> Unit) {
        rule.setContent {
            val appearance by graph.appearance.state.collectAsState()
            PixelTheme(appearance.copy(themeMode = ThemeMode.Dark, dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph) { Surface { content() } }
            }
        }
    }

    private fun capture(name: String, descendant: SemanticsMatcher? = null) {
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            val root = if (descendant == null) rule.onRoot() else rule.onNode(isRoot() and hasAnyDescendant(descendant))
            root.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun privateHeaderIgnoresLocalPickerAndUnrelatedSenders() {
        fillDemoAndWait()
        show { AppNavigation(graph, listOf(ChatKey(2))) }
        rule.onNodeWithContentDescription("Emoji").performClick()
        rule.onNodeWithText("Choosing emoji…").assertDoesNotExist()
        rule.onNodeWithText("Stickers").performClick()
        rule.onNodeWithText("Choosing a sticker…").assertDoesNotExist()
        val choosing = "choosing emoji, a sticker or a GIF…"
        fun emit(sender: Long, action: TdApi.ChatAction) {
            graph.td.emit(TdApi.UpdateChatAction(2, null, TdApi.MessageSenderUser(sender), action))
        }
        emit(1, TdApi.ChatActionChoosingSticker())
        emit(3, TdApi.ChatActionChoosingSticker())
        rule.waitUntil(5000) { graph.store.snapshot.value.activities[2L]?.isNotEmpty() == true }
        rule.onNodeWithText(choosing).assertDoesNotExist()
        emit(2, TdApi.ChatActionChoosingSticker())
        rule.waitUntil(5000) { rule.onAllNodesWithText(choosing).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(choosing).assertIsDisplayed()
        emit(2, TdApi.ChatActionCancel())
        rule.waitUntil(5000) { rule.onAllNodesWithText(choosing).fetchSemanticsNodes().isEmpty() }
    }

    @Test fun switchPacksOffline() {
        val requests = CopyOnWriteArrayList<Long>()
        val sets = Array(50) { i -> TdApi.StickerSetInfo().apply {
            id = (i+1).toLong()
            size = 35
            title = ('A' + i).toString() + " pack"
            covers = emptyArray()
        } }
        graph.td.offlineReply = { request ->
            when (request) {
                is TdApi.GetInstalledStickerSets -> TdApi.StickerSets(sets.size, sets)
                is TdApi.GetStickerSet -> TdApi.StickerSet().apply {
                    id = request.setId
                    requests.add(id)
                    stickers = Array(35) { j -> TdApi.Sticker().apply {
                        width = 512
                        height = 512
                        emoji = "⭐"
                        format = TdApi.StickerFormatWebp()
                        fullType = TdApi.StickerFullTypeRegular()
                        sticker = TdApi.File().apply {
                            id = request.setId.toInt()*100+j
                            local = TdApi.LocalFile()
                            remote = TdApi.RemoteFile().apply { id = "offline" }
                        }
                    } }
                }
                else -> null
            }
        }
        show { StickersTab { fail("Unexpected send") } }
        rule.waitUntil(15000) { rule.onAllNodesWithText("A").fetchSemanticsNodes().isNotEmpty() }
        for (tab in listOf("D","A","C","B","A")) {
            rule.onNodeWithText(tab).performClick()
            rule.waitForIdle()
            rule.onNodeWithText("$tab pack").assertIsDisplayed()
        }
        assertTrue("Requested packs: $requests", requests.size < 12)
        assertTrue(requests.containsAll(listOf(1L,2L,3L,4L)))
    }

    @Test fun recentStickerCanBeRemovedWithoutSendingIt() {
        val sticker = TdApi.Sticker().apply {
            id = 12
            width = 512
            height = 512
            emoji = "⭐"
            format = TdApi.StickerFormatWebp()
            fullType = TdApi.StickerFullTypeRegular()
            this.sticker = TdApi.File().apply {
                id = 951
                local = TdApi.LocalFile()
                remote = TdApi.RemoteFile().apply { id = "recent-951" }
            }
        }
        val removals = CopyOnWriteArrayList<TdApi.RemoveRecentSticker>()
        graph.td.offlineReply = { request ->
            when (request) {
                is TdApi.GetRecentStickers -> TdApi.Stickers(if (removals.isEmpty()) arrayOf(sticker) else emptyArray())
                is TdApi.RemoveRecentSticker -> TdApi.Ok().also { removals.add(request) }
                else -> null
            }
        }
        show {
            StickersTab { fail("Unexpected send") }
            EmojiPreviewHost()
        }
        val cell = SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.OnLongClick)
        rule.waitUntil(5000) { rule.onAllNodes(cell).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(cell).performTouchInput { longClick() }
        rule.onNodeWithText("Remove from Recent").performClick()
        rule.waitUntil(5000) { removals.isNotEmpty() && rule.onAllNodesWithText("Recently Used").fetchSemanticsNodes().isEmpty() }
        assertFalse(removals.single().isAttached)
        assertEquals("recent-951", (removals.single().sticker as TdApi.InputFileRemote).id)
    }

    @Test fun portraitVideoFitsChatWindow() {
        show { Box(Modifier.fillMaxSize()) { Box(Modifier.inlineVideoSize(9f / 16f).testTag("video")) } }
        val video = rule.onNodeWithTag("video").fetchSemanticsNode().boundsInRoot
        assertTrue(video.height <= rule.onRoot().fetchSemanticsNode().boundsInRoot.height * 0.35f)
        assertEquals(9f / 16f, video.width / video.height, 0.01f)
    }

    @Test fun senderMenuClosesAfterChoosingActiveAccount() = checkSender(1f)

    @Test fun senderMenuCentersLargeText() = checkSender(1.4f)

    private fun checkSender(scale: Float) {
        fillDemoAndWait()
        val group = TdApi.Chat().apply {
            id = -883
            title = "Group"
            type = TdApi.ChatTypeSupergroup(883, false)
            positions = emptyArray()
            permissions = TdApi.ChatPermissions()
            notificationSettings = TdApi.ChatNotificationSettings()
        }
        graph.td.emit(TdApi.UpdateNewChat(group))
        rule.waitUntil(5000) { graph.store.chat(group.id) != null }
        graph.td.offlineReply = { request ->
            when (request) {
                is TdApi.GetChat -> group
                is TdApi.GetChatAvailableMessageSenders -> TdApi.ChatMessageSenders(arrayOf(
                    TdApi.ChatMessageSender(TdApi.MessageSenderUser(1), false),
                    TdApi.ChatMessageSender(TdApi.MessageSenderChat(group.id), true),
                ))
                else -> null
            }
        }
        val controller = ChatController(graph, group.id)
        show {
            val density = androidx.compose.ui.platform.LocalDensity.current
            val appearance = com.pixelgram.android.ui.theme.LocalAppearance
            CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, scale),
                appearance provides appearance.current.copy(composerLeft = ComposerSlots.Stickers, composerRight = ComposerSlots.Attach, composerExtra = ComposerSlots.None),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomStart) {
                    Composer(null, null, controller, onOpenChat = {})
                }
            }
        }
        rule.waitUntil(5000) { rule.onAllNodesWithContentDescription("Send message as…").fetchSemanticsNodes().isNotEmpty() }
        fun checkCenters() {
            val avatar = rule.onNodeWithTag("sender-avatar", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val hint = rule.onNodeWithText("Message", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val mic = rule.onNodeWithTag("voice-button", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val stickers = rule.onNodeWithContentDescription("Stickers").fetchSemanticsNode().boundsInRoot
            assertEquals(with(rule.density) { 44.dp.toPx() }, stickers.center.x - avatar.center.x, 1f)
            assertEquals(avatar.center.y, stickers.center.y, 1f)
            assertEquals(hint.center.y, avatar.center.y, 1f)
            assertEquals(hint.center.y, mic.center.y, 1f)
        }
        checkCenters()
        capture(if (scale == 1f) "sender-field" else "sender-large")
        rule.onNodeWithContentDescription("Send message as…").performClick()
        rule.onNodeWithText("Personal account").performClick()
        rule.onAllNodesWithText("Send message as…").assertCountEquals(0)
    }

    @Test fun senderMenuTouchesAnchorAndStaysInsideWindow() {
        val size = androidx.compose.ui.unit.IntSize(400, 800)
        val menu = androidx.compose.ui.unit.IntSize(300, 440)
        val anchor = androidx.compose.ui.unit.IntRect(14, 650, 62, 698)
        val pos = SenderPosition.calculatePosition(anchor, size, androidx.compose.ui.unit.LayoutDirection.Ltr, menu)
        assertEquals(anchor.top, pos.y + menu.height)
        assertEquals(anchor.left, pos.x)
        val rtl = SenderPosition.calculatePosition(androidx.compose.ui.unit.IntRect(330, 300, 378, 348), size,
            androidx.compose.ui.unit.LayoutDirection.Rtl, menu)
        assertEquals(378, rtl.x + menu.width)
        assertEquals(0, rtl.y)
    }

    @Test fun pythonSettingsFitInsideSettingsScaffold() {
        val navigator = Navigator(mutableStateListOf<NavKey>(PixelSettingsKey("python")))
        show { com.pixelgram.android.feature.pixel.PixelSettingsScreen(graph, "python", navigator) }
        rule.onNodeWithText("Local .py commands").assertExists()
        capture("python-settings")
    }

    @Test fun minimizedPanelsShareOneBarAndCloseTogether() {
        try {
            DocumentViewer.path = "sample.py"
            DocumentViewer.minimized = true
            WebApps.open = "Bot" to "https://example.org"
            WebApps.minimized = true
            show { PanelStack { androidx.compose.material3.Text("Chat") } }
            rule.onNodeWithText("+1").assertExists()
            rule.onNodeWithText("Bot").performClick()
            rule.waitForIdle()
            rule.onNodeWithText("Close all tabs").assertIsDisplayed()
            capture("recent-panels")
            rule.onNodeWithText("Close all tabs").performClick()
            rule.waitForIdle()
            assertNull(WebApps.open)
            assertNull(DocumentViewer.path)
        } finally {
            WebApps.open = null
            DocumentViewer.path = null
        }
    }

    @Test fun touchWizArtworkFollowsPlayerSettings() {
        val audio = TdApi.Audio().apply {
            title = "Café"
            fileName = "song.mp3"
            this.audio = TdApi.File().apply { id = 42 }
        }
        val navigator = Navigator(mutableListOf<NavKey>(MainKey))
        var full: Int? = null
        var grid: Int? = null
        rule.setContent {
            val settings by graph.appearance.state.collectAsState()
            PixelTheme(settings) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    full = com.pixelgram.android.music.touchWizArtwork(audio, large = true)
                    grid = com.pixelgram.android.music.touchWizArtwork(audio)
                    com.pixelgram.android.feature.player.PlayerSettingsScreen(navigator)
                }
            }
        }
        rule.runOnIdle {
            assertEquals(R.drawable.music_player_thumb_05, full)
            assertEquals(R.drawable.music_play_grid_thumb_05, grid)
        }
        rule.onNodeWithText("Blur lyrics").performClick()
        rule.waitUntil(5000) { !graph.appearance.state.value.lyricsBlur }
        rule.runOnIdle { assertEquals(R.drawable.music_player_thumb_05, full) }
        rule.onNodeWithText("Samsung TouchWiz Artworks").performClick()
        rule.waitUntil(5000) { !graph.appearance.state.value.touchWizArtworks && full == null && grid == null }
        rule.onNodeWithText("Samsung TouchWiz Artworks").performClick()
        rule.waitUntil(5000) { full == R.drawable.music_player_thumb_05 && grid == R.drawable.music_play_grid_thumb_05 }
        rule.runOnIdle { assertEquals(false, graph.appearance.state.value.lyricsBlur) }
        rule.onNodeWithText("Blur lyrics").performClick()
        rule.waitUntil(5000) { graph.appearance.state.value.lyricsBlur }
    }

    @Test fun musicAttachmentSearchesProfileInOrderAndSendsAudio() {
        fillDemoAndWait()
        val sent = CopyOnWriteArrayList<TdApi.SendMessage>()
        val offsets = CopyOnWriteArrayList<Int>()
        fun track(number: Int, name: String, artist: String) = TdApi.Audio().apply {
            title = name
            performer = artist
            duration = 180 + number
            fileName = "$name.mp3"
            audio = TdApi.File().apply {
                id = number
                remote = TdApi.RemoteFile().apply { id = "remote-$number" }
            }
        }
        graph.td.offlineReply = { request ->
            when (request) {
                is TdApi.GetUserProfileAudios -> {
                    assertEquals(1L, request.userId)
                    offsets.add(request.offset)
                    TdApi.Audios(3, if (request.offset == 0) arrayOf(track(1, "Winter light", "Sol"), track(2, "Afterglow", "North"))
                        else arrayOf(track(3, "Daybreak", "Echo")))
                }
                is TdApi.SendMessage -> { sent.add(request); TdApi.Message() }
                else -> null
            }
        }
        val controller = ChatController(graph, 2)
        try {
            val context = ApplicationProvider.getApplicationContext<Application>()
            org.robolectric.Shadows.shadowOf(context).grantPermissions(android.Manifest.permission.READ_MEDIA_AUDIO)
            val library = MusicTestProvider()
            library.attachInfo(context, android.content.pm.ProviderInfo().apply { authority = "media" })
            org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("media", library)
            show { MusicAttachmentContent(controller) {} }
            rule.waitUntil(5000) { rule.onAllNodesWithText("Morning").fetchSemanticsNodes().isNotEmpty() }
            library.added = true
            context.contentResolver.notifyChange(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, null)
            rule.waitUntil(5000) { rule.onAllNodesWithText("Horizon").fetchSemanticsNodes().isNotEmpty() }
            rule.waitUntil(5000) { rule.onAllNodesWithText("Daybreak").fetchSemanticsNodes().isNotEmpty() }
            advanceLayout()
            assertEquals(listOf(0, 2), offsets.toList())
            assertTrue(rule.onNodeWithText("Winter light").fetchSemanticsNode().boundsInRoot.top <
                rule.onNodeWithText("Afterglow").fetchSemanticsNode().boundsInRoot.top)
            rule.onNodeWithText("Choose from files").assertExists()
            assertTrue(rule.onNodeWithText("Horizon").fetchSemanticsNode().boundsInRoot.top <
                rule.onNodeWithText("Profile music").fetchSemanticsNode().boundsInRoot.top)
            capture("music-attachment")
            rule.onNode(hasSetTextAction()).performTextInput("echo")
            rule.onNodeWithText("Afterglow").assertDoesNotExist()
            rule.onNodeWithText("Daybreak").performClick()
            assertTrue(sent.isEmpty())
            rule.onNodeWithText("Send").performClick()
            rule.waitUntil(5000) { sent.isNotEmpty() }
            val message = sent.single()
            assertEquals(2L, message.chatId)
            val audio = (message.inputMessageContent as TdApi.InputMessageAudio).audio
            assertEquals("remote-3", (audio.audio as TdApi.InputFileRemote).id)
            assertEquals(183, audio.duration)
        } finally { controller.close() }
    }

    @Test fun voiceMentionTracksConfirmedPlaybackAndRetainsOtherMentions() {
        fillDemoAndWait()
        val opened = CopyOnWriteArrayList<Long>()
        graph.td.offlineReply = { request ->
            when (request) {
                is TdApi.OpenMessageContent -> {
                    opened.add(request.messageId)
                    TdApi.Ok()
                }
                is TdApi.GetChat -> TdApi.Chat().apply { id = request.chatId; unreadMentionCount = 1 }
                else -> null
            }
        }
        graph.td.emit(TdApi.UpdateChatUnreadMentionCount(2, 2))
        rule.waitUntil(5000) { graph.store.snapshot.value.mentions[2] == 2 }
        show { AppNavigation(graph, listOf(ChatKey(2))) }
        rule.onNodeWithContentDescription("Mentions").assertExists()
        graph.store.voiceStarted(2, 80, outgoing = true)
        graph.store.voiceStarted(2, 81, outgoing = false)
        rule.waitUntil(5000) { graph.store.snapshot.value.mentions[2] == 1 }
        assertEquals(listOf(81L), opened)
        rule.onNodeWithContentDescription("Mentions").assertExists()
        graph.td.emit(TdApi.UpdateMessageMentionRead(2, 81, 1))
        graph.td.emit(TdApi.UpdateMessageMentionRead(2, 82, 0))
        rule.waitUntil(5000) { rule.onAllNodesWithContentDescription("Mentions").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun voiceMentionRefreshesTopicWithoutAForumUpdate() {
        fillDemoAndWait()
        val listened = java.util.concurrent.atomic.AtomicBoolean(false)
        graph.td.offlineReply = { request ->
            when (request) {
                is TdApi.GetForumTopic -> TdApi.ForumTopic().apply {
                    info = TdApi.ForumTopicInfo().apply { name = "Topic"; forumTopicId = 42 }
                    unreadMentionCount = if (listened.get()) 0 else 1
                    unreadReactionCount = 3
                }
                is TdApi.OpenMessageContent -> {
                    listened.set(true)
                    TdApi.Ok()
                }
                else -> null
            }
        }
        val controller = ChatController(graph, 333, 42)
        try {
            rule.waitUntil(5000) { controller.state.value.topicMentions == 1 }
            graph.store.voiceStarted(333, 90, outgoing = false)
            rule.waitUntil(5000) { controller.state.value.topicMentions == 0 }
            assertEquals(3, controller.state.value.topicReactions)
        } finally { controller.close() }
    }

    @Test fun unreadActionsStayInTheChosenChatOrTopic() = kotlinx.coroutines.runBlocking {
        val commands = CopyOnWriteArrayList<TdApi.Function<*>>()
        graph.td.offlineReply = { request ->
            when (request) {
                is TdApi.SearchChatMessages -> if (request.filter is TdApi.SearchMessagesFilterUnreadMention) {
                    commands.add(request)
                    val first = request.fromMessageId == 0L
                    TdApi.FoundChatMessages(2, arrayOf(TdApi.Message().apply { id = if (first) 33 else 11 }), if (first) 22 else 0)
                } else null
                is TdApi.ReadAllForumTopicMentions, is TdApi.ReadAllForumTopicReactions,
                is TdApi.ReadAllChatMentions, is TdApi.ReadAllChatReactions -> { commands.add(request); TdApi.Ok() }
                else -> null
            }
        }
        val chat = ChatController(graph, 222)
        val topic = ChatController(graph, 333, 42)
        try {
            assertEquals(11L, topic.oldestUnread(true))
            chat.markActivityRead(true)
            topic.markActivityRead(false)
            topic.markActivityRead(true)
            chat.markActivityRead(false)
            assertEquals(6, commands.size)
            assertEquals(42, ((commands[0] as TdApi.SearchChatMessages).topicId as TdApi.MessageTopicForum).forumTopicId)
            assertEquals(22L, (commands[1] as TdApi.SearchChatMessages).fromMessageId)
            assertEquals(222L, (commands[2] as TdApi.ReadAllChatMentions).chatId)
            assertEquals(42, (commands[3] as TdApi.ReadAllForumTopicReactions).forumTopicId)
            assertEquals(333L, (commands[4] as TdApi.ReadAllForumTopicMentions).chatId)
            assertEquals(222L, (commands[5] as TdApi.ReadAllChatReactions).chatId)
        } finally { chat.close(); topic.close() }
    }

    @Test fun forumTotalIsIndependentOfPageLength() = kotlinx.coroutines.runBlocking {
        graph.td.offlineReply = { request ->
            if (request is TdApi.SearchChatMessages && request.chatId == 99L &&
                (request.topicId as? TdApi.MessageTopicForum)?.forumTopicId == 17 && request.limit == 1) {
                TdApi.FoundChatMessages(524, arrayOf(TdApi.Message()), 0)
            } else null
        }
        assertEquals(524, topicCount(graph, 99L, 17))
    }

    @Test fun compactPollResults() {
        val data = TdApi.MessagePoll().apply {
            canAddOption = true
            poll = TdApi.Poll().apply {
                id = 1L
                type = TdApi.PollTypeRegular()
                question = TdApi.FormattedText("NetBSD Dreamcast", emptyArray())
                canSeeResults = true
                allowsRevoting = true
                allowsMultipleAnswers = true
                totalVoterCount = 15
                canGetVoters = true
                options = arrayOf("Yes", "No", "All platforms").mapIndexed { index, label ->
                    TdApi.PollOption().apply {
                        id = label
                        text = TdApi.FormattedText(label, emptyArray())
                        votePercentage = listOf(67, 40, 100)[index]
                        voterCount = listOf(10, 6, 15)[index]
                        isChosen = index != 1
                    }
                }.toTypedArray()
            }
        }
        val message = UiMessage(11L, 1, false, 1, "", emptyList(), data, 0,
            pending = false, failed = false, edited = false, read = true, service = false,
            mediaFileId = 0, mediaThumb = null, mediaWidth = 0, mediaHeight = 0)
        var vote: IntArray? = null
        show { PollView(message, data, androidx.compose.material3.MaterialTheme.colorScheme.onSurface, emptyMap(), {}) { vote = it } }
        rule.onNodeWithText("100%").assertIsDisplayed()
        rule.onNodeWithText("Vote").assertDoesNotExist()
        capture("poll-results")
        rule.onNodeWithContentDescription("Retract vote").performClick()
        assertTrue(vote?.isEmpty() == true)
    }

    @Test fun officialCarouselDividerTracksDragWithOnlyTwoPhotos() {
        show {
            AlbumCarousel(2, Modifier) { index ->
                Surface(
                    modifier = Modifier.fillMaxSize().testTag("side$index"),
                    color = if (index == 0) androidx.compose.material3.MaterialTheme.colorScheme.primaryContainer
                        else androidx.compose.material3.MaterialTheme.colorScheme.tertiaryContainer,
                    shape = androidx.compose.material3.MaterialTheme.shapes.large,
                ) {}
            }
        }
        fun width(index: Int) = rule.onNodeWithTag("side$index").fetchSemanticsNode().boundsInRoot.width
        val before = width(0)
        val total = before + width(1)
        val handle = rule.onNodeWithContentDescription("Resize adjacent photos")
        handle.performTouchInput {
            val start = androidx.compose.ui.geometry.Offset(center.x, height * 0.2f)
            down(start)
            moveBy(androidx.compose.ui.geometry.Offset(-total * 0.1f, 0f))
            moveBy(androidx.compose.ui.geometry.Offset(-total * 0.2f, 0f))
        }
        rule.waitForIdle()
        assertTrue(width(0) < before - total * 0.15f)
        assertTrue(width(1) > width(0))
        val dragged = width(0)
        handle.performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(dragged, width(0), 1f)
        assertEquals(total, width(0) + width(1), 1f)
    }

    @Test fun officialCarouselOpensTheSelectedPhoto() {
        val photos = List(4) { index ->
            val image = File(ApplicationProvider.getApplicationContext<Application>().cacheDir, "carousel-$index.png")
            image.outputStream().use {
                val bitmap = Bitmap.createBitmap(120, 90, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(if (index % 2 == 0) 0xff4b7799.toInt() else 0xffad6750.toInt())
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            UiMessage(index + 1L, 1, false, 1, "", emptyList(), TdApi.MessagePhoto(), 0,
                pending = false, failed = false, edited = false, read = true, service = false,
                mediaFileId = index + 1, mediaThumb = null, mediaWidth = 120, mediaHeight = 90,
                albumId = 9, localPath = image.path)
        }
        var selected = -1
        graph.appearance.update { it.copy(photoCarousel = true) }
        var picked by mutableStateOf(emptySet<Long>())
        show { Box(Modifier.fillMaxSize()) { PhotoGrid(photos, emptyMap(), {}, { _, index -> selected = index },
            onPick = { picked = setOf(it.id) }, picked = picked, selecting = picked.isNotEmpty()) } }
        rule.onNodeWithContentDescription("Photo 1").assertIsDisplayed()
        rule.onNodeWithContentDescription("Photo 1").performTouchInput { longClick() }
        rule.waitForIdle()
        assertEquals(setOf(1L), picked)
        assertEquals(-1, selected)
        rule.runOnIdle { picked = emptySet() }
        rule.onNodeWithContentDescription("Photo 1").performClick()
        assertEquals(0, selected)
        fun width(index: Int) = rule.onNodeWithContentDescription("Photo $index").fetchSemanticsNode().boundsInRoot.width
        fun capturePair(name: String) {
            val carousel = rule.onAllNodes(hasScrollAction()).onFirst()
            val dir = File("build/screens").apply { mkdirs() }
            File(dir, "$name.png").outputStream().use {
                carousel.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        capturePair("carousel-before")
        val left = width(1)
        val right = width(2)
        val handle = rule.onNodeWithContentDescription("Resize adjacent photos")
        handle.performTouchInput { swipe(center, center - androidx.compose.ui.geometry.Offset(left * 0.4f, 0f)) }
        rule.waitForIdle()
        assertTrue(width(1) < left - 10f)
        assertTrue(width(2) > right + 10f)
        assertEquals(left + right, width(1) + width(2), 1f)
        capturePair("official-carousel")
        handle.performTouchInput { swipe(center, center + androidx.compose.ui.geometry.Offset(left, 0f)) }
        rule.waitForIdle()
        assertTrue(width(1) > left)
        assertTrue(width(2) > 0f)
        rule.onNodeWithContentDescription("Photo 1").performTouchInput { swipeLeft(startX = width * 0.8f, endX = width * 0.05f) }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Photo 3").assertIsDisplayed()
    }

    @Test fun fastScrollingKeepsLoadingOlderPages() {
        DemoData.fill(graph)
        val pages = java.util.concurrent.atomic.AtomicInteger()
        graph.td.offlineReply = { request ->
            if (request is TdApi.GetChatHistory) {
                pages.incrementAndGet()
                val cursor = request.fromMessageId.takeIf { it != 0L } ?: 301L
                TdApi.Messages(300, Array(minOf(50, (cursor - 1).toInt())) { index ->
                    TdApi.Message().apply {
                        id = cursor - index - 1
                        chatId = 2
                        senderId = TdApi.MessageSenderUser(2)
                        date = 1800000000 - index * 20
                        content = TdApi.MessageText(TdApi.FormattedText("History $id", emptyArray()), null, null)
                    }
                })
            } else null
        }
        show { AppNavigation(graph, listOf(MainKey, ChatKey(2))) }
        rule.waitUntil(5000) { rule.onAllNodes(hasText("History", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        val list = rule.onAllNodes(hasScrollAction()).onFirst()
        repeat(18) {
            list.performTouchInput { swipeDown(durationMillis = 90) }
            rule.waitForIdle()
        }
        rule.waitUntil(5000) { pages.get() > 1 }
        capture("history-scrolled")
    }

    @Test fun videoGeometryPreservesTallAndAnamorphicFrames() {
        assertEquals(9f / 16f, videoAspectRatio(1080, 1920), 0.001f)
        assertEquals(4f, videoAspectRatio(2400, 600), 0.001f)
        assertEquals(16f / 9f, videoAspectRatio(720, 576, 64f / 45f), 0.001f)
    }

    @Test fun historyRetriesFailedPageWithoutAnotherScroll() {
        fillDemoAndWait()
        val cursors = CopyOnWriteArrayList<Long>()
        graph.td.offlineReply = { request ->
            if (request is TdApi.GetChatHistory) {
                cursors += request.fromMessageId
                if (cursors.size == 2) TdApi.Error(500, "TIMEOUT")
                else {
                    val cursor = request.fromMessageId.takeIf { it != 0L } ?: 52L
                    TdApi.Messages(51, Array((cursor - 1).coerceAtMost(50).toInt()) { index ->
                        TdApi.Message().apply {
                            id = cursor - index - 1
                            chatId = 2
                            senderId = TdApi.MessageSenderUser(2)
                            date = 1800000000 - index * 20
                            content = TdApi.MessageText(TdApi.FormattedText("Retry history $id", emptyArray()), null, null)
                        }
                    })
                }
            } else null
        }
        show { AppNavigation(graph, listOf(ChatKey(2))) }
        rule.waitUntil(5000) {
            rule.onAllNodesWithText("Retry history 51").fetchSemanticsNodes().isNotEmpty()
        }
        val list = rule.onAllNodes(hasScrollAction()).onFirst()
        list.performScrollToIndex(49)
        rule.waitUntil(10000) { cursors.size >= 3 }
        assertEquals(listOf(0L, 2L, 2L), cursors.take(3))
        list.performScrollToNode(hasText("Retry history 1"))
        rule.onNodeWithText("Retry history 1").assertIsDisplayed()
    }

    @Test fun bubbleBackGestureDoesNotChangeTheMainWindow() {
        val main = PredictiveBack()
        val bubble = PredictiveBack()
        val stack = listOf(ChatKey(422), ProfileKey(423, 422))
        bubble.progress(androidx.navigationevent.NavigationEvent(androidx.navigationevent.NavigationEvent.EDGE_LEFT, 0.6f, 200f, 180f, 1L), stack)
        assertEquals(PredictiveBack.Drag, bubble.phase)
        assertTrue(bubble.progress > 0f)
        assertEquals(PredictiveBack.Idle, main.phase)
        assertEquals(0f, main.progress, 0f)
        main.hidden = stack.last().toString()
        val bubbleStack = stack.toMutableList()
        val navigator = Navigator(bubbleStack, bubble)
        navigator.back()
        navigator.open(stack.last())
        assertEquals(stack.last().toString(), main.hidden)
        bubble.close()
        assertEquals(PredictiveBack.Idle, bubble.phase)
        assertNull(bubble.closingKey)
        main.close()
    }

    @Test fun channelJoinFailureRunsOnMainAndAllowsRetry() {
        val channel = TdApi.Chat().apply {
            id = -10042L
            title = "Channel"
            type = TdApi.ChatTypeSupergroup(42, true)
            positions = emptyArray()
            permissions = TdApi.ChatPermissions()
            notificationSettings = TdApi.ChatNotificationSettings()
        }
        graph.td.emit(TdApi.UpdateNewChat(channel))
        rule.waitUntil(5000) { graph.store.chat(channel.id) != null }
        var attempts = 0
        val notices = CopyOnWriteArrayList<Int>()
        graph.td.offlineReply = { request ->
            when (request) {
                is TdApi.GetSupergroup -> TdApi.Supergroup().apply { status = TdApi.ChatMemberStatusLeft() }
                is TdApi.JoinChat -> when (++attempts) {
                    1 -> TdApi.Error(400, "INVITE_REQUEST_SENT")
                    2 -> TdApi.Error(403, "CHANNEL_PRIVATE")
                    3 -> TdApi.ChatJoinResultRequestSent()
                    4 -> TdApi.ChatJoinResultDeclined()
                    5 -> TdApi.ChatJoinResultGuardBotApprovalRequired()
                    else -> TdApi.ChatJoinResultSuccess(channel.id)
                }
                else -> null
            }
        }
        val controller = ChatController(graph, channel.id)
        rule.waitUntil(5000) { controller.state.value.needsJoin }
        try {
            rule.runOnUiThread {
                repeat(6) {
                    controller.join { notice ->
                        assertTrue(controller.state.value.needsJoin)
                        assertSame(android.os.Looper.getMainLooper(), android.os.Looper.myLooper())
                        android.widget.Toast.makeText(ApplicationProvider.getApplicationContext<Application>(), notice, android.widget.Toast.LENGTH_SHORT).show()
                        notices.add(notice)
                    }
                }
            }
            rule.waitForIdle()
            assertEquals(6, attempts)
            assertEquals(listOf(
                R.string.chat_join_requested, R.string.chat_join_failed, R.string.chat_join_requested,
                R.string.chat_join_failed, R.string.chat_join_verification,
            ), notices.toList())
            assertTrue(controller.state.value.canLeaveChannel)
            assertFalse(controller.state.value.needsJoin)
            assertFalse(controller.state.value.writeAllowed)
        } finally {
            controller.close()
        }
    }

    @Test fun composerKeepsTypedPrefixStillDuringImeComposition() {
        rule.mainClock.autoAdvance = false
        fillDemoAndWait()
        val controller = ChatController(graph, 2)
        lateinit var view: android.view.View
        try {
            show {
                view = androidx.compose.ui.platform.LocalView.current
                Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
                    Composer(null, null, controller, onOpenChat = {})
                }
            }
            advanceLayout()
            val field = rule.onNode(hasSetTextAction())
            field.performClick()
            advanceLayout()
            val connection = rule.runOnIdle { requireNotNull(view.onCreateInputConnection(android.view.inputmethod.EditorInfo())) }
            fun positions(): List<Float> {
                val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                field.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val layout = layouts.single()
                val left = field.fetchSemanticsNode().boundsInRoot.left
                return layout.layoutInput.text.text.indices.map { left + layout.getBoundingBox(it).left }
            }
            var previous = emptyList<Float>()
            for (text in listOf("A", "AV", "AV T", "AV To", "AV To f", "AV To fi", "AV To fi привет")) {
                rule.runOnUiThread { connection.setComposingText(text, 1) }
                rule.mainClock.advanceTimeBy(48)
                rule.waitForIdle()
                val current = positions()
                assertEquals(text.length, current.size)
                previous.indices.forEach { assertEquals("Moved at $it in $text", previous[it], current[it], 0.1f) }
                previous = current
            }
            rule.runOnUiThread { connection.finishComposingText() }
            advanceLayout()
            assertEquals(previous, positions())
        } finally {
            controller.close()
        }
    }

    @Test fun swipeReplyKeepsFullCircleOnHoldAndReleaseButResetsOnRetreat() {
        rule.mainClock.autoAdvance = false
        var replies = 0
        show {
            SwipeToReply(onReply = { replies++ }) {
                Box(Modifier.fillMaxWidth().height(80.dp).testTag("message"))
            }
        }
        advanceLayout()
        val message = rule.onNodeWithTag("message")
        val indicator = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo), useUnmergedTree = true)
        fun progress(): Float {
            repeat(3) {
                rule.mainClock.advanceTimeByFrame()
                rule.waitForIdle()
            }
            return indicator.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
        }
        fun swipe(distance: Int) {
            message.performTouchInput {
                down(androidx.compose.ui.geometry.Offset(width * 0.9f, centerY))
                moveBy(androidx.compose.ui.geometry.Offset(-distance.dp.toPx(), 0f))
            }
        }
        swipe(68)
        assertEquals(1f, progress(), 0f)
        val circle = indicator.captureToImage().asAndroidBitmap()
        capture("swipe-reply-circle")
        rule.mainClock.advanceTimeBy(350)
        rule.waitForIdle()
        assertTrue(circle.sameAs(indicator.captureToImage().asAndroidBitmap()))
        message.performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(40.dp.toPx(), 0f)) }
        assertTrue(progress() < 1f)
        message.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(700)
        rule.waitForIdle()
        assertEquals(0, replies)
        swipe(76)
        assertEquals(1f, progress(), 0f)
        message.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(48)
        assertEquals(1f, progress(), 0f)
        assertEquals(1, replies)
        rule.mainClock.advanceTimeBy(700)
        rule.waitForIdle()
        indicator.assertDoesNotExist()
        swipe(32)
        assertTrue(progress() < 1f)
        message.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(700)
        rule.waitForIdle()
        assertEquals(1, replies)
    }

    @Test fun swipeReplyReturnsWithoutOvershootingAndKeepsFieldStill() {
        rule.mainClock.autoAdvance = false
        fillDemoAndWait()
        val controller = ChatController(graph, 2)
        var replies = 0
        try {
            show {
                androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
                    SwipeToReply(onReply = { replies++ }) {
                        Box(Modifier.fillMaxWidth().testTag("message")) {
                            androidx.compose.material3.Text("Swipe to reply")
                        }
                    }
                    Composer(null, null, controller, onOpenChat = {})
                }
            }
            advanceLayout()
            val field = rule.onNode(hasSetTextAction())
            val message = rule.onNodeWithTag("message")
            val start = message.fetchSemanticsNode().positionOnScreen.x
            val fieldStart = field.fetchSemanticsNode().positionOnScreen.x
            message.performTouchInput {
                down(androidx.compose.ui.geometry.Offset(width * 0.9f, centerY))
                moveBy(androidx.compose.ui.geometry.Offset(-width * 0.35f, 0f))
            }
            rule.mainClock.advanceTimeBy(32)
            rule.waitForIdle()
            var previous = message.fetchSemanticsNode().positionOnScreen.x
            assertTrue(previous < start)
            message.performTouchInput { up() }
            repeat(32) {
                rule.mainClock.advanceTimeByFrame()
                rule.waitForIdle()
                val x = message.fetchSemanticsNode().positionOnScreen.x
                assertTrue(x in previous..start)
                assertEquals(x.toInt().toFloat(), x, 0.01f)
                assertEquals(fieldStart, field.fetchSemanticsNode().positionOnScreen.x, 0.01f)
                previous = x
            }
            assertEquals(start, previous, 0.01f)
            assertEquals(1, replies)
        } finally {
            controller.close()
        }
    }

    @Test fun multilineComposerKeepsSendButtonSize() {
        rule.mainClock.autoAdvance = false
        fillDemoAndWait()
        graph.appearance.update { it.copy(composerStyle = "telegram") }
        rule.waitUntil(5000) { graph.appearance.state.value.composerStyle == "telegram" }
        val controller = ChatController(graph, 2)
        try {
            show { Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
                Composer(null, null, controller, onOpenChat = {})
            } }
            advanceLayout()
            val field = rule.onNode(hasSetTextAction())
            field.performTextInput("First line")
            advanceLayout()
            val send = rule.onNodeWithContentDescription("Send")
            val initial = send.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val firstField = field.fetchSemanticsNode().boundsInRoot
            field.performTextInput("\nSecond line\nThird line\nFourth line\nFifth line")
            advanceLayout()
            val multiline = send.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue(field.fetchSemanticsNode().boundsInRoot.height > firstField.height)
            assertEquals(initial.width, multiline.width, 1f)
            assertEquals(initial.height, multiline.height, 1f)
        } finally {
            controller.close()
        }
    }

    @Test fun selectionPopupPositionTracksTheAnchorAndFitsWindowEdges() {
        val provider = SelectionPopupPosition(8)
        val window = androidx.compose.ui.unit.IntSize(400, 800)
        val popup = androidx.compose.ui.unit.IntSize(180, 120)
        val first = provider.calculatePosition(
            androidx.compose.ui.unit.IntRect(40, 350, 180, 394),
            window,
            androidx.compose.ui.unit.LayoutDirection.Ltr,
            popup,
        )
        val second = provider.calculatePosition(
            androidx.compose.ui.unit.IntRect(210, 350, 350, 394),
            window,
            androidx.compose.ui.unit.LayoutDirection.Ltr,
            popup,
        )
        assertTrue(second.x > first.x)
        assertEquals(350 - popup.height - 8, first.y)
        val nearTop = provider.calculatePosition(
            androidx.compose.ui.unit.IntRect(0, 10, 40, 54), window,
            androidx.compose.ui.unit.LayoutDirection.Ltr, popup,
        )
        assertEquals(8, nearTop.x)
        assertEquals(54 + 8, nearTop.y)
        val nearBottomRight = provider.calculatePosition(
            androidx.compose.ui.unit.IntRect(370, 740, 400, 784), window,
            androidx.compose.ui.unit.LayoutDirection.Rtl, popup,
        )
        assertEquals(window.width - popup.width - 8, nearBottomRight.x)
        assertEquals(740 - popup.height - 8, nearBottomRight.y)
    }

    @Test
    @Config(shadows = [HeadlessMagnifier::class])
    @OptIn(ExperimentalFoundationApi::class)
    fun composerSelectionMenuFitsAboveTheFieldAndCutsSelectedText() {
        rule.mainClock.autoAdvance = false
        fillDemoAndWait()
        val controller = ChatController(graph, 2)
        val previousContextMenu = ComposeFoundationFlags.isNewContextMenuEnabled
        try {
            ComposeFoundationFlags.isNewContextMenuEnabled = false
            show { Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
                Composer(null, null, controller, onOpenChat = {})
            } }
            advanceLayout()
            val window = rule.onRoot().fetchSemanticsNode().screenBounds()
            val text = "Select this text"
            val field = rule.onNode(hasSetTextAction())
            field.performTextInput(text)
            advanceLayout()
            field.performTouchInput { longClick(androidx.compose.ui.geometry.Offset(24f, centerY)) }
            advanceLayout()
            val selection = field.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange]
            assertFalse("Long press must select text", selection.collapsed)
            assertEquals("Select", text.substring(selection.min, selection.max))
            val copyAction = hasClickAction() and hasAnyDescendant(hasText("Copy")) and hasAnyAncestor(isPopup())
            val cutAction = hasClickAction() and hasAnyDescendant(hasText("Cut")) and hasAnyAncestor(isPopup())
            val copy = rule.onNode(copyAction, useUnmergedTree = true).assertIsDisplayed().assertIsEnabled()
            val cut = rule.onNode(cutAction, useUnmergedTree = true).assertIsDisplayed().assertIsEnabled()
            rule.onNode(hasText("Copy") and hasAnyAncestor(copyAction), useUnmergedTree = true).assertIsDisplayed()
            rule.onNode(hasText("Cut") and hasAnyAncestor(cutAction), useUnmergedTree = true).assertIsDisplayed()
            val selectionPopup = isPopup() and hasAnyDescendant(copyAction) and hasAnyDescendant(cutAction)
            val popup = rule.onNode(selectionPopup, useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode().screenBounds()
            assertFitsWindow("Selection menu", popup, window)
            assertFitsWindow("Copy action", copy.fetchSemanticsNode().screenBounds(), popup)
            assertFitsWindow("Cut action", cut.fetchSemanticsNode().screenBounds(), popup)
            assertTrue("Selection menu must stay above the field", popup.bottom <= field.fetchSemanticsNode().screenBounds().top)
            cut.performClick()
            advanceLayout()
            field.assertTextEquals(text.removeRange(selection.min, selection.max))
            rule.onNode(selectionPopup, useUnmergedTree = true).assertDoesNotExist()
            rule.onNode(copyAction, useUnmergedTree = true).assertDoesNotExist()
            rule.onNode(cutAction, useUnmergedTree = true).assertDoesNotExist()
        } catch (failure: AssertionError) {
            val tree = rule.onAllNodes(isRoot(), useUnmergedTree = true).printToString(maxDepth = 20)
            throw AssertionError("${failure.message}\n$tree", failure)
        } finally {
            ComposeFoundationFlags.isNewContextMenuEnabled = previousContextMenu
            controller.close()
        }
    }

    @Test fun translationWaitsForVisibilityAndReusesCachedText() {
        val requests = java.util.concurrent.atomic.AtomicInteger()
        graph.td.offlineReply = { request ->
            if (request is TdApi.TranslateMessageText) {
                requests.incrementAndGet()
                TdApi.FormattedText("Translated", emptyArray())
            } else null
        }
        val translations = ChatTranslation().apply { mode = TranslationMode.Telegram }
        var visible by mutableStateOf(false)
        val message = UiMessage(1, 2, false, 1, "Original", emptyList(), TdApi.MessageText(), 0,
            pending = false, failed = false, edited = false, read = true, service = false,
            mediaFileId = 0, mediaThumb = null, mediaWidth = 0, mediaHeight = 0)
        show { androidx.compose.material3.Text(translations.display(message, graph, "ru", visible).text) }
        rule.mainClock.advanceTimeBy(500)
        assertEquals(0, requests.get())
        rule.runOnIdle { visible = true }
        rule.waitUntil(5000) { rule.onAllNodes(hasText("Translated")).fetchSemanticsNodes().isNotEmpty() }
        rule.runOnIdle { translations.mode = TranslationMode.Original }
        rule.onNode(hasText("Original")).assertIsDisplayed()
        rule.runOnIdle { translations.mode = TranslationMode.Telegram }
        rule.onNode(hasText("Translated")).assertIsDisplayed()
        assertEquals(1, requests.get())
    }

    @Test fun starDialogRestoresSenderPrivacyAndServerLimit() {
        rule.mainClock.autoAdvance = false
        val channel = TdApi.Chat().apply {
            id = -777
            title = "My Channel"
            type = TdApi.ChatTypeSupergroup(777, true)
            positions = emptyArray()
            permissions = TdApi.ChatPermissions()
            notificationSettings = TdApi.ChatNotificationSettings()
        }
        graph.td.emit(TdApi.UpdateNewChat(channel))
        val reactors = arrayOf(
            TdApi.PaidReactor(TdApi.MessageSenderUser(2), 100, true, false, false),
            TdApi.PaidReactor(TdApi.MessageSenderUser(3), 80, true, false, false),
            TdApi.PaidReactor(TdApi.MessageSenderChat(channel.id), 20, false, true, true),
        )
        graph.td.offlineReply = { request -> when (request) {
            is TdApi.GetMessageAvailableReactions -> TdApi.AvailableReactions(
                arrayOf(TdApi.AvailableReaction(TdApi.ReactionTypePaid(), false)), emptyArray(), emptyArray(), false, false, null)
            is TdApi.GetOption -> TdApi.OptionValueInteger(7191)
            is TdApi.GetMessage -> TdApi.Message().apply {
                interactionInfo = TdApi.MessageInteractionInfo().apply {
                    reactions = TdApi.MessageReactions().apply { paidReactors = reactors }
                }
            }
            is TdApi.GetChatAvailablePaidMessageReactionSenders -> TdApi.MessageSenders(1, arrayOf(TdApi.MessageSenderChat(channel.id)))
            else -> null
        } }
        var sent: Pair<Long, TdApi.PaidReactionType>? = null
        show { StarDialog(graph, channel.id, 42, {}, { count, type -> sent = count to type }) }
        rule.mainClock.advanceTimeBy(1000)
        rule.waitUntil(5000) { rule.onAllNodes(isToggleable() and isOff()).fetchSemanticsNodes().size == 1 }
        rule.onNode(isToggleable()).assertIsOff()
        rule.onNode(isToggleable()).performClick()
        rule.mainClock.advanceTimeBy(1000)
        rule.onNode(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo)).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(7191f) }
        rule.mainClock.advanceTimeBy(1000)
        rule.onNode(hasText("7211")).assertIsDisplayed()
        capture("star-channel-preview", isToggleable())
        rule.onNode(hasText("Send", substring = true) and hasClickAction()).performClick()
        assertEquals(7191L, sent?.first)
        assertEquals(channel.id, (sent?.second as TdApi.PaidReactionTypeChat).chatId)
    }

    @Test fun changingAiModelRefreshesTheTranslation() {
        val requests = java.util.concurrent.atomic.AtomicInteger()
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/chat/completions") { exchange ->
            val input = org.json.JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
            requests.incrementAndGet()
            val output = """{"choices":[{"message":{"content":"Translation ${input.getString("model")}"}}]}""".toByteArray()
            exchange.sendResponseHeaders(200, output.size.toLong())
            exchange.responseBody.use { it.write(output) }
        }
        server.start()
        try {
            graph.appearance.update { it.copy(aiProvider = "Fixture", aiProviders = "Fixture;http://127.0.0.1:${server.address.port}", aiModel = "first", aiApiKey = "test-only") }
            val translations = ChatTranslation().apply { mode = TranslationMode.AI }
            val message = UiMessage(1, 2, false, 1, "Original", emptyList(), TdApi.MessageText(), 0,
                pending = false, failed = false, edited = false, read = true, service = false,
                mediaFileId = 0, mediaThumb = null, mediaWidth = 0, mediaHeight = 0)
            show { androidx.compose.material3.Text(translations.display(message, graph, "ru", true).text) }
            rule.waitUntil(5000) { rule.onAllNodes(hasText("Translation first")).fetchSemanticsNodes().isNotEmpty() }
            graph.appearance.update { it.copy(aiModel = "second") }
            rule.waitUntil(5000) { rule.onAllNodes(hasText("Translation second")).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(2, requests.get())
        } finally {
            server.stop(0)
        }
    }

    @Test fun profileMoreMenuFitsTheWindowAndSetsAutoDelete() {
        rule.mainClock.autoAdvance = false
        fillDemoAndWait()
        val requests = CopyOnWriteArrayList<TdApi.SetChatMessageAutoDeleteTime>()
        graph.td.offlineReply = { request ->
            if (request is TdApi.SetChatMessageAutoDeleteTime) {
                requests += request
                TdApi.Ok()
            } else null
        }
        show { ProfileScreen(graph, 2, 2, Navigator(mutableListOf(ProfileKey(2, 2)))) }
        advanceLayout()
        val window = rule.onRoot().fetchSemanticsNode().screenBounds()
        rule.onNodeWithContentDescription("More").performClick()
        advanceLayout()
        val popup = rule.onNode(isPopup()).assertIsDisplayed().fetchSemanticsNode().screenBounds()
        assertFitsWindow("Profile menu", popup, window)
        val autoDelete = rule.onNode(hasText("Auto-Delete") and hasClickAction() and hasAnyAncestor(isPopup()))
        assertFitsWindow("Auto-Delete item", autoDelete.assertIsDisplayed().fetchSemanticsNode().screenBounds(), window)
        autoDelete.performClick()
        advanceLayout()
        rule.onNode(isPopup()).assertDoesNotExist()
        rule.onNode(hasText("Auto-Delete") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        listOf("Off", "1 day", "1 week", "1 month").forEach { label ->
            val option = rule.onNode(hasText(label) and hasClickAction() and hasAnyAncestor(isDialog()))
            assertFitsWindow(label, option.assertIsDisplayed().fetchSemanticsNode().screenBounds(), window)
        }
        rule.onNode(hasText("1 day") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        rule.waitUntil(5000) { requests.size == 1 }
        advanceLayout()
        assertEquals(2L, requests.single().chatId)
        assertEquals(86_400, requests.single().messageAutoDeleteTime)
        rule.onNode(isDialog()).assertDoesNotExist()
    }

    @Test fun memberTagEditorFitsTheWindowAndCancelKeepsTheTag() {
        rule.mainClock.autoAdvance = false
        fillDemoAndWait()
        val requests = CopyOnWriteArrayList<TdApi.SetChatMemberTag>()
        graph.td.offlineReply = { request ->
            if (request is TdApi.SetChatMemberTag) {
                requests += request
                TdApi.Ok()
            } else null
        }
        show { Box(Modifier.fillMaxSize()) { TagSheetHost() } }
        val window = rule.onRoot().fetchSemanticsNode().screenBounds()
        val request = TagRequest(2, 1, "Jetta", "Test group", MemberTag("Developer", TagKind.Member), true)
        rule.runOnIdle { TagSheets.current = request }
        advanceLayout()
        rule.onNode(hasText("Edit tag")).performClick()
        advanceLayout()
        val editorMatcher = hasSetTextAction() and hasText("Developer")
        val sheet = rule.onNode(isRoot() and hasAnyDescendant(editorMatcher), useUnmergedTree = true)
            .fetchSemanticsNode().screenBounds()
        assertFitsWindow("Tag sheet", sheet, window)
        val editor = rule.onNode(editorMatcher).assertIsDisplayed()
        assertFitsWindow("Tag editor", editor.fetchSemanticsNode().screenBounds(), sheet)
        val save = rule.onNode(hasText("Save tag") and hasClickAction()).assertIsDisplayed()
        assertFitsWindow("Save tag", save.fetchSemanticsNode().screenBounds(), sheet)
        val cancel = rule.onNode(hasText("Cancel") and hasClickAction()).assertIsDisplayed()
        assertFitsWindow("Cancel", cancel.fetchSemanticsNode().screenBounds(), sheet)
        editor.performTextReplacement("Changed tag")
        advanceLayout()
        rule.onNode(hasSetTextAction() and hasText("Changed tag")).assertIsDisplayed()
        cancel.performClick()
        advanceLayout()
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
        rule.onNode(hasText("Save tag")).assertDoesNotExist()
        rule.onNode(hasText("Edit tag") and hasClickAction()).assertIsDisplayed()
        rule.onNode(hasText("Developer", substring = true)).assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(request, TagSheets.current)
            assertTrue("Cancel must not save a tag", requests.isEmpty())
        }
        rule.onNode(hasText("Understood") and hasClickAction()).performClick()
        advanceLayout()
        rule.onNode(hasText("Edit tag")).assertDoesNotExist()
        rule.runOnIdle {
            assertNull(TagSheets.current)
            assertTrue("Dismiss must not save a tag", requests.isEmpty())
        }
    }

    @Test fun forumRowsKeepTheSameHeightWithUnreadBadges() {
        val chat = TdApi.Chat().apply {
            id = -883
            title = "Forum"
            type = TdApi.ChatTypeSupergroup(883, false)
            positions = emptyArray()
            permissions = TdApi.ChatPermissions()
            notificationSettings = TdApi.ChatNotificationSettings()
        }
        val topics = Array(3) { index -> TdApi.ForumTopic().apply {
            info = TdApi.ForumTopicInfo().apply {
                chatId = chat.id
                forumTopicId = index + 1
                name = "Topic ${index + 1}"
                icon = TdApi.ForumTopicIcon(0x6fb9f0, 0)
            }
            lastMessage = TdApi.Message().apply {
                id = index + 1L
                senderId = TdApi.MessageSenderChat(chat.id)
                date = 1800000000
                content = TdApi.MessageText(TdApi.FormattedText("Last message", emptyArray()), null, null)
            }
            unreadCount = if (index == 0) 5 else 0
            notificationSettings = TdApi.ChatNotificationSettings()
        } }
        graph.td.offlineReply = { request -> when (request) {
            is TdApi.GetForumTopics -> TdApi.ForumTopics(3, topics, 0, 0, 0)
            else -> null
        } }
        graph.td.emit(TdApi.UpdateNewChat(chat))
        show { ForumScreen(graph, chat.id, Navigator(mutableListOf())) }
        rule.waitUntil(5000) { rule.onAllNodes(hasText("Topic 3")).fetchSemanticsNodes().isNotEmpty() }
        val rows = (1..3).map { number ->
            rule.onNode(hasText("Topic $number") and hasClickAction()).fetchSemanticsNode().boundsInRoot
        }
        assertEquals(rows[0].height, rows[1].height, 2f)
        assertEquals(rows[1].height, rows[2].height, 2f)
        capture("forum-compact")
    }
}
