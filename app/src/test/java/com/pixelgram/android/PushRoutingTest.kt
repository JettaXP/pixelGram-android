package com.pixelgram.android

import com.pixelgram.android.notify.DeliveredMessages
import com.pixelgram.android.notify.acceptPush
import org.junit.Assert.*
import org.junit.Test

class PushRoutingTest {
    @Test fun queuedPushRequiresSameAccountAndSubscription() {
        assertTrue(acceptPush(2, 2, -42, -42))
        assertFalse(acceptPush(2, 3, -42, -42))
        assertFalse(acceptPush(2, 2, 15, -42))
        assertFalse(acceptPush(2, 2, 0, 0))
    }

    @Test fun pushAndLiveUpdatesShareMessageIdentityWithinChat() {
        val messages = DeliveredMessages()
        assertTrue(messages.firstDelivery(10, 123))
        assertTrue(messages.firstDelivery(11, 123))
        assertTrue(messages.firstDelivery(10, 124))
        assertFalse(messages.firstDelivery(10, 123))
    }
}
