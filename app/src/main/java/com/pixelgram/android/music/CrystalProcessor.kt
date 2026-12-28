package com.pixelgram.android.music

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import com.pixelgram.android.music.CrystalFilter.Companion.BLOCK
import java.nio.ByteBuffer
import kotlin.math.roundToInt

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class CrystalProcessor(private val wav: () -> ByteArray, private val enabled: () -> Boolean) : BaseAudioProcessor() {
    private var filter: CrystalFilter? = null
    private var samples = emptyArray<FloatArray>()
    private var count = 0

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        if (enabled() && inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioFormat.NOT_SET

    override fun onFlush() {
        filter = null
        count = 0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val channels = inputAudioFormat.channelCount
        val active = enabled()
        val out = replaceOutputBuffer(inputBuffer.remaining() + count * channels * 2)
        if (!active) {
            if (count > 0) emit(out)
            filter = null
            out.put(inputBuffer)
        } else {
            if (filter == null) {
                filter = CrystalFilter(crystalImpulse(wav(), inputAudioFormat.sampleRate), channels)
                samples = Array(channels) { FloatArray(BLOCK) }
            }
            while (inputBuffer.hasRemaining()) {
                for (channel in samples) channel[count] = inputBuffer.short.toFloat()
                if (++count == BLOCK) emit(out)
            }
        }
        out.flip()
    }

    private fun emit(out: ByteBuffer) {
        for (channel in samples) channel.fill(0f, count)
        filter!!.process(samples)
        for (i in 0 until count) for (channel in samples) {
            out.putShort(channel[i].roundToInt().coerceIn(-32768, 32767).toShort())
        }
        count = 0
    }

    override fun onQueueEndOfStream() {
        if (count > 0) {
            val out = replaceOutputBuffer(count * samples.size * 2)
            emit(out)
            out.flip()
        }
    }
}
