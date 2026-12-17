package com.pixelgram.android.feature.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.pixelgram.android.LocalGraph
import com.pixelgram.android.R
import com.pixelgram.android.td.MessageEffects
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.drinkless.tdlib.TdApi

@Composable
internal fun MessageEffectBadge(
    message: UiMessage,
    files: Map<Int, String>,
    onNeedFile: (Int) -> Unit,
    visible: Boolean,
    autoPlay: Boolean,
    onPlayed: () -> Unit,
) {
    val graph = LocalGraph.current
    val effect by produceState<TdApi.MessageEffect?>(null, graph, message.effectId) {
        value = try {
            MessageEffects.load(graph.td, message.effectId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
    val loaded = effect ?: return
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val focused = LocalWindowInfo.current.isWindowFocused
    val active = visible && focused && lifecycle == Lifecycle.State.RESUMED
    var playback by remember(message.chatId, message.id, message.effectId) { mutableIntStateOf(0) }
    var sequence by remember(message.chatId, message.id, message.effectId) { mutableIntStateOf(0) }
    LaunchedEffect(autoPlay, active, loaded, message.pending, message.failed) {
        if (autoPlay && active && !message.pending && !message.failed) {
            playback = ++sequence
            onPlayed()
        }
    }
    LaunchedEffect(active) { if (!active) playback = 0 }
    val description = stringResource(R.string.send_effect_title) + ": " + loaded.emoji
    Surface(
        onClick = { if (active) playback = ++sequence },
        shape = CircleShape,
        color = Color.Transparent,
        modifier = Modifier.size(20.dp).semantics { contentDescription = description },
    ) {
        Box(contentAlignment = Alignment.Center) {
            val icon = loaded.staticIcon
            val iconFile = icon?.sticker
            val iconReady = iconFile != null && (files[iconFile.id] != null || iconFile.local.isDownloadingCompleted && iconFile.local.path.isNotBlank())
            if (iconFile != null && !iconReady) LaunchedEffect(iconFile.id) { onNeedFile(iconFile.id) }
            if (icon != null && iconReady) StickerView(icon, files, onNeedFile, Modifier.size(18.dp), video = false, still = true)
            else Text(loaded.emoji, style = MaterialTheme.typography.labelLarge)
        }
    }
    val animation = remember(loaded) { loaded.animation() }
    if (playback != 0 && animation != null && active) {
        val run = playback
        LaunchedEffect(run) { delay(8000); if (playback == run) playback = 0 }
        Popup(
            popupPositionProvider = remember(message.outgoing) { EffectPosition(message.outgoing) },
            properties = PopupProperties(focusable = false, clippingEnabled = false),
        ) {
            androidx.compose.runtime.key(run) {
                OneShotSticker(
                    animation,
                    files,
                    onNeedFile,
                    1,
                    Modifier.size(280.dp).graphicsLayer { if (!message.outgoing) scaleX = -1f },
                    fallback = null,
                    onEnd = { if (playback == run) playback = 0 },
                )
            }
        }
    }
}

private fun TdApi.MessageEffect.animation(): TdApi.Sticker? = when (val effect = type) {
    is TdApi.MessageEffectTypeEmojiReaction -> effect.effectAnimation
    is TdApi.MessageEffectTypePremiumSticker -> (effect.sticker.fullType as? TdApi.StickerFullTypeRegular)?.premiumAnimation?.let { file ->
        TdApi.Sticker().apply {
            width = 512
            height = 512
            emoji = this@animation.emoji
            format = TdApi.StickerFormatTgs()
            sticker = file
        }
    }
    else -> null
}

private class EffectPosition(private val outgoing: Boolean) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = if (outgoing) anchorBounds.right - popupContentSize.width else anchorBounds.left
        val y = anchorBounds.bottom - popupContentSize.height
        return IntOffset(
            x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)),
        )
    }
}
