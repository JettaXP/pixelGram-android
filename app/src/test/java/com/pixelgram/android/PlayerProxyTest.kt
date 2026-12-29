package com.pixelgram.android

import android.app.Application
import com.pixelgram.android.feature.main.drawerDistanceEnough
import com.pixelgram.android.feature.settings.proxyAddressValid
import com.pixelgram.android.music.artworkQuery
import com.pixelgram.android.music.matchingArtwork
import com.pixelgram.android.settings.AppearanceSettings
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class PlayerProxyTest {
    @Test fun lookupRequiresOptInAndMetadataWithoutArtwork() {
        assertFalse(AppearanceSettings().searchArtwork)
        val audio = TdApi.Audio().apply { title = "111" }
        assertNull(artworkQuery(audio))
        audio.performer = " Sqwore "
        assertEquals("Sqwore" to "111", artworkQuery(audio))
        audio.albumCoverThumbnail = TdApi.Thumbnail()
        assertNull(artworkQuery(audio))
    }

    @Test fun ignoreUnrelatedSearchHitsAndUntrustedHosts() {
        val url = "https://is1-ssl.mzstatic.com/image.jpg"
        fun song(name: String, link: String) = """{"artistName":"$name","trackName":"111","artworkUrl100":"$link"}"""
        val wrong = song("Stuart Styron", url) + "," + song("Sqwore", "https://other.example/x")
        assertNull(matchingArtwork("""{"results":[$wrong]}""", "Sqwore", "111"))
        val results = """{"results":[$wrong,${song("SQWORE", url)}]}"""
        assertEquals(url, matchingArtwork(results, "Sqwore", "111"))
        assertNull(matchingArtwork(results, "Sqwore", "112"))
    }

    @Test fun validateProxyEndpoints() {
        assertTrue(proxyAddressValid("localhost", "1080"))
        assertTrue(proxyAddressValid("::1", "65535"))
        assertFalse(proxyAddressValid("https://server", "443"))
        assertFalse(proxyAddressValid("", "80"))
        assertFalse(proxyAddressValid("server", "65536"))
        assertFalse(proxyAddressValid("server", "0"))
    }

    @Test fun shortDragsDoNotOpenDrawer() {
        assertFalse(drawerDistanceEnough(48f, 300f))
        assertTrue(drawerDistanceEnough(100f, 300f))
        assertFalse(drawerDistanceEnough(100f, 600f))
    }
}
