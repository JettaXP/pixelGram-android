package com.pixelgram.android.feature.chat

import com.pixelgram.android.td.TdClient
import org.drinkless.tdlib.TdApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal suspend fun <T : TdApi.Object> TdClient.request(call: TdApi.Function<T>): T = send(call)

internal data class PostingProfile(val client: TdClient, val userId: Long, val name: String, val premium: Boolean)

internal fun <T> orderedSenders(accountIds: List<Long>, rows: List<T>, owner: (T) -> Long?): List<T> {
    val positions = accountIds.withIndex().associate { it.value to it.index }
    return rows.sortedBy { row -> owner(row)?.let { positions[it] ?: accountIds.size } ?: Int.MAX_VALUE }
}

internal fun mayPost(status: TdApi.ChatMemberStatus?, channel: Boolean, basicAllowed: Boolean): Boolean = when (status) {
    is TdApi.ChatMemberStatusCreator -> status.isMember && (channel || !status.isAnonymous)
    is TdApi.ChatMemberStatusAdministrator -> if (channel) status.rights.canPostMessages else !status.rights.isAnonymous
    is TdApi.ChatMemberStatusRestricted -> !channel && status.isMember && status.permissions.canSendBasicMessages
    is TdApi.ChatMemberStatusMember -> !channel && basicAllowed
    else -> false
}

internal suspend fun TdClient.postingProfile(chatId: Long, expected: Long): PostingProfile? {
    val me = request(TdApi.GetMe())
    if (expected == 0L || expected != me.id) return null
    val chat = request(TdApi.GetChat(chatId))
    val access = postingAccess(chat) ?: return null
    if (!access.basic) {
        val member = request(TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(expected)))
        if (!mayPost(member.status, access.channel, chat.permissions.canSendBasicMessages)) return null
    }
    if (!access.signatureOnly && (access.channel || chat.messageSenderId is TdApi.MessageSenderChat)) {
        val allowed = request(TdApi.GetChatAvailableMessageSenders(chatId)).senders.any {
            (it.sender as? TdApi.MessageSenderUser)?.userId == expected && (!it.needsPremium || me.isPremium)
        }
        if (!allowed) return null
    }
    return PostingProfile(this, me.id, listOf(me.firstName, me.lastName).joinToString(" ").trim(), me.isPremium)
}

internal data class PostingAccess(val channel: Boolean, val signatureOnly: Boolean, val basic: Boolean)

internal suspend fun TdClient.postingAccess(chat: TdApi.Chat): PostingAccess? {
    val allowed = chat.permissions.canSendBasicMessages
    return when (val type = chat.type) {
        is TdApi.ChatTypeBasicGroup -> {
            val group = request(TdApi.GetBasicGroup(type.basicGroupId))
            if (!mayPost(group.status, false, allowed)) return null
            PostingAccess(false, false, true)
        }
        is TdApi.ChatTypeSupergroup -> {
            val group = request(TdApi.GetSupergroup(type.supergroupId))
            if (type.isChannel && !group.signMessages && !group.showMessageSender) return null
            if (!mayPost(group.status, type.isChannel, allowed)) return null
            PostingAccess(type.isChannel, type.isChannel && !group.showMessageSender, false)
        }
        else -> null
    }
}

internal suspend fun PostingProfile.post(chatId: Long, replyId: Long, action: suspend TdClient.() -> Unit) {
    client.postMutex.withLock {
        check(client.request(TdApi.GetMe()).id == userId)
        val chat = client.request(TdApi.GetChat(chatId))
        val access = checkNotNull(client.postingAccess(chat))
        if (!access.basic) {
            val member = client.request(TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(userId)))
            check(mayPost(member.status, access.channel, chat.permissions.canSendBasicMessages))
        }
        check(!access.basic || replyId == 0L)
        val previous = chat.messageSenderId
        val switch = !access.signatureOnly && (previous is TdApi.MessageSenderChat || access.channel && previous == null)
        if (switch) {
            val allowed = client.request(TdApi.GetChatAvailableMessageSenders(chatId)).senders.any {
                (it.sender as? TdApi.MessageSenderUser)?.userId == userId && (!it.needsPremium || premium)
            }
            check(allowed)
            client.request(TdApi.SetChatMessageSender(chatId, TdApi.MessageSenderUser(userId)))
        }
        try {
            client.action()
        } finally {
            if (switch) withContext(NonCancellable) {
                runCatching { client.request(TdApi.SetChatMessageSender(chatId, previous ?: TdApi.MessageSenderChat(chatId))) }
            }
        }
    }
}
