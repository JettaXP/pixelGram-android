package com.pixelgram.android.ui.components

import android.net.Uri
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pixelgram.android.LocalGraph
import com.pixelgram.android.R
import com.pixelgram.android.ui.icons.CustomIconPack
import com.pixelgram.android.ui.icons.CustomIconPacks.Result
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun IconPackInstaller(uri: Uri, onClose: () -> Unit) {
    val packs = LocalGraph.current.iconPacks
    val context = LocalContext.current
    var preview by remember(uri) { mutableStateOf<CustomIconPack?>(null) }
    val decision = remember(uri) { CompletableDeferred<Boolean>() }
    LaunchedEffect(packs, uri) {
        val notice = try {
            when (packs.install(uri) { pack ->
                withContext(Dispatchers.Main) { preview = pack }
                decision.await()
            }) {
                Result.Installed -> R.string.pixel_icons_installed
                Result.Duplicate -> R.string.pixel_icons_duplicate
                Result.Cancelled -> null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: com.pixelgram.android.ui.icons.IconPackTooLarge) {
            R.string.pixel_icons_too_large
        } catch (_: Exception) {
            R.string.pixel_import_icons_failed
        }
        onClose()
        if (notice != null) Notice.show(context.getString(notice))
    }
    val pack = preview ?: return
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(onDismissRequest = { decision.complete(false) }, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val mix = remember(pack) { pack.previewMix() }
            var index by remember(pack) { mutableIntStateOf(0) }
            LaunchedEffect(mix) {
                while (mix.size > 1) {
                    delay(1500)
                    index = (index + 1) % mix.size
                }
            }
            Surface(
                modifier = Modifier.size(88.dp),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Crossfade(index, animationSpec = tween(350), label = "icon-pack-mix") { current ->
                    Icon(mix[current], null, Modifier.padding(18.dp).size(52.dp))
                }
            }
            Text(pack.name, style = MaterialTheme.typography.titleLargeEmphasized, textAlign = TextAlign.Center)
            if (pack.incomplete) {
                Text(
                    stringResource(R.string.pixel_icons_incomplete),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            Button(
                onClick = { decision.complete(true) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shapes = ButtonDefaults.shapes(),
            ) { Text(stringResource(R.string.update_install)) }
        }
    }
}
