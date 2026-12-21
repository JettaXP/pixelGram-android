package com.pixelgram.android.ui.theme

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import com.pixelgram.android.ui.icons.copyLimited
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject

internal object FontLibrary {
    private val idPattern = Regex("face-[a-f0-9-]{36}")
    private val previews = Semaphore(3)
    private fun root(context: Context) = File(context.filesDir, "fonts")
    private fun folder(context: Context, id: String): File {
        require(idPattern.matches(id))
        return File(root(context), id)
    }

    fun files(context: Context, id: String): List<File> = when {
        id == AppFonts.CustomKey -> listOf(AppFonts.customFile(context)).filter { it.isFile }
        idPattern.matches(id) -> folder(context, id).listFiles().orEmpty().filter { it.extension in listOf("ttf", "otf") }.sortedBy { it.name }
        else -> emptyList()
    }

    fun installed(context: Context): List<String> = buildList {
        if (AppFonts.customFile(context).isFile) add(AppFonts.CustomKey)
        root(context).listFiles().orEmpty().filter { it.isDirectory && idPattern.matches(it.name) && File(it, "name").isFile }
            .sortedByDescending { it.lastModified() }.forEach { add(it.name) }
    }

    fun label(context: Context, id: String) = if (idPattern.matches(id)) runCatching {
        File(folder(context, id), "name").readText()
    }.getOrNull() else null

    fun remove(context: Context, id: String) {
        if (id == AppFonts.CustomKey) AppFonts.customFile(context).delete()
        else folder(context, id).deleteRecursively()
    }

    private fun face(input: InputStream, target: File) {
        input.use { source -> target.outputStream().use { source.copyLimited(it, 16 * 1024 * 1024) } }
        val magic = target.inputStream().use { java.io.DataInputStream(it).readInt() }
        require(magic == 0x00010000 || magic == 0x4f54544f || magic == 0x74727565)
        requireNotNull(Typeface.Builder(target).build())
    }

    private fun install(context: Context, title: String, load: (File) -> Unit): String {
        val id = "face-" + UUID.randomUUID()
        val dir = folder(context, id)
        check(dir.mkdirs())
        try {
            load(dir)
            check(files(context, id).isNotEmpty())
            File(dir, "name").writeText(title.trim().take(80))
            return id
        } catch (error: Exception) {
            dir.deleteRecursively()
            throw error
        }
    }

    fun importFiles(context: Context, uris: List<Uri>): String {
        require(uris.size in 1..18)
        val resolver = context.contentResolver
        val names = uris.map { uri ->
            val name = if (uri.scheme == "file") uri.lastPathSegment.orEmpty() else resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: uri.lastPathSegment.orEmpty()
            name.substringAfterLast('/').substringAfterLast('\\').replace(Regex("""[^\p{L}\p{N}_. -]"""), "_").takeLast(96)
        }
        val title = names.first().substringBeforeLast('.').substringBefore('-').ifBlank { "Custom" }
        return install(context, title) { dir ->
            uris.forEachIndexed { index, uri ->
                val name = names[index]
                val ext = name.substringAfterLast('.').lowercase()
                require(ext == "ttf" || ext == "otf")
                val base = name.substringBeforeLast('.')
                face(requireNotNull(resolver.openInputStream(uri)), File(dir, "$index-$base.$ext"))
            }
        }
    }

    private fun <T> request(address: String, read: (InputStream) -> T): T {
        val url = URL(address)
        require(url.protocol == "https" && url.host in setOf("fonts.google.com", "fonts.googleapis.com", "fonts.gstatic.com"))
        val connection = url.openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 10000
        connection.readTimeout = 20000
        connection.setRequestProperty("User-Agent", "Mozilla/4.0")
        try {
            require(connection.responseCode == 200)
            return connection.inputStream.use(read)
        } finally {
            connection.disconnect()
        }
    }

    fun download(context: Context, family: String): String {
        val data = request("https://fonts.google.com/download/list?family=" + Uri.encode(family)) { it.bufferedReader().readText() }
        val refs = JSONObject(data.substring(data.indexOf('{'))).getJSONObject("manifest").getJSONArray("fileRefs")
        val faces = (0 until refs.length()).map { refs.getJSONObject(it) }.filter { it.getString("filename").endsWith(".ttf") }
        val variants = faces.groupBy { it.getString("filename").substringAfterLast('/').substringBefore('-') }
        val preferred = variants.keys.firstOrNull { it.replace(" ", "") == family.replace(" ", "") }
        val styles = variants[preferred] ?: variants.values.firstOrNull().orEmpty()
        val regular = styles.filter {
            it.getString("filename").substringAfterLast('-') in setOf("Regular.ttf", "Bold.ttf", "Italic.ttf", "BoldItalic.ttf")
        }.ifEmpty { styles.take(1) }.sortedBy { !it.getString("filename").endsWith("Regular.ttf") }.take(4)
        require(regular.isNotEmpty())
        return install(context, family) { dir ->
            for ((index, item) in regular.withIndex()) {
                val file = File(dir, "$index-" + item.getString("filename").substringAfterLast('/'))
                request(item.getString("url")) { face(it, file) }
            }
        }
    }

    suspend fun preview(context: Context, family: String): Typeface? = previews.withPermit {
        val dir = File(context.cacheDir, "font-samples").apply { mkdirs() }
        val file = File(dir, UUID.nameUUIDFromBytes(family.toByteArray()).toString() + ".ttf")
        if (!file.isFile) {
            val css = request("https://fonts.googleapis.com/css2?family=" + Uri.encode(family) + "&display=swap&text=Aa") { it.bufferedReader().readText() }
            val url = Regex("""url\((https://fonts\.gstatic\.com/[^)]+)\)""").find(css)?.groupValues?.get(1) ?: return@withPermit null
            val tmp = File.createTempFile("sample", ".tmp", dir)
            try {
                request(url) { face(it, tmp) }
                tmp.renameTo(file)
            } finally {
                tmp.delete()
            }
        }
        Typeface.Builder(file).build()
    }
}
