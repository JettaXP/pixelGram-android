package com.pixelgram.android

import com.pixelgram.android.feature.chats.chatListTitle
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatListTitleTest {
    @Test fun resolvesEachTitleAndMissingUser() {
        fun title(mode: String, name: String? = "Ada", username: String? = "@ada_l") =
            chatListTitle(mode, name, username, "pixelGram", "Chats")
        assertEquals("pixelGram", title(""))
        assertEquals("Ada", title("first"))
        assertEquals("ada_l", title("user"))
        assertEquals("Ada", title("user", username = null))
        assertEquals("pixelGram", title("user", null, null))
        assertEquals("Chats", title("chats"))
        assertEquals("Work: notes", title("text:Work: notes"))
        assertEquals("pixelGram", title("text:   "))
    }
}
