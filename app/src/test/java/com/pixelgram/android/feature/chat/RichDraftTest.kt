package com.pixelgram.android.feature.chat

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RichDraftTest {
    @Test
    fun hasFormattingIgnoresPlainTextAndCustomEmoji() {
        val plain = RichDraft(TextFieldValue("hello_world 2*3", TextRange(0, 5)))
        assertFalse(plain.hasFormatting(markdown = true))
        assertFalse(plain.hasFormatting(markdown = false))

        val emojiOnly = RichDraft(
            TextFieldValue("hi ⭐", TextRange(0, 4)),
            listOf(TdApi.TextEntity(3, 1, TdApi.TextEntityTypeCustomEmoji(123L))),
        )
        assertFalse(emojiOnly.hasFormatting(markdown = true))
    }

    @Test
    fun hasFormattingDetectsEntitiesAndMarkdownInSelectionOrCollapsed() {
        val withEntity = RichDraft(
            TextFieldValue("hello world", TextRange(0, 5)),
            listOf(TdApi.TextEntity(6, 5, TdApi.TextEntityTypeBold())),
        )
        assertFalse(withEntity.hasFormatting(markdown = false))
        assertTrue(withEntity.copy(value = withEntity.value.copy(selection = TextRange(5))).hasFormatting(markdown = false))
        assertTrue(withEntity.copy(value = withEntity.value.copy(selection = TextRange(4, 8))).hasFormatting(markdown = false))

        val withMd = RichDraft(TextFieldValue("hello **world**", TextRange(6, 15)))
        assertTrue(withMd.hasFormatting(markdown = true))
        assertFalse(withMd.hasFormatting(markdown = false))
    }

    @Test
    fun clearFormattingSlicesPartialEntityAndStripsMarkdownWithDollars() {
        val partial = RichDraft(
            TextFieldValue("hello world", TextRange(3, 8)),
            listOf(
                TdApi.TextEntity(0, 5, TdApi.TextEntityTypeBold()),
                TdApi.TextEntity(9, 2, TdApi.TextEntityTypeCustomEmoji(99L)),
            ),
        ).clearFormatting(markdown = false)

        assertEquals(2, partial.entities.size)
        assertEquals(0, partial.entities[0].offset)
        assertEquals(3, partial.entities[0].length)
        assertTrue(partial.entities[0].type is TdApi.TextEntityTypeBold)
        assertTrue(partial.entities[1].type is TdApi.TextEntityTypeCustomEmoji)

        val mdCleared = RichDraft(TextFieldValue("pay **$5** now", TextRange(4, 10)))
            .clearFormatting(markdown = true)
        assertEquals("pay \$5 now", mdCleared.text)
        assertEquals(TextRange(4, 6), mdCleared.value.selection)
        assertFalse(mdCleared.hasFormatting(markdown = true))
    }

    @Test
    fun toggleAppliesToExplicitRange() {
        val draft = RichDraft(TextFieldValue("open telegram", TextRange(13)))
            .toggle(Format.Link, "https://telegram.org", TextRange(5, 13))
        assertEquals(1, draft.entities.size)
        assertEquals(5, draft.entities[0].offset)
        assertEquals(8, draft.entities[0].length)
        assertEquals("https://telegram.org", (draft.entities[0].type as TdApi.TextEntityTypeTextUrl).url)
    }
}
