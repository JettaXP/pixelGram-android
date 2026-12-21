package com.pixelgram.android

import android.app.Application
import android.content.ClipboardManager
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.feature.chat.ChatController
import com.pixelgram.android.feature.chat.Composer
import com.pixelgram.android.feature.chat.MessageBubble
import com.pixelgram.android.feature.chat.UiMessage
import com.pixelgram.android.ui.components.ChatRatesHost
import com.pixelgram.android.ui.components.PricedText
import com.pixelgram.android.ui.components.amountBounds
import com.pixelgram.android.ui.components.RateContext
import com.pixelgram.android.ui.theme.PixelTheme
import kotlinx.coroutines.CompletableDeferred
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.math.BigDecimal

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "ru-w360dp-h700dp-xhdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatRatesUiTest {
    @get:Rule val rule = createComposeRule()
    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    private fun show(graph: AppGraph, content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            PixelTheme(graph.appearance.state.value.copy(dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph) { Surface { Column { content() } } }
            }
        }
        rule.mainClock.advanceTimeBy(800)
    }

    private fun SemanticsNodeInteraction.layout(): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }

    private fun advancePopup(milliseconds: Int = 1000) {
        repeat((milliseconds + 15) / 16) {
            rule.mainClock.advanceTimeBy(16)
            rule.waitForIdle()
        }
    }

    @Test fun ownUnitPickerWorksOffline() {
        val prefs = com.pixelgram.android.util.ConversionPrefs(showOwn = true)
        val rates = RateContext("UAH", false, false, prefs) { _, _ -> error("Unexpected currency request") }
        show(AppGraph(context, offline = true)) {
            ChatRatesHost(rates) {
                PricedText(AnnotatedString("10 см"), androidx.compose.ui.graphics.Color.Blue, Modifier)
            }
        }
        rule.onNodeWithText("10 см", useUnmergedTree = true).performTouchInput { click() }
        advancePopup()
        rule.onNodeWithText("≈ 3.94 in", substring = true).performTouchInput { click() }
        advancePopup(400)
        rule.onNodeWithText("100 mm").performClick()
        advancePopup(400)
        rule.onNodeWithText("≈ 100 mm", substring = true).assertIsDisplayed()
    }

    @Test fun wrappedAmountOpensFromTheSecondLine() {
        val text = "12345 USD"
        val rates = RateContext("UAH", true, false) { _, _ -> BigDecimal("555") }
        show(AppGraph(context, offline = true)) {
            ChatRatesHost(rates) {
                PricedText(AnnotatedString(text), androidx.compose.ui.graphics.Color.Blue, Modifier.width(62.dp))
            }
        }
        val node = rule.onNodeWithText(text, useUnmergedTree = true)
        val boxes = node.layout().amountBounds(text.indices)
        assertEquals(2, boxes.size)
        assertTrue(boxes.first().bottom <= boxes.last().top + 1f)
        val amount = node.fetchSemanticsNode()
        val bottom = amount.positionOnScreen.y + amount.size.height
        node.performTouchInput { click(boxes.last().center) }
        advancePopup()
        val popup = rule.onNode(isPopup()).assertIsDisplayed().fetchSemanticsNode()
        assertTrue("Popup at ${popup.positionOnScreen.y}, amount ends at $bottom", popup.positionOnScreen.y >= bottom)
        rule.onNodeWithText("555 ₴").assertIsDisplayed()
    }

    @Test fun composerAcceptsOnlyTheCurrentConversion() {
        val graph = AppGraph(context, offline = true)
        val controller = ChatController(graph, 51)
        val pending = CompletableDeferred<BigDecimal>()
        val requests = mutableListOf<String>()
        val rates = mutableStateOf(RateContext("UAH", highlight = false, suggest = true) { price, target ->
            requests += "${price.code}-$target"
            if (price.code == "EUR") pending.await() else BigDecimal("0.18")
        })
        try {
            show(graph) { ChatRatesHost(rates.value) { Composer(null, null, controller) {} } }
            val input = rule.onNode(hasSetTextAction())
            fun replace(value: String) {
                input.performTextReplacement(value)
                rule.mainClock.advanceTimeBy(500)
            }
            replace("2eur=")
            replace("2eur")
            pending.complete(BigDecimal("99"))
            rule.mainClock.advanceTimeBy(500)
            assertEquals("2eur", input.layout().layoutInput.text.text)
            input.performTextInput(" ")
            rule.mainClock.advanceTimeBy(500)
            input.assertTextContains("2eur ")
            for ((query, result) in listOf(
                "8uah=" to "8uah=0.18$",
                "8 uah =" to "8 uah = 0.18$",
                "5 usd to uah=" to "5 usd to uah=0.18₴",
                "5 ush to uah =" to "5 ush to uah = 0.18₴",
            )) {
                replace(query)
                assertEquals(result, input.layout().layoutInput.text.text)
                input.performTextInput(" ")
                rule.mainClock.advanceTimeBy(500)
                input.assertTextContains("$result ")
            }
            assertEquals(listOf("EUR-UAH", "UAH-USD", "UAH-USD", "USD-UAH", "USD-UAH"), requests)
            rule.runOnIdle { rates.value = RateContext("UAH", true, false) { _, _ -> error("Disabled") } }
            rule.runOnIdle {
                rates.value = RateContext("UAH", false, false, com.pixelgram.android.util.ConversionPrefs(zone = "+01:00")) { _, _ -> error("Disabled") }
            }
            for ((query, expected) in listOf(
                "8:00 utc-3=" to "8:00 utc-3=12:00",
                "8 мск =" to "8 мск = 06:00",
                "10cm=" to "10cm=3.94 in",
                "1 cm to m=" to "1 cm to m=0.01 m",
                "1 cm m =" to "1 cm m = 0.01 m",
                "10 см =" to "10 см = 3.94 in",
            )) {
                replace(query)
                assertEquals(expected, input.layout().layoutInput.text.text)
                input.performTextInput(" ")
                rule.mainClock.advanceTimeBy(500)
                input.assertTextContains("$expected ")
            }
            replace("8uah=")
            assertEquals("8uah=", input.layout().layoutInput.text.text)
        } finally {
            controller.close()
        }
    }

    @Test fun visiblePricesBesideSpoilerOpenOnlyOnTap() {
        val graph = AppGraph(context, offline = true)
        val text = "10 USD, 12 EUR, 8 UAH\n3 GBP, 4 PLN, 5 BTC"
        val entities = listOf(
            TdApi.TextEntity(text.indexOf("3 GBP"), 5, TdApi.TextEntityTypeTextUrl("https://example.org")),
            TdApi.TextEntity(text.indexOf("4 PLN"), 5, TdApi.TextEntityTypeCode()),
            TdApi.TextEntity(text.indexOf("5 BTC"), 5, TdApi.TextEntityTypeSpoiler()),
            TdApi.TextEntity(text.indexOf("5 BTC"), 5, TdApi.TextEntityTypeTextUrl("https://example.com")),
        )
        val message = UiMessage(1, 42, false, 0, text, entities, TdApi.MessageText(), 0,
            pending = false, failed = false, edited = false, read = true, service = false,
            mediaFileId = 0, mediaThumb = null, mediaWidth = 0, mediaHeight = 0)
        val requests = mutableListOf<String>()
        val rates = RateContext("UAH", true, false) { price, target ->
            requests += "${price.amount} ${price.code}-$target"
            BigDecimal("555")
        }
        val controller = ChatController(graph, 52)
        val draft = message.copy(text = "Зачёркивание", entities = listOf(TdApi.TextEntity(0, 12, TdApi.TextEntityTypeStrikethrough())))
        try {
            show(graph) {
                ChatRatesHost(rates) {
                    MessageBubble(message = message, joinsAbove = false, joinsBelow = false, files = emptyMap(),
                        onNeedFile = {}, onOpenPhoto = { _, _ -> }, reply = null, replySender = null)
                    Composer(null, draft, controller) {}
                }
            }
            val node = rule.onNodeWithText(text, useUnmergedTree = true)
            fun links() = node.layout().layoutInput.text.getLinkAnnotations(0, text.length).map {
                val tag = (it.item as? androidx.compose.ui.text.LinkAnnotation.Clickable)?.tag
                if (tag?.startsWith("spoiler-") == true) "spoiler" else text.substring(it.start, it.end)
            }.sorted()
            fun tap(token: String) {
                val center = node.layout().getBoundingBox(text.indexOf(token) + 1).center
                node.performTouchInput { click(center) }
                advancePopup()
            }
            val visible = listOf("10 USD", "12 EUR", "3 GBP", "4 PLN", "8 UAH")
            assertEquals(visible + "spoiler", links())
            assertTrue(requests.isEmpty())
            tap("4 PLN")
            assertEquals("4 PLN", context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text.toString())
            assertTrue(requests.isEmpty())
            rule.onNode(isPopup()).assertDoesNotExist()
            val dir = File(System.getProperty("screens.dir") ?: "build/screens").apply { mkdirs() }
            File(dir, "rates-spoiler.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
            tap("12 EUR")
            assertEquals(listOf("12 EUR-UAH"), requests)
            rule.onNode(isDialog()).assertDoesNotExist()
            rule.onNode(isPopup()).assertExists()
            rule.onNodeWithText("555 ₴").assertIsDisplayed().performClick()
            rule.mainClock.advanceTimeBy(500)
            rule.onNode(isPopup()).assertDoesNotExist()
            assertEquals(visible + "spoiler", links())
            tap("5 BTC")
            assertEquals((visible + "5 BTC").sorted(), links())
            assertEquals(1, requests.size)
        } finally {
            controller.close()
        }
    }

    @Test fun inlineMonospaceCopiesItsTextWhenTapped() {
        val graph = AppGraph(context, offline = true)
        val text = "prefix code suffix"
        val code = "code"
        val message = UiMessage(
            2,
            42,
            false,
            0,
            text,
            listOf(TdApi.TextEntity(text.indexOf(code), code.length, TdApi.TextEntityTypeCode())),
            TdApi.MessageText(),
            0,
            pending = false,
            failed = false,
            edited = false,
            read = true,
            service = false,
            mediaFileId = 0,
            mediaThumb = null,
            mediaWidth = 0,
            mediaHeight = 0,
        )
        show(graph) {
            MessageBubble(
                message = message,
                joinsAbove = false,
                joinsBelow = false,
                files = emptyMap(),
                onNeedFile = {},
                onOpenPhoto = { _, _ -> },
                reply = null,
                replySender = null,
            )
        }
        val node = rule.onNodeWithText(text, useUnmergedTree = true)
        val point = node.layout().getBoundingBox(text.indexOf(code) + 1).center
        node.performTouchInput { click(point) }
        assertEquals(code, context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text.toString())
    }

    @Test fun homeCurrencyOpensAndTheCountAnimatesAfterThePopupAppears() {
        val text = "500 гривен"
        val requests = mutableListOf<String>()
        val rates = RateContext("UAH", true, false) { price, target ->
            requests += "${price.code}-$target"
            BigDecimal("555")
        }
        show(AppGraph(context, offline = true)) {
            ChatRatesHost(rates) { PricedText(AnnotatedString(text), androidx.compose.ui.graphics.Color.Blue) }
        }
        val node = rule.onNodeWithText(text, useUnmergedTree = true)
        fun open() {
            val point = node.layout().getBoundingBox(2).center
            node.performTouchInput { click(point) }
            advancePopup(128)
        }
        open()
        rule.onNode(isPopup()).assertExists()
        val values = rule.onAllNodes(hasText(" $", substring = true), useUnmergedTree = true).fetchSemanticsNodes()
        val interim = values.single().config[androidx.compose.ui.semantics.SemanticsProperties.Text].single().text.removeSuffix(" $").toBigDecimal()
        assertTrue("Must display a partial amount: $interim", interim > BigDecimal.ZERO && interim < BigDecimal("555"))
        advancePopup(600)
        val width = rule.onNode(isPopup()).fetchSemanticsNode().size.width
        assertTrue(width < with(rule.density) { 180.dp.roundToPx() })
        rule.onNodeWithText("555 $").assertIsDisplayed().performClick()
        advancePopup(32)
        rule.onNode(isPopup()).assertExists()
        advancePopup(200)
        rule.onNode(isPopup()).assertDoesNotExist()
        open()
        advancePopup(600)
        rule.onNodeWithText("555 $").assertIsDisplayed()
        assertEquals(listOf("UAH-USD", "UAH-USD"), requests)
    }
}
