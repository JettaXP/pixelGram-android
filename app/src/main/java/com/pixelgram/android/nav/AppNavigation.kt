package com.pixelgram.android.nav

import androidx.compose.ui.draw.blur
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import android.os.Build
import android.view.RoundedCorner
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.background
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.fillMaxSize
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventInput
import com.pixelgram.android.AppGraph
import com.pixelgram.android.feature.chat.ChatScreen
import com.pixelgram.android.feature.main.MainShell
import com.pixelgram.android.feature.pixel.PixelSettingsScreen
import com.pixelgram.android.feature.profile.ProfileScreen
import com.pixelgram.android.feature.settings.SessionsScreen
import kotlinx.serialization.Serializable

@Serializable data object MainKey : NavKey
@Serializable data class ChatKey(val chatId: Long, val topicId: Int = 0, val threadId: Long = 0) : NavKey
@Serializable data class ForumKey(val chatId: Long) : NavKey
@Serializable data class TopicProfileKey(val chatId: Long, val topicId: Int) : NavKey
@Serializable data class ManageChatKey(val chatId: Long, val page: String = "") : NavKey
@Serializable data class ProfileKey(val userId: Long, val chatId: Long = 0) : NavKey
@Serializable data class PixelSettingsKey(val page: String = "") : NavKey
@Serializable data object SessionsKey : NavKey
@Serializable data object SearchKey : NavKey
@Serializable data class ProfilePhotosKey(val userId: Long) : NavKey
@Serializable data class SettingsSectionKey(val section: String) : NavKey
@Serializable data object PremiumKey : NavKey
@Serializable data object StarsKey : NavKey
@Serializable data object ChangeNumberKey : NavKey
@Serializable data object AutomationKey : NavKey
@Serializable data object BusinessKey : NavKey
@Serializable data class FolderEditorKey(val id: Int?, val chatIds: List<Long> = emptyList()) : NavKey
@Serializable data object SettingsKey : NavKey
@Serializable data object SavedKey : NavKey
@Serializable data object UsernameKey : NavKey
@Serializable data object NowPlayingKey : NavKey
@Serializable data object StickersKey : NavKey
@Serializable data object ContactsKey : NavKey
@Serializable data object QuickReactionKey : NavKey
@Serializable data class SavedTopicKey(val topicId: Long) : NavKey
@Serializable data class ChatLockKey(val chatId: Long) : NavKey
@Serializable data object PlayerSettingsKey : NavKey

object PendingNav {
    var topic = 0
    var source = 0L
    var chat by androidx.compose.runtime.mutableStateOf<Long?>(null)
    var link by androidx.compose.runtime.mutableStateOf<String?>(null)
    var jump by androidx.compose.runtime.mutableStateOf<Pair<Long, Long>?>(null)
    var profile by androidx.compose.runtime.mutableStateOf<Long?>(null)
    var external by androidx.compose.runtime.mutableStateOf<String?>(null)
    var playerSettings by androidx.compose.runtime.mutableStateOf(false)
}

object PixelLinks {
    val Pattern = Regex("pg://(settings|premium|stars|business|pixel)(/[A-Za-z_]+)?", RegexOption.IGNORE_CASE)

    fun key(link: String): NavKey? {
        val match = Pattern.matchEntire(link.trim()) ?: return null
        val sub = match.groupValues[2].removePrefix("/")
        return when (match.groupValues[1].lowercase()) {
            "settings" -> if (sub.isEmpty()) SettingsKey else com.pixelgram.android.feature.settings.SettingsSection.entries.firstOrNull { it.name.equals(sub, true) }?.let { SettingsSectionKey(it.name) } ?: SettingsKey
            "premium" -> PremiumKey
            "stars" -> StarsKey
            "business" -> BusinessKey
            "pixel" -> PixelSettingsKey(sub.lowercase())
            else -> null
        }
    }
}

