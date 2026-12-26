package com.pixelgram.android.music

import org.junit.Assert.assertEquals
import org.junit.Test

class TouchWizIndexTest {
    @Test fun followsAlbumTitleFilePriority() {
        assertEquals(6, touchWizIndex("Album", "Café", "Track.mp3"))
        assertEquals(4, touchWizIndex("  ", "Café", "Track.mp3"))
        assertEquals(6, touchWizIndex(null, "", "sample.m4a"))
        assertEquals(0, touchWizIndex(null, null, null))
    }

    @Test fun canonicalFormsAndPaddingMatch() {
        assertEquals(4, touchWizIndex(null, "\u0000 Cafe\u0301 ", "other.mp3"))
        assertEquals(0, touchWizIndex(null, "Братья", "sample.m4a"))
    }
}
