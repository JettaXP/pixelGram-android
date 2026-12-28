package com.pixelgram.android.music

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

// The bundled IEEE-float WAV has a 44-byte header and two identical channels.
internal fun crystalImpulse(wav: ByteArray, rate: Int): FloatArray {
    val data = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
    val source = FloatArray((wav.size - 44) / 8) { data.getFloat(44 + it * 8) }
    if (rate == 48000) return source
    val ratio = rate / 48000.0
    val cutoff = min(1.0, ratio)
    val radius = ceil(20 / cutoff).toInt()
    // Windowed sinc, with zero padding for the transient at the start.
    val result = FloatArray(ceil((source.size + 2 * radius) * ratio).toInt()) { i ->
        val x = i / ratio - radius
        var sum = 0.0
        for (j in max(0, ceil(x - radius).toInt())..min(source.lastIndex, floor(x + radius).toInt())) {
            val t = PI * (x - j)
            val sinc = if (t == 0.0) cutoff else sin(t * cutoff) / t
            sum += source[j] * sinc * (0.5 + 0.5 * cos(t / radius))
        }
        (sum / ratio).toFloat()
    }
    return result
}

// Uniform partitioned overlap-add. One spectrum per block, with channel-local history.
internal class CrystalFilter(impulse: FloatArray, channels: Int) {
    companion object { const val BLOCK = 512 }
    private val size = BLOCK * 2
    private val cosines = FloatArray(BLOCK) { cos(PI * it / BLOCK).toFloat() }
    private val sines = FloatArray(BLOCK) { sin(PI * it / BLOCK).toFloat() }
    private val kernels = Array((impulse.size + BLOCK - 1) / BLOCK) { p ->
        FloatArray(2 * size).also { bins ->
            for (i in 0 until min(BLOCK, impulse.size - p * BLOCK)) bins[2*i] = impulse[p * BLOCK + i]
            transform(bins, false)
        }
    }
    private val history = Array(channels) { Array(kernels.size) { FloatArray(2 * size) } }
    private val overlap = Array(channels) { FloatArray(BLOCK) }
    private val sum = FloatArray(2 * size)
    private var cursor = 0

    fun process(samples: Array<FloatArray>) {
        for (channel in samples.indices) {
            val block = samples[channel]
            val ring = history[channel]
            val bins = ring[cursor]
            bins.fill(0f)
            for (i in block.indices) bins[2*i] = block[i]
            transform(bins, false)
            sum.fill(0f)
            for (p in kernels.indices) {
                val a = ring[(cursor + ring.size - p) % ring.size]
                val b = kernels[p]
                for (k in sum.indices step 2) {
                    sum[k] += a[k]*b[k] - a[k+1]*b[k+1]
                    sum[k+1] += a[k]*b[k+1] + a[k+1]*b[k]
                }
            }
            transform(sum, true)
            val tail = overlap[channel]
            for (i in block.indices) {
                block[i] = sum[2*i] / size + tail[i]
                tail[i] = sum[2*(i+BLOCK)] / size
            }
        }
        cursor = (cursor + 1) % kernels.size
    }

    private fun transform(a: FloatArray, inverse: Boolean) {
        var j = 0
        for (i in 1 until size) {
            var bit = size shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) for (k in 0..1) {
                val tmp = a[2*i+k]
                a[2*i+k] = a[2*j+k]
                a[2*j+k] = tmp
            }
        }
        var half = 1
        while (half < size) {
            for (start in 0 until size step half*2) for (i in 0 until half) {
                val k = i * BLOCK / half
                val c = cosines[k]
                val s = if (inverse) sines[k] else -sines[k]
                val x = 2*(start+i)
                val y = x + 2*half
                val re = c*a[y] - s*a[y+1]
                val im = s*a[y] + c*a[y+1]
                a[y] = a[x] - re
                a[y+1] = a[x+1] - im
                a[x] += re
                a[x+1] += im
            }
            half *= 2
        }
    }
}