class Navigator(
    private val stack: MutableList<NavKey>,
    private val predictive: PredictiveBack = PredictiveBack(),
    private val onBackAtRoot: () -> Unit = {},
) {
    val atRoot: Boolean get() = stack.size <= 1

    var lastWasPop = false
        private set

    fun open(key: NavKey) {
        if (stack.lastOrNull() == key) return
        predictive.close()
        lastWasPop = false
        val current = stack.lastOrNull()
        if (current is ProfileKey && key is ProfileKey && current.sameProfile(key)) {
            if (key.chatId != 0L && current.chatId != key.chatId) stack[stack.lastIndex] = key
            return
        }
        stack.add(key)
    }

    fun openAll(keys: List<NavKey>) {
        predictive.close()
        lastWasPop = false
        stack.addAll(keys)
    }

    fun back() {
        if (stack.size > 1) {
            lastWasPop = true
            stack.removeAt(stack.lastIndex)
        } else {
            onBackAtRoot()
        }
    }

    fun toChat(chatId: Long) {
        if ((stack.lastOrNull() as? ChatKey)?.chatId == chatId) return
        val previous = stack.getOrNull(stack.lastIndex - 1) as? ChatKey
        if (previous?.chatId == chatId) back() else open(ChatKey(chatId))
    }

    private fun ProfileKey.sameProfile(other: ProfileKey): Boolean =
        if (userId != 0L || other.userId != 0L) userId != 0L && userId == other.userId else chatId == other.chatId
}

