package com.pixelgram.android

import android.app.Application
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import kotlinx.coroutines.launch
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.pixelgram.android.feature.main.SideDrawer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-w412dp-h800dp-xhdpi", application = Application::class)
class SideDrawerTest {
    @get:Rule val rule = createComposeRule()

    @OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
    @Test fun firstTapWhileOpeningActivatesOnlyTheTappedRow() {
        val clicks = mutableListOf<String>()
        lateinit var open: () -> Unit
        rule.setContent {
            val state = rememberDrawerState(DrawerValue.Closed)
            val scope = rememberCoroutineScope()
            open = { scope.launch { state.open() } }
            SideDrawer(state, true, drawerContent = {
                androidx.compose.material3.ModalDrawerSheet(Modifier.width(300.dp)) {
                    listOf("Archive", "Settings").forEachIndexed { index, name ->
                        androidx.compose.material3.SegmentedListItem(
                            modifier = Modifier.testTag(name),
                            shapes = androidx.compose.material3.ListItemDefaults.segmentedShapes(index, 2),
                            onClick = { clicks.add(name) },
                        ) { androidx.compose.material3.Text(name) }
                    }
                }
            }) { Box(Modifier.fillMaxSize()) }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { open() }
        rule.mainClock.advanceTimeBy(160)
        rule.onNodeWithTag("Settings").performTouchInput { click() }
        rule.mainClock.advanceTimeBy(700)
        rule.onNodeWithTag("Archive").performTouchInput { click() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(listOf("Settings", "Archive"), clicks)
    }

    @Test fun listFollowsDrawerThroughCancelledAndCompletedBack() {
        lateinit var owner: OnBackPressedDispatcherOwner
        rule.setContent {
            owner = checkNotNull(LocalOnBackPressedDispatcherOwner.current)
            SideDrawer(rememberDrawerState(DrawerValue.Open), true, drawerContent = {
                Box(Modifier.width(300.dp).fillMaxHeight().testTag("panel"))
            }) { Box(Modifier.fillMaxSize().testTag("list")) }
        }
        fun checkPosition(dp: Int) {
            rule.mainClock.advanceTimeBy(800)
            rule.waitForIdle()
            val expected = with(rule.density) { dp.dp.toPx() }
            val list = rule.onNodeWithTag("list").fetchSemanticsNode().boundsInRoot
            assertEquals(expected, list.left, 1f)
            if (dp > 0) {
                val panel = rule.onNodeWithTag("panel").fetchSemanticsNode().boundsInRoot
                assertEquals(expected, panel.right, 1f)
            }
        }
        fun drag() {
            rule.runOnUiThread {
                val dispatcher = owner.onBackPressedDispatcher
                dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 600f, 0f, BackEventCompat.EDGE_LEFT))
                dispatcher.dispatchOnBackProgressed(BackEventCompat(360f, 600f, 0.6f, BackEventCompat.EDGE_LEFT))
            }
            checkPosition(210)
        }
        checkPosition(300)
        drag()
        rule.runOnUiThread { owner.onBackPressedDispatcher.dispatchOnBackCancelled() }
        checkPosition(300)
        drag()
        rule.runOnUiThread { owner.onBackPressedDispatcher.onBackPressed() }
        checkPosition(0)
    }
}
