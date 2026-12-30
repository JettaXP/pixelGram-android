package com.pixelgram.android

import android.app.Application
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventHandler
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.OnBackInvokedDefaultInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class DetachedBackInputTest {
    @Test fun queuedAnimationFrameAfterRemovalDoesNotNavigateOrCrash() {
        var registered: OnBackInvokedCallback? = null
        val window = object : OnBackInvokedDispatcher {
            override fun registerOnBackInvokedCallback(priority: Int, callback: OnBackInvokedCallback) {
                registered = callback
            }

            override fun unregisterOnBackInvokedCallback(callback: OnBackInvokedCallback) {
                if (registered === callback) registered = null
            }
        }
        val input = OnBackInvokedDefaultInput(window)
        var frames = 0
        var completions = 0
        fun newDispatcher() = NavigationEventDispatcher().apply {
            addHandler(object : NavigationEventHandler<NavigationEventInfo>(NavigationEventInfo.None, true) {
                override fun onBackProgressed(event: NavigationEvent) { frames++ }
                override fun onBackCompleted() { completions++ }
            })
        }
        val dispatcher = newDispatcher()
        dispatcher.addInput(input)
        val old = registered as OnBackAnimationCallback
        val start = BackEvent(0f, 160f, 0f, BackEvent.EDGE_LEFT)
        val move = BackEvent(80f, 160f, 0.4f, BackEvent.EDGE_LEFT)
        old.onBackStarted(start)
        old.onBackProgressed(move)
        assertEquals(1, frames)
        dispatcher.dispose()
        assertNull(registered)
        old.onBackProgressed(move)
        old.onBackCancelled()
        old.onBackInvoked()
        assertEquals(1, frames)
        assertEquals(0, completions)

        val replacement = newDispatcher()
        replacement.addInput(OnBackInvokedDefaultInput(window))
        val next = registered as OnBackAnimationCallback
        next.onBackStarted(start)
        next.onBackProgressed(move)
        next.onBackInvoked()
        assertEquals(2, frames)
        assertEquals(1, completions)
        replacement.dispose()
    }
}
