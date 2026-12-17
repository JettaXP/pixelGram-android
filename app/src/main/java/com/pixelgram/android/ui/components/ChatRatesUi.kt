package com.pixelgram.android.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.pixelgram.android.util.ChatAmount
import com.pixelgram.android.util.ChatRates
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.settings.AppearanceSettings
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.async
import java.math.BigDecimal

internal class RateContext(
    val home: String,
    val highlight: Boolean,
    val suggest: Boolean,
    val convert: suspend (ChatAmount, String) -> BigDecimal? = ChatRates::convert,
)

private val LocalRates = compositionLocalOf<RateContext?> { null }

@Composable
internal fun ChatRatesHost(graph: AppGraph, settings: AppearanceSettings, content: @Composable () -> Unit) {
    val phones = remember(graph) { graph.store.snapshot.map { it.users[it.meId]?.phone }.distinctUntilChanged() }
    val phone by phones.collectAsState(null)
    val home = remember(phone) { ChatRates.home(phone.orEmpty()) }
    val rates = remember(graph, home, settings.chatRates, settings.inlineRates) {
        val options = graph.scope.async(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            runCatching { graph.td.send(org.drinkless.tdlib.TdApi.GetStarPaymentOptions()).options.toList() }.getOrDefault(emptyList())
        }
        RateContext(home, settings.chatRates, settings.inlineRates) { price, target ->
            val quote = if (price.code == "XTR") kotlinx.coroutines.withTimeoutOrNull(3500) { ChatRates.starQuote(price, target, options.await()) } else null
            quote ?: ChatRates.convert(price, target)
        }
    }
    ChatRatesHost(rates, content)
}

@Composable
internal fun ChatRatesHost(rates: RateContext, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalRates provides rates, content = content)
}

@Composable
internal fun rateSuggestion(text: String): String? {
    val rates = LocalRates.current ?: return null
    if (!rates.suggest || !text.endsWith('=')) return null
    val price = remember(text) { ChatRates.expression(text) } ?: return null
    val target = price.target(rates.home)
    return key(rates, text, target) {
        val suggestion by produceState<String?>(null) {
            value = rates.convert(price, target)?.let { ChatRates.answer(text, it, target) }
        }
        suggestion
    }
}

@Composable
internal fun PricedText(
    text: AnnotatedString,
    accent: Color,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    slots: List<OverlaySlot> = emptyList(),
    excluded: List<IntRange> = emptyList(),
    maxLines: Int = Int.MAX_VALUE,
    onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    val rates = LocalRates.current
    val amounts = remember(text, rates, excluded) {
        if (rates == null || !rates.highlight) emptyList() else ChatRates.amounts(text.text).filter { price ->
            text.getLinkAnnotations(price.range.first, price.range.last + 1).isEmpty() &&
                excluded.none { it.first <= price.range.last && it.last >= price.range.first }
        }
    }
    if (rates == null || amounts.isEmpty()) {
        OverlayEmojiText(text, slots, modifier, style, color, maxLines, overflow = TextOverflow.Ellipsis, onTextLayout = onTextLayout)
        return
    }
    var selected by remember(text, rates, amounts) { mutableStateOf<ChatAmount?>(null) }
    val linked = remember(text, amounts, rates, accent) {
        AnnotatedString.Builder(text).apply {
            val styles = TextLinkStyles(SpanStyle(color = accent, fontWeight = FontWeight.Medium))
            for (price in amounts) {
                val action = LinkAnnotation.Clickable("amount-${price.range.first}", styles) { selected = price }
                addLink(action, price.range.first, price.range.last + 1)
            }
        }.toAnnotatedString()
    }
    var layout by remember(linked) { mutableStateOf<TextLayoutResult?>(null) }
    val press = remember { arrayOf<androidx.compose.ui.geometry.Offset?>(null) }
    Box(modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val pointer = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.firstOrNull() ?: continue
                if (pointer.pressed && !pointer.previousPressed) press[0] = pointer.position
            }
        }
    }) {
        val highlights = Modifier.drawWithCache {
            val boxes = layout?.let { result -> amounts.flatMap { result.amountBounds(it.range) } }.orEmpty()
            val radius = CornerRadius(4.dp.toPx())
            onDrawBehind {
                for (rect in boxes) drawRoundRect(accent.copy(alpha = 0.12f), rect.topLeft, rect.size, radius)
            }
        }
        OverlayEmojiText(linked, slots, highlights, style, color, maxLines, overflow = TextOverflow.Ellipsis) {
            layout = it
            onTextLayout(it)
        }
        selected?.let { price ->
            val lines = layout?.amountBounds(price.range).orEmpty()
            val anchor = press[0]?.let { p -> lines.firstOrNull { it.contains(p) }?.copy(left = p.x, right = p.x) } ?: lines.firstOrNull()
            if (anchor == null || com.pixelgram.android.feature.security.PasscodeLock.locked) {
                LaunchedEffect(price) { selected = null }
            } else key(price) {
                RatePopup(price, rates, anchor.roundToIntRect()) { selected = null }
            }
        }
    }
}

