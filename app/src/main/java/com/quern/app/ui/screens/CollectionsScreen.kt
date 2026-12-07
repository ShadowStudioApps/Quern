package com.quern.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quern.app.R
import com.quern.app.domain.model.*
import com.quern.app.ui.DialogFocusReturnEffect
import com.quern.app.ui.components.LocalQuernLayout
import com.quern.app.ui.components.QuernAlertDialog
import com.quern.app.ui.components.QuernLayoutClass
import com.quern.app.ui.components.TvMultilineOutlinedTextField
import com.quern.app.ui.components.tvTextFieldFocusEscape
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LumaTextPrimary
import com.quern.app.ui.theme.LumaTextSecondary
import com.quern.app.ui.theme.qString
import kotlinx.coroutines.delay
import java.util.UUID

internal val LocalCollections = staticCompositionLocalOf<CollectionsUi?> { null }

internal data class CollectionsUi(
    val items: List<HomeCollection>,
    val edit: ((List<HomeCollection>) -> List<HomeCollection>) -> Unit,
    val export: () -> String,
    val import: (String) -> Unit,
    val options: suspend (DiscoverBy, MediaType, String) -> List<CollectionSourceOption>,
    val catalogs: suspend () -> List<CollectionSourceOption>,
    val firstPoster: suspend (CollectionFolder) -> String?
)