@Composable
fun AppNavigation(
    graph: AppGraph,
    start: List<NavKey> = listOf(MainKey),
    onBackAtRoot: (() -> Unit)? = null,
) {
    val stack = rememberNavBackStack(*start.toTypedArray())
    BackHandler(enabled = stack.size == 1 && onBackAtRoot != null) {
        onBackAtRoot?.invoke()
    }
    val predictive = remember { PredictiveBack() }
    val rootBack = androidx.compose.runtime.rememberUpdatedState(onBackAtRoot)
    val navigator = remember(stack, predictive) { Navigator(stack, predictive) { rootBack.value?.invoke() } }
    val backScope = androidx.compose.runtime.rememberCoroutineScope()
    val dispatcher = androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher
    val swipe = remember(dispatcher) { SwipeBackInput() }
    androidx.compose.runtime.DisposableEffect(dispatcher, swipe) {
        dispatcher?.addInput(swipe)
        onDispose {
            swipe.cancel()
            predictive.close()
            dispatcher?.removeInput(swipe)
        }
    }
    val currentStack = androidx.compose.runtime.rememberUpdatedState(stack.toList())
    val appearance by graph.appearance.state.collectAsState()
    val backShade = if (com.pixelgram.android.ui.theme.LocalDarkTheme.current) 0.8f else 0.2f
    androidx.compose.runtime.LaunchedEffect(dispatcher) {
        dispatcher?.transitionState?.collect { state ->
            if (state is androidx.navigationevent.NavigationEventTransitionState.InProgress) {
                predictive.progress(state.latestEvent, currentStack.value)
            } else {
                predictive.released(backScope)
            }
        }
    }
    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLowest)) {
    androidx.compose.foundation.layout.Box(
        androidx.compose.ui.Modifier.fillMaxSize()
            .drawWithContent {
                if (predictive.phase != PredictiveBack.Idle) drawRect(androidx.compose.ui.graphics.Color.Black.copy(alpha = backShade * predictive.scrim))
                drawContent()
            }
            .then(if (com.pixelgram.android.feature.chat.MediaPreview.sticker != null) androidx.compose.ui.Modifier.blur(18.dp) else androidx.compose.ui.Modifier)
            .swipeBack(
            currentStack, swipe, predictive, WindowInsets.systemGestures,
            androidx.compose.ui.platform.LocalLayoutDirection.current,
            appearance.inAppBackGesture && dispatcher != null,
        ),
    ) {
    com.pixelgram.android.ui.components.ChatRatesHost(graph, appearance) {
    com.pixelgram.android.feature.chat.PanelStack {
    NavDisplay(
        backStack = stack,
        onBack = {
            if (predictive.phase != PredictiveBack.Commit) {
                if (predictive.phase == PredictiveBack.Drag || predictive.phase == PredictiveBack.Cancel) predictive.commit(backScope)
                navigator.back()
            }
        },
        transitionSpec = {
            if (predictive.phase != PredictiveBack.Idle) fadeIn(tween(HoldMs), initialAlpha = 1f) togetherWith fadeOut(tween(HoldMs), targetAlpha = 1f)
            else if (navigator.lastWasPop) NavMotion.backward()
            else NavMotion.forward()
        },
        popTransitionSpec = {
            if (predictive.phase != PredictiveBack.Idle) fadeIn(tween(HoldMs), initialAlpha = 1f) togetherWith fadeOut(tween(HoldMs), targetAlpha = 1f)
            else NavMotion.backward()
        },
        predictivePopTransitionSpec = {
            fadeIn(tween(HoldMs), initialAlpha = 0.999f) togetherWith fadeOut(tween(HoldMs), targetAlpha = 0.999f)
        },
        entryDecorators = listOf(
            androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator(),
            remember(predictive) { PredictiveBackDecorator(predictive) },
        ),
        entryProvider = entryProvider {
            entry<MainKey> { MainShell(graph, navigator) }
            entry<ChatKey> { key ->
                if (key.topicId != 0 && appearance.forumTabs) {
                    com.pixelgram.android.feature.chat.ForumScreen(graph, key.chatId, navigator, key.topicId)
                } else ChatScreen(graph, key.chatId, navigator, key.topicId, key.threadId)
            }
            entry<ForumKey> { key -> com.pixelgram.android.feature.chat.ForumScreen(graph, key.chatId, navigator) }
            entry<TopicProfileKey> { key -> com.pixelgram.android.feature.chat.TopicProfile(graph, navigator, key.chatId, key.topicId) }
            entry<ManageChatKey> { key -> com.pixelgram.android.feature.admin.ManageChatScreen(graph, key.chatId, key.page, navigator) }
            entry<ProfileKey> { key -> ProfileScreen(graph, key.userId, key.chatId, navigator) }
            entry<ContactsKey> { com.pixelgram.android.feature.contacts.ContactsTab(graph, navigator, onOpenDrawer = null, onBack = { navigator.back() }) }
            entry<StickersKey> { com.pixelgram.android.feature.settings.StickersSettingsScreen(graph, navigator) }
            entry<QuickReactionKey> { com.pixelgram.android.feature.settings.QuickReactionScreen(graph, navigator) }
            entry<SavedKey> { com.pixelgram.android.feature.profile.SavedScreen(graph, navigator) }
            entry<SavedTopicKey> { key -> com.pixelgram.android.feature.profile.SavedTopicScreen(graph, navigator, key.topicId) }
            entry<ChatLockKey> { key -> com.pixelgram.android.feature.security.ChatLockScreen(navigator, key.chatId) }
            entry<PlayerSettingsKey> { com.pixelgram.android.feature.player.PlayerSettingsScreen(navigator) }
            entry<PixelSettingsKey> { key -> PixelSettingsScreen(graph, key.page, navigator) }
            entry<SessionsKey> { SessionsScreen(graph, navigator) }
            entry<UsernameKey> { com.pixelgram.android.feature.settings.UsernameScreen(graph, navigator) }
            entry<NowPlayingKey> { com.pixelgram.android.feature.settings.NowPlayingScreen(navigator) }
            entry<SearchKey> { com.pixelgram.android.feature.search.SearchScreen(graph, navigator) }
            entry<ProfilePhotosKey> { key -> com.pixelgram.android.feature.profile.ProfilePhotosScreen(graph, key.userId, navigator) }
            entry<FolderEditorKey> { key -> com.pixelgram.android.feature.settings.FolderEditor(graph, key, navigator) }
            entry<SettingsSectionKey> { key -> com.pixelgram.android.feature.settings.SettingsSectionScreen(graph, key.section, navigator) }
            entry<PremiumKey> { com.pixelgram.android.feature.premium.PremiumScreen(graph, navigator) }
            entry<SettingsKey> { com.pixelgram.android.feature.settings.SettingsTab(graph, navigator, onOpenDrawer = null, onBack = { navigator.back() }) }
            entry<ChangeNumberKey> { com.pixelgram.android.feature.settings.ChangeNumber(graph, navigator::back) }
            entry<AutomationKey> { com.pixelgram.android.feature.premium.BusinessEditor(graph, "bots", navigator::back) }
            entry<BusinessKey> { com.pixelgram.android.feature.premium.PremiumScreen(graph, navigator, business = true) }
            entry<StarsKey> { com.pixelgram.android.feature.premium.StarsScreen(graph, navigator) }
        },
    )
    }
    }
    }
    val snowSettings by graph.appearance.state.collectAsState()
    if (!snowSettings.backgroundSnow) {
        com.pixelgram.android.ui.components.Snowfall(snowSettings.snow, androidx.compose.ui.Modifier.fillMaxSize())
    }
    com.pixelgram.android.feature.player.FullPlayerOverlay(graph)
    com.pixelgram.android.update.ChangelogHost(graph)
    com.pixelgram.android.feature.stories.StoryOverlays(graph)
    com.pixelgram.android.feature.chat.GiftSheetHost()
    com.pixelgram.android.feature.chat.TagSheetHost()
    InviteJoinHost(graph, navigator)
    com.pixelgram.android.feature.settings.LanguagePackHost(graph)
    com.pixelgram.android.feature.settings.ProxyLinkHost(graph)
    com.pixelgram.android.feature.chat.ThemePreviewHost(graph)
    com.pixelgram.android.feature.security.SensitiveRequestHost()
    com.pixelgram.android.feature.premium.PaidMessageHost(graph)
    com.pixelgram.android.feature.security.PasscodeLockHost()
    com.pixelgram.android.feature.pixel.SupportSheet()
    com.pixelgram.android.feature.pixel.SupporterSheetHost(graph, navigator)
    com.pixelgram.android.feature.pixel.CommunityHost(graph, navigator)
    com.pixelgram.android.feature.community.TdCommunityHost(graph, navigator)
    com.pixelgram.android.feature.chat.WebAppHost()
    com.pixelgram.android.feature.chat.EmojiPreviewHost()
    com.pixelgram.android.feature.chat.DocumentViewerHost()
    com.pixelgram.android.feature.chat.PythonHost(graph)
    com.pixelgram.android.feature.premium.PaymentHost()
    com.pixelgram.android.feature.premium.EmojiStatusHost { navigator.open(PremiumKey) }
    androidx.compose.runtime.LaunchedEffect(PendingNav.playerSettings) {
        if (PendingNav.playerSettings) {
            PendingNav.playerSettings = false
            navigator.open(PlayerSettingsKey)
        }
    }
    val linkContext = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(PendingNav.link) {
        PendingNav.link?.let { link ->
            PendingNav.link = null
            if (com.pixelgram.android.feature.pixel.SupportProject.LinkPattern.matches(link.trim())) {
                com.pixelgram.android.feature.pixel.SupportProject.open = true
                return@let
            }
            (if (SettingsLinks.matches(link)) SettingsLinks.resolve(linkContext, link) else PixelLinks.key(link))?.let { navigator.open(it) }
        }
    }
    val externalOpener = rememberLinkOpener(graph, navigator)
    LinkConfirmHost { externalOpener.url(it) }
    if (com.pixelgram.android.nav.PendingShare.active()) com.pixelgram.android.nav.ShareSheet { }
    androidx.compose.runtime.LaunchedEffect(PendingNav.external) {
        PendingNav.external?.let { url ->
            PendingNav.external = null
            externalOpener.url(url)
        }
    }
    androidx.compose.runtime.LaunchedEffect(PendingNav.profile) {
        PendingNav.profile?.let { id ->
            PendingNav.profile = null
            navigator.open(ProfileKey(id))
        }
    }
    androidx.compose.runtime.LaunchedEffect(PendingNav.chat) {
        PendingNav.chat?.let { id ->
            val source = PendingNav.source
            var topic = PendingNav.topic
            PendingNav.source = 0
            PendingNav.topic = 0
            if (topic == 0 && source != 0L) {
                val message = runCatching { graph.td.send(org.drinkless.tdlib.TdApi.GetMessage(id, source)) }.getOrNull()
                topic = (message?.topicId as? org.drinkless.tdlib.TdApi.MessageTopicForum)?.forumTopicId ?: 0
            }
            PendingNav.chat = null
            navigator.open(ChatKey(id, topic))
        }
    }
    com.pixelgram.android.feature.pixel.CreditsOverlay()
    com.pixelgram.android.ui.components.NoticeHost(
        androidx.compose.ui.Modifier
            .align(androidx.compose.ui.Alignment.BottomCenter)
            .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.navigationBars)
            .padding(bottom = 96.dp, start = 24.dp, end = 24.dp)
            .zIndex(30f),
    )
    }
}

