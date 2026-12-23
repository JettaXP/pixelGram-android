@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.pixelgram.android.feature.pixel

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.pixelgram.android.R
import com.pixelgram.android.nav.Navigator
import com.pixelgram.android.nav.PixelSettingsKey
import com.pixelgram.android.settings.AppearanceSettings
import com.pixelgram.android.ui.components.SettingsGroup
import com.pixelgram.android.ui.components.Icon
import com.pixelgram.android.ui.theme.AppFonts
import com.pixelgram.android.ui.theme.FontLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun fontLabel(id: String): String {
    val context = LocalContext.current
    return when (id) {
        AppFonts.SystemKey -> stringResource(R.string.font_system)
        AppFonts.GoogleSansKey -> stringResource(R.string.font_builtin)
        AppFonts.FlexKey -> stringResource(R.string.font_google_sans_flex)
        else -> remember(id) { FontLibrary.label(context, id) } ?: stringResource(R.string.font_custom)
    }
}

@Composable
private fun Back(navigator: Navigator) {
    IconButton(onClick = navigator::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
}

@Composable
private fun FontPreview() {
    val colors = MaterialTheme.colorScheme
    val time = remember { java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")) }
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainerLow) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Surface(Modifier.fillMaxWidth(0.92f), color = colors.surfaceContainerHighest, shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text(buildAnnotatedString {
                        append(stringResource(R.string.font_question) + " ")
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(stringResource(R.string.font_bold)) }
                        append(", ")
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(stringResource(R.string.font_italic)) }
                        append(" · ")
                        withLink(LinkAnnotation.Url("https://pixelgram.jettax.xyz", TextLinkStyles(style = SpanStyle(color = colors.tertiary, textDecoration = TextDecoration.Underline)))) {
                            append("pixelgram.jettax.xyz")
                        }
                    })
                    Text(time, Modifier.align(Alignment.End), style = MaterialTheme.typography.labelSmall)
                }
            }
            Surface(Modifier.align(Alignment.End).fillMaxWidth(0.96f), color = colors.primaryContainer, shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text(stringResource(R.string.font_sample))
                    Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                        Text(time, style = MaterialTheme.typography.labelSmall)
                        Icon(Icons.Rounded.DoneAll, null, Modifier.padding(start = 4.dp).size(16.dp))
                    }
                }
            }
        }
    }
}

private fun shareFamily(context: Context, id: String) {
    val files = FontLibrary.files(context, id)
    if (files.isEmpty()) return
    val uris = ArrayList(files.map { FileProvider.getUriForFile(context, context.packageName + ".files", it) })
    val intent = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
        type = "font/*"
        if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.first()) else putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, null))
}

