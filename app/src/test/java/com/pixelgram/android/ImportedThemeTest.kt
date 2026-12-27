package com.pixelgram.android

import com.pixelgram.android.settings.ImportedTheme
import org.junit.Assert.*
import org.junit.Test

class ImportedThemeTest {
    @Test fun androidColorsAndWallpaper() {
        val theme = ImportedTheme.parse("chat_wallpaper=-16777216\r\nchat_inBubble=#112233\nchat_outBubble=-1\nWPS\nchat_inBubble=#000000".byteInputStream())!!
        assertTrue(theme.dark)
        assertEquals(0xff112233.toInt(), theme.incoming)
        assertEquals(-1, theme.outgoing)
        assertEquals(theme, ImportedTheme.decode(theme.encode()))
    }

    @Test fun handlesLegacyAndInvalidData() {
        assertEquals(0xff123456.toInt(), ImportedTheme.parse("bg=123456".byteInputStream())?.background)
        assertNull(ImportedTheme.parse("chat_bg=oops".byteInputStream()))
        assertNull(ImportedTheme.parse("other=42".byteInputStream()))
        assertNull(ImportedTheme.decode("1,2"))
    }
}
