package com.pixelgram.android

import android.app.Application
import com.pixelgram.android.feature.chat.AiTranslation
import com.pixelgram.android.settings.AppearanceSettings
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class AiProviderKeyTest {
    private val saved = AppearanceSettings(aiProvider = "OpenAI", aiApiKey = "openai-key")

    @Test fun anotherProviderStartsWithoutTheSavedKey() {
        val groq = AiTranslation.selectProvider(saved, "Groq")
        assertEquals("Groq", groq.aiProvider)
        assertEquals("", groq.aiApiKey)
    }

    @Test fun everyProviderGetsItsOwnKeyBack() {
        val groq = AiTranslation.selectProvider(saved, "Groq").copy(aiApiKey = "groq-key")
        val openAi = AiTranslation.selectProvider(groq, "OpenAI")
        assertEquals("openai-key", openAi.aiApiKey)
        assertEquals("groq-key", AiTranslation.selectProvider(openAi, "Groq").aiApiKey)
    }

    @Test fun selectingTheCurrentProviderChangesNothing() {
        assertEquals(saved, AiTranslation.selectProvider(saved, "OpenAI"))
    }

    @Test fun unreadableStoredKeysAreIgnored() {
        val groq = AiTranslation.selectProvider(saved.copy(aiProviderKeys = "broken"), "Groq")
        assertEquals("", groq.aiApiKey)
        assertEquals("openai-key", AiTranslation.selectProvider(groq, "OpenAI").aiApiKey)
    }
}
