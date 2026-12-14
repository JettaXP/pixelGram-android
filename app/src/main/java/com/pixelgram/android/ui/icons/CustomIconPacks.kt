package com.pixelgram.android.ui.icons

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pixelgram.android.settings.AppearanceStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE

internal class CustomIconPacks(
    private val context: Context,
    scope: CoroutineScope,
    private val appearance: AppearanceStore,
) {
    private val folder = File(context.filesDir, "iconpacks")
    private val lock = Mutex()
    var installed by mutableStateOf<Map<String, CustomIconPack>>(emptyMap())
        private set

    private val loading = scope.launch(Dispatchers.IO) {
        val packs = folder.listFiles().orEmpty().filter { it.extension == "icons" }.mapNotNull { file ->
            runCatching { CustomIconPack.read(file) }.getOrNull()?.takeIf { it.id == file.nameWithoutExtension }
        }
        installed = packs.associateBy { it.id }
    }

    enum class Result { Installed, Duplicate, Cancelled }

    suspend fun install(uri: Uri, confirm: suspend (CustomIconPack) -> Boolean): Result = withContext(Dispatchers.IO) {
        loading.join()
        val temp = File.createTempFile("import-", ".tmp", context.cacheDir)
        try {
            requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                temp.outputStream().use { input.copyLimited(it, 16 * 1024 * 1024) }
            }
            val pack = CustomIconPack.read(temp)
            if (pack.id in installed) return@withContext Result.Duplicate
            if (!confirm(pack)) return@withContext Result.Cancelled
            lock.withLock {
                if (pack.id in installed) return@withLock Result.Duplicate
                folder.mkdirs()
                val destination = File(folder, "${pack.id}.icons")
                Files.move(temp.toPath(), destination.toPath(), ATOMIC_MOVE)
                installed = installed + (pack.id to pack)
                appearance.update { it.copy(customIconPack = pack.id) }
                Result.Installed
            }
        } finally {
            temp.delete()
        }
    }

    suspend fun remove(pack: CustomIconPack) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (installed[pack.id] !== pack) return@withLock
            Files.deleteIfExists(File(folder, "${pack.id}.icons").toPath())
            installed = installed - pack.id
            appearance.update { if (it.customIconPack == pack.id) it.copy(customIconPack = null) else it }
        }
    }
}
