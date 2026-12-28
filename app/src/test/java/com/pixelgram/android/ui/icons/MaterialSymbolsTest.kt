package com.pixelgram.android.ui.icons

import android.app.Application
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.pixelgram.android.settings.IconPack
import com.pixelgram.android.ui.components.IconPacks
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class MaterialSymbolsTest {
    @Test fun bothStylesLoadAndPreserveMirroring() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val pack = IconPack.Material
        val clip = Icons.Rounded.AttachFile
        val regular = IconPacks.icon(context, pack, clip, false)
        val rounded = IconPacks.icon(context, pack, clip, true)
        assertNotSame(clip, regular)
        assertNotSame(clip, rounded)
        assertNotEquals(regular, rounded)
        assertTrue(IconPacks.icon(context, pack, Icons.AutoMirrored.Rounded.ArrowBack).autoMirror)
        for (style in listOf("rounded", "outlined")) {
            context.assets.open("iconpacks/symbols_$style.tsv").bufferedReader().useLines { lines ->
                for (line in lines) {
                    val name = line.substringBefore('\t')
                    val original = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).build()
                    val symbol = IconPacks.icon(context, pack, original, style == "rounded")
                    assertNotSame(name, original, symbol)
                    assertEquals(name, 960f, symbol.viewportWidth, 0f)
                }
            }
        }
    }
}
