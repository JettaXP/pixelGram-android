package com.pixelgram.android

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.feature.chat.ChatController
import com.pixelgram.android.feature.chat.Composer
import com.pixelgram.android.feature.pixel.VariablesPage
import com.pixelgram.android.settings.ChatVariable
import com.pixelgram.android.settings.ChatVariableStore
import com.pixelgram.android.settings.ChatVariables
import com.pixelgram.android.ui.theme.PixelTheme
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "ru-w320dp-h700dp-xhdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VariablesTest {
    @get:Rule val rule = createComposeRule()
    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    private fun show(graph: AppGraph, content: @Composable () -> Unit) {
        rule.setContent {
            PixelTheme(graph.appearance.state.value.copy(dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph) { Surface { content() } }
            }
        }
    }

    private fun capture(name: String) {
        rule.mainClock.advanceTimeBy(800)
        val dir = File(System.getProperty("screens.dir") ?: "build/screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun triggerIsOneVisibleCharacterAndReservesMentions() {
        for (trigger in listOf("@", "@@", "", "  ", "&&", "\n", "\u200d", "@\uFE0F")) assertFalse(ChatVariables.validTrigger(trigger))
        for (trigger in listOf("&", "#", "⚡", "👨‍💻", "🇧🇾")) assertTrue(ChatVariables.validTrigger(trigger))
    }

    @Test fun editorPersistsPremiumIconAndOptionsForOneAccount() {
        val graph = AppGraph(context, offline = true)
        val store = graph.variables(31)
        val star = TdApi.Sticker().apply {
            emoji = "⭐"
            fullType = TdApi.StickerFullTypeCustomEmoji(199, false)
            format = TdApi.StickerFormatTgs()
            sticker = TdApi.File().apply { id = 91; local = TdApi.LocalFile().apply { path = "" } }
        }
        graph.td.offlineReply = { if (it is TdApi.GetDefaultProfilePhotoCustomEmojiStickers) TdApi.Stickers(arrayOf(star)) else null }
        show(graph) { Column(Modifier.verticalScroll(rememberScrollState())) { VariablesPage(store) } }
        val save = context.getString(R.string.action_save)
        rule.onNodeWithText(context.getString(R.string.variable_trigger)).performClick()
        rule.onNode(hasSetTextAction()).performTextReplacement("@")
        rule.onNodeWithText(save).assertIsNotEnabled()
        rule.onNode(hasSetTextAction()).performTextReplacement("!")
        rule.onNodeWithText(save).performClick()
        rule.onNodeWithText(context.getString(R.string.variables_icons)).performClick()
        rule.onNodeWithText(context.getString(R.string.variable_add)).performClick()
        rule.onAllNodes(hasSetTextAction())[0].performTextInput("Адрес")
        rule.onAllNodes(hasSetTextAction())[1].performTextInput("Лесная, 15")
        rule.onNodeWithText(context.getString(R.string.variable_mono)).performScrollTo().performClick()
        rule.onNodeWithContentDescription(context.getString(R.string.variable_icon)).performScrollTo().performClick()
        rule.waitUntil(5000) { rule.onAllNodesWithContentDescription("⭐").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("⭐").performClick()
        rule.onNodeWithText(save).performScrollTo().performClick()
        rule.onNodeWithText("!Адрес").assertIsDisplayed()
        assertEquals(ChatVariables("!", false, listOf(ChatVariable("Адрес", "Лесная, 15", 199, "⭐", true))), ChatVariableStore(context, 31).state)
        assertEquals(ChatVariables(), ChatVariableStore(context, 32).state)
        capture("variables")
        rule.onNodeWithContentDescription(context.getString(R.string.variable_delete, "Адрес")).performClick()
        rule.onNodeWithText(context.getString(R.string.action_delete)).performClick()
        rule.waitForIdle()
        assertTrue(ChatVariableStore(context, 31).state.entries.isEmpty())
    }

    @Test fun composerKeepsBotSuggestionsAndSendsSelectedValue() {
        val graph = AppGraph(context, offline = true)
        val sent = AtomicReference<TdApi.FormattedText>()
        graph.td.offlineReply = { request ->
            when (request) {
                is TdApi.GetTopChats -> TdApi.Chats(1, longArrayOf(70))
                is TdApi.GetUser -> TdApi.User().apply {
                    id = 70
                    firstName = "GIF"
                    lastName = ""
                    usernames = TdApi.Usernames().apply { activeUsernames = arrayOf("gif") }
                }
                is TdApi.SendMessage -> {
                    sent.set((request.inputMessageContent as TdApi.InputMessageText).text)
                    TdApi.Message()
                }
                else -> null
            }
        }
        val entry = ChatVariable("Адрес", "Лесная, 15", mono = true)
        graph.variables(graph.store.snapshot.value.meId).update(ChatVariables(entries = listOf(entry, ChatVariable("Привет", "Привет! Как дела?"))))
        val controller = ChatController(graph, 51)
        try {
            show(graph) { Column { Composer(null, null, controller) {} } }
            rule.mainClock.autoAdvance = false
            val input = rule.onNode(hasSetTextAction())
            input.performTextInput("@")
            rule.mainClock.advanceTimeBy(1000)
            rule.onNodeWithText("@gif").assertIsDisplayed()
            input.performTextReplacement("&")
            rule.mainClock.advanceTimeBy(800)
            rule.onNodeWithText("@gif").assertDoesNotExist()
            rule.onNodeWithText("Привет").assertIsDisplayed()
            capture("variable-suggestions")
            input.performTextInput("а")
            rule.mainClock.advanceTimeBy(800)
            rule.onNodeWithText("Привет").assertDoesNotExist()
            rule.onNodeWithText(entry.name).performClick()
            rule.mainClock.advanceTimeBy(800)
            input.assertTextContains("&Адрес ")
            assertNull(sent.get())
            rule.onNodeWithContentDescription(context.getString(R.string.action_send)).performClick()
            rule.mainClock.advanceTimeBy(800)
            rule.waitUntil(5000) { sent.get() != null }
            assertEquals(entry.text, sent.get().text)
            assertTrue(sent.get().entities.single().type is TdApi.TextEntityTypeCode)
        } finally {
            controller.close()
        }
    }
}
