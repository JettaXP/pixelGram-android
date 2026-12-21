package com.pixelgram.android

import android.app.Application
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ChineseResourcesTest {
    @Test fun resolvesBothScriptsWithArgumentsAndCounts() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        for ((tag, settings) in listOf("zh-CN" to "设置", "zh-TW" to "設定", "zh-Hans" to "设置", "zh-Hant" to "設定")) {
            val config = Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
            val resources = app.createConfigurationContext(config).resources
            assertEquals(tag, settings, resources.getString(R.string.tab_settings))
            assertTrue(resources.getString(R.string.auth_code_sms, "12345").contains("12345"))
            for (count in listOf(0, 1, 21)) {
                val suffix = if (settings == "设置") "位成员" else "位成員"
                assertEquals("$count $suffix", resources.getQuantityString(R.plurals.chat_members, count, count))
            }
        }
    }
}
