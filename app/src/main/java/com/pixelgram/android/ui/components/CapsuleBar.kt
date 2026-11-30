package com.pixelgram.android.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import com.pixelgram.android.ui.components.Icon
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val LocalBottomBarPadding = compositionLocalOf { 0.dp }

data class CapsuleItem<K>(val key: K, val selectedIcon: ImageVector, val icon: ImageVector, val label: String, val badge: Int = 0)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <K> CapsuleBar(
    items: List<CapsuleItem<K>>,
    selected: K,
    onSelect: (K) -> Unit,
    modifier: Modifier = Modifier,
    inset: Dp = 12.dp,
    spacing: Dp = 4.dp,
    height: Dp = 64.dp,
) {
    val itemHeight = (height - inset * 2).coerceAtLeast(32.dp)
    val shapes = ToggleButtonShapes(CircleShape, RoundedCornerShape(itemHeight / 4), CircleShape)
    Box(
        modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        var barHeight by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0.dp) }
        val side = if (barHeight > itemHeight) (barHeight - itemHeight) / 2 else inset
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalHapticFeedback provides NoHaptics) {
        HorizontalFloatingToolbar(
            modifier = Modifier
                .pointerInput(Unit) { androidx.compose.foundation.gestures.detectHorizontalDragGestures { _, _ -> } }
                .clickable(interactionSource = null, indication = null) {}
                .onSizeChanged { barHeight = with(density) { it.height.toDp() } },
            expanded = true,
            colors = FloatingToolbarDefaults.standardFloatingToolbarColors(toolbarContainerColor = MaterialTheme.colorScheme.surfaceBright),
            expandedShadowElevation = 6.dp,
            contentPadding = PaddingValues(horizontal = side, vertical = inset),
        ) {
            items.forEachIndexed { index, item ->
                if (index > 0) Spacer(Modifier.width(spacing))
                val active = item.key == selected
                val container by androidx.compose.animation.animateColorAsState(
                    if (active) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent,
                    MaterialTheme.motionScheme.fastEffectsSpec(),
                    label = "capsule-container",
                )
                val content by androidx.compose.animation.animateColorAsState(
                    if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    MaterialTheme.motionScheme.fastEffectsSpec(),
                    label = "capsule-content",
                )
                Surface(
                    onClick = { onSelect(item.key) },
                    shape = if (active) shapes.checkedShape else shapes.shape,
                    color = container,
                    contentColor = content,
                    modifier = Modifier.height(itemHeight),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 18.dp),
                    ) {
                        BadgedBox(badge = {
                            if (item.badge > 0) Badge { com.pixelgram.android.ui.components.AnimatedCounter(item.badge, androidx.compose.material3.LocalTextStyle.current, format = { n -> com.pixelgram.android.ui.theme.countLabel(n, com.pixelgram.android.ui.theme.LocalAppearance.current.exactNumbers) }) }
                        }) {
                            Icon(if (active) item.selectedIcon else item.icon, contentDescription = item.label, modifier = Modifier.size(androidx.compose.material3.ButtonDefaults.IconSize))
                        }
                        AnimatedVisibility(
                            visible = active,
                            enter = expandHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                            exit = shrinkHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                        ) {
                            Text(item.label, maxLines = 1, modifier = Modifier.padding(start = ToggleButtonDefaults.IconSpacing))
                        }
                    }
                }
            }
        }
    }
    }
}

private object NoHaptics : androidx.compose.ui.hapticfeedback.HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: androidx.compose.ui.hapticfeedback.HapticFeedbackType) {}
}
