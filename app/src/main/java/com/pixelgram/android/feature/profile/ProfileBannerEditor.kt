package com.pixelgram.android.feature.profile

import androidx.compose.material3.OutlinedButton
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Panorama
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import coil.compose.AsyncImage
import com.pixelgram.android.AppGraph
import com.pixelgram.android.R
import com.pixelgram.android.pixel.BannerImages
import com.pixelgram.android.pixel.BannerFraming
import com.pixelgram.android.pixel.bannerCrop
import com.pixelgram.android.ui.components.Avatar
import com.pixelgram.android.ui.components.Icon
import com.pixelgram.android.ui.components.Notice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun BannerEditButton(onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick) {
        Icon(Icons.Rounded.Panorama, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.banner_title), style = MaterialTheme.typography.labelLarge)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileBannerEditor(graph: AppGraph, userId: Long, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val snapshot by graph.store.snapshot.collectAsState()
    val banners by graph.remote.banners.collectAsState()
    val user = snapshot.users[userId]
    var image by remember(userId) { mutableStateOf<Bitmap?>(null) }
    var framing by remember(userId) { mutableStateOf(BannerFraming()) }
    var loading by remember(userId) { mutableStateOf(false) }
    var saving by remember(userId) { mutableStateOf(false) }
    var error by remember(userId) { mutableStateOf<Int?>(null) }
    var removing by remember(userId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var closing by remember(userId) { mutableStateOf(false) }
    suspend fun close() {
        if (closing) return
        closing = true
        try {
            sheetState.hide()
            if (!sheetState.isVisible) onDismiss()
        } finally {
            closing = false
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            loading = true
            error = null
            scope.launch {
                try {
                    image = BannerImages.load(context, uri)
                    framing = BannerFraming()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    error = R.string.banner_image_failed
                } finally {
                    loading = false
                }
            }
        }
    }
    val saved = stringResource(R.string.banner_saved)
    val removed = stringResource(R.string.banner_removed)
    fun save(remove: Boolean) {
        if (saving || loading || snapshot.meId != userId) return
        val chosen = image
        if (!remove && chosen == null) return
        saving = true
        error = null
        scope.launch {
            var prepared: File? = null
            try {
                prepared = if (remove) null else BannerImages.prepare(context, requireNotNull(chosen), framing)
                check(graph.store.snapshot.value.meId == userId)
                sendBanner(graph, prepared?.absolutePath)
                check(graph.store.snapshot.value.meId == userId)
                graph.remote.setBanner(userId, prepared)
                Notice.show(if (remove) removed else saved)
                close()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = R.string.banner_save_failed
            } finally {
                saving = false
                prepared?.let { file -> withContext(NonCancellable + Dispatchers.IO) { file.delete() } }
            }
        }
    }
    val dismiss: () -> Unit = { if (!saving && !closing) scope.launch { close() }; Unit }
    ModalBottomSheet(
        onDismissRequest = dismiss,
        sheetState = sheetState,
        sheetGesturesEnabled = !saving && !closing,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !saving && !closing, shouldDismissOnClickOutside = !saving && !closing),
    ) {
        BannerEditorContent(
            title = user?.name.orEmpty(),
            userId = userId,
            avatar = user?.localPhoto ?: user?.photoFileId?.let(snapshot.files::get),
            current = banners[userId],
            image = image,
            framing = framing,
            loading = loading,
            saving = saving,
            error = error?.let { stringResource(it) },
            onChoose = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onFraming = { framing = it.bounded() },
            onSave = { save(false) },
            onRemove = { removing = true },
            onDismiss = dismiss,
        )
    }
    if (removing) AlertDialog(
        onDismissRequest = { removing = false },
        icon = { Icon(Icons.Rounded.DeleteOutline, null) },
        title = { Text(stringResource(R.string.banner_remove)) },
        text = { Text(stringResource(R.string.banner_remove_confirm)) },
        confirmButton = {
            Button(onClick = { removing = false; save(true) }) {
                Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { OutlinedButton(onClick = { removing = false }) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BannerEditorContent(
    title: String,
    userId: Long,
    avatar: String?,
    current: File?,
    image: Bitmap?,
    framing: BannerFraming,
    loading: Boolean,
    saving: Boolean,
    error: String?,
    onChoose: () -> Unit,
    onFraming: (BannerFraming) -> Unit,
    onSave: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val busy = loading || saving
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.banner_title), style = MaterialTheme.typography.headlineSmallEmphasized)
            Text(stringResource(R.string.banner_description), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column {
                BoxWithConstraints(
                    Modifier.fillMaxWidth().aspectRatio(3f).clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.secondaryContainer).testTag("BannerPreview"),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        image != null -> {
                            val density = LocalDensity.current
                            val frame = framing.bounded()
                            val frameWidth = with(density) { maxWidth.toPx() }
                            val frameHeight = with(density) { maxHeight.toPx() }
                            val bitmap = remember(image) { image.asImageBitmap() }
                            val crop = remember(image, frame) { bannerCrop(image.width, image.height, frame) }
                            val painter = remember(bitmap, crop) {
                                BitmapPainter(bitmap, IntOffset(crop.x, crop.y), IntSize(crop.width, crop.height))
                            }
                            val gestures = rememberTransformableState { zoom, pan, _ ->
                                onFraming(frame.transform(image.width, image.height, frameWidth, frameHeight, zoom, pan.x, pan.y))
                            }
                            Box(Modifier.matchParentSize().transformable(gestures, enabled = !busy), contentAlignment = Alignment.Center) {
                                Image(
                                    painter = painter,
                                    contentDescription = stringResource(R.string.banner_preview),
                                    contentScale = ContentScale.FillBounds,
                                    modifier = Modifier.matchParentSize(),
                                )
                            }
                        }
                        current != null -> AsyncImage(current, stringResource(R.string.banner_preview), Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                        else -> Icon(Icons.Rounded.Landscape, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                    if (loading) Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
                        LoadingIndicator(Modifier.padding(10.dp).size(40.dp))
                    }
                }
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(title = title, seed = userId, path = avatar, minithumb = null, size = 44.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(title, style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.banner_profile_preview), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (image != null) {
            val zoomLabel = stringResource(R.string.banner_zoom)
            Column {
                Text(zoomLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Slider(value = framing.zoom, onValueChange = { onFraming(framing.copy(zoom = it).bounded()) }, valueRange = 1f..6f,
                    enabled = !busy, modifier = Modifier.fillMaxWidth().semantics { contentDescription = zoomLabel })
                Text(stringResource(R.string.banner_zoom_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (image != null && (image.width != image.height * 3 || framing.zoom > 1f)) {
            val label = stringResource(R.string.banner_position)
            val wide = image.width > image.height * 3
            Column {
                Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Slider(value = if (wide) framing.x else framing.y, onValueChange = { onFraming(if (wide) framing.copy(x = it) else framing.copy(y = it)) }, enabled = !busy, modifier = Modifier.fillMaxWidth().semantics { contentDescription = label })
                Text(stringResource(R.string.banner_position_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (error != null) Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(20.dp))
                Text(error, style = MaterialTheme.typography.bodyMedium)
            }
        }
        FilledTonalButton(onClick = onChoose, enabled = !busy, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(if (image == null) R.string.banner_choose else R.string.banner_choose_another), textAlign = TextAlign.Center)
        }
        Button(onClick = onSave, enabled = image != null && !busy, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            if (saving) {
                LoadingIndicator(Modifier.size(24.dp), color = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(8.dp))
            }
            Text(stringResource(if (saving) R.string.banner_saving else R.string.banner_save), textAlign = TextAlign.Center)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(R.string.action_cancel)) }
            if (current != null) TextButton(onClick = onRemove, enabled = !busy) {
                Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.banner_remove), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            }
        }
    }
}