private const val HoldMs = 375

internal fun completesBackGesture(progress: Float, velocity: Float) =
    progress >= 0.4f || progress >= 0.14f && velocity >= 1800f

private class SwipeBackInput : NavigationEventInput() {
    private var started = false

    fun update(event: NavigationEvent) {
        if (!started) {
            dispatchOnBackStarted(event)
            started = true
        }
        dispatchOnBackProgressed(event)
    }

    fun finish() {
        if (!started) return
        started = false
        dispatchOnBackCompleted()
    }

    fun cancel() {
        if (!started) return
        started = false
        dispatchOnBackCancelled()
    }
}

private fun androidx.compose.ui.Modifier.swipeBack(
    stack: androidx.compose.runtime.State<List<NavKey>>,
    input: SwipeBackInput,
    predictive: PredictiveBack,
    systemGestures: WindowInsets,
    layoutDirection: androidx.compose.ui.unit.LayoutDirection,
    enabled: Boolean,
): androidx.compose.ui.Modifier = this.then(
    androidx.compose.ui.Modifier.pointerInput(enabled, input, systemGestures, layoutDirection) {
        val velocity = androidx.compose.ui.input.pointer.util.VelocityTracker()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (!enabled || stack.value.size < 2 || predictive.phase != PredictiveBack.Idle) return@awaitEachGesture
            val left = systemGestures.getLeft(this, layoutDirection)
            val right = systemGestures.getRight(this, layoutDirection)
            if (down.position.x < left || down.position.x >= size.width - right) return@awaitEachGesture
            var dragged = false
            var total = androidx.compose.ui.geometry.Offset.Zero
            velocity.resetTracking()
            velocity.addPosition(down.uptimeMillis, down.position)
            val start = stack.value
            try {
                while (true) {
                    val pass = if (dragged) androidx.compose.ui.input.pointer.PointerEventPass.Initial else androidx.compose.ui.input.pointer.PointerEventPass.Main
                    val change = awaitPointerEvent(pass).changes.singleOrNull { it.id == down.id } ?: break
                    if (stack.value != start || change.isConsumed) break
                    val fraction = ((change.position.x - down.position.x) / size.width).coerceIn(0f, 1f)
                    if (!change.pressed) {
                        if (dragged) {
                            change.consume()
                            if (completesBackGesture(fraction, velocity.calculateVelocity().x)) input.finish()
                        }
                        break
                    }
                    if (!dragged) {
                        total += change.positionChange()
                        if (total.getDistance() < viewConfiguration.touchSlop) continue
                        if (total.x <= 0f || kotlin.math.abs(total.x) < kotlin.math.abs(total.y) * 1.5f) break
                        dragged = true
                    }
                    change.consume()
                    velocity.addPosition(change.uptimeMillis, change.position)
                    input.update(NavigationEvent(NavigationEvent.EDGE_LEFT, fraction, change.position.x.coerceAtLeast(0f), change.position.y.coerceAtLeast(0f), change.uptimeMillis))
                }
            } finally {
                input.cancel()
            }
        }
    },
)