private fun <T> List<T>.move(from: Int, direction: Int): List<T> {
    val to = from + direction
    if (from !in indices || to !in indices) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CollectionsEditor(ui: CollectionsUi, anchorFocus: FocusRequester? = null) {
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var editingName by rememberSaveable { mutableStateOf(false) }
    var newCollection by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var deleting by remember { mutableStateOf<(() -> Unit)?>(null) }
    var editingFolder by rememberSaveable { mutableStateOf(false) }
    var folder by remember { mutableStateOf<CollectionFolder?>(null) }
    var transfer by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var code by rememberSaveable { mutableStateOf("") }
    val palette = LocalQuernPalette.current
    val clipboard = LocalClipboardManager.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val isTv = LocalQuernLayout.current == QuernLayoutClass.TV
    val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    val navBarBottom = if (isCompact) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp
    val newCollectionFocus = remember { FocusRequester() }
    val newFolderFocus = remember { FocusRequester() }
    val selected = ui.items.firstOrNull { it.id == opened }
    var hadSelected by remember { mutableStateOf(false) }

    LaunchedEffect(selected?.id) {
        if (selected != null) {
            hadSelected = true
            if (isTv) {
                withFrameNanos { }
                runCatching { newFolderFocus.requestFocus() }
            }
        } else if (hadSelected) {
            hadSelected = false
            if (isTv) {
                withFrameNanos { }
                runCatching { newCollectionFocus.requestFocus() }
            }
        }
    }

    val anyDialogOpen = editingName || deleting != null || transfer != null || (editingFolder && selected != null)
    DialogFocusReturnEffect(
        isOpen = anyDialogOpen,
        isTv = isTv,
        openerFocus = if (selected != null) newFolderFocus else newCollectionFocus
    )

    BackHandler(enabled = selected != null) { opened = null }

    fun changeCollection(id: String, change: (HomeCollection) -> HomeCollection) {
        ui.edit { all -> all.map { if (it.id == id) change(it) else it } }
    }

    LazyColumn(
        modifier = Modifier.padding(horizontal = 6.dp),
        contentPadding = if (isCompact) PaddingValues(bottom = navBarBottom + 104.dp) else PaddingValues(0.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (selected == null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = qString(R.string.collections_summary, ui.items.size, ui.items.sumOf { it.folders.size }),
                        color = LumaTextSecondary,
                        fontSize = 13.sp
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SelectablePillOption(
                            qString(R.string.collections_new),
                            true,
                            Modifier.focusRequester(newCollectionFocus)
                        ) {
                            name = ""
                            newCollection = true
                            editingName = true
                        }
                        SelectablePillOption(qString(R.string.collections_export), false) {
                            code = ui.export()
                            transfer = false
                        }
                        SelectablePillOption(qString(R.string.collections_import), false) {
                            code = ""
                            transfer = true
                        }
                    }
                    if (ui.items.isEmpty()) {
                        Text(
                            text = qString(R.string.collections_empty_hint),
                            color = LumaTextSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
            items(ui.items, key = { it.id }) { collection ->
                val index = ui.items.indexOf(collection)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = collection.name,
                        color = LumaTextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SelectablePillOption(qString(R.string.collections_folders), false) {
                            runCatching { anchorFocus?.requestFocus() }
                            opened = collection.id
                        }
                        SelectablePillOption(qString(R.string.collections_pin), collection.pinned) {
                            changeCollection(collection.id) { it.copy(pinned = !it.pinned) }
                        }
                        if (index > 0) SelectablePillOption(qString(R.string.collections_up), false) {
                            ui.edit { all -> all.move(all.indexOfFirst { it.id == collection.id }, -1) }
                        }
                        if (index < ui.items.lastIndex) SelectablePillOption(qString(R.string.collections_down), false) {
                            ui.edit { all -> all.move(all.indexOfFirst { it.id == collection.id }, 1) }
                        }
                        SelectablePillOption(qString(R.string.collections_delete), false) {
                            deleting = { ui.edit { all -> all.filterNot { it.id == collection.id } } }
                        }
                    }
                }
            }
        } else {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = selected.name,
                        color = LumaTextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SelectablePillOption(qString(R.string.common_close), false) {
                            runCatching { anchorFocus?.requestFocus() }
                            opened = null
                        }
                        SelectablePillOption(qString(R.string.collections_edit), false) {
                            newCollection = false
                            name = selected.name
                            editingName = true
                        }
                        SelectablePillOption(
                            qString(R.string.collections_new_folder),
                            true,
                            Modifier.focusRequester(newFolderFocus)
                        ) {
                            folder = null
                            editingFolder = true
                        }
                    }
                }
            }
            items(selected.folders, key = { it.id }) { item ->
                val index = selected.folders.indexOf(item)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = item.title,
                        color = LumaTextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SelectablePillOption(qString(R.string.collections_edit), false) {
                            folder = item
                            editingFolder = true
                        }
                        if (index > 0) SelectablePillOption(qString(R.string.collections_up), false) {
                            changeCollection(selected.id) { current ->
                                current.copy(folders = current.folders.move(current.folders.indexOfFirst { it.id == item.id }, -1))
                            }
                        }
                        if (index < selected.folders.lastIndex) SelectablePillOption(qString(R.string.collections_down), false) {
                            changeCollection(selected.id) { current ->
                                current.copy(folders = current.folders.move(current.folders.indexOfFirst { it.id == item.id }, 1))
                            }
                        }
                        SelectablePillOption(qString(R.string.collections_delete), false) {
                            deleting = {
                                changeCollection(selected.id) { it.copy(folders = it.folders.filterNot { row -> row.id == item.id }) }
                            }
                        }
                    }
                }
            }
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = palette.focusRing,
        unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
        focusedTextColor = LumaTextPrimary,
        unfocusedTextColor = LumaTextPrimary,
        focusedLabelColor = palette.focusRing,
        unfocusedLabelColor = LumaTextSecondary
    )

    if (editingName) {
        QuernAlertDialog(
            onDismissRequest = { editingName = false },
            containerColor = palette.surfaceElevated,
            title = { Text(qString(if (newCollection) R.string.collections_new else R.string.collections_edit), color = LumaTextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(120) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        keyboard?.hide()
                        if (!focusManager.moveFocus(FocusDirection.Down)) {
                            focusManager.moveFocus(FocusDirection.Next)
                        }
                    }),
                    colors = fieldColors,
                    label = { Text(qString(R.string.collections_name)) },
                    modifier = Modifier.fillMaxWidth().tvTextFieldFocusEscape()
                )
            },
            confirmButton = {
                SelectablePillOption(qString(R.string.common_save), true, enabled = name.isNotBlank()) {
                    if (newCollection) {
                        val collection = HomeCollection(UUID.randomUUID().toString(), name.trim())
                        ui.edit { it + collection }
                    } else if (selected != null) {
                        changeCollection(selected.id) { it.copy(name = name.trim()) }
                    }
                    editingName = false
                }
            },
            dismissButton = { SelectablePillOption(qString(R.string.common_cancel), false) { editingName = false } }
        )
    }
    deleting?.let { action ->
        val cancelFocus = remember { FocusRequester() }
        QuernAlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = palette.surfaceElevated,
            title = { Text(qString(R.string.collections_delete_confirm), color = LumaTextPrimary, fontWeight = FontWeight.Bold) },
            confirmButton = {
                SelectablePillOption(qString(R.string.collections_delete), false) { action(); deleting = null }
            },
            dismissButton = {
                LaunchedEffect(Unit) {
                    withFrameNanos { }
                    runCatching { cancelFocus.requestFocus() }
                }
                SelectablePillOption(qString(R.string.common_cancel), true, Modifier.focusRequester(cancelFocus)) {
                    deleting = null
                }
            }
        )
    }
    transfer?.let { importing ->
        QuernAlertDialog(
            onDismissRequest = { transfer = null },
            containerColor = palette.surfaceElevated,
            title = { Text(qString(if (importing) R.string.collections_import else R.string.collections_export), color = LumaTextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (importing) Text(qString(R.string.collections_replace), color = LumaTextSecondary, fontSize = 13.sp)
                    TvMultilineOutlinedTextField(
                        value = code,
                        onValueChange = { code = it.take(250_000) },
                        readOnly = !importing,
                        maxLines = 8,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (importing) {
                        SelectablePillOption(qString(R.string.collections_paste), false) {
                            code = clipboard.getText()?.text.orEmpty().take(250_000)
                        }
                    }
                }
            },
            confirmButton = {
                if (importing) {
                    SelectablePillOption(qString(R.string.common_save), false, enabled = code.isNotBlank()) {
                        ui.import(code)
                        transfer = null
                    }
                } else {
                    SelectablePillOption(qString(R.string.collections_copy), true) {
                        clipboard.setText(AnnotatedString(code))
                    }
                }
            },
            dismissButton = { SelectablePillOption(qString(R.string.common_close), false) { transfer = null } }
        )
    }
    if (editingFolder && selected != null) {
        CollectionFolderDialog(ui, folder, onClose = { editingFolder = false }) { updated ->
            changeCollection(selected.id) { current ->
                val index = current.folders.indexOfFirst { it.id == updated.id }
                current.copy(folders = if (index < 0) current.folders + updated
                    else current.folders.map { if (it.id == updated.id) updated else it })
            }
            editingFolder = false
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CollectionFolderDialog(ui: CollectionsUi, folder: CollectionFolder?, onClose: () -> Unit, onSave: (CollectionFolder) -> Unit) {
    var name by remember { mutableStateOf(folder?.title.orEmpty()) }
    var source by remember { mutableStateOf(folder?.source ?: FolderSource.DISCOVER) }
    var discoverBy by remember { mutableStateOf(folder?.discoverBy ?: DiscoverBy.GENRE) }
    var type by remember { mutableStateOf(folder?.mediaType ?: MediaType.MOVIE) }
    var sort by remember { mutableStateOf(folder?.sort ?: CollectionSort.POPULAR) }
    var query by remember { mutableStateOf("") }
    var searchNonce by remember { mutableIntStateOf(0) }
    var lastImmediateNonce by remember { mutableIntStateOf(0) }
    var sourceId by remember { mutableStateOf(folder?.sourceId.orEmpty()) }
    var sourceLabel by remember { mutableStateOf("") }
    var image by remember { mutableStateOf(folder?.image) }
    var pendingSave by remember { mutableStateOf<CollectionFolder?>(null) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val options by produceState(emptyList<CollectionSourceOption>(), source, discoverBy, type, query, searchNonce) {
        val immediate = searchNonce != lastImmediateNonce
        if (immediate) {
            lastImmediateNonce = searchNonce
        } else {
            value = emptyList()
            if (source == FolderSource.DISCOVER) delay(300)
        }
        value = when (source) {
            FolderSource.CATALOG -> ui.catalogs()
            FolderSource.DISCOVER -> ui.options(discoverBy, type, query)
            FolderSource.LIST -> emptyList()
        }
    }
    LaunchedEffect(pendingSave) {
        pendingSave?.let { draft ->
            try {
                val artwork = draft.image ?: runCatching { ui.firstPoster(draft) }.getOrNull()
                onSave(draft.copy(image = artwork))
            } finally {
                pendingSave = null
            }
        }
    }

    fun resetSource() {
        sourceId = ""
        sourceLabel = ""
        image = null
    }

    val palette = LocalQuernPalette.current
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = palette.focusRing,
        unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
        focusedTextColor = LumaTextPrimary,
        unfocusedTextColor = LumaTextPrimary,
        focusedLabelColor = palette.focusRing,
        unfocusedLabelColor = LumaTextSecondary
    )

    QuernAlertDialog(
        onDismissRequest = onClose,
        containerColor = palette.surfaceElevated,
        title = { Text(qString(if (folder == null) R.string.collections_new_folder else R.string.collections_edit), color = LumaTextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            LazyColumn(Modifier.heightIn(max = 350.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it.take(120) },
                            modifier = Modifier.fillMaxWidth().tvTextFieldFocusEscape(),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = {
                                keyboard?.hide()
                                if (!focusManager.moveFocus(FocusDirection.Down)) {
                                    focusManager.moveFocus(FocusDirection.Next)
                                }
                            }),
                            colors = fieldColors,
                            label = { Text(qString(R.string.collections_name)) }
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val labels = listOf(R.string.collections_discover, R.string.collections_catalog, R.string.collections_tmdb_list)
                            FolderSource.entries.forEachIndexed { index, mode ->
                                SelectablePillOption(qString(labels[index]), source == mode) {
                                    if (source != mode) { source = mode; resetSource() }
                                }
                            }
                        }
                    }
                }
                if (source == FolderSource.DISCOVER) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                val labels = listOf(R.string.collections_network, R.string.collections_company,
                                    R.string.collections_genre, R.string.collections_keyword)
                                DiscoverBy.entries.forEachIndexed { index, mode ->
                                    SelectablePillOption(qString(labels[index]), discoverBy == mode) {
                                        if (discoverBy != mode) {
                                            discoverBy = mode
                                            if (mode == DiscoverBy.NETWORK) type = MediaType.SERIES
                                            resetSource()
                                        }
                                    }
                                }
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (mode in listOf(MediaType.MOVIE, MediaType.SERIES)) {
                                    if (mode == MediaType.SERIES || discoverBy != DiscoverBy.NETWORK) {
                                        val label = if (mode == MediaType.MOVIE) R.string.collections_movies else R.string.collections_series
                                        SelectablePillOption(qString(label), type == mode) {
                                            if (type != mode) { type = mode; resetSource() }
                                        }
                                    }
                                }
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                val labels = listOf(R.string.collections_popular, R.string.collections_newest, R.string.collections_top_rated)
                                CollectionSort.entries.forEachIndexed { index, mode ->
                                    SelectablePillOption(qString(labels[index]), sort == mode) { sort = mode }
                                }
                            }
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it.take(120) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = {
                                    searchNonce += 1
                                    keyboard?.hide()
                                    if (!focusManager.moveFocus(FocusDirection.Down)) {
                                        focusManager.moveFocus(FocusDirection.Next)
                                    }
                                }),
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth().tvTextFieldFocusEscape(),
                                label = { Text(qString(if (discoverBy == DiscoverBy.NETWORK) R.string.collections_search_show else R.string.search_button)) }
                            )
                        }
                    }
                }
                if (source == FolderSource.LIST) {
                    item {
                        OutlinedTextField(
                            value = sourceId,
                            onValueChange = { sourceId = it.filter(Char::isDigit).take(10); image = null },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = {
                                keyboard?.hide()
                                if (!focusManager.moveFocus(FocusDirection.Down)) {
                                    focusManager.moveFocus(FocusDirection.Next)
                                }
                            }),
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth().tvTextFieldFocusEscape(),
                            label = { Text(qString(R.string.collections_tmdb_list)) }
                        )
                    }
                } else {
                    if (sourceId.isNotEmpty()) item { Text(sourceLabel.ifBlank { sourceId }, color = LumaTextSecondary, fontSize = 13.sp) }
                    items(options, key = { it.id }) { option ->
                        SelectablePillOption(option.label, sourceId == option.id) {
                            sourceId = option.id
                            sourceLabel = option.label
                            image = option.image
                        }
                    }
                }
            }
        },
        confirmButton = {
            val sourceValid = if (source == FolderSource.CATALOG) sourceId.isNotBlank()
                else sourceId.toIntOrNull()?.let { it > 0 } == true
            SelectablePillOption(qString(R.string.common_save), true,
                enabled = sourceValid && name.isNotBlank() && pendingSave == null) {
                pendingSave = CollectionFolder(folder?.id ?: UUID.randomUUID().toString(), name.trim(),
                    source, sourceId, discoverBy, type, sort, image)
            }
        },
        dismissButton = { SelectablePillOption(qString(R.string.common_cancel), false, onClick = onClose) }
    )
}
