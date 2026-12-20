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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
    val itemHeight = (height - inset * 2).coerceAtLeast(32.dp)
    val shapes = ToggleButtonShapes(CircleShape, RoundedCornerShape(itemHeight / 4), CircleShape)
    BoxWithConstraints(
        modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        var barHeight by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0.dp) }
        val side = if (barHeight > itemHeight) (barHeight - itemHeight) / 2 else inset
        val available = maxWidth - side * 2 - spacing * (items.size - 1)
        val compact = available < 56.dp * items.size + 76.dp
        val buttonWidth = if (compact) 48.dp else 56.dp
        val activeWidth = (available - buttonWidth * (items.size - 1)).coerceAtLeast(buttonWidth)
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalHapticFeedback provides NoHaptics) {
        HorizontalFloatingToolbar(
            modifier = Modifier
                .pointerInput(Unit) { detectHorizontalDragGestures { _, _ -> } }
                .selectableGroup()
                .onSizeChanged { barHeight = with(density) { it.height.toDp() } },
            expanded = true,
            colors = FloatingToolbarDefaults.standardFloatingToolbarColors(toolbarContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            expandedShadowElevation = 6.dp,
            contentPadding = PaddingValues(horizontal = side, vertical = inset),
        ) {
            items.forEachIndexed { index, item ->
                if (index > 0) Spacer(Modifier.width(spacing))
                val active = item.key == selected
                Box {
                    ToggleButton(
                        checked = active,
                        onCheckedChange = { onSelect(item.key) },
                        shapes = shapes,
                        colors = ToggleButtonDefaults.colors(
                            containerColor = androidx.compose.ui.graphics.Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            checkedContainerColor = MaterialTheme.colorScheme.primary,
                            checkedContentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        contentPadding = PaddingValues(horizontal = if (compact) 12.dp else 18.dp),
                        modifier = Modifier.height(itemHeight).widthIn(min = buttonWidth, max = if (active) activeWidth else buttonWidth).semantics {
                            role = Role.Tab
                            this.selected = active
                        },
                    ) {
                        Icon(
                            if (active) item.selectedIcon else item.icon,
                            contentDescription = if (active) null else item.label,
                            modifier = Modifier.size(androidx.compose.material3.ButtonDefaults.IconSize),
                        )
                        AnimatedVisibility(
                            visible = active,
                            enter = expandHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                            exit = shrinkHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                        ) {
                            Text(item.label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(start = ToggleButtonDefaults.IconSpacing))
                        }
                    }
                    if (item.badge > 0) {
                        val exact = com.pixelgram.android.ui.theme.LocalAppearance.current.exactNumbers
                        Badge(Modifier.align(Alignment.TopEnd).offset(y = -minOf(4.dp, inset))) {
                            AnimatedCounter(item.badge, androidx.compose.material3.LocalTextStyle.current) {
                                com.pixelgram.android.ui.theme.countLabel(it, exact)
                            }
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
