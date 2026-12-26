@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.quern.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Surface
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quern.app.domain.model.CardCornerPreset
import com.quern.app.domain.model.CardShapePreset
import com.quern.app.domain.model.CardSizePreset
import com.quern.app.ui.ScreenMemory
import com.quern.app.ui.components.LocalContentFocusMemory
import com.quern.app.ui.components.LocalQuernLayout
import com.quern.app.ui.components.QuernHomeSpacing
import com.quern.app.ui.components.QuernLayoutClass
import com.quern.app.ui.components.SafeFocusRequester
import com.quern.app.ui.components.TvTextFieldPolicy
import com.quern.app.ui.components.TvTextFieldState
import com.quern.app.ui.components.safeFocusRequester
import com.quern.app.R
import com.quern.app.data.PosterArtworkResolver
import com.quern.app.data.WatchedPolicy
import com.quern.app.domain.model.MediaItem
import com.quern.app.ui.components.LumaPosterCard
import com.quern.app.ui.components.isTvHardware
import com.quern.app.ui.components.tvClickable
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LumaTextPrimary
import com.quern.app.ui.theme.LumaTextSecondary
import com.quern.app.ui.theme.qString

@Composable
fun SearchScreen(
    query: String,
    results: List<MediaItem>,
    isSearching: Boolean,
    completedQuery: String? = null,
    searchError: Boolean = false,
    isTv: Boolean,
    cardSize: CardSizePreset = CardSizePreset.STANDARD,
    showPosterLabels: Boolean = true,
    cardShape: CardShapePreset = CardShapePreset.PORTRAIT,
    cardCorner: CardCornerPreset = CardCornerPreset.ROUNDED,
    watchedMovieIds: Set<String> = emptySet(),
    screenMemory: ScreenMemory? = null,
    onQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onRetrySearch: () -> Unit = onSearchSubmit,
    onGridFocusChanged: (Boolean) -> Unit = {},
    focusFieldEntryNonce: Int = 0,
    onFocusFieldEntryHandled: (Int) -> Unit = {},
    onExitToSidebar: (() -> Unit)? = null,
    personTitle: String? = null,
    folderTitle: String? = null,
    onItemClick: (MediaItem) -> Unit,
    onItemLongClick: ((MediaItem) -> Unit)? = null
) {
    val palette = LocalQuernPalette.current
    val layout = LocalQuernLayout.current
    val isCompact = layout == QuernLayoutClass.COMPACT
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val navBarBottom = if (isTv) 0.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val gridState = screenMemory?.searchGridState ?: rememberLazyGridState()
    val searchInputFocus = remember { SafeFocusRequester() }
    val firstResultFocus = remember { SafeFocusRequester() }
    val retryButtonFocus = remember { SafeFocusRequester() }
    val filterFocus = remember { SearchTypeFilter.entries.associateWith { SafeFocusRequester() } }
    var localTypeFilter by remember { mutableStateOf(SearchTypeFilter.ALL) }
    val typeFilter = screenMemory?.searchTypeFilter ?: localTypeFilter
    // A collection folder shares this screen but has no filter row.
    val showTypeFilter = folderTitle == null && results.isNotEmpty()
    val shownResults = remember(results, typeFilter, folderTitle) {
        if (folderTitle == null) typeFilter.apply(results) else results
    }
    val hostView = LocalView.current
    val contentFocusMemory = LocalContentFocusMemory.current
    var pendingSidebarEntryNonce by remember { mutableIntStateOf(0) }
    var hideImeAfterEntryNonce by remember { mutableIntStateOf(0) }
    val isTvDevice = isTvHardware(LocalContext.current)
    val keyboard = LocalSoftwareKeyboardController.current
    var fieldState by remember { mutableStateOf(TvTextFieldState()) }
    var isFieldFocused by remember { mutableStateOf(false) }
    var pendingPointerEdit by remember { mutableStateOf(false) }
    var isGridFocused by remember { mutableStateOf(false) }
    var submitFocused by remember { mutableStateOf(false) }
    var retryFocused by remember { mutableStateOf(false) }
    var fieldValue by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }
    LaunchedEffect(query) {
        if (query != fieldValue.text) fieldValue = TextFieldValue(query, TextRange(query.length))
    }
    val towardSidebar = if (LocalLayoutDirection.current == LayoutDirection.Rtl) {
        Key.DirectionRight
    } else Key.DirectionLeft

    LaunchedEffect(fieldState.showKeyboardNonce) {
        if (isTvDevice && fieldState.showKeyboardNonce > 0) {
            // Wait two frames so OutlinedTextField recomposes with readOnly = false AND
            // CoreTextField starts its TextInputSession / InputConnection before showSoftInput.
            withFrameNanos { }
            if (!isFieldFocused) {
                if (!hostView.hasFocus()) hostView.requestFocus()
                searchInputFocus.requestFocusSafe()
            }
            withFrameNanos { }
            keyboard?.show()
            val imm = hostView.context.getSystemService(InputMethodManager::class.java)
            val shown = imm?.showSoftInput(hostView, InputMethodManager.SHOW_IMPLICIT) == true
            if (!shown && fieldState.isEditing && isFieldFocused) {
                // Retry once after InputMethodManagerService finishes binding the new InputConnection.
                kotlinx.coroutines.delay(100L)
                if (fieldState.isEditing && isFieldFocused) {
                    keyboard?.show()
                    imm?.showSoftInput(hostView, InputMethodManager.SHOW_IMPLICIT)
                }
            }
        }
    }
    LaunchedEffect(hideImeAfterEntryNonce) {
        if (hideImeAfterEntryNonce > 0) {
            withFrameNanos { }
            keyboard?.hide()
        }
    }
    LaunchedEffect(focusFieldEntryNonce) {
        if (focusFieldEntryNonce > 0 && folderTitle == null && isTvDevice) {
            fieldState = TvTextFieldPolicy.onFocusLost(fieldState)
            keyboard?.hide()
            if (searchInputFocus.requestFocusWhenAttached(hostView)) {
                keyboard?.hide()
            }
            // Marking it handled changes this effect's key and cancels it, so it must come last.
            onFocusFieldEntryHandled(focusFieldEntryNonce)
        }
    }
    DisposableEffect(contentFocusMemory, folderTitle) {
        val memory = contentFocusMemory
        if (memory != null) {
            val entry: () -> Boolean = {
                if (folderTitle == null) {
                    fieldState = TvTextFieldPolicy.onFocusLost(fieldState)
                    keyboard?.hide()
                    if (searchInputFocus.isAttached) {
                        val focused = searchInputFocus.requestFocusSafe()
                        if (focused) hideImeAfterEntryNonce += 1
                        focused
                    } else {
                        pendingSidebarEntryNonce += 1
                        false
                    }
                } else if (firstResultFocus.isAttached) {
                    firstResultFocus.requestFocusSafe()
                } else {
                    pendingSidebarEntryNonce += 1
                    false
                }
            }
            memory.fallbackEntry = entry
            onDispose {
                if (memory.fallbackEntry === entry) {
                    memory.fallbackEntry = null
                }
            }
        } else {
            onDispose {}
        }
    }
    LaunchedEffect(pendingSidebarEntryNonce) {
        if (pendingSidebarEntryNonce == 0) return@LaunchedEffect
        if (folderTitle == null) {
            fieldState = TvTextFieldPolicy.onFocusLost(fieldState)
            keyboard?.hide()
            if (searchInputFocus.requestFocusWhenAttached(hostView)) {
                keyboard?.hide()
            }
        } else {
            firstResultFocus.requestFocusWhenAttached(hostView)
        }
    }
    val pendingRestore = screenMemory?.searchPendingRestore
    val restoreNonce = screenMemory?.searchRestoreNonce ?: 0
    val resolvedRestoreIndex = if (pendingRestore != null && shownResults.isNotEmpty()) {
        val exact = shownResults.indexOfFirst { "${it.origin}_${it.type}_${it.id}" == pendingRestore.itemKey }
        if (exact >= 0) exact else pendingRestore.itemIndex.coerceIn(0, shownResults.lastIndex)
    } else -1
    val restoreRequester = remember { FocusRequester() }

    LaunchedEffect(restoreNonce, pendingRestore, results.size) {
        if (isTv && pendingRestore != null) {
            withFrameNanos { }
            if (resolvedRestoreIndex >= 0) {
                val alreadyVisible = gridState.layoutInfo.visibleItemsInfo.any { it.index == resolvedRestoreIndex }
                if (!alreadyVisible) {
                    gridState.scrollToItem(resolvedRestoreIndex)
                    withFrameNanos { }
                }
                val ok = runCatching { restoreRequester.requestFocus(); true }.getOrDefault(false)
                if (!ok) {
                    withFrameNanos { }
                    runCatching { restoreRequester.requestFocus() }
                }
            } else {
                searchInputFocus.requestFocusSafe()
            }
            screenMemory?.clearSearchRestore()
        }
    }
    var hasSeenInitialResults by remember { mutableStateOf(false) }
    LaunchedEffect(results) {
        if (!hasSeenInitialResults) {
            hasSeenInitialResults = true
            return@LaunchedEffect
        }
        if (!isGridFocused && pendingRestore == null && folderTitle == null && results.isNotEmpty()) {
            if (gridState.firstVisibleItemIndex != 0 || gridState.firstVisibleItemScrollOffset != 0) {
                gridState.scrollToItem(0)
            }
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                start = if (isTv) 22.dp else 14.dp,
                end = if (isTv) 28.dp else 14.dp,
                top = if (isTv) 12.dp else if (isCompact) 14.dp else 18.dp,
                bottom = if (isTv) 18.dp else 0.dp
            )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = folderTitle ?: personTitle ?: qString(R.string.search_everywhere_title),
                color = LumaTextPrimary,
                fontSize = if (isTv) 22.sp else 22.sp,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold
            )
            if (isSearching && results.isNotEmpty()) {
                CircularProgressIndicator(
                    color = palette.focusRing,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(Modifier.height(if (isTv) 8.dp else 14.dp))

        if (folderTitle == null) {
            Surface(
                color = Color.White.copy(alpha = 0.035f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(if (isTv) 8.dp else 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = fieldValue,
                        onValueChange = { updated ->
                            fieldValue = updated
                            if (updated.text != query) onQueryChange(updated.text)
                        },
                        readOnly = TvTextFieldPolicy.isReadOnly(isTvDevice, fieldState),
                        placeholder = { Text(qString(R.string.search_placeholder), color = LumaTextSecondary, maxLines = 1) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = palette.focusRing) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            keyboard?.hide()
                            fieldState = TvTextFieldPolicy.onSubmit(fieldState)
                            onSearchSubmit()
                        }),
                        shape = RoundedCornerShape(999.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = palette.glassElevated,
                            unfocusedContainerColor = palette.glassSurface,
                            focusedBorderColor = palette.focusRing,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.08f),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        ),
                        modifier = Modifier.weight(1f)
                            .safeFocusRequester(searchInputFocus)
                            .pointerInput(isTvDevice) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                                        if (isTvDevice && ev.changes.any { it.changedToDownIgnoreConsumed() }) {
                                            if (isFieldFocused) {
                                                // Field already has focus: enter editing & show keyboard immediately.
                                                fieldState = TvTextFieldPolicy.onPointerActivate(fieldState)
                                            } else {
                                                // Focus first, then start editing only after focus has arrived
                                                // so onFocusChanged(false) during recomposition never wipes isEditing.
                                                ev.changes.forEach { it.consume() }
                                                pendingPointerEdit = true
                                                if (!hostView.hasFocus()) hostView.requestFocus()
                                                searchInputFocus.requestFocusSafe()
                                            }
                                        }
                                    }
                                }
                            }
                            .onFocusChanged { state ->
                                val wasFocused = isFieldFocused
                                isFieldFocused = state.hasFocus
                                if (state.hasFocus && pendingPointerEdit) {
                                    pendingPointerEdit = false
                                    fieldState = TvTextFieldPolicy.onPointerActivate(fieldState)
                                } else if (wasFocused && !state.hasFocus) {
                                    pendingPointerEdit = false
                                    fieldState = TvTextFieldPolicy.onFocusLost(fieldState)
                                }
                            }
                            .onPreInterceptKeyBeforeSoftKeyboard { event ->
                                if (isTvDevice && (event.key == Key.Back || event.key == Key.Escape)) {
                                    val (next, consumed) = TvTextFieldPolicy.onBackKeyEvent(
                                        state = fieldState,
                                        isKeyDown = event.type == KeyEventType.KeyDown,
                                        isKeyUp = event.type == KeyEventType.KeyUp
                                    )
                                    if (consumed) {
                                        fieldState = next
                                        if (event.type == KeyEventType.KeyDown) {
                                            keyboard?.hide()
                                            searchInputFocus.requestFocusSafe()
                                        }
                                        return@onPreInterceptKeyBeforeSoftKeyboard true
                                    }
                                }
                                false
                            }
                            .onPreviewKeyEvent { event ->
                                when {
                                    isTvDevice && onExitToSidebar != null && event.key == towardSidebar &&
                                        (!fieldState.isEditing || fieldValue.selection == TextRange.Zero) -> {
                                        if (event.type == KeyEventType.KeyDown) {
                                            keyboard?.hide()
                                            fieldState = TvTextFieldPolicy.onFocusLost(fieldState)
                                            onExitToSidebar()
                                        }
                                        true
                                    }
                                    event.key == Key.DirectionDown && (showTypeFilter || results.isNotEmpty() || retryButtonFocus.isAttached) -> {
                                        if (event.type == KeyEventType.KeyDown) {
                                            val target = when {
                                                showTypeFilter -> filterFocus.getValue(typeFilter)
                                                results.isNotEmpty() -> firstResultFocus
                                                else -> retryButtonFocus
                                            }
                                            if (target.isAttached) {
                                                keyboard?.hide()
                                                fieldState = TvTextFieldPolicy.onSubmit(fieldState)
                                                target.requestFocusSafe()
                                                true
                                            } else false
                                        } else true
                                    }
                                    isTvDevice &&
                                        (event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter) -> {
                                        val (next, consumed) = TvTextFieldPolicy.onActivateKeyEvent(
                                            state = fieldState,
                                            isDirectionCenter = event.key == Key.DirectionCenter,
                                            isEnter = event.key == Key.Enter || event.key == Key.NumPadEnter,
                                            isKeyDown = event.type == KeyEventType.KeyDown,
                                            isKeyUp = event.type == KeyEventType.KeyUp
                                        )
                                        fieldState = next
                                        consumed
                                    }
                                    isTvDevice && (event.key == Key.Back || event.key == Key.Escape) -> {
                                        val (next, consumed) = TvTextFieldPolicy.onBackKeyEvent(
                                            state = fieldState,
                                            isKeyDown = event.type == KeyEventType.KeyDown,
                                            isKeyUp = event.type == KeyEventType.KeyUp
                                        )
                                        if (consumed) {
                                            fieldState = next
                                            if (event.type == KeyEventType.KeyDown) {
                                                keyboard?.hide()
                                                searchInputFocus.requestFocusSafe()
                                            }
                                            true
                                        } else false
                                    }
                                    else -> false
                                }
                            }
                    )
                    Spacer(Modifier.width(8.dp))
                    val voiceContext = androidx.compose.ui.platform.LocalContext.current
                    val voicePrompt = qString(R.string.search_voice_prompt)
                    val voiceUnavailable = qString(R.string.search_voice_unavailable)
                    var voiceFocused by remember { mutableStateOf(false) }
                    val voiceLauncher = rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.StartActivityForResult()
                    ) { result ->
                        if (result.resultCode == Activity.RESULT_OK) {
                            val spoken = result.data
                                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                                ?.firstOrNull()
                                ?.trim()
                            if (!spoken.isNullOrBlank()) {
                                fieldValue = TextFieldValue(spoken, TextRange(spoken.length))
                                onQueryChange(spoken)
                                onSearchSubmit()
                            }
                        }
                    }
                    Surface(
                        color = if (voiceFocused) palette.accent else palette.glassSurface,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(
                            if (voiceFocused) 2.dp else 1.dp,
                            if (voiceFocused) Color.White else Color.White.copy(alpha = 0.16f)
                        ),
                        modifier = Modifier.heightIn(min = 48.dp).tvClickable(
                            onFocusChangedState = { voiceFocused = it },
                            onClick = {
                                keyboard?.hide()
                                fieldState = TvTextFieldPolicy.onSubmit(fieldState)
                                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    putExtra(RecognizerIntent.EXTRA_PROMPT, voicePrompt)
                                }
                                runCatching { voiceLauncher.launch(intent) }
                                    .onFailure {
                                        Toast.makeText(voiceContext, voiceUnavailable, Toast.LENGTH_SHORT).show()
                                    }
                            }
                        )
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Mic,
                                contentDescription = qString(R.string.search_voice_cd),
                                tint = if (voiceFocused) palette.onAccent else Color.White
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(999.dp),
                        border = if (submitFocused) BorderStroke(2.dp, palette.accent) else null,
                        modifier = Modifier.heightIn(min = 48.dp).tvClickable(
                            onFocusChangedState = { submitFocused = it },
                            onClick = {
                                keyboard?.hide()
                                fieldState = TvTextFieldPolicy.onSubmit(fieldState)
                                onSearchSubmit()
                            }
                        )
                    ) {
                        Text(
                            qString(R.string.search_button),
                            color = Color.Black,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp)
                        )
                    }
                }
            }

        }

        Spacer(Modifier.height(if (isTv) 10.dp else 18.dp))

        if (showTypeFilter) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .padding(bottom = if (isTv) 10.dp else 14.dp)
                    .onPreviewKeyEvent { event ->
                        if (event.key == Key.DirectionDown && firstResultFocus.isAttached) {
                            if (event.type == KeyEventType.KeyDown) firstResultFocus.requestFocusSafe()
                            true
                        } else false
                    }
            ) {
                SearchTypeFilter.entries.forEach { option ->
                    SelectablePillOption(
                        label = qString(
                            when (option) {
                                SearchTypeFilter.ALL -> R.string.discover_filter_all
                                SearchTypeFilter.MOVIES -> R.string.discover_type_movies
                                SearchTypeFilter.SERIES -> R.string.discover_type_series
                            }
                        ),
                        selected = option == typeFilter,
                        modifier = Modifier.safeFocusRequester(filterFocus.getValue(option)),
                        onClick = {
                            if (option != typeFilter) {
                                screenMemory?.searchTypeFilter = option
                                localTypeFilter = option
                                gridState.requestScrollToItem(0)
                            }
                        }
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .onFocusChanged {
                    isGridFocused = it.hasFocus
                    onGridFocusChanged(it.hasFocus)
                }
        ) {
            val trimmedQuery = query.trim()
            val finishedForCurrentQuery = folderTitle != null ||
                !personTitle.isNullOrBlank() ||
                (trimmedQuery.isNotEmpty() && completedQuery == trimmedQuery)
            when {
                shownResults.isNotEmpty() -> {
                    val baseWidth = QuernHomeSpacing.posterWidth(cardSize, layout, screenWidthDp)
                    val gridMinSize = if (cardShape == CardShapePreset.LANDSCAPE) {
                        (baseWidth * 1.45f).toInt().dp
                    } else baseWidth.dp
                    val fallbackPosterIndex = remember(shownResults) {
                        PosterArtworkResolver.buildTrustworthyPosterIndex(shownResults)
                    }
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(minSize = gridMinSize),
                        contentPadding = PaddingValues(bottom = if (isTv) 44.dp else navBarBottom + 104.dp),
                        horizontalArrangement = Arrangement.spacedBy(QuernHomeSpacing.cardHorizontalGap(layout)),
                        verticalArrangement = Arrangement.spacedBy(if (isCompact) 14.dp else 18.dp)
                    ) {
                        itemsIndexed(shownResults, key = { _, it -> "${it.origin}_${it.type}_${it.id}" }) { index, item ->
                            val itemKey = "${item.origin}_${item.type}_${item.id}"
                            val fallbackPosterUrl = PosterArtworkResolver.findFallbackPosterUrl(
                                item = item,
                                posterIndex = fallbackPosterIndex,
                                excludeUrl = item.posterUrl
                            )
                            LumaPosterCard(
                                item = item,
                                cardSize = cardSize,
                                cardShape = cardShape,
                                cardCorner = cardCorner,
                                showPosterLabels = showPosterLabels,
                                fillGridWidth = false,
                                isWatched = WatchedPolicy.isMovieWatched(item, watchedMovieIds),
                                fallbackPosterUrl = fallbackPosterUrl,
                                onLongClick = if (onItemLongClick != null && !item.id.startsWith("folder_")) {
                                    { onItemLongClick(item) }
                                } else null,
                                onClick = {
                                    screenMemory?.recordSearchTarget(itemKey, index)
                                    onItemClick(item)
                                },
                                onFocused = {
                                    screenMemory?.recordSearchTarget(itemKey, index)
                                },
                                modifier = Modifier
                                    .then(if (index == 0) Modifier.safeFocusRequester(firstResultFocus) else Modifier)
                                    .then(if (index == resolvedRestoreIndex) Modifier.focusRequester(restoreRequester) else Modifier)
                            )
                        }
                    }
                }
                isSearching -> {
                    CircularProgressIndicator(
                        color = palette.focusRing,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                searchError && finishedForCurrentQuery -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp)
                    ) {
                        Text(
                            text = qString(R.string.search_connection_error),
                            color = LumaTextSecondary
                        )
                        Surface(
                            color = if (retryFocused) palette.accent else palette.glassSurface,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(
                                if (retryFocused) 2.5.dp else 1.dp,
                                if (retryFocused) palette.focusRing else palette.border
                            ),
                            modifier = Modifier
                                .safeFocusRequester(retryButtonFocus)
                                .then(if (isCompact) Modifier.heightIn(min = 48.dp) else Modifier)
                                .tvClickable(
                                    onFocusChangedState = { retryFocused = it },
                                    onClick = onRetrySearch
                                )
                        ) {
                            Text(
                                text = qString(R.string.discover_retry),
                                color = if (retryFocused) palette.onAccent else LumaTextPrimary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
                finishedForCurrentQuery || results.isNotEmpty() -> {
                    Text(
                        text = qString(R.string.search_no_results, folderTitle ?: personTitle ?: trimmedQuery),
                        color = LumaTextSecondary,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                else -> {
                    Text(
                        text = qString(R.string.search_prompt),
                        color = LumaTextSecondary,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }
        }
    }
}
