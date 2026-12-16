package com.pixelgram.android

import android.app.Application
import android.content.ClipboardManager
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.drawToBitmap
import androidx.test.core.app.ApplicationProvider
import androidx.navigation3.runtime.NavKey
import com.pixelgram.android.feature.profile.*
import com.pixelgram.android.nav.MainKey
import com.pixelgram.android.nav.Navigator
import com.pixelgram.android.nav.UsernameKey
import com.pixelgram.android.settings.AppearanceSettings
import com.pixelgram.android.settings.ThemeMode
import com.pixelgram.android.td.TdException
import com.pixelgram.android.td.UserInfo
import com.pixelgram.android.ui.theme.PixelTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-w412dp-h800dp-xhdpi", application = Application::class, shadows = [UsernameCardTest.NoRemoteNetwork::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UsernameCardTest {
    @get:Rule val rule = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(context, offline = true)
    private val purchase = TdApi.CollectibleItemInfo(1700000000, "USD", 12345, "TON", 1250000000, "https://fragment.com/username/alice")

    @Implements(com.pixelgram.android.pixel.PixelRemote::class, isInAndroidSdk = false)
    class NoRemoteNetwork {
        @Implementation fun refresh() {}
    }

    @After fun close() {
        graph.scope.cancel()
    }

    private fun show(content: @Composable () -> Unit) {
        rule.setContent {
            PixelTheme(AppearanceSettings(themeMode = ThemeMode.Dark, dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    Surface { content() }
                }
            }
        }
    }

    private fun capture(name: String) {
        val folder = File(System.getProperty("screens.dir"), "username").apply { mkdirs() }
        val dialogBitmap = rule.runOnIdle {
            org.robolectric.shadows.ShadowDialog.getLatestDialog()
                ?.takeIf { it.isShowing }
                ?.let { requireNotNull(it.window).decorView.drawToBitmap() }
        }
        val image = dialogBitmap
            ?: rule.onNode(isRoot() and hasAnyDescendant(hasTestTag("UsernameHeader")))
                .captureToImage().asAndroidBitmap()
        File(folder, "$name.png").outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun ordinaryUsernameHasTheSameHeaderAndCopiesTheActualLink() {
        graph.td.offlineReply = { request -> if (request is TdApi.GetCollectibleItemInfo) TdApi.Error(400, "COLLECTIBLE_NOT_FOUND") else null }
        var open by mutableStateOf(true)
        show { if (open) UsernameSheet(graph, " @Alice ", TdApi.MessageSenderUser(1)) { open = false } }
        rule.onNodeWithText("@Alice").assertIsDisplayed()
        rule.waitUntil(5000) { rule.onAllNodesWithText("Username").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Purchased").assertDoesNotExist()
        rule.onNodeWithText("Color").assertDoesNotExist()
        rule.onNodeWithText("Learn more").assertDoesNotExist()
        capture("plain")
        rule.onNodeWithText("Copy link").performClick()
        rule.waitUntil(5000) { !open }
        assertEquals("https://t.me/Alice", context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text.toString())
    }

    @Test fun collectibleUsesTdlibDatePriceAndFragmentUrl() {
        var opened: String? = null
        show {
            UsernameSheet("alice", UsernameOwner(1, "Alice", null, null), { purchase }, {}, { opened = it }, {})
        }
        rule.waitUntil(5000) { rule.onAllNodesWithText("Purchased").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Collectible username").assertIsDisplayed()
        rule.onNodeWithText(DateFormat.getDateInstance(DateFormat.LONG).format(Date(1700000000L * 1000)), useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("1.25 TON ≈ $123.45", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Learn more").performClick()
        assertEquals(purchase.url, opened)
        capture("collectible")
    }

    @Test fun switchingNamesClearsOldPurchaseAndCancelsTheOldLookup() {
        var name by mutableStateOf("first")
        val second = CompletableDeferred<TdApi.CollectibleItemInfo>()
        val third = CompletableDeferred<TdApi.CollectibleItemInfo>()
        val secondStarted = AtomicBoolean()
        val thirdStarted = AtomicBoolean()
        var copied: String? = null
        show {
            UsernameSheet(name, null, { selected -> when (selected) {
                "first" -> purchase
                "second" -> {
                    secondStarted.set(true)
                    second.await()
                }
                else -> {
                    thirdStarted.set(true)
                    third.await()
                }
            } }, { copied = it }, {}, {})
        }
        rule.waitUntil(5000) { rule.onAllNodesWithText("Purchased").fetchSemanticsNodes().isNotEmpty() }
        rule.runOnIdle { name = "second" }
        rule.onNodeWithText("@second").assertIsDisplayed()
        rule.onNodeWithText("Checking username…").assertIsDisplayed()
        rule.onNodeWithText("Purchased").assertDoesNotExist()
        rule.onNodeWithText("Username").assertDoesNotExist()
        rule.onNodeWithText("Learn more").assertDoesNotExist()
        rule.waitUntil(5000) { secondStarted.get() }
        rule.runOnIdle { name = "third" }
        rule.onNodeWithText("@third").assertIsDisplayed()
        rule.onNodeWithText("Purchased").assertDoesNotExist()
        rule.waitUntil(5000) { thirdStarted.get() }
        third.completeExceptionally(TdException(TdApi.Error(400, "COLLECTIBLE_NOT_FOUND")))
        rule.waitUntil(5000) { rule.onAllNodesWithText("Username").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("@third").assertIsDisplayed()
        rule.onNodeWithText("Collectible username").assertDoesNotExist()
        second.complete(purchase)
        rule.waitForIdle()
        rule.onNodeWithText("Username").assertIsDisplayed()
        rule.onNodeWithText("Purchased").assertDoesNotExist()
        rule.onNodeWithText("Copy link").performClick()
        assertEquals("https://t.me/third", copied)
    }

    @Test fun failedLookupCanRetryWithoutPretendingTheNameIsOrdinary() {
        var attempts = 0
        show {
            UsernameSheet("alice", null, {
                attempts++
                if (attempts == 1) throw TdException(TdApi.Error(500, "TIMEOUT"))
                purchase
            }, {}, {}, {})
        }
        rule.waitUntil(5000) { rule.onAllNodesWithText("Try again").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Could not load username details").assertIsDisplayed()
        rule.onNodeWithText("Username").assertDoesNotExist()
        rule.onNodeWithText("Try again").performClick()
        rule.waitUntil(5000) { rule.onAllNodesWithText("Purchased").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(2, attempts)
    }

    @Test fun narrowCardKeepsLongNamesAndEveryPatternSymbolInsideTheHeader() {
        val name = "abcdefghijklmnopqrstuvwxyz123456"
        show {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                Box(Modifier.width(280.dp).verticalScroll(rememberScrollState())) {
                    UsernameCard(name, null, UsernameDetails.Plain)
                }
            }
        }
        val title = rule.onNodeWithText("@$name")
        val layouts = mutableListOf<TextLayoutResult>()
        title.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertFalse(layouts.single().hasVisualOverflow)
        val header = rule.onNodeWithTag("UsernameHeader").fetchSemanticsNode().boundsInRoot
        val text = title.fetchSemanticsNode().boundsInRoot
        assertEquals(header.center.x, text.center.x, 1f)
        repeat(20) { index ->
            val symbol = rule.onNodeWithTag("UsernamePattern$index", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertTrue("Symbol $index must fit: $symbol in $header", symbol.left >= header.left && symbol.right <= header.right && symbol.top >= header.top && symbol.bottom <= header.bottom)
        }
        capture("narrow-large-font")
    }

    @Test fun selfAndBotRowsOpenCardsAndSelfStillHasEditInTheLongPressMenu() {
        val stack = mutableListOf<NavKey>(MainKey)
        val navigator = Navigator(stack)
        var self by mutableStateOf(true)
        var selected: String? = null
        val user = UserInfo(1, "Alice", "", "alice", "", false, 0, 0, premium = false, verified = false, bot = false)
        show {
            Box(Modifier.fillMaxSize()) {
                UserInfoRows(graph, 1, user.copy(bot = !self), null, self, listOf("alice"), null, false, null,
                    onUsername = { selected = it }, onQr = {}, onNoteChanged = {}, onEditUsername = { navigator.open(UsernameKey) })
            }
        }
        rule.onNode(hasText("@alice") and hasClickAction()).performClick()
        assertEquals("alice", selected)
        assertEquals(listOf(MainKey), stack)
        rule.onNode(hasText("@alice") and hasClickAction()).performTouchInput { longClick() }
        rule.onNodeWithText("Edit").performClick()
        assertEquals(UsernameKey, stack.last())
        rule.runOnIdle { self = false; selected = null }
        rule.onNode(hasText("@alice") and hasClickAction()).performClick()
        assertEquals("alice", selected)
    }
}
