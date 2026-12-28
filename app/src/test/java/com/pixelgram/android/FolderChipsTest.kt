package com.pixelgram.android

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.pixelgram.android.settings.FolderTitle
import com.pixelgram.android.ui.components.FolderChips
import com.pixelgram.android.ui.components.FolderTab
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-w412dp-h800dp-xhdpi", application = Application::class)
class FolderChipsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun activeLabelsMoveTogetherAndReverseBeforeThePagerSettles() {
        val tabs = listOf(FolderTab(0, "Personal", "All"), FolderTab(1, "Business", "Work"))
        val target = mutableIntStateOf(0)
        val position = mutableFloatStateOf(0f)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MaterialTheme {
                FolderChips(tabs, target.intValue, FolderTitle.ActiveName,
                    onSelect = { target.intValue = it }, position = { position.floatValue })
            }
        }
        val pills = rule.onAllNodes(hasClickAction())
        fun width(index: Int) = pills[index].getUnclippedBoundsInRoot().let { it.right - it.left }
        val expanded = width(0)
        val collapsed = width(1)
        pills[1].performClick()
        rule.mainClock.advanceTimeBy(80)
        assertTrue(width(0) < expanded)
        assertTrue(width(1) > collapsed)
        position.floatValue = .8f
        pills[0].performClick()
        rule.mainClock.advanceTimeBy(600)
        rule.onNodeWithText("Personal").assertExists()
        rule.onNodeWithText("Business").assertDoesNotExist()
    }
}
