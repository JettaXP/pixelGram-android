package com.pixelgram.android

import com.pixelgram.android.feature.chat.isRichContent
import com.pixelgram.android.feature.chat.liveSecondsLeft
import com.pixelgram.android.feature.chat.toUi
import com.pixelgram.android.td.PreviewKind
import com.pixelgram.android.td.contentPreview
import com.pixelgram.android.td.liveShare
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Test

class LocationMessageTest {
    @Test fun locationsAreMessageBubbles() {
        val point = TdApi.Location(51.5, -0.1, 0.0)
        val venue = TdApi.Venue().apply {
            location = point
            title = "Station"
        }
        val messages = listOf(
            TdApi.MessageLocation(point),
            TdApi.MessageLiveLocation(TdApi.LiveLocation(point, 900, 0, 0), 120),
            TdApi.MessageVenue(venue),
        )
        for (item in messages) {
            val message = TdApi.Message().apply {
                content = item
                senderId = TdApi.MessageSenderUser(1)
            }
            assertTrue(isRichContent(item))
            assertFalse(message.toUi(0).service)
            assertEquals(PreviewKind.Location, contentPreview(item).first)
        }
        assertEquals("Station", contentPreview(messages.last()).second)
    }

    @Test fun onlyOwnActiveSharesReceiveUpdates() {
        val live = TdApi.MessageLiveLocation(TdApi.LiveLocation(TdApi.Location(), 900, 0, 100), 120)
        val message = TdApi.Message().apply {
            content = live
            date = 100
        }
        assertNull(message.liveShare())
        message.isOutgoing = true
        assertEquals(1000L, message.liveShare()?.end)
        assertEquals(100, message.liveShare()?.radius)
        live.expiresIn = 0
        assertNull(message.liveShare())
    }

    @Test fun liveTimeHandlesExpiryAndIndefiniteSharing() {
        assertEquals(10, liveSecondsLeft(100, 60, 55, 150))
        assertEquals(0, liveSecondsLeft(100, 60, 55, 161))
        assertEquals(0, liveSecondsLeft(100, Int.MAX_VALUE, 0, 150))
        assertEquals(Int.MAX_VALUE, liveSecondsLeft(100, Int.MAX_VALUE, Int.MAX_VALUE, 150))
    }
}
