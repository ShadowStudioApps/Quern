package com.quern.app.ui.screens

import com.quern.app.ui.components.dialogSoundKeys
import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed as lazyItemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.quern.app.R
import com.quern.app.data.DiscoverCatalogEntry
import com.quern.app.data.DiscoverPageState
import com.quern.app.data.DiscoverLanguage
import com.quern.app.data.DiscoverPagingController
import com.quern.app.data.DiscoverYear
import com.quern.app.ui.theme.LocalQuernResources
import com.quern.app.data.DiscoverPolicy
import com.quern.app.data.DiscoverSelection
import com.quern.app.data.WatchedPolicy
import com.quern.app.domain.model.CardCornerPreset
import com.quern.app.domain.model.CardShapePreset
import com.quern.app.domain.model.CardSizePreset
import com.quern.app.domain.model.MediaItem
import com.quern.app.ui.DialogFocusReturnEffect
import com.quern.app.ui.ScreenMemory
import com.quern.app.ui.components.LocalContentFocusMemory
import com.quern.app.ui.components.LocalQuernLayout
import com.quern.app.ui.components.LumaPosterCard
import com.quern.app.ui.components.QuernHomeSpacing
import com.quern.app.ui.components.QuernLayoutClass
import com.quern.app.ui.components.SafeFocusRequester
import com.quern.app.ui.components.safeFocusRequester
import com.quern.app.ui.components.tvClickable
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LocalQuernScaledDensity
import com.quern.app.ui.theme.LumaTextPrimary
import com.quern.app.ui.theme.LumaTextSecondary
import com.quern.app.ui.theme.qString
import kotlinx.coroutines.flow.distinctUntilChanged

private data class DiscoverPickerOption(
    val value: String?,
    val label: String
)

private data class DiscoverPickerRequest(
    val title: String,
    val options: List<DiscoverPickerOption>,
    val selectedValue: String?,
    val openerFocus: FocusRequester?,
    val onSelect: (String?) -> Unit
)

