package com.pixelgram.android.music

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class CrystalFilterTest {
    private val wav = File("src/main/res/raw/crystal_sound.wav").readBytes()

    @Test fun impulseCrossesBlockBoundaryWithoutLeakingToRightChannel() {
        val kernel = crystalImpulse(wav, 48000)
        assertEquals(6276, kernel.size)
        val filter = CrystalFilter(kernel, 2)
        val n = CrystalFilter.BLOCK
        repeat(16) { b ->
            val samples = Array(2) { FloatArray(n) }
            if (b == 0) samples[0][n-1] = 1f
            filter.process(samples)
            for (i in 0 until n) {
                assertEquals(kernel.getOrNull(b*n+i-n+1) ?: 0f, samples[0][i], 1e-6f)
                assertEquals(0f, samples[1][i], 0f)
            }
        }
    }

    @Test fun resampledFilterPreservesDcGain() {
        for (rate in listOf(32000, 44100, 96000)) assertEquals(1f, crystalImpulse(wav, rate).sum(), 0.002f)
    }
}
