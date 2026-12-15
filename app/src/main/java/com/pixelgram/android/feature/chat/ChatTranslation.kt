package com.pixelgram.android.feature.chat

import com.pixelgram.android.AppGraph
import org.drinkless.tdlib.TdApi
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.coroutines.resume

internal enum class TranslationMode { Original, Telegram, AI }

internal class ChatTranslation {
    var mode by mutableStateOf(TranslationMode.Original)
    private val permits = Semaphore(2)
    private val cache = object : LinkedHashMap<List<Any>, String>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<List<Any>, String>?) = size > 500
    }

    @Composable
    fun display(message: UiMessage, graph: AppGraph, language: String): UiMessage {
        val engine = mode
        if (engine == TranslationMode.Original || message.service || message.id <= 0L || message.text.none { it.isLetter() }) return message
        val key = listOf(engine, language, message.id, message.text)
        val translated by key(key) { produceState(cache[key], key) {
            if (value != null) return@produceState
            delay(220)
            permits.withPermit {
                val result = withTimeoutOrNull(20000) {
                    if (engine == TranslationMode.AI) AiTranslation.translate(graph.appearance.state.value.copy(aiTarget = ""), message.text, java.util.Locale.forLanguageTag(language).getDisplayLanguage(java.util.Locale.ENGLISH))
                    else runCatching { graph.td.send(TdApi.TranslateMessageText(message.chatId, message.id, language, "")).text }.getOrNull()
                }
                ensureActive()
                if (!result.isNullOrBlank()) {
                    cache[key] = result
                    value = result
                }
            }
        } }
        val text = translated?.takeIf { it != message.text } ?: return message
        return message.copy(text = text, entities = emptyList())
    }
}
