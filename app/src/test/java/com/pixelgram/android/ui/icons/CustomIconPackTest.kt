package com.pixelgram.android.ui.icons

import android.app.Application
import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Search
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.settings.AppearanceStore
import com.pixelgram.android.settings.IconPack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class)
class CustomIconPackTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun mapsVariantsOffsetsAndMirroringAndSkipsEmptyIcons() {
        val icons = CustomIconPack.read(temp.iconPack("Example"))
        val regular = (icons.icon(Icons.Outlined.People) as PackIcon.Vector).image
        assertEquals(286f, regular.viewportWidth)
        assertEquals(15f, (regular.root[0] as VectorGroup).translationX)
        assertEquals(256f, (icons.icon(Icons.Rounded.People) as PackIcon.Vector).image.viewportWidth)
        assertTrue((icons.icon(Icons.AutoMirrored.Rounded.ArrowBack) as PackIcon.Vector).image.autoMirror)
        assertNull(icons.icon(Icons.Rounded.Search))
        assertEquals(2, icons.preview.size)
    }

    @Test fun reimportAndRemovalPreserveTheBuiltInChoice() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            withTimeout(15000) {
                val appearance = AppearanceStore(context, scope)
                appearance.update { it.copy(iconPack = IconPack.Solar) }
                appearance.state.first { it.iconPack == IconPack.Solar }
                val packs = CustomIconPacks(context, scope, appearance)
                val source = temp.iconPack("First")
                val uri = Uri.fromFile(source)
                assertEquals(CustomIconPacks.Result.Cancelled, packs.install(uri) { false })
                assertTrue(packs.installed.isEmpty())
                assertNull(appearance.state.value.customIconPack)
                assertEquals(CustomIconPacks.Result.Installed, packs.install(uri) { true })
                val id = packs.installed.keys.single()
                appearance.state.first { it.customIconPack == id }
                assertTrue(source.delete())
                val restored = AppearanceStore(context, scope)
                val loaded = CustomIconPacks(context, scope, restored)
                restored.state.first { it.customIconPack == id }
                androidx.compose.runtime.snapshotFlow { loaded.installed[id] }.first { it != null }
                assertEquals("First", loaded.installed[id]?.name)
                val duplicate = loaded.install(Uri.fromFile(temp.iconPack("Updated"))) { error("Duplicate must skip preview") }
                assertEquals(CustomIconPacks.Result.Duplicate, duplicate)
                assertTrue(runCatching { loaded.install(Uri.fromFile(temp.iconPack("Invalid", 2))) { true } }.isFailure)
                val original = loaded.installed.values.single()
                assertEquals("First", original.name)
                assertEquals(id, original.id)
                loaded.remove(original)
                assertTrue(loaded.installed.isEmpty())
                assertEquals(IconPack.Solar, restored.state.first { it.customIconPack == null }.iconPack)
            }
        } finally {
            scope.cancel()
        }
    }
}

internal fun TemporaryFolder.iconPack(name: String, schema: Int = 1) = newFile("$name.icons").apply {
    ZipOutputStream(outputStream()).use { zip ->
        fun entry(filename: String, body: String) {
            zip.putNextEntry(ZipEntry(filename))
            zip.write(body.toByteArray())
            zip.closeEntry()
        }
        entry("contacts-abcdef.svg", """<svg viewBox="-15 -15 286 286"><path d="M8 8H240V240Z"/></svg>""")
        entry("active.svg", """<svg viewBox="0 0 256 256"><path d="M8 8V240H240Z"/></svg>""")
        entry("empty.svg", """<svg width="24" height="24"/>""")
        entry("metadata.json", """{"schemaVersion":$schema,"packName":"$name","packId":"example","author":"@icons",
            "icons":{"tabs_contacts_24":"contacts-abcdef.svg","tabs_contact_active_24":"active.svg",
            "ic_ab_back":"empty.svg","msg_arrow_back":"active.svg","msg_search":"empty.svg"}}""")
    }
}
