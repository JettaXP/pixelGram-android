package com.pixelgram.android.feature.profile

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import com.pixelgram.android.ui.components.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.nav.PendingNav
import com.pixelgram.android.td.StoreSnapshot
import com.pixelgram.android.td.TdException
import com.pixelgram.android.ui.components.Avatar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import java.math.BigDecimal
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Currency
import java.util.Date
import java.util.Locale

internal sealed interface UsernameDetails {
    data object Loading : UsernameDetails
    data object Plain : UsernameDetails
    data object Unavailable : UsernameDetails
    data class Collectible(val info: TdApi.CollectibleItemInfo) : UsernameDetails
}

internal data class UsernameOwner(val id: Long, val title: String, val photo: String?, val minithumb: ByteArray?)

internal fun normalizeUsername(name: String): String = name.trim().trimStart('@')

internal fun usernameLink(name: String): String = "https://t.me/${normalizeUsername(name)}"

internal fun usernameOwner(snapshot: StoreSnapshot, sender: TdApi.MessageSender, chat: (Long) -> TdApi.Chat?): UsernameOwner? =
    when (sender) {
        is TdApi.MessageSenderUser -> snapshot.users[sender.userId]?.let {
            UsernameOwner(it.id, it.name, it.localPhoto ?: snapshot.files[it.photoFileId], it.minithumb)
        }
        is TdApi.MessageSenderChat -> chat(sender.chatId)?.let {
            UsernameOwner(it.id, it.title, it.photo?.small?.id?.let(snapshot.files::get), it.photo?.minithumbnail?.data)
        }
        else -> null
    }

internal suspend fun loadUsernameDetails(name: String, loadInfo: suspend (String) -> TdApi.CollectibleItemInfo): UsernameDetails =
    try {
        UsernameDetails.Collectible(loadInfo(normalizeUsername(name)))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        if (failure is TdException && failure.error.code == 400 && failure.error.message in setOf("COLLECTIBLE_NOT_FOUND", "COLLECTIBLE_INVALID")) {
            UsernameDetails.Plain
        } else {
            UsernameDetails.Unavailable
        }
    }

@Composable
internal fun UsernameSheet(graph: AppGraph, name: String, owner: TdApi.MessageSender, onDismiss: () -> Unit) {
    val snapshot by graph.store.snapshot.collectAsState()
    val context = LocalContext.current
    val copiedText = stringResource(R.string.profile_copied)
    UsernameSheet(
        name = name,
        owner = usernameOwner(snapshot, owner, graph.store::chat),
        loadInfo = { graph.td.send(TdApi.GetCollectibleItemInfo(TdApi.CollectibleItemTypeUsername(it))) },
        onCopyLink = {
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(null, it))
            Toast.makeText(context, copiedText, Toast.LENGTH_SHORT).show()
        },
        onOpenFragment = { PendingNav.external = it },
        onDismiss = onDismiss,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun UsernameSheet(
    name: String,
    owner: UsernameOwner?,
    loadInfo: suspend (String) -> TdApi.CollectibleItemInfo,
    onCopyLink: (String) -> Unit,
    onOpenFragment: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val normalized = normalizeUsername(name)
    val identity = normalized.lowercase(Locale.ROOT)
    var details by remember(identity) { mutableStateOf<UsernameDetails>(UsernameDetails.Loading) }
    var attempt by remember(identity) { mutableIntStateOf(0) }
    LaunchedEffect(identity, attempt) {
        details = UsernameDetails.Loading
        details = loadUsernameDetails(normalized, loadInfo)
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            UsernameCard(normalized, owner, details)
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (details == UsernameDetails.Unavailable) {
                    TextButton(onClick = { attempt++ }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text(stringResource(R.string.username_details_retry))
                    }
                }
                (details as? UsernameDetails.Collectible)?.info?.url?.takeIf(String::isNotBlank)?.let { url ->
                    OutlinedButton(
                        onClick = { onOpenFragment(url) },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    ) { Text(stringResource(R.string.username_learn_more), textAlign = TextAlign.Center) }
                }
                FilledTonalButton(
                    onClick = {
                        onCopyLink(usernameLink(normalized))
                        scope.launch {
                            sheetState.hide()
                            onDismiss()
                        }
                    },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                ) { Text(stringResource(R.string.profile_copy_link), textAlign = TextAlign.Center) }
            }
        }
    }
}

