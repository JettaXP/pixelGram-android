package com.pixelgram.android.ui.components

import androidx.lifecycle.compose.currentStateAsState

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object EmojiRenderer {
    private class Entry(val path: String, val px: Int) {
        var drawable: LottieDrawable? = null
        var buffers: Array<Bitmap>? = null
        var canvases: Array<Canvas>? = null
        @Volatile var bitmaps: Array<ImageBitmap>? = null
        @Volatile var front = -1
        var next = 0
        var users = 0
        var animators = 0
        var duration = 1L
        @Volatile var loading = false
        var failed by mutableStateOf(false)
        @Volatile var released = false
        val started = SystemClock.uptimeMillis()
    }

    private val entries = LinkedHashMap<String, Entry>()
    private val thread = HandlerThread("emoji-render").apply { start() }
    private val worker = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val loader = Executors.newFixedThreadPool(2) { r -> Thread(r, "emoji-loader").apply { isDaemon = true } }
    private val workers = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
    private val renderPool = Executors.newFixedThreadPool(workers) { r -> Thread(r, "emoji-worker").apply { isDaemon = true } }
    private var running = false
    private var tickPosted = false
    val tick = mutableIntStateOf(0)

    private val loop = object : Runnable {
        override fun run() {
            val frameStart = SystemClock.uptimeMillis()
            val active = synchronized(entries) { entries.values.filter { it.animators > 0 && it.drawable != null } }
            if (active.isNotEmpty()) {
                if (active.size == 1) {
                    if (render(active[0], frameStart)) postTick()
                } else {
                    val latch = CountDownLatch(active.size)
                    val updated = AtomicBoolean(false)
                    active.forEach { entry ->
                        renderPool.execute {
                            try {
                                if (render(entry, frameStart)) updated.set(true)
                            } finally {
                                latch.countDown()
                            }
                        }
                    }
                    runCatching { latch.await() }
                    if (updated.get()) postTick()
                }
            }
            val elapsed = SystemClock.uptimeMillis() - frameStart
            synchronized(entries) {
                if (entries.values.any { it.animators > 0 }) {
                    worker.postDelayed(this, (FrameMs - elapsed).coerceAtLeast(MinDelayMs))
                } else {
                    running = false
                }
            }
        }
    }

    private fun postTick() {
        synchronized(entries) {
            if (tickPosted) return
            tickPosted = true
        }
        main.post {
            synchronized(entries) { tickPosted = false }
            tick.intValue++
        }
    }

    private fun prepareAndPrime(entry: Entry) {
        val json = EmojiStickers.tgsSync(entry.path)
        val composition = json?.let { runCatching { LottieCompositionFactory.fromJsonStringSync(it, "tgs:${entry.path}").value }.getOrNull() }
        var primed = false
        synchronized(entry) {
            entry.loading = false
            if (entry.released || entry.users <= 0) return
            if (composition == null) {
                entry.failed = true
                return
            }
            entry.drawable = try {
                LottieDrawable().apply {
                    this.composition = composition
                    setBounds(0, 0, entry.px, entry.px)
                }
            } catch (_: RuntimeException) {
                entry.failed = true
                return
            }
            val createdBuffers = Array(Buffers) { Bitmap.createBitmap(entry.px, entry.px, Bitmap.Config.ARGB_8888) }
            entry.duration = composition.duration.toLong().coerceAtLeast(1L)
            entry.buffers = createdBuffers
            entry.canvases = Array(Buffers) { Canvas(createdBuffers[it]) }
            entry.bitmaps = Array(Buffers) { createdBuffers[it].asImageBitmap() }
            primed = drawLocked(entry, SystemClock.uptimeMillis())
        }
        if (primed) postTick()
    }

    private fun drawLocked(entry: Entry, now: Long): Boolean {
        val drawable = entry.drawable ?: return false
        val buffers = entry.buffers ?: return false
        val canvases = entry.canvases ?: return false
        return runCatching {
            val target = buffers[entry.next]
            target.eraseColor(0)
            drawable.progress = ((now - entry.started) % entry.duration).toFloat() / entry.duration
            drawable.draw(canvases[entry.next])
            entry.front = entry.next
            entry.next = (entry.next + 1) % Buffers
            true
        }.getOrElse { entry.failed = true; false }
    }

    private fun render(entry: Entry, now: Long): Boolean = synchronized(entry) {
        if (entry.released || entry.users <= 0) return false
        drawLocked(entry, now)
    }

    private fun free(entry: Entry) {
        entry.released = true
        loader.execute {
            synchronized(entry) {
                if (entry.users > 0) return@synchronized
                entry.front = -1
                entry.drawable = null
                entry.canvases = null
                entry.bitmaps = null
                entry.buffers = null
            }
        }
    }

    private fun acquire(path: String, px: Int): Entry {
        val id = "$path@$px"
        var shouldPrepare = false
        val entry = synchronized(entries) {
            (entries.remove(id) ?: Entry(path, px)).also {
                entries[id] = it
                it.released = false
                it.users++
                if (it.drawable == null && !it.loading && !it.failed) {
                    it.loading = true
                    shouldPrepare = true
                }
            }
        }
        if (shouldPrepare) loader.execute { prepareAndPrime(entry) }
        return entry
    }

    private fun setAnimating(path: String, px: Int, animate: Boolean) {
        synchronized(entries) {
            val entry = entries["$path@$px"] ?: return
            if (animate) {
                entry.animators++
                if (!running) {
                    running = true
                    worker.post(loop)
                }
            } else {
                entry.animators = (entry.animators - 1).coerceAtLeast(0)
            }
        }
    }

    private fun release(path: String, px: Int) {
        val evicted = ArrayList<Entry>()
        synchronized(entries) {
            entries["$path@$px"]?.let { it.users = (it.users - 1).coerceAtLeast(0) }
            val idle = entries.entries.filter { it.value.users <= 0 }
            val extra = idle.size - MaxIdle
            if (extra > 0) idle.take(extra).forEach {
                entries.remove(it.key)
                evicted += it.value
            }
        }
        evicted.forEach(::free)
    }

    private fun bucket(px: Int): Int = Sizes.firstOrNull { it >= px } ?: Sizes.last()

    @Composable
    fun Frame(path: String, modifier: Modifier, tint: Color?, maxPx: Int = Int.MAX_VALUE, animate: Boolean = true, fallback: (@Composable () -> Unit)? = null) {
        var size by remember { mutableStateOf(IntSize.Zero) }
        val px = if (size.width > 0 && size.height > 0) bucket(minOf(maxOf(size.width, size.height), maxPx)) else 0
        var entry by remember { mutableStateOf<Entry?>(null) }
        if (px > 0) {
            DisposableEffect(path, px) {
                entry = acquire(path, px)
                onDispose {
                    entry = null
                    release(path, px)
                }
            }
            val lifecycle by androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateAsState()
            if (animate && entry?.failed != true && lifecycle.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                DisposableEffect(path, px) {
                    setAnimating(path, px, true)
                    onDispose { setAnimating(path, px, false) }
                }
            }
        }
        val filter = remember(tint) { tint?.let { ColorFilter.tint(it, BlendMode.SrcIn) } }
        if (entry?.failed == true) fallback?.invoke()
        Spacer(
            modifier.onSizeChanged { size = it }.drawBehind {
                tick.intValue
                val current = entry ?: return@drawBehind
                val index = current.front
                val bitmaps = current.bitmaps ?: return@drawBehind
                val bmp = bitmaps.getOrNull(index) ?: return@drawBehind
                drawImage(
                    bmp,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(current.px, current.px),
                    dstSize = IntSize(this.size.width.toInt(), this.size.height.toInt()),
                    colorFilter = filter,
                )
            },
        )
    }

    private const val Buffers = 3
    private const val FrameMs = 16L
    private const val MinDelayMs = 4L
    private const val MaxIdle = 8
    private val Sizes = intArrayOf(48, 72, 96, 128, 192, 256, 384, 512)
}
