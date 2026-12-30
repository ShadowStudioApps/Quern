package com.quern.app.ui.screens

import android.util.Log
import com.quern.app.BuildConfig
import com.quern.app.ui.DetailPlayerReturnPolicy
import com.quern.app.ui.components.compactTouchTarget
import com.quern.app.ui.components.rememberSafeFocusRequester
import com.quern.app.ui.components.safeFocusRequester
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import com.quern.app.R
import com.quern.app.data.CatalogRowPosters
import com.quern.app.data.DiscoveryAndLanguageHelper
import com.quern.app.data.PosterArtworkResolver
import com.quern.app.data.update.AvailableUpdate
import com.quern.app.domain.model.CardCornerPreset
import com.quern.app.domain.model.CardShapePreset
import com.quern.app.domain.model.CardSizePreset
import com.quern.app.domain.model.CatalogRow
import com.quern.app.domain.model.ContinueWatchingSort
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.WatchProgress
import com.quern.app.domain.model.homeCardLabel
import com.quern.app.player.SeriesPlaybackPolicy
import java.util.Calendar
import com.quern.app.ui.HOME_ROW_CONTINUE
import com.quern.app.ui.HOME_ROW_HERO
import com.quern.app.ui.HeroSlidePolicy
import com.quern.app.ui.ScreenMemory
import com.quern.app.ui.components.AmbientBlurredBackdrop
import com.quern.app.ui.components.HomeAmbientBackdropState
import com.quern.app.ui.components.HomeEdgeScrolling
import com.quern.app.ui.components.LocalContentFocusMemory
import com.quern.app.ui.components.LocalHomeAmbientBackdrop
import com.quern.app.ui.components.LumaHeroBanner
import com.quern.app.ui.components.LumaMediaCarouselRow
import com.quern.app.ui.components.LocalQuernLayout
import com.quern.app.ui.components.QuernLayoutClass
import com.quern.app.ui.components.QuernHomeSpacing
import com.quern.app.ui.components.WhatsNewDialog
import com.quern.app.ui.components.buildAmbientBackdropRequest
import com.quern.app.ui.components.buildHeroBackdropRequest
import com.quern.app.ui.components.isTvHardware
import com.quern.app.ui.components.parseAvailableUpdateNotes
import com.quern.app.ui.components.tvClickable
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LocalQuernStrings
import com.quern.app.ui.theme.LumaTextPrimary
import com.quern.app.ui.theme.LumaTextSecondary
import com.quern.app.ui.theme.frostedSheen
import com.quern.app.ui.theme.formatEpisodeTagForDisplay
import com.quern.app.ui.theme.qString

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun HomeScreen(
    rows: List<CatalogRow>,
    continueWatching: List<WatchProgress>,
    isLoading: Boolean,
    isTv: Boolean,
    onItemClick: (MediaItem) -> Unit,
    onItemLongClick: ((MediaItem) -> Unit)? = null,
    onContinueClick: (WatchProgress) -> Unit,
    onContinueLongClick: ((WatchProgress, Int) -> Unit)? = null,
    onResumeDirect: (WatchProgress) -> Unit = onContinueClick,
    onResolveHeroMeta: (suspend (MediaItem) -> MediaItem)? = null,
    onOpenAddons: () -> Unit,
    onOpenServers: () -> Unit,
    onRefresh: () -> Unit,
    emptyTvQr: (@Composable () -> Unit)? = null,
    showHeroBanner: Boolean = true,
    showPosterLabels: Boolean = true,
    hideUnreleasedContent: Boolean = false,
    showContinueWatching: Boolean = true,
    continueWatchingSort: ContinueWatchingSort = ContinueWatchingSort.RECENT,
    cardSize: CardSizePreset = CardSizePreset.STANDARD,
    cardShape: CardShapePreset = CardShapePreset.PORTRAIT,
    cardCorner: CardCornerPreset = CardCornerPreset.ROUNDED,
    updateBannerRelease: AvailableUpdate? = null,
    onOpenUpdate: (FocusRequester?) -> Unit = {},
    onDismissUpdate: () -> Unit = {},
    isSafeMode: Boolean = false,
    onRestartNormally: () -> Unit = {},
    onOpenDiagnosticReport: () -> Unit = {},
    hasCustomProfileBackground: Boolean = false,
    readyTitleKeys: Set<String> = emptySet(),
    watchedMovieIds: Set<String> = emptySet(),
    cwNewEpisodeBadges: Map<String, String> = emptyMap(),
    isVisible: Boolean = true,
    screenMemory: ScreenMemory? = null
) {
    val palette = LocalQuernPalette.current
    val context = LocalContext.current
    val hostView = LocalView.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var localSelectedCategory by remember { mutableStateOf("All") }
    val rawSelectedCategory = screenMemory?.homeSelectedCategory ?: localSelectedCategory
    val selectedCategory = if (rawSelectedCategory == "Under1h") "All" else rawSelectedCategory
    var heroResetSignal by remember { mutableIntStateOf(0) }
    // Focus changes land here first (no recomposition); debounced at 220ms into activeHeroState so
    // ONLY HomeAmbientBackdropLayer and HomeHeroSection recompose — never HomeScreen, LazyColumn, or rows.
    val pendingHeroFocus = screenMemory?.homePendingHeroFocus ?: remember { MutableStateFlow<Pair<MediaItem, Int>?>(null) }
    val activeHeroState = screenMemory?.homeActiveHeroState ?: remember { MutableStateFlow<Pair<MediaItem, Int>?>(null) }
    val pendingPreloadItems = remember { MutableStateFlow<List<MediaItem>>(emptyList()) }
    val heroPrimaryCtaFocus = remember { FocusRequester() }
    val heroDetailsCtaFocus = remember { FocusRequester() }
    val onPosterFocused = remember(pendingHeroFocus) {
        { item: MediaItem, idx: Int -> pendingHeroFocus.value = item to idx }
    }
    val onPreloadNextItems = remember(pendingPreloadItems) {
        { items: List<MediaItem> -> pendingPreloadItems.value = items }
    }
    val firstRowFocusRequester = remember { FocusRequester() }
    // Track which row ("cw" vs "cat") currently owns firstRowFocusRequester so a disposing row
    // can never clear the attached state of the row replacing it.
    var attachedFirstRowTag by remember { mutableStateOf<String?>(null) }
    val onCwFirstAttachedChanged = remember {
        { attached: Boolean ->
            attachedFirstRowTag = if (attached) "cw" else if (attachedFirstRowTag == "cw") null else attachedFirstRowTag
        }
    }
    val onCatFirstAttachedChanged = remember {
        { attached: Boolean ->
            attachedFirstRowTag = if (attached) "cat" else if (attachedFirstRowTag == "cat") null else attachedFirstRowTag
        }
    }
    val todayYmd = remember {
        val cal = Calendar.getInstance()
        cal.get(Calendar.YEAR) * 10_000 + (cal.get(Calendar.MONTH) + 1) * 100 + cal.get(Calendar.DAY_OF_MONTH)
    }
    val currentYear = remember(todayYmd) { todayYmd / 10_000 }

    val sortedContinueWatching = remember(continueWatching, showContinueWatching, continueWatchingSort) {
        if (!showContinueWatching) {
            emptyList()
        } else {
            val latestCards = SeriesPlaybackPolicy.latestContinueWatchingCards(continueWatching)
            when (continueWatchingSort) {
                ContinueWatchingSort.RECENT -> latestCards
                ContinueWatchingSort.PROGRESS_DESC -> latestCards.sortedByDescending { it.progressFraction }
                ContinueWatchingSort.TITLE_AZ -> latestCards.sortedBy { it.title.lowercase() }
            }
        }
    }

    val continueWatchingByBaseId = remember(sortedContinueWatching) {
        sortedContinueWatching.associateBy { SeriesPlaybackPolicy.continueWatchingTitleId(it) }
    }

    val catalogItemsById = remember(rows) {
        buildMap {
            rows.forEach { row ->
                row.items.forEach { item ->
                    putIfAbsent(item.id, item)
                    item.imdbId?.let { putIfAbsent(it, item) }
                }
            }
        }
    }
    // Each row is parsed once: indexing every row again for every arriving catalog stalls the UI.
    val rowPosters = remember { CatalogRowPosters() }
    val fallbackPosterLookup = remember(rows) { rowPosters.alternatePosterLookup(rows) }

    val onContinueItemFocused = remember(pendingHeroFocus, pendingPreloadItems, catalogItemsById, sortedContinueWatching) {
        { progress: WatchProgress, idx: Int ->
            fun toMedia(wp: WatchProgress): MediaItem {
                val titleId = SeriesPlaybackPolicy.continueWatchingTitleId(wp)
                return catalogItemsById[titleId] ?: SeriesPlaybackPolicy.continueWatchingDetailItem(wp)
            }
            pendingHeroFocus.value = toMedia(progress) to idx
            val nextTwo = buildList(2) {
                sortedContinueWatching.getOrNull(idx + 1)?.let { add(toMedia(it)) }
                sortedContinueWatching.getOrNull(idx + 2)?.let { add(toMedia(it)) }
            }
            if (nextTwo.isNotEmpty()) pendingPreloadItems.value = nextTwo
        }
    }

    val filteredRows = remember(
        rows,
        selectedCategory,
        hideUnreleasedContent,
        currentYear
    ) {
        val base = when (selectedCategory) {
            "Movies" -> rows.filterNot { it.id.startsWith("collection_") }.mapNotNull { r ->
                val items = r.items.filter { it.type == MediaType.MOVIE }
                if (items.isEmpty()) null else r.copy(items = items)
            }
            "Series" -> rows.filterNot { it.id.startsWith("collection_") }.mapNotNull { r ->
                val items = r.items.filter { it.type == MediaType.SERIES }
                if (items.isEmpty()) null else r.copy(items = items)
            }
            "Servers" -> rows.filter {
                it.origin in setOf(SourceOrigin.JELLYFIN, SourceOrigin.EMBY, SourceOrigin.PLEX, SourceOrigin.WEBDAV)
            }
            else -> rows
        }

        if (!hideUnreleasedContent) base else base.mapNotNull { r ->
            val kept = r.items.filter { item ->
                val fullDateMatch = Regex("""(\d{4})-(\d{2})-(\d{2})""")
                    .find(item.releaseDate ?: item.year.orEmpty())
                if (fullDateMatch != null) {
                    val y = fullDateMatch.groupValues[1].toIntOrNull()
                    val m = fullDateMatch.groupValues[2].toIntOrNull()
                    val d = fullDateMatch.groupValues[3].toIntOrNull()
                    if (y != null && m != null && d != null) {
                        (y * 10_000 + m * 100 + d) <= todayYmd
                    } else true
                } else {
                    val y = Regex("""\d{4}""").find(item.year.orEmpty())?.value?.toIntOrNull()
                    y == null || y <= currentYear
                }
            }
            if (kept.isEmpty()) null else r.copy(items = kept)
        }
    }

    val firstFilteredRow = filteredRows.firstOrNull { !it.id.startsWith("collection_") }
    val firstRawRow = rows.firstOrNull { !it.id.startsWith("collection_") }
    val featuredSlides = remember(firstFilteredRow, firstRawRow, sortedContinueWatching) {
        val primary = firstFilteredRow?.items.orEmpty()
        val fallback = firstRawRow?.items.orEmpty()
        val base = when {
            primary.isNotEmpty() -> primary
            fallback.isNotEmpty() -> fallback
            else -> sortedContinueWatching.map { SeriesPlaybackPolicy.continueWatchingDetailItem(it) }
        }
        base.take(8)
    }

    val hasContinueWatching = sortedContinueWatching.isNotEmpty()
    val hasAnyContentRow = hasContinueWatching || filteredRows.isNotEmpty()
    val expectedFirstRowTag = if (hasContinueWatching) "cw" else "cat"
    val firstRowAnchorKey = if (hasContinueWatching) {
        "cw_${sortedContinueWatching.firstOrNull()?.contentId}"
    } else {
        "cat_${filteredRows.firstOrNull()?.id}_${filteredRows.firstOrNull()?.items?.firstOrNull()?.id}"
    }
    LaunchedEffect(firstRowAnchorKey, hasAnyContentRow) {
        if (!hasAnyContentRow) {
            attachedFirstRowTag = null
        }
    }

    val onSelectCategory = remember(pendingHeroFocus, screenMemory) {
        { category: String ->
            if (screenMemory != null) {
                screenMemory.homeSelectedCategory = category
            } else {
                localSelectedCategory = category
            }
            pendingHeroFocus.value = null
            heroResetSignal += 1
        }
    }

    // Single 220ms dwell debounce + gentle auto-cycle driving BOTH AmbientBlurredBackdrop and
    // HomeHeroSection via activeHeroState (StateFlow) with zero recomposition of HomeScreen or rows.
    // Preserves the current hero/backdrop without replaying animation when returning from Detail/Player.
    // Bumped by LEFT/RIGHT on the hero so the auto-cycle restarts from the chosen slide.
    val heroNavTick = remember { MutableStateFlow(0) }
    val onStepHeroSlide: (Boolean) -> Boolean = remember(featuredSlides) {
        { forward ->
            val currentId = activeHeroState.value?.first?.id
            val target = HeroSlidePolicy.targetIndex(
                currentIndex = featuredSlides.indexOfFirst { it.id == currentId },
                forward = forward,
                slideCount = featuredSlides.size
            )
            if (target != null) {
                pendingHeroFocus.value = null
                activeHeroState.value = featuredSlides[target] to target
                heroNavTick.value += 1
            }
            target != null
        }
    }
    LaunchedEffect(featuredSlides, heroResetSignal) {
        if (featuredSlides.isEmpty()) {
            activeHeroState.value = null
            return@LaunchedEffect
        }
        combine(pendingHeroFocus, heroNavTick) { pending, _ -> pending }.collectLatest { pending ->
            if (pending != null) {
                if (activeHeroState.value?.first?.id != pending.first.id) {
                    delay(220L)
                    activeHeroState.value = pending
                }
            } else {
                val existingIdx = activeHeroState.value?.let { cur ->
                    featuredSlides.indexOfFirst { it.id == cur.first.id }
                } ?: -1
                var slideIdx = if (existingIdx >= 0) existingIdx else 0
                if (existingIdx < 0) {
                    activeHeroState.value = featuredSlides[slideIdx] to slideIdx
                }
                if (featuredSlides.size > 1) {
                    while (true) {
                        delay(7500L)
                        slideIdx = (slideIdx + 1) % featuredSlides.size
                        activeHeroState.value = featuredSlides[slideIdx] to slideIdx
                    }
                }
            }
        }
    }

    // Transparent root: ProfileBackgroundLayer shows through whenever there is no ambient artwork.
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize()
    ) {
        val heroHeight = when (LocalQuernLayout.current) {
            QuernLayoutClass.TV -> maxHeight * 0.45f
            QuernLayoutClass.COMPACT -> (maxHeight * 0.57f).coerceIn(340.dp, 520.dp)
            QuernLayoutClass.WIDE -> (maxHeight * 0.45f).coerceAtLeast(220.dp)
        }
        val heroAspectRatio = (maxWidth.value / heroHeight.value.coerceAtLeast(1f)).coerceIn(1.2f, 6.0f)

        val heroVisibleRef = remember { booleanArrayOf(true) }

        // Preload artwork for the next 2 cards in the focused row using the EXACT same transformed Coil
        // request keys as LumaHeroBanner/AmbientBlurredBackdrop (zero duplicate cache entries).
        // Always preloads the 48x27 ambient backdrop (5 KB, also warms DiskCache for the full backdrop URL),
        // and pre-transforms the 720x405 melted hero bitmap into MemoryCache whenever the Hero is visible
        // (avoids hoarding off-screen software bitmaps in RAM while browsing deep rows).
        LaunchedEffect(heroAspectRatio, isTv, isRtl, palette.background, palette.isGlossy, palette.isMonochrome) {
            val preloadedAmbient = LinkedHashSet<String>()
            val preloadedHero = LinkedHashSet<String>()
            pendingPreloadItems.collectLatest { nextItems ->
                if (nextItems.isEmpty()) return@collectLatest
                delay(160L)
                val loader = context.imageLoader
                val heroOnScreen = heroVisibleRef[0]
                nextItems.forEach { next ->
                    val url = next.backdropUrl ?: next.posterUrl
                    if (!url.isNullOrBlank()) {
                        if (preloadedAmbient.add(url)) {
                            if (preloadedAmbient.size > 48) {
                                preloadedAmbient.iterator().let { it.next(); it.remove() }
                            }
                            loader.enqueue(
                                buildAmbientBackdropRequest(
                                    context = context,
                                    imageUrl = url,
                                    palette = palette,
                                    crossfadeMs = 0
                                )
                            )
                        }
                        if (heroOnScreen && preloadedHero.add(url)) {
                            if (preloadedHero.size > 16) {
                                preloadedHero.iterator().let { it.next(); it.remove() }
                            }
                            loader.enqueue(
                                buildHeroBackdropRequest(
                                    context = context,
                                    imageUrl = url,
                                    heroAspectRatio = heroAspectRatio,
                                    isTv = isTv,
                                    isRtl = isRtl,
                                    crossfadeMs = 0
                                )
                            )
                        }
                    }
                }
            }
        }

        // Full-screen blurred artwork backdrop (48x27 Coil bilinear stretch) behind hero, rail, and rows.
        HomeAmbientBackdropLayer(
            activeHeroState = activeHeroState,
            ambientAlpha = if (hasCustomProfileBackground) 0.42f else 1f
        )

        if (isLoading && rows.isEmpty() && !hasContinueWatching) {
            HomeSkeletonScreen(
                isTv = isTv,
                heroHeight = heroHeight,
                cardSize = cardSize,
                cardShape = cardShape,
                cardCorner = cardCorner
            )
        } else if (rows.isEmpty() && !hasContinueWatching && emptyTvQr != null) {
            if (isSafeMode) {
                Column(modifier = Modifier.fillMaxSize()) {
                    HomeSafeModeBanner(
                        onRestartNormally = onRestartNormally,
                        onOpenDiagnosticReport = onOpenDiagnosticReport
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        emptyTvQr()
                    }
                }
            } else {
                emptyTvQr()
            }
        } else if (isTv && featuredSlides.isNotEmpty() && showHeroBanner) {
            // Borderless full-bleed TV layout:
            // The inset hero scrolls naturally as a LazyColumn item — Continue Watching and catalogs peek
            // at the bottom of the first screen, zero horizontal clip cut, zero Offscreen FBO overdraw,
            // and rows get the full screen height as you browse down.
            val tvListState = screenMemory?.homeTvListState ?: rememberLazyListState()
            val topBannerCount = (if (isSafeMode) 1 else 0) + (if (updateBannerRelease != null) 1 else 0)
            val heroItemIndex = topBannerCount
            var bannerStride by remember(heroItemIndex) { mutableIntStateOf(0) }
            val rowIds = remember(filteredRows) { filteredRows.map { it.id } }
            val focusedCatalogRowIdRef = remember { arrayOf<String?>(null) }
            val focusedRowOffsetRef = remember { intArrayOf(Int.MIN_VALUE) }
            val prevRowIdsRef = remember { arrayOf(rowIds) }
            val currentRowIdsRef = remember { arrayOf(rowIds) }
            currentRowIdsRef[0] = rowIds
            LaunchedEffect(tvListState, heroItemIndex) {
                snapshotFlow { tvListState.layoutInfo }
                    .collect { layout ->
                        heroVisibleRef[0] = tvListState.firstVisibleItemIndex <= heroItemIndex
                        if (heroItemIndex != 0) {
                            val sum = layout.visibleItemsInfo
                                .filter { it.index < heroItemIndex }
                                .sumOf { it.size + layout.mainAxisItemSpacing }
                            if (sum > 0) bannerStride = sum
                        }
                        val focusedRowId = focusedCatalogRowIdRef[0]
                        if (focusedRowId != null && prevRowIdsRef[0] == currentRowIdsRef[0]) {
                            layout.visibleItemsInfo.firstOrNull { it.key == focusedRowId }?.let { info ->
                                focusedRowOffsetRef[0] = info.offset
                            }
                        }
                    }
            }
            // Keep the focused catalog row anchored at the exact same screen Y when late rows
            // insert above it (uses synchronous requestScrollToItem in SideEffect so no shifted
            // frame is drawn; does nothing when focus is on Hero, Continue Watching, or sidebar).
            SideEffect {
                val prevIds = prevRowIdsRef[0]
                if (prevIds != rowIds) {
                    val focusedRowId = focusedCatalogRowIdRef[0]
                    if (focusedRowId != null && screenMemory?.homePendingRestore == null) {
                        val oldIdx = prevIds.indexOf(focusedRowId)
                        val newIdx = rowIds.indexOf(focusedRowId)
                        if (oldIdx >= 0 && newIdx > oldIdx) {
                            val verticalIndex = heroItemIndex + 1 + (if (hasContinueWatching) 1 else 0) + newIdx
                            val liveOffset = tvListState.layoutInfo.visibleItemsInfo
                                .firstOrNull { it.key == focusedRowId }
                                ?.offset
                            val savedOffset = liveOffset ?: focusedRowOffsetRef[0]
                            if (savedOffset != Int.MIN_VALUE) {
                                tvListState.requestScrollToItem(verticalIndex, -savedOffset)
                            } else {
                                tvListState.requestScrollToItem(
                                    (tvListState.firstVisibleItemIndex + (newIdx - oldIdx)).coerceAtLeast(0),
                                    tvListState.firstVisibleItemScrollOffset
                                )
                            }
                        }
                    }
                    prevRowIdsRef[0] = rowIds
                }
            }
            LaunchedEffect(hasContinueWatching) {
                val prev = screenMemory?.homeWasContinueWatching
                screenMemory?.homeWasContinueWatching = hasContinueWatching
                if (prev == false && hasContinueWatching && screenMemory?.homePendingRestore == null && tvListState.firstVisibleItemIndex <= 2) {
                    tvListState.scrollToItem(0)
                }
            }
            val pendingRestore = screenMemory?.homePendingRestore
            val restoreNonce = screenMemory?.homeRestoreNonce ?: 0
            LaunchedEffect(isVisible, restoreNonce, pendingRestore, filteredRows.size, hasContinueWatching) {
                val target = pendingRestore ?: return@LaunchedEffect
                if (!DetailPlayerReturnPolicy.shouldRunHomeRestore(
                        isTv = isTv,
                        tabFocusable = isVisible,
                        hasPendingRestore = true
                    )
                ) {
                    return@LaunchedEffect
                }
                withFrameNanos { }
                when (target.rowKey) {
                    HOME_ROW_HERO -> {
                        val visible = tvListState.layoutInfo.visibleItemsInfo.any { it.index == heroItemIndex }
                        if (!visible) {
                            tvListState.scrollToItem(heroItemIndex)
                            withFrameNanos { }
                        }
                        if (!hostView.hasFocus()) {
                            hostView.requestFocus()
                            withFrameNanos { }
                        }
                        var ok = if (target.itemKey == HERO_CTA_DETAILS) {
                            runCatching { heroDetailsCtaFocus.requestFocus(); true }
                                .getOrElse { runCatching { heroPrimaryCtaFocus.requestFocus(); true }.getOrDefault(false) }
                        } else {
                            runCatching { heroPrimaryCtaFocus.requestFocus(); true }.getOrDefault(false)
                        }
                        if (!ok) {
                            withFrameNanos { }
                            if (!hostView.hasFocus()) {
                                hostView.requestFocus()
                                withFrameNanos { }
                            }
                            ok = if (target.itemKey == HERO_CTA_DETAILS) {
                                runCatching { heroDetailsCtaFocus.requestFocus(); true }
                                    .getOrElse { runCatching { heroPrimaryCtaFocus.requestFocus(); true }.getOrDefault(false) }
                            } else {
                                runCatching { heroPrimaryCtaFocus.requestFocus(); true }.getOrDefault(false)
                            }
                        }
                        if (BuildConfig.DEBUG) {
                            Log.d(
                                "QuernFocus",
                                "Home restore target=HERO cta=${target.itemKey} ok=$ok viewHasFocus=${hostView.hasFocus()}"
                            )
                        }
                        screenMemory.clearHomeRestore()
                    }
                    HOME_ROW_CONTINUE -> {
                        if (hasContinueWatching) {
                            val cwVerticalIndex = heroItemIndex + 1
                            val visible = tvListState.layoutInfo.visibleItemsInfo.any { it.index == cwVerticalIndex }
                            if (!visible) {
                                tvListState.scrollToItem(cwVerticalIndex)
                            }
                            // ContinueWatchingRow restores the exact card and calls clearHomeRestore().
                        } else {
                            if (!hostView.hasFocus()) {
                                hostView.requestFocus()
                                withFrameNanos { }
                            }
                            val ok = if (hasAnyContentRow) {
                                runCatching { firstRowFocusRequester.requestFocus(); true }.getOrDefault(false)
                            } else {
                                runCatching { heroPrimaryCtaFocus.requestFocus(); true }.getOrDefault(false)
                            }
                            if (BuildConfig.DEBUG) {
                                Log.d(
                                    "QuernFocus",
                                    "Home restore target=CW_FALLBACK ok=$ok viewHasFocus=${hostView.hasFocus()}"
                                )
                            }
                            screenMemory.clearHomeRestore()
                        }
                    }
                    else -> {
                        val rowIdx = filteredRows.indexOfFirst { it.id == target.rowKey }
                        if (rowIdx >= 0) {
                            val verticalIndex = heroItemIndex + 1 + (if (hasContinueWatching) 1 else 0) + rowIdx
                            val visible = tvListState.layoutInfo.visibleItemsInfo.any { it.index == verticalIndex }
                            if (!visible) {
                                tvListState.scrollToItem(verticalIndex)
                            }
                            // LumaMediaCarouselRow restores the exact card and calls clearHomeRestore().
                        } else {
                            if (!hostView.hasFocus()) {
                                hostView.requestFocus()
                                withFrameNanos { }
                            }
                            val fallbackOk = if (hasAnyContentRow) {
                                runCatching { firstRowFocusRequester.requestFocus(); true }.getOrDefault(false)
                            } else false
                            val ok = if (fallbackOk) true else {
                                runCatching { heroPrimaryCtaFocus.requestFocus(); true }.getOrDefault(false)
                            }
                            if (BuildConfig.DEBUG) {
                                Log.d(
                                    "QuernFocus",
                                    "Home restore target=ROW_FALLBACK ok=$ok viewHasFocus=${hostView.hasFocus()}"
                                )
                            }
                            screenMemory.clearHomeRestore()
                        }
                    }
                }
            }
            val rowHeaderPx = with(LocalDensity.current) {
                20.sp.toPx() + QuernHomeSpacing.titleToCardsGap(isTv = true).toPx()
            }
            val verticalFocusSpec = remember(tvListState, heroItemIndex, rowHeaderPx) {
                object : BringIntoViewSpec {
                    override val scrollAnimationSpec = spring<Float>(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )

                    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                        val layout = tvListState.layoutInfo
                        val visibleItems = layout.visibleItemsInfo
                        val viewportStart = layout.viewportStartOffset
                        val target = visibleItems.firstOrNull { item ->
                            val top = item.offset - viewportStart
                            offset >= top && offset < top + item.size
                        }
                        val hero = visibleItems.firstOrNull { it.key == "hero" }
                        val heroFullyVisible = hero != null && hero.offset >= viewportStart &&
                            hero.offset + hero.size <= layout.viewportEndOffset
                        val first = visibleItems.firstOrNull { it.index == 0 }
                        val distance = if (target?.key == "hero" || target?.index == 0 ||
                            (target?.key == "continue_watching" && heroFullyVisible)
                        ) {
                            (first?.offset ?: hero?.let { it.offset - bannerStride } ?: viewportStart)
                                .minus(viewportStart).toFloat()
                        } else {
                            val rowTop = target?.let { (it.offset - viewportStart).toFloat() }
                                ?: (offset - rowHeaderPx)
                            rowTop - containerSize * 0.10f
                        }
                        val last = visibleItems.lastOrNull()
                        val maximum = if (last != null && last.index == layout.totalItemsCount - 1) {
                            (last.offset + last.size + layout.afterContentPadding - layout.viewportEndOffset)
                                .coerceAtLeast(0).toFloat()
                        } else Float.POSITIVE_INFINITY
                        val minimum = first?.let { (it.offset - viewportStart).coerceAtMost(0).toFloat() }
                            ?: Float.NEGATIVE_INFINITY
                        return distance.coerceIn(minimum, maximum)
                    }
                }
            }

            CompositionLocalProvider(LocalBringIntoViewSpec provides verticalFocusSpec) {
                LazyColumn(
                    state = tvListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .onFocusChanged {
                            if (!it.hasFocus) {
                                focusedCatalogRowIdRef[0] = null
                                focusedRowOffsetRef[0] = Int.MIN_VALUE
                            }
                        },
                    contentPadding = PaddingValues(top = 0.dp, bottom = 44.dp),
                    verticalArrangement = Arrangement.spacedBy(QuernHomeSpacing.rowVerticalGap)
                ) {
                    if (isSafeMode) {
                        item(key = "safe_mode_banner", contentType = "safe_mode_banner") {
                            HomeSafeModeBanner(
                                onRestartNormally = onRestartNormally,
                                onOpenDiagnosticReport = onOpenDiagnosticReport
                            )
                        }
                    }
                    if (updateBannerRelease != null) {
                        item(key = "update_banner", contentType = "update_banner") {
                            HomeUpdateBanner(
                                release = updateBannerRelease,
                                isTv = true,
                                onOpenUpdate = onOpenUpdate,
                                onDismiss = onDismissUpdate
                            )
                        }
                    }

                    item(key = "hero", contentType = "hero") {
                        HomeHeroSection(
                            activeHeroState = activeHeroState,
                            totalSlides = featuredSlides.size,
                            heroHeight = heroHeight,
                            heroAspectRatio = heroAspectRatio,
                            isTv = true,
                            onSelect = onItemClick,
                            onResumeDirect = onResumeDirect,
                            continueWatchingByBaseId = continueWatchingByBaseId,
                            onResolveHeroMeta = onResolveHeroMeta,
                            onRefresh = onRefresh,
                            selectedCategory = selectedCategory,
                            onCategorySelected = onSelectCategory,
                            onStepSlide = onStepHeroSlide,
                            firstRowFocusRequester = if (hasAnyContentRow) firstRowFocusRequester else null,
                            isFirstRowAttached = { attachedFirstRowTag == expectedFirstRowTag },
                            onHeroFocused = {
                                focusedCatalogRowIdRef[0] = null
                                focusedRowOffsetRef[0] = Int.MIN_VALUE
                                screenMemory?.recordHomeTarget(HOME_ROW_HERO, HERO_CTA_PRIMARY, 0)
                            },
                            onHeroDetailsFocused = {
                                focusedCatalogRowIdRef[0] = null
                                focusedRowOffsetRef[0] = Int.MIN_VALUE
                                screenMemory?.recordHomeTarget(HOME_ROW_HERO, HERO_CTA_DETAILS, 1)
                            },
                            primaryCtaFocus = heroPrimaryCtaFocus,
                            detailsCtaFocus = heroDetailsCtaFocus
                        )
                    }

                    if (hasContinueWatching) {
                        item(key = "continue_watching", contentType = "continue_watching") {
                            val cwSaved = screenMemory?.getHomeRowScroll(HOME_ROW_CONTINUE) ?: (0 to 0)
                            val cwRestore = pendingRestore?.takeIf { it.rowKey == HOME_ROW_CONTINUE }
                            ContinueWatchingRow(
                                items = sortedContinueWatching,
                                newBadgesByCardKey = cwNewEpisodeBadges,
                                catalogItemsById = catalogItemsById,
                                isTv = true,
                                onClick = onContinueClick,
                                onLongClick = onContinueLongClick,
                                onItemFocused = onContinueItemFocused,
                                firstItemFocusRequester = firstRowFocusRequester,
                                onFirstItemAttachedChanged = onCwFirstAttachedChanged,
                                initialScrollIndex = cwSaved.first,
                                initialScrollOffset = cwSaved.second,
                                onSaveScroll = { i, o -> screenMemory?.saveHomeRowScroll(HOME_ROW_CONTINUE, i, o) },
                                onItemSelectedKey = { key, idx ->
                                    focusedCatalogRowIdRef[0] = null
                                    focusedRowOffsetRef[0] = Int.MIN_VALUE
                                    screenMemory?.recordHomeTarget(HOME_ROW_CONTINUE, key, idx)
                                },
                                restoreItemKey = cwRestore?.itemKey,
                                restoreItemIndex = cwRestore?.itemIndex ?: 0,
                                restoreNonce = restoreNonce,
                                isVisible = isVisible,
                                onRestoreConsumed = { screenMemory?.clearHomeRestore() }
                            )
                        }
                    }

                    items(filteredRows, key = { it.id }, contentType = { "carousel" }) { row ->
                        val attachFirstRow = !hasContinueWatching && row.id == filteredRows.firstOrNull()?.id
                        val saved = screenMemory?.getHomeRowScroll(row.id) ?: (0 to 0)
                        val rowRestore = pendingRestore?.takeIf { it.rowKey == row.id }
                        LumaMediaCarouselRow(
                            row = row,
                            isTv = true,
                            cardSize = cardSize,
                            cardShape = cardShape,
                            cardCorner = cardCorner,
                            showPosterLabels = showPosterLabels,
                            readyTitleKeys = readyTitleKeys,
                            watchedMovieIds = watchedMovieIds,
                            fallbackPosterLookup = fallbackPosterLookup,
                            onItemClick = onItemClick,
                            onItemLongClick = onItemLongClick,
                            onItemFocused = onPosterFocused.takeUnless { row.id.startsWith("collection_") },
                            onPreloadNextItems = onPreloadNextItems.takeUnless { row.id.startsWith("collection_") },
                            firstItemFocusRequester = if (attachFirstRow) firstRowFocusRequester else null,
                            onFirstItemAttachedChanged = if (attachFirstRow) onCatFirstAttachedChanged else null,
                            initialScrollIndex = saved.first,
                            initialScrollOffset = saved.second,
                            onSaveScroll = { i, o -> screenMemory?.saveHomeRowScroll(row.id, i, o) },
                            onItemSelectedKey = { key, idx ->
                                focusedCatalogRowIdRef[0] = row.id
                                tvListState.layoutInfo.visibleItemsInfo
                                    .firstOrNull { it.key == row.id }
                                    ?.let { focusedRowOffsetRef[0] = it.offset }
                                screenMemory?.recordHomeTarget(row.id, key, idx)
                            },
                            restoreItemKey = rowRestore?.itemKey,
                            restoreItemIndex = rowRestore?.itemIndex ?: 0,
                            restoreNonce = restoreNonce,
                            isVisible = isVisible,
                            onRestoreConsumed = { screenMemory?.clearHomeRestore() }
                        )
                    }
                }
            }
        } else {
            val phoneListState = screenMemory?.homePhoneListState ?: rememberLazyListState()
            val pendingRestore = screenMemory?.homePendingRestore
            val restoreNonce = screenMemory?.homeRestoreNonce ?: 0
            val topBannerCount = (if (isSafeMode) 1 else 0) + (if (updateBannerRelease != null) 1 else 0)
            val heroItemIndex = topBannerCount
            LaunchedEffect(isVisible, restoreNonce, pendingRestore, filteredRows.size, hasContinueWatching, isTv) {
                val target = pendingRestore ?: return@LaunchedEffect
                if (!isTv) {
                    screenMemory.clearHomeRestore()
                    return@LaunchedEffect
                }
                if (!DetailPlayerReturnPolicy.shouldRunHomeRestore(
                        isTv = true,
                        tabFocusable = isVisible,
                        hasPendingRestore = true
                    )
                ) {
                    return@LaunchedEffect
                }
                withFrameNanos { }
                val hasHeader = (featuredSlides.isNotEmpty() && showHeroBanner) || rows.isEmpty()
                val baseOffset = topBannerCount + (if (hasHeader) 1 else 0)
                when (target.rowKey) {
                    HOME_ROW_HERO -> {
                        if (featuredSlides.isNotEmpty() && showHeroBanner) {
                            val visible = phoneListState.layoutInfo.visibleItemsInfo.any { it.index == heroItemIndex }
                            if (!visible) {
                                phoneListState.scrollToItem(heroItemIndex)
                                withFrameNanos { }
                            }
                            if (target.itemKey == HERO_CTA_DETAILS) {
                                runCatching { heroDetailsCtaFocus.requestFocus() }
                                    .onFailure { runCatching { heroPrimaryCtaFocus.requestFocus() } }
                            } else {
                                runCatching { heroPrimaryCtaFocus.requestFocus() }
                            }
                        }
                        screenMemory.clearHomeRestore()
                    }
                    HOME_ROW_CONTINUE -> {
                        if (hasContinueWatching) {
                            val visible = phoneListState.layoutInfo.visibleItemsInfo.any { it.index == baseOffset }
                            if (!visible) phoneListState.scrollToItem(baseOffset)
                        } else {
                            screenMemory.clearHomeRestore()
                        }
                    }
                    else -> {
                        val rowIdx = filteredRows.indexOfFirst { it.id == target.rowKey }
                        if (rowIdx >= 0) {
                            val verticalIndex = baseOffset + (if (hasContinueWatching) 1 else 0) + rowIdx
                            val visible = phoneListState.layoutInfo.visibleItemsInfo.any { it.index == verticalIndex }
                            if (!visible) phoneListState.scrollToItem(verticalIndex)
                        } else {
                            screenMemory.clearHomeRestore()
                        }
                    }
                }
            }
            val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            HomeEdgeScrolling(isTv, 0.dp, 44.dp) {
                LazyColumn(
                    state = phoneListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = navBarBottom + 104.dp),
                    verticalArrangement = Arrangement.spacedBy(QuernHomeSpacing.rowVerticalGap)
                ) {
                    if (isSafeMode) {
                        item(key = "safe_mode_banner") {
                            HomeSafeModeBanner(
                                onRestartNormally = onRestartNormally,
                                onOpenDiagnosticReport = onOpenDiagnosticReport
                            )
                        }
                    }
                    if (updateBannerRelease != null) {
                        item(key = "update_banner") {
                            HomeUpdateBanner(
                                release = updateBannerRelease,
                                isTv = isTv,
                                onOpenUpdate = onOpenUpdate,
                                onDismiss = onDismissUpdate
                            )
                        }
                    }
                    if (featuredSlides.isNotEmpty() && showHeroBanner) {
                        item(key = "hero") {
                            HomeHeroSection(
                                activeHeroState = activeHeroState,
                                totalSlides = featuredSlides.size,
                                heroHeight = heroHeight,
                                heroAspectRatio = heroAspectRatio,
                                isTv = isTv,
                                onSelect = onItemClick,
                                onResumeDirect = onResumeDirect,
                                continueWatchingByBaseId = continueWatchingByBaseId,
                                onResolveHeroMeta = onResolveHeroMeta,
                                onRefresh = onRefresh,
                                selectedCategory = selectedCategory,
                                onCategorySelected = onSelectCategory,
                                onStepSlide = onStepHeroSlide,
                                firstRowFocusRequester = null,
                                isFirstRowAttached = { false },
                                onHeroFocused = { screenMemory?.recordHomeTarget(HOME_ROW_HERO, HERO_CTA_PRIMARY, 0) },
                                onHeroDetailsFocused = { screenMemory?.recordHomeTarget(HOME_ROW_HERO, HERO_CTA_DETAILS, 1) },
                                primaryCtaFocus = heroPrimaryCtaFocus,
                                detailsCtaFocus = heroDetailsCtaFocus
                            )
                        }
                    } else if (rows.isEmpty()) {
                        item(key = "welcome_empty") {
                            EmptyHomeActions(
                                isTv = isTv,
                                onOpenAddons = onOpenAddons,
                                onOpenServers = onOpenServers,
                                onRefresh = onRefresh
                            )
                        }
                    }

                    if (hasContinueWatching) {
                        item(key = "continue_watching", contentType = "continue_watching") {
                            val cwSaved = screenMemory?.getHomeRowScroll(HOME_ROW_CONTINUE) ?: (0 to 0)
                            val cwRestore = pendingRestore?.takeIf { it.rowKey == HOME_ROW_CONTINUE }
                            ContinueWatchingRow(
                                items = sortedContinueWatching,
                                newBadgesByCardKey = cwNewEpisodeBadges,
                                catalogItemsById = catalogItemsById,
                                isTv = isTv,
                                cardSize = cardSize,
                                onClick = onContinueClick,
                                onLongClick = onContinueLongClick,
                                initialScrollIndex = cwSaved.first,
                                initialScrollOffset = cwSaved.second,
                                onSaveScroll = { i, o -> screenMemory?.saveHomeRowScroll(HOME_ROW_CONTINUE, i, o) },
                                onItemSelectedKey = { key, idx -> screenMemory?.recordHomeTarget(HOME_ROW_CONTINUE, key, idx) },
                                restoreItemKey = cwRestore?.itemKey,
                                restoreItemIndex = cwRestore?.itemIndex ?: 0,
                                restoreNonce = restoreNonce,
                                isVisible = isVisible,
                                onRestoreConsumed = { screenMemory?.clearHomeRestore() }
                            )
                        }
                    }

                    items(filteredRows, key = { it.id }, contentType = { "carousel" }) { row ->
                        val saved = screenMemory?.getHomeRowScroll(row.id) ?: (0 to 0)
                        val rowRestore = pendingRestore?.takeIf { it.rowKey == row.id }
                        LumaMediaCarouselRow(
                            row = row,
                            isTv = isTv,
                            cardSize = cardSize,
                            cardShape = cardShape,
                            cardCorner = cardCorner,
                            showPosterLabels = showPosterLabels,
                            readyTitleKeys = readyTitleKeys,
                            watchedMovieIds = watchedMovieIds,
                            fallbackPosterLookup = fallbackPosterLookup,
                            onItemClick = onItemClick,
                            onItemLongClick = onItemLongClick,
                            onItemFocused = if (isTv && !row.id.startsWith("collection_")) onPosterFocused else null,
                            initialScrollIndex = saved.first,
                            initialScrollOffset = saved.second,
                            onSaveScroll = { i, o -> screenMemory?.saveHomeRowScroll(row.id, i, o) },
                            onItemSelectedKey = { key, idx -> screenMemory?.recordHomeTarget(row.id, key, idx) },
                            restoreItemKey = rowRestore?.itemKey,
                            restoreItemIndex = rowRestore?.itemIndex ?: 0,
                            restoreNonce = restoreNonce,
                            isVisible = isVisible,
                            onRestoreConsumed = { screenMemory?.clearHomeRestore() }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeSafeModeBanner(
    onRestartNormally: () -> Unit,
    onOpenDiagnosticReport: () -> Unit
) {
    val palette = LocalQuernPalette.current
    val layout = LocalQuernLayout.current
    val isCompact = layout == QuernLayoutClass.COMPACT
    val isTv = layout == QuernLayoutClass.TV
    val warnColor = Color(0xFFF59E0B)
    var restartFocused by remember { mutableStateOf(false) }
    var reportFocused by remember { mutableStateOf(false) }
    val pillVertPad = if (isCompact) 10.dp else 6.dp
    val pillHeightMod = if (isCompact) Modifier.heightIn(min = 48.dp) else Modifier

    @Composable
    fun ActionButtons() {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = if (restartFocused) palette.focusRing else palette.accent,
                shape = RoundedCornerShape(999.dp),
                border = if (restartFocused) BorderStroke(1.5.dp, Color.White) else null,
                modifier = pillHeightMod
                    .clip(RoundedCornerShape(999.dp))
                    .tvClickable(
                        onFocusChangedState = { restartFocused = it },
                        onClick = onRestartNormally
                    )
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = pillVertPad)
                ) {
                    Text(
                        text = qString(R.string.safe_mode_restart_normally),
                        color = if (restartFocused) Color.Black else palette.onAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Surface(
                color = if (reportFocused) palette.accent else palette.surface,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(
                    width = if (reportFocused) 1.5.dp else 1.dp,
                    color = if (reportFocused) palette.focusRing else palette.border
                ),
                modifier = pillHeightMod
                    .clip(RoundedCornerShape(999.dp))
                    .tvClickable(
                        onFocusChangedState = { reportFocused = it },
                        onClick = onOpenDiagnosticReport
                    )
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = pillVertPad)
                ) {
                    Text(
                        text = qString(R.string.safe_mode_send_report),
                        color = if (reportFocused) palette.onAccent else LumaTextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }

    Surface(
        color = palette.surfaceElevated.copy(alpha = 0.94f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.5.dp, warnColor.copy(alpha = 0.7f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = QuernHomeSpacing.contentStartPadding(isTv),
                end = QuernHomeSpacing.contentEndPadding(isTv),
                top = if (isTv) 8.dp else 10.dp,
                bottom = 2.dp
            )
    ) {
        if (isCompact) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = warnColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = qString(R.string.safe_mode_banner_message),
                        color = LumaTextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                ActionButtons()
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = warnColor,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = qString(R.string.safe_mode_banner_message),
                    color = LumaTextPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                ActionButtons()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeUpdateBanner(
    release: AvailableUpdate,
    isTv: Boolean,
    onOpenUpdate: (FocusRequester?) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalQuernPalette.current
    val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    val isAr = LocalLayoutDirection.current == LayoutDirection.Rtl
    val parsedNotes = remember(release, isAr) { parseAvailableUpdateNotes(release, isAr) }
    var showWhatsNew by remember(release.version) { mutableStateOf(false) }
    val updateBtnFocus = remember { FocusRequester() }
    val whatsNewFocus = remember { FocusRequester() }
    var pendingWhatsNewFocusReturn by remember { mutableStateOf(false) }
    val windowInfo = LocalWindowInfo.current

    LaunchedEffect(showWhatsNew, windowInfo.isWindowFocused, pendingWhatsNewFocusReturn) {
        if (!isTv || showWhatsNew || !pendingWhatsNewFocusReturn || !windowInfo.isWindowFocused) {
            return@LaunchedEffect
        }
        withFrameNanos { }
        delay(50L)
        if (!showWhatsNew) {
            runCatching { whatsNewFocus.requestFocus() }
            pendingWhatsNewFocusReturn = false
        }
    }

    @Composable
    fun BannerButtons() {
        var updateFocused by remember { mutableStateOf(false) }
        var whatsNewFocused by remember { mutableStateOf(false) }
        var laterFocused by remember { mutableStateOf(false) }
        val pillVertPad = if (isCompact) 10.dp else 5.dp
        val pillHeightMod = if (isCompact) Modifier.heightIn(min = 48.dp) else Modifier

        Surface(
            color = if (updateFocused) palette.focusRing else palette.accent,
            shape = RoundedCornerShape(999.dp),
            border = if (updateFocused) BorderStroke(1.5.dp, Color.White) else null,
            modifier = pillHeightMod
                .focusRequester(updateBtnFocus)
                .clip(RoundedCornerShape(999.dp))
                .tvClickable(
                    onFocusChangedState = { updateFocused = it },
                    onClick = { onOpenUpdate(updateBtnFocus) }
                )
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = pillVertPad)) {
                Text(
                    text = qString(R.string.update_action_view),
                    color = if (updateFocused) Color.Black else palette.onAccent,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        if (parsedNotes.isNotEmpty()) {
            Surface(
                color = if (whatsNewFocused) palette.accent else palette.surface,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(
                    width = if (whatsNewFocused) 1.5.dp else 1.dp,
                    color = if (whatsNewFocused) palette.focusRing else palette.border
                ),
                modifier = pillHeightMod
                    .focusRequester(whatsNewFocus)
                    .clip(RoundedCornerShape(999.dp))
                    .tvClickable(
                        onFocusChangedState = { whatsNewFocused = it },
                        onClick = {
                            pendingWhatsNewFocusReturn = true
                            showWhatsNew = true
                        }
                    )
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = pillVertPad)) {
                    Text(
                        text = qString(R.string.update_action_whats_new),
                        color = if (whatsNewFocused) palette.onAccent else LumaTextPrimary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        Surface(
            color = if (laterFocused) palette.accent else palette.surface,
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(
                width = if (laterFocused) 1.5.dp else 1.dp,
                color = if (laterFocused) palette.focusRing else palette.border
            ),
            modifier = pillHeightMod
                .clip(RoundedCornerShape(999.dp))
                .tvClickable(
                    onFocusChangedState = { laterFocused = it },
                    onClick = onDismiss
                )
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = pillVertPad)) {
                Text(
                    text = qString(R.string.update_action_later),
                    color = if (laterFocused) palette.onAccent else LumaTextSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }

    Surface(
        color = palette.surfaceElevated.copy(alpha = 0.94f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, palette.focusRing.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = QuernHomeSpacing.contentStartPadding(isTv),
                end = QuernHomeSpacing.contentEndPadding(isTv),
                top = if (isTv) 8.dp else 10.dp,
                bottom = 2.dp
            )
    ) {
        if (isCompact) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(palette.focusRing)
                    )
                    Text(
                        text = qString(R.string.update_banner_text, release.version),
                        color = LumaTextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BannerButtons()
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(palette.focusRing)
                )
                Text(
                    text = qString(R.string.update_banner_text, release.version),
                    color = LumaTextPrimary,
                    fontSize = if (isTv) 12.5.sp else 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                BannerButtons()
            }
        }
    }

    if (showWhatsNew && parsedNotes.isNotEmpty()) {
        WhatsNewDialog(
            release = release,
            sections = parsedNotes,
            isTv = isTv,
            updateLabel = qString(R.string.update_action_view),
            onUpdate = {
                pendingWhatsNewFocusReturn = false
                showWhatsNew = false
                onOpenUpdate(updateBtnFocus)
            },
            onLater = {
                pendingWhatsNewFocusReturn = false
                showWhatsNew = false
                onDismiss()
            },
            onDismiss = { showWhatsNew = false }
        )
    }
}

@Composable
private fun HomeAmbientBackdropLayer(
    activeHeroState: StateFlow<Pair<MediaItem, Int>?>,
    ambientAlpha: Float = 1f
) {
    val rootBackdrop = LocalHomeAmbientBackdrop.current
    if (rootBackdrop != null) {
        val owner = remember { Any() }
        DisposableEffect(rootBackdrop, owner) {
            onDispose {
                if (rootBackdrop.value.owner === owner) {
                    rootBackdrop.value = HomeAmbientBackdropState()
                }
            }
        }
        LaunchedEffect(rootBackdrop, activeHeroState, ambientAlpha, owner) {
            activeHeroState.collect { activePair ->
                val item = activePair?.first
                rootBackdrop.value = HomeAmbientBackdropState(
                    imageUrl = item?.backdropUrl ?: item?.posterUrl,
                    alpha = ambientAlpha,
                    owner = owner
                )
            }
        }
        return
    }
    val activePair by activeHeroState.collectAsState()
    val item = activePair?.first
    val imageUrl = item?.backdropUrl ?: item?.posterUrl
    AmbientBlurredBackdrop(imageUrl = imageUrl, alpha = ambientAlpha)
}

private const val HERO_CTA_PRIMARY = "hero_primary"
private const val HERO_CTA_DETAILS = "hero_details"

@Composable
private fun HomeHeroSection(
    activeHeroState: StateFlow<Pair<MediaItem, Int>?>,
    totalSlides: Int,
    heroHeight: Dp,
    heroAspectRatio: Float,
    isTv: Boolean,
    onSelect: (MediaItem) -> Unit,
    onResumeDirect: (WatchProgress) -> Unit,
    continueWatchingByBaseId: Map<String, WatchProgress>,
    onResolveHeroMeta: (suspend (MediaItem) -> MediaItem)?,
    onRefresh: () -> Unit,
    selectedCategory: String,
    onCategorySelected: (String) -> Unit,
    onStepSlide: (Boolean) -> Boolean,
    firstRowFocusRequester: FocusRequester?,
    isFirstRowAttached: () -> Boolean,
    onHeroFocused: (() -> Unit)? = null,
    onHeroDetailsFocused: (() -> Unit)? = null,
    primaryCtaFocus: FocusRequester = remember { FocusRequester() },
    detailsCtaFocus: FocusRequester = remember { FocusRequester() },
    modifier: Modifier = Modifier
) {
    val activePair by activeHeroState.collectAsState()
    val rawItem = activePair?.first ?: return
    val activeDotIndex = (activePair?.second ?: 0) % totalSlides.coerceAtLeast(1)

    // Enrich logo / runtime / genres asynchronously after a calm 380ms dwell so fast scrolling
    // never fires redundant metadata HTTP requests.
    var enrichedItem by remember(rawItem.id, rawItem.type) { mutableStateOf(rawItem) }
    LaunchedEffect(rawItem.id, rawItem.type, onResolveHeroMeta) {
        enrichedItem = rawItem
        if (onResolveHeroMeta != null && (rawItem.logoUrl.isNullOrBlank() || rawItem.runtime.isNullOrBlank())) {
            delay(380L)
            val resolved = runCatching { onResolveHeroMeta(rawItem) }.getOrNull()
            if (resolved != null && resolved.id == rawItem.id) {
                enrichedItem = resolved
            }
        }
    }

    val heroResume = remember(enrichedItem.id, enrichedItem.imdbId, enrichedItem.type, continueWatchingByBaseId) {
        SeriesPlaybackPolicy.resolveHeroResumeState(enrichedItem, continueWatchingByBaseId)
    }

    LumaHeroBanner(
        item = enrichedItem,
        isTv = isTv,
        onSelect = onSelect,
        onRefresh = onRefresh,
        selectedCategory = selectedCategory,
        onCategorySelected = onCategorySelected,
        onStepSlide = onStepSlide,
        firstRowFocusRequester = firstRowFocusRequester,
        isFirstRowAttached = isFirstRowAttached,
        totalSlides = totalSlides,
        activeSlideIndex = activeDotIndex,
        heroHeight = heroHeight,
        heroAspectRatio = heroAspectRatio,
        activeProgress = heroResume?.progress,
        activeResume = heroResume,
        onResumeDirect = onResumeDirect,
        onHeroFocused = onHeroFocused,
        onHeroDetailsFocused = onHeroDetailsFocused,
        primaryCtaFocus = primaryCtaFocus,
        detailsCtaFocus = detailsCtaFocus,
        modifier = modifier
    )
}

private val ContinueCardShape = RoundedCornerShape(16.dp)
private val ContinueOverlayScrim = Brush.verticalGradient(
    colorStops = arrayOf(
        0.00f to Color.Transparent,
        0.34f to Color.Transparent,
        0.68f to Color.Black.copy(alpha = 0.58f),
        1.00f to Color.Black.copy(alpha = 0.90f)
    )
)

@Composable
private fun ContinueWatchingRow(
    items: List<WatchProgress>,
    newBadgesByCardKey: Map<String, String> = emptyMap(),
    catalogItemsById: Map<String, MediaItem> = emptyMap(),
    isTv: Boolean,
    cardSize: CardSizePreset = CardSizePreset.STANDARD,
    onClick: (WatchProgress) -> Unit,
    onLongClick: ((WatchProgress, Int) -> Unit)? = null,
    onItemFocused: ((WatchProgress, Int) -> Unit)? = null,
    firstItemFocusRequester: FocusRequester? = null,
    onFirstItemAttachedChanged: ((Boolean) -> Unit)? = null,
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onSaveScroll: ((Int, Int) -> Unit)? = null,
    onItemSelectedKey: ((String, Int) -> Unit)? = null,
    restoreItemKey: String? = null,
    restoreItemIndex: Int = 0,
    restoreNonce: Int = 0,
    isVisible: Boolean = true,
    onRestoreConsumed: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val density = LocalDensity.current
    val palette = LocalQuernPalette.current
    val strings = LocalQuernStrings.current
    val startPad = QuernHomeSpacing.contentStartPadding(isTv)
    val endPad = QuernHomeSpacing.contentEndPadding(isTv)
    // True 16:9 landscape cards with title/episode/badge overlaid directly on the artwork (no text block below).
    val cwWidth = continueCardWidth(cardSize)
    val cwHeight = cwWidth * (9f / 16f)
    val cwDecodeW = remember(cwWidth, density.density) {
        with(density) { (cwWidth.toPx() * 1.1f).toInt().coerceIn(220, 480) }
    }
    val cwDecodeH = remember(cwHeight, density.density) {
        with(density) { (cwHeight.toPx() * 1.1f).toInt().coerceIn(124, 270) }
    }
    val focusBorderColor = if (palette.isGlossy) palette.focusRing else Color.White
    val focusGlowColor = palette.focusRing

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = strings.continueWatching,
            color = LumaTextPrimary,
            fontSize = if (isTv) 18.sp else 16.sp,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = startPad, end = endPad),
            style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 1f), 4f))
        )

        val cardGap = QuernHomeSpacing.cardHorizontalGap(LocalQuernLayout.current)
        val cwListState = remember {
            LazyListState(
                firstVisibleItemIndex = initialScrollIndex.coerceAtLeast(0),
                firstVisibleItemScrollOffset = initialScrollOffset.coerceAtLeast(0)
            )
        }
        DisposableEffect(cwListState) {
            onDispose {
                onSaveScroll?.invoke(cwListState.firstVisibleItemIndex, cwListState.firstVisibleItemScrollOffset)
            }
        }
        val resolvedRestoreIndex = if (restoreItemKey != null && items.isNotEmpty()) {
            val exact = items.indexOfFirst {
                SeriesPlaybackPolicy.continueWatchingCardKey(it) == restoreItemKey || it.contentId == restoreItemKey
            }
            if (exact >= 0) exact else restoreItemIndex.coerceIn(0, items.lastIndex)
        } else -1
        val restoreRequester = rememberSafeFocusRequester()
        LaunchedEffect(isVisible, restoreNonce, resolvedRestoreIndex, restoreItemKey) {
            if (DetailPlayerReturnPolicy.shouldRunHomeRestore(
                    isTv = isTv,
                    tabFocusable = isVisible,
                    hasPendingRestore = restoreItemKey != null
                ) && resolvedRestoreIndex >= 0
            ) {
                withFrameNanos { }
                val alreadyVisible = cwListState.layoutInfo.visibleItemsInfo.any { it.index == resolvedRestoreIndex }
                if (!alreadyVisible) {
                    cwListState.scrollToItem(resolvedRestoreIndex)
                    withFrameNanos { }
                }
                val ok = restoreRequester.requestFocusWhenAttached(
                    hostView = hostView,
                    timeoutMs = 1_000L
                )
                if (BuildConfig.DEBUG) {
                    Log.d(
                        "QuernFocus",
                        "Home restore target=CW idx=$resolvedRestoreIndex ok=$ok viewHasFocus=${hostView.hasFocus()} attached=${restoreRequester.isAttached}"
                    )
                }
                onRestoreConsumed?.invoke()
            }
        }
        HomeEdgeScrolling(isTv, startPad + cardGap, endPad + cardGap, horizontal = true) {
            LazyRow(
                state = cwListState,
                contentPadding = PaddingValues(
                    start = startPad,
                    end = endPad,
                    top = QuernHomeSpacing.titleToCardsGap(isTv),
                    bottom = QuernHomeSpacing.rowCardsBottomPadding(isTv)
                ),
                horizontalArrangement = Arrangement.spacedBy(cardGap)
            ) {
                itemsIndexed(
                    items,
                    key = { _, progress -> SeriesPlaybackPolicy.continueWatchingCardKey(progress) },
                    contentType = { _, _ -> "cw_card" }
                ) { index, progress ->
                    val cardKey = SeriesPlaybackPolicy.continueWatchingCardKey(progress)
                    val isFirst = index == 0
                    val isRestoreTarget = index == resolvedRestoreIndex
                    if (isFirst && firstItemFocusRequester != null && onFirstItemAttachedChanged != null) {
                        DisposableEffect(progress.contentId) {
                            onDispose { onFirstItemAttachedChanged(false) }
                        }
                    }
                    var focused by remember { mutableStateOf(false) }
                    val focusProgress = animateFloatAsState(
                        targetValue = if (focused) 1f else 0f,
                        animationSpec = tween(150, easing = FastOutSlowInEasing),
                        label = "cwFocus"
                    )
                    val isArabicUi = LocalLayoutDirection.current == LayoutDirection.Rtl
                    val subLabel = progress.homeCardLabel()?.let { formatEpisodeTagForDisplay(it, isArabicUi) }
                    val catalogMatch = catalogItemsById[SeriesPlaybackPolicy.continueWatchingTitleId(progress)]
                    val cwCandidates = remember(
                        progress.backdropUrl,
                        progress.posterUrl,
                        catalogMatch?.backdropUrl,
                        catalogMatch?.posterUrl
                    ) {
                        PosterArtworkResolver.resolveContinueWatchingImageCandidates(
                            backdropUrl = progress.backdropUrl,
                            posterUrl = progress.posterUrl,
                            catalogFallbackBackdropUrl = catalogMatch?.backdropUrl,
                            catalogFallbackPosterUrl = catalogMatch?.posterUrl
                        )
                    }
                    var cwCandidateIndex by remember(progress.contentId, cwCandidates) { mutableIntStateOf(0) }
                    val activeCwUrl = cwCandidates.getOrNull(cwCandidateIndex)
                    val imgReq = remember(activeCwUrl, cwDecodeW, cwDecodeH) {
                        if (activeCwUrl == null) null else {
                            ImageRequest.Builder(context).data(activeCwUrl).size(cwDecodeW, cwDecodeH).crossfade(false).build()
                        }
                    }

                    // Stable modifier chain (no conditional Modifier.border before tvClickable) so the
                    // remembered FocusRequester never detaches when focus leaves this card.
                    Box(
                        modifier = Modifier
                            .then(
                                if (isFirst && firstItemFocusRequester != null) {
                                    Modifier
                                        .focusRequester(firstItemFocusRequester)
                                        .onGloballyPositioned { coords ->
                                            onFirstItemAttachedChanged?.invoke(coords.isAttached)
                                        }
                                } else Modifier
                            )
                            .then(if (isRestoreTarget) Modifier.safeFocusRequester(restoreRequester) else Modifier)
                            .width(cwWidth)
                            .aspectRatio(16f / 9f)
                            .zIndex(if (focused) 10f else 0f)
                            .graphicsLayer {
                                val s = 1f + 0.06f * focusProgress.value
                                scaleX = s
                                scaleY = s
                            }
                            .clip(ContinueCardShape)
                            .background(palette.glassElevated)
                            .drawWithCache {
                                val outline = ContinueCardShape.createOutline(size, layoutDirection, this)
                                val thick = 2.dp.toPx()
                                val glowWidth = 7.dp.toPx()
                                onDrawWithContent {
                                    drawContent()
                                    val p = focusProgress.value
                                    if (p > 0.01f) {
                                        drawOutline(
                                            outline = outline,
                                            color = focusGlowColor.copy(alpha = 0.28f * p),
                                            style = Stroke(width = glowWidth * p)
                                        )
                                        drawOutline(
                                            outline = outline,
                                            color = focusBorderColor.copy(alpha = p),
                                            style = Stroke(width = 2f * thick * p)
                                        )
                                    }
                                }
                            }
                            .tvClickable(
                                onFocusChangedState = { focused = it },
                                onFocused = {
                                    onSaveScroll?.invoke(cwListState.firstVisibleItemIndex, cwListState.firstVisibleItemScrollOffset)
                                    onItemSelectedKey?.invoke(cardKey, index)
                                    onItemFocused?.invoke(progress, index)
                                },
                                onLongClick = onLongClick?.let { cb -> { cb(progress, index) } },
                                onClick = {
                                    onSaveScroll?.invoke(cwListState.firstVisibleItemIndex, cwListState.firstVisibleItemScrollOffset)
                                    onItemSelectedKey?.invoke(cardKey, index)
                                    onClick(progress)
                                }
                            )
                    ) {
                        if (imgReq != null) {
                            AsyncImage(
                                model = imgReq,
                                contentDescription = progress.title,
                                contentScale = ContentScale.Crop,
                                onError = { cwCandidateIndex++ },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(ContinueOverlayScrim)
                        )

                        val newEpTag = newBadgesByCardKey[cardKey]
                        if (newEpTag != null) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(start = 8.dp, top = 8.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(palette.accent)
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = qString(R.string.cw_new_episode_badge, newEpTag),
                                    color = palette.onAccent,
                                    fontSize = 9.5.sp,
                                    lineHeight = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }

                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(start = 10.dp, end = 10.dp, bottom = 9.dp)
                        ) {
                            Text(
                                text = progress.title,
                                color = Color.White,
                                fontSize = 12.sp,
                                lineHeight = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (subLabel != null) {
                                Text(
                                    text = subLabel,
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 9.5.sp,
                                    lineHeight = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Thin accent progress bar pinned to the bottom edge
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .align(Alignment.BottomCenter)
                                .background(Color.White.copy(alpha = 0.22f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progress.progressFraction.coerceIn(0.05f, 1f))
                                    .fillMaxHeight()
                                    .background(palette.focusRing)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Static low-cost skeleton layout matching the exact final sizes of the 75% Hero, 16:9 Continue
 * Watching row, and 2:3 poster rows while Home catalogs load (no continuous full-screen shimmer).
 */
@Composable
private fun HomeSkeletonScreen(
    isTv: Boolean,
    heroHeight: Dp,
    cardSize: CardSizePreset,
    cardShape: CardShapePreset,
    cardCorner: CardCornerPreset
) {
    val palette = LocalQuernPalette.current
    val startPad = QuernHomeSpacing.contentStartPadding(isTv)
    val endPad = QuernHomeSpacing.contentEndPadding(isTv)
    val cardGap = QuernHomeSpacing.cardHorizontalGap(LocalQuernLayout.current)
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val baseWidth = QuernHomeSpacing.posterWidth(cardSize, LocalQuernLayout.current, screenWidthDp)
    val posterWidth = if (cardShape == CardShapePreset.LANDSCAPE) (baseWidth * 1.45f).toInt().dp else baseWidth.dp
    val posterCorner = remember(cardCorner) { RoundedCornerShape(cardCorner.radiusDp.dp) }
    val fill = palette.surfaceElevated.copy(alpha = 0.34f)
    val fillStrong = palette.surfaceElevated.copy(alpha = 0.48f)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        userScrollEnabled = false,
        contentPadding = PaddingValues(top = 0.dp, bottom = 44.dp),
        verticalArrangement = Arrangement.spacedBy(QuernHomeSpacing.rowVerticalGap)
    ) {
        // Hero skeleton matching heroHeight
        item(key = "sk_hero") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPad, end = endPad, top = 8.dp)
                    .height(heroHeight)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.035f))
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            ) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = startPad, end = endPad, bottom = if (isTv) 16.dp else if (
                            LocalQuernLayout.current == QuernLayoutClass.COMPACT
                        ) 34.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(Modifier.width(if (isTv) 240.dp else 180.dp).height(if (isTv) 34.dp else 26.dp).clip(RoundedCornerShape(8.dp)).background(fillStrong))
                    Box(Modifier.width(if (isTv) 180.dp else 140.dp).height(14.dp).clip(RoundedCornerShape(6.dp)).background(fill))
                    Box(Modifier.width(if (isTv) 340.dp else 250.dp).height(12.dp).clip(RoundedCornerShape(6.dp)).background(fill))
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.width(120.dp).height(34.dp).clip(RoundedCornerShape(999.dp)).background(fillStrong))
                }
            }
        }
        // Continue Watching 16:9 skeleton row
        item(key = "sk_cw") {
            val cwWidth = continueCardWidth(cardSize)
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(Modifier.padding(start = startPad).width(150.dp).height(16.dp).clip(RoundedCornerShape(6.dp)).background(fillStrong))
                Spacer(Modifier.height(QuernHomeSpacing.titleToCardsGap(isTv)))
                Row(
                    modifier = Modifier.padding(
                        start = startPad,
                        end = endPad,
                        bottom = QuernHomeSpacing.rowCardsBottomPadding(isTv)
                    ),
                    horizontalArrangement = Arrangement.spacedBy(cardGap)
                ) {
                    repeat(if (isTv) 5 else 3) {
                        Box(Modifier.width(cwWidth).aspectRatio(16f / 9f).clip(ContinueCardShape).background(fill))
                    }
                }
            }
        }
        // Poster skeleton rows matching exact cardWidth + aspectRatio
        items(2, key = { "sk_row_$it" }) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(Modifier.padding(start = startPad).width(180.dp).height(16.dp).clip(RoundedCornerShape(6.dp)).background(fillStrong))
                Spacer(Modifier.height(QuernHomeSpacing.titleToCardsGap(isTv)))
                Row(
                    modifier = Modifier.padding(
                        start = startPad,
                        end = endPad,
                        bottom = QuernHomeSpacing.rowCardsBottomPadding(isTv)
                    ),
                    horizontalArrangement = Arrangement.spacedBy(cardGap)
                ) {
                    repeat(if (isTv) 9 else 4) {
                        Column(modifier = Modifier.width(posterWidth)) {
                            Box(Modifier.fillMaxWidth().aspectRatio(cardShape.aspectRatio).clip(posterCorner).background(fill))
                            Column(
                                modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(1.dp)
                            ) {
                                Box(Modifier.fillMaxWidth(0.78f).height(13.dp).clip(RoundedCornerShape(4.dp)).background(fill))
                                Box(Modifier.fillMaxWidth(0.28f).height(11.dp).clip(RoundedCornerShape(4.dp)).background(fill))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun continueCardWidth(cardSize: CardSizePreset = CardSizePreset.STANDARD): Dp {
    val layout = LocalQuernLayout.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val sizeDelta = cardSize.phoneWidthDp - CardSizePreset.STANDARD.phoneWidthDp
    return when (layout) {
        QuernLayoutClass.TV -> 196.dp
        QuernLayoutClass.WIDE -> {
            val base = if (screenWidthDp >= 800) 216 else 160
            (base + sizeDelta * 1.4f).dp.coerceIn(144.dp, 280.dp)
        }
        QuernLayoutClass.COMPACT -> (screenWidthDp * 0.73f + sizeDelta).dp.coerceIn(210.dp, 340.dp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyHomeActions(
    isTv: Boolean,
    onOpenAddons: () -> Unit,
    onOpenServers: () -> Unit,
    onRefresh: () -> Unit
) {
    val palette = LocalQuernPalette.current
    val isTvDevice = isTvHardware(LocalContext.current)
    var addBtnFocused by remember { mutableStateOf(false) }
    var settingsBtnFocused by remember { mutableStateOf(false) }
    var refreshFocused by remember { mutableStateOf(false) }

    Surface(
        color = palette.glassSurface,
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier
            .fillMaxWidth()
            .frostedSheen(cornerRadius = 22.dp, intensity = 0.7f)
            .padding(horizontal = if (isTv) 32.dp else 16.dp, vertical = if (isTv) 28.dp else 18.dp)
    ) {
        Row(
            modifier = Modifier.padding(if (isTv) 28.dp else 20.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = qString(R.string.first_run_title),
                    color = LumaTextPrimary,
                    fontSize = if (isTv) 26.sp else 21.sp,
                    fontWeight = FontWeight.Black
                )
                Text(
                    text = qString(if (isTvDevice) R.string.first_run_subtitle else R.string.first_run_subtitle_phone),
                    color = LumaTextSecondary,
                    fontSize = if (isTv) 14.sp else 13.sp,
                    lineHeight = 20.sp
                )
                Spacer(Modifier.height(4.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = if (addBtnFocused) Color.White else palette.accent,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(
                            width = if (addBtnFocused) 2.5.dp else 1.dp,
                            color = if (addBtnFocused) palette.focusRing else palette.accent
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .tvClickable(
                                onFocusChangedState = { addBtnFocused = it },
                                onClick = onOpenAddons
                            )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Default.Extension,
                                contentDescription = null,
                                tint = if (addBtnFocused) Color.Black else palette.onAccent,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = qString(if (isTvDevice) R.string.first_run_add_addon else R.string.first_run_add_addon_phone),
                                color = if (addBtnFocused) Color.Black else palette.onAccent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Surface(
                        color = if (settingsBtnFocused) palette.accent else palette.surfaceElevated,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(
                            width = if (settingsBtnFocused) 2.5.dp else 1.dp,
                            color = if (settingsBtnFocused) palette.focusRing else palette.border
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .tvClickable(
                                onFocusChangedState = { settingsBtnFocused = it },
                                onClick = onOpenServers
                            )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.CloudQueue,
                                contentDescription = null,
                                tint = if (settingsBtnFocused) palette.onAccent else LumaTextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = qString(R.string.first_run_open_services),
                                color = if (settingsBtnFocused) palette.onAccent else LumaTextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .compactTouchTarget().size(40.dp)
                            .clip(CircleShape)
                            .background(if (refreshFocused) palette.accent else palette.surfaceElevated)
                            .border(
                                width = if (refreshFocused) 2.dp else 1.dp,
                                color = if (refreshFocused) palette.focusRing else palette.border,
                                shape = CircleShape
                            )
                            .tvClickable(
                                onFocusChangedState = { refreshFocused = it },
                                onClick = onRefresh
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = qString(R.string.a11y_refresh),
                            tint = if (refreshFocused) palette.onAccent else Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

        }
    }
}

@Composable
internal fun HomeEmptyTvQr(
    signedIn: Boolean,
    signInQr: @Composable (FocusRequester) -> Unit,
    addonQr: @Composable () -> Unit,
    onOpenAddons: () -> Unit
) {
    val entryRequester = remember(signedIn) { FocusRequester() }
    val focusMemory = LocalContentFocusMemory.current
    DisposableEffect(focusMemory, entryRequester) {
        val entry: () -> Boolean = {
            runCatching { entryRequester.requestFocus(); true }.getOrDefault(false)
        }
        focusMemory?.fallbackEntry = entry
        onDispose {
            if (focusMemory?.fallbackEntry === entry) focusMemory.fallbackEntry = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.widthIn(max = 620.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (signedIn) {
                addonQr()
                SelectablePillOption(
                    label = qString(R.string.first_run_manage_addons),
                    selected = false,
                    modifier = Modifier.focusRequester(entryRequester),
                    onClick = onOpenAddons
                )
            } else {
                signInQr(entryRequester)
                Text(
                    text = qString(R.string.home_qr_after_sign_in),
                    color = LumaTextSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
    LaunchedEffect(entryRequester) {
        withFrameNanos { }
        runCatching { entryRequester.requestFocus() }
    }
}
