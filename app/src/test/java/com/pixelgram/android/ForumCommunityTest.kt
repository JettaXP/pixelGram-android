@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.pixelgram.android

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItemDefaults
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import com.pixelgram.android.feature.chats.ChatListItem
import com.pixelgram.android.util.chatListTime
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation3.runtime.NavKey
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.feature.chat.ForumScreen
import com.pixelgram.android.feature.chats.ForumRow
import com.pixelgram.android.feature.community.TdCommunityHost
import com.pixelgram.android.feature.community.TdCommunityWindows
import com.pixelgram.android.nav.ForumKey
import com.pixelgram.android.nav.MainKey
import com.pixelgram.android.nav.Navigator
import com.pixelgram.android.td.LIST_MAIN
import com.pixelgram.android.td.MessagePreview
import com.pixelgram.android.td.PreviewKind
import com.pixelgram.android.ui.theme.PixelTheme
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-w412dp-h800dp-xhdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ForumCommunityTest {
    @get:Rule val rule = createComposeRule()

    @Test fun forumAndCommunityHaveSeparateTapTargets() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val graph = AppGraph(context, offline = true)
        val stack = mutableStateListOf<NavKey>(MainKey)
        val navigator = Navigator(stack)
        val date = (System.currentTimeMillis() / 1000).toInt()
        var toggles = 0
        fun photo(id: Int, color: Int): TdApi.ChatPhotoInfo {
            val image = File(context.cacheDir, "$id.png")
            val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
            image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val file = TdApi.File().apply {
                this.id = id
                local = TdApi.LocalFile(image.path, true, true, false, true, 0, 0, 0)
            }
            return TdApi.ChatPhotoInfo(file, file, null, false, false)
        }
        val forum = TdApi.Chat().apply {
            id = -10042L
            title = "Forum"
            type = TdApi.ChatTypeSupergroup(42, false)
            photo = photo(81, android.graphics.Color.RED)
            positions = arrayOf(TdApi.ChatPosition(TdApi.ChatListMain(), 1L, false, null))
            notificationSettings = TdApi.ChatNotificationSettings()
            unreadCount = 5
        }
        val group = TdApi.Chat().apply {
            id = -10043L
            title = "Sibling chat"
            type = TdApi.ChatTypeSupergroup(43, false)
            positions = emptyArray()
        }
        graph.td.offlineReply = { request ->
            when (request) {
                is TdApi.GetForumTopics -> TdApi.ForumTopics().apply {
                    topics = arrayOf(TdApi.ForumTopic().apply {
                        info = TdApi.ForumTopicInfo().apply { forumTopicId = 3; name = "News"; icon = TdApi.ForumTopicIcon() }
                        unreadCount = 1
                        lastReadInboxMessageId = 90L
                        notificationSettings = TdApi.ChatNotificationSettings()
                    })
                }
                is TdApi.GetSupergroupFullInfo -> TdApi.SupergroupFullInfo().apply { communityId = 7 }
                is TdApi.GetCommunityFullInfo -> if (request.communityId == 7L) TdApi.CommunityFullInfo().apply {
                    chats = arrayOf(TdApi.CommunityChat(forum.id, true, false), TdApi.CommunityChat(group.id, true, false))
                } else null
                is TdApi.GetChat -> if (request.chatId == forum.id) forum else group
                is TdApi.DownloadFile -> forum.photo?.small?.takeIf { it.id == request.fileId }
                else -> null
            }
        }
        try {
            rule.setContent {
                PixelTheme(graph.appearance.state.value.copy(dynamicColor = false, scrollChatTitles = false)) {
                    CompositionLocalProvider(LocalGraph provides graph) {
                        val row = graph.store.snapshot.collectAsState().value.lists[LIST_MAIN]?.singleOrNull()
                        Surface {
                            if (stack.last() is ForumKey) ForumScreen(graph, forum.id, navigator)
                            else if (row != null) Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                            ) {
                                for (outgoing in listOf(false, true)) {
                                    val preview = MessagePreview("Sam", PreviewKind.Text, "Hello", messageId = 91L, topicId = 3)
                                    ForumRow(graph, navigator, row.copy(date = date, outgoing = outgoing, preview = preview), if (outgoing) 1 else 0, 3, modifier = Modifier.testTag("forum-$outgoing"),
                                        selected = false, selecting = false, toggle = { toggles++ }, onNeedPhoto = {})
                                }
                                ChatListItem(
                                    row.copy(title = "ZIPLAP. MOG-BATTLE/ МОГГЕД very long chat name", date = date,
                                        communityId = 0L, unread = 42, preview = MessagePreview(null, PreviewKind.Text, "Photo")),
                                    2, 3, {}, {}, Modifier.testTag("ordinary"),
                                )
                            }
                        }
                        TdCommunityHost(graph, navigator)
                    }
                }
            }
            graph.td.emit(TdApi.UpdateSupergroup(TdApi.Supergroup().apply { id = 42; isForum = true }))
            graph.td.emit(TdApi.UpdateNewChat(forum))
            rule.waitUntil(30000) { graph.store.snapshot.value.chatCommunities[forum.id] == 7L }
            graph.td.emit(TdApi.UpdateCommunity(TdApi.Community().apply {
                id = 7
                name = "Travellers"
                haveAccess = true
                photo = photo(82, android.graphics.Color.BLUE)
            }))
            rule.waitUntil(30000) { graph.store.snapshot.value.files.containsKey(82) }
            val arrows = rule.onAllNodesWithContentDescription("Travellers")
            arrows.assertCountEquals(2)
            val height = rule.onNodeWithTag("ordinary").fetchSemanticsNode().boundsInRoot.height
            val first = rule.onNodeWithTag("forum-false").fetchSemanticsNode().boundsInRoot
            val second = rule.onNodeWithTag("forum-true").fetchSemanticsNode().boundsInRoot
            assertTrue(first.bottom < second.top)
            for (outgoing in listOf(false, true)) {
                assertEquals(height, rule.onNodeWithTag("forum-$outgoing").fetchSemanticsNode().boundsInRoot.height, 1f)
            }
            val times = rule.onAllNodesWithText(chatListTime(date), useUnmergedTree = true)
            times.assertCountEquals(3)
            for (node in times.fetchSemanticsNodes()) assertTrue(node.boundsInRoot.width > node.boundsInRoot.height)
            rule.onAllNodesWithText(forum.title, useUnmergedTree = true)[0].performTouchInput { longClick() }
            rule.onAllNodesWithText("Hello", useUnmergedTree = true)[1].performTouchInput { longClick() }
            rule.runOnIdle {
                assertEquals(2, toggles)
                assertEquals(MainKey, stack.last())
            }
            val dir = File(System.getProperty("screens.dir") ?: "build/screens").apply { mkdirs() }
            File(dir, "forum-rows.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
            arrows[1].performTouchInput { click() }
            rule.onNodeWithText(group.title).assertIsDisplayed()
            rule.runOnIdle {
                assertEquals(MainKey, stack.last())
                TdCommunityWindows.open = null
            }
            rule.onAllNodesWithText("Hello", useUnmergedTree = true)[0].performTouchInput { click() }
            rule.runOnIdle {
                assertEquals(com.pixelgram.android.nav.ChatKey(forum.id, 3), stack.last())
                navigator.back()
                navigator.back()
                com.pixelgram.android.nav.PendingNav.jump = null
            }
            rule.onAllNodesWithText(forum.title, useUnmergedTree = true)[0].performTouchInput { click() }
            rule.runOnIdle { assertEquals(ForumKey(forum.id), stack.last()) }
            rule.onNodeWithContentDescription("Travellers").assertDoesNotExist()
            rule.runOnIdle { navigator.back() }
            graph.td.emit(TdApi.UpdateSupergroupFullInfo(42, TdApi.SupergroupFullInfo().apply { communityId = 0 }))
            rule.waitUntil(30000) { forum.id !in graph.store.snapshot.value.chatCommunities }
            arrows.assertCountEquals(0)
            rule.onAllNodesWithText(forum.title).assertCountEquals(2)
        } finally {
            TdCommunityWindows.open = null
            graph.scope.cancel()
        }
    }
}
