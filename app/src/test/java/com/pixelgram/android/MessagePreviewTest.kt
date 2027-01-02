package com.pixelgram.android

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import com.pixelgram.android.feature.chat.SwipeToReply
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.pixelgram.android.feature.chat.GifView
import com.pixelgram.android.feature.chat.asInputReply
import android.graphics.Bitmap
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.feature.chat.MessageBubble
import com.pixelgram.android.feature.chat.MessageBotExtras
import com.pixelgram.android.feature.chat.toUi
import com.pixelgram.android.feature.chat.ReactionUi
import com.pixelgram.android.feature.chat.UiMessage
import com.pixelgram.android.nav.AppNavigation
import com.pixelgram.android.nav.MainKey
import com.pixelgram.android.nav.PixelSettingsKey
import com.pixelgram.android.settings.AppearanceStore
import com.pixelgram.android.ui.theme.AppFonts
import com.pixelgram.android.ui.theme.PixelTheme
import com.pixelgram.android.util.messageTime
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "ru-w412dp-h915dp-xhdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MessagePreviewTest {
    @get:Rule val rule = createComposeRule()
    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    private fun capture(name: String) {
        val dir = File(System.getProperty("screens.dir") ?: "build/screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun botPhotoAppearsBetweenReplyAndCaptionAboveInlineButtons() {
        val graph = AppGraph(context, offline = true)
        val file = File(context.cacheDir, "bot-photo.png")
        val bitmap = Bitmap.createBitmap(160, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.GREEN) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val photo = TdApi.Photo(false, null, arrayOf(
            TdApi.PhotoSize("m", TdApi.File().apply { id = 51 }, 160, 200, intArrayOf()),
            TdApi.PhotoSize("x", TdApi.File(), 800, 1000, intArrayOf()),
        ))
        val caption = "You received a card"
        val button = TdApi.InlineKeyboardButton("Bonus", 0, null, TdApi.InlineKeyboardButtonTypeUrl("https://example.org"))
        val source = TdApi.Message().apply {
            id = 21
            chatId = 500
            senderId = TdApi.MessageSenderUser(42)
            content = TdApi.MessagePhoto(photo, null, TdApi.FormattedText(caption, emptyArray()), false, false, false)
            replyMarkup = TdApi.ReplyMarkupInlineKeyboard(arrayOf(arrayOf(button)), false)
        }
        val message = mutableStateOf(source.toUi(0))
        rule.setContent {
            PixelTheme(graph.appearance.state.value.copy(dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    val post = message.value
                    MessageBubble(message = post, joinsAbove = false, joinsBelow = false, files = mapOf(51 to file.path),
                        onNeedFile = {}, onOpenPhoto = { _, _ -> }, reply = post.copy(id = 20, text = "Request"), replySender = "Sam",
                        extras = { MessageBotExtras(post, post.chatId, false, embedded = true, onOpenUrl = {}, onComments = {}) })
                }
            }
        }
        fun checkLayout() {
            val image = rule.onNodeWithContentDescription(context.getString(R.string.preview_photo), useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            fun bounds(text: String) = rule.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue(image.height > 0 && image.top >= bounds("Request").bottom)
            assertTrue(image.bottom <= bounds(caption).top)
            assertTrue(bounds(caption).bottom <= bounds("Bonus").top)
            rule.waitUntil(timeoutMillis = 5000) {
                val frame = rule.onRoot().captureToImage().asAndroidBitmap()
                val pixel = frame.getPixel(image.center.x.toInt(), image.center.y.toInt())
                android.graphics.Color.green(pixel) > 240 && android.graphics.Color.red(pixel) < 15
            }
        }
        checkLayout()
        rule.runOnIdle {
            val block = TdApi.PageBlockPhoto(photo, TdApi.PageBlockCaption(TdApi.RichTextPlain(caption), null), "", false)
            source.content = TdApi.MessageRichMessage(TdApi.RichMessage(arrayOf(block), false, true))
            message.value = source.toUi(0)
        }
        checkLayout()
        capture("bot-photo-inline")
    }

    private fun portraitGif() = TdApi.Animation().apply {
        width = 4
        height = 5
        animation = TdApi.File().apply {
            id = 111
            local = TdApi.LocalFile().apply { path = "" }
        }
    }

    @Test fun wideChannelGifUsesAvailableWidth() {
        val wide = mutableStateOf(true)
        val animation = portraitGif()
        rule.setContent {
            Box(Modifier.width(380.dp)) {
                Box(Modifier.testTag("media")) { GifView(animation, emptyMap(), {}, wide.value) }
            }
        }
        rule.onNodeWithTag("media").assertWidthIsEqualTo(380.dp).assertHeightIsEqualTo(474.dp)
        rule.runOnIdle { wide.value = false }
        rule.onNodeWithTag("media").assertWidthIsEqualTo(304.dp)
    }

    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    @Config(shadows = [SelectionMagnifier::class])
    @Test fun selectedCaptionOffersCopyAndQuotesOnlyTheWord() {
        val graph = AppGraph(context, offline = true)
        val content = TdApi.MessageAnimation().apply {
            caption = TdApi.FormattedText("Это остатки тут", emptyArray())
            animation = portraitGif()
        }
        val post = UiMessage(1, 42, false, 3600, content.caption.text, emptyList(), content, 0,
            pending = false, failed = false, edited = false, read = true, service = false,
            mediaFileId = 0, mediaThumb = null, mediaWidth = 0, mediaHeight = 0)
        val selected = mutableStateOf(false)
        var quote = ""
        val original = androidx.compose.foundation.ComposeFoundationFlags.isNewContextMenuEnabled
        try {
            androidx.compose.foundation.ComposeFoundationFlags.isNewContextMenuEnabled = false
            rule.setContent {
                PixelTheme(graph.appearance.state.value) {
                    CompositionLocalProvider(LocalGraph provides graph) {
                        LazyColumn(Modifier.height(170.dp), reverseLayout = true) {
                            item {
                                SwipeToReply(onReply = {}) {
                                    MessageBubble(message = post, joinsAbove = false, joinsBelow = false, files = emptyMap(),
                                        onNeedFile = {}, onOpenPhoto = { _, _ -> }, channelPost = true,
                                        selected = selected.value, selecting = selected.value, inlineSelection = selected.value,
                                        onLongPress = { selected.value = !selected.value }, onTap = { _, _ -> selected.value = false },
                                        reply = null, replySender = null, quoteLimit = 1024, onQuote = { a, b -> quote = post.text.substring(a, b) })
                                }
                            }
                        }
                    }
                }
            }
            val caption = rule.onNodeWithText(post.text, useUnmergedTree = true)
            caption.performTouchInput { longClick(center) }
            rule.runOnIdle { assertTrue(selected.value) }
            caption.performTouchInput { longClick(center) }
            rule.onNodeWithText(context.getString(R.string.action_copy)).assertIsDisplayed()
            rule.onNodeWithText(context.getString(R.string.quote_selection)).assertIsDisplayed().performClick()
            rule.runOnIdle { assertEquals("остатки", quote) }
        } finally {
            androidx.compose.foundation.ComposeFoundationFlags.isNewContextMenuEnabled = original
        }
    }

    @Test fun boldWordsStandOutInIncomingAndOutgoingMessages() {
        val graph = AppGraph(context, offline = true)
        val outgoing = mutableStateOf(false)
        val word = "Пример"
        val body = "$word $word"
        val bold = TdApi.TextEntity(word.length + 1, word.length, TdApi.TextEntityTypeBold())
        val content = TdApi.MessageText().apply { text = TdApi.FormattedText(body, arrayOf(bold)) }
        val post = UiMessage(1, 42, false, 3600, body, listOf(bold), content, 0,
            pending = false, failed = false, edited = false, read = true, service = false,
            mediaFileId = 0, mediaThumb = null, mediaWidth = 0, mediaHeight = 0)
        rule.setContent {
            PixelTheme(graph.appearance.state.value) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    MessageBubble(message = post.copy(outgoing = outgoing.value), joinsAbove = false, joinsBelow = false,
                        files = emptyMap(), onNeedFile = {}, onOpenPhoto = { _, _ -> }, reply = null, replySender = null)
                }
            }
        }
        for (sent in listOf(false, true)) {
            rule.runOnIdle { outgoing.value = sent }
            val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            rule.onNodeWithText(body, useUnmergedTree = true)
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            val image = rule.onNodeWithText(body, useUnmergedTree = true).captureToImage().asAndroidBitmap()
            val background = android.graphics.Color.green(image.getPixel(0, 0))
            fun ink(offset: Int): Int {
                val left = layout.getBoundingBox(offset).left.toInt()
                val right = layout.getBoundingBox(offset + word.lastIndex).right.toInt().coerceAtMost(image.width)
                return (left until right).sumOf { x ->
                    (0 until image.height).count { y ->
                        kotlin.math.abs(android.graphics.Color.green(image.getPixel(x, y)) - background) > 80
                    }
                }
            }
            capture("bold-message-$sent")
            assertTrue(ink(bold.offset) > ink(0) * 1.15f)
        }
    }

    @Test fun externalReplyKeepsChannelAndQuotePosition() {
        val quote = TdApi.InputTextQuote(TdApi.FormattedText("post", emptyArray()), emptyArray(), 6)
        val post = UiMessage(123L, 42, false, 3600, "Short post", emptyList(), TdApi.MessageText(), 0,
            pending = false, failed = false, edited = false, read = true, service = false,
            mediaFileId = 0, mediaThumb = null, mediaWidth = 0, mediaHeight = 0, selectedQuote = quote)
        assertTrue(post.asInputReply() is TdApi.InputMessageReplyToMessage)
        val reply = post.copy(replySourceChatId = -10042L).asInputReply() as TdApi.InputMessageReplyToExternalMessage
        assertEquals(-10042L, reply.chatId)
        assertEquals(123L, reply.messageId)
        assertSame(quote, reply.quote)
    }

    @Test fun wideChannelPostKeepsViewsAndTimeAtTheTrailingEdge() {
        val graph = AppGraph(context, offline = true)
        val post = UiMessage(1, 42, false, 3600, "Short post", emptyList(), TdApi.MessageText(), 0,
            pending = false, failed = false, edited = false, read = true, service = false,
            mediaFileId = 0, mediaThumb = null, mediaWidth = 0, mediaHeight = 0, views = 7)
        val wide = mutableStateOf(true)
        val channel = mutableStateOf(true)
        rule.setContent {
            PixelTheme(graph.appearance.state.value.copy(dynamicColor = false, wideChannelPosts = wide.value, messageSeconds = true)) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    Surface {
                        MessageBubble(message = post, joinsAbove = false, joinsBelow = false, files = emptyMap(),
                            onNeedFile = {}, onOpenPhoto = { _, _ -> }, reply = post.copy(id = 2, text = "Photo"),
                            replySender = "Channel", channelPost = channel.value)
                    }
                }
            }
        }
        fun timeEdge() = rule.onNodeWithText(messageTime(post.date, true), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.right
        val width = rule.onRoot().fetchSemanticsNode().boundsInRoot.width
        assertTrue(timeEdge() > width * 0.9f)
        capture("wide-channel-reply")
        rule.runOnIdle { wide.value = false }
        assertTrue(timeEdge() < width * 0.85f)
        rule.runOnIdle { wide.value = true; channel.value = false }
        assertTrue(timeEdge() < width * 0.85f)
    }

    @Test fun serverCaptionPositionIsIndependentOfLinkPreviewPreference() {
        val graph = AppGraph(context, offline = true)
        val photo = UiMessage(1, 42, true, 3600, "У озера", emptyList(), TdApi.MessagePhoto(), 0,
            pending = false, failed = false, edited = false, read = true, service = false,
            mediaFileId = 1, mediaThumb = null, mediaWidth = 600, mediaHeight = 400)
        val album = photo.copy(parts = listOf(photo, photo.copy(id = 2, mediaFileId = 2)), reactions = listOf(ReactionUi("👍", 2, false)))
        val link = photo.copy(outgoing = false, text = "Смотрите, что нашёл", mediaFileId = 0, content = TdApi.MessageText().apply {
            linkPreview = TdApi.LinkPreview().apply {
                url = "https://example.org"
                siteName = "example.org"
                title = "Горные озёра"
                description = TdApi.FormattedText("Маршрут выходного дня", emptyArray())
                type = TdApi.LinkPreviewTypeArticle()
            }
        })
        val current = mutableStateOf(link)
        val above = mutableStateOf(false)
        rule.setContent {
            PixelTheme(graph.appearance.state.value.copy(dynamicColor = false, previewsAboveText = above.value, photoCarousel = false)) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    Surface {
                        MessageBubble(message = current.value, joinsAbove = false, joinsBelow = false, files = emptyMap(),
                            onNeedFile = {}, onOpenPhoto = { _, _ -> }, reply = null, replySender = null)
                    }
                }
            }
        }
        val images = rule.onAllNodesWithContentDescription(context.getString(R.string.preview_photo), useUnmergedTree = true)
        val time = rule.onNodeWithText(messageTime(photo.date), useUnmergedTree = true)
        val topCaption = TdApi.MessagePhoto().apply { showCaptionAboveMedia = true }
        for (message in listOf(link, photo, album, photo.copy(content = topCaption), album.copy(content = topCaption))) {
            for (first in listOf(false, true)) {
                rule.runOnIdle {
                    current.value = message
                    above.value = first
                }
                val caption = rule.onNodeWithText(message.text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                val preview = if (message === link) rule.onNodeWithText("Горные озёра", useUnmergedTree = true) else {
                    images.assertCountEquals(if (message.parts.isNotEmpty()) 2 else 1)
                    images[0]
                }
                val bounds = preview.fetchSemanticsNode().boundsInRoot
                val mediaFirst = if (message === link) first else message.content !== topCaption
                assertTrue(if (mediaFirst) bounds.bottom <= caption.top else caption.bottom <= bounds.top)
                val clock = time.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                assertTrue(clock.top >= maxOf(bounds.top, caption.top))
                if (message.parts.isNotEmpty()) assertTrue(clock.top >= maxOf(bounds.bottom, caption.bottom))
                if (message === link) capture(if (first) "preview-above" else "preview-below")
            }
        }
        rule.runOnIdle { current.value = photo.copy(text = "") }
        rule.mainClock.advanceTimeBy(500)
        capture("photo-no-caption")
        val image = images[0].fetchSemanticsNode().boundsInRoot
        val clock = time.fetchSemanticsNode().boundsInRoot
        assertTrue("photo=$image time=$clock", image.contains(clock.center))
        assertTrue(rule.onRoot().fetchSemanticsNode().boundsInRoot.bottom - image.bottom <= 10f)
    }

    @Config(shadows = [SelectionMagnifier::class])
    @Test fun secondHoldSelectsTextInsideSelectedBubble() {
        val graph = AppGraph(context, offline = true)
        val message = UiMessage(1, 42, false, 3600, "Выделить только слово", emptyList(), TdApi.MessageText(), 0,
            pending = false, failed = false, edited = false, read = true, service = false,
            mediaFileId = 0, mediaThumb = null, mediaWidth = 0, mediaHeight = 0)
        val selected = mutableStateOf(false)
        var holds = 0
        rule.setContent {
            PixelTheme(graph.appearance.state.value.copy(dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    Surface {
                        MessageBubble(message = message, joinsAbove = false, joinsBelow = false, files = emptyMap(),
                            onNeedFile = {}, onOpenPhoto = { _, _ -> }, reply = null, replySender = null,
                            selected = selected.value, selecting = selected.value, inlineSelection = selected.value,
                            onLongPress = { holds++; selected.value = true }, onTap = { _, _ -> selected.value = false })
                    }
                }
            }
        }
        val text = rule.onNodeWithText(message.text, useUnmergedTree = true)
        text.performTouchInput { longClick() }
        rule.runOnIdle { assertTrue(selected.value) }
        rule.onAllNodes(isPopup()).assertCountEquals(0)
        text.performTouchInput { longClick() }
        rule.runOnIdle { assertEquals(1, holds); assertTrue(selected.value) }
        rule.onAllNodes(isPopup()).assertCountEquals(2)
        text.performTouchInput { click() }
        rule.runOnIdle { assertFalse(selected.value) }
    }

    @Test fun messageReactionsStayCompactAndRespondToTaps() {
        val graph = AppGraph(context, offline = true)
        val message = UiMessage(1, 42, false, 3600, "Сообщение с реакцией", emptyList(), TdApi.MessageText(), 0,
            pending = false, failed = false, edited = false, read = true, service = false,
            mediaFileId = 0, mediaThumb = null, mediaWidth = 0, mediaHeight = 0,
            reactions = listOf(ReactionUi("👍", 2, false)))
        var tapped: String? = null
        var pixelsPerDp = 0f
        rule.setContent {
            pixelsPerDp = androidx.compose.ui.platform.LocalDensity.current.density
            PixelTheme(graph.appearance.state.value.copy(dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    Surface {
                        MessageBubble(message = message, joinsAbove = false, joinsBelow = false, files = emptyMap(),
                            onNeedFile = {}, onOpenPhoto = { _, _ -> }, reply = null, replySender = null,
                            onReact = { tapped = it })
                    }
                }
            }
        }
        rule.waitForIdle()
        val reaction = rule.onNode(isToggleable()).assertIsDisplayed()
        val bounds = reaction.fetchSemanticsNode().boundsInRoot
        assertTrue("Reaction must fit within 32 dp: $bounds", bounds.height <= 32f * pixelsPerDp)
        val caption = rule.onNodeWithText(message.text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val clock = rule.onNodeWithText(messageTime(message.date), useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.top >= caption.bottom)
        assertTrue("Reaction and time must share a row", clock.center.y in bounds.top..bounds.bottom)
        reaction.performClick()
        assertEquals("👍", tapped)
        capture("compact-reactions")
    }

    @Test fun stickerReplyKeepsAspectAndTimeInsideImage() {
        val graph = AppGraph(context, offline = true)
        val radius = mutableStateOf(0)
        val outgoing = mutableStateOf(false)
        val image = File(context.cacheDir, "wide.png")
        val bitmap = Bitmap.createBitmap(512, 256, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLUE) }
        image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val sticker = TdApi.Sticker().apply {
            width = 512
            height = 256
            emoji = "wide"
            format = TdApi.StickerFormatWebp()
            sticker = TdApi.File().apply { id = 5 }
        }
        val message = UiMessage(5, 42, false, 3600, "", emptyList(), TdApi.MessageSticker().apply { this.sticker = sticker }, 0,
            pending = false, failed = false, edited = false, read = true, service = false,
            mediaFileId = 5, mediaThumb = null, mediaWidth = 512, mediaHeight = 256)
        val reply = message.copy(id = 4, content = TdApi.MessageText(), text = "Длинная цитата из сообщения собеседника", mediaFileId = 0)
        rule.setContent {
            PixelTheme(graph.appearance.state.value.copy(dynamicColor = false, stickerRadius = radius.value)) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    Surface {
                        MessageBubble(message = message.copy(outgoing = outgoing.value), joinsAbove = false, joinsBelow = false, files = mapOf(5 to image.path),
                            onNeedFile = {}, onOpenPhoto = { _, _ -> }, reply = reply, replySender = "Саша")
                    }
                }
            }
        }
        val picture = rule.onNodeWithContentDescription("wide", useUnmergedTree = true)
        fun isBlue(x: Int, y: Int): Boolean {
            val pixel = picture.captureToImage().asAndroidBitmap().getPixel(x, y)
            return android.graphics.Color.blue(pixel) > 200 && android.graphics.Color.red(pixel) < 50
        }
        rule.waitUntil(5000) { isBlue(180, 90) }
        for (r in listOf(0, 16, 48)) {
            rule.runOnIdle {
                radius.value = r
                outgoing.value = r == 16
            }
            val bounds = picture.fetchSemanticsNode().boundsInRoot
            assertEquals(r == 0, isBlue(3, 3))
            assertEquals(r < 48, isBlue(17, 17))
            val clock = rule.onNodeWithText(messageTime(message.date), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertEquals(2f, bounds.width / bounds.height, 0.01f)
            assertTrue(bounds.contains(clock.center))
            val quote = rule.onNodeWithText("Саша").fetchSemanticsNode().boundsInRoot
            assertTrue(quote.bottom <= bounds.top)
            assertEquals(bounds.left, quote.left, 1f)
            assertEquals(bounds.right, quote.right, 1f)
            capture("sticker-$r")
        }
    }

    @Test fun appearanceLinkShowsPhonePrivacy() = checkSettingsLink(R.string.pixel_hide_phone)

    @Test fun chatsLinkShowsRateSuggestions() = checkSettingsLink(R.string.inline_rates)

    private fun checkSettingsLink(id: Int) {
        val graph = AppGraph(context, offline = true)
        val title = context.getString(id)
        val links = com.pixelgram.android.nav.SettingsLinks
        try {
            val target = requireNotNull(links.resolve(context, requireNotNull(links.forTitle(context, title))))
            rule.setContent {
                PixelTheme(graph.appearance.state.value) {
                    CompositionLocalProvider(LocalGraph provides graph) { AppNavigation(graph, listOf(MainKey, target)) }
                }
            }
            rule.onNodeWithText(title).assertIsDisplayed()
        } finally {
            links.highlight = null
        }
    }

    @Test fun cursorLinkOpensSectionAndExpandsVertically() {
        val graph = AppGraph(context, offline = true)
        val title = context.getString(R.string.cursor_animated)
        val links = com.pixelgram.android.nav.SettingsLinks
        val target = requireNotNull(links.resolve(context, requireNotNull(links.forTitle(context, title))))
        try {
            rule.setContent {
                PixelTheme(graph.appearance.state.collectAsState().value.copy(dynamicColor = false)) {
                    CompositionLocalProvider(LocalGraph provides graph) { AppNavigation(graph, listOf(MainKey, target)) }
                }
            }
            val toggle = rule.onNodeWithText(title).assertIsDisplayed()
            val style = rule.onNodeWithText(context.getString(R.string.cursor_style))
            val left = style.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.left
            toggle.performClick()
            rule.waitUntil(5000) { !graph.appearance.state.value.liquidCursor }
            style.assertDoesNotExist()
            rule.mainClock.autoAdvance = false
            toggle.performClick()
            rule.waitUntil(5000) { graph.appearance.state.value.liquidCursor }
            rule.mainClock.advanceTimeBy(112)
            assertEquals(left, style.fetchSemanticsNode().boundsInRoot.left, 1f)
            capture("cursor-expanding")
            rule.mainClock.advanceTimeBy(650)
            assertEquals(left, style.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.left, 1f)
        } finally {
            links.highlight = null
        }
    }

    @Test fun fontScreenSelectsSystemAndUndoesChange() {
        val graph = AppGraph(context, offline = true)
        val original = graph.appearance.state.value.appFont
        rule.setContent {
            PixelTheme(graph.appearance.state.collectAsState().value.copy(dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    AppNavigation(graph, listOf(MainKey, PixelSettingsKey("appearance")))
                }
            }
        }
        fun item(id: Int) = rule.onNodeWithText(context.getString(id))
        item(R.string.font_title).performClick()
        item(R.string.font_builtin).assertIsDisplayed()
        rule.onNodeWithText("pixelgram.jettax.xyz", substring = true).assertIsDisplayed()
        capture("font-page")
        item(R.string.font_system).performClick()
        rule.waitUntil(5000) { graph.appearance.state.value.appFont == "system" }
        item(R.string.font_undo).performClick()
        rule.waitUntil(5000) { graph.appearance.state.value.appFont == original }
        item(R.string.font_add).performScrollTo().performClick()
        item(R.string.font_custom).assertIsDisplayed()
        item(R.string.font_google).assertIsDisplayed()
    }

    @Test fun holidayPickerOnlyChangesDrawerIcons() {
        val graph = AppGraph(context, offline = true)
        rule.setContent {
            PixelTheme(graph.appearance.state.collectAsState().value.copy(dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    AppNavigation(graph, listOf(MainKey, PixelSettingsKey("packs")))
                }
            }
        }
        fun item(id: Int) = rule.onNodeWithText(context.getString(id))
        val pm = context.packageManager
        val aliases = listOf("LauncherDefault", "LauncherDynamic") + com.pixelgram.android.settings.LauncherIcon.entries.map { it.alias }
        fun launcherStates() = aliases.map { pm.getComponentEnabledSetting(android.content.ComponentName(context, "com.pixelgram.android.$it")) }
        val original = launcherStates()
        for (mode in com.pixelgram.android.settings.Holiday.entries.reversed()) {
            item(R.string.holiday_title).performClick()
            item(mode.label).performClick()
            rule.waitUntil(5000) { graph.appearance.state.value.drawerHoliday == mode }
            rule.waitForIdle()
            assertEquals(original, launcherStates())
            if (mode == com.pixelgram.android.settings.Holiday.NewYear) capture("seasonal-packs")
        }
    }

    @Test fun launcherRecoveryKeepsOneActiveAliasAndRepairsMissingOrDuplicateAliases() {
        val pm = context.packageManager
        val aliases = listOf("LauncherDefault", "LauncherDynamic") + com.pixelgram.android.settings.LauncherIcon.entries.map { it.alias }
        fun component(alias: String) = android.content.ComponentName(context, "com.pixelgram.android.$alias")
        fun set(alias: String, state: Int) = pm.setComponentEnabledSetting(component(alias), state, android.content.pm.PackageManager.DONT_KILL_APP)
        val receiver = com.pixelgram.android.settings.RestoreLauncherReceiver()
        val graph = AppGraph(context, offline = true)
        graph.appearance.update { it.copy(customIcon = com.pixelgram.android.settings.LauncherIcon.Google) }
        rule.waitUntil(5000) { pm.getComponentEnabledSetting(component("LauncherGoogle")) == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED }
        fun restore() = kotlinx.coroutines.runBlocking { receiver.restoreIfMissing(context, graph.appearance) }
        aliases.forEach { set(it, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED) }
        restore()
        assertEquals(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, pm.getComponentEnabledSetting(component("LauncherGoogle")))
        set("LauncherGoogle", android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
        set("LauncherDynamic", android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
        set("LauncherDefault", android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
        restore()
        assertEquals(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED, pm.getComponentEnabledSetting(component("LauncherGoogle")))
        set("LauncherDefault", android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
        restore()
        assertEquals(listOf("LauncherGoogle"), aliases.filter { pm.getComponentEnabledSetting(component(it)) == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED })
        assertEquals(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED, pm.getComponentEnabledSetting(component("LauncherDefault")))
    }

    @Test fun emojiFallbackDoesNotReplaceSystemNumbersAndSpaces() {
        val fixture = File(context.cacheDir, "fallback.ttf")
        context.resources.openRawResource(R.font.google_sans_bold).use { input ->
            fixture.outputStream().use { input.copyTo(it) }
        }
        val paint = android.graphics.Paint().apply { textSize = 48f }
        val text = "15 3 0123456789 12:34"
        val expected = paint.measureText(text)
        paint.typeface = android.graphics.Typeface.createFromFile(fixture)
        assertTrue(kotlin.math.abs(expected - paint.measureText(text)) > 0.1f)
        paint.typeface = requireNotNull(AppFonts.build(context, AppFonts.SystemKey, fixture))
        assertEquals(expected, paint.measureText(text), 0.1f)
    }

    @Test fun profileSeekBarUsesTheProvidedTrackColors() {
        rule.setContent {
            com.pixelgram.android.feature.player.WavySeekBar(
                fraction = .5f,
                onSeek = {},
                modifier = Modifier.width(240.dp).testTag("track"),
                playing = false,
                activeColor = androidx.compose.ui.graphics.Color.Red,
                inactiveColor = androidx.compose.ui.graphics.Color.Blue,
            )
        }
        val bitmap = rule.onNodeWithTag("track").captureToImage().asAndroidBitmap()
        assertEquals(android.graphics.Color.RED, bitmap.getPixel(bitmap.width / 4, bitmap.height / 2))
        assertEquals(android.graphics.Color.RED, bitmap.getPixel(bitmap.width / 2, bitmap.height / 2))
        assertEquals(android.graphics.Color.BLUE, bitmap.getPixel(3 * bitmap.width / 4, bitmap.height / 2))
    }

    @Test fun seasonalDrawerKeepsActions() {
        val graph = AppGraph(context, offline = true)
        var picked: com.pixelgram.android.settings.DrawerEntry? = null
        graph.appearance.update { it.copy(drawerHoliday = com.pixelgram.android.settings.Holiday.NewYear) }
        rule.waitUntil(5000) { graph.appearance.state.value.drawerHoliday == com.pixelgram.android.settings.Holiday.NewYear }
        rule.setContent {
            PixelTheme(graph.appearance.state.collectAsState().value.copy(dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    com.pixelgram.android.feature.main.DrawerContent(graph, true) { picked = it }
                }
            }
        }
        capture("new-year-drawer")
        rule.onNodeWithText(context.getString(R.string.new_group)).performClick()
        rule.runOnIdle { assertEquals(com.pixelgram.android.settings.DrawerEntry.NewGroup, picked) }
    }

    @Test fun appearanceToolsFollowChatFolders() {
        val graph = AppGraph(context, offline = true)
        rule.setContent {
            PixelTheme(graph.appearance.state.collectAsState().value.copy(dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    AppNavigation(graph, listOf(MainKey, PixelSettingsKey("appearance")))
                }
            }
        }
        fun item(id: Int) = rule.onNodeWithText(context.getString(id))
        val labels = listOf(R.string.pixel_folder_title, R.string.pixel_hide_all, R.string.pixel_app_icon, R.string.pixel_icon_pack, R.string.font_title)
        val positions = labels.map { item(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top }
        assertTrue(positions.zipWithNext().all { (first, second) -> first < second })
        capture("appearance-order")
        item(R.string.pixel_hide_all).performClick()
        rule.waitUntil(5000) { graph.appearance.state.value.hideAllChats }
        item(R.string.folder_all).assertDoesNotExist()
    }

    @Test fun fontFamilyImportIsAtomic() {
        val library = com.pixelgram.android.ui.theme.FontLibrary
        fun font(name: String, resource: Int): android.net.Uri {
            val file = File(context.cacheDir, name)
            context.resources.openRawResource(resource).use { input -> file.outputStream().use { input.copyTo(it) } }
            return android.net.Uri.fromFile(file)
        }
        val regular = font("Sample-Regular.ttf", R.font.google_sans_regular)
        val bold = font("Sample-Bold.ttf", R.font.google_sans_bold)
        val id = library.importFiles(context, listOf(regular, bold))
        assertEquals("Sample", library.label(context, id))
        assertEquals(2, library.files(context, id).size)
        val invalid = File(context.cacheDir, "Sample-invalid.ttf").apply { writeText("invalid") }
        assertTrue(runCatching { library.importFiles(context, listOf(regular, android.net.Uri.fromFile(invalid))) }.isFailure)
        assertEquals(listOf(id), library.installed(context))
        library.remove(context, id)
        assertTrue(library.installed(context).isEmpty())
    }

    @Test fun pixelSettingsOpensWithOneTapFromSettings() = openPixelSettings(false)

    @Test fun pixelSettingsOpensWithOneTapWhileSettling() = openPixelSettings(true)

    @Test fun pixelSettingsOpensWithOneTapButNotASwipe() = openPixelSettings(true, swipe = true)

    private fun openPixelSettings(scroll: Boolean, swipe: Boolean = false) {
        val graph = AppGraph(context, offline = true)
        rule.setContent {
            PixelTheme(graph.appearance.state.value.copy(dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    AppNavigation(graph, listOf(MainKey, com.pixelgram.android.nav.SettingsKey))
                }
            }
        }
        rule.waitForIdle()
        if (scroll) {
            rule.mainClock.autoAdvance = false
            rule.onRoot().performTouchInput {
                swipe(percentOffset(.5f, .8f), percentOffset(.5f, .71f), 110)
            }
            rule.mainClock.advanceTimeBy(32)
        }
        val row = rule.onNodeWithText(context.getString(R.string.pixel_settings))
        row.performTouchInput {
            if (swipe) swipe(center, center + androidx.compose.ui.geometry.Offset(0f, 140f), 120) else click()
        }
        rule.mainClock.autoAdvance = true
        rule.mainClock.advanceTimeBy(800)
        if (swipe) row.assertExists()
        else rule.onNodeWithText(context.getString(R.string.pixel_appearance)).assertIsDisplayed()
    }

    @Test fun swipeShowsPreviousSettingsAndCanCancelOrFinish() {
        val graph = AppGraph(context, offline = true)
        rule.setContent {
            PixelTheme(graph.appearance.state.value.copy(dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph) { AppNavigation(graph, listOf(MainKey, PixelSettingsKey())) }
            }
        }
        fun item(id: Int) = rule.onNodeWithText(context.getString(id))
        item(R.string.pixel_appearance).performClick()
        item(R.string.font_title).assertIsDisplayed()
        rule.mainClock.autoAdvance = false
        fun drag() {
            rule.onRoot().performTouchInput {
                down(percentOffset(0.1f, 0.45f))
                moveTo(percentOffset(0.22f, 0.45f), 80)
                moveTo(percentOffset(0.65f, 0.45f), 160)
            }
            rule.mainClock.advanceTimeBy(180)
            item(R.string.pixel_chats_sub).assertIsDisplayed()
            item(R.string.font_title).assertIsDisplayed()
        }
        drag()
        capture("settings-swipe")
        rule.onRoot().performTouchInput { moveTo(percentOffset(0.16f, 0.45f), 250); up() }
        rule.mainClock.advanceTimeBy(1000)
        item(R.string.font_title).assertIsDisplayed()
        item(R.string.pixel_chats_sub).assertDoesNotExist()
        drag()
        rule.onRoot().performTouchInput { up() }
        rule.mainClock.advanceTimeBy(1000)
        item(R.string.pixel_chats_sub).assertIsDisplayed()
        item(R.string.font_title).assertDoesNotExist()
    }

    @Test fun appearanceOpensWithStableRowsAndChatsSavesPreviewOrder() {
        val graph = AppGraph(context, offline = true)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            PixelTheme(graph.appearance.state.collectAsState().value.copy(dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph) { AppNavigation(graph, listOf(MainKey, PixelSettingsKey())) }
            }
        }
        fun item(id: Int) = rule.onNodeWithText(context.getString(id))
        rule.mainClock.advanceTimeBy(600)
        item(R.string.pixel_appearance).performClick()
        rule.mainClock.advanceTimeBy(48)
        val fonts = item(R.string.font_title).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        capture("appearance-opening")
        rule.mainClock.advanceTimeBy(650)
        assertEquals(fonts.top, item(R.string.font_title).fetchSemanticsNode().boundsInRoot.top, 1f)
        capture("appearance-open")
        rule.mainClock.autoAdvance = true
        val list = rule.onNode(hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        list.performScrollToNode(hasText(context.getString(R.string.pixel_hide_phone)))
        item(R.string.pixel_hide_phone).assertIsDisplayed()
        rule.onNodeWithContentDescription(context.getString(R.string.action_back)).performClick()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        item(R.string.pixel_chats).performClick()
        rule.mainClock.advanceTimeBy(48)
        val bubbles = item(R.string.pixel_bubbles).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        rule.mainClock.advanceTimeBy(650)
        assertEquals(bubbles.top, item(R.string.pixel_bubbles).fetchSemanticsNode().boundsInRoot.top, 1f)
        capture("chats-settings")
        rule.mainClock.autoAdvance = true
        list.performScrollToNode(hasText(context.getString(R.string.pixel_previews_above)))
        item(R.string.pixel_previews_above).performScrollTo().assertIsOff().performClick()
        rule.waitUntil(5000) { graph.appearance.state.value.previewsAboveText }
        val restored = AppearanceStore(context, graph.scope)
        rule.waitUntil(5000) { restored.state.value.previewsAboveText }
        capture("previews-switch")
        item(R.string.pixel_previews_above).assertIsOn().performClick()
        rule.waitUntil(5000) { !restored.state.value.previewsAboveText }
    }
}

@org.robolectric.annotation.Implements(android.widget.Magnifier::class)
class SelectionMagnifier {
    @org.robolectric.annotation.Implementation
    fun show(x: Float, y: Float) = Unit

    @org.robolectric.annotation.Implementation
    fun show(x: Float, y: Float, centerX: Float, centerY: Float) = Unit

    @org.robolectric.annotation.Implementation
    fun dismiss() = Unit
}
