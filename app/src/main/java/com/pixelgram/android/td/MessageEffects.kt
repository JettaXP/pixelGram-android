package com.pixelgram.android.td

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.drinkless.tdlib.TdApi

object MessageEffects {
    @Volatile
    var ids: List<Long> = emptyList()

    private val cache = java.util.concurrent.ConcurrentHashMap<Long, TdApi.MessageEffect>()
    private val lock = Mutex()

    suspend fun load(td: TdClient, id: Long): TdApi.MessageEffect = cache[id] ?: lock.withLock {
        cache[id] ?: td.send(TdApi.GetMessageEffect(id)).also { cache[id] = it }
    }
}
