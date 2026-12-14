package com.pixelgram.android.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

internal data class ChatVariable(
    val name: String,
    val text: String,
    val emojiId: Long = 0,
    val emoji: String = "",
    val mono: Boolean = false,
)

internal data class ChatVariables(
    val trigger: String = "&",
    val showIcons: Boolean = true,
    val entries: List<ChatVariable> = emptyList(),
) {
    fun matches(query: String) = entries.filter { it.name.startsWith(query, ignoreCase = true) }

    companion object {
        fun validTrigger(value: String): Boolean {
            if (value.isBlank() || '@' in value || value.any { it.isISOControl() }) return false
            val iterator = android.icu.text.BreakIterator.getCharacterInstance()
            iterator.setText(value)
            return iterator.next() == value.length && Character.getType(value.codePointAt(0)) !in
                listOf(Character.FORMAT.toInt(), Character.SURROGATE.toInt(), Character.NON_SPACING_MARK.toInt())
        }
    }
}

internal class ChatVariableStore(context: Context, userId: Long) {
    private val prefs = context.getSharedPreferences("chat_variables_$userId", Context.MODE_PRIVATE)
    var state by mutableStateOf(read())
        private set

    private fun read(): ChatVariables {
        val array = runCatching { JSONArray(prefs.getString("entries", "[]")) }.getOrNull() ?: JSONArray()
        val entries = buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val name = item.optString("name")
                val text = item.optString("text")
                if (name.isNotBlank() && text.isNotBlank()) {
                    add(ChatVariable(name, text, item.optLong("id"), item.optString("emoji"), item.optBoolean("mono")))
                }
            }
        }
        val trigger = prefs.getString("trigger", null)?.takeIf { ChatVariables.validTrigger(it) } ?: "&"
        return ChatVariables(trigger, prefs.getBoolean("icons", true), entries)
    }

    fun update(next: ChatVariables) {
        require(ChatVariables.validTrigger(next.trigger))
        val items = JSONArray()
        for (entry in next.entries) {
            items.put(JSONObject().put("name", entry.name).put("text", entry.text).put("id", entry.emojiId)
                .put("emoji", entry.emoji).put("mono", entry.mono))
        }
        prefs.edit().putString("trigger", next.trigger).putBoolean("icons", next.showIcons)
            .putString("entries", items.toString()).apply()
        state = next
    }
}