internal fun TextLayoutResult.amountBounds(range: IntRange): List<Rect> = buildList {
    if (range.isEmpty() || range.first < 0 || range.last >= layoutInput.text.length) return@buildList
    for (line in getLineForOffset(range.first)..getLineForOffset(range.last)) {
        val start = maxOf(range.first, getLineStart(line))
        val end = minOf(range.last + 1, getLineEnd(line, visibleEnd = true))
        if (start < end) add(getPathForRange(start, end).getBounds())
    }
}

internal class RatePosition(private val amount: IntRect, private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = anchorBounds.left + amount.center.x - popupContentSize.width / 2
        val above = anchorBounds.top + amount.top - gap - popupContentSize.height
        val below = anchorBounds.top + amount.bottom + gap
        val y = if (above >= gap) above else below
        return IntOffset(
            x.coerceIn(gap, (windowSize.width - popupContentSize.width - gap).coerceAtLeast(gap)),
            y.coerceIn(gap, (windowSize.height - popupContentSize.height - gap).coerceAtLeast(gap)),
        )
    }
}

@Composable
private fun RatePopup(price: ChatAmount, rates: RateContext, anchor: IntRect, close: () -> Unit) {
    var closing by remember { mutableStateOf(false) }
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    Popup(
        popupPositionProvider = remember(anchor, gap) { RatePosition(anchor, gap) },
        onDismissRequest = { closing = true },
        properties = PopupProperties(focusable = false),
    ) {
        DisableSelection {
            RateCard(price, rates, closing, { closing = true }, close)
        }
    }
}

@Composable
private fun RateCard(price: ChatAmount, rates: RateContext, closing: Boolean, dismiss: () -> Unit, close: () -> Unit) {
    val target = price.target(rates.home)
    val entrance = remember { Animatable(0f) }
    var result by remember { mutableStateOf<BigDecimal?>(null) }
    var failed by remember { mutableStateOf(false) }
    val onClosed by rememberUpdatedState(close)
    LaunchedEffect(closing) {
        entrance.animateTo(if (closing) 0f else 1f, tween(if (closing) 140 else 220))
        if (closing) onClosed()
    }
    LaunchedEffect(rates, price, target) {
        withFrameNanos { }
        result = rates.convert(price, target)
        failed = result == null
    }
    Surface(onClick = dismiss, enabled = !closing, modifier = Modifier.graphicsLayer {
        alpha = entrance.value
        scaleX = 0.84f + 0.16f * entrance.value
        scaleY = scaleX
    }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurface, shadowElevation = 4.dp) {
        Column(Modifier.widthIn(min = 104.dp, max = 260.dp).padding(horizontal = 14.dp, vertical = 8.dp)) {
            Text("${price.amount.toPlainString()} ${price.code}", style = MaterialTheme.typography.labelMedium)
            val value = result
            when {
                failed -> Text(stringResource(R.string.rate_unavailable))
                value == null -> Text(stringResource(R.string.rate_loading))
                else -> AnimatedRateAmount(value, target, price.code == "XTR")
            }
        }
    }
}

@Composable
private fun AnimatedRateAmount(value: BigDecimal, target: String, approximate: Boolean) {
    val progress = remember(value, target) { Animatable(0f) }
    LaunchedEffect(value, target) { progress.animateTo(1f, tween(440, easing = Easing { fraction ->
        val remaining = 1f - fraction
        1f - remaining * remaining * remaining
    })) }
    val prefix = if (approximate) "≈ " else ""
    val style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum")
    Box {
        Text(prefix + ChatRates.format(value, target, true), modifier = Modifier.graphicsLayer { alpha = 0f }.clearAndSetSemantics {}, style = style)
        Text(prefix + ChatRates.format(value.multiply(progress.value.toBigDecimal()), target, true),
            color = MaterialTheme.colorScheme.primary, style = style)
    }
}
