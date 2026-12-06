package com.pixelgram.android.feature.pixel

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import com.pixelgram.android.ui.components.Icon
import com.pixelgram.android.ui.components.SegmentPosition
import com.pixelgram.android.ui.components.segmentShape
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.nav.Navigator
import com.pixelgram.android.nav.ProfileKey
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

object SupporterWindows {
    var perks by mutableStateOf(false)
    var other by mutableStateOf<Long?>(null)
}

@Composable
private fun animationsOn(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching {
            android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
        }.getOrDefault(true)
    }
}

@Composable
fun SupporterSheetHost(graph: AppGraph, navigator: Navigator) {
    val snapshot by graph.store.snapshot.collectAsState()
    val supporters by graph.remote.supporters.collectAsState()
    if (SupporterWindows.perks) {
        val number = supporters.numbers[snapshot.meId]
        if (number != null) PerksSheet(number, navigator) { SupporterWindows.perks = false }
        else SupporterWindows.perks = false
    }
    SupporterWindows.other?.let { userId ->
        val number = supporters.numbers[userId]
        val user = snapshot.users[userId]
        val name = listOfNotNull(user?.firstName, user?.lastName).filter { it.isNotBlank() }.joinToString(" ")
        if (number != null) OtherSupporterSheet(number, name.ifBlank { stringResource(R.string.badge_supporter_someone) }) { SupporterWindows.other = null }
        else SupporterWindows.other = null
    }
}

