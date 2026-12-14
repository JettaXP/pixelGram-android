package com.pixelgram.android.feature.chat

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.pixelgram.android.settings.ChatVariable
import com.pixelgram.android.settings.ChatVariables
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Test

class VariableDraftTest {
    private val greeting = ChatVariable("hi", "Привет 👋")
    private val code = ChatVariable("code", "42", mono = true)
    private val settings = ChatVariables(entries = listOf(greeting, code))

    private fun RichDraft.choose(entry: ChatVariable) = insertVariable(requireNotNull(variableQuery(settings)), settings.trigger, entry)

    @Test fun onlySelectedAndIntactNamesExpand() {
        val plain = RichDraft().insert("&hi")
        assertEquals("&hi", plain.expanded(4096)?.text)
        val chosen = plain.choose(greeting)
        assertEquals("&hi ", chosen.text)
        assertNull(chosen.variableQuery(settings))
        val moved = chosen.insert("!").edit(TextFieldValue("👋 &hi !"))
        assertEquals("👋 Привет 👋 !", moved.expanded(4096)?.text)
        val changed = moved.edit(TextFieldValue("👋 &hey !"))
        assertEquals("👋 &hey !", changed.expanded(4096)?.text)
        assertNull(RichDraft().insert("a&h").variableQuery(settings))
        assertNull(RichDraft().insert("@hi").variableQuery(settings))
        assertEquals(listOf(greeting), settings.matches("HI"))
        assertEquals(TextRange(3, 6), RichDraft().insert("ok 🔑h").variableQuery(settings.copy(trigger = "🔑")))
    }

    @Test fun formattingSurvivesLengthChangesAndSplitsAroundCode() {
        val draft = RichDraft().insert("&").choose(greeting).insert("&").choose(code).insert("ok")
            .insert("⭐", TdApi.TextEntityTypeCustomEmoji(7))
        val message = requireNotNull(draft.toggle(Format.Bold, range = TextRange(0, draft.text.length - 1)).expanded(4096)).formatted()
        assertEquals("Привет 👋 42 ok⭐", message.text)
        assertEquals(listOf("Привет 👋 ", "42", " ok", "⭐"), message.entities.map { message.text.substring(it.offset, it.offset + it.length) })
        assertTrue(message.entities[0].type is TdApi.TextEntityTypeBold)
        assertTrue(message.entities[1].type is TdApi.TextEntityTypeCode)
        assertTrue(message.entities[2].type is TdApi.TextEntityTypeBold)
        assertTrue(message.entities[3].type is TdApi.TextEntityTypeCustomEmoji)
    }

    @Test fun limitsUseTheTrimmedExpandedMessage() {
        for (limit in listOf(1024, 2048, 4096)) {
            val draft = RichDraft().insert("&").choose(greeting.copy(text = "a".repeat(limit)))
            assertEquals(limit, draft.expanded(limit)?.formatted()?.text?.length)
            assertNull(draft.insert("!").expanded(limit))
        }
    }
}
