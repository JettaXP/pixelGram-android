package com.pixelgram.android.music

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class CrystalProcessorTest {
    @Test fun bypassToggleFlushAndFinalPartialBlock() {
        val wav = File("src/main/res/raw/crystal_sound.wav").readBytes()
        var enabled = false
        val processor = CrystalProcessor({ wav }, { enabled })
        val format = AudioFormat(48000, 1, C.ENCODING_PCM_16BIT)
        assertEquals(AudioFormat.NOT_SET, processor.configure(format))
        assertFalse(processor.isActive)
        enabled = true
        assertEquals(format, processor.configure(format))
        enabled = false
        processor.flush()
        fun send(count: Int, first: Int = 0): ShortArray {
            val input = ByteBuffer.allocateDirect(2 * count).order(ByteOrder.nativeOrder())
            input.putShort(0, first.toShort())
            processor.queueInput(input)
            assertFalse(input.hasRemaining())
            val output = processor.output.asShortBuffer()
            return ShortArray(output.remaining()).also { output.get(it) }
        }
        assertArrayEquals(shortArrayOf(123, 0), send(2, 123))
        enabled = true
        assertEquals(0, send(1, 10000).size)
        val block = send(511)
        assertEquals(512, block.size)
        assertEquals(-3874.0, block.first().toDouble(), 2.0)
        processor.flush()
        assertTrue(send(512).all { it.toInt() == 0 })
        send(23, 5000)
        enabled = false
        assertEquals(25, send(2, 123).size)
        enabled = true
        send(27, 5000)
        processor.queueEndOfStream()
        assertEquals(54, processor.output.remaining())
        assertTrue(processor.isEnded)
    }
}