@Composable
internal fun UsernameCard(name: String, owner: UsernameOwner?, details: UsernameDetails, modifier: Modifier = Modifier) {
    val normalized = normalizeUsername(name)
    val palette = usernamePalette(normalized)
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = palette.edge,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("UsernameHeader"),
        ) {
            Box(
                Modifier.fillMaxWidth().heightIn(min = 252.dp).background(Brush.radialGradient(listOf(palette.center, palette.edge))),
                contentAlignment = Alignment.Center,
            ) {
                UsernamePattern(palette.pattern, Modifier.matchParentSize())
                Text(
                    "#${usernamePaletteIndex(normalized)} ${palette.name}",
                    Modifier.align(Alignment.BottomStart).padding(12.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.label,
                )
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 76.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "@$normalized",
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.headlineLarge,
                        autoSize = TextAutoSize.StepBased(minFontSize = 22.sp, maxFontSize = MaterialTheme.typography.headlineLarge.fontSize, stepSize = 1.sp),
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        maxLines = 6,
                    )
                    Text(
                        stringResource(when (details) {
                            UsernameDetails.Loading -> R.string.username_checking
                            UsernameDetails.Unavailable -> R.string.username_details_unavailable
                            UsernameDetails.Plain -> R.string.username_plain_card_label
                            is UsernameDetails.Collectible -> R.string.username_collectible_card_label
                        }),
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White.copy(alpha = 0.78f),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        if (owner != null && owner.title.isNotBlank()) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.padding(horizontal = 20.dp)) {
                Row(Modifier.padding(4.dp).padding(end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(owner.title, owner.id, owner.photo, owner.minithumb, 32.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(owner.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (details is UsernameDetails.Collectible) UsernamePurchaseRows(details.info)
        Spacer(Modifier.height(0.dp))
    }
}

@Composable
private fun UsernamePurchaseRows(info: TdApi.CollectibleItemInfo) {
    val rows = buildList {
        if (info.purchaseDate > 0) add(Triple(Icons.Rounded.Star, R.string.username_purchased, DateFormat.getDateInstance(DateFormat.LONG).format(Date(info.purchaseDate * 1000L))))
        usernamePurchasePrice(info).takeIf(String::isNotBlank)?.let { add(Triple(Icons.Rounded.Diamond, R.string.username_bought_for, it)) }
    }
    if (rows.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        rows.forEachIndexed { index, (icon, label, value) ->
            UsernameInfoRow(icon, stringResource(label), value, index, rows.size)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UsernameInfoRow(icon: ImageVector, label: String, value: String, index: Int, count: Int) {
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        supportingContent = { Text(value) },
    ) { Text(label) }
}

@Composable
private fun UsernamePattern(color: Color, modifier: Modifier = Modifier) {
    val positions = listOf(
        0.06f to 0.08f, 0.27f to 0.17f, 0.48f to 0.07f, 0.70f to 0.16f, 0.93f to 0.06f,
        0.15f to 0.31f, 0.39f to 0.26f, 0.63f to 0.29f, 0.86f to 0.32f,
        0.03f to 0.51f, 0.96f to 0.55f,
        0.13f to 0.72f, 0.37f to 0.75f, 0.62f to 0.71f, 0.86f to 0.76f,
        0.04f to 0.94f, 0.27f to 0.88f, 0.50f to 0.96f, 0.73f to 0.90f, 0.96f to 0.94f,
    )
    BoxWithConstraints(modifier) {
        positions.forEachIndexed { index, (x, y) ->
            val size = if (index % 5 == 0) 22.dp else 16.dp
            val placement = Modifier
                .align(Alignment.TopStart)
                .offset(
                    x = (maxWidth - size) * x,
                    y = when {
                        y < 0.4f -> (72.dp - size) * (y / 0.4f)
                        y > 0.6f -> maxHeight - 72.dp + (72.dp - size) * ((y - 0.6f) / 0.4f)
                        else -> (maxHeight - size) * y
                    },
                )
                .size(size)
                .rotate(if (index % 2 == 0) -18f else 16f)
                .testTag("UsernamePattern$index")
            val tint = color.copy(alpha = if (index % 3 == 0) 0.38f else 0.25f)
            when (index % 5) {
                0 -> Icon(painterResource(R.drawable.ic_username_crown), null, placement, tint)
                1 -> Icon(Icons.Rounded.Diamond, null, placement, tint)
                2 -> Icon(Icons.AutoMirrored.Rounded.Send, null, placement, tint)
                3 -> Icon(Icons.Rounded.Star, null, placement, tint)
                else -> Icon(Icons.Rounded.AutoAwesome, null, placement, tint)
            }
        }
    }
}

internal fun usernamePurchasePrice(info: TdApi.CollectibleItemInfo, locale: Locale = Locale.getDefault()): String {
    val crypto = if (info.cryptocurrencyAmount >= 0 && !info.cryptocurrency.isNullOrBlank()) "${usernameAmount(info.cryptocurrencyAmount, 9, locale)} ${info.cryptocurrency}" else ""
    val fiat = if (info.amount >= 0 && !info.currency.isNullOrBlank()) "≈ ${usernameFiat(info.amount, info.currency, locale)}" else ""
    return listOf(crypto, fiat).filter(String::isNotBlank).joinToString(" ")
}

internal fun usernameAmount(value: Long, decimals: Int, locale: Locale = Locale.getDefault()): String =
    NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = decimals }.format(BigDecimal.valueOf(value).movePointLeft(decimals).stripTrailingZeros())

internal fun usernameFiat(value: Long, currency: String, locale: Locale = Locale.getDefault()): String = runCatching {
    val unit = Currency.getInstance(currency)
    NumberFormat.getCurrencyInstance(locale).apply {
        this.currency = unit
        minimumFractionDigits = unit.defaultFractionDigits.coerceAtLeast(0)
        maximumFractionDigits = minimumFractionDigits
    }.format(BigDecimal.valueOf(value, unit.defaultFractionDigits.coerceAtLeast(0)))
}.getOrElse { "$value $currency" }