@Composable
internal fun logoTint(): Color {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return if (dark) androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.primary, Color.White, 0.65f) else MaterialTheme.colorScheme.primary
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PerksSheet(number: Int, navigator: Navigator, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { state.hide() }.invokeOnCompletion { onDismiss() } }
    val logo = painterResource(R.drawable.ic_pixelgram)
    val myId = com.pixelgram.android.LocalGraph.current.store.snapshot.collectAsState().value.meId
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = MaterialTheme.colorScheme.surfaceContainer, scrimColor = Color.Black.copy(alpha = 0.4f), shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(logo, null, tint = logoTint(), modifier = Modifier.size(120.dp))
            Text(stringResource(R.string.supporter_perks_title), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp))
            Text(stringResource(R.string.supporter_perks_you, number), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
            Column(Modifier.padding(top = 28.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                PerkRow(
                    Icons.Outlined.Verified,
                    stringResource(R.string.supporter_perk_badge_title),
                    stringResource(R.string.supporter_perk_badge_text),
                    com.pixelgram.android.ui.components.segmentPosition(0, 3),
                    chevron = true,
                    onClick = { close(); navigator.open(ProfileKey(myId)) },
                )
                PerkRow(
                    Icons.Rounded.Headphones,
                    stringResource(R.string.supporter_perk_now_title),
                    stringResource(R.string.supporter_perk_now_text),
                    com.pixelgram.android.ui.components.segmentPosition(1, 3),
                    chevron = true,
                    onClick = { close(); navigator.open(com.pixelgram.android.nav.NowPlayingKey) },
                )
                PerkRow(
                    Icons.Rounded.Event,
                    stringResource(R.string.supporter_perk_regdate_title),
                    stringResource(R.string.supporter_perk_regdate_text),
                    com.pixelgram.android.ui.components.segmentPosition(2, 3),
                    chevron = false,
                    onClick = {},
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun OtherSupporterSheet(number: Int, name: String, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { state.hide() }.invokeOnCompletion { onDismiss() } }
    val logo = painterResource(R.drawable.ic_pixelgram)
    val nickColor = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.primary, Color.Black, 0.15f)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = MaterialTheme.colorScheme.surfaceContainer, scrimColor = Color.Black.copy(alpha = 0.4f), shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(logo, null, tint = logoTint(), modifier = Modifier.size(120.dp))
            Box(Modifier.padding(top = 24.dp)) { BadgePill(stringResource(R.string.supporter_other_pill, number), 15.sp, 14.dp, 6.dp) }
            Text(
                stringResource(R.string.supporter_other_title, name),
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier
                    .padding(top = 20.dp)
                    .padding(horizontal = 12.dp)
                    .basicMarquee(iterations = Int.MAX_VALUE),
            )
            Text(stringResource(R.string.supporter_other_sub), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
            Column(Modifier.padding(top = 28.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                PerkRow(Icons.Outlined.Verified, stringResource(R.string.supporter_perk_badge_title), stringResource(R.string.supporter_other_badge_text), com.pixelgram.android.ui.components.segmentPosition(0, 3), chevron = false, onClick = {})
                PerkRow(Icons.Rounded.Headphones, stringResource(R.string.supporter_perk_now_title), stringResource(R.string.supporter_other_now_text), com.pixelgram.android.ui.components.segmentPosition(1, 3), chevron = false, onClick = {})
                PerkRow(Icons.Rounded.Event, stringResource(R.string.supporter_perk_regdate_title), stringResource(R.string.supporter_perk_regdate_text), com.pixelgram.android.ui.components.segmentPosition(2, 3), chevron = false, onClick = {})
            }
            Button(
                onClick = { close() },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
                modifier = Modifier.fillMaxWidth().padding(top = 24.dp).height(48.dp),
            ) { Text(stringResource(R.string.supporter_other_got_it), fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun PerkRow(icon: ImageVector, title: String, desc: String, position: SegmentPosition, chevron: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(segmentShape(position))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Text(desc, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
        if (chevron) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun BadgePill(text: String, fontSize: androidx.compose.ui.unit.TextUnit = 17.sp, horizontal: Dp = 16.dp, vertical: Dp = 8.dp) {
    val animate = animationsOn()
    val a = MaterialTheme.colorScheme.primaryContainer
    val b = MaterialTheme.colorScheme.tertiaryContainer
    val shift = if (animate) rememberInfiniteTransition(label = "pill-shift").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(2000, easing = LinearEasing),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "shift",
    ).value else 0.5f
    val c1 = androidx.compose.ui.graphics.lerp(a, b, shift)
    val c2 = androidx.compose.ui.graphics.lerp(b, a, shift)
    Box(
        Modifier
            .clip(CircleShape)
            .drawBehind {
                drawRoundRect(
                    brush = Brush.linearGradient(
                        listOf(c1, c2, c1),
                        start = Offset(0f, 0f),
                        end = Offset(size.width, size.height),
                    ),
                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                )
            }
            .padding(horizontal = horizontal, vertical = vertical),
    ) {
        Text(text, fontSize = fontSize, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}



@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SupporterBadgeLabel(number: Int, onClick: () -> Unit, onDone: () -> Unit) {
    val shown = remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(5000)
        shown.targetState = false
    }
    androidx.compose.runtime.LaunchedEffect(shown.currentState, shown.isIdle) {
        if (shown.isIdle && !shown.currentState) onDone()
    }
    androidx.compose.animation.AnimatedVisibility(
        visibleState = shown,
        enter = androidx.compose.animation.fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
            androidx.compose.animation.scaleIn(MaterialTheme.motionScheme.defaultSpatialSpec(), initialScale = 0.8f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)),
        exit = androidx.compose.animation.fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
            androidx.compose.animation.scaleOut(MaterialTheme.motionScheme.fastSpatialSpec(), targetScale = 0.8f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)),
    ) {
        androidx.compose.material3.Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            shadowElevation = 4.dp,
            modifier = Modifier.clickable {
                onClick()
                onDone()
            },
        ) {
            Text(stringResource(R.string.badge_supporter_label, number), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }
}

@Composable
fun ThankYouBanner(number: Int, onClick: () -> Unit) {
    val bg = Color(0xFFC5EFAB)
    val fg = Color(0xFF2D4F1C)
    val logo = painterResource(R.drawable.ic_pixelgram)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .heightIn(min = 160.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(start = 20.dp, top = 20.dp, bottom = 20.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.supporter_banner_title), color = fg, fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp, maxLines = 2)
            Text(stringResource(R.string.supporter_banner_subtitle, number), color = fg.copy(alpha = 0.8f), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
            Box(
                Modifier
                    .padding(top = 16.dp)
                    .clip(CircleShape)
                    .background(fg)
                    .clickable(onClick = onClick)
                    .padding(horizontal = 22.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) { Text(stringResource(R.string.supporter_banner_button), color = bg, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
        }
        Icon(logo, null, tint = fg, modifier = Modifier.size(85.dp).padding(end = 24.dp))
    }
}

