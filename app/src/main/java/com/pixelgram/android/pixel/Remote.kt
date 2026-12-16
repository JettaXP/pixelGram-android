package com.pixelgram.android.pixel

import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

data class CustomBadge(val emoji: String, val customEmojiId: Long, val text: String)

data class Supporters(val numbers: Map<Long, Int> = emptyMap(), val custom: Set<Long> = emptySet())

class PixelRemote(context: Context, private val scope: CoroutineScope) {
    private val dir = File(context.filesDir, "banners").apply { mkdirs() }
    private val indexFile = File(dir, "index.json")
    private val badgesFile = File(dir, "badges.tsv")
    private val ownFile = File(dir, "own-badges.tsv")
    private val ownBannerDir = File(dir, "own").apply { mkdirs() }
    private val ownBannerFile = File(dir, "own-banners.tsv")
    private val ownBannerStagingFile = File(dir, "own-banners.tsv.new")
    private val bannerLock = Any()
    private val ownBanners = HashMap<Long, OwnBanner>()
    private val confirmedBannerHashes = HashMap<Long, String>()
    private val wanted = HashSet<Long>()
    private val bannersReady = CompletableDeferred<Unit>()
    private var bannersLoaded = false
    private var remoteBadges: Map<Long, CustomBadge> = emptyMap()
    private val own = HashMap<Long, CustomBadge?>()
    private val index = HashMap<Long, String>()
    private val loading = HashSet<Pair<Long, String>>()
    private val bannerFlow = MutableStateFlow<Map<Long, File>>(emptyMap())
    private val badgeFlow = MutableStateFlow<Map<Long, CustomBadge>>(emptyMap())
    val banners: StateFlow<Map<Long, File>> = bannerFlow.asStateFlow()
    val badges: StateFlow<Map<Long, CustomBadge>> = badgeFlow.asStateFlow()
    private val supporterFlow = MutableStateFlow(Supporters())
    val supporters: StateFlow<Supporters> = supporterFlow.asStateFlow()
    private val regDateFlow = MutableStateFlow<Map<Long, Long>>(emptyMap())
    val regDates: StateFlow<Map<Long, Long>> = regDateFlow.asStateFlow()
    private val regDatesFile = File(dir, "regdates.json")
    private val supportersFile = File(dir, "supporters.json")
    private var lastRefresh = 0L

    init {
        scope.launch(Dispatchers.IO) {
            try {
                synchronized(bannerLock) {
                    runCatching { parseOwnBanners(readOwnBanners()) }
                    publishOwnBanners()
                }
                runCatching { if (indexFile.isFile) parseIndex(indexFile.readText(), reconcile = false) }
            } finally {
                synchronized(bannerLock) { bannersLoaded = true }
                bannersReady.complete(Unit)
            }
            synchronized(bannerLock) { wanted.toList() }.forEach(::want)
            runCatching { if (ownFile.isFile) parseOwn(ownFile.readText()) }
            runCatching { if (badgesFile.isFile) setRemote(parseBadges(badgesFile.readText())) }
            runCatching { if (supportersFile.isFile) supporterFlow.value = parseSupporters(supportersFile.readText()) }
            runCatching { if (regDatesFile.isFile) regDateFlow.value = parseRegDates(regDatesFile.readText()) }
            refresh()
        }
    }

