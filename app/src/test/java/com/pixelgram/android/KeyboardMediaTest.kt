package com.pixelgram.android

import android.app.Application
import android.content.ClipDescription
import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputContentInfo
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.feature.chat.CaptionMediaField
import com.pixelgram.android.feature.chat.KeyboardKind
import com.pixelgram.android.feature.chat.KeyboardMediaField
import com.pixelgram.android.feature.chat.KeyboardPolicy
import com.pixelgram.android.td.TdClient
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyboardMediaTest {
    @get:Rule val rule = createComposeRule()

    @Test fun mediaIsScopedToComposerAndPhotoCaptions() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val received = mutableListOf<String>()
        val sticker = ClipDescription("Sticker", arrayOf("image/png"))
        val photo = ClipDescription("Screenshot", arrayOf("image/png"))
        val gif = ClipDescription("GIF", arrayOf("image/gif"))
        val uri = Uri.parse("content://keyboard/image")
        val bytes = ByteArrayOutputStream().apply {
            Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, this)
        }.toByteArray()
        lateinit var view: View
        rule.setContent {
            view = LocalView.current
            Column {
                KeyboardMediaField(KeyboardPolicy(true, true), {
                    received.add(if (it.content is TdApi.InputMessageSticker) "sticker" else "preview")
                }) {
                    BasicTextField("", {}, Modifier.testTag("composer"))
                }
                CaptionMediaField({ received.add(File(it).extension) }) {
                    OutlinedTextField("caption", {}, Modifier.testTag("caption"))
                }
                BasicTextField("title", {}, Modifier.testTag("title"))
            }
        }
        fun focus(tag: String) {
            rule.onNodeWithTag(tag).performClick()
            rule.waitForIdle()
        }
        fun paste(description: ClipDescription, data: ByteArray = bytes): Boolean = rule.runOnIdle {
            shadowOf(ctx.contentResolver).registerInputStream(uri, data.inputStream())
            val connection = requireNotNull(view.onCreateInputConnection(EditorInfo()))
            connection.commitContent(InputContentInfo(uri, description, null), 0, null)
        }
        focus("composer")
        assertTrue(paste(photo))
        rule.waitUntil(10000) { received.size == 1 }
        assertTrue(paste(sticker))
        rule.waitUntil(10000) { received.size == 2 }
        val webp = ClipDescription("image", arrayOf("image/webp"))
        val picture = ByteArrayOutputStream().apply {
            Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.WEBP_LOSSY, 90, this)
        }.toByteArray()
        assertTrue(paste(webp, picture))
        rule.waitUntil(10000) { received.size == 3 }
        focus("caption")
        assertFalse(paste(webp, picture))
        assertFalse(paste(gif))
        assertFalse(paste(sticker))
        assertTrue(paste(photo))
        rule.waitUntil(10000) { received.size == 4 }
        focus("title")
        assertFalse(paste(photo))
        assertFalse(paste(sticker))
        assertEquals(listOf("preview", "sticker", "preview", "png"), received)
        assertEquals(KeyboardKind.Gif, KeyboardPolicy(true, true).kind(gif))
        assertNull(KeyboardPolicy(true, false).kind(ClipDescription("WebP", arrayOf("image/webp"))))
        assertNull(KeyboardPolicy(false, true).kind(photo))
    }

    @Test fun onlySuccessfulKeyboardAnimationIsSaved() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val client = TdClient(ApplicationProvider.getApplicationContext(), scope, offline = true)
        val saved = mutableListOf<Int>()
        client.offlineReply = { request ->
            when (request) {
                is TdApi.SendMessage -> TdApi.Message().apply {
                    chatId = 42
                    id = 100
                    sendingState = TdApi.MessageSendingStatePending()
                }
                is TdApi.AddSavedAnimation -> {
                    saved.add((request.animation as TdApi.InputFileId).id)
                    TdApi.Ok()
                }
                else -> TdApi.Ok()
            }
        }
        val sent = TdApi.Message().apply {
            chatId = 42
            content = TdApi.MessageAnimation().apply {
                animation = TdApi.Animation().apply {
                    mimeType = "video/mp4"
                    animation = TdApi.File().apply { id = 321 }
                }
            }
        }
        try {
            client.sendAndSaveAnimation(TdApi.SendMessage().apply { chatId = 42 })
            client.emit(TdApi.UpdateMessageSendSucceeded(sent, 99))
            assertTrue(saved.isEmpty())
            client.emit(TdApi.UpdateMessageSendSucceeded(sent, 100))
            client.emit(TdApi.UpdateMessageSendSucceeded(sent, 100))
            assertEquals(listOf(321), saved)
        } finally {
            scope.cancel()
        }
    }
}