class PredictiveBack {
    companion object {
        const val Idle = 0
        const val Drag = 1
        const val Commit = 2
        const val Cancel = 3
        private const val CommitMs = 375
        private const val HiddenHoldMs = 375L
    }

    private val gesture = android.view.animation.PathInterpolator(0.1f, 0.1f, 0f, 1f)
    private val vertical = android.view.animation.DecelerateInterpolator()
    private val emphasized = android.view.animation.PathInterpolator(
        android.graphics.Path().apply {
            moveTo(0f, 0f)
            cubicTo(0.05f, 0f, 0.133333f, 0.06f, 0.166666f, 0.4f)
            cubicTo(0.208333f, 0.82f, 0.25f, 1f, 1f, 1f)
        },
    )
    private val easeOutQuint = android.view.animation.PathInterpolator(0.23f, 1f, 0.32f, 1f)

    var phase by androidx.compose.runtime.mutableIntStateOf(Idle)
    var progress by androidx.compose.runtime.mutableFloatStateOf(0f)
    var commitRaw by androidx.compose.runtime.mutableFloatStateOf(0f)
    var scrim by androidx.compose.runtime.mutableFloatStateOf(1f)
    var touchY by androidx.compose.runtime.mutableFloatStateOf(0f)
    var startY = 0f
    var fromLeft = true
    var closingKey: String? = null
    var enteringKey: String? = null
    private var job: kotlinx.coroutines.Job? = null

    fun matches(key: String, target: String?) = target != null && (key == target || key.startsWith("$target:"))

    fun progress(event: androidx.navigationevent.NavigationEvent, stack: List<NavKey>) {
        if (phase == Commit) return
        if (phase != Drag) {
            if (stack.size < 2) return
            job?.cancel()
            hidden = null
            closingKey = stack[stack.lastIndex].toString()
            enteringKey = stack[stack.lastIndex - 1].toString()
            fromLeft = event.swipeEdge != androidx.navigationevent.NavigationEvent.EDGE_RIGHT
            startY = event.touchY
            scrim = 1f
            commitRaw = 0f
            phase = Drag
        }
        touchY = event.touchY
        progress = gesture.getInterpolation(event.progress.coerceIn(0f, 1f))
    }

