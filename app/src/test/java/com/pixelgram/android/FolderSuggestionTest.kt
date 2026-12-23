package com.pixelgram.android

import com.pixelgram.android.feature.settings.isLocalFolderSuggestion
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderSuggestionTest {
    @Test fun recognizesUnreadWithDifferentIcons() {
        val folder = TdApi.ChatFolder().apply {
            name = TdApi.ChatFolderName(TdApi.FormattedText("Unread", emptyArray()), false)
            icon = TdApi.ChatFolderIcon("Custom")
        }
        fun duplicate() = isLocalFolderSuggestion(folder, "Непрочитанные", "Упоминания")
        assertTrue(duplicate())
        folder.name.text.text = "Work"
        assertFalse(duplicate())
        folder.excludeRead = true
        folder.includeGroups = true
        assertFalse(duplicate())
        folder.includeContacts = true
        folder.includeNonContacts = true
        folder.includeChannels = true
        folder.includeBots = true
        assertTrue(duplicate())
    }
}
