package com.pixelgram.android.notify

import android.content.Context
import androidx.work.*
import com.google.android.gms.tasks.Tasks
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.pixelgram.android.PixelApp
import com.pixelgram.android.account.Accounts
import com.pixelgram.android.td.TdException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.json.JSONObject

internal fun startPush(app: PixelApp) {
    val account = Accounts.active(app)
    app.graph.scope.launch {
        app.graph.td.authorizationState.collect { state ->
            when (state) {
                is TdApi.AuthorizationStateReady -> register(app, account, ExistingWorkPolicy.KEEP)
                is TdApi.AuthorizationStateLoggingOut -> {
                    app.receivers().edit().remove("receiver_$account").apply()
                    WorkManager.getInstance(app).cancelUniqueWork("register_$account")
                }
                else -> Unit
            }
        }
    }
}

private fun Context.receivers() = getSharedPreferences("push_receivers", Context.MODE_PRIVATE)

private fun register(context: Context, account: Int, policy: ExistingWorkPolicy) {
    val work = OneTimeWorkRequestBuilder<RegisterPushWorker>()
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .setInputData(workDataOf("account" to account))
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork("register_$account", policy, work)
}

class RegisterPushWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val account = inputData.getInt("account", -1)
        if (account != Accounts.active(applicationContext)) return Result.success()
        val td = (applicationContext as PixelApp).graph.td
        return boundedWork {
            td.authorizationState.first { it is TdApi.AuthorizationStateReady }
            val token = runInterruptible(Dispatchers.IO) {
                Tasks.await(FirebaseMessaging.getInstance().token, 12, TimeUnit.SECONDS)
            }
            val me = td.send(TdApi.GetMe()).id
            val others = Accounts.all(applicationContext).map { it.userId }.filter { it != 0L && it != me }.distinct().toLongArray()
            if (account != Accounts.active(applicationContext)) return@boundedWork
            val receiver = td.send(TdApi.RegisterDevice(TdApi.DeviceTokenFirebaseCloudMessaging(token, true), others))
            if (td.authorizationState.value is TdApi.AuthorizationStateReady) {
                applicationContext.receivers().edit().putLong("receiver_$account", receiver.id).apply()
            }
        }
    }
}

class GoogleMessages : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        register(this, Accounts.active(this), ExistingWorkPolicy.REPLACE)
    }

    override fun onDeletedMessages() = enqueue(null)

    override fun onMessageReceived(message: RemoteMessage) {
        val payload = JSONObject(message.data)
        payload.put("google.sentTime", message.sentTime)
        payload.put("google.sent_time", message.sentTime)
        message.notification?.sound?.let { payload.put("google.notification.sound", it) }
        enqueue(payload.toString())
    }

    private fun enqueue(payload: String?) {
        val work = OneTimeWorkRequestBuilder<PushWorker>()
            .setInputData(workDataOf("account" to Accounts.active(this), "payload" to payload))
            .apply {
                if (android.os.Build.VERSION.SDK_INT >= 31) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            }
            .build()
        WorkManager.getInstance(this).enqueue(work)
    }
}

class PushWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val account = inputData.getInt("account", -1)
        val expected = applicationContext.receivers().getLong("receiver_$account", 0L)
        val payload = inputData.getString("payload")
        val receiver = payload?.let { runCatching { Client.execute(TdApi.GetPushReceiverId(it)).id }.getOrNull() }
        if (account != Accounts.active(applicationContext)) return Result.success()
        if (receiver != null && receiver != 0L && !acceptPush(account, Accounts.active(applicationContext), expected, receiver)) return Result.success()
        val graph = (applicationContext as PixelApp).graph
        return boundedWork {
            graph.td.authorizationState.first { it is TdApi.AuthorizationStateReady }
            if (account != Accounts.active(applicationContext)) return@boundedWork
            graph.td.send(TdApi.SetOption("notification_group_count_max", TdApi.OptionValueInteger(10L)))
            val sync = if (payload == null || receiver == null || receiver == 0L) true else try {
                graph.td.send(TdApi.ProcessPushNotification(payload))
                false
            } catch (error: TdException) {
                if (error.error.code != 406) throw error
                true
            }
            if (sync) graph.td.send(TdApi.GetApplicationConfig())
            graph.store.connection.first { it is TdApi.ConnectionStateReady }
            graph.td.notificationsPending.first { !it }
        }
    }
}

private suspend fun CoroutineWorker.boundedWork(block: suspend () -> Unit): ListenableWorker.Result {
    try {
        if (withTimeoutOrNull(25_000L) { block() } != null) return ListenableWorker.Result.success()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
    }
    return if (runAttemptCount < 2) ListenableWorker.Result.retry() else ListenableWorker.Result.failure()
}