    fun released(scope: kotlinx.coroutines.CoroutineScope) {
        if (phase != Drag) return
        job = scope.launch {
            androidx.compose.runtime.withFrameNanos { }
            if (phase != Drag) return@launch
            phase = Cancel
            val from = progress
            val duration = maxOf(120, (from * 220).toInt())
            val start = androidx.compose.runtime.withFrameNanos { it }
            while (true) {
                val now = androidx.compose.runtime.withFrameNanos { it }
                val f = (((now - start) / 1_000_000f) / duration).coerceIn(0f, 1f)
                val value = from * (1f - easeOutQuint.getInterpolation(f))
                progress = value
                scrim = if (from != 0f) value / from else 0f
                if (f >= 1f) break
            }
            reset()
        }
    }

    var hidden by androidx.compose.runtime.mutableStateOf<String?>(null)

    fun commit(scope: kotlinx.coroutines.CoroutineScope) {
        phase = Commit
        job?.cancel()
        job = scope.launch {
            val start = androidx.compose.runtime.withFrameNanos { it }
            while (true) {
                val now = androidx.compose.runtime.withFrameNanos { it }
                val f = (((now - start) / 1_000_000f) / CommitMs).coerceIn(0f, 1f)
                commitRaw = f
                scrim = 1f - f
                if (f >= 1f) break
            }
            val closed = closingKey
            hidden = closed
            reset()
            kotlinx.coroutines.delay(HiddenHoldMs)
            if (hidden == closed) hidden = null
        }
    }

    private fun reset() {
        phase = Idle
        progress = 0f
        commitRaw = 0f
        scrim = 1f
        closingKey = null
        enteringKey = null
    }

    fun commitCurve(raw: Float) = emphasized.getInterpolation(raw)
    fun verticalCurve(x: Float) = vertical.getInterpolation(x)

    fun close() {
        job?.cancel()
        hidden = null
        reset()
    }
}

internal data class BackCorners(val tl: Float, val tr: Float, val br: Float, val bl: Float) {
    fun scaled(scale: Float) = AbsoluteRoundedCornerShape(tl / scale, tr / scale, br / scale, bl / scale)
}

@Composable
private fun rememberBackCorners(predictive: PredictiveBack): BackCorners? {
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val active by remember(predictive) { derivedStateOf { predictive.phase != PredictiveBack.Idle } }
    return remember(view, configuration, active) {
        if (!active || Build.VERSION.SDK_INT < 31) return@remember null
        val insets = view.rootWindowInsets ?: return@remember null
        fun radius(position: Int) = insets.getRoundedCorner(position)?.radius?.toFloat() ?: 0f
        val tl = radius(RoundedCorner.POSITION_TOP_LEFT)
        val tr = radius(RoundedCorner.POSITION_TOP_RIGHT)
        val br = radius(RoundedCorner.POSITION_BOTTOM_RIGHT)
        val bl = radius(RoundedCorner.POSITION_BOTTOM_LEFT)
        if (tl + tr + br + bl == 0f) null else BackCorners(tl, tr, br, bl)
    }
}

