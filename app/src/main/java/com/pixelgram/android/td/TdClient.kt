package com.pixelgram.android.td

import android.content.Context
import android.os.Build
import com.pixelgram.android.BuildConfig
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

class TdException(val error: TdApi.Error) : Exception("${error.code}: ${error.message}")

class TdClient(
    private val context: Context,
    private val scope: CoroutineScope,
    private val offline: Boolean = false,
    val accountId: Int = com.pixelgram.android.account.Accounts.active(context),
) {
    private val secondary = accountId != com.pixelgram.android.account.Accounts.active(context)
    internal val postMutex = kotlinx.coroutines.sync.Mutex()
    internal val logs = DebugLogs(com.pixelgram.android.feature.settings.DebugFlags.get(context, "logs"))
    private val updateFlow = MutableSharedFlow<TdApi.Object>(extraBufferCapacity = 4096)
    val updates: SharedFlow<TdApi.Object> = updateFlow.asSharedFlow()

    private val authFlow = MutableStateFlow<TdApi.AuthorizationState?>(null)
    val authorizationState: StateFlow<TdApi.AuthorizationState?> = authFlow.asStateFlow()
    private val pendingFlow = MutableStateFlow(false)
    val notificationsPending = pendingFlow.asStateFlow()

    private val keys = context.getSharedPreferences("tdlib_keys", Context.MODE_PRIVATE)
    private val keysFlow = MutableStateFlow(apiId() != 0 && apiHash().isNotBlank())
    val hasKeys: StateFlow<Boolean> = keysFlow.asStateFlow()
    private var waitingForKeys = false

    private fun apiId(): Int = BuildConfig.API_ID.takeIf { it != 0 } ?: keys.getInt("api_id", 0)

    private fun apiHash(): String = BuildConfig.API_HASH.ifBlank { keys.getString("api_hash", "").orEmpty() }

    @Volatile
    private var client: Client? = if (offline) {
        null
    } else {
        Client.execute(TdApi.SetLogVerbosityLevel(if (BuildConfig.DEBUG) 2 else 1))
        Client.create(::onUpdate, null, null)
    }

    var offlineReply: ((TdApi.Function<*>) -> TdApi.Object?)? = null

    fun emit(update: TdApi.Object) = onUpdate(update)

    fun setKeys(id: Int, hash: String) {
        keys.edit().putInt("api_id", id).putString("api_hash", hash).apply()
        val send = synchronized(this) {
            keysFlow.value = true
            waitingForKeys.also { waitingForKeys = false }
        }
        if (send) scope.launch { runCatching { send(parameters()) } }
    }

    private fun onUpdate(update: TdApi.Object) {
        if (logs.enabled && (update is TdApi.UpdateConnectionState || update is TdApi.UpdateMessageSendFailed)) {
            if (update is TdApi.UpdateConnectionState) logs.record(update.state) else logs.record(update, (update as TdApi.UpdateMessageSendFailed).error)
        }
        if (update is TdApi.UpdateHavePendingNotifications) {
            pendingFlow.value = update.haveDelayedNotifications || update.haveUnreceivedNotifications
        }
        if (update is TdApi.UpdateAuthorizationState) {
            authFlow.value = update.authorizationState
            if (update.authorizationState is TdApi.AuthorizationStateClosed && !offline) client = Client.create(::onUpdate, null, null)
            if (update.authorizationState is TdApi.AuthorizationStateWaitTdlibParameters) {
                val ready = synchronized(this) { keysFlow.value.also { if (!it) waitingForKeys = true } }
                if (ready) scope.launch { runCatching { send(parameters()) } }
            }
        }
        updateFlow.tryEmit(update)
    }

    private fun parameters() = TdApi.SetTdlibParameters().apply {
        val account = accountId
        val root = File(context.filesDir, com.pixelgram.android.account.Accounts.databaseDir(account))
        useTestDc = false
        databaseDirectory = root.absolutePath
        filesDirectory = File(context.filesDir, com.pixelgram.android.account.Accounts.filesDir(account)).absolutePath
        databaseEncryptionKey = ByteArray(0)
        useFileDatabase = true
        useChatInfoDatabase = true
        useMessageDatabase = true
        useSecretChats = true
        apiId = apiId()
        apiHash = apiHash()
        systemLanguageCode = Locale.getDefault().language.ifBlank { "en" }
        deviceModel = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"
        systemVersion = "Android ${Build.VERSION.RELEASE}"
        applicationVersion = BuildConfig.VERSION_NAME
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun <T : TdApi.Object> send(function: TdApi.Function<T>): T {
        if (!PaidMessages.prepare(context, function, secondary) { runCatching { raw(it) }.getOrNull() }) {
            throw TdException(TdApi.Error(400, "DECLINED_BY_USER"))
        }
        if (SensitiveRequests.isSensitive(function) && SensitiveRequests.enabled(context) && !SensitiveRequests.confirm(function)) {
            throw TdException(TdApi.Error(400, "DECLINED_BY_USER"))
        }
        return raw(function)
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : TdApi.Object> raw(function: TdApi.Function<T>): T =
        suspendCancellableCoroutine { continuation ->
            val client = client ?: return@suspendCancellableCoroutine when (val reply = offlineReply?.invoke(function)) {
                null, is TdApi.Error -> continuation.resumeWithException(TdException(reply as? TdApi.Error ?: TdApi.Error(406, "OFFLINE")))
                else -> continuation.resume(reply as T)
            }
            client.send(function) { result ->
                if (logs.enabled) logs.record(function, result as? TdApi.Error)
                if (result is TdApi.Error) {
                    continuation.resumeWithException(TdException(result))
                } else {
                    continuation.resume(result as T)
                }
            }
        }

    internal suspend fun sendAndSaveAnimation(request: TdApi.SendMessage) {
        val pending = CompletableDeferred<Long>()
        val observer = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val result = withTimeoutOrNull(600000L) {
                updates.first { update ->
                    when (update) {
                        is TdApi.UpdateMessageSendSucceeded -> update.message.chatId == request.chatId && update.oldMessageId == pending.await()
                        is TdApi.UpdateMessageSendFailed -> update.message.chatId == request.chatId && update.oldMessageId == pending.await()
                        else -> false
                    }
                }
            }
            if (result is TdApi.UpdateMessageSendSucceeded) saveSentAnimation(result.message)
        }
        try {
            val message = send(request)
            if (message.sendingState is TdApi.MessageSendingStatePending) pending.complete(message.id)
            else if (message.sendingState == null) saveSentAnimation(message)
        } finally {
            if (!pending.isCompleted) observer.cancel()
        }
    }

    private suspend fun saveSentAnimation(message: TdApi.Message) {
        val animation = (message.content as? TdApi.MessageAnimation)?.animation ?: return
        if (animation.mimeType == "video/mp4") runCatching { send(TdApi.AddSavedAnimation(TdApi.InputFileId(animation.animation.id))) }
    }

    fun fire(function: TdApi.Function<*>) {
        client?.send(function, null)
    }
}
