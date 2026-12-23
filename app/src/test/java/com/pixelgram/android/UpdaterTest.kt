package com.pixelgram.android

import com.pixelgram.android.update.UpdateState
import com.pixelgram.android.update.Updater
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [36], application = android.app.Application::class)
class UpdaterTest {
    private val build = BuildConfig.VERSION_CODE + 1
    private val prefix = "https://github.com/JettaXP/pixelGram-android/releases"

    @Test fun chooseCompatibleApkOnlyForNewerBuilds() {
        val json = JSONObject("""{"body":"build $build · pixelGram Android 0.2.353 (abcdef)","tag_name":"v0.2.353","assets":[
            {"name":"mapping.txt"},{"name":"pixelGram-android.apk","size":20},{"name":"pixelGram-android-arm64.apk","size":10}]}""")
        val arm = Updater.release(json, true) as UpdateState.Available
        assertEquals("$prefix/download/v0.2.353/pixelGram-android-arm64.apk", arm.url)
        assertEquals(10L, arm.size)
        assertEquals("$prefix/download/v0.2.353/pixelGram-android.apk", (Updater.release(json, false) as UpdateState.Available).url)
        json.put("body", "build ${BuildConfig.VERSION_CODE}")
        assertEquals(UpdateState.Latest, Updater.release(json, true))
    }

    @Test fun webFallbackChecksThePublishedAssets() {
        val html = "<p>build $build · pixelGram Android 0.2.353 (abcdef)</p>"
        val result = Updater.webRelease(html, true) {
            assertEquals("$prefix/expanded_assets/v0.2.353", it)
            """<a href="/JettaXP/pixelGram-android/releases/download/v0.2.353/pixelGram-android.apk">APK</a>"""
        } as UpdateState.Available
        assertEquals("$prefix/download/v0.2.353/pixelGram-android.apk", result.url)
        assertTrue(runCatching { Updater.webRelease(html, false) { "mapping.txt" } }.isFailure)
    }
}