private class PredictiveBackDecorator(predictive: PredictiveBack) : androidx.navigation3.runtime.NavEntryDecorator<NavKey>(
    decorate = { entry ->
        val key = entry.contentKey.toString()
        val corners = rememberBackCorners(predictive)
        val dark = com.pixelgram.android.ui.theme.LocalDarkTheme.current
        androidx.compose.runtime.DisposableEffect(key) {
            onDispose { if (predictive.matches(key, predictive.hidden)) predictive.hidden = null }
        }
        androidx.compose.foundation.layout.Box(
            androidx.compose.ui.Modifier
                .graphicsLayer {
                    if (predictive.matches(key, predictive.hidden)) {
                        alpha = 0f
                        return@graphicsLayer
                    }
                    val phase = predictive.phase
                    if (phase == PredictiveBack.Idle) return@graphicsLayer
                    val closing = predictive.matches(key, predictive.closingKey)
                    val entering = predictive.matches(key, predictive.enteringKey)
                    if (!closing && !entering) return@graphicsLayer
                    val w = size.width
                    val h = size.height
                    val p = predictive.progress
                    val margin = 8.dp.toPx()
                    val shift = 96.dp.toPx()
                    val dy = predictive.touchY - predictive.startY
                    fun yOffset(height: Float): Float {
                        val half = h / 2f
                        return (if (dy < 0) -1f else 1f) * predictive.verticalCurve(minOf(half, kotlin.math.abs(dy)) / half) * maxOf(0f, (h - height) / 2f - margin)
                    }
                    val closeScale = 1f + (0.85f - 1f) * p
                    val targetLeft = if (predictive.fromLeft) w - margin - w * 0.85f else (w - w * 0.85f) / 2f
                    val closeLeft = targetLeft * p
                    val closeTop = (h - h * 0.85f) / 2f * p + yOffset(h * closeScale)
                    val corner = 40.dp.toPx() * p
                    val enterBase = 0.95f
                    val enterOffset = maxOf(w * enterBase * 0.15f, shift)
                    val enterScale = enterBase * (1f + (0.85f - 1f) * p)
                    val enterCx = w / 2f - enterOffset
                    val enterCy = h / 2f + yOffset(h * closeScale)
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                    if (phase == PredictiveBack.Commit) {
                        val raw = predictive.commitRaw
                        val c = predictive.commitCurve(raw)
                        if (closing) {
                            val scale = closeScale + (1f - closeScale) * c
                            scaleX = scale
                            scaleY = scale
                            translationX = closeLeft + shift * c
                            translationY = closeTop * (1f - c)
                            alpha = maxOf(1f - 5f * raw, 0f)
                            shape = corners?.scaled(scaleX) ?: androidx.compose.foundation.shape.RoundedCornerShape(corner * (1f - c))
                            clip = true
                        } else {
                            val scale = enterScale + (1f - enterScale) * c
                            scaleX = scale
                            scaleY = scale
                            translationX = (enterCx - w * enterScale / 2f) * (1f - c)
                            translationY = (enterCy - h * enterScale / 2f) * (1f - c)
                            shape = corners?.scaled(scaleX) ?: androidx.compose.foundation.shape.RoundedCornerShape(corner * (1f - c))
                            clip = c < 1f
                        }
                    } else if (closing) {
                        scaleX = closeScale
                        scaleY = closeScale
                        translationX = closeLeft
                        translationY = closeTop
                        shape = corners?.scaled(scaleX) ?: androidx.compose.foundation.shape.RoundedCornerShape(corner)
                        clip = true
                    } else {
                        scaleX = enterScale
                        scaleY = enterScale
                        translationX = enterCx - w * enterScale / 2f
                        translationY = enterCy - h * enterScale / 2f
                        shape = corners?.scaled(scaleX) ?: androidx.compose.foundation.shape.RoundedCornerShape(corner)
                        clip = true
                    }
                }
                .drawWithContent {
                    drawContent()
                    if (predictive.phase != PredictiveBack.Idle && predictive.matches(key, predictive.enteringKey)) {
                        val a = (if (dark) 0.8f else 0.2f) * predictive.scrim
                        if (a > 0f) drawRect(androidx.compose.ui.graphics.Color.Black.copy(alpha = a))
                    }
                },
        ) { if (!predictive.matches(key, predictive.hidden)) entry.Content() }
    },
)

object NavMotion {
    private val spatial = androidx.compose.animation.core.spring<androidx.compose.ui.unit.IntOffset>(dampingRatio = 0.9f, stiffness = 680f)
    private val settle = androidx.compose.animation.core.spring<androidx.compose.ui.unit.IntOffset>(dampingRatio = 1f, stiffness = 680f)
    private val effects = androidx.compose.animation.core.spring<Float>(dampingRatio = 1f, stiffness = 950f)
    private const val Shift = 0.2f

    fun forward(): androidx.compose.animation.ContentTransform =
        (androidx.compose.animation.slideInHorizontally(spatial) { (it * Shift).toInt() } + fadeIn(effects)) togetherWith
            (androidx.compose.animation.slideOutHorizontally(spatial) { -(it * Shift).toInt() } + fadeOut(effects))

    fun backward(): androidx.compose.animation.ContentTransform =
        (androidx.compose.animation.slideInHorizontally(settle) { -(it * Shift).toInt() } + fadeIn(effects)) togetherWith
            (androidx.compose.animation.slideOutHorizontally(settle) { (it * Shift).toInt() } + fadeOut(effects))
}
