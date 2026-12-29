package com.pixelgram.android

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import com.pixelgram.android.feature.main.MainPages
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import com.pixelgram.android.feature.main.MainTab
import com.pixelgram.android.feature.main.rememberMainPager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-w412dp-h800dp-xhdpi", application = Application::class)
class MainPagerTest {
    @get:Rule val rule = createComposeRule()

    @Test fun selectionFollowsInterruptedTransitionSwipeAndRestoration() {
        val restore = StateRestorationTester(rule)
        var order by mutableStateOf(listOf(MainTab.Chats, MainTab.Contacts, MainTab.Settings, MainTab.Profile))
        lateinit var pager: PagerState
        lateinit var scope: CoroutineScope
        restore.setContent {
            val tabs = order
            scope = rememberCoroutineScope()
            pager = rememberMainPager(tabs)
            MainPages(pager, tabs, Modifier.fillMaxSize().testTag("pager")) {
                Text(it.name)
            }
        }
        fun checkPage(tab: MainTab) {
            rule.waitForIdle()
            rule.onNodeWithText(tab.name).assertIsDisplayed()
            rule.runOnIdle { org.junit.Assert.assertEquals(tab, order[pager.currentPage]) }
        }
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { scope.launch { pager.animateScrollToPage(3) } }
        rule.mainClock.advanceTimeBy(64)
        rule.runOnUiThread { scope.launch { pager.animateScrollToPage(2) } }
        rule.mainClock.autoAdvance = true
        checkPage(MainTab.Settings)
        restore.emulateSavedInstanceStateRestore()
        checkPage(MainTab.Settings)
        rule.onNodeWithTag("pager").performTouchInput { swipeRight() }
        checkPage(MainTab.Contacts)
        rule.runOnIdle { order = listOf(MainTab.Settings, MainTab.Chats, MainTab.Contacts) }
        checkPage(MainTab.Contacts)
        rule.runOnIdle { order = listOf(MainTab.Settings, MainTab.Chats) }
        checkPage(MainTab.Chats)
    }
}
