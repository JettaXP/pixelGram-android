package com.pixelgram.android

import com.pixelgram.android.feature.chat.isRichContent
import com.pixelgram.android.feature.chat.liveSecondsLeft
import com.pixelgram.android.feature.chat.mapPoint
import com.pixelgram.android.feature.chat.toUi
import com.pixelgram.android.td.PreviewKind
import com.pixelgram.android.td.contentPreview
import com.pixelgram.android.td.liveShare
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Test

class LocationMessageTest {
    @Test fun selectingOnMapPreservesCenterAndMovesNorthEast() {
        val center = TdApi.Location(51.5, -0.1, 15.0)
        val same = mapPoint(center, 0.0, 0.0)
        assertEquals(center.latitude, same.latitude, 1e-8)
        assertEquals(center.longitude, same.longitude, 1e-8)
        val chosen = mapPoint(center, 100.0, -50.0)
        assertTrue(chosen.latitude > center.latitude)
        assertTrue(chosen.longitude > center.longitude)
        assertEquals(0.0, chosen.horizontalAccuracy, 0.0)
    }

    @Test fun mapSelectionWrapsAtDateLine() {
        val edge = TdApi.Location(0.0, 179.999, 0.0)
        val next = mapPoint(edge, 100.0, 0.0)
        assertTrue(next.longitude in -180.0..-179.99)
        assertEquals(0.0, next.latitude, 1e-8)
    }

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
