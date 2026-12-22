package com.pixelgram.android

import android.app.Application
import java.io.File
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.account.Accounts
import com.pixelgram.android.feature.chat.*
import com.pixelgram.android.td.TdClient
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class PostingTest {
    @Test fun licenseAliasesMatchAvailableAssetsWithoutPartialWords() {
        val matches = LicenseReader.matches("gpl3 GPL-3.0 MIT Apache 2.0 LGPL-2.1-only gpl3+ NotGPL3 gpl3.1")
        assertEquals(listOf("GPL-3.0-only", "GPL-3.0-only", "MIT", "Apache-2.0", "LGPL-2.1-only", "GPL-3.0-or-later"), matches.map { it.second })
        matches.forEach { (_, name) -> context.assets.open("licenses/$name.txt").use { assertTrue(it.read() >= 0) } }
    }

    @Test fun sourceViewerAndCommandAreExplicit() {
        assertTrue(DocumentViewer.accepts("sample.RS"))
        assertEquals("python", DocumentViewer.kind("foo.PY"))
        assertFalse(DocumentViewer.accepts("data.bin"))
        assertNull(PythonConsole.code("text .py 123"))
        assertEquals("print(1)", PythonConsole.code(""".py "print(1)" """))
    }

    @Test fun profileNamePreferenceIsSharedByPrivateChatTitles() {
        val graph = AppGraph(context, offline = true)
        try {
            val chat = TdApi.Chat().apply { title = "Contact"; type = TdApi.ChatTypePrivate(42) }
            graph.store.setLocalName(42L, "Local")
            graph.store.setOriginalName(42L, "Public")
            assertEquals("Local", graph.store.displayTitle(chat))
            graph.store.setShowServerName(42L, true)
            assertEquals("Public", graph.store.displayTitle(chat))
            graph.store.setShowServerName(42L, false)
            assertEquals("Local", graph.store.displayTitle(chat))
        } finally {
            graph.scope.cancel()
        }
    }

    @Test fun hiddenChatsSurviveReopeningAndStayLocalToAccount() {
        val graph = AppGraph(context, offline = true)
        val other = TdClient(context, graph.scope, true, accountId = 2)
        try {
            graph.store.setHidden(33L, true)
            assertTrue(33L in com.pixelgram.android.td.TdStore(graph.td, graph.scope, context).hidden.value)
            assertFalse(33L in com.pixelgram.android.td.TdStore(other, graph.scope, context).hidden.value)
            graph.store.setHidden(33L, false)
            assertTrue(graph.store.hidden.value.isEmpty())
        } finally {
            graph.scope.cancel()
        }
    }

    @Test fun eligibleAccountsKeepSwitcherOrderAheadOfChannels() {
        val accounts = listOf(42L, 7L, 15L, 3L)
        val rows = listOf(-2L, 3L, -4L, 15L, 42L)
        assertEquals(listOf(42L, 15L, 3L, -2L, -4L), orderedSenders(accounts, rows) { id -> id.takeIf { it > 0 } })
        assertEquals(listOf(-9L, 15L, 3L), orderedSenders(accounts, listOf(3L, -9L, 15L)) {
            if (it == -9L) 42L else it
        })
    }

    @Test fun nonMembersCannotPostEvenWhenBasicMessagesAreAllowed() {
        val restricted = TdApi.ChatMemberStatusRestricted().apply {
            permissions = TdApi.ChatPermissions().apply { canSendBasicMessages = true }
        }
        assertFalse(mayPost(restricted, false, true))
        restricted.isMember = true
        assertTrue(mayPost(restricted, false, true))
        for (status in listOf(TdApi.ChatMemberStatusLeft(), TdApi.ChatMemberStatusBanned(), TdApi.ChatMemberStatusCreator())) {
            assertFalse(mayPost(status, false, true))
            assertFalse(mayPost(status, true, true))
        }
    }

    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val user = TdApi.User().apply { id = 42; firstName = "Other"; lastName = "Account" }
    private val group = TdApi.Supergroup().apply { id = 23; status = TdApi.ChatMemberStatusMember() }
    private val type = TdApi.ChatTypeSupergroup(23, false)
    private val chat = TdApi.Chat().apply {
        id = -1000000000023
        type = this@PostingTest.type
        permissions = TdApi.ChatPermissions().apply { canSendBasicMessages = true }
    }
    private var memberOverride: TdApi.ChatMemberStatus? = null

    @Test fun serverRestrictionOverridesCachedGroupPermission() = runBlocking {
        val client = TdClient(context, this, true)
        fake(client)
        val profile = requireNotNull(client.postingProfile(chat.id, user.id))
        memberOverride = TdApi.ChatMemberStatusBanned()
        assertNull(client.postingProfile(chat.id, user.id))
        var sentAsBanned = false
        assertTrue(runCatching { profile.post(chat.id, 0) { sentAsBanned = true } }.isFailure)
        assertFalse(sentAsBanned)
    }

    @Test fun installedPythonPackagesProtectDependenciesAndUninstallLocally() {
        val dir = PythonEngine.directory(context).apply { mkdirs() }
        val catalog = File(dir, "pyodide-lock.json")
        catalog.writeText("""{"packages":{"a":{"file_name":"a.whl","depends":["b"]},"b":{"file_name":"b.whl","depends":[]},"c":{"file_name":"c.whl","depends":[]}}}""")
        File(dir, "a.whl").createNewFile()
        File(dir, "b.whl").createNewFile()
        val libs = PythonEngine.libraries(context)
        assertEquals(listOf("a", "b"), libs.filter { it.installed }.map { it.name })
        assertTrue(runCatching { PythonEngine.removeFiles(context, libs[1]) }.isFailure)
        PythonEngine.removeFiles(context, libs[0])
        assertTrue(File(dir, "b.whl").exists())
        assertFalse(File(dir, "a.whl").exists())
        PythonEngine.removeFiles(context, null)
        assertFalse(catalog.exists())
        assertFalse(File(dir, "b.whl").exists())
    }

    @Test fun readingDoesNotMoveTheEntryDivider() {
        val opened = com.pixelgram.android.feature.chat.ChatUi(unreadAnchor = 20L, lastReadInbox = 20L, unreadCount = 8)
        val read = opened.readThrough(25L, 3).readThrough(28L, 0)
        assertEquals(20L, read.unreadAnchor)
        assertEquals(28L, read.lastReadInbox)
        assertEquals(0, read.unreadCount)
    }

    private val switches = mutableListOf<TdApi.MessageSender>()
    private var loadedTopic = 0
    private val sent = CompletableDeferred<TdApi.SendMessage>()
    private fun fake(client: TdClient) {
        client.offlineReply = { call ->
            when (call) {
                is TdApi.OpenChat, is TdApi.CloseChat -> TdApi.Ok()
                is TdApi.GetForumTopic -> {
                    loadedTopic = call.forumTopicId
                    TdApi.ForumTopic()
                }
                is TdApi.GetMe -> user
                is TdApi.GetChat -> chat
                is TdApi.GetChatMember -> TdApi.ChatMember().apply { status = memberOverride ?: group.status }
                is TdApi.GetSupergroup -> group
                is TdApi.GetSupergroupFullInfo -> TdApi.SupergroupFullInfo()
                is TdApi.GetChatAvailableMessageSenders -> TdApi.ChatMessageSenders().apply {
                    senders = arrayOf(TdApi.ChatMessageSender(TdApi.MessageSenderUser(user.id), false))
                }
                is TdApi.SetChatMessageSender -> {
                    switches.add(call.messageSenderId)
                    TdApi.Ok()
                }
                is TdApi.SendMessage -> {
                    sent.complete(call)
                    TdApi.Message()
                }
                else -> null
            }
        }
    }

    @Test fun channelRequiresSignaturesAndPostingRights() = runBlocking {
        val client = TdClient(context, this, true)
        fake(client)
        type.isChannel = true
        group.status = TdApi.ChatMemberStatusAdministrator().apply {
            rights = TdApi.ChatAdministratorRights().apply { canPostMessages = true }
        }
        assertNull(client.postingProfile(chat.id, user.id))
        group.signMessages = true
        assertNotNull(client.postingProfile(chat.id, user.id))
        group.signMessages = false
        group.showMessageSender = true
        assertNotNull(client.postingProfile(chat.id, user.id))
        (group.status as TdApi.ChatMemberStatusAdministrator).rights.canPostMessages = false
        assertNull(client.postingProfile(chat.id, user.id))
    }

    @Test fun rechecksMembershipAndRestoresOriginalChannel() = runBlocking {
        val client = TdClient(context, this, true)
        fake(client)
        assertNull(client.postingProfile(chat.id, 123))
        chat.messageSenderId = TdApi.MessageSenderChat(-123)
        val profile = requireNotNull(client.postingProfile(chat.id, user.id))
        profile.post(chat.id, 0) { assertSame(client, this) }
        assertEquals(42L, (switches.first() as TdApi.MessageSenderUser).userId)
        assertEquals(-123L, (switches.last() as TdApi.MessageSenderChat).chatId)
        group.status = TdApi.ChatMemberStatusLeft()
        var called = false
        assertTrue(runCatching { profile.post(chat.id, 0) { called = true } }.isFailure)
        assertFalse(called)
        assertNull(client.postingProfile(chat.id, user.id))
    }

    @Test fun onlySelectedClientSendsAndActiveChatReceivesIncomingMessage() = runBlocking {
        context.getSharedPreferences("accounts", Context.MODE_PRIVATE).edit().putString("ids", "0,1").commit()
        Accounts.remember(context, 1, "Other Account", "", user.id)
        val graph = AppGraph(context, offline = true)
        val other = graph.postingClient(1)
        fake(other)
        var wrongClient = false
        graph.td.offlineReply = { if (it is TdApi.SendMessage) wrongClient = true; null }
        val controller = ChatController(graph, chat.id, topicId = 99)
        try {
            controller.posting.value = requireNotNull(other.postingProfile(chat.id, user.id))
            controller.send("Hello")
            val request = withTimeout(5000) { sent.await() }
            assertEquals(99, loadedTopic)
            assertFalse(wrongClient)
            assertEquals(chat.id, request.chatId)
            assertTrue(request.topicId is TdApi.MessageTopicForum)
            val text = request.inputMessageContent as TdApi.InputMessageText
            assertEquals("Hello", text.text.text)
            assertFalse(text.clearDraft)
            val incoming = TdApi.Message().apply {
                id = 1024L
                chatId = chat.id
                topicId = TdApi.MessageTopicForum(99)
                senderId = TdApi.MessageSenderUser(user.id)
                content = TdApi.MessageText().apply { this.text = TdApi.FormattedText("Hello", emptyArray()) }
            }
            graph.td.offlineReply = { if (it is TdApi.GetMessage && it.messageId == incoming.id) incoming else null }
            withTimeout(5000) { graph.topicDeliveries.subscriptionCount.first { it > 0 } }
            other.emit(TdApi.UpdateMessageSendSucceeded().apply { message = incoming })
            val received = withTimeout(5000) {
                controller.state.first { state -> state.messages.any { it.id == incoming.id } }.messages.first { it.id == incoming.id }
            }
            assertFalse(received.outgoing)
            assertEquals(user.id, received.senderId)
        } finally {
            controller.close()
            graph.scope.cancel()
        }
    }
}