@Composable
fun DiscoverScreen(
    catalogsByType: Map<String, List<DiscoverCatalogEntry>>,
    selection: DiscoverSelection?,
    pageState: DiscoverPageState,
    isTv: Boolean,
    cardSize: CardSizePreset = CardSizePreset.STANDARD,
    showPosterLabels: Boolean = true,
    cardShape: CardShapePreset = CardShapePreset.PORTRAIT,
    cardCorner: CardCornerPreset = CardCornerPreset.ROUNDED,
    watchedMovieIds: Set<String> = emptySet(),
    screenMemory: ScreenMemory? = null,
    onOpened: () -> Unit,
    onSelectType: (String) -> Unit,
    onSelectAddon: (String?) -> Unit,
    onSelectGenre: (String?) -> Unit,
    onSelectLanguage: (String?) -> Unit,
    onSelectYear: (String?) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onBackToHome: () -> Unit = {},
    onOpenAddonsSettings: () -> Unit,
    onItemClick: (MediaItem) -> Unit,
    onItemLongClick: ((MediaItem) -> Unit)? = null
) {
    val palette = LocalQuernPalette.current
    val layout = LocalQuernLayout.current
    val isCompact = layout == QuernLayoutClass.COMPACT
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val hostView = LocalView.current
    val inputModeManager = LocalInputModeManager.current
    val shouldRestoreFocus = isTv || (layout != QuernLayoutClass.COMPACT && inputModeManager.inputMode == InputMode.Keyboard)
    val contentFocusMemory = LocalContentFocusMemory.current
    val navBarBottom = if (isTv) 0.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listBottomPadding = if (isTv) 44.dp else navBarBottom + 104.dp

    val gridState = screenMemory?.discoverGridState ?: rememberLazyGridState()
    val restoreRequester = remember { FocusRequester() }
    val pendingRestore = screenMemory?.discoverPendingRestore
    val restoreNonce = screenMemory?.discoverRestoreNonce ?: 0

    // Safe focus requesters for filters & first grid/action target
    val filterRequesters = remember { mutableMapOf<String, SafeFocusRequester>() }
    fun requesterForFilter(key: String): SafeFocusRequester =
        filterRequesters.getOrPut(key) { SafeFocusRequester() }

    val gridEntryFocus = remember { SafeFocusRequester() }
    val emptyActionFocus = remember { SafeFocusRequester() }
    var activePicker by remember { mutableStateOf<DiscoverPickerRequest?>(null) }
    var lastPickerOpener by remember { mutableStateOf<FocusRequester?>(null) }
    var backDownConsumed by remember { mutableStateOf(false) }
    var retryFocusPending by remember { mutableStateOf(false) }
    var pendingChipFocusKey by remember { mutableStateOf<String?>(null) }
    var focusedFilterKey by remember { mutableStateOf<String?>(null) }
    var firstPosterFocused by remember { mutableStateOf(false) }
    var emptyActionFocused by remember { mutableStateOf(false) }
    val windowInfo = LocalWindowInfo.current

    LaunchedEffect(Unit) {
        onOpened()
    }

    // Re-reconcile selection & reload if addons change while Discover is open
    LaunchedEffect(catalogsByType) {
        if (catalogsByType.isNotEmpty() || selection != null) {
            onOpened()
        }
    }

    val typeKeys = remember(catalogsByType) { catalogsByType.keys.toList() }
    val activeTypeKey = selection?.typeKey ?: typeKeys.firstOrNull()
    val addonOptions = remember(catalogsByType, activeTypeKey) {
        if (activeTypeKey != null) DiscoverPolicy.availableAddonsForType(catalogsByType, activeTypeKey) else emptyList()
    }
    val genreOptions = remember(catalogsByType, activeTypeKey, selection?.selectedAddonKey, selection?.selectedLanguage) {
        if (activeTypeKey != null) {
            DiscoverPolicy.availableGenresForChoice(
                catalogsByType = catalogsByType,
                typeKey = activeTypeKey,
                selectedAddonKey = selection?.selectedAddonKey,
                selectedLanguage = selection?.selectedLanguage
            )
        } else emptyList()
    }
    val locale = (LocalQuernResources.current?.configuration ?: LocalConfiguration.current).locales[0]
    val currentYear = remember { DiscoverPagingController.defaultTodayYmdAndYear().second }
    val languageOptions = remember(catalogsByType, activeTypeKey, selection?.selectedAddonKey, locale) {
        if (activeTypeKey != null) {
            DiscoverPolicy.availableLanguagesForChoice(catalogsByType, activeTypeKey, selection?.selectedAddonKey, locale.language)
        } else emptyList()
    }

    // Register ContentFocusMemory.fallbackEntry so RIGHT (LEFT in RTL) from sidebar always lands
    // on the selected Type pill (or the empty-state button when no catalogs exist).
    DisposableEffect(contentFocusMemory, activeTypeKey, catalogsByType.isEmpty()) {
        val memory = contentFocusMemory
        if (memory != null) {
            val entry: () -> Boolean = {
                if (catalogsByType.isEmpty()) {
                    emptyActionFocus.requestFocusSafe()
                } else if (activeTypeKey != null) {
                    requesterForFilter("type_$activeTypeKey").requestFocusSafe()
                } else {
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

    // Scroll grid back to top when the user switches filter choice
    var lastScrollSelection by remember { mutableStateOf(selection) }
    LaunchedEffect(selection) {
        if (selection != null && lastScrollSelection != null && selection != lastScrollSelection) {
            gridState.scrollToItem(0)
        }
        lastScrollSelection = selection
    }

    // Restore focus to the exact poster card on BACK from Details / Player
    val resolvedRestoreIdx = if (pendingRestore != null && pageState.items.isNotEmpty()) {
        val exact = pageState.items.indexOfFirst { DiscoverPolicy.itemDedupKey(it) == pendingRestore.itemKey }
        if (exact >= 0) exact else pendingRestore.itemIndex.coerceIn(0, pageState.items.lastIndex)
    } else -1

    LaunchedEffect(restoreNonce, pendingRestore, pageState.items.size) {
        val pending = pendingRestore ?: return@LaunchedEffect
        if (!isTv) {
            screenMemory.clearDiscoverRestore()
            return@LaunchedEffect
        }
        withFrameNanos { }
        if (resolvedRestoreIdx >= 0) {
            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == resolvedRestoreIdx }) {
                gridState.scrollToItem(resolvedRestoreIdx)
                withFrameNanos { }
            }
            val ok = runCatching { restoreRequester.requestFocus(); true }.getOrDefault(false)
            if (!ok) {
                withFrameNanos { }
                runCatching { restoreRequester.requestFocus() }
            }
        } else if (activeTypeKey != null) {
            requesterForFilter("type_$activeTypeKey").requestFocusWhenAttached(hostView)
        }
        screenMemory.clearDiscoverRestore()
    }

    DialogFocusReturnEffect(
        isOpen = activePicker != null,
        isTv = shouldRestoreFocus,
        openerFocus = lastPickerOpener
    )

    // When a picker opened from an empty-state card ("Choose language" / "Change genre") commits
    // a choice, the card unmounts while the Dialog window is closing. Wait for the main window to
    // regain focus and verify that the target filter chip actually received focus (retrying across
    // Dialog teardown frames so focus never drops to the sidebar).
    LaunchedEffect(pendingChipFocusKey, activePicker == null, windowInfo.isWindowFocused) {
        val targetKey = pendingChipFocusKey ?: return@LaunchedEffect
        if (!shouldRestoreFocus || activePicker != null || !windowInfo.isWindowFocused) return@LaunchedEffect
        val target = requesterForFilter(targetKey)
        withFrameNanos { }
        val landed = target.requestFocusWhenAttached(
            hostView = hostView,
            timeoutMs = 1_000L,
            isFocusedNow = { focusedFilterKey == targetKey }
        )
        if (!landed && pendingChipFocusKey == targetKey) {
            kotlinx.coroutines.delay(80L)
            target.requestFocusWhenAttached(
                hostView = hostView,
                timeoutMs = 500L,
                isFocusedNow = { focusedFilterKey == targetKey }
            )
        }
        if (pendingChipFocusKey == targetKey) {
            pendingChipFocusKey = null
        }
    }

    // After pressing Retry on the error card, land focus on the first poster once titles load
    // or back on Retry if loading fails again — unless the user moved focus during loading.
    LaunchedEffect(
        retryFocusPending,
        pageState.isLoadingFirstPage,
        pageState.items.isEmpty(),
        pageState.firstPageError
    ) {
        if (!retryFocusPending || !shouldRestoreFocus) return@LaunchedEffect
        if (pageState.isLoadingFirstPage && pageState.items.isEmpty()) return@LaunchedEffect
        retryFocusPending = false
        when {
            pageState.items.isNotEmpty() -> {
                gridEntryFocus.requestFocusWhenAttached(
                    hostView = hostView,
                    isFocusedNow = { firstPosterFocused }
                )
            }
            pageState.firstPageError -> {
                emptyActionFocus.requestFocusWhenAttached(
                    hostView = hostView,
                    isFocusedNow = { emptyActionFocused }
                )
            }
        }
    }

    val baseWidth = QuernHomeSpacing.posterWidth(cardSize, layout, screenWidthDp)
    val gridMinSize = if (cardShape == CardShapePreset.LANDSCAPE) {
        (baseWidth * 1.45f).toInt().dp
    } else baseWidth.dp
    val estimatedColumns = ((screenWidthDp - if (isTv) 210 else 28) / gridMinSize.value).toInt().coerceAtLeast(2)

    // Load next batch/page when the viewer is about two rows from the end (never loops on error)
    LaunchedEffect(
        gridState,
        pageState.items.size,
        pageState.canLoadMore,
        pageState.isLoadingNextPage,
        pageState.isLoadingFirstPage,
        pageState.nextPageError
    ) {
        if (!pageState.canLoadMore || pageState.isLoadingNextPage || pageState.isLoadingFirstPage || pageState.nextPageError) {
            return@LaunchedEffect
        }
        snapshotFlow {
            val info = gridState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            lastVisible to info.totalItemsCount
        }
            .distinctUntilChanged()
            .collect { (lastVisible, totalCount) ->
                if (totalCount > 0 && lastVisible >= totalCount - (estimatedColumns * 2) - 1) {
                    onLoadMore()
                }
            }
    }

    val lastFilterSafeRequester: () -> SafeFocusRequester? = {
        val savedKey = screenMemory?.discoverLastFocusedFilterKey
        val preferred = savedKey?.let { filterRequesters[it] }?.takeIf { it.isAttached }
        preferred ?: activeTypeKey?.let { requesterForFilter("type_$it") }?.takeIf { it.isAttached }
    }

    val lastFilterRequester: () -> FocusRequester = {
        lastFilterSafeRequester()?.destination() ?: FocusRequester.Default
    }

    val downTargetFromFilters: () -> FocusRequester = {
        val gridTarget = gridEntryFocus.destination()
        if (gridTarget != FocusRequester.Default) gridTarget else emptyActionFocus.destination()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { keyEvent ->
                val code = keyEvent.nativeKeyEvent.keyCode
                if ((retryFocusPending || pendingChipFocusKey != null) &&
                    keyEvent.type == KeyEventType.KeyDown &&
                    (code == KeyEvent.KEYCODE_DPAD_UP ||
                        code == KeyEvent.KEYCODE_DPAD_DOWN ||
                        code == KeyEvent.KEYCODE_DPAD_LEFT ||
                        code == KeyEvent.KEYCODE_DPAD_RIGHT)
                ) {
                    retryFocusPending = false
                    pendingChipFocusKey = null
                }
                if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
                    if (activePicker != null) return@onPreviewKeyEvent false
                    when (keyEvent.type) {
                        KeyEventType.KeyDown -> {
                            if (keyEvent.nativeKeyEvent.repeatCount == 0) {
                                backDownConsumed = true
                            }
                            true
                        }
                        KeyEventType.KeyUp -> {
                            if (backDownConsumed) {
                                backDownConsumed = false
                                onBackToHome()
                                true
                            } else false
                        }
                        else -> false
                    }
                } else false
            }
            .padding(
                start = if (isTv) 22.dp else 14.dp,
                end = if (isTv) 28.dp else 14.dp,
                top = if (isCompact) 14.dp else 18.dp,
                bottom = if (isTv) 18.dp else 0.dp
            )
    ) {
        Text(
            text = qString(R.string.discover_title),
            color = LumaTextPrimary,
            fontSize = if (isTv) 26.sp else 22.sp,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold
        )

        Spacer(Modifier.height(10.dp))

        if (catalogsByType.isEmpty()) {
            DiscoverEmptyCard(
                title = qString(R.string.discover_no_catalogs_title),
                subtitle = qString(R.string.discover_no_catalogs_body),
                actionLabel = qString(R.string.discover_open_addons),
                isCompact = isCompact,
                actionFocus = emptyActionFocus,
                onAction = onOpenAddonsSettings
            )
            return@Column
        }

        // Single simpler filter row:
        // 1. Movies / Series / Anime pills -> 2. Addons: All -> 3. Genre: All -> 4. Language -> 5. Year
        // Fits on TV without scrolling for normal addon names; COMPACT scrolls horizontally.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (isCompact) Modifier.horizontalScroll(rememberScrollState()) else Modifier),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 1. Type pills (Movies, Series, Anime)
            typeKeys.forEach { typeKey ->
                val filterKey = "type_$typeKey"
                val safeReq = requesterForFilter(filterKey)
                val selected = typeKey == activeTypeKey
                DiscoverTypePill(
                    label = discoverTypeLabel(typeKey),
                    selected = selected,
                    isCompact = isCompact,
                    modifier = Modifier
                        .safeFocusRequester(safeReq)
                        .focusProperties { down = downTargetFromFilters() },
                    onFocused = {
                        focusedFilterKey = filterKey
                        screenMemory?.discoverLastFocusedFilterKey = filterKey
                    },
                    onClick = { onSelectType(typeKey) }
                )
            }

            if (selection != null) {
                val chipWidth = if (isCompact) Modifier else Modifier.weight(1f, fill = false)

                // 2. Addons: All picker chip
                val addonsKey = "filter_addons"
                val addonsReq = requesterForFilter(addonsKey)
                val addonsTitle = qString(R.string.discover_filter_addons)
                val allLabel = qString(R.string.discover_filter_all)
                val selectedAddonLabel = selection.selectedAddonKey?.let { key ->
                    addonOptions.firstOrNull { it.addonKey == key }?.displayName
                } ?: allLabel
                DiscoverFilterChip(
                    label = "$addonsTitle: $selectedAddonLabel",
                    isCompact = isCompact,
                    modifier = chipWidth
                        .safeFocusRequester(addonsReq)
                        .focusProperties { down = downTargetFromFilters() },
                    onFocused = {
                        focusedFilterKey = addonsKey
                        screenMemory?.discoverLastFocusedFilterKey = addonsKey
                    },
                    onClick = {
                        lastPickerOpener = addonsReq.requester
                        val opts = buildList {
                            add(DiscoverPickerOption(null, allLabel))
                            addonOptions.forEach { add(DiscoverPickerOption(it.addonKey, it.displayName)) }
                        }
                        activePicker = DiscoverPickerRequest(
                            title = addonsTitle,
                            options = opts,
                            selectedValue = selection.selectedAddonKey,
                            openerFocus = addonsReq.requester,
                            onSelect = { chosen -> onSelectAddon(chosen) }
                        )
                    }
                )

                // 3. Genre: All picker chip (hidden when no genres exist)
                if (genreOptions.isNotEmpty()) {
                    val genreKey = "filter_genre"
                    val genreReq = requesterForFilter(genreKey)
                    val genreTitle = qString(R.string.discover_filter_genre)
                    val genreDisplay = selection.selectedGenre ?: allLabel
                    DiscoverFilterChip(
                        label = "$genreTitle: $genreDisplay",
                        isCompact = isCompact,
                        modifier = chipWidth
                            .safeFocusRequester(genreReq)
                            .focusProperties { down = downTargetFromFilters() },
                        onFocused = {
                            focusedFilterKey = genreKey
                            screenMemory?.discoverLastFocusedFilterKey = genreKey
                        },
                        onClick = {
                            lastPickerOpener = genreReq.requester
                            val opts = buildList {
                                add(DiscoverPickerOption(null, allLabel))
                                genreOptions.forEach { add(DiscoverPickerOption(it, it)) }
                            }
                            activePicker = DiscoverPickerRequest(
                                title = genreTitle,
                                options = opts,
                                selectedValue = selection.selectedGenre,
                                openerFocus = genreReq.requester,
                                onSelect = { chosen -> onSelectGenre(chosen) }
                            )
                        }
                    )
                }

                // 4. Language chip
                if (languageOptions.isNotEmpty()) {
                    val langKey = "filter_language"
                    val langReq = requesterForFilter(langKey)
                    val langTitle = qString(R.string.discover_filter_language)
                    val langDisplay = selection.selectedLanguage?.let { DiscoverLanguage.label(it, locale) } ?: allLabel
                    DiscoverFilterChip(
                        label = "$langTitle: $langDisplay",
                        isCompact = isCompact,
                        modifier = chipWidth
                            .safeFocusRequester(langReq)
                            .focusProperties { down = downTargetFromFilters() },
                        onFocused = {
                            focusedFilterKey = langKey
                            screenMemory?.discoverLastFocusedFilterKey = langKey
                        },
                        onClick = {
                            lastPickerOpener = langReq.requester
                            val opts = buildList {
                                add(DiscoverPickerOption(null, allLabel))
                                languageOptions.forEach { add(DiscoverPickerOption(it, DiscoverLanguage.label(it, locale))) }
                            }
                            activePicker = DiscoverPickerRequest(
                                title = langTitle,
                                options = opts,
                                selectedValue = selection.selectedLanguage,
                                openerFocus = langReq.requester,
                                onSelect = { chosen -> onSelectLanguage(chosen) }
                            )
                        }
                    )
                }
                // 5. Year chip
                val yearKey = "filter_year"
                val yearReq = requesterForFilter(yearKey)
                val yearTitle = qString(R.string.discover_filter_year)
                val beforeLabel = qString(R.string.discover_year_before, DiscoverYear.OLDEST_DECADE)
                val yearLabel: (String) -> String = { key -> DiscoverYear.label(key) { beforeLabel } }
                DiscoverFilterChip(
                    label = "$yearTitle: ${selection.selectedYear?.let(yearLabel) ?: allLabel}",
                    isCompact = isCompact,
                    modifier = chipWidth
                        .safeFocusRequester(yearReq)
                        .focusProperties { down = downTargetFromFilters() },
                    onFocused = {
                        focusedFilterKey = yearKey
                        screenMemory?.discoverLastFocusedFilterKey = yearKey
                    },
                    onClick = {
                        lastPickerOpener = yearReq.requester
                        val opts = buildList {
                            add(DiscoverPickerOption(null, allLabel))
                            DiscoverYear.options(currentYear).forEach { add(DiscoverPickerOption(it, yearLabel(it))) }
                        }
                        activePicker = DiscoverPickerRequest(
                            title = yearTitle,
                            options = opts,
                            selectedValue = selection.selectedYear,
                            openerFocus = yearReq.requester,
                            onSelect = { chosen -> onSelectYear(chosen) }
                        )
                    }
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        // Main content area: Loading skeleton / First-page error / No results / Combined poster grid
        when {
            pageState.isLoadingFirstPage && pageState.items.isEmpty() -> {
                DiscoverSkeletonGrid(
                    gridMinSize = gridMinSize,
                    cardShape = cardShape,
                    cardCorner = cardCorner,
                    isCompact = isCompact,
                    layout = layout,
                    bottomPadding = listBottomPadding
                )
            }
            pageState.firstPageError && pageState.items.isEmpty() -> {
                DiscoverEmptyCard(
                    title = qString(R.string.discover_load_failed_title),
                    subtitle = qString(R.string.discover_load_failed_body),
                    actionLabel = qString(R.string.discover_retry),
                    isCompact = isCompact,
                    actionFocus = emptyActionFocus,
                    upFocus = lastFilterRequester,
                    onActionFocusChanged = { emptyActionFocused = it },
                    onAction = {
                        if (shouldRestoreFocus) {
                            // Park focus on a mounted filter chip before the error card unmounts
                            // so focus never falls out to the sidebar while loading.
                            lastFilterSafeRequester()?.requestFocusSafe()
                            retryFocusPending = true
                        }
                        onRetry()
                    }
                )
            }
            pageState.items.isEmpty() -> {
                val allLabel = qString(R.string.discover_filter_all)
                val needsLanguage = DiscoverPolicy.needsLanguageToLoad(catalogsByType, selection) &&
                    languageOptions.isNotEmpty()
                if (needsLanguage && selection != null) {
                    val langPickerTitle = qString(R.string.discover_filter_language)
                    DiscoverEmptyCard(
                        title = qString(R.string.discover_choose_language_title),
                        subtitle = qString(R.string.discover_choose_language_body),
                        actionLabel = qString(R.string.discover_choose_language_action),
                        isCompact = isCompact,
                        actionFocus = emptyActionFocus,
                        upFocus = lastFilterRequester,
                        onAction = {
                            val opts = buildList {
                                add(DiscoverPickerOption(null, allLabel))
                                languageOptions.forEach { add(DiscoverPickerOption(it, DiscoverLanguage.label(it, locale))) }
                            }
                            lastPickerOpener = emptyActionFocus.requester
                            activePicker = DiscoverPickerRequest(
                                title = langPickerTitle,
                                options = opts,
                                selectedValue = selection.selectedLanguage,
                                openerFocus = emptyActionFocus.requester,
                                onSelect = { chosen ->
                                    if (chosen != selection.selectedLanguage) {
                                        val langChip = requesterForFilter("filter_language")
                                        val targetChip = if (langChip.isAttached) langChip else lastFilterSafeRequester()
                                        if (shouldRestoreFocus) targetChip?.requestFocusSafe()
                                        lastPickerOpener = targetChip?.requester ?: emptyActionFocus.requester
                                        focusedFilterKey = null
                                        pendingChipFocusKey = "filter_language"
                                        screenMemory?.discoverLastFocusedFilterKey = "filter_language"
                                    }
                                    onSelectLanguage(chosen)
                                }
                            )
                        }
                    )
                } else {
                    val hasGenreFilter = genreOptions.isNotEmpty()
                    val genrePickerTitle = qString(R.string.discover_filter_genre)
                    DiscoverEmptyCard(
                        title = qString(R.string.discover_no_results_title),
                        subtitle = if (hasGenreFilter) qString(R.string.discover_no_results_genre_hint) else qString(R.string.discover_no_results_body),
                        actionLabel = if (hasGenreFilter) qString(R.string.discover_change_genre) else null,
                        isCompact = isCompact,
                        actionFocus = emptyActionFocus,
                        upFocus = lastFilterRequester,
                        onAction = {
                            if (hasGenreFilter && selection != null) {
                                val opts = buildList {
                                    add(DiscoverPickerOption(null, allLabel))
                                    genreOptions.forEach { add(DiscoverPickerOption(it, it)) }
                                }
                                lastPickerOpener = emptyActionFocus.requester
                                activePicker = DiscoverPickerRequest(
                                    title = genrePickerTitle,
                                    options = opts,
                                    selectedValue = selection.selectedGenre,
                                    openerFocus = emptyActionFocus.requester,
                                    onSelect = { chosen ->
                                        if (chosen != selection.selectedGenre) {
                                            val genreChip = requesterForFilter("filter_genre")
                                            val targetChip = if (genreChip.isAttached) genreChip else lastFilterSafeRequester()
                                            if (shouldRestoreFocus) targetChip?.requestFocusSafe()
                                            lastPickerOpener = targetChip?.requester ?: emptyActionFocus.requester
                                            focusedFilterKey = null
                                            pendingChipFocusKey = "filter_genre"
                                            screenMemory?.discoverLastFocusedFilterKey = "filter_genre"
                                        }
                                        onSelectGenre(chosen)
                                    }
                                )
                            }
                        }
                    )
                }
            }
            else -> {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = gridMinSize),
                    contentPadding = PaddingValues(bottom = listBottomPadding),
                    horizontalArrangement = Arrangement.spacedBy(QuernHomeSpacing.cardHorizontalGap(layout)),
                    verticalArrangement = Arrangement.spacedBy(if (isCompact) 14.dp else 18.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(
                        items = pageState.items,
                        key = { _, item -> DiscoverPolicy.itemDedupKey(item) },
                        contentType = { _, _ -> "poster" }
                    ) { index, item ->
                        val itemKey = DiscoverPolicy.itemDedupKey(item)
                        val isFirstRow = index < estimatedColumns
                        var cardModifier: Modifier = Modifier
                        if (index == 0) {
                            cardModifier = cardModifier
                                .safeFocusRequester(gridEntryFocus)
                                .onFocusChanged { firstPosterFocused = it.isFocused }
                        }
                        if (index == resolvedRestoreIdx) {
                            cardModifier = cardModifier.focusRequester(restoreRequester)
                        }
                        if (isFirstRow) {
                            cardModifier = cardModifier.focusProperties { up = lastFilterRequester() }
                        }
                        LumaPosterCard(
                            item = item,
                            cardSize = cardSize,
                            cardShape = cardShape,
                            cardCorner = cardCorner,
                            showPosterLabels = showPosterLabels,
                            fillGridWidth = false,
                            isWatched = WatchedPolicy.isMovieWatched(item, watchedMovieIds),
                            onLongClick = onItemLongClick?.let { cb -> { cb(item) } },
                            onClick = {
                                screenMemory?.recordDiscoverTarget(itemKey, index)
                                onItemClick(item)
                            },
                            onFocused = {
                                screenMemory?.recordDiscoverTarget(itemKey, index)
                            },
                            modifier = cardModifier
                        )
                    }

                    if (pageState.isLoadingNextPage) {
                        item(
                            key = "discover_loading_more",
                            span = { GridItemSpan(maxLineSpan) },
                            contentType = "footer_loading"
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 18.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    color = palette.focusRing,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    } else if (pageState.nextPageError) {
                        item(
                            key = "discover_next_page_error",
                            span = { GridItemSpan(maxLineSpan) },
                            contentType = "footer_error"
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 14.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = qString(R.string.discover_next_page_failed),
                                    color = LumaTextSecondary,
                                    fontSize = 13.sp
                                )
                                Spacer(Modifier.width(12.dp))
                                DiscoverActionButton(
                                    label = qString(R.string.discover_retry),
                                    isCompact = isCompact,
                                    onClick = onRetry
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Filter picker: centered TV panel or COMPACT bottom sheet with scaled density
    val picker = activePicker
    if (picker != null) {
        DiscoverFilterPickerDialog(
            request = picker,
            isCompact = isCompact,
            onDismiss = { activePicker = null }
        )
    }
}

@Composable
private fun discoverTypeLabel(typeKey: String): String = when (typeKey.lowercase()) {
    DiscoverPolicy.TYPE_MOVIES -> qString(R.string.discover_type_movies)
    DiscoverPolicy.TYPE_SERIES -> qString(R.string.discover_type_series)
    DiscoverPolicy.TYPE_ANIME -> qString(R.string.discover_type_anime)
    else -> typeKey.replaceFirstChar { it.uppercase() }
}

@Composable
private fun DiscoverTypePill(
    label: String,
    selected: Boolean,
    isCompact: Boolean,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    val palette = LocalQuernPalette.current
    var focused by remember { mutableStateOf(false) }
    Surface(
        color = when {
            focused -> palette.accent
            selected -> Color.White
            else -> palette.glassSurface
        },
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(
            if (focused) 2.5.dp else 1.dp,
            if (focused) palette.focusRing else if (selected) Color.White else palette.border
        ),
        modifier = modifier
            .then(if (isCompact) Modifier.heightIn(min = 48.dp) else Modifier)
            .clip(RoundedCornerShape(999.dp))
            .onFocusChanged { state ->
                focused = state.isFocused
                if (state.isFocused) onFocused()
            }
            .tvClickable(onClick = onClick)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(
                horizontal = if (isCompact) 16.dp else 14.dp,
                vertical = if (isCompact) 12.dp else 8.dp
            )
        ) {
            Text(
                text = label,
                color = if (focused) palette.onAccent else if (selected) Color.Black else LumaTextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun DiscoverFilterChip(
    label: String,
    isCompact: Boolean,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    val palette = LocalQuernPalette.current
    var focused by remember { mutableStateOf(false) }
    Surface(
        color = if (focused) palette.accent else palette.glassSurface,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(
            if (focused) 2.5.dp else 1.dp,
            if (focused) palette.focusRing else palette.border
        ),
        modifier = modifier
            .then(if (isCompact) Modifier.heightIn(min = 48.dp) else Modifier)
            .clip(RoundedCornerShape(999.dp))
            .onFocusChanged { state ->
                focused = state.isFocused
                if (state.isFocused) onFocused()
            }
            .tvClickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(
                start = if (isCompact) 14.dp else 12.dp,
                end = if (isCompact) 10.dp else 9.dp,
                top = if (isCompact) 12.dp else 8.dp,
                bottom = if (isCompact) 12.dp else 8.dp
            )
        ) {
            Text(
                text = label,
                color = if (focused) palette.onAccent else LumaTextPrimary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = if (isCompact) Modifier.widthIn(max = 210.dp) else Modifier.weight(1f, fill = false)
            )
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = if (focused) palette.onAccent else LumaTextSecondary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun DiscoverActionButton(
    label: String,
    isCompact: Boolean,
    modifier: Modifier = Modifier,
    onFocusChangedState: (Boolean) -> Unit = {},
    onClick: () -> Unit
) {
    val palette = LocalQuernPalette.current
    var focused by remember { mutableStateOf(false) }
    Surface(
        color = if (focused) palette.accent else palette.glassSurface,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(
            if (focused) 2.5.dp else 1.dp,
            if (focused) palette.focusRing else palette.border
        ),
        modifier = modifier
            .then(if (isCompact) Modifier.heightIn(min = 48.dp) else Modifier)
            .clip(RoundedCornerShape(999.dp))
            .onFocusChanged {
                focused = it.isFocused
                onFocusChangedState(it.isFocused)
            }
            .tvClickable(onClick = onClick)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = if (isCompact) 12.dp else 9.dp)
        ) {
            Text(
                text = label,
                color = if (focused) palette.onAccent else LumaTextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun DiscoverEmptyCard(
    title: String,
    subtitle: String,
    actionLabel: String?,
    isCompact: Boolean,
    actionFocus: SafeFocusRequester,
    upFocus: (() -> FocusRequester)? = null,
    onActionFocusChanged: (Boolean) -> Unit = {},
    onAction: () -> Unit
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .widthIn(max = 420.dp)
                .padding(horizontal = 20.dp)
        ) {
            Text(
                text = title,
                color = LumaTextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = subtitle,
                color = LumaTextSecondary,
                fontSize = 13.5.sp
            )
            if (actionLabel != null) {
                Spacer(Modifier.height(4.dp))
                DiscoverActionButton(
                    label = actionLabel,
                    isCompact = isCompact,
                    onFocusChangedState = onActionFocusChanged,
                    modifier = Modifier
                        .safeFocusRequester(actionFocus)
                        .then(
                            if (upFocus != null) Modifier.focusProperties { up = upFocus() }
                            else Modifier
                        ),
                    onClick = onAction
                )
            }
        }
    }
}

@Composable
private fun DiscoverSkeletonGrid(
    gridMinSize: androidx.compose.ui.unit.Dp,
    cardShape: CardShapePreset,
    cardCorner: CardCornerPreset,
    isCompact: Boolean,
    layout: QuernLayoutClass,
    bottomPadding: androidx.compose.ui.unit.Dp
) {
    val aspect = when (cardShape) {
        CardShapePreset.PORTRAIT -> 2f / 3f
        CardShapePreset.SQUARE -> 1f
        CardShapePreset.LANDSCAPE -> 16f / 9f
    }
    val cornerDp = when (cardCorner) {
        CardCornerPreset.SHARP -> 4.dp
        CardCornerPreset.ROUNDED -> 12.dp
        CardCornerPreset.EXTRA_ROUNDED -> 18.dp
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = gridMinSize),
        contentPadding = PaddingValues(bottom = bottomPadding),
        horizontalArrangement = Arrangement.spacedBy(QuernHomeSpacing.cardHorizontalGap(layout)),
        verticalArrangement = Arrangement.spacedBy(if (isCompact) 14.dp else 18.dp),
        userScrollEnabled = false,
        modifier = Modifier.fillMaxSize()
    ) {
        items(12, key = { "skeleton_$it" }) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect)
                    .clip(RoundedCornerShape(cornerDp))
                    .background(Color.White.copy(alpha = 0.07f))
            )
        }
    }
}

@Composable
private fun DiscoverFilterPickerDialog(
    request: DiscoverPickerRequest,
    isCompact: Boolean,
    onDismiss: () -> Unit
) {
    val palette = LocalQuernPalette.current
    val scaledDensity = LocalQuernScaledDensity.current ?: LocalDensity.current
    val listState = rememberLazyListState()
    val selectedIndex = remember(request.options, request.selectedValue) {
        request.options.indexOfFirst { it.value == request.selectedValue }.coerceAtLeast(0)
    }
    val selectedRequester = remember { FocusRequester() }
    var pickerBackDown by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        CompositionLocalProvider(LocalDensity provides scaledDensity) {
            LaunchedEffect(request.title, selectedIndex) {
                if (selectedIndex > 0) {
                    listState.scrollToItem((selectedIndex - 2).coerceAtLeast(0))
                }
                withFrameNanos { }
                runCatching { selectedRequester.requestFocus() }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.62f))
                    .dialogSoundKeys()
                    .onPreviewKeyEvent { keyEvent ->
                        val code = keyEvent.nativeKeyEvent.keyCode
                        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
                            when (keyEvent.type) {
                                KeyEventType.KeyDown -> {
                                    if (keyEvent.nativeKeyEvent.repeatCount == 0) {
                                        pickerBackDown = true
                                    }
                                    true
                                }
                                KeyEventType.KeyUp -> {
                                    if (pickerBackDown) {
                                        pickerBackDown = false
                                        onDismiss()
                                        true
                                    } else false
                                }
                                else -> false
                            }
                        } else false
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    ),
                contentAlignment = if (isCompact) Alignment.BottomCenter else Alignment.Center
            ) {
                val shape = if (isCompact) {
                    RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                } else {
                    RoundedCornerShape(18.dp)
                }
                Surface(
                    color = Color(0xF510141F),
                    shape = shape,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier
                        .then(
                            if (isCompact) {
                                Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                            } else {
                                Modifier
                                    .widthIn(min = 320.dp, max = 440.dp)
                                    .padding(24.dp)
                            }
                        )
                        .heightIn(max = if (isCompact) 420.dp else 460.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                        .focusGroup()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = request.title,
                            color = LumaTextPrimary,
                            fontSize = 17.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(bottom = 10.dp, start = 4.dp)
                        )
                        LazyColumn(
                            state = listState,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            lazyItemsIndexed(
                                items = request.options,
                                key = { idx, opt -> "${idx}_${opt.value ?: "__all__"}" }
                            ) { idx, option ->
                                val isSelected = option.value == request.selectedValue
                                var focused by remember { mutableStateOf(false) }
                                Surface(
                                    color = when {
                                        focused -> palette.accent
                                        isSelected -> Color.White.copy(alpha = 0.12f)
                                        else -> Color.Transparent
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(
                                        if (focused) 2.dp else 1.dp,
                                        if (focused) palette.focusRing else if (isSelected) palette.border else Color.Transparent
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .then(if (idx == selectedIndex) Modifier.focusRequester(selectedRequester) else Modifier)
                                        .clip(RoundedCornerShape(10.dp))
                                        .onFocusChanged { focused = it.isFocused }
                                        .tvClickable(
                                            onClick = {
                                                request.onSelect(option.value)
                                                onDismiss()
                                            }
                                        )
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 11.dp)
                                    ) {
                                        Text(
                                            text = option.label,
                                            color = if (focused) palette.onAccent else LumaTextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = if (isSelected || focused) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (isSelected) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                tint = if (focused) palette.onAccent else palette.focusRing,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
