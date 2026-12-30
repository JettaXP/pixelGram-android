package com.pixelgram.android.feature.chat

import android.content.ClipDescription
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputContentInfo
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import com.pixelgram.android.R
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi

internal enum class KeyboardKind { Photo, Gif, Sticker, WebP }

internal data class KeyboardPolicy(val photos: Boolean, val animations: Boolean) {
    val types = buildList {
        if (photos) addAll(listOf("image/jpeg", "image/jpg", "image/png", "image/heic", "image/heif"))
        if (animations) addAll(listOf("image/gif", "image/webp"))
    }.toTypedArray()

    fun kind(description: ClipDescription): KeyboardKind? {
        val mimes = List(description.mimeTypeCount) { description.getMimeType(it).lowercase() }
        return when {
            "image/gif" in mimes -> KeyboardKind.Gif.takeIf { animations }
            description.label?.contains("sticker", ignoreCase = true) == true ||
                description.label?.contains("стикер", ignoreCase = true) == true ->
                KeyboardKind.Sticker.takeIf { animations && mimes.any { it == "image/webp" || it == "image/png" } }
            "image/webp" in mimes -> KeyboardKind.WebP.takeIf { animations }
            else -> KeyboardKind.Photo.takeIf { photos && mimes.any { it in types } }
        }
    }
}

internal data class KeyboardMedia(val file: File, val content: TdApi.InputMessageContent? = null)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun KeyboardMediaField(
    policy: KeyboardPolicy,
    receive: (KeyboardMedia) -> Boolean,
    destination: Any? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val queue = remember { Mutex() }
    val latest = rememberUpdatedState(receive)
    val currentDestination = rememberUpdatedState(destination)
    val currentPolicy = rememberUpdatedState(policy)
    val interceptor = remember(context, policy, destination) {
        PlatformTextInputInterceptor { request, next ->
            val session = currentCoroutineContext()
            next.startInputMethod { attrs ->
                val base = request.createInputConnection(attrs)
                attrs.contentMimeTypes = policy.types
                object : InputConnectionWrapper(base, false) {
                    override fun commitContent(info: InputContentInfo, flags: Int, opts: android.os.Bundle?): Boolean {
                        val kind = policy.kind(info.description) ?: return false
                        if (!session.isActive || !scope.isActive || currentDestination.value !== destination || currentPolicy.value != policy || info.contentUri.scheme != "content") return false
                        val grant = flags and InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION != 0
                        if (grant && runCatching { info.requestPermission() }.isFailure) return false
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            try {
                                queue.withLock {
                                    val media = withContext(Dispatchers.IO) { readKeyboardMedia(context, info.contentUri, kind, policy.photos) }
                                    if (currentDestination.value !== destination || currentPolicy.value != policy || !latest.value(media)) media.file.delete()
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                Toast.makeText(context, R.string.keyboard_media_error, Toast.LENGTH_SHORT).show()
                            } finally {
                                if (grant) runCatching { info.releasePermission() }
                            }
                        }
                        return true
                    }
                }
            }
        }
    }
    InterceptPlatformTextInput(interceptor, content)
}

private const val MaxKeyboardBytes = 32 * 1024 * 1024

private fun readKeyboardMedia(context: Context, uri: Uri, kind: KeyboardKind, photos: Boolean): KeyboardMedia {
    require(uri.scheme == "content")
    val file = File.createTempFile("send-ime-", ".tmp", context.cacheDir)
    try {
        requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
            file.outputStream().use { output ->
                val buffer = ByteArray(32768)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MaxKeyboardBytes)
                    output.write(buffer, 0, count)
                }
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        require(width > 0 && height > 0 && width.toLong() * height <= 64000000L)
        if (kind == KeyboardKind.WebP) require(bounds.outMimeType == "image/webp")
        return when {
            kind == KeyboardKind.Photo || (kind == KeyboardKind.WebP && maxOf(width, height) >= 800) -> {
                require(photos)
                val suffix = when (bounds.outMimeType) {
                    "image/webp" -> {
                        require(kind == KeyboardKind.WebP)
                        "webp"
                    }
                    "image/jpeg" -> "jpg"
                    "image/png" -> "png"
                    "image/heif", "image/heic" -> "heic"
                    else -> error("Unsupported photo")
                }
                val photo = File(file.parentFile, "${file.nameWithoutExtension}.$suffix")
                check(file.renameTo(photo))
                KeyboardMedia(photo)
            }
            kind == KeyboardKind.Gif -> {
                require(bounds.outMimeType == "image/gif" && width.toLong() * height <= 4096L * 4096)
                encodeKeyboardGif(file)
            }
            else -> {
                require(bounds.outMimeType == "image/webp" || bounds.outMimeType == "image/png")
                val options = BitmapFactory.Options().apply { inSampleSize = 1 }
                while (maxOf(width, height) / options.inSampleSize > 1024) {
                    options.inSampleSize = options.inSampleSize * 2
                }
                val bitmap = requireNotNull(BitmapFactory.decodeFile(file.path, options))
                val longest = maxOf(bitmap.width, bitmap.height)
                val scaled = Bitmap.createScaledBitmap(bitmap, (bitmap.width * 512 / longest).coerceAtLeast(1), (bitmap.height * 512 / longest).coerceAtLeast(1), true)
                val webp = File(file.parentFile, "${file.nameWithoutExtension}.webp")
                val format = if (android.os.Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
                webp.outputStream().use { check(scaled.compress(format, 90, it)) }
                val sticker = TdApi.InputSticker(TdApi.InputFileLocal(webp.path), null, scaled.width, scaled.height)
                scaled.recycle()
                if (scaled !== bitmap) bitmap.recycle()
                KeyboardMedia(webp, TdApi.InputMessageSticker(sticker, ""))
            }
        }
    } finally {
        file.delete()
    }
}

@Composable
internal fun CaptionMediaField(addPhoto: ((String) -> Boolean)?, content: @Composable () -> Unit) {
    KeyboardMediaField(KeyboardPolicy(addPhoto != null, false), { addPhoto?.invoke(it.file.path) == true }, content = content)
}