    fun refresh() {
        val now = System.currentTimeMillis()
        synchronized(bannerLock) {
            if (now - lastRefresh < RefreshMs) return
            lastRefresh = now
        }
        scope.launch(Dispatchers.IO) {
            bannersReady.await()
            val savedBeforeRefresh = synchronized(bannerLock) { ownBanners.toMap() }
            runCatching {
                runCatching { fetch("$Base/index.json") }.getOrNull()?.let { text ->
                    indexFile.writeText(text)
                    applyIndex(text, savedBeforeRefresh)
                }
                for (url in SupporterUrls) {
                    val text = runCatching { fetch(url) }.getOrNull()?.takeIf { it.contains("\"supporters\"") } ?: continue
                    val parsed = runCatching { parseSupporters(text) }.getOrNull() ?: continue
                    runCatching { supportersFile.writeText(text) }
                    supporterFlow.value = parsed
                    break
                }
                runCatching { fetch("$Base/badges.tsv") }.getOrNull()?.let { text ->
                    badgesFile.writeText(text)
                    setRemote(parseBadges(text))
                }
                runCatching { fetch("$Base/regdates.json") }.getOrNull()?.let { text ->
                    regDatesFile.writeText(text)
                    regDateFlow.value = parseRegDates(text)
                }
            }
        }
    }

    fun want(userId: Long) {
        val request = synchronized(bannerLock) {
            wanted.add(userId)
            if (!bannersLoaded) return
            val saved = ownBanners[userId]
            if (saved != null && saved.fileName == null) return
            val hash = index[userId] ?: return
            if (saved != null && confirmedBannerHashes[userId] != hash) return
            val file = File(dir, "$userId-$hash.jpg")
            if (bannerFlow.value[userId] == file) return
            if (file.isFile && file.length() > 0) {
                runCatching { publishDownloadedBanner(userId, hash, file, saved) }
                return
            }
            if (!loading.add(userId to hash)) return
            BannerDownload(hash, file, saved)
        }
        scope.launch(Dispatchers.IO) {
            runCatching {
                download("$Base/$userId.jpg?h=${request.hash}", request.file)
                synchronized(bannerLock) {
                    publishDownloadedBanner(userId, request.hash, request.file, request.saved)
                }
            }
            synchronized(bannerLock) { loading.remove(userId to request.hash) }
        }
    }

    internal fun parseIndex(text: String, reconcile: Boolean = true) {
        val saved = synchronized(bannerLock) { if (reconcile) ownBanners.toMap() else emptyMap() }
        applyIndex(text, saved)
    }

