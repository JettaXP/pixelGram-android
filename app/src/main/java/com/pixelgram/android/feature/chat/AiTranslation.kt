package com.pixelgram.android.feature.chat

import com.pixelgram.android.settings.AppearanceSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object AiTranslation {

    private val Defaults = listOf(
        "OpenAI" to "https://api.openai.com/v1",
        "Gemini" to "https://generativelanguage.googleapis.com/v1beta/openai",
        "Groq" to "https://api.groq.com/openai/v1",
        "Claude" to "https://api.anthropic.com/v1",
        "OpenRouter" to "https://openrouter.ai/api/v1",
        "Mistral" to "https://api.mistral.ai/v1",
        "DeepSeek" to "https://api.deepseek.com/v1",
        "xAI" to "https://api.x.ai/v1",
        "Together" to "https://api.together.xyz/v1",
        "Cerebras" to "https://api.cerebras.ai/v1",
        "Moonshot" to "https://api.moonshot.ai/v1",
        "Onlysq" to "https://api.onlysq.me",
    )

    fun providers(raw: String): List<Pair<String, String>> =
        (Defaults + raw.split('|').mapNotNull { entry ->
            val parts = entry.split(';')
            val name = parts.getOrNull(0)?.trim().orEmpty()
            val url = parts.getOrNull(1)?.trim().orEmpty()
            if (name.isNotEmpty() && url.isNotEmpty()) name to url else null
        }).distinctBy { it.first }

    fun baseUrl(raw: String, provider: String): String? =
        providers(raw).firstOrNull { it.first == provider }?.second

    fun selectProvider(settings: AppearanceSettings, provider: String): AppearanceSettings {
        if (provider == settings.aiProvider) return settings
        val keys = runCatching { JSONObject(settings.aiProviderKeys) }.getOrDefault(JSONObject())
        keys.put(settings.aiProvider, settings.aiApiKey)
        return settings.copy(aiProvider = provider, aiApiKey = keys.optString(provider), aiProviderKeys = keys.toString())
    }

    fun targetLanguage(settings: AppearanceSettings, appLanguage: String): String =
        settings.aiTarget.ifBlank { appLanguage.ifBlank { "English" } }

    fun prompt(settings: AppearanceSettings, target: String): String =
        settings.aiPrompt.ifBlank {
            "You are a translator for a messaging app. Translate the user's message into $target. " +
                "Preserve the original tone and formatting. Reply with the translation only, without any extra words."
        }

    suspend fun translate(settings: AppearanceSettings, text: String, appLanguage: String): String? = withContext(Dispatchers.IO) {
        val base = baseUrl(settings.aiProviders, settings.aiProvider)?.trimEnd('/') ?: return@withContext null
        val model = settings.aiModel.ifBlank { return@withContext null }
        val key = settings.aiApiKey.ifBlank { return@withContext null }
        val target = targetLanguage(settings, appLanguage)
        runCatching {
            val connection = URL("$base/chat/completions").openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.connectTimeout = 5_000
                connection.readTimeout = 13_000
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setRequestProperty("Authorization", "Bearer $key")
                val body = JSONObject().apply {
                    put("model", model)
                    put("messages", JSONArray().apply {
                        put(JSONObject().apply {
                            put("role", "system")
                            put("content", prompt(settings, target))
                        })
                        put(JSONObject().apply {
                            put("role", "user")
                            put("content", text)
                        })
                    })
                    put("temperature", 0.2)
                }
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.bufferedReader()?.use { it.readText() } ?: return@runCatching null
                if (code !in 200..299) null
                else JSONObject(response)
                    .getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content")
                    .trim()
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }

    suspend fun models(settings: AppearanceSettings): List<String>? = withContext(Dispatchers.IO) {
        val base = baseUrl(settings.aiProviders, settings.aiProvider)?.trimEnd('/') ?: return@withContext null
        val key = settings.aiApiKey.ifBlank { return@withContext null }
        runCatching {
            val connection = URL("$base/models").openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Authorization", "Bearer $key")
            val code = connection.responseCode
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            connection.disconnect()
            if (code != 200) return@runCatching null
            val ids = mutableListOf<String>()
            val data = JSONObject(response).optJSONArray("data") ?: return@runCatching null
            for (i in 0 until data.length()) ids.add(data.getJSONObject(i).getString("id"))
            ids.sorted()
        }.getOrNull()
    }
}
