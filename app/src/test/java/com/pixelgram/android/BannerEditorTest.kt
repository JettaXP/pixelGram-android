package com.pixelgram.android

import android.app.Application
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.core.app.ActivityOptionsCompat
import androidx.core.view.drawToBitmap
import com.pixelgram.android.feature.profile.BannerEditorContent
import com.pixelgram.android.feature.profile.ProfileBannerEditor
import com.pixelgram.android.feature.profile.ProfileScreen
import com.pixelgram.android.nav.MainKey
import com.pixelgram.android.nav.Navigator
import com.pixelgram.android.pixel.BannerFraming
import com.pixelgram.android.settings.AppearanceSettings
import com.pixelgram.android.settings.ThemeMode
import com.pixelgram.android.ui.theme.PixelTheme
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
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
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "ru-w412dp-h915dp-xhdpi", application = Application::class, shadows = [BannerEditorTest.NoRemoteNetwork::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BannerEditorTest {
    @get:Rule val rule = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val graph = AppGraph(context, offline = true)
    private val picker = object : ActivityResultRegistry() {
        var request = 0
        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
            request = requestCode
        }
    }
    private val pickerOwner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = picker
    }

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
                CompositionLocalProvider(LocalGraph provides graph, LocalActivityResultRegistryOwner provides pickerOwner) { Surface { content() } }
            }
        }
    }

    private fun capture(name: String) {
        val folder = File(System.getProperty("screens.dir"), "banners").apply { mkdirs() }
        val bitmap = rule.runOnIdle {
            ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView?.drawToBitmap()
        } ?: rule.onRoot().captureToImage().asAndroidBitmap()
        File(folder, "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun image(): Bitmap = Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888).apply {
        val pixels = IntArray(width * height) { index ->
            val x = index % width
            val y = index / width
            android.graphics.Color.rgb(30 + x * 90 / width, 70 + y * 100 / height, 120 + x * 70 / width)
        }
        setPixels(pixels, 0, width, 0, 0, width, height)
    }

    @Test fun selectedPhotoCanBeFramedAndSavedAndFailureKeepsItAvailable() {
        var selected by mutableStateOf<Bitmap?>(null)
        var framing by mutableStateOf(BannerFraming())
        var error by mutableStateOf<String?>(null)
        var saves = 0
        show {
            BannerEditorContent("Алиса", 1, null, null, selected, framing, false, false, error,
                onChoose = { selected = image() }, onFraming = { framing = it },
                onSave = { saves++; error = "Не удалось сохранить баннер. Проверьте соединение и попробуйте ещё раз." }, onRemove = {}, onDismiss = {})
        }
        rule.onNodeWithText("Сохранить баннер").assertIsNotEnabled()
        rule.onNodeWithText("Выбрать фото").performClick()
        rule.onNodeWithContentDescription("Предпросмотр баннера").assertIsDisplayed()
        rule.onNodeWithContentDescription("Кадрирование").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(0.8f) }
        rule.runOnIdle { assertEquals(0.8f, framing.y, 0.01f) }
        val bounds = rule.onNodeWithTag("BannerPreview").fetchSemanticsNode().boundsInRoot
        assertEquals(3f, bounds.width / bounds.height, 0.01f)
        capture("editor-photo-dark")
        rule.onNodeWithText("Сохранить баннер").assertIsEnabled().performClick()
        assertEquals(1, saves)
        rule.onNodeWithText(error!!).assertIsDisplayed()
        rule.onNodeWithContentDescription("Предпросмотр баннера").assertIsDisplayed()
        rule.onNodeWithText("Сохранить баннер").assertIsEnabled()
    }

    @Test fun savingDisablesImageFramingRemovalAndDuplicateSends() {
        show {
            BannerEditorContent("Алиса", 1, null, File(context.cacheDir, "current-banner.jpg"), image(), BannerFraming(), false, true, null,
                onChoose = { fail("Cannot choose while saving") }, onFraming = { fail("Cannot crop while saving") },
                onSave = { fail("Cannot send twice") }, onRemove = { fail("Cannot remove while saving") }, onDismiss = {})
        }
        rule.onNodeWithText("Выбрать другое фото").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Кадрирование").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Масштаб").assertIsNotEnabled()
        rule.onNodeWithText("Сохранение…").assertIsNotEnabled()
        rule.onNodeWithText("Удалить баннер").assertIsNotEnabled()
        rule.onNodeWithText("Отмена").assertIsNotEnabled()
    }

    @Test fun bannerEditorOpensOnlyFromOwnProfile() {
        DemoData.fill(graph)
        rule.waitUntil(5000) { graph.store.snapshot.value.users[1L] != null && graph.store.snapshot.value.users[2L] != null }
        var own by mutableStateOf(true)
        show {
            key(own) { ProfileScreen(graph, if (own) 1L else 2L, 0, Navigator(mutableListOf(MainKey))) }
        }
        rule.onNodeWithText("Баннер").assertIsDisplayed().performClick()
        rule.onNodeWithText("Выбрать фото").assertIsDisplayed()
        rule.onNodeWithText("Отмена").performClick()
        rule.runOnIdle { own = false }
        rule.onNodeWithText("Баннер").assertDoesNotExist()
    }

    @Test @Config(sdk = [26]) fun realEditorKeepsPhotoAfterSendFailureAndPersistsOnlyAfterRetrySucceeds() {
        DemoData.fill(graph)
        rule.waitUntil(5000) { graph.store.snapshot.value.meId == 1L }
        val source = File.createTempFile("banner-picker-", ".jpg", context.cacheDir)
        source.outputStream().use { image().compress(Bitmap.CompressFormat.JPEG, 95, it) }
        val sends = CopyOnWriteArrayList<TdApi.SendMessage>()
        var failSend = true
        graph.td.offlineReply = { request ->
            when (request) {
                is TdApi.SearchPublicChat -> TdApi.Chat().apply { id = 842 }
                is TdApi.SendMessage -> {
                    sends += request
                    if (failSend) TdApi.Error(500, "UPLOAD_FAILED") else TdApi.Message()
                }
                else -> null
            }
        }
        var dismissed = false
        show { ProfileBannerEditor(graph, 1L) { dismissed = true } }
        rule.onNodeWithText("Выбрать фото").performClick()
        rule.runOnIdle { assertTrue(picker.request != 0); picker.dispatchResult(picker.request, Activity.RESULT_OK, Intent().setData(Uri.fromFile(source))) }
        rule.waitUntil(5000) { rule.onAllNodesWithText("Выбрать другое фото").fetchSemanticsNodes().isNotEmpty() }
        capture("editor-sheet-photo")
        rule.onNodeWithText("Сохранить баннер").performScrollTo().performClick()
        val failure = context.getString(R.string.banner_save_failed)
        rule.waitUntil(5000) { rule.onAllNodesWithText(failure).fetchSemanticsNodes().isNotEmpty() }
        rule.runOnIdle { assertFalse(dismissed); assertNull(graph.remote.banners.value[1L]); failSend = false }
        rule.onNodeWithText("Выбрать другое фото").assertIsEnabled()
        rule.onNodeWithText("Сохранить баннер").performScrollTo().performClick()
        rule.waitUntil(5000) { dismissed }
        val saved = requireNotNull(graph.remote.banners.value[1L])
        assertTrue(saved.isFile)
        assertTrue(saved.length() in 1..500 * 1024L)
        assertEquals(2, sends.size)
        assertEquals("/banner", (sends.last().inputMessageContent as TdApi.InputMessageDocument).caption.text)
        assertNotEquals(saved.absolutePath, ((sends.last().inputMessageContent as TdApi.InputMessageDocument).document.document as TdApi.InputFileLocal).path)
        source.delete()
    }

    @Test fun realEditorConfirmsRemovalAndKeepsCurrentBannerOnSendFailure() {
        DemoData.fill(graph)
        rule.waitUntil(5000) { graph.store.snapshot.value.meId == 1L }
        val source = File.createTempFile("banner-current-", ".jpg", context.cacheDir).apply { writeText("current banner") }
        runBlocking { graph.remote.setBanner(1L, source) }
        val saved = graph.remote.banners.value[1L]
        val sends = CopyOnWriteArrayList<TdApi.SendMessage>()
        var failSend = true
        graph.td.offlineReply = { request ->
            when (request) {
                is TdApi.SearchPublicChat -> TdApi.Chat().apply { id = 842 }
                is TdApi.SendMessage -> {
                    sends += request
                    if (failSend) TdApi.Error(500, "REMOVE_FAILED") else TdApi.Message()
                }
                else -> null
            }
        }
        var dismissed = false
        show { ProfileBannerEditor(graph, 1L) { dismissed = true } }
        rule.onNodeWithText("Удалить баннер").performScrollTo().performClick()
        rule.onNodeWithText(context.getString(R.string.banner_remove_confirm)).assertIsDisplayed()
        rule.onAllNodesWithText("Отмена").onLast().performClick()
        assertTrue(sends.isEmpty())
        rule.onNodeWithText("Удалить баннер").performScrollTo().performClick()
        rule.onNodeWithText(context.getString(R.string.action_delete)).performClick()
        rule.waitUntil(5000) { rule.onAllNodesWithText(context.getString(R.string.banner_save_failed)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(saved, graph.remote.banners.value[1L])
        assertFalse(dismissed)
        rule.runOnIdle { failSend = false }
        rule.onNodeWithText("Удалить баннер").performScrollTo().performClick()
        rule.onNodeWithText(context.getString(R.string.action_delete)).performClick()
        rule.waitUntil(5000) { dismissed }
        assertNull(graph.remote.banners.value[1L])
        assertEquals(2, sends.size)
        assertEquals("/remove", (sends.last().inputMessageContent as TdApi.InputMessageText).text.text)
        source.delete()
    }

    @Test fun largeTextOnNarrowScreenKeepsThePreviewAndActionsReachable() {
        val photo = image()
        var saved = false
        show {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.8f)) {
                Box(Modifier.width(300.dp)) {
                    BannerEditorContent("Алиса", 1, null, null, photo, BannerFraming(), false, false, null,
                        onChoose = {}, onFraming = {}, onSave = { saved = true }, onRemove = {}, onDismiss = {})
                }
            }
        }
        rule.onNodeWithContentDescription("Предпросмотр баннера").assertIsDisplayed()
        capture("editor-narrow-large-font")
        rule.onNodeWithText("Сохранить баннер").performScrollTo().assertIsDisplayed().performClick()
        assertTrue(saved)
    }

    @Test fun photoZoomsWithPinchAndSliderAndReturnsToFit() {
        val photo = image()
        var framing by mutableStateOf(BannerFraming())
        show {
            BannerEditorContent("Алиса", 1, null, null, photo, framing, false, false, null,
                onChoose = {}, onFraming = { framing = it }, onSave = {}, onRemove = {}, onDismiss = {})
        }
        val preview = rule.onNodeWithTag("BannerPreview")
        preview.performTouchInput {
            pinch(center.copy(x = center.x - 24f), center.copy(x = center.x + 24f),
                center.copy(x = center.x - 110f), center.copy(x = center.x + 110f), 400)
        }
        rule.runOnIdle { assertTrue("Pinch must zoom the photo", framing.zoom > 1.5f) }
        val before = framing
        preview.performTouchInput { swipe(center, center.copy(x = center.x + 70f), 400) }
        rule.runOnIdle { assertTrue("Drag must move the zoomed photo", framing.x < before.x) }
        rule.onNodeWithContentDescription("Масштаб").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(1f) }
        rule.runOnIdle { assertEquals(1f, framing.zoom, 0.001f) }
    }
}
