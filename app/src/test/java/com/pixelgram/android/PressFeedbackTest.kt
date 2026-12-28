package com.pixelgram.android

import android.app.Application
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.pixelgram.android.ui.components.PressIconButton
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.pixelgram.android.ui.components.pressClickable
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class PressFeedbackTest {
    @get:Rule val rule = createComposeRule()

    @Test fun pressStartsOnDownAndCanReturnBeforeRelease() {
        val events = mutableListOf<PressInteraction>()
        val source = MutableInteractionSource()
        var taps = 0
        rule.setContent {
            LaunchedEffect(source) { source.interactions.collect { if (it is PressInteraction) events.add(it) } }
            Box(Modifier.size(64.dp).testTag("button").pressClickable(source) { taps++ })
        }
        val button = rule.onNodeWithTag("button")
        rule.mainClock.autoAdvance = false
        button.performTouchInput { down(center) }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnIdle { assertTrue(events.single() is PressInteraction.Press) }
        button.performTouchInput { moveTo(centerRight + Offset(32f, 0f)); moveTo(center); up() }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnIdle {
            assertEquals(1, taps)
            assertTrue(events[1] is PressInteraction.Cancel)
            assertTrue(events[2] is PressInteraction.Press)
            assertTrue(events[3] is PressInteraction.Release)
        }
        button.performTouchInput { down(center); moveTo(centerRight + Offset(32f, 0f)); up() }
        rule.runOnIdle { assertEquals(1, taps) }
    }

    @Test fun iconButtonReentryClicksOnceAndScrollCancels() {
        var taps = 0
        rule.setContent {
            Column(Modifier.size(120.dp).verticalScroll(rememberScrollState())) {
                PressIconButton({ taps++ }, Modifier.size(72.dp).testTag("icon")) {}
                Box(Modifier.size(300.dp))
            }
        }
        val icon = rule.onNodeWithTag("icon")
        icon.performTouchInput { click() }
        rule.runOnIdle { assertEquals(1, taps) }
        icon.performTouchInput { down(center); moveTo(centerRight + Offset(16f, 0f)); moveTo(center); up() }
        rule.runOnIdle { assertEquals(2, taps) }
        icon.performTouchInput { down(center); moveTo(topCenter); moveTo(center); up() }
        rule.runOnIdle { assertEquals(2, taps) }
    }

    @Test fun wavePreviewsTimeAndSeeksOnlyOnRelease() {
        var sought = -1f
        rule.setContent {
            com.pixelgram.android.feature.player.WavySeekBar(
                fraction = 0f, onSeek = { sought = it }, modifier = Modifier.size(200.dp, 32.dp).testTag("bar"),
                playing = false, durationMs = 120000L,
            )
        }
        val bar = rule.onNodeWithTag("bar")
        bar.performTouchInput { down(centerLeft); moveTo(center) }
        rule.onNodeWithText("1:00").assertExists()
        assertEquals(-1f, sought)
        bar.performTouchInput { up() }
        rule.runOnIdle { assertEquals(.5f, sought, .01f) }
    }
}
