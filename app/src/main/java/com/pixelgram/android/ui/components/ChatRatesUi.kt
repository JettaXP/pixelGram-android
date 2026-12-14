package com.pixelgram.android.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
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
) {
    var selected by mutableStateOf<ChatAmount?>(null)
}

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
    rates.selected?.let { price ->
        if (!com.pixelgram.android.feature.security.PasscodeLock.locked) RateDialog(price, rates) { rates.selected = null }
        else LaunchedEffect(rates) { rates.selected = null }
    }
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
internal fun pricedText(text: AnnotatedString, accent: Color, excluded: List<IntRange> = emptyList()): AnnotatedString {
    val rates = LocalRates.current ?: return text
    if (!rates.highlight) return text
    return remember(text, rates, accent, excluded) {
        val amounts = ChatRates.amounts(text.text).filter { price ->
            price.code != rates.home && text.getLinkAnnotations(price.range.first, price.range.last + 1).isEmpty() &&
                excluded.none { it.first <= price.range.last && it.last >= price.range.first }
        }
        if (amounts.isEmpty()) text else AnnotatedString.Builder(text).apply {
            val styles = TextLinkStyles(SpanStyle(color = accent, fontWeight = FontWeight.Medium, background = accent.copy(alpha = 0.10f)))
            for (price in amounts) {
                val action = LinkAnnotation.Clickable("amount-${price.range.first}", styles) { rates.selected = price }
                addLink(action, price.range.first, price.range.last + 1)
            }
        }.toAnnotatedString()
    }
}

@Composable
private fun RateDialog(price: ChatAmount, rates: RateContext, close: () -> Unit) {
    val target = rates.home
    val progress = remember(price, target) { Animatable(0f) }
    var result by remember(price, target) { mutableStateOf<BigDecimal?>(null) }
    var failed by remember(price, target) { mutableStateOf(false) }
    LaunchedEffect(price, target) {
        result = rates.convert(price, target)
        failed = result == null
        if (!failed) progress.animateTo(1f, tween(650))
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("${price.amount.toPlainString()} ${price.code}") },
        text = {
            val value = result
            when {
                failed -> Text(stringResource(R.string.rate_unavailable))
                value == null -> Text(stringResource(R.string.rate_loading))
                else -> Text(
                    ChatRates.format(value.multiply(progress.value.toBigDecimal()), target, true),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.headlineMedium,
                )
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.action_close)) } },
    )
}
