package com.pixelgram.android.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
        RateContext(home, settings.chatRates, settings.inlineRates)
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
            price.code != rates.home && text.getLinkAnnotations(price.range.first, price.range.last + 1).isEmpty() &&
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
    Box(modifier) {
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
            val anchor = lines.firstOrNull()?.copy(bottom = lines.last().bottom)
            if (anchor == null || com.pixelgram.android.feature.security.PasscodeLock.locked) {
                LaunchedEffect(price) { selected = null }
            } else key(price) {
                RatePopup(price, rates, anchor.roundToIntRect()) { selected = null }
            }
        }
    }
}

internal fun TextLayoutResult.amountBounds(range: IntRange): List<Rect> = buildList {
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
    val target = rates.home
    val progress = remember(price, target) { Animatable(0f) }
    var result by remember(price, target) { mutableStateOf<BigDecimal?>(null) }
    var failed by remember(price, target) { mutableStateOf(false) }
    LaunchedEffect(price, target) {
        result = rates.convert(price, target)
        failed = result == null
        if (!failed) progress.animateTo(1f, tween(650))
    }
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    Popup(
        popupPositionProvider = remember(anchor, gap) { RatePosition(anchor, gap) },
        onDismissRequest = close,
        properties = PopupProperties(focusable = true),
    ) {
        Surface(onClick = close, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface, shadowElevation = 4.dp) {
            Column(Modifier.widthIn(min = 104.dp, max = 260.dp).padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text("${price.amount.toPlainString()} ${price.code}", style = MaterialTheme.typography.labelMedium)
                val value = result
                when {
                    failed -> Text(stringResource(R.string.rate_unavailable))
                    value == null -> Text(stringResource(R.string.rate_loading))
                    else -> Text(ChatRates.format(value.multiply(progress.value.toBigDecimal()), target, true),
                        color = MaterialTheme.colorScheme.inversePrimary, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}
