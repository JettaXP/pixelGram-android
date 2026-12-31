package com.pixelgram.android.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.LocalFlorist
import androidx.compose.material.icons.outlined.Luggage
import androidx.compose.material.icons.outlined.MarkChatUnread
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.SportsSoccer
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.TheaterComedy
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.Work
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material.icons.rounded.Luggage
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material.icons.rounded.WorkspacePremium
import com.pixelgram.android.ui.components.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Text
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.dp
import com.pixelgram.android.settings.FolderTitle

@Immutable
data class FolderTab(val id: Int, val title: String, val icon: String, val unreadChats: Int = 0, val unreadUnmuted: Int = 0)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FolderChips(
    tabs: List<FolderTab>,
    selected: Int,
    mode: FolderTitle,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    position: (() -> Float)? = null,
) {
    if (tabs.size < 2) return
    val scroll = rememberScrollState()
    val bounds = remember { mutableStateMapOf<Int, Pair<Int, Int>>() }
    val spec = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
    LaunchedEffect(selected, bounds[selected], scroll.viewportSize) {
        val (left, width) = bounds[selected] ?: return@LaunchedEffect
        if (scroll.maxValue == 0) return@LaunchedEffect
        val target = (left + width / 2 - scroll.viewportSize / 2).coerceIn(0, scroll.maxValue)
        scroll.animateScrollTo(target, spec)
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(scroll)
            .padding(horizontal = 12.dp, vertical = 2.dp),
    ) {
        tabs.forEachIndexed { index, tab ->
            FolderPill(
                tab = tab,
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    tabs.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                selected = tab.id == selected,
                amount = position?.let { pos -> { (1f - kotlin.math.abs(pos() - index)).coerceIn(0f, 1f) } },
                mode = mode,
                onClick = { onSelect(tab.id) },
                modifier = Modifier.onPlaced {
                    val value = it.positionInParent().x.toInt() to it.size.width
                    if (bounds[tab.id] != value) bounds[tab.id] = value
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FolderPill(tab: FolderTab, shapes: ToggleButtonShapes, selected: Boolean, mode: FolderTitle, onClick: () -> Unit, modifier: Modifier, amount: (() -> Float)? = null) {
    val colors = MaterialTheme.colorScheme
    val fade = tween<Color>(SwitchMs, easing = FastOutSlowInEasing)
    val animatedContainer by animateColorAsState(if (selected) colors.primaryContainer else colors.surfaceContainerHigh, fade, label = "pill-container")
    val animatedContent by animateColorAsState(if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant, fade, label = "pill-content")
    val fraction = amount?.invoke()
    val container = if (fraction != null) androidx.compose.ui.graphics.lerp(colors.surfaceContainerHigh, colors.primaryContainer, fraction) else animatedContainer
    val content = if (fraction != null) androidx.compose.ui.graphics.lerp(colors.onSurfaceVariant, colors.onPrimaryContainer, fraction) else animatedContent
    val showIcon = mode != FolderTitle.Names
    val activeName = mode == FolderTitle.ActiveName
    val feedback = rememberImmediatePress()
    ToggleButton(
        checked = selected,
        onCheckedChange = { onClick() },
        shapes = shapes,
        colors = ToggleButtonDefaults.colors(
            containerColor = container,
            contentColor = content,
            checkedContainerColor = container,
            checkedContentColor = content,
        ),
        contentPadding = PaddingValues(horizontal = if (mode == FolderTitle.Icons) 8.dp else 12.dp),
        interactionSource = feedback,
        modifier = feedback.track(modifier, true).height(PillHeight).then(
            if (mode == FolderTitle.Icons && tab.unreadChats == 0) Modifier.width(44.dp) else Modifier
        ),
    ) {
        Row(
            if (activeName) Modifier else Modifier.animateContentSize(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 2200f)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (activeName) 0.dp else 6.dp),
        ) {
            if (showIcon) FolderIconView(tab.icon, selected, modifier = Modifier.size(if (tab.icon == "Airplane") 20.dp else 18.dp))
            if (activeName) {
                AnimatedVisibility(
                    visible = selected,
                    enter = expandHorizontally(MaterialTheme.motionScheme.fastSpatialSpec(), expandFrom = Alignment.Start) +
                        fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                    exit = shrinkHorizontally(MaterialTheme.motionScheme.fastSpatialSpec(), shrinkTowards = Alignment.Start) +
                        fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                ) {
                    FolderLabel(tab.title, Modifier.padding(start = 6.dp))
                }
            } else if (mode != FolderTitle.Icons) {
                FolderLabel(tab.title)
            }
            if (tab.unreadChats > 0) {
                val badgeColor by animateColorAsState(
                    when {
                        selected -> colors.onPrimaryContainer
                        tab.unreadUnmuted > 0 -> colors.primary
                        else -> colors.outline
                    },
                    fade,
                    label = "pill-badge",
                )
                val badgeContent by animateColorAsState(
                    when {
                        selected -> colors.primaryContainer
                        tab.unreadUnmuted > 0 -> colors.onPrimary
                        else -> colors.surface
                    },
                    fade,
                    label = "pill-badge-content",
                )
                Badge(modifier = if (activeName) Modifier.padding(start = 6.dp) else Modifier, containerColor = badgeColor, contentColor = badgeContent) {
                    com.pixelgram.android.ui.components.AnimatedCounter(tab.unreadChats, androidx.compose.material3.LocalTextStyle.current.copy(fontWeight = FontWeight.Bold), format = { n -> com.pixelgram.android.ui.theme.countLabel(n, com.pixelgram.android.ui.theme.LocalAppearance.current.exactNumbers) })
                }
            }
        }
    }
}

@Composable
private fun FolderLabel(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
}

private val PillHeight = 32.dp
private const val SwitchMs = 220
private const val DipAlpha = 0.45f

@androidx.compose.runtime.Composable
fun FolderIconView(name: String, filled: Boolean, tint: androidx.compose.ui.graphics.Color? = null, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    if (name == "Airplane") {
        androidx.compose.foundation.Image(
            androidx.compose.ui.res.painterResource(com.pixelgram.android.R.drawable.ic_pixelgram),
            null,
            modifier,
            colorFilter = tint?.let { androidx.compose.ui.graphics.ColorFilter.tint(it) },
        )
    } else {
        val icon = folderIcon(name, filled)
        val resource = if (name == "Groups") "folders_group" else "folders_${name.lowercase()}"
        Icon(icon, null, modifier, tint ?: androidx.compose.material3.LocalContentColor.current, resource)
    }
}

fun folderIcon(name: String, filled: Boolean): ImageVector {
    val pair = FolderIcons[name] ?: FolderIcons.getValue("Custom")
    return if (filled) pair.first else pair.second
}

private val FolderIcons: Map<String, Pair<ImageVector, ImageVector>> = mapOf(
    "All" to (Icons.Rounded.Forum to Icons.Outlined.Forum),
    "Unread" to (Icons.Rounded.MarkChatUnread to Icons.Outlined.MarkChatUnread),
    "Mention" to (Icons.Rounded.AlternateEmail to Icons.Outlined.AlternateEmail),
    "Unmuted" to (Icons.Rounded.NotificationsActive to Icons.Outlined.NotificationsActive),
    "Private" to (Icons.Rounded.Person to Icons.Outlined.Person),
    "Groups" to (Icons.Rounded.Groups to Icons.Outlined.Groups),
    "Channels" to (Icons.Rounded.Campaign to Icons.Outlined.Campaign),
    "Bots" to (Icons.Rounded.SmartToy to Icons.Outlined.SmartToy),
    "Flag" to (Icons.Rounded.Flag to Icons.Outlined.Flag),
    "Favorite" to (Icons.Rounded.Star to Icons.Outlined.StarOutline),
    "Love" to (Icons.Rounded.Favorite to Icons.Outlined.FavoriteBorder),
    "Home" to (Icons.Rounded.Home to Icons.Outlined.Home),
    "Work" to (Icons.Rounded.Work to Icons.Outlined.Work),
    "Study" to (Icons.Rounded.School to Icons.Outlined.School),
    "Book" to (Icons.AutoMirrored.Rounded.MenuBook to Icons.AutoMirrored.Outlined.MenuBook),
    "Trade" to (Icons.AutoMirrored.Rounded.TrendingUp to Icons.AutoMirrored.Outlined.TrendingUp),
    "Money" to (Icons.Rounded.Payments to Icons.Outlined.Payments),
    "Travel" to (Icons.Rounded.Luggage to Icons.Outlined.Luggage),
    "Airplane" to (Icons.Rounded.Flight to Icons.Outlined.Flight),
    "Game" to (Icons.Rounded.SportsEsports to Icons.Outlined.SportsEsports),
    "Sport" to (Icons.Rounded.SportsSoccer to Icons.Outlined.SportsSoccer),
    "Party" to (Icons.Rounded.Celebration to Icons.Outlined.Celebration),
    "Mask" to (Icons.Rounded.TheaterComedy to Icons.Outlined.TheaterComedy),
    "Crown" to (Icons.Rounded.WorkspacePremium to Icons.Outlined.WorkspacePremium),
    "Cat" to (Icons.Rounded.Pets to Icons.Outlined.Pets),
    "Flower" to (Icons.Rounded.LocalFlorist to Icons.Outlined.LocalFlorist),
    "Note" to (Icons.Rounded.MusicNote to Icons.Outlined.MusicNote),
    "Palette" to (Icons.Rounded.Palette to Icons.Outlined.Palette),
    "Light" to (Icons.Rounded.Lightbulb to Icons.Outlined.Lightbulb),
    "Like" to (Icons.Rounded.ThumbUp to Icons.Outlined.ThumbUp),
    "Setup" to (Icons.Rounded.Settings to Icons.Outlined.Settings),
    "Custom" to (Icons.Rounded.Folder to Icons.Outlined.Folder),
)
