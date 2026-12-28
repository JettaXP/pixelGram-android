package com.pixelgram.android

import com.pixelgram.android.feature.search.isSavedChat
import com.pixelgram.android.feature.search.matchesSavedChat
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Test

class SavedSearchTest {
    @Test fun ownNameAndSavedAliasesMatch() {
        for (query in listOf("Sluck", "@sluck", "Избр", "saved m")) {
            assertTrue(query, matchesSavedChat(query, "Избранное", "Slucket", "Slucket123"))
        }
        for (query in listOf("@", "@Избранное", "Someone else")) {
            assertFalse(query, matchesSavedChat(query, "Избранное", "Slucket", "Slucket123"))
        }
    }

    @Test fun onlyPrivateChatWithSelfUsesBookmark() {
        val chat = TdApi.Chat().apply { type = TdApi.ChatTypePrivate().apply { userId = 42 } }
        assertTrue(chat.isSavedChat(42))
        assertFalse(chat.isSavedChat(7))
        assertFalse(chat.isSavedChat(0))
        chat.type = TdApi.ChatTypeSecret().apply { userId = 42 }
        assertFalse(chat.isSavedChat(42))
    }
}
