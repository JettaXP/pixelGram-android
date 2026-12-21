package com.pixelgram.android.feature.chat

import android.content.Context
import android.webkit.*
import androidx.compose.runtime.*
import java.io.ByteArrayInputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

internal class PythonSession(val source: String) {
    var minimized by mutableStateOf(false)
    var output by mutableStateOf("")
    var missing by mutableStateOf(emptyList<String>())
    var reading by mutableStateOf(false)
    var ready by mutableStateOf(false)
    var started by mutableStateOf(false)
    private val input = LinkedBlockingQueue<String>(1)
    private val host = UUID.randomUUID().toString() + ".invalid"
    @Volatile private var closed = false
    private var browser: WebView? = null

    fun close() {
        closed = true
        input.offer("")
        browser?.destroy()
        browser = null
    }

    private fun response(mime: String, data: String) = WebResourceResponse(mime, "UTF-8", ByteArrayInputStream(data.toByteArray()))

    private fun resource(context: Context, request: WebResourceRequest): WebResourceResponse {
        val uri = request.url
        val denied = WebResourceResponse("text/plain", "UTF-8", 403, "Denied", emptyMap(), null)
        if (closed || uri.scheme != "https" || uri.host != host || request.method != "GET") return denied
        val name = uri.path?.removePrefix("/") ?: return denied
        val dir = PythonEngine.directory(context)
        val result = when (name) {
            "" -> response("text/html", """<!doctype html><meta charset="utf-8"><script src="/python-host.js"></script>""")
            "python-host.js", "python-console.js" -> WebResourceResponse("application/javascript", "UTF-8", context.assets.open(name))
            "installed" -> response("application/json", JSONArray(dir.list().orEmpty().filter { it.endsWith(".whl") }).toString())
            "stdin" -> {
                while (!closed) {
                    val line = input.poll(1, TimeUnit.SECONDS)
                    if (line != null) return response("text/plain", line)
                }
                return denied
            }
            else -> {
                if (name !in PythonEngine.core && !name.matches(Regex("""[A-Za-z0-9._+-]+\.whl"""))) return denied
                val file = File(dir, name)
                if (!file.isFile) return denied
                val mime = when (file.extension) {
                    "wasm" -> "application/wasm"
                    "js", "mjs" -> "application/javascript"
                    "json" -> "application/json"
                    else -> "application/octet-stream"
                }
                WebResourceResponse(mime, null, file.inputStream())
            }
        }
        result.responseHeaders = mapOf(
            "Cache-Control" to "no-store",
            "Content-Security-Policy" to "default-src 'none'; script-src 'self' 'wasm-unsafe-eval' 'unsafe-eval'; worker-src 'self'; connect-src 'self'",
        )
        return result
    }

    @Suppress("SetJavaScriptEnabled")
    fun start(context: Context) {
        if (browser != null || closed) return
        browser = WebView(context.applicationContext).apply {
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.blockNetworkLoads = true
            settings.javaScriptEnabled = true
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) = resource(context, request)
                override fun onPageFinished(view: WebView, url: String) {
                    if (started || closed) return
                    started = true
                    view.evaluateJavascript("worker.postMessage({source:" + JSONObject.quote(source) + "})", null)
                }
            }
            loadUrl("https://$host/")
        }
    }

    fun resume() {
        missing = emptyList()
        browser?.evaluateJavascript("worker.postMessage({resume:true})", null)
    }

    fun submit(value: String) {
        if (!reading && !ready) return
        output = (output + ">>> " + value + "\n").takeLast(65536)
        if (reading) input.offer(value)
        else browser?.evaluateJavascript("worker.postMessage({line:" + JSONObject.quote(value) + "})", null)
        reading = false
        ready = false
    }

    fun poll() {
        if (!started || closed) return
        browser?.evaluateJavascript("poll()") { result ->
            if (closed || result == null || result == "null") return@evaluateJavascript
            val update = runCatching { JSONObject(result) }.getOrNull() ?: return@evaluateJavascript
            val chunk = update.optString("output")
            if (chunk.isNotEmpty()) output = (output + chunk).takeLast(65536)
            val state = update.optJSONObject("state") ?: return@evaluateJavascript
            if (state.optBoolean("reading")) reading = true
            if (state.optBoolean("ready")) ready = true
            state.optJSONArray("missing")?.let { values ->
                missing = (0 until minOf(32, values.length())).map { values.optString(it) }.filter { it.matches(Regex("[a-zA-Z0-9_.-]{1,80}")) }
            }
        }
    }
}