    private fun applyIndex(text: String, savedBeforeRefresh: Map<Long, OwnBanner>) {
        val entries = Regex(""""(-?\d+)"\s*:\s*"([0-9a-f]+)"""").findAll(text)
            .associate { it.groupValues[1].toLong() to it.groupValues[2] }
        val requested = synchronized(bannerLock) {
            val eligible = ownBanners.filter { (userId, saved) -> savedBeforeRefresh[userId] === saved }
            val remaining = ownBanners.filterNot { (userId, saved) -> userId in eligible && saved.fileName == null && userId !in entries }
            if (remaining.size != ownBanners.size) {
                runCatching {
                    persistOwnBanners(remaining)
                    ownBanners.keys.retainAll(remaining.keys)
                }
            }
            confirmedBannerHashes.clear()
            eligible.forEach { (userId, saved) ->
                val hash = entries[userId]
                if (saved.fileName != null && hash != null && hash != saved.baselineHash) confirmedBannerHashes[userId] = hash
            }
            index.clear()
            index.putAll(entries)
            bannerFlow.update { current -> current.filterKeys { it in entries || ownBanners[it]?.fileName != null } }
            publishOwnBanners()
            (wanted + bannerFlow.value.keys + ownBanners.keys).toList()
        }
        requested.forEach(::want)
    }

    suspend fun setBanner(userId: Long, file: File?): Unit = withContext(Dispatchers.IO) {
        bannersReady.await()
        val savedFile = file?.let { source ->
            require(source.isFile && source.length() in 1..BannerImages.MaxBytes.toLong())
            File(ownBannerDir, "banner-${UUID.randomUUID()}.jpg").also { target ->
                try {
                    FileOutputStream(target).use { output ->
                        source.inputStream().use { it.copyTo(output) }
                        output.fd.sync()
                    }
                } catch (error: Throwable) {
                    target.delete()
                    throw error
                }
            }
        }
        try {
            synchronized(bannerLock) {
                val previous = ownBanners[userId]?.fileName
                val saved = OwnBanner(index[userId], savedFile?.name)
                val updated = ownBanners + (userId to saved)
                persistOwnBanners(updated)
                ownBanners[userId] = saved
                confirmedBannerHashes.remove(userId)
                bannerFlow.update { current -> if (savedFile == null) current - userId else current + (userId to savedFile) }
                previous?.let { runCatching { File(ownBannerDir, it).delete() } }
            }
            Unit
        } catch (error: Throwable) {
            savedFile?.delete()
            throw error
        }
    }

    private fun publishDownloadedBanner(userId: Long, hash: String, file: File, expected: OwnBanner?) {
        if (index[userId] != hash || ownBanners[userId] !== expected) return
        if (expected != null) {
            if (expected.fileName == null || confirmedBannerHashes[userId] != hash) return
            persistOwnBanners(ownBanners - userId)
            ownBanners.remove(userId)
            confirmedBannerHashes.remove(userId)
        }
        bannerFlow.update { it + (userId to file) }
        val cachedName = Regex("${userId}-[0-9a-f]+\\.jpg")
        dir.listFiles { cached -> cached != file && cachedName.matches(cached.name) }?.forEach { it.delete() }
        expected?.fileName?.let { File(ownBannerDir, it).delete() }
    }

    private fun publishOwnBanners() {
        bannerFlow.update { current ->
            current.toMutableMap().apply {
                ownBanners.forEach { (userId, saved) ->
                    if (saved.fileName == null) remove(userId) else put(userId, File(ownBannerDir, saved.fileName))
                }
            }
        }
    }

    private fun parseOwnBanners(text: String) {
        text.lineSequence().forEach { row ->
            val parts = row.split('\t')
            val userId = parts.getOrNull(0)?.toLongOrNull() ?: return@forEach
            val baseline = parts.getOrNull(1)?.takeIf { it == "-" || it.matches(Regex("[0-9a-f]+")) } ?: return@forEach
            val name = parts.getOrNull(2) ?: return@forEach
            if (name == "-") ownBanners[userId] = OwnBanner(baseline.takeUnless { it == "-" }, null)
            else if (name.matches(Regex("banner-[0-9a-f-]{36}\\.jpg")) && File(ownBannerDir, name).isFile) {
                ownBanners[userId] = OwnBanner(baseline.takeUnless { it == "-" }, name)
            }
        }
    }

    private fun persistOwnBanners(entries: Map<Long, OwnBanner>) {
        val text = entries.entries.joinToString("") { (id, saved) -> "$id\t${saved.baselineHash ?: "-"}\t${saved.fileName ?: "-"}\n" }
        try {
            FileOutputStream(ownBannerStagingFile).use { output ->
                output.write(text.toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            replaceBannerMetadata(ownBannerStagingFile)
        } finally {
            ownBannerStagingFile.delete()
        }
    }

    private fun readOwnBanners(): String {
        val backup = File(ownBannerFile.path + ".bak")
        if (backup.isFile) replaceBannerMetadata(backup)
        ownBannerStagingFile.delete()
        return ownBannerFile.readText()
    }

    private fun replaceBannerMetadata(source: File) {
        if (ownBannerFile.isDirectory) throw IOException("Banner metadata is a directory")
        Files.move(source.toPath(), ownBannerFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun parseBadges(text: String): Map<Long, CustomBadge> = text.lines().mapNotNull { row ->
        val parts = row.split('\t')
        val userId = parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
        val customId = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
        val emoji = parts.getOrNull(2)?.takeIf { it.isNotBlank() && it.length <= 32 } ?: return@mapNotNull null
        userId to CustomBadge(emoji, customId, clean(parts.getOrNull(3).orEmpty()))
    }.toMap()

    private fun parseRegDates(text: String): Map<Long, Long> =
        Regex("\"(-?\\d+)\"\\s*:\\s*(\\d{8,12})").findAll(text)
            .associate { it.groupValues[1].toLong() to it.groupValues[2].toLong() }

    private fun parseSupporters(text: String): Supporters {
        val block = Regex("\"supporters\"\\s*:\\s*\\{([^\\}]*)\\}").find(text)?.groupValues?.get(1).orEmpty()
        val numbers = Regex("\"(\\d+)\"\\s*:\\s*(\\d+)").findAll(block).associate { it.groupValues[1].toLong() to it.groupValues[2].toInt() }
        val list = Regex("\"custom\"\\s*:\\s*\\[([^\\]]*)\\]").find(text)?.groupValues?.get(1).orEmpty()
        val custom = Regex("(\\d+)").findAll(list).map { it.groupValues[1].toLong() }.toSet()
        return Supporters(numbers, custom)
    }

    private fun setRemote(map: Map<Long, CustomBadge>) {
        remoteBadges = map
        publishBadges()
    }

    private fun publishBadges() {
        val merged = HashMap(remoteBadges)
        synchronized(own) {
            own.forEach { (id, badge) -> if (badge == null) merged.remove(id) else merged[id] = badge }
        }
        badgeFlow.value = merged
    }

    private fun parseOwn(text: String) {
        synchronized(own) {
            text.lines().forEach { row ->
                val parts = row.split('\t')
                val userId = parts.getOrNull(0)?.toLongOrNull() ?: return@forEach
                if (parts.getOrNull(1) == "-") {
                    own[userId] = null
                    return@forEach
                }
                val customId = parts.getOrNull(1)?.toLongOrNull() ?: return@forEach
                val emoji = parts.getOrNull(2)?.takeIf { it.isNotBlank() } ?: return@forEach
                own[userId] = CustomBadge(emoji, customId, clean(parts.getOrNull(3).orEmpty()))
            }
        }
    }

    fun setOwn(userId: Long, badge: CustomBadge?) {
        synchronized(own) { own[userId] = badge?.copy(text = clean(badge.text)) }
        publishBadges()
        scope.launch(Dispatchers.IO) {
            runCatching {
                val text = synchronized(own) { own.entries.joinToString("") { (id, b) -> if (b == null) "$id\t-\n" else "$id\t${b.customEmojiId}\t${b.emoji}\t${b.text}\n" } }
                ownFile.writeText(text)
            }
        }
    }

    fun customAllowed(userId: Long): Boolean = userId in BadgeOwners || userId in supporterFlow.value.custom

    private fun clean(text: String) = text.replace(Regex("[\\p{Cc}\\p{Cf}&&[^\\u200D\\uFE0F]]"), " ").trim().take(64)

    private fun fetch(url: String): String {
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = TimeoutMs
        connection.readTimeout = TimeoutMs
        if (connection.responseCode != HttpURLConnection.HTTP_OK) error("HTTP ${connection.responseCode}")
        return connection.inputStream.bufferedReader().use { it.readText() }
    }

    private fun download(url: String, target: File) {
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = TimeoutMs
        connection.readTimeout = TimeoutMs
        if (connection.responseCode != HttpURLConnection.HTTP_OK) error("HTTP ${connection.responseCode}")
        val part = File(target.path + ".part")
        connection.inputStream.use { input -> part.outputStream().use { input.copyTo(it) } }
        if (!part.renameTo(target)) error("rename failed")
    }

    companion object {
        private const val Base = "https://raw.githubusercontent.com/JettaXP/pixelGram/main/Banners"
        private const val RefreshMs = 60 * 60 * 1000L
        private const val TimeoutMs = 15_000
        val BadgeOwners = setOf(1780288121L, 1170147841L, 1061520526L)
        private val SupporterUrls = listOf(
            "https://pixelgram.jettax.xyz/api/badges.json",
            "https://raw.githubusercontent.com/JettaXP/pixelGram/main/docs/api/badges.json",
        )
    }

    private class OwnBanner(val baselineHash: String?, val fileName: String?)
    private data class BannerDownload(val hash: String, val file: File, val saved: OwnBanner?)
}
