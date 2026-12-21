package com.pixelgram.android

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.view.drawToBitmap
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.feature.chat.DocumentRow
import com.pixelgram.android.feature.pixel.PacksPage
import com.pixelgram.android.settings.IconPack
import com.pixelgram.android.settings.ThemeMode
import com.pixelgram.android.ui.components.Notice
import com.pixelgram.android.ui.icons.iconPack
import com.pixelgram.android.ui.theme.PixelTheme
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "ru-w320dp-h700dp-xhdpi", application = Application::class)
class PackPreviewTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val temp = TemporaryFolder()

    @Test fun chatDocumentPreviewsBeforeInstallingAndRejectsDuplicates() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val graph = AppGraph(context, offline = true)
        val file = System.getenv("PIXELGRAM_PACK")?.let { File(it) } ?: temp.iconPack("Test icons")
        val doc = TdApi.Document().apply {
            fileName = file.name
            document = TdApi.File().apply {
                id = 81
                size = file.length()
                local = TdApi.LocalFile().apply { path = "" }
                remote = TdApi.RemoteFile()
            }
        }
        graph.td.offlineReply = { request ->
            if (request is TdApi.DownloadFile && request.fileId == 81 && request.synchronous) {
                TdApi.File().apply { local = TdApi.LocalFile().apply { path = file.path; isDownloadingCompleted = true } }
            } else null
        }
        rule.setContent {
            PixelTheme(graph.appearance.state.value.copy(themeMode = ThemeMode.Dark, dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    Surface { DocumentRow(doc, androidx.compose.material3.MaterialTheme.colorScheme.onSurface) }
                }
            }
        }
        val install = context.getString(R.string.update_install)
        val warning = context.getString(R.string.pixel_icons_incomplete)
        rule.onNodeWithText(file.name).performClick()
        rule.waitUntil(10000) { rule.onAllNodesWithText(install).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(2100)
        check(graph.iconPacks.installed.isEmpty())
        if (System.getenv("PIXELGRAM_PACK") == null) rule.onNodeWithText(warning).assertIsDisplayed()
        val dir = File(System.getProperty("screens.dir") ?: "build/screens").apply { mkdirs() }
        rule.onNodeWithText(install).assertIsDisplayed()
        val sheet = rule.runOnIdle { requireNotNull(ShadowDialog.getLatestDialog().window).decorView.drawToBitmap() }
        File(dir, "icon-installer.png").outputStream().use {
            sheet.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        rule.onNodeWithText(install).performClick()
        rule.waitUntil(5000) { rule.onAllNodesWithText(install).fetchSemanticsNodes().isEmpty() && graph.appearance.state.value.customIconPack != null }
        check(Notice.text == context.getString(R.string.pixel_icons_installed)) { "Notice: ${Notice.text}" }
        rule.onNodeWithText(warning).assertDoesNotExist()
        rule.runOnIdle {
            doc.document.local.path = file.path
            doc.document.local.isDownloadingCompleted = true
            graph.td.emit(TdApi.UpdateFile(doc.document))
        }
        rule.waitUntil(5000) { graph.store.snapshot.value.files[81] == file.path }
        rule.onNodeWithText(file.name).performClick()
        rule.waitUntil(5000) { rule.runOnIdle { Notice.text == context.getString(R.string.pixel_icons_duplicate) } }
        rule.onNodeWithText(install).assertDoesNotExist()
        check(graph.iconPacks.installed.size == 1)
    }

    @Config(qualifiers = "ru-w412dp-h1000dp-xhdpi")
    @Test fun roundedSettingAnimatesInBothDirections() {
        val graph = AppGraph(ApplicationProvider.getApplicationContext<Application>(), offline = true)
        val context = ApplicationProvider.getApplicationContext<Application>()
        val prefs = androidx.compose.runtime.mutableStateOf(graph.appearance.state.value.copy(iconPack = IconPack.Solar))
        rule.setContent {
            PixelTheme(prefs.value) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    Surface { PacksPage(prefs.value, {}, update = { change -> prefs.value = change(prefs.value) }) }
                }
            }
        }
        val rounded = rule.onNodeWithText(context.getString(R.string.pixel_icons_rounded))
        val below = rule.onNodeWithText(context.getString(R.string.pixel_custom_packs))
        fun top() = below.fetchSemanticsNode().boundsInRoot.top
        rounded.assertDoesNotExist()
        val collapsed = top()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Material").performClick()
        fun frames() = List(12) {
            rule.mainClock.advanceTimeByFrame()
            top()
        }
        val opening = frames()
        rule.mainClock.advanceTimeBy(1000)
        rounded.assertIsDisplayed()
        val expanded = top()
        check(opening.any { it > collapsed && it < expanded }) { "opening $opening, range $collapsed..$expanded" }
        rule.onNodeWithText("Solar").performClick()
        val closing = frames()
        check(closing.any { it > collapsed && it < expanded }) { "closing $closing, range $collapsed..$expanded" }
        rule.mainClock.autoAdvance = true
        rounded.assertDoesNotExist()
    }

    @Test fun switchBetweenInstalledAndBuiltInPacks() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val graph = AppGraph(context, offline = true)
        val file = System.getenv("PIXELGRAM_PACK")?.let { File(it) } ?: temp.iconPack("Test icons")
        runBlocking { graph.iconPacks.install(Uri.fromFile(file)) { true } }
        val imported = graph.iconPacks.installed.values.single()
        rule.waitUntil(5000) { graph.appearance.state.value.customIconPack == imported.id }
        rule.setContent {
            val prefs = graph.appearance.state.collectAsState().value
            PixelTheme(prefs.copy(dynamicColor = false)) {
                CompositionLocalProvider(LocalGraph provides graph) {
                    Surface { PacksPage(prefs, {}, update = graph.appearance::update) }
                }
            }
        }
        rule.mainClock.advanceTimeBy(800)
        val list = rule.onNode(hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange))
        list.performScrollToNode(hasText(imported.name))
        val row = rule.onNodeWithText(imported.name)
        row.performScrollTo().assertIsSelected()
        val addButton = rule.onNodeWithContentDescription(context.getString(R.string.pixel_import_icons)).assertIsDisplayed()
        check(row.fetchSemanticsNode().boundsInRoot.bottom <= addButton.fetchSemanticsNode().boundsInRoot.top)
        val dir = File(System.getProperty("screens.dir") ?: "build/screens").apply { mkdirs() }
        File(dir, "icon-packs.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        list.performScrollToNode(hasText("Solar"))
        rule.onNodeWithText("Solar").performScrollTo().assertIsNotSelected().performClick()
        rule.waitUntil(5000) { graph.appearance.state.value.let { it.iconPack == IconPack.Solar && it.customIconPack == null } }
        rule.onNodeWithText("Solar").assertIsSelected()
        list.performScrollToNode(hasText(imported.name))
        row.performScrollTo().assertIsNotSelected().performClick()
        rule.waitUntil(5000) { graph.appearance.state.value.customIconPack == imported.id }
        row.assertIsSelected().performClick()
        rule.waitForIdle()
        list.performScrollToNode(hasText("Solar"))
        rule.onNodeWithText("Solar").assertIsNotSelected()
        list.performScrollToNode(hasText(imported.name))
        row.performScrollTo().assertIsSelected()
        row.performTouchInput { longClick() }
        rule.onNodeWithText(context.getString(R.string.action_delete)).performClick()
        rule.onNodeWithText(context.getString(R.string.action_remove)).performClick()
        rule.waitUntil(5000) { graph.iconPacks.installed.isEmpty() && graph.appearance.state.value.customIconPack == null }
        row.assertDoesNotExist()
    }
}
