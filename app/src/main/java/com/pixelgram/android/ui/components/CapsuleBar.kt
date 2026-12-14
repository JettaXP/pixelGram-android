package com.pixelgram.android.ui.components

import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
    inset: Dp = 8.dp,
    spacing: Dp = 4.dp,
    height: Dp = 64.dp,
) {
    val itemHeight = (height - inset * 2).coerceAtLeast(48.dp)
    val verticalInset = ((height - itemHeight) / 2).coerceAtLeast(0.dp)
    val shapes = ToggleButtonShapes(CircleShape, RoundedCornerShape(itemHeight / 4), CircleShape)
    BoxWithConstraints(
        modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        val available = (maxWidth - 48.dp * items.size - spacing * (items.size - 1)).coerceAtLeast(0.dp)
        val side = minOf(inset, available / 6)
        val labelWidth = (available - side * 2).coerceAtLeast(0.dp)
        val showLabel = labelWidth >= 40.dp
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalHapticFeedback provides NoHaptics) {
        HorizontalFloatingToolbar(
            modifier = Modifier
                .pointerInput(Unit) { detectHorizontalDragGestures { _, _ -> } }
                .selectableGroup(),
            expanded = true,
            colors = FloatingToolbarDefaults.standardFloatingToolbarColors(toolbarContainerColor = MaterialTheme.colorScheme.surfaceBright),
            expandedShadowElevation = 6.dp,
            contentPadding = PaddingValues(horizontal = side, vertical = verticalInset),
        ) {
            items.forEachIndexed { index, item ->
                if (index > 0) Spacer(Modifier.width(spacing))
                val active = item.key == selected
                ToggleButton(
                    checked = active,
                    onCheckedChange = { onSelect(item.key) },
                    shapes = shapes,
                    colors = ToggleButtonDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.height(itemHeight).widthIn(min = 48.dp).semantics {
                        role = Role.Tab
                        this.selected = active
                    },
                ) {
                    BadgedBox(badge = {
                        if (item.badge > 0) Badge { com.pixelgram.android.ui.components.AnimatedCounter(item.badge, androidx.compose.material3.LocalTextStyle.current, format = { n -> com.pixelgram.android.ui.theme.countLabel(n, com.pixelgram.android.ui.theme.LocalAppearance.current.exactNumbers) }) }
                    }) {
                        Icon(if (active) item.selectedIcon else item.icon, contentDescription = if (active && showLabel) null else item.label, modifier = Modifier.size(androidx.compose.material3.ButtonDefaults.IconSize))
                    }
                    AnimatedVisibility(
                        visible = active && showLabel,
                        enter = expandHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                        exit = shrinkHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                    ) {
                        Text(item.label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = labelWidth).padding(start = ToggleButtonDefaults.IconSpacing))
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