@Composable
private fun Sample(family: FontFamily?) {
    Surface(Modifier.size(42.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.small) {
        Box(contentAlignment = Alignment.Center) {
            Text("Aa", fontFamily = family, maxLines = 1, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
internal fun FontsPage(settings: AppearanceSettings, navigator: Navigator, update: AppearanceChange) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val changed = stringResource(R.string.font_changed)
    val undo = stringResource(R.string.font_undo)
    val failed = stringResource(R.string.font_import_failed)
    var adding by remember { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var replacing by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    val installed = remember(revision, settings.fontStamp) { FontLibrary.installed(context) }
    val builtIn = listOf(AppFonts.GoogleSansKey, AppFonts.SystemKey, AppFonts.FlexKey)
    fun choose(id: String) {
        val old = settings.appFont
        if (old == id) return
        update { it.copy(appFont = id) }
        snackbar.currentSnackbarData?.dismiss()
        scope.launch {
            if (snackbar.showSnackbar(changed, undo, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                update { if (it.appFont == id) it.copy(appFont = old) else it }
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files ->
        val old = replacing
        replacing = null
        if (files.isNotEmpty()) scope.launch {
            busy = true
            val result = runCatching { withContext(Dispatchers.IO) { FontLibrary.importFiles(context, files) } }
            busy = false
            val id = result.getOrNull()
            if (id == null) snackbar.showSnackbar(failed) else {
                revision++
                if (old == null) choose(id) else {
                    snackbar.currentSnackbarData?.dismiss()
                    update { it.copy(appFont = if (it.appFont == old) id else it.appFont, fontStamp = it.fontStamp + 1) }
                    FontLibrary.remove(context, old)
                }
            }
        }
    }
    fun pick(id: String? = null) {
        replacing = id
        picker.launch(arrayOf("font/*", "application/x-font-ttf", "application/x-font-otf", "application/octet-stream"))
    }
    editing?.let { id ->
        AlertDialog(
            onDismissRequest = { editing = null }, title = { Text(fontLabel(id)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    FontLibrary.files(context, id).forEach { Text(it.name.substringAfter('-'), style = MaterialTheme.typography.bodyMedium) }
                    TextButton(onClick = {
                        editing = null
                        pick(id)
                    }) { Text(stringResource(R.string.font_replace)) }
                    TextButton(onClick = {
                        editing = null
                        shareFamily(context, id)
                    }) { Text(stringResource(R.string.action_share)) }
                }
            },
            confirmButton = {
                Button(onClick = {
                    editing = null
                    snackbar.currentSnackbarData?.dismiss()
                    update { it.copy(appFont = if (it.appFont == id) AppFonts.GoogleSansKey else it.appFont, fontStamp = it.fontStamp + 1) }
                    FontLibrary.remove(context, id)
                    revision++
                }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { OutlinedButton(onClick = { editing = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    Scaffold(
        topBar = { CenterAlignedTopAppBar(title = { Text(stringResource(R.string.font_title)) }, navigationIcon = { Back(navigator) }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { SettingsGroup { FontPreview() } }
            item {
                SettingsGroup(stringResource(R.string.font_app)) {
                    builtIn.forEachIndexed { index, id ->
                        FontRow(id, settings.appFont, index, builtIn.size, { choose(id) })
                    }
                }
            }
            item {
                SettingsGroup(stringResource(R.string.font_mine)) {
                    installed.forEachIndexed { index, id ->
                        key(id) { FontRow(id, settings.appFont, index, installed.size + 1, { choose(id) }, { editing = id }) }
                    }
                    Box {
                        SegmentedListItem(
                            colors = com.pixelgram.android.ui.components.segmentedColors(),
                            onClick = { adding = true }, enabled = !busy,
                            shapes = ListItemDefaults.segmentedShapes(installed.size, installed.size + 1),
                            leadingContent = { Icon(Icons.Rounded.AddCircle, null, tint = MaterialTheme.colorScheme.primary) },
                        ) { Text(stringResource(R.string.font_add)) }
                        DropdownMenu(adding, { adding = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.font_custom)) },
                                leadingIcon = { Icon(Icons.Rounded.Description, null) }, onClick = {
                                    adding = false
                                    pick()
                                })
                            DropdownMenuItem(text = { Text(stringResource(R.string.font_google)) },
                                leadingIcon = { Icon(Icons.Rounded.Language, null) }, onClick = {
                                    adding = false
                                    navigator.open(PixelSettingsKey("catalog"))
                                })
                        }
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.font_help), Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun FontRow(id: String, current: String, index: Int, count: Int, choose: () -> Unit, edit: (() -> Unit)? = null) {
    val context = LocalContext.current
    val family by produceState<FontFamily?>(null, id) {
        value = withContext(Dispatchers.IO) { AppFonts.family(context, id, AppFonts.EmojiSystem) }
    }
    SegmentedListItem(
        colors = com.pixelgram.android.ui.components.segmentedColors(),
        selected = current == id, onClick = choose, onLongClick = edit,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        leadingContent = { Sample(family) },
        trailingContent = { RadioButton(current == id, null) },
    ) { Text(fontLabel(id), fontFamily = family) }
}

@Composable
internal fun GoogleFontsPage(navigator: Navigator, update: AppearanceChange) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val failed = stringResource(R.string.font_import_failed)
    var loading by remember { mutableStateOf<String?>(null) }
    var search by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val catalog by produceState<List<Pair<String, String>>>(emptyList()) {
        value = withContext(Dispatchers.IO) {
            context.assets.open("google-fonts.tsv").bufferedReader().useLines { lines ->
                lines.map { it.substringBefore('\t') to it.substringAfter('\t') }.toList()
            }
        }
    }
    val categories = remember(catalog) { listOf("") + catalog.map { it.second }.distinct() }
    val results = remember(catalog, query, filter) { catalog.filter { (name, category) ->
        name.contains(query.trim(), ignoreCase = true) && (filter.isEmpty() || category == filter)
    } }
    val list = rememberLazyListState()
    LaunchedEffect(query, filter) { list.scrollToItem(0) }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            CenterAlignedTopAppBar(
                navigationIcon = { Back(navigator) },
                title = {
                    if (search) {
                        val focus = remember { androidx.compose.ui.focus.FocusRequester() }
                        LaunchedEffect(focus) { focus.requestFocus() }
                        TextField(query, { query = it }, singleLine = true, modifier = Modifier.focusRequester(focus),
                            placeholder = { Text(stringResource(R.string.action_search)) })
                    }
                    else Text("Google Fonts")
                },
                actions = {
                    IconButton(onClick = {
                        search = !search
                        query = ""
                    }) { Icon(if (search) Icons.Rounded.Close else Icons.Rounded.Search, stringResource(R.string.action_search)) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.FilterList, stringResource(R.string.font_filter)) }
                        DropdownMenu(menu, { menu = false }) {
                            categories.forEach { category ->
                                DropdownMenuItem(text = { Text(category.ifEmpty { stringResource(R.string.font_all) }) },
                                    trailingIcon = { if (filter == category) Icon(Icons.Rounded.Check, null) },
                                    onClick = {
                                        filter = category
                                        menu = false
                                    })
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), state = list, contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            if (catalog.isNotEmpty() && results.isEmpty()) item { Text(stringResource(R.string.font_no_results)) }
            itemsIndexed(results, key = { _, item -> item.first }) { index, (name, category) ->
                val sample by produceState<FontFamily?>(null, name) {
                    kotlinx.coroutines.delay(200)
                    value = withContext(Dispatchers.IO) {
                        runCatching { FontLibrary.preview(context, name)?.let { FontFamily(androidx.compose.ui.text.font.Typeface(it)) } }.getOrNull()
                    }
                }
                SegmentedListItem(
                    colors = com.pixelgram.android.ui.components.segmentedColors(),
                    shapes = ListItemDefaults.segmentedShapes(index, results.size),
                    leadingContent = { Sample(sample) },
                    supportingContent = { Text(category) },
                    trailingContent = { if (loading == name) CircularProgressIndicator(Modifier.size(24.dp)) },
                    onClick = {
                        if (loading == null) scope.launch {
                            loading = name
                            val id = withContext(Dispatchers.IO) {
                                FontLibrary.installed(context).firstOrNull { FontLibrary.label(context, it) == name }
                                    ?: runCatching { FontLibrary.download(context, name) }.getOrNull()
                            }
                            loading = null
                            if (id == null) snackbar.showSnackbar(failed) else {
                                update { it.copy(appFont = id, fontStamp = it.fontStamp + 1) }
                                navigator.back()
                            }
                        }
                    },
                ) { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}
