package com.pixelgram.android.ui.icons

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class TelegramIconTest {
    @Test fun officialNamesResolveToDrawableResources() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        for ((key, names) in iconNames) assertTrue(key, names.first() in telegramDrawables)
        for ((name, id) in telegramDrawables) {
            assertEquals(name, context.resources.getResourceEntryName(id))
            assertNotNull(name, context.getDrawable(id))
        }
        assertEquals("ic_ab_back", telegramName("AutoMirrored.Rounded.ArrowBack"))
        assertEquals("input_attach", telegramName("Outlined.AttachFile"))
    }
}
