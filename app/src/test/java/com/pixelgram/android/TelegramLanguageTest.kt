package com.pixelgram.android

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.runtime.CompositionLocalProvider
import com.pixelgram.android.ui.theme.PixelTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.feature.settings.*
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

class PackTestActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppLanguage.wrap(base))
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class TelegramLanguageTest {
    @get:Rule val rule = createComposeRule()
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private fun entry(key: String, value: String) = TdApi.LanguagePackString(key, TdApi.LanguagePackStringValueOrdinary(value))
    private fun install(id: String) {
        TelegramLanguages.save(context, TelegramLanguage(id, "Test $id", "ru", false), arrayOf(
            entry("Chats", "✦ Test chats"), entry("Settings", "My settings"), entry("TypeMessage", "Write here"),
            entry("Cancel", "%1\$d invalid"), entry("app_name", "Bad override"),
        ))
    }

    @Test fun resolvesTelegramLinksAndRejectsOtherHosts() {
        assertEquals("ednabation", languageLink("https://t.me/setlanguage/ednabation"))
        assertEquals("my-lang", languageLink("tg://setlanguage?lang=My-Lang"))
        assertEquals("ru", languageLink("https://telegram.me/setlanguage/ru/?x=42"))
        assertNull(languageLink("https://t.me.evil.org/setlanguage/fr"))
        assertNull(languageLink("https://t.me/setlanguage/not/a/pack"))
        assertNull(languageLink("https://t.me/setlanguage/%2f.."))
    }

    @Test fun completionMatchesTelegramRounding() {
        val info = TdApi.LanguagePackInfo()
        assertEquals(0, info.completion())
        info.translatedStringCount = 1
        info.totalStringCount = 3
        assertEquals(34, info.completion())
    }

    @Test fun switchingAndRemovalRestoreBuiltInResources() {
        val before = context.getString(R.string.tab_chats)
        install("first")
        install("second")
        assertEquals(2, TelegramLanguages.installed(context).size)
        TelegramLanguages.select(context, "first")
        val localized = AppLanguage.wrap(context)
        assertEquals("✦ Test chats", localized.getString(R.string.tab_chats))
        assertEquals("Write here", localized.getString(R.string.chat_message_hint))
        assertEquals("Отмена", localized.getString(R.string.action_cancel))
        assertEquals("pixelGram", localized.getString(R.string.app_name))
        TelegramLanguages.select(context, "second")
        TelegramLanguages.remove(context, "first")
        assertEquals("second", TelegramLanguages.installed(context).single().id)
        assertEquals("My settings", AppLanguage.wrap(context).getString(R.string.tab_settings))
        TelegramLanguages.select(context, null)
        TelegramLanguages.remove(context, "second")
        assertTrue(TelegramLanguages.installed(context).isEmpty())
        assertEquals(before, AppLanguage.wrap(context).getString(R.string.tab_chats))
    }

    @Test fun composeReadsPackFromActivityResources() {
        install("demo")
        TelegramLanguages.select(context, "demo")
        val controller = Robolectric.buildActivity(PackTestActivity::class.java).setup()
        try {
            controller.get().setContent { Text(stringResource(R.string.tab_chats)) }
            rule.onNodeWithText("✦ Test chats").assertIsDisplayed()
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun customGroupPrecedesSystemAndRequiresConfirmation() {
        install("demo")
        val graph = AppGraph(context, offline = true)
        rule.setContent {
            PixelTheme(graph.appearance.state.value) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    androidx.compose.foundation.layout.Column { LanguageSection() }
                }
            }
        }
        val custom = rule.onNodeWithText("Test demo", useUnmergedTree = true)
        val system = rule.onNodeWithText(context.getString(R.string.language_system), useUnmergedTree = true)
        assertTrue(custom.fetchSemanticsNode().boundsInRoot.top < system.fetchSemanticsNode().boundsInRoot.top)
        val remove = rule.onNodeWithContentDescription(context.getString(R.string.lang_pack_remove, "Test demo"))
        remove.performClick()
        rule.onNodeWithText(context.getString(R.string.action_cancel)).performClick()
        assertEquals(1, TelegramLanguages.installed(context).size)
        remove.performClick()
        rule.onNodeWithText(context.getString(R.string.action_delete)).performClick()
        rule.waitForIdle()
        assertTrue(TelegramLanguages.installed(context).isEmpty())
        custom.assertDoesNotExist()
    }

    @Test fun customAliasTakesPriorityOverParentTranslations() {
        TelegramLanguages.save(context, TelegramLanguage("sample", "Sample", "pl", false),
            arrayOf(entry("Chats", "Custom chat label")),
            arrayOf(entry("MainTabsChats", "Parent chat label"), entry("Settings", "Ustawienia")))
        TelegramLanguages.select(context, "sample")
        val localized = AppLanguage.wrap(context)
        assertEquals("Custom chat label", localized.getString(R.string.tab_chats))
        assertEquals("Ustawienia", localized.getString(R.string.tab_settings))
    }

    @Test fun invalidPackCannotReplaceAnInstalledPack() {
        install("first")
        val language = TelegramLanguages.installed(context).single()
        assertThrows(IllegalStateException::class.java) {
            TelegramLanguages.save(context, language, arrayOf(entry("UnknownField", "unused")))
        }
        TelegramLanguages.select(context, "first")
        assertEquals("My settings", AppLanguage.wrap(context).getString(R.string.tab_settings))
    }

    @Test fun languageFileRequiresConfirmationAndPreservesFormatArguments() {
        val xml = """<resources>
            <string name="LanguageName">Demo</string>
            <string name="LanguageBase">ru</string>
            <string name="Chats">Test list</string>
            <string name="proxy_host">Address</string>
            <string name="proxy_latency">Time %1${'$'}d</string>
            <string name="action_cancel">%s</string>
            <string name="app_name">Other</string>
        </resources>"""
        val pack = readLanguageFile(context, xml.byteInputStream())
        assertNull(TelegramLanguages.active(context))
        assertEquals("Test list", pack.strings["tab_chats"])
        assertEquals("Test list", pack.strings["saved_tab_chats"])
        assertFalse("action_cancel" in pack.strings)
        assertFalse("app_name" in pack.strings)
        val id = TelegramLanguages.saveFile(context, pack)
        TelegramLanguages.select(context, id)
        val wrapped = AppLanguage.wrap(context)
        assertEquals("Address", wrapped.getString(R.string.proxy_host))
        assertEquals("Test list", wrapped.getString(R.string.tab_chats))
        assertEquals("Time 50", wrapped.getString(R.string.proxy_latency, 50))
        assertEquals("Отмена", wrapped.getString(R.string.action_cancel))
        assertEquals("pixelGram", wrapped.getString(R.string.app_name))
        TelegramLanguages.select(context, null)
        TelegramLanguages.remove(context, id)
        assertTrue(TelegramLanguages.installed(context).isEmpty())
    }

    @Test fun rejectsUnrelatedOrOversizedLanguageFiles() {
        for (text in listOf("<resources/>", "<resources><string name='LanguageName'>Test</string></resources>", "x".repeat(1048577))) {
            assertTrue(runCatching { readLanguageFile(context, text.byteInputStream()) }.isFailure)
        }
    }
}
