package com.pixelgram.android.feature.chat

import android.content.Context
import androidx.compose.runtime.*
import java.io.File
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.*
import org.json.JSONObject

internal object PythonEngine {
    const val release = "314.0.8"
    val core = mapOf(
        "pyodide.js" to "d4e1e0f06c29162eadf0c3f323c746884242b257d1faa94760442a4ac929e9a1",
        "pyodide.asm.mjs" to "22514b8be6980e28a02c8b1d6387ce8dfe666fc4edf8d547cff5dce29ff4d972",
        "pyodide.asm.wasm" to "e14d49ceca9b4a0e274ea918f3a898de2d3880b6e5573a6cfe1a2267ecc70329",
        "pyodide-lock.json" to "5dc2fc119108bc148c7457dc86e7675b5c87e1cafd420b9c34c1eaef7b36c010",
        "python_stdlib.zip" to "2bd3394a145bfbbe5bbc9d9d6ab9136abbb986c6fef6c142b3a2962227aa5c28",
    )
    var progress by mutableStateOf<Float?>(null)
    var error by mutableStateOf<String?>(null)
    var revision by mutableIntStateOf(0)
    private val job = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    fun prefs(context: Context) = context.getSharedPreferences("python", Context.MODE_PRIVATE)
    fun directory(context: Context) = File(context.noBackupFilesDir, "python/$release")
    fun ready(context: Context) = core.keys.all { File(directory(context), it).isFile }

    private fun fetch(dir: File, name: String, expected: String, report: (Long) -> Unit) {
        require(name in core || name.matches(Regex("""[A-Za-z0-9._+-]+\.whl""")))
        val hash = MessageDigest.getInstance("SHA-256")
        val temp = File(dir, "$name.part")
        try {
            val connection = URL("https://cdn.jsdelivr.net/pyodide/v$release/full/$name").openConnection()
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            connection.getInputStream().use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    var size = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        size += count
                        require(size <= 128L * 1024 * 1024)
                        output.write(buffer, 0, count)
                        hash.update(buffer, 0, count)
                        report(size)
                    }
                }
            }
            check(hash.digest().joinToString("") { "%02x".format(it) } == expected)
            check(temp.renameTo(File(dir, name)))
        } finally {
            temp.delete()
        }
    }

    private fun start(work: () -> Unit) {
        if (progress != null) return
        progress = 0f
        error = null
        job.launch {
            try {
                withContext(Dispatchers.IO) { work() }
                revision++
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            } finally {
                progress = null
            }
        }
    }

    fun install(context: Context) = start {
        val dir = directory(context).apply { mkdirs() }
        var done = 0L
        for ((name, hash) in core) {
            fetch(dir, name, hash) { progress = ((done + it) / 13536554f).coerceAtMost(1f) }
            done += File(dir, name).length()
        }
    }

    data class Library(val name: String, val version: String, val filename: String, val dependencies: List<String>, val installed: Boolean)

    fun libraries(context: Context): List<Library> {
        val dir = directory(context)
        val catalog = JSONObject(File(dir, "pyodide-lock.json").readText()).getJSONObject("packages")
        val files = dir.list().orEmpty().toSet()
        return catalog.keys().asSequence().mapNotNull { key ->
            val item = catalog.getJSONObject(key)
            val filename = item.getString("file_name")
            if (!filename.endsWith(".whl")) return@mapNotNull null
            val deps = item.getJSONArray("depends")
            Library(key, item.optString("version"), filename, List(deps.length()) { deps.getString(it) }, filename in files)
        }.sortedWith(compareByDescending<Library> { it.installed }.thenBy { it.name }).toList()
    }

    fun remove(context: Context, library: Library?) {
        if (PythonConsole.session != null) return
        start { removeFiles(context, library) }
    }

    internal fun removeFiles(context: Context, library: Library?) {
        val dir = directory(context)
        if (library == null) {
            for (file in dir.listFiles().orEmpty()) {
                if (file.isFile && (file.name in core || file.name.endsWith(".whl") || file.name.endsWith(".part"))) check(file.delete())
            }
            prefs(context).edit().remove("skip").remove("command").apply()
        } else {
            val list = libraries(context)
            require(library in list && list.none { it.installed && library.name in it.dependencies })
            val file = File(dir, library.filename)
            require(file.canonicalFile.parentFile == dir.canonicalFile && file.extension == "whl")
            check(file.delete())
        }
    }

    fun packages(context: Context, names: List<String>) = start {
        val dir = directory(context)
        val catalog = JSONObject(File(dir, "pyodide-lock.json").readText()).getJSONObject("packages")
        val seen = linkedSetOf<String>()
        fun add(name: String) {
            if (!seen.add(name)) return
            val entry = catalog.optJSONObject(name) ?: error("Package unavailable: $name")
            val deps = entry.getJSONArray("depends")
            for (i in 0 until deps.length()) add(deps.getString(i))
        }
        names.forEach { add(it.trim().lowercase().replace('_', '-')) }
        for ((index, name) in seen.withIndex()) {
            val item = catalog.getJSONObject(name)
            val filename = item.getString("file_name")
            if (!File(dir, filename).isFile) fetch(dir, filename, item.getString("sha256")) {}
            progress = (index + 1f) / seen.size
        }
    }
}
