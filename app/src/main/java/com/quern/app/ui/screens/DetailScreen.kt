package com.quern.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import kotlin.math.roundToInt
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import com.quern.app.ui.components.DetailScrimTransformation
import com.quern.app.ui.components.LocalQuernLayout
import com.quern.app.ui.components.QuernLayoutClass
import com.quern.app.ui.components.upgradeTmdbBackdropUrl
import com.quern.app.BuildConfig
import com.quern.app.R
import com.quern.app.data.DiscoveryAndLanguageHelper
import com.quern.app.data.DeviceSourceFilter
import com.quern.app.data.HonestSourceInfo
import com.quern.app.data.OutTodayPolicy
import com.quern.app.data.SeriesSourceMatcher
import com.quern.app.data.SourceDisplayParser
import com.quern.app.data.SourceSecondaryChip
import com.quern.app.data.SourceSelectionReason
import com.quern.app.data.SourceStreamGuard
import com.quern.app.data.WatchedPolicy
import com.quern.app.domain.model.CardCornerPreset
import com.quern.app.domain.model.CardShapePreset
import com.quern.app.domain.model.CardSizePreset
import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.SourceSelectionMode
import com.quern.app.domain.model.StreamSource
import com.quern.app.ui.DetailUiState
import com.quern.app.ui.DetailsBackStackEntry
import com.quern.app.ui.components.AmbientBlurredBackdrop
import com.quern.app.ui.components.HERO_DECODE_HEIGHT_PX
import com.quern.app.ui.components.bidiIsolate
import com.quern.app.ui.components.HERO_DECODE_WIDTH_PX
import com.quern.app.ui.components.HeroMeltTransformation
import com.quern.app.ui.components.HomeEdgeScrolling
import com.quern.app.ui.components.LumaBadgeChip
import com.quern.app.ui.components.LumaPosterCard
import com.quern.app.ui.components.QuernAlertDialog
import com.quern.app.ui.components.QuernHomeSpacing
import com.quern.app.ui.DetailPlayerReturnPolicy
import com.quern.app.ui.DetailPlayerReturnTarget
import com.quern.app.ui.components.SafeFocusRequester
import com.quern.app.ui.components.rememberSafeFocusRequester
import com.quern.app.ui.components.safeFocusRequester
import kotlinx.coroutines.withTimeoutOrNull
import com.quern.app.ui.components.tvClickable
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LocalQuernResources
import com.quern.app.ui.theme.LumaAmber
import com.quern.app.ui.theme.LumaGlassBorder
import com.quern.app.ui.theme.LumaGlassFillStrong
import com.quern.app.ui.theme.LumaGreen
import com.quern.app.ui.theme.LumaRose
import com.quern.app.ui.theme.LumaTextSecondary
import com.quern.app.ui.theme.qPlural
import com.quern.app.ui.theme.qString
import com.quern.app.ui.theme.toWesternDigits
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

private const val FILTER_ALL = "__ALL__"
private const val FILTER_4K = "__4K__"
private const val FILTER_CACHED = "__CACHED__"

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DetailScreen(
    state: DetailUiState,
    isFavorite: Boolean,
    isTv: Boolean,
    cardSize: CardSizePreset = CardSizePreset.STANDARD,
    cardShape: CardShapePreset = CardShapePreset.PORTRAIT,
    cardCorner: CardCornerPreset = CardCornerPreset.ROUNDED,
    showPosterLabels: Boolean = true,
    hideEpisodeSpoilers: Boolean = false,
    watchedEpisodeIds: Set<String> = emptySet(),
    watchedMovieIds: Set<String> = emptySet(),
    episodeProgressMap: Map<String, Float> = emptyMap(),
    seriesContinueWatchingCard: com.quern.app.domain.model.WatchProgress? = null,
    pendingRestore: DetailsBackStackEntry? = null,
    restoreNonce: Int = 0,
    onRestoreConsumed: () -> Unit = {},
    playerReturnEpisodeId: String? = null,
    playerReturnNonce: Int = 0,
    onPlayerReturnConsumed: () -> Unit = {},
    onRememberPlaybackOrigin: (String?) -> Unit = {},
    onRegisterEntryFocus: ((SafeFocusRequester?) -> Unit)? = null,
    onBack: () -> Unit,
    onOpenRelatedItem: (MediaItem, DetailsBackStackEntry) -> Unit = { _, _ -> },
    onRelatedItemLongClick: ((MediaItem, DetailsBackStackEntry) -> Unit)? = null,
    onToggleFavorite: (MediaItem) -> Unit,
    onToggleMovieWatched: (MediaItem, Boolean) -> Unit = { _, _ -> },
    onToggleEpisodeWatched: (Episode, Boolean) -> Unit = { _, _ -> },
    onToggleSeasonWatched: (Int, Boolean) -> Unit = { _, _ -> },
    onToggleSeriesWatched: (Boolean) -> Unit = {},
    onSelectSeason: (Int) -> Unit,
    onSelectEpisode: (Episode) -> Unit,
    onRetryLoadDetail: () -> Unit = {},
    sourceSelectionMode: SourceSelectionMode = SourceSelectionMode.CHOOSE_SOURCE,
    onPlayStream: (StreamSource, startOver: Boolean) -> Unit,
    onPlayBestSource: (startOver: Boolean, onNoPlayableSource: () -> Unit) -> Unit = { _, onNoPlayableSource ->
        onNoPlayableSource()
    },
    onCancelBestSourceSearch: () -> Unit = {},
    onCastClick: (String, Int?, DetailsBackStackEntry) -> Unit = { _, _, _ -> },
    onDebugTestFailover: ((onNoPlayableSource: () -> Unit) -> Unit)? = null
) {
    val palette = LocalQuernPalette.current
    val context = LocalContext.current
    val detail = state.detail
    if (detail == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = palette.focusRing)
        }
        return
    }

    val item = detail.item
    val trailerUrl = detail.trailerUrl?.takeIf { it.isNotBlank() }
        ?: "https://www.youtube.com/results?search_query=${Uri.encode("${item.title} ${item.year.orEmpty()} official trailer")}"
    val openTrailer: (String) -> Unit = { url ->
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
    }
    var showStreamsOverlay by remember(item.id) { mutableStateOf(false) }
    var streamFilter by remember(item.id) { mutableStateOf(FILTER_ALL) }
    var pendingStartOver by remember(item.id) { mutableStateOf(false) }
    var searchingEpisodeId by remember(item.id) { mutableStateOf<String?>(null) }
    var streamsReturnTarget by remember(item.id) { mutableStateOf<StreamsReturnTarget?>(null) }
    var pendingStreamsReturn by remember(item.id) { mutableStateOf(false) }

    val closeStreamsOverlay: () -> Unit = {
        pendingStartOver = false
        showStreamsOverlay = false
        if (streamsReturnTarget != null) {
            pendingStreamsReturn = true
        }
    }

    LaunchedEffect(state.isFindingBestSource) {
        if (!state.isFindingBestSource) {
            searchingEpisodeId = null
        }
    }

    BackHandler(enabled = showStreamsOverlay) {
        closeStreamsOverlay()
    }

    BackHandler(enabled = !showStreamsOverlay && state.isFindingBestSource) {
        searchingEpisodeId = null
        onCancelBestSourceSearch()
    }

    val isEpisodicTitle = detail.isEpisodic
    val shouldStartDirectlyForPlay =
        sourceSelectionMode == SourceSelectionMode.AUTO_PLAY_BEST ||
            (isEpisodicTitle && state.hasRememberedSeriesSource)
    val shouldStartDirectlyForEpisode =
        sourceSelectionMode == SourceSelectionMode.AUTO_PLAY_BEST ||
            state.hasRememberedSeriesSource

    val playFromOverlay: (StreamSource) -> Unit = { stream ->
        val startOver = pendingStartOver
        pendingStartOver = false
        onPlayStream(stream, startOver)
    }

    val providerTabs = remember(state.streams) {
        val providers = state.streams.map { it.providerName.trim() }.filter { it.isNotBlank() }.distinct()
        buildList {
            add(FILTER_ALL)
            addAll(providers)
            if (state.streams.any { it.title.contains("4K", true) || it.title.contains("2160", true) }) add(FILTER_4K)
            if (state.streams.any { it.isCached }) add(FILTER_CACHED)
        }
    }

    val filteredStreams = remember(state.streams, streamFilter) {
        when (streamFilter) {
            FILTER_ALL -> state.streams
            FILTER_4K -> state.streams.filter { s ->
                s.qualityBadges.any { it.contains("4K", true) } || s.title.contains("4K", true) || s.title.contains("2160", true)
            }
            FILTER_CACHED -> state.streams.filter { it.isCached }
            else -> state.streams.filter { it.providerName.equals(streamFilter, ignoreCase = true) }
        }
    }
    val suspectStreamIds = remember(state.streams) {
        SourceStreamGuard.findSuspectSourceIds(state.streams)
    }

    val artworkUrl = item.backdropUrl ?: item.posterUrl
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val isCompactDetail = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    val useFullScreenBackdrop = !isCompactDetail

    val fullBackdropReq = remember(artworkUrl, useFullScreenBackdrop, isRtl) {
        if (!useFullScreenBackdrop || artworkUrl.isNullOrBlank()) null else {
            val dm = context.resources.displayMetrics
            val targetW = dm.widthPixels.coerceIn(720, 1920)
            val targetH = dm.heightPixels.coerceIn(405, 1080)
            ImageRequest.Builder(context)
                .data(upgradeTmdbBackdropUrl(artworkUrl, targetW))
                .size(targetW, targetH)
                .precision(Precision.INEXACT)
                .transformations(DetailScrimTransformation(isRtl = isRtl))
                // Release full-screen bitmap immediately when Details closes (disk cache still avoids re-fetching).
                .memoryCachePolicy(CachePolicy.DISABLED)
                .diskCachePolicy(CachePolicy.ENABLED)
                .crossfade(true)
                .build()
        }
    }
    val compactDetailMelt = remember(isCompactDetail, isRtl) {
        if (!isCompactDetail) null else HeroMeltTransformation(
            aspectBucket = 16,
            fadeStartEdge = true,
            isRtl = isRtl,
            bottomFadeStart = 0.44f,
            startFadeEnd = 0.48f,
            bakeTextShadow = true,
            textShadowCenterY = 0.48f,
            textShadowRadiusFrac = 0.85f,
            bakeTopWhisper = false
        )
    }
    val compactBackdropReq = remember(artworkUrl, compactDetailMelt) {
        if (compactDetailMelt == null || artworkUrl.isNullOrBlank()) null else {
            ImageRequest.Builder(context)
                .data(artworkUrl)
                .size(HERO_DECODE_WIDTH_PX, HERO_DECODE_HEIGHT_PX)
                .precision(Precision.INEXACT)
                .transformations(compactDetailMelt)
                .crossfade(true)
                .build()
        }
    }

    val formattedRuntime = remember(detail.runtime) {
        formatRuntimeReadable(detail.runtime)
    }

    // Lightweight open-to-content perf telemetry (zero per-frame work, debug builds only).
    val perfLoggedFlags = remember(state.sessionId) { BooleanArray(5) }
    if (BuildConfig.DEBUG && !perfLoggedFlags[0] && state.openedAtMs > 0L) {
        perfLoggedFlags[0] = true
        Log.d("QuernDetailPerf", "firstComposition=${SystemClock.elapsedRealtime() - state.openedAtMs}ms id=${item.id}")
    }
    LaunchedEffect(state.sessionId, state.isLoading) {
        if (BuildConfig.DEBUG && !state.isLoading && !perfLoggedFlags[2] && state.openedAtMs > 0L) {
            perfLoggedFlags[2] = true
            Log.d("QuernDetailPerf", "metaLoaded=${SystemClock.elapsedRealtime() - state.openedAtMs}ms id=${item.id}")
        }
    }
    LaunchedEffect(state.sessionId, detail.cast.size) {
        if (BuildConfig.DEBUG && detail.cast.isNotEmpty() && !perfLoggedFlags[3] && state.openedAtMs > 0L) {
            perfLoggedFlags[3] = true
            Log.d("QuernDetailPerf", "castVisible=${SystemClock.elapsedRealtime() - state.openedAtMs}ms n=${detail.cast.size} id=${item.id}")
        }
    }
    LaunchedEffect(state.sessionId, detail.episodes.size) {
        if (BuildConfig.DEBUG && detail.episodes.isNotEmpty() && !perfLoggedFlags[4] && state.openedAtMs > 0L) {
            perfLoggedFlags[4] = true
            Log.d(
                "QuernDetailPerf",
                "episodesVisible=${SystemClock.elapsedRealtime() - state.openedAtMs}ms source=${state.episodesSource} n=${detail.episodes.size} id=${item.id}"
            )
        }
    }

    // Transparent root (pure black with AMOLED); falls back to QuernApp's ProfileBackgroundLayer when artworkUrl is null.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (palette.amoled) Modifier.background(Color.Black) else Modifier)
    ) {
        if (useFullScreenBackdrop) {
            // Instant first-frame backdrop from Home's memory-cached 48x27 AmbientBlurredBackdrop;
            // sharp 1920x1080 DetailScrimTransformation fades in on top without keeping the big bitmap in RAM.
            if (!artworkUrl.isNullOrBlank()) {
                AmbientBlurredBackdrop(imageUrl = artworkUrl)
            }
            if (fullBackdropReq != null) {
                AsyncImage(
                    model = fullBackdropReq,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    onSuccess = {
                        if (BuildConfig.DEBUG && !perfLoggedFlags[1] && state.openedAtMs > 0L) {
                            perfLoggedFlags[1] = true
                            Log.d("QuernDetailPerf", "backdropVisible=${SystemClock.elapsedRealtime() - state.openedAtMs}ms id=${item.id}")
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            // Compact phones keep their blurred ambient backdrop + melted top artwork layout.
            AmbientBlurredBackdrop(imageUrl = artworkUrl)
        }

        AnimatedContent(
            targetState = showStreamsOverlay,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(130)) },
            label = "detailStageAnim"
        ) { inStreamsStage ->
            if (inStreamsStage) {
                // =========================================================================
                // STAGE 2: SPLIT-SCREEN CINEMA STREAM SELECTOR (All • one tab per installed addon)
                // =========================================================================
                val firstStreamFocus = remember { FocusRequester() }
                val allFilterFocus = remember { FocusRequester() }
                // Not keyed on the filter: pressing a filter pill must leave focus on the pill.
                val focusEpoch = "${item.id}|${state.selectedEpisode?.id.orEmpty()}"
                var focusedFirstOnce by remember(focusEpoch) { mutableStateOf(false) }
                var userMovedInStreams by remember(focusEpoch) { mutableStateOf(false) }

                LaunchedEffect(focusEpoch, filteredStreams.isNotEmpty()) {
                    if (!isTv) return@LaunchedEffect
                    withFrameNanos { }
                    if (filteredStreams.isNotEmpty()) {
                        if (!focusedFirstOnce && !userMovedInStreams) {
                            focusedFirstOnce = true
                            runCatching { firstStreamFocus.requestFocus() }
                        }
                    } else if (!userMovedInStreams) {
                        runCatching { allFilterFocus.requestFocus() }
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithCache {
                                val rtl = layoutDirection == LayoutDirection.Rtl
                                val brush = Brush.horizontalGradient(
                                    colorStops = arrayOf(
                                        0.0f to Color.Black.copy(alpha = 0.24f),
                                        0.45f to Color.Black.copy(alpha = 0.42f),
                                        1.0f to Color.Black.copy(alpha = 0.72f)
                                    ),
                                    startX = if (rtl) size.width else 0f,
                                    endX = if (rtl) 0f else size.width
                                )
                                onDrawBehind { drawRect(brush) }
                            }
                    )

                    if (isTv) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            // Left Column (37%): Dramatic Title + Metadata + Series Picker
                            Box(
                                modifier = Modifier
                                    .weight(0.37f)
                                    .fillMaxHeight()
                                    .padding(horizontal = 24.dp, vertical = 20.dp)
                            ) {
                                Row(
                                    modifier = Modifier.align(Alignment.TopStart),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    DetailCircleButton(
                                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = qString(R.string.detail_back),
                                        onClick = closeStreamsOverlay
                                    )
                                    DetailCircleButton(
                                        icon = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                        contentDescription = qString(R.string.detail_favorite),
                                        tintOverride = if (isFavorite) LumaRose else null,
                                        onClick = { onToggleFavorite(item) }
                                    )
                                }

                                Column(
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .fillMaxWidth()
                                ) {
                                    Text(
                                        text = item.title.uppercase(),
                                        color = Color.White,
                                        fontSize = 36.sp,
                                        lineHeight = 40.sp,
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = 1.2.sp,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        item.rating?.let {
                                            ImdbInlineBadge(it)
                                        }
                                        item.year?.let {
                                            Text("•  $it", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                                        }
                                        formattedRuntime?.let {
                                            Text("•  $it", color = LumaGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }

                                    state.selectedEpisode?.let { ep ->
                                        val safeSelectedEpTitle = SpoilerShieldPolicy.safeEpisodeTitle(
                                            hideSpoilers = hideEpisodeSpoilers,
                                            episodeId = ep.id,
                                            episodeNumber = ep.episodeNumber,
                                            originalTitle = ep.title,
                                            watchedEpisodeIds = watchedEpisodeIds,
                                            isArabic = isRtl
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            text = "${qString(R.string.episode_short_tag, ep.seasonNumber, ep.episodeNumber)} • $safeSelectedEpTitle",
                                            color = palette.focusRing,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                if (detail.seasons.isNotEmpty()) {
                                    Column(
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            items(detail.seasons) { season ->
                                                DetailFilterPill(
                                                    label = qString(R.string.season_short_tag, season),
                                                    selected = season == state.selectedSeason,
                                                    onClick = { onSelectSeason(season) }
                                                )
                                            }
                                        }
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            itemsIndexed(
                                                detail.episodesForSeason(state.selectedSeason),
                                                key = { idx, ep -> "${ep.id}_$idx" }
                                            ) { _, ep ->
                                                DetailFilterPill(
                                                    label = qString(R.string.episode_only_tag, ep.episodeNumber),
                                                    selected = ep.id == state.selectedEpisode?.id,
                                                    onClick = { onSelectEpisode(ep) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Right Translucent Streams Panel (63%)
                            StreamsPanelCard(
                                providerTabs = providerTabs,
                                streamFilter = streamFilter,
                                onFilterSelected = { streamFilter = it },
                                filteredStreams = filteredStreams,
                                suspectStreamIds = suspectStreamIds,
                                bestSourceId = state.bestSourceId,
                                matchedSourceId = state.matchedSourceId,
                                bestSourceReason = state.bestSourceReason,
                                deviceSourceFilter = state.deviceSourceFilter,
                                isLoadingStreams = state.isLoadingStreams,
                                resolvingStreamId = state.resolvingStreamId,
                                subtitlesCount = state.subtitles.size,
                                statusMessage = state.statusMessage,
                                allFilterFocus = allFilterFocus,
                                firstStreamFocus = firstStreamFocus,
                                onUserNavigated = { userMovedInStreams = true },
                                onPlayStream = playFromOverlay,
                                modifier = Modifier
                                    .weight(0.63f)
                                    .fillMaxHeight()
                                    .padding(top = 14.dp, bottom = 14.dp, end = 16.dp)
                            )
                        }
                    } else {
                        // Phone Stage 2: Full-screen streams sheet
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xEB080A0F))
                                .navigationBarsPadding()
                                .padding(horizontal = 14.dp, vertical = 14.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                DetailCircleButton(Icons.AutoMirrored.Filled.ArrowBack, qString(R.string.detail_back), onClick = closeStreamsOverlay)
                                Text(item.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.height(10.dp))
                            StreamsPanelCard(
                                providerTabs = providerTabs,
                                streamFilter = streamFilter,
                                onFilterSelected = { streamFilter = it },
                                filteredStreams = filteredStreams,
                                suspectStreamIds = suspectStreamIds,
                                bestSourceId = state.bestSourceId,
                                matchedSourceId = state.matchedSourceId,
                                bestSourceReason = state.bestSourceReason,
                                deviceSourceFilter = state.deviceSourceFilter,
                                isLoadingStreams = state.isLoadingStreams,
                                resolvingStreamId = state.resolvingStreamId,
                                subtitlesCount = state.subtitles.size,
                                statusMessage = state.statusMessage,
                                allFilterFocus = allFilterFocus,
                                firstStreamFocus = firstStreamFocus,
                                onUserNavigated = { userMovedInStreams = true },
                                onPlayStream = playFromOverlay,
                                modifier = Modifier.weight(1f).fillMaxWidth()
                            )
                        }
                    }
                }
            } else {
                // =========================================================================
                // STAGE 1: FULL-BLEED CINEMA DETAIL PAGE (Matches Images #2 & #3!)
                // Title + Metadata + Big White Play Pill + Cast Circles + Trailers + Movie Details
                // =========================================================================
                val sessionKey = state.sessionId
                val hostView = LocalView.current
                val playCtaFocus = rememberSafeFocusRequester(sessionKey)
                val moreBtnFocus = remember(sessionKey) { FocusRequester() }
                var detailHasFocus by remember(sessionKey) { mutableStateOf(false) }
                DisposableEffect(playCtaFocus, onRegisterEntryFocus) {
                    onRegisterEntryFocus?.invoke(playCtaFocus)
                    onDispose { onRegisterEntryFocus?.invoke(null) }
                }
                var showMoreMenu by remember(sessionKey) { mutableStateOf(false) }
                var episodeMenuTarget by remember(sessionKey) { mutableStateOf<Episode?>(null) }
                var pendingMoreFocusReturn by remember(sessionKey) { mutableStateOf(false) }
                val todayIso = remember { WatchedPolicy.todayIso() }
                val isEpisodic = detail.isEpisodic
                val furthestReachedEpisode = remember(
                    item.id,
                    item.imdbId,
                    isEpisodic,
                    detail.episodes,
                    seriesContinueWatchingCard,
                    watchedEpisodeIds,
                    episodeProgressMap
                ) {
                    if (!isEpisodic) {
                        null
                    } else {
                        OutTodayPolicy.furthestReachedEpisode(
                            seriesKey = OutTodayPolicy.canonicalSeriesKey(item),
                            episodes = detail.episodes,
                            continueWatchingCard = seriesContinueWatchingCard,
                            watchedEpisodeIds = watchedEpisodeIds,
                            inProgressEpisodeIds = episodeProgressMap.keys
                        )
                    }
                }
                val isMovieWatched = !isEpisodic &&
                    WatchedPolicy.isMovieWatched(item, watchedMovieIds)
                val isSeasonWatched = isEpisodic &&
                    detail.episodes.isNotEmpty() &&
                    WatchedPolicy.isSeasonWatched(detail.episodes, state.selectedSeason, watchedEpisodeIds, todayIso)
                val isSeriesWatched = isEpisodic &&
                    detail.episodes.isNotEmpty() &&
                    WatchedPolicy.isSeriesWatched(detail.episodes, watchedEpisodeIds, todayIso)
                val isTitleWatched = isMovieWatched || isSeriesWatched
                val windowInfo = LocalWindowInfo.current
                val matchingRestore = pendingRestore?.takeIf { it.matches(item) }
                var restoreInProgress by remember(sessionKey) { mutableStateOf(matchingRestore != null) }
                var initialFocusHandled by remember(sessionKey) { mutableStateOf(false) }
                val hasResume = SourceStreamGuard.effectiveStartPositionMs(
                    state.savedPositionMs,
                    state.savedDurationMs
                ) > 5_000L

                val detailsListState = remember(sessionKey) {
                    LazyListState(
                        firstVisibleItemIndex = matchingRestore?.scrollIndex ?: 0,
                        firstVisibleItemScrollOffset = matchingRestore?.scrollOffset ?: 0
                    )
                }
                val episodesListState = remember(sessionKey, state.selectedSeason) { LazyListState() }
                val episodeFocusRequesters = remember(sessionKey) {
                    HashMap<String, SafeFocusRequester>()
                }
                val seasonEpisodesForFocus = detail.episodesForSeason(state.selectedSeason)

                // Scroll the horizontal episode row so the selected episode (e.g. S1E5) is visible
                // without moving focus away from Play.
                LaunchedEffect(sessionKey, state.selectedSeason, state.selectedEpisode?.id, seasonEpisodesForFocus.size) {
                    val selectedIdx = OutTodayPolicy.resolveDetailsEpisodeScrollIndex(
                        episodesInSeason = seasonEpisodesForFocus,
                        selectedEpisodeId = state.selectedEpisode?.id
                    )
                    if (selectedIdx > 0) {
                        withFrameNanos { }
                        val alreadyVisible = episodesListState.layoutInfo.visibleItemsInfo.any { it.index == selectedIdx }
                        if (!alreadyVisible) {
                            episodesListState.scrollToItem(selectedIdx)
                        }
                    }
                }

                LaunchedEffect(sessionKey, playerReturnNonce, pendingStreamsReturn) {
                    if (!isTv) return@LaunchedEffect
                    if (pendingStreamsReturn) {
                        initialFocusHandled = true
                        val target = streamsReturnTarget
                        var restored = false
                        when (target) {
                            is StreamsReturnTarget.EpisodeCard -> {
                                val epIdx = seasonEpisodesForFocus.indexOfFirst { it.id == target.episodeId }
                                if (epIdx >= 0) {
                                    if (detailsListState.layoutInfo.visibleItemsInfo.none { it.key == "episodes_section" }) {
                                        detailsListState.scrollToItem(2)
                                        withFrameNanos { }
                                    }
                                    if (episodesListState.layoutInfo.visibleItemsInfo.none { it.index == epIdx }) {
                                        episodesListState.scrollToItem(epIdx)
                                        withFrameNanos { }
                                    }
                                    val epSafe = withTimeoutOrNull(1_000L) {
                                        var req = episodeFocusRequesters[target.episodeId]
                                        while (req == null || !req.isAttached) {
                                            withFrameNanos { }
                                            req = episodeFocusRequesters[target.episodeId]
                                        }
                                        req
                                    }
                                    if (epSafe != null) {
                                        restored = epSafe.requestFocusWhenAttached(
                                            hostView = hostView,
                                            timeoutMs = 500L,
                                            isFocusedNow = { detailHasFocus }
                                        )
                                    }
                                }
                            }
                            StreamsReturnTarget.MoreButton -> {
                                withFrameNanos { }
                                restored = runCatching { moreBtnFocus.requestFocus() }.isSuccess
                            }
                            StreamsReturnTarget.PlayCta, null -> Unit
                        }
                        if (!restored) {
                            playCtaFocus.requestFocusWhenAttached(
                                hostView = hostView,
                                timeoutMs = 1_000L,
                                isFocusedNow = { detailHasFocus }
                            )
                        }
                        pendingStreamsReturn = false
                        streamsReturnTarget = null
                    } else if (playerReturnNonce > 0) {
                        initialFocusHandled = true
                        val target = DetailPlayerReturnPolicy.resolveFocusTarget(
                            playbackOriginEpisodeId = playerReturnEpisodeId,
                            visibleEpisodeIds = seasonEpisodesForFocus.map { it.id }
                        )
                        var restored = false
                        when (target) {
                            is DetailPlayerReturnTarget.Episode -> {
                                val epIdx = seasonEpisodesForFocus.indexOfFirst { it.id == target.episodeId }
                                if (epIdx >= 0) {
                                    if (detailsListState.layoutInfo.visibleItemsInfo.none { it.key == "episodes_section" }) {
                                        detailsListState.scrollToItem(2)
                                        withFrameNanos { }
                                    }
                                    if (episodesListState.layoutInfo.visibleItemsInfo.none { it.index == epIdx }) {
                                        episodesListState.scrollToItem(epIdx)
                                        withFrameNanos { }
                                    }
                                    val epSafe = withTimeoutOrNull(1_000L) {
                                        var req = episodeFocusRequesters[target.episodeId]
                                        while (req == null || !req.isAttached) {
                                            withFrameNanos { }
                                            req = episodeFocusRequesters[target.episodeId]
                                        }
                                        req
                                    }
                                    if (epSafe != null) {
                                        restored = epSafe.requestFocusWhenAttached(
                                            hostView = hostView,
                                            timeoutMs = 500L,
                                            isFocusedNow = { detailHasFocus }
                                        )
                                    }
                                }
                            }
                            DetailPlayerReturnTarget.PlayCta -> Unit
                        }
                        if (!restored) {
                            restored = playCtaFocus.requestFocusWhenAttached(
                                hostView = hostView,
                                timeoutMs = 1_000L,
                                isFocusedNow = { detailHasFocus }
                            )
                        }
                        if (BuildConfig.DEBUG) {
                            val targetKind = when (target) {
                                is DetailPlayerReturnTarget.Episode -> "Episode"
                                DetailPlayerReturnTarget.PlayCta -> "PlayCta"
                            }
                            Log.d(
                                "QuernFocus",
                                "Detail playerReturn target=$targetKind restored=$restored viewHasFocus=${hostView.hasFocus()} detailHasFocus=$detailHasFocus playAttached=${playCtaFocus.isAttached}"
                            )
                        }
                        onPlayerReturnConsumed()
                    } else if (!restoreInProgress && matchingRestore == null && !initialFocusHandled) {
                        val ok = playCtaFocus.requestFocusWhenAttached(
                            hostView = hostView,
                            timeoutMs = 1_000L,
                            isFocusedNow = { detailHasFocus }
                        )
                        if (ok) {
                            initialFocusHandled = true
                        }
                        if (BuildConfig.DEBUG) {
                            Log.d(
                                "QuernFocus",
                                "Detail initialFocus ok=$ok viewHasFocus=${hostView.hasFocus()} detailHasFocus=$detailHasFocus playAttached=${playCtaFocus.isAttached}"
                            )
                        }
                    }
                }

                LaunchedEffect(showMoreMenu, windowInfo.isWindowFocused, pendingMoreFocusReturn) {
                    if (!isTv || showMoreMenu || !pendingMoreFocusReturn || !windowInfo.isWindowFocused) {
                        return@LaunchedEffect
                    }
                    withFrameNanos { }
                    delay(50L)
                    if (!showMoreMenu) {
                        runCatching { moreBtnFocus.requestFocus() }
                        pendingMoreFocusReturn = false
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onFocusChanged { detailHasFocus = it.hasFocus }
                        .focusProperties {
                            enter = { playCtaFocus.destination() }
                        }
                        .focusGroup()
                        .onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown) {
                                val isDpad = ev.key == Key.DirectionUp ||
                                    ev.key == Key.DirectionDown ||
                                    ev.key == Key.DirectionLeft ||
                                    ev.key == Key.DirectionRight ||
                                    ev.key == Key.DirectionCenter ||
                                    ev.key == Key.Enter
                                if (DetailPlayerReturnPolicy.shouldSafetyNetClaimDetailFocus(
                                        isTv = isTv,
                                        detailHasFocus = detailHasFocus,
                                        isDpadActionKey = isDpad
                                    )
                                ) {
                                    if (!hostView.hasFocus()) hostView.requestFocus()
                                    val claimed = playCtaFocus.requestFocusSafe()
                                    if (BuildConfig.DEBUG) {
                                        Log.d(
                                            "QuernFocus",
                                            "Detail safetyNet claimed=$claimed viewHasFocus=${hostView.hasFocus()}"
                                        )
                                    }
                                    claimed
                                } else {
                                    false
                                }
                            } else {
                                false
                            }
                        }
                ) {
                    // Compact phones keep their melted upper hero artwork over AmbientBlurredBackdrop,
                    // with a static readability scrim that tapers smoothly to transparent so there is
                    // no hard edge against the page background over white, yellow, or dark artwork.
                    if (compactBackdropReq != null) {
                        val compactScrim = remember {
                            Brush.verticalGradient(
                                0.0f to Color.Black.copy(alpha = 0.30f),
                                0.32f to Color.Black.copy(alpha = 0.66f),
                                0.56f to Color.Black.copy(alpha = 0.72f),
                                0.78f to Color.Black.copy(alpha = 0.36f),
                                1.0f to Color.Transparent
                            )
                        }
                        AsyncImage(
                            model = compactBackdropReq,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(0.50f)
                                .align(Alignment.TopCenter)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(0.76f)
                                .align(Alignment.TopCenter)
                                .background(compactScrim)
                        )
                    }

                    val navBarBottom = if (isTv) 0.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    val castListState = remember(sessionKey) {
                        LazyListState(
                            firstVisibleItemIndex = matchingRestore?.castScrollIndex ?: 0,
                            firstVisibleItemScrollOffset = matchingRestore?.castScrollOffset ?: 0
                        )
                    }
                    val moreLikeThisListState = remember(sessionKey) {
                        LazyListState(
                            firstVisibleItemIndex = matchingRestore?.moreLikeThisScrollIndex ?: 0,
                            firstVisibleItemScrollOffset = matchingRestore?.moreLikeThisScrollOffset ?: 0
                        )
                    }
                    val firstCastFocus = remember(sessionKey) { FocusRequester() }
                    val trailerFocus = rememberSafeFocusRequester(sessionKey)
                    val castFocusRequesters = remember(sessionKey) {
                        HashMap<String, SafeFocusRequester>()
                    }
                    var focusedCastActorNow by remember(sessionKey) { mutableStateOf<String?>(null) }
                    val moreLikeThisFocusRequesters = remember(sessionKey) {
                        HashMap<String, SafeFocusRequester>()
                    }
                    // Non-snapshot holder so horizontal DPAD focus moves never recompose the section.
                    val lastFocusedRecIndexRef = remember(sessionKey) {
                        intArrayOf(matchingRestore?.focusedMoreLikeThisIndex ?: 0)
                    }
                    val detailFocusScope = rememberCoroutineScope()

                    LaunchedEffect(sessionKey, restoreNonce, detail.cast.size, state.isLoading) {
                        val restore = pendingRestore?.takeIf { it.matches(item) && it.isCastRestore }
                            ?: return@LaunchedEffect
                        val visibleCast = detail.cast.take(12)
                        if (visibleCast.isEmpty()) {
                            if (state.isLoading) return@LaunchedEffect
                            restoreInProgress = false
                            initialFocusHandled = true
                            onRestoreConsumed()
                            if (isTv) {
                                playCtaFocus.requestFocusWhenAttached(hostView = hostView, timeoutMs = 1_000L)
                            }
                            return@LaunchedEffect
                        }

                        val targetIdx = restore.resolveRestoreCastIndex(visibleCast)
                        detailsListState.scrollToItem(restore.scrollIndex, restore.scrollOffset)
                        withFrameNanos { }
                        withFrameNanos { }

                        if (detailsListState.layoutInfo.visibleItemsInfo.none { it.key == "cast_section" }) {
                            val total = detailsListState.layoutInfo.totalItemsCount
                            for (probeIdx in 1 until total.coerceAtMost(6)) {
                                detailsListState.scrollToItem(probeIdx)
                                withFrameNanos { }
                                if (detailsListState.layoutInfo.visibleItemsInfo.any { it.key == "cast_section" }) {
                                    break
                                }
                            }
                        }

                        castListState.scrollToItem(restore.castScrollIndex, restore.castScrollOffset)
                        withFrameNanos { }

                        val targetVisible = castListState.layoutInfo.visibleItemsInfo.any { it.index == targetIdx }
                        if (!targetVisible && targetIdx >= 0) {
                            castListState.scrollToItem(targetIdx)
                            withFrameNanos { }
                        }

                        if (isTv && targetIdx in visibleCast.indices) {
                            val targetActor = visibleCast[targetIdx]
                            val req = withTimeoutOrNull(1_000L) {
                                var r = castFocusRequesters[targetActor]
                                while (r == null || !r.isAttached) {
                                    withFrameNanos { }
                                    r = castFocusRequesters[targetActor]
                                }
                                r
                            }
                            val ok = req?.requestFocusWhenAttached(
                                hostView = hostView,
                                timeoutMs = 1_000L,
                                isFocusedNow = { focusedCastActorNow == targetActor }
                            ) == true
                            if (!ok) {
                                playCtaFocus.requestFocusWhenAttached(hostView = hostView, timeoutMs = 500L)
                            }
                        }
                        restoreInProgress = false
                        initialFocusHandled = true
                        onRestoreConsumed()
                    }

                    LaunchedEffect(sessionKey, restoreNonce, state.recommendationsLoaded, state.recommendations.size) {
                        val restore = pendingRestore?.takeIf { it.matches(item) && !it.isCastRestore }
                            ?: return@LaunchedEffect
                        if (!state.recommendationsLoaded && state.recommendations.isEmpty()) return@LaunchedEffect

                        if (state.recommendations.isEmpty()) {
                            restoreInProgress = false
                            initialFocusHandled = true
                            onRestoreConsumed()
                            if (isTv) {
                                withFrameNanos { }
                                playCtaFocus.requestFocusSafe()
                            }
                            return@LaunchedEffect
                        }

                        val targetIdx = restore.resolveRestoreCardIndex(state.recommendations)
                        lastFocusedRecIndexRef[0] = targetIdx

                        // Scroll vertical column first so "More like this" is composed and its LazyRow attaches.
                        detailsListState.scrollToItem(restore.scrollIndex, restore.scrollOffset)
                        withFrameNanos { }
                        withFrameNanos { }

                        // Scroll horizontal row to the exact saved position before requesting focus.
                        moreLikeThisListState.scrollToItem(
                            restore.moreLikeThisScrollIndex,
                            restore.moreLikeThisScrollOffset
                        )
                        withFrameNanos { }

                        val targetVisible = moreLikeThisListState.layoutInfo.visibleItemsInfo.any { it.index == targetIdx }
                        if (!targetVisible && targetIdx >= 0) {
                            moreLikeThisListState.scrollToItem(targetIdx)
                            withFrameNanos { }
                        }

                        if (isTv && targetIdx in state.recommendations.indices) {
                            val targetRec = state.recommendations[targetIdx]
                            val targetKey = "${targetRec.type}_${targetRec.id}"
                            val ok = moreLikeThisFocusRequesters[targetKey]?.requestFocusSafe() == true
                            if (!ok) {
                                withFrameNanos { }
                                moreLikeThisFocusRequesters[targetKey]?.requestFocusSafe()
                            }
                        }
                        restoreInProgress = false
                        initialFocusHandled = true
                        onRestoreConsumed()
                    }

                    HomeEdgeScrolling(
                        enabled = isTv,
                        leadingInset = 24.dp,
                        trailingInset = 36.dp,
                        horizontal = false
                    ) {
                    LazyColumn(
                        state = detailsListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = if (isTv) 36.dp else if (isCompactDetail) 14.dp else 20.dp,
                            end = if (isTv) 36.dp else if (isCompactDetail) 14.dp else 20.dp,
                            top = if (isTv) 22.dp else 14.dp,
                            bottom = if (isTv) 72.dp else navBarBottom + 104.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(if (isCompactDetail) 18.dp else 22.dp)
                    ) {
                        // Top Navigation Bar (Back + Favorite)
                        item(key = "top_nav") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                DetailCircleButton(Icons.AutoMirrored.Filled.ArrowBack, qString(R.string.detail_back), onClick = onBack)
                                DetailCircleButton(
                                    icon = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                    contentDescription = qString(R.string.detail_favorite),
                                    tintOverride = if (isFavorite) LumaRose else null,
                                    onClick = { onToggleFavorite(item) }
                                )
                            }
                        }

                        // Hero Info + Big White Pill "▶ Play" CTA (Exact match to Image #3!)
                        item(key = "hero_info") {
                            Column(
                                modifier = Modifier.fillMaxWidth(if (isTv) 0.56f else 1f)
                            ) {
                                Text(
                                    text = item.title,
                                    color = Color.White,
                                    fontSize = if (isTv) 40.sp else 30.sp,
                                    lineHeight = if (isTv) 44.sp else 34.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = (-0.5).sp
                                )

                                Spacer(Modifier.height(10.dp))

                                // Year • Runtime • IMDb badge
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    item.year?.takeIf { it.isNotBlank() }?.let {
                                        Text(it, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }
                                    formattedRuntime?.let {
                                        Text(it, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }
                                    item.rating?.takeIf { it.isNotBlank() }?.let {
                                        ImdbInlineBadge(it)
                                    }
                                    if (isTitleWatched) {
                                        Surface(
                                            color = LumaGreen.copy(alpha = 0.22f),
                                            shape = RoundedCornerShape(999.dp),
                                            border = BorderStroke(1.dp, LumaGreen.copy(alpha = 0.65f))
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.5.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = null,
                                                    tint = LumaGreen,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                                Text(
                                                    text = qString(R.string.detail_watched_badge),
                                                    color = LumaGreen,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }

                                // Genres line (e.g. Romance • Comedy)
                                val genreLine = if (item.genres.isNotEmpty()) {
                                    item.genres.take(4).joinToString(" • ")
                                } else if (isEpisodic) {
                                    qString(R.string.detail_series_origin, item.origin.displayName)
                                } else if (item.type == MediaType.MOVIE) {
                                    qString(R.string.detail_movie_origin, item.origin.displayName)
                                } else {
                                    val rawLabel = item.rawType?.trim()?.takeIf { it.isNotEmpty() }
                                        ?.replaceFirstChar { it.uppercaseChar() }
                                    if (rawLabel != null) {
                                        "$rawLabel • ${item.origin.displayName}"
                                    } else {
                                        item.origin.displayName
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = genreLine,
                                    color = Color.White.copy(alpha = 0.78f),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    textAlign = TextAlign.Start,
                                    style = androidx.compose.ui.text.TextStyle(textDirection = TextDirection.Content)
                                )

                                if (!item.overview.isNullOrBlank()) {
                                    Spacer(Modifier.height(12.dp))
                                    Text(
                                        text = item.overview,
                                        color = Color.White.copy(alpha = 0.92f),
                                        fontSize = 13.sp,
                                        lineHeight = 19.sp,
                                        textAlign = TextAlign.Start,
                                        style = androidx.compose.ui.text.TextStyle(textDirection = TextDirection.Content),
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(Modifier.height(18.dp))

                                // Big White Pill "▶ Play" + Circular Action Button (matches Image #3!)
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    var playFocused by remember { mutableStateOf(false) }
                                    val resumeFraction = if (hasResume && state.savedDurationMs > 0L) {
                                        (state.savedPositionMs.toFloat() / state.savedDurationMs.toFloat()).coerceIn(0.04f, 0.96f)
                                    } else 0f
                                    val epCtaTag = if (isEpisodic) {
                                        state.selectedEpisode?.let { ep ->
                                            qString(R.string.episode_short_tag, ep.seasonNumber, ep.episodeNumber)
                                        }
                                    } else null
                                    val ctaText = when {
                                        state.isFindingBestSource -> qString(R.string.detail_finding_best_source)
                                        hasResume -> {
                                            val base = qString(R.string.detail_resume_time, formatTimeShort(state.savedPositionMs))
                                            if (epCtaTag != null) "$epCtaTag · $base" else base
                                        }
                                        else -> {
                                            val base = qString(R.string.detail_play)
                                            if (epCtaTag != null) "$base $epCtaTag" else base
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .then(if (LocalQuernLayout.current == QuernLayoutClass.COMPACT) Modifier.weight(1f) else Modifier.width(if (isTv) 276.dp else 228.dp))
                                            .height(if (LocalQuernLayout.current == QuernLayoutClass.COMPACT) 56.dp else 54.dp)
                                            .graphicsLayer {
                                                val s = if (playFocused) 1.045f else 1f
                                                scaleX = s
                                                scaleY = s
                                            }
                                            .drawWithCache {
                                                val gapStroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx())
                                                val ringStroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5.dp.toPx())
                                                val radius = CornerRadius(size.height / 2f, size.height / 2f)
                                                val darkGapColor = Color(0xFF0A0C12)
                                                onDrawWithContent {
                                                    drawContent()
                                                    if (playFocused) {
                                                        // Dark separator ring + crisp outer white ring so focus pops
                                                        // from sofa distance in all 6 themes without covering the progress bar.
                                                        drawRoundRect(
                                                            color = darkGapColor,
                                                            topLeft = androidx.compose.ui.geometry.Offset(2.dp.toPx(), 2.dp.toPx()),
                                                            size = androidx.compose.ui.geometry.Size(
                                                                size.width - 4.dp.toPx(),
                                                                size.height - 4.dp.toPx()
                                                            ),
                                                            cornerRadius = radius,
                                                            style = gapStroke
                                                        )
                                                        drawRoundRect(
                                                            color = Color.White,
                                                            topLeft = androidx.compose.ui.geometry.Offset(1.dp.toPx(), 1.dp.toPx()),
                                                            size = androidx.compose.ui.geometry.Size(
                                                                size.width - 2.dp.toPx(),
                                                                size.height - 2.dp.toPx()
                                                            ),
                                                            cornerRadius = radius,
                                                            style = ringStroke
                                                        )
                                                    }
                                                }
                                            }
                                            .padding(4.dp)
                                    ) {
                                        Surface(
                                            color = Color.White,
                                            shape = RoundedCornerShape(999.dp),
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .safeFocusRequester(playCtaFocus)
                                                .clip(RoundedCornerShape(999.dp))
                                                .tvClickable(
                                                    enabled = !state.isFindingBestSource,
                                                    onFocusChangedState = { playFocused = it },
                                                    onClick = {
                                                        onRememberPlaybackOrigin(null)
                                                        if (shouldStartDirectlyForPlay) {
                                                            searchingEpisodeId = null
                                                            pendingStartOver = false
                                                            onPlayBestSource(false) {
                                                                pendingStartOver = false
                                                                streamsReturnTarget = StreamsReturnTarget.PlayCta
                                                                showStreamsOverlay = true
                                                            }
                                                        } else {
                                                            pendingStartOver = false
                                                            streamsReturnTarget = StreamsReturnTarget.PlayCta
                                                            showStreamsOverlay = true
                                                        }
                                                    }
                                                )
                                        ) {
                                            Box(modifier = Modifier.fillMaxSize()) {
                                                Row(
                                                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.Center
                                                ) {
                                                    if (state.isFindingBestSource && searchingEpisodeId == null) {
                                                        CircularProgressIndicator(
                                                            color = Color.Black,
                                                            strokeWidth = 2.dp,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    } else {
                                                        Icon(
                                                            imageVector = Icons.Default.PlayArrow,
                                                            contentDescription = null,
                                                            tint = Color.Black,
                                                            modifier = Modifier.size(22.dp)
                                                        )
                                                    }
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        text = ctaText,
                                                        color = Color.Black,
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                if (resumeFraction > 0f) {
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.BottomStart)
                                                            .fillMaxWidth()
                                                            .height(3.5.dp)
                                                            .background(Color.Black.copy(alpha = 0.16f))
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxWidth(resumeFraction)
                                                                .fillMaxHeight()
                                                                .background(Color.Black.copy(alpha = 0.80f))
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // Circular "More" menu button
                                    DetailCircleButton(
                                        icon = Icons.Default.MoreHoriz,
                                        contentDescription = qString(R.string.detail_more_options),
                                        modifier = Modifier.focusRequester(moreBtnFocus),
                                        onClick = {
                                            pendingMoreFocusReturn = true
                                            showMoreMenu = true
                                        }
                                    )
                                }
                            }
                        }

                        // "Previously on..." recap card for series when resuming past Episode 1
                        val previousEp = DiscoveryAndLanguageHelper.findPreviousEpisode(detail.episodes, state.selectedEpisode)
                        val previouslyOn = SpoilerShieldPolicy.resolvePreviouslyOnRecap(
                            previousEpisode = previousEp,
                            hideSpoilers = hideEpisodeSpoilers,
                            watchedEpisodeIds = watchedEpisodeIds
                        )
                        if (previouslyOn != null) {
                            item(key = "previously_on_card") {
                                Surface(
                                    color = palette.glassSurface,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = qString(
                                                R.string.detail_previously_on_title,
                                                "${qString(R.string.episode_short_tag, previouslyOn.seasonNumber, previouslyOn.episodeNumber)} · ${bidiIsolate(previouslyOn.title)}"
                                            ),
                                            color = palette.accent,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = previouslyOn.synopsis,
                                            color = Color.White.copy(alpha = 0.82f),
                                            fontSize = 12.5.sp,
                                            lineHeight = 17.sp,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        // Episodes Row (if Series)
                        val showEpisodesEmptyRetry = DetailSectionPlaceholderPolicy.shouldShowEpisodesEmptyRetry(
                            type = item.type,
                            isLoading = state.isLoading,
                            episodes = detail.episodes
                        )
                        val seasonEpisodes = detail.episodesForSeason(state.selectedSeason)
                        if (showEpisodesEmptyRetry) {
                            item(key = "episodes_section") {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(qString(R.string.detail_episodes), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Text(
                                            text = qString(R.string.detail_episodes_empty_error),
                                            color = Color.White.copy(alpha = 0.78f),
                                            fontSize = 14.sp
                                        )
                                        DetailFilterPill(
                                            label = qString(R.string.detail_episodes_retry),
                                            selected = false,
                                            onClick = onRetryLoadDetail
                                        )
                                    }
                                }
                            }
                        } else if (detail.seasons.isNotEmpty()) {
                            item(key = "episodes_section") {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(qString(R.string.detail_episodes), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            items(detail.seasons) { season ->
                                                DetailFilterPill(
                                                    label = qString(R.string.detail_season_n, season),
                                                    selected = season == state.selectedSeason,
                                                    onClick = { onSelectSeason(season) }
                                                )
                                            }
                                        }
                                    }

                                    if (seasonEpisodes.isEmpty()) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            repeat(if (isTv) 4 else 2) {
                                                Column(
                                                    modifier = Modifier
                                                        .width(if (isTv) 210.dp else 176.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(Color.White.copy(alpha = 0.06f))
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .aspectRatio(16f / 9f)
                                                            .background(Color.White.copy(alpha = 0.05f))
                                                    )
                                                    Box(
                                                        modifier = Modifier
                                                            .padding(9.dp)
                                                            .width(110.dp)
                                                            .height(14.dp)
                                                            .clip(RoundedCornerShape(4.dp))
                                                            .background(Color.White.copy(alpha = 0.08f))
                                                    )
                                                }
                                            }
                                        }
                                    } else {
                                        val appResources = LocalQuernResources.current ?: LocalContext.current.resources
                                        val appLocale = appResources.configuration.locales[0] ?: java.util.Locale.getDefault()
                                        val episodeDateFormatter = remember(appLocale) {
                                            val pattern = android.text.format.DateFormat.getBestDateTimePattern(appLocale, "yMMMd")
                                            createEpisodeDateFormatter(pattern, appLocale)
                                        }
                                        val episodeRuntimeFormat = qString(R.string.detail_episode_runtime_min)
                                        val episodeMetaLines = remember(seasonEpisodes, episodeDateFormatter, episodeRuntimeFormat, appLocale) {
                                            seasonEpisodes.map { ep ->
                                                formatEpisodeMetaLine(
                                                    airDate = ep.airDate,
                                                    runtimeMinutes = ep.runtimeMinutes,
                                                    dateFormatter = episodeDateFormatter,
                                                    formatRuntime = { mins ->
                                                        toWesternDigits(String.format(appLocale, episodeRuntimeFormat, mins))
                                                    }
                                                )
                                            }
                                        }
                                        val showEpisodeMetaLine = remember(episodeMetaLines) {
                                            episodeMetaLines.any { it != null }
                                        }
                                        LazyRow(
                                            state = episodesListState,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            modifier = Modifier.onPreviewKeyEvent { event ->
                                                if (!isTv || detail.cast.isEmpty() || event.key != Key.DirectionDown) {
                                                    return@onPreviewKeyEvent false
                                                }
                                                if (event.type == KeyEventType.KeyDown) {
                                                    detailFocusScope.launch {
                                                        if (detailsListState.layoutInfo.visibleItemsInfo.none { it.key == "cast_section" }) {
                                                            // Derive Cast's index from the ordered section keys before it.
                                                            val orderedKeys = listOfNotNull(
                                                                "top_bar",
                                                                "hero_section",
                                                                "previously_on_card".takeIf { previouslyOn != null },
                                                                "episodes_section",
                                                                "cast_section"
                                                            )
                                                            detailsListState.scrollToItem(orderedKeys.indexOf("cast_section"))
                                                        }
                                                        if (castListState.firstVisibleItemIndex != 0) {
                                                            castListState.scrollToItem(0)
                                                        }
                                                        withFrameNanos { }
                                                        runCatching { firstCastFocus.requestFocus() }
                                                    }
                                                }
                                                true
                                            }
                                        ) {
                                            itemsIndexed(
                                                seasonEpisodes,
                                                key = { idx, ep -> "${ep.id}_$idx" }
                                            ) { idx, ep ->
                                            val selected = ep.id == state.selectedEpisode?.id
                                            val isEpWatched = ep.id in watchedEpisodeIds
                                            val epProgress = episodeProgressMap[ep.id] ?: 0f
                                            var focused by remember { mutableStateOf(false) }
                                            val epRequester = remember(sessionKey, ep.id) {
                                                episodeFocusRequesters.getOrPut(ep.id) { SafeFocusRequester() }
                                            }
                                            Column(
                                                modifier = Modifier
                                                    .width(if (isTv) 210.dp else 176.dp)
                                                    .safeFocusRequester(epRequester)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(if (focused) palette.accent else Color(0xCC131720))
                                                    .border(
                                                        width = if (focused) 2.dp else 1.dp,
                                                        color = if (focused) Color.White else Color.White.copy(alpha = 0.12f),
                                                        shape = RoundedCornerShape(12.dp)
                                                    )
                                                    .tvClickable(
                                                        onFocusChangedState = { focused = it },
                                                        onLongClick = { episodeMenuTarget = ep },
                                                        onClick = {
                                                            onRememberPlaybackOrigin(ep.id)
                                                            onSelectEpisode(ep)
                                                            if (shouldStartDirectlyForEpisode) {
                                                                searchingEpisodeId = ep.id
                                                                pendingStartOver = false
                                                                onPlayBestSource(false) {
                                                                    searchingEpisodeId = null
                                                                    pendingStartOver = false
                                                                    streamsReturnTarget = StreamsReturnTarget.EpisodeCard(ep.id)
                                                                    showStreamsOverlay = true
                                                                }
                                                            } else {
                                                                pendingStartOver = false
                                                                streamsReturnTarget = StreamsReturnTarget.EpisodeCard(ep.id)
                                                                showStreamsOverlay = true
                                                            }
                                                        }
                                                    )
                                            ) {
                                                val maskSpoiler = SpoilerShieldPolicy.shouldMaskEpisode(
                                                    hideSpoilers = hideEpisodeSpoilers,
                                                    episodeId = ep.id,
                                                    watchedEpisodeIds = watchedEpisodeIds
                                                )
                                                val displayEpTitle = SpoilerShieldPolicy.safeEpisodeTitle(
                                                    hideSpoilers = hideEpisodeSpoilers,
                                                    episodeId = ep.id,
                                                    episodeNumber = ep.episodeNumber,
                                                    originalTitle = ep.title,
                                                    watchedEpisodeIds = watchedEpisodeIds,
                                                    isArabic = LocalLayoutDirection.current == LayoutDirection.Rtl
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(106.dp)
                                                        .background(Color(0xFF151923))
                                                ) {
                                                    if (maskSpoiler) {
                                                        Column(
                                                            modifier = Modifier.fillMaxSize(),
                                                            horizontalAlignment = Alignment.CenterHorizontally,
                                                            verticalArrangement = Arrangement.Center
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Default.VisibilityOff,
                                                                contentDescription = null,
                                                                tint = Color.White.copy(alpha = 0.55f),
                                                                modifier = Modifier.size(22.dp)
                                                            )
                                                            Spacer(Modifier.height(4.dp))
                                                            Text(
                                                                text = qString(R.string.detail_spoiler_hidden),
                                                                color = Color.White.copy(alpha = 0.65f),
                                                                fontSize = 10.sp,
                                                                fontWeight = FontWeight.SemiBold
                                                            )
                                                        }
                                                    } else {
                                                        val epThumbUrl = ep.thumbnailUrl ?: item.backdropUrl
                                                        val epContext = LocalContext.current
                                                        val epDensity = LocalDensity.current
                                                        val epThumbW = with(epDensity) { (if (isTv) 210.dp else 176.dp).toPx().roundToInt().coerceAtLeast(160) }
                                                        val epThumbH = with(epDensity) { 106.dp.toPx().roundToInt().coerceAtLeast(90) }
                                                        val epThumbReq = remember(epThumbUrl, epThumbW, epThumbH) {
                                                            ImageRequest.Builder(epContext)
                                                                .data(epThumbUrl)
                                                                .size(epThumbW, epThumbH)
                                                                .precision(Precision.INEXACT)
                                                                .crossfade(false)
                                                                .build()
                                                        }
                                                        AsyncImage(
                                                            model = epThumbReq,
                                                            contentDescription = displayEpTitle,
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier.fillMaxSize()
                                                        )
                                                    }
                                                    if (state.isFindingBestSource && searchingEpisodeId == ep.id) {
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxSize()
                                                                .background(Color.Black.copy(alpha = 0.56f)),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            CircularProgressIndicator(
                                                                color = Color.White,
                                                                strokeWidth = 2.5.dp,
                                                                modifier = Modifier.size(24.dp)
                                                            )
                                                        }
                                                    }
                                                    Surface(
                                                        color = Color.Black.copy(alpha = 0.72f),
                                                        shape = RoundedCornerShape(999.dp),
                                                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                                                    ) {
                                                        Text(
                                                            qString(R.string.episode_only_tag, ep.episodeNumber),
                                                            color = Color.White,
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                    if (isEpWatched) {
                                                        Box(
                                                            modifier = Modifier
                                                                .align(Alignment.TopEnd)
                                                                .padding(6.dp)
                                                                .size(20.dp)
                                                                .background(Color(0xE622C55E), CircleShape),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Default.Check,
                                                                contentDescription = qString(R.string.detail_watched_badge),
                                                                tint = Color(0xFF04140B),
                                                                modifier = Modifier.size(13.dp)
                                                            )
                                                        }
                                                    } else {
                                                        if (OutTodayPolicy.isEpisodeNewInDetails(
                                                                episode = ep,
                                                                watchedEpisodeIds = watchedEpisodeIds,
                                                                todayIso = todayIso,
                                                                furthestReached = furthestReachedEpisode
                                                            )
                                                        ) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .align(Alignment.TopEnd)
                                                                    .padding(6.dp)
                                                                    .clip(RoundedCornerShape(999.dp))
                                                                    .background(palette.accent)
                                                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                                                            ) {
                                                                Text(
                                                                    text = qString(R.string.out_today_new_badge),
                                                                    color = palette.onAccent,
                                                                    fontSize = 9.5.sp,
                                                                    fontWeight = FontWeight.Bold,
                                                                    maxLines = 1
                                                                )
                                                            }
                                                        }
                                                        if (epProgress > 0.02f) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .align(Alignment.BottomStart)
                                                                    .fillMaxWidth()
                                                                    .height(3.dp)
                                                                    .background(Color.Black.copy(alpha = 0.55f))
                                                            ) {
                                                                Box(
                                                                    modifier = Modifier
                                                                        .fillMaxWidth(epProgress.coerceIn(0.04f, 0.96f))
                                                                        .fillMaxHeight()
                                                                        .background(palette.accent)
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                                Text(
                                                    text = bidiIsolate(displayEpTitle),
                                                    color = if (focused) palette.onAccent else Color.White,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(
                                                        start = 9.dp,
                                                        end = 9.dp,
                                                        top = 9.dp,
                                                        bottom = if (showEpisodeMetaLine) 2.dp else 9.dp
                                                    )
                                                )
                                                if (showEpisodeMetaLine) {
                                                    Text(
                                                        text = episodeMetaLines[idx].orEmpty(),
                                                        color = if (focused) {
                                                            palette.onAccent.copy(alpha = 0.72f)
                                                        } else {
                                                            Color.White.copy(alpha = 0.65f)
                                                        },
                                                        fontSize = 10.5.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.padding(start = 9.dp, end = 9.dp, bottom = 9.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    }
                                }
                            }
                        } else if (item.type == MediaType.SERIES && state.isLoading) {
                            item(key = "episodes_section") {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(qString(R.string.detail_episodes), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        repeat(if (isTv) 4 else 2) {
                                            Column(
                                                modifier = Modifier
                                                    .width(if (isTv) 210.dp else 176.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(Color.White.copy(alpha = 0.06f))
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .aspectRatio(16f / 9f)
                                                        .background(Color.White.copy(alpha = 0.05f))
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .padding(9.dp)
                                                        .width(110.dp)
                                                        .height(14.dp)
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(Color.White.copy(alpha = 0.08f))
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // CAST SECTION (Circular Avatars with TMDB photo + initials fallback; reserves height while loading)
                        val showCastPlaceholder = DetailSectionPlaceholderPolicy.shouldShowCastPlaceholder(
                            isLoading = state.isLoading,
                            cast = detail.cast
                        )
                        if (detail.cast.isNotEmpty() || showCastPlaceholder) {
                            item(key = "cast_section") {
                                if (showCastPlaceholder) {
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .width(92.dp)
                                                .height(20.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Color.White.copy(alpha = 0.08f))
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                            repeat(if (isTv) 8 else 4) {
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    modifier = Modifier.width(80.dp)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(68.dp)
                                                            .clip(CircleShape)
                                                            .background(Color.White.copy(alpha = 0.07f))
                                                    )
                                                    Spacer(Modifier.height(7.dp))
                                                    Box(
                                                        modifier = Modifier
                                                            .width(56.dp)
                                                            .height(12.dp)
                                                            .clip(RoundedCornerShape(4.dp))
                                                            .background(Color.White.copy(alpha = 0.06f))
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else {
                                val castContext = LocalContext.current
                                val castDensity = LocalDensity.current
                                val castAvatarSizePx = remember(castDensity) {
                                    with(castDensity) { 68.dp.roundToPx().coerceAtLeast(68) }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(
                                        text = qString(R.string.detail_cast),
                                        color = Color.White,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    HomeEdgeScrolling(
                                        enabled = isTv,
                                        leadingInset = 16.dp,
                                        trailingInset = 16.dp,
                                        horizontal = true
                                    ) {
                                        LazyRow(state = castListState, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                        itemsIndexed(detail.cast.take(12)) { index, actor ->
                                            val initials = actor.trim()
                                                .split(" ")
                                                .filter { it.isNotBlank() }
                                                .take(2)
                                                .joinToString("") { it.take(1).uppercase() }
                                                .ifBlank { "?" }
                                            val photoUrl = detail.castPhotoUrls[actor]
                                            val castPhotoReq = remember(photoUrl, castAvatarSizePx) {
                                                photoUrl?.let { url ->
                                                    ImageRequest.Builder(castContext)
                                                        .data(url)
                                                        .size(castAvatarSizePx, castAvatarSizePx)
                                                        .crossfade(false)
                                                        .build()
                                                }
                                            }
                                            var castFocused by remember { mutableStateOf(false) }
                                            val castRequester = remember(sessionKey, actor) {
                                                castFocusRequesters.getOrPut(actor) { SafeFocusRequester() }
                                            }
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier
                                                    .width(80.dp)
                                                    .safeFocusRequester(castRequester)
                                                    .then(if (index == 0) Modifier.focusRequester(firstCastFocus) else Modifier)
                                                    .tvClickable(
                                                        onFocusChangedState = { focused ->
                                                            castFocused = focused
                                                            if (focused) {
                                                                focusedCastActorNow = actor
                                                            } else if (focusedCastActorNow == actor) {
                                                                focusedCastActorNow = null
                                                            }
                                                        },
                                                        onClick = {
                                                            onCastClick(
                                                                actor,
                                                                detail.castPersonIds[actor],
                                                                DetailsBackStackEntry(
                                                                    item = item,
                                                                    scrollIndex = detailsListState.firstVisibleItemIndex,
                                                                    scrollOffset = detailsListState.firstVisibleItemScrollOffset,
                                                                    castScrollIndex = castListState.firstVisibleItemIndex,
                                                                    castScrollOffset = castListState.firstVisibleItemScrollOffset,
                                                                    focusedCastActor = actor,
                                                                    focusedCastIndex = index
                                                                )
                                                            )
                                                        }
                                                    )
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(68.dp)
                                                        .clip(CircleShape)
                                                        .background(if (castFocused) palette.accent else Color(0xFF151A23))
                                                        .border(
                                                            width = if (castFocused) 2.5.dp else 1.dp,
                                                            color = if (castFocused) Color.White else Color.White.copy(alpha = 0.14f),
                                                            shape = CircleShape
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = initials,
                                                        color = if (castFocused) palette.onAccent else Color(0xFFD0D5DD),
                                                        fontSize = 16.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                    if (castPhotoReq != null) {
                                                        AsyncImage(
                                                            model = castPhotoReq,
                                                            contentDescription = actor,
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier.fillMaxSize()
                                                        )
                                                    }
                                                }
                                                Spacer(Modifier.height(7.dp))
                                                Text(
                                                    text = actor,
                                                    color = if (castFocused) Color.White else Color.White.copy(alpha = 0.85f),
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    textAlign = TextAlign.Center,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                    }
                                }
                                }
                            }
                        }

                        // TRAILERS SECTION (Exact Match to Image #2!)
                        item(key = "trailers_section") {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(qString(R.string.detail_trailers), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)

                                var trailerFocused by remember { mutableStateOf(false) }
                                Box(
                                    modifier = Modifier
                                        .width(214.dp)
                                        .height(120.dp)
                                        .safeFocusRequester(trailerFocus)
                                        .focusProperties {
                                            if (state.recommendations.isNotEmpty()) {
                                                val targetIdx = lastFocusedRecIndexRef[0]
                                                    .coerceIn(0, state.recommendations.lastIndex)
                                                val targetRec = state.recommendations[targetIdx]
                                                val targetKey = "${targetRec.type}_${targetRec.id}"
                                                down = moreLikeThisFocusRequesters[targetKey]?.destination()
                                                    ?: FocusRequester.Default
                                            }
                                        }
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color(0xFF151923))
                                        .border(
                                            width = if (trailerFocused) 2.5.dp else 1.dp,
                                            color = if (trailerFocused) Color.White else Color.White.copy(alpha = 0.16f),
                                            shape = RoundedCornerShape(14.dp)
                                        )
                                        .tvClickable(
                                            onFocusChangedState = { trailerFocused = it },
                                            onClick = {
                                                openTrailer(trailerUrl)
                                            }
                                        )
                                ) {
                                    val trailerThumbReq = remember(artworkUrl) {
                                        if (artworkUrl.isNullOrBlank()) null else {
                                            ImageRequest.Builder(context)
                                                .data(artworkUrl)
                                                .size(480, 270)
                                                .precision(Precision.INEXACT)
                                                .crossfade(true)
                                                .build()
                                        }
                                    }
                                    if (trailerThumbReq != null) {
                                        AsyncImage(
                                            model = trailerThumbReq,
                                            contentDescription = qString(R.string.detail_trailers),
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.56f)))
                                            )
                                    )
                                    Surface(
                                        color = if (trailerFocused) palette.accent else Color.Black.copy(alpha = 0.65f),
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .size(42.dp)
                                            .align(Alignment.Center)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(24.dp))
                                        }
                                    }
                                }
                            }
                        }

                        // MORE LIKE THIS SECTION (TMDB recommendations / similar; reserves height while loading)
                        val showRecsPlaceholder = DetailSectionPlaceholderPolicy.shouldShowMoreLikeThisPlaceholder(
                            recommendationsLoaded = state.recommendationsLoaded,
                            recommendations = state.recommendations
                        )
                        if (state.recommendations.isNotEmpty() || showRecsPlaceholder) {
                            item(key = "more_like_this_section") {
                                val recGap = QuernHomeSpacing.cardHorizontalGap(LocalQuernLayout.current)
                                if (showRecsPlaceholder) {
                                    val screenWidthDp = LocalConfiguration.current.screenWidthDp
                                    val baseW = QuernHomeSpacing.posterWidth(cardSize, LocalQuernLayout.current, screenWidthDp)
                                    val cardW = if (cardShape == CardShapePreset.LANDSCAPE) (baseW * 1.45f).toInt().dp else baseW.dp
                                    val cornerShape = RoundedCornerShape(cardCorner.radiusDp.dp)
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .width(136.dp)
                                                .height(20.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Color.White.copy(alpha = 0.08f))
                                        )
                                        Row(
                                            modifier = Modifier.padding(top = 6.dp, bottom = 10.dp),
                                            horizontalArrangement = Arrangement.spacedBy(recGap)
                                        ) {
                                            repeat(if (isTv) 6 else 3) {
                                                Column(modifier = Modifier.width(cardW)) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .aspectRatio(cardShape.aspectRatio)
                                                            .clip(cornerShape)
                                                            .background(Color.White.copy(alpha = 0.07f))
                                                    )
                                                    if (showPosterLabels) {
                                                        Spacer(Modifier.height(33.dp))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } else {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = qString(R.string.detail_more_like_this),
                                        color = Color.White,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    HomeEdgeScrolling(
                                        enabled = isTv,
                                        leadingInset = recGap,
                                        trailingInset = recGap,
                                        horizontal = true
                                    ) {
                                        LazyRow(
                                            state = moreLikeThisListState,
                                            contentPadding = PaddingValues(top = 6.dp, bottom = 10.dp),
                                            horizontalArrangement = Arrangement.spacedBy(recGap)
                                        ) {
                                            itemsIndexed(
                                                items = state.recommendations,
                                                key = { _, rec -> "rec_${rec.type}_${rec.id}" },
                                                contentType = { _, _ -> "poster" }
                                            ) { index, recItem ->
                                                val recKey = "${recItem.type}_${recItem.id}"
                                                val cardRequester = remember(sessionKey, recKey) {
                                                    moreLikeThisFocusRequesters.getOrPut(recKey) { SafeFocusRequester() }
                                                }
                                                LumaPosterCard(
                                                    item = recItem,
                                                    cardSize = cardSize,
                                                    cardShape = cardShape,
                                                    cardCorner = cardCorner,
                                                    showPosterLabels = showPosterLabels,
                                                    isWatched = WatchedPolicy.isMovieWatched(recItem, watchedMovieIds),
                                                    onLongClick = onRelatedItemLongClick?.let { cb ->
                                                        {
                                                            cb(
                                                                recItem,
                                                                DetailsBackStackEntry(
                                                                    item = item,
                                                                    scrollIndex = detailsListState.firstVisibleItemIndex,
                                                                    scrollOffset = detailsListState.firstVisibleItemScrollOffset,
                                                                    moreLikeThisScrollIndex = moreLikeThisListState.firstVisibleItemIndex,
                                                                    moreLikeThisScrollOffset = moreLikeThisListState.firstVisibleItemScrollOffset,
                                                                    focusedMoreLikeThisKey = recKey,
                                                                    focusedMoreLikeThisIndex = index
                                                                )
                                                            )
                                                        }
                                                    },
                                                    onClick = {
                                                        onOpenRelatedItem(
                                                            recItem,
                                                            DetailsBackStackEntry(
                                                                item = item,
                                                                scrollIndex = detailsListState.firstVisibleItemIndex,
                                                                scrollOffset = detailsListState.firstVisibleItemScrollOffset,
                                                                moreLikeThisScrollIndex = moreLikeThisListState.firstVisibleItemIndex,
                                                                moreLikeThisScrollOffset = moreLikeThisListState.firstVisibleItemScrollOffset,
                                                                focusedMoreLikeThisKey = recKey,
                                                                focusedMoreLikeThisIndex = index
                                                            )
                                                        )
                                                    },
                                                    onFocused = {
                                                        if (!restoreInProgress) lastFocusedRecIndexRef[0] = index
                                                    },
                                                    modifier = Modifier
                                                        .safeFocusRequester(cardRequester)
                                                        .focusProperties {
                                                            up = trailerFocus.destination()
                                                        }
                                                )
                                            }
                                        }
                                    }
                                }
                                }
                            }
                        }

                        // MOVIE / SERIES DETAILS TABLE (Exact Match to Image #2!)
                        item(key = "movie_details_table") {
                            Column(
                                modifier = Modifier.fillMaxWidth(if (isTv) 0.56f else 1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = when {
                                        isEpisodic -> qString(R.string.detail_series_details)
                                        item.type == MediaType.MOVIE -> qString(R.string.detail_movie_details)
                                        else -> qString(R.string.home_hero_details)
                                    },
                                    color = Color.White,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.height(6.dp))

                                val labelRelease = qString(R.string.detail_release_info)
                                val labelRuntime = qString(R.string.detail_runtime)
                                val labelGenres = qString(R.string.detail_genres)
                                val labelDirector = qString(R.string.detail_director)
                                val labelSources = qString(R.string.detail_available_sources)
                                val labelSubtitles = qString(R.string.detail_subtitles)
                                val valSources = if (state.isLoadingStreams) {
                                    qString(R.string.detail_resolving)
                                } else {
                                    qPlural(R.plurals.detail_streams_count, state.streams.size, state.streams.size)
                                }
                                val valSubtitles = qPlural(R.plurals.detail_subtitles_languages, state.subtitles.size, state.subtitles.size)

                                val rows = buildList {
                                    item.year?.takeIf { it.isNotBlank() }?.let { add(labelRelease to it) }
                                    formattedRuntime?.let { add(labelRuntime to it) }
                                    if (item.genres.isNotEmpty()) add(labelGenres to item.genres.joinToString(", "))
                                    if (detail.director.isNotEmpty()) add(labelDirector to detail.director.joinToString(", "))
                                    add(labelSources to valSources)
                                    if (state.subtitles.isNotEmpty()) add(labelSubtitles to valSubtitles)
                                }

                                rows.forEachIndexed { idx, (label, value) ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = label,
                                            color = Color.White.copy(alpha = 0.65f),
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.width(145.dp)
                                        )
                                        Text(
                                            text = value,
                                            color = Color.White,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    }

                    if (showMoreMenu) {
                        val selectedEp = state.selectedEpisode
                        val selectedEpWatched = selectedEp != null && selectedEp.id in watchedEpisodeIds
                        DetailMoreMenuDialog(
                            hasResume = hasResume,
                            isFavorite = isFavorite,
                            isSeries = isEpisodic && detail.episodes.isNotEmpty(),
                            isMovieWatched = isMovieWatched,
                            selectedEpisode = selectedEp,
                            isSelectedEpisodeWatched = selectedEpWatched,
                            isSeasonWatched = isSeasonWatched,
                            isSeriesWatched = isSeriesWatched,
                            trailerUrl = trailerUrl,
                            onAllSources = {
                                pendingMoreFocusReturn = false
                                showMoreMenu = false
                                onRememberPlaybackOrigin(null)
                                pendingStartOver = false
                                streamsReturnTarget = StreamsReturnTarget.MoreButton
                                showStreamsOverlay = true
                            },
                            onStartOver = {
                                pendingMoreFocusReturn = false
                                showMoreMenu = false
                                onRememberPlaybackOrigin(null)
                                if (shouldStartDirectlyForPlay) {
                                    searchingEpisodeId = null
                                    pendingStartOver = false
                                    onPlayBestSource(true) {
                                        pendingStartOver = true
                                        streamsReturnTarget = StreamsReturnTarget.MoreButton
                                        showStreamsOverlay = true
                                    }
                                } else {
                                    pendingStartOver = true
                                    streamsReturnTarget = StreamsReturnTarget.MoreButton
                                    showStreamsOverlay = true
                                }
                            },
                            onToggleFavorite = {
                                showMoreMenu = false
                                onToggleFavorite(item)
                            },
                            onToggleMovieWatched = {
                                showMoreMenu = false
                                onToggleMovieWatched(item, !isMovieWatched)
                            },
                            onToggleSelectedEpisodeWatched = if (selectedEp != null) {
                                {
                                    showMoreMenu = false
                                    onToggleEpisodeWatched(selectedEp, !selectedEpWatched)
                                }
                            } else null,
                            onToggleSeasonWatched = {
                                showMoreMenu = false
                                onToggleSeasonWatched(state.selectedSeason, !isSeasonWatched)
                            },
                            onToggleSeriesWatched = {
                                showMoreMenu = false
                                onToggleSeriesWatched(!isSeriesWatched)
                            },
                            onWatchTrailer = { url ->
                                showMoreMenu = false
                                openTrailer(url)
                            },
                            onDebugTestFailover = if (BuildConfig.DEBUG && onDebugTestFailover != null) {
                                {
                                    pendingMoreFocusReturn = false
                                    showMoreMenu = false
                                    onDebugTestFailover { showStreamsOverlay = true }
                                }
                            } else null,
                            onDismiss = { showMoreMenu = false }
                        )
                    }

                    episodeMenuTarget?.let { targetEp ->
                        val epWatched = targetEp.id in watchedEpisodeIds
                        val safeDialogEpTitle = SpoilerShieldPolicy.safeEpisodeTitle(
                            hideSpoilers = hideEpisodeSpoilers,
                            episodeId = targetEp.id,
                            episodeNumber = targetEp.episodeNumber,
                            originalTitle = targetEp.title,
                            watchedEpisodeIds = watchedEpisodeIds,
                            isArabic = isRtl
                        )
                        EpisodeActionDialog(
                            episode = targetEp,
                            displayTitle = safeDialogEpTitle,
                            isWatched = epWatched,
                            onOpenSources = {
                                episodeMenuTarget = null
                                onRememberPlaybackOrigin(targetEp.id)
                                onSelectEpisode(targetEp)
                                pendingStartOver = false
                                streamsReturnTarget = StreamsReturnTarget.EpisodeCard(targetEp.id)
                                showStreamsOverlay = true
                            },
                            onToggleWatched = {
                                episodeMenuTarget = null
                                onToggleEpisodeWatched(targetEp, !epWatched)
                            },
                            onDismiss = { episodeMenuTarget = null }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ImdbInlineBadge(rating: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Surface(
            color = Color(0xFFF5C518),
            shape = RoundedCornerShape(4.dp)
        ) {
            Text(
                text = "IMDb",
                color = Color.Black,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
            )
        }
        Text(
            text = rating,
            color = Color(0xFFF5C518),
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

private sealed interface StreamsReturnTarget {
    data object PlayCta : StreamsReturnTarget
    data object MoreButton : StreamsReturnTarget
    data class EpisodeCard(val episodeId: String) : StreamsReturnTarget
}

private fun isolateLatinIfRtl(text: String, isRtl: Boolean): String =
    if (isRtl && text.any { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' }) {
        "\u2066$text\u2069"
    } else {
        text
    }

@Composable
private fun StreamsPanelCard(
    providerTabs: List<String>,
    streamFilter: String,
    onFilterSelected: (String) -> Unit,
    filteredStreams: List<StreamSource>,
    suspectStreamIds: Set<String>,
    bestSourceId: String?,
    matchedSourceId: String?,
    bestSourceReason: SourceSelectionReason?,
    deviceSourceFilter: DeviceSourceFilter,
    isLoadingStreams: Boolean,
    resolvingStreamId: String?,
    subtitlesCount: Int,
    statusMessage: String?,
    allFilterFocus: FocusRequester,
    firstStreamFocus: FocusRequester,
    onUserNavigated: () -> Unit,
    onPlayStream: (StreamSource) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalQuernPalette.current
    Surface(
        color = Color(0xDF0A0C10),
        shape = RoundedCornerShape(22.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            val labelAll = qString(R.string.detail_filter_all)
            val labelCached = qString(R.string.detail_filter_cached)
            fun filterDisplayLabel(tab: String): String = when (tab) {
                FILTER_ALL -> labelAll
                FILTER_4K -> "4K"
                FILTER_CACHED -> labelCached
                else -> tab
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(providerTabs) { tab ->
                    DetailFilterPill(
                        label = filterDisplayLabel(tab),
                        selected = tab == streamFilter,
                        modifier = if (tab == FILTER_ALL) Modifier.focusRequester(allFilterFocus) else Modifier,
                        onClick = { onFilterSelected(tab) }
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (streamFilter == FILTER_ALL) {
                            qPlural(R.plurals.detail_active_sources_count, filteredStreams.size, filteredStreams.size)
                        } else {
                            qPlural(R.plurals.detail_filtered_sources_count, filteredStreams.size, filterDisplayLabel(streamFilter), filteredStreams.size)
                        },
                        color = Color(0xFF94A3B8),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (isLoadingStreams && filteredStreams.isNotEmpty()) {
                        CircularProgressIndicator(
                            color = palette.focusRing,
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 1.8.dp
                        )
                    }
                }
                if (subtitlesCount > 0) {
                    Text(
                        text = qPlural(R.plurals.detail_subtitles_ready, subtitlesCount, subtitlesCount),
                        color = LumaGreen,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            if (isLoadingStreams && filteredStreams.isEmpty()) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(color = palette.focusRing, modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Text(qString(R.string.detail_fetching_streams), color = LumaTextSecondary, fontSize = 13.sp)
                    }
                }
            } else if (filteredStreams.isEmpty()) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = statusMessage ?: qString(R.string.detail_no_matching_streams),
                        color = LumaTextSecondary,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                val streamKeys = remember(filteredStreams) {
                    SeriesSourceMatcher.stableStreamKeys(filteredStreams)
                }
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown &&
                                (ev.key == Key.DirectionUp || ev.key == Key.DirectionDown ||
                                    ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight)
                            ) {
                                onUserNavigated()
                            }
                            false
                        },
                    contentPadding = PaddingValues(bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(filteredStreams, key = { idx, _ -> streamKeys[idx] }) { index, stream ->
                        val isSuspect = stream.id in suspectStreamIds
                        val isSameAsLast = !isSuspect && matchedSourceId != null && stream.id == matchedSourceId
                        val isRecommended = !isSuspect && !isSameAsLast &&
                            stream.id == bestSourceId && bestSourceReason != null
                        StreamSourceCard(
                            stream = stream,
                            isResolving = resolvingStreamId == stream.id,
                            isSuspect = isSuspect,
                            isSameAsLastEpisode = isSameAsLast,
                            isRecommended = isRecommended,
                            outsideDeviceFilter = deviceSourceFilter.isActive &&
                                !HonestSourceInfo.matchesDeviceFilter(stream, deviceSourceFilter),
                            modifier = if (index == 0) Modifier.focusRequester(firstStreamFocus) else Modifier,
                            onClick = { onPlayStream(stream) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailMoreMenuDialog(
    hasResume: Boolean,
    isFavorite: Boolean,
    isSeries: Boolean,
    isMovieWatched: Boolean,
    selectedEpisode: Episode?,
    isSelectedEpisodeWatched: Boolean,
    isSeasonWatched: Boolean,
    isSeriesWatched: Boolean,
    trailerUrl: String?,
    onAllSources: () -> Unit,
    onStartOver: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleMovieWatched: () -> Unit,
    onToggleSelectedEpisodeWatched: (() -> Unit)?,
    onToggleSeasonWatched: () -> Unit,
    onToggleSeriesWatched: () -> Unit,
    onWatchTrailer: (String) -> Unit,
    onDebugTestFailover: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val palette = LocalQuernPalette.current
    val firstItemFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { firstItemFocus.requestFocus() }
    }

    QuernAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated,
        title = {
            Text(
                text = qString(R.string.detail_more_options),
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DetailMenuOptionRow(
                    icon = Icons.AutoMirrored.Filled.List,
                    label = qString(R.string.detail_all_sources),
                    modifier = Modifier.focusRequester(firstItemFocus),
                    onClick = onAllSources
                )
                if (hasResume) {
                    DetailMenuOptionRow(
                        icon = Icons.Default.Replay,
                        label = qString(R.string.detail_start_over),
                        onClick = onStartOver
                    )
                }
                DetailMenuOptionRow(
                    icon = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    label = qString(
                        if (isFavorite) R.string.detail_remove_favorite else R.string.detail_add_favorite
                    ),
                    iconTintOverride = if (isFavorite) LumaRose else null,
                    onClick = onToggleFavorite
                )
                if (!isSeries) {
                    DetailMenuOptionRow(
                        icon = if (isMovieWatched) Icons.Default.VisibilityOff else Icons.Default.CheckCircle,
                        label = qString(
                            if (isMovieWatched) R.string.detail_mark_unwatched else R.string.detail_mark_watched
                        ),
                        iconTintOverride = if (isMovieWatched) null else LumaGreen,
                        onClick = onToggleMovieWatched
                    )
                } else {
                    if (selectedEpisode != null && onToggleSelectedEpisodeWatched != null) {
                        val epTag = qString(R.string.episode_short_tag, selectedEpisode.seasonNumber, selectedEpisode.episodeNumber)
                        val baseLabel = qString(
                            if (isSelectedEpisodeWatched) R.string.detail_mark_unwatched else R.string.detail_mark_watched
                        )
                        DetailMenuOptionRow(
                            icon = if (isSelectedEpisodeWatched) Icons.Default.VisibilityOff else Icons.Default.CheckCircle,
                            label = "$baseLabel ($epTag)",
                            iconTintOverride = if (isSelectedEpisodeWatched) null else LumaGreen,
                            onClick = onToggleSelectedEpisodeWatched
                        )
                    }
                    DetailMenuOptionRow(
                        icon = if (isSeasonWatched) Icons.Default.VisibilityOff else Icons.Default.CheckCircle,
                        label = qString(
                            if (isSeasonWatched) R.string.detail_mark_season_unwatched else R.string.detail_mark_season_watched
                        ),
                        iconTintOverride = if (isSeasonWatched) null else LumaGreen,
                        onClick = onToggleSeasonWatched
                    )
                    DetailMenuOptionRow(
                        icon = if (isSeriesWatched) Icons.Default.VisibilityOff else Icons.Default.CheckCircle,
                        label = qString(
                            if (isSeriesWatched) R.string.detail_mark_series_unwatched else R.string.detail_mark_series_watched
                        ),
                        iconTintOverride = if (isSeriesWatched) null else LumaGreen,
                        onClick = onToggleSeriesWatched
                    )
                }
                if (!trailerUrl.isNullOrBlank()) {
                    DetailMenuOptionRow(
                        icon = Icons.Default.PlayArrow,
                        label = qString(R.string.detail_watch_trailer),
                        onClick = { onWatchTrailer(trailerUrl) }
                    )
                }
                if (BuildConfig.DEBUG && onDebugTestFailover != null) {
                    DetailMenuOptionRow(
                        icon = Icons.Default.Bolt,
                        label = "Debug: Test failover (broken URL)",
                        onClick = onDebugTestFailover
                    )
                }
            }
        },
        confirmButton = {
            var closeFocused by remember { mutableStateOf(false) }
            Surface(
                color = if (closeFocused) palette.accent else Color.White.copy(alpha = 0.14f),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(
                    width = if (closeFocused) 2.5.dp else 1.dp,
                    color = if (closeFocused) palette.focusRing else Color.White.copy(alpha = 0.22f)
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .tvClickable(
                        onFocusChangedState = { closeFocused = it },
                        onClick = onDismiss
                    )
            ) {
                Text(
                    text = qString(R.string.common_close),
                    color = if (closeFocused) palette.onAccent else Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    )
}

@Composable
private fun EpisodeActionDialog(
    episode: Episode,
    displayTitle: String = episode.title,
    isWatched: Boolean,
    onOpenSources: () -> Unit,
    onToggleWatched: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalQuernPalette.current
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { firstFocus.requestFocus() }
    }
    QuernAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated,
        title = {
            val dlgEpTag = qString(R.string.episode_short_tag, episode.seasonNumber, episode.episodeNumber)
            Text(
                text = "$dlgEpTag · $displayTitle",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DetailMenuOptionRow(
                    icon = if (isWatched) Icons.Default.VisibilityOff else Icons.Default.CheckCircle,
                    label = qString(if (isWatched) R.string.detail_mark_unwatched else R.string.detail_mark_watched),
                    iconTintOverride = if (isWatched) null else LumaGreen,
                    modifier = Modifier.focusRequester(firstFocus),
                    onClick = onToggleWatched
                )
                DetailMenuOptionRow(
                    icon = Icons.AutoMirrored.Filled.List,
                    label = qString(R.string.detail_all_sources),
                    onClick = onOpenSources
                )
            }
        },
        confirmButton = {
            var closeFocused by remember { mutableStateOf(false) }
            Surface(
                color = if (closeFocused) palette.accent else Color.White.copy(alpha = 0.14f),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(
                    width = if (closeFocused) 2.5.dp else 1.dp,
                    color = if (closeFocused) palette.focusRing else Color.White.copy(alpha = 0.22f)
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .tvClickable(
                        onFocusChangedState = { closeFocused = it },
                        onClick = onDismiss
                    )
            ) {
                Text(
                    text = qString(R.string.common_close),
                    color = if (closeFocused) palette.onAccent else Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    )
}

@Composable
private fun DetailMenuOptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    iconTintOverride: Color? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalQuernPalette.current
    var focused by remember { mutableStateOf(false) }
    Surface(
        color = if (focused) palette.accent else palette.surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(
            width = if (focused) 2.dp else 1.dp,
            color = if (focused) palette.focusRing else palette.border
        ),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .tvClickable(
                onFocusChangedState = { focused = it },
                onClick = onClick
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused) palette.onAccent else (iconTintOverride ?: Color.White),
                modifier = Modifier.size(19.dp)
            )
            Text(
                text = label,
                color = if (focused) palette.onAccent else Color.White,
                fontSize = 14.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DetailCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tintOverride: Color? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalQuernPalette.current
    var focused by remember { mutableStateOf(false) }
    Surface(
        color = if (focused) palette.accent else LumaGlassFillStrong,
        shape = CircleShape,
        border = BorderStroke(if (focused) 2.5.dp else 1.dp, if (focused) palette.focusRing else LumaGlassBorder),
        modifier = modifier
            .size(if (LocalQuernLayout.current == QuernLayoutClass.COMPACT) 48.dp else 42.dp)
            .clip(CircleShape)
            .tvClickable(
                onFocusChangedState = { focused = it },
                onClick = onClick
            )
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (focused) palette.onAccent else (tintOverride ?: Color.White),
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
private fun DetailFilterPill(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalQuernPalette.current
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> palette.accent
        selected -> palette.accent.copy(alpha = 0.78f)
        else -> Color(0xFF191D26)
    }
    val fg = if (focused || selected) palette.onAccent else Color.White

    val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    Surface(
        color = bg,
        shape = RoundedCornerShape(999.dp),
        border = if (focused) BorderStroke(2.dp, palette.focusRing) else null,
        modifier = modifier
            .then(if (isCompact) Modifier.heightIn(min = 48.dp) else Modifier)
            .clip(RoundedCornerShape(999.dp))
            .tvClickable(
                onFocusChangedState = { focused = it },
                onClick = onClick
            )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(
                horizontal = if (isCompact) 16.dp else 14.dp,
                vertical = if (isCompact) 12.dp else 7.dp
            )
        ) {
            Text(
                text = label,
                color = fg,
                fontSize = if (isCompact) 13.sp else 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StreamSourceCard(
    stream: StreamSource,
    isResolving: Boolean,
    modifier: Modifier = Modifier,
    isSuspect: Boolean = false,
    isSameAsLastEpisode: Boolean = false,
    isRecommended: Boolean = false,
    outsideDeviceFilter: Boolean = false,
    onClick: () -> Unit
) {
    val palette = LocalQuernPalette.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    var focused by remember { mutableStateOf(false) }

    val info = remember(stream, isSuspect) {
        SourceDisplayParser.parse(stream, isSuspect = isSuspect)
    }
    val showReady = remember(stream, isSuspect) {
        SourceDisplayParser.showReadyChip(stream, isSuspect)
    }
    val showPlugin = remember(stream.origin) {
        SourceDisplayParser.showPluginChip(stream)
    }
    val secondaryChip = remember(isSuspect, outsideDeviceFilter, isSameAsLastEpisode, isRecommended, stream.needsDebridResolution) {
        SourceDisplayParser.pickSecondaryChip(
            isSuspect = isSuspect,
            matchesDeviceFilter = !outsideDeviceFilter,
            isSameAsLastEpisode = isSameAsLastEpisode,
            isRecommended = isRecommended,
            needsDebridResolution = stream.needsDebridResolution && !stream.isCached
        )
    }

    val line2Text = remember(info, isRtl) {
        buildList {
            info.sourceType?.let { add(it) }
            info.codec?.let { add(it) }
            if (info.languageTokens.isNotEmpty()) {
                add(info.languageTokens.joinToString(" · "))
            }
        }.joinToString(" · ").takeIf { it.isNotEmpty() }?.let { isolateLatinIfRtl(it, isRtl) }
    }

    val line3Text = remember(info, isRtl) {
        listOfNotNull(info.providerName, info.fileName)
            .joinToString(" · ")
            .takeIf { it.isNotEmpty() }
            ?.let { isolateLatinIfRtl(it, isRtl) }
    }

    val hasAnyChip = showReady || showPlugin || secondaryChip != SourceSecondaryChip.NONE

    Surface(
        color = if (focused) Color(0xFF1C2330) else Color(0xFF13151B),
        shape = RoundedCornerShape(12.dp),
        border = if (focused) BorderStroke(2.dp, palette.focusRing) else BorderStroke(1.dp, Color.White.copy(alpha = 0.06f)),
        modifier = modifier
            .fillMaxWidth()
            .then(if (isCompact) Modifier.heightIn(min = 48.dp) else Modifier)
            .clip(RoundedCornerShape(12.dp))
            .tvClickable(
                enabled = !isResolving,
                onFocusChangedState = { focused = it },
                onClick = onClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = if (isCompact) 10.dp else 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                if (info.useFallback) {
                    Text(
                        text = isolateLatinIfRtl(info.fallbackTitle.ifBlank { stream.providerName }, isRtl),
                        color = if (focused) palette.focusRing else Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!info.fallbackLine.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = isolateLatinIfRtl(info.fallbackLine, isRtl),
                            color = Color(0xFF9AA5B4),
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    // Line 1: resolution (prominent), then HDR · audio with channels · size
                    val line1MetaText = info.line1Meta
                        .joinToString(" · ")
                        .takeIf { it.isNotEmpty() }
                        ?.let { isolateLatinIfRtl(it, isRtl) }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (info.resolution != null) {
                            Text(
                                text = isolateLatinIfRtl(info.resolution, isRtl),
                                color = if (focused) palette.focusRing else Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1
                            )
                        }
                        if (line1MetaText != null) {
                            Text(
                                text = line1MetaText,
                                color = if (info.resolution == null) {
                                    if (focused) palette.focusRing else Color.White
                                } else {
                                    Color(0xFFD1D9E6)
                                },
                                fontSize = 12.5.sp,
                                fontWeight = if (info.resolution == null) FontWeight.Bold else FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                    }

                    // Line 2: source type · codec · explicit languages (up to 3 +N)
                    if (line2Text != null) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = line2Text,
                            color = Color(0xFFB3BDCC),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Line 3: provider name · original file name (one line, faint)
                    if (line3Text != null) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = line3Text,
                            color = Color(0xFF7D8899),
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (hasAnyChip) {
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (showReady) {
                            LumaBadgeChip("⚡ ${qString(R.string.stream_badge_cached)}", LumaGreen)
                        }
                        when (secondaryChip) {
                            SourceSecondaryChip.MAY_NOT_PLAY ->
                                LumaBadgeChip(qString(R.string.stream_badge_may_not_play), LumaAmber)
                            SourceSecondaryChip.FILTERED_OUT ->
                                LumaBadgeChip(qString(R.string.stream_badge_filtered_device), LumaAmber)
                            SourceSecondaryChip.SAME_AS_LAST_EPISODE ->
                                LumaBadgeChip(qString(R.string.stream_badge_same_as_last), LumaGreen)
                            SourceSecondaryChip.RECOMMENDED ->
                                LumaBadgeChip(qString(R.string.stream_badge_recommended), LumaGreen)
                            SourceSecondaryChip.RESOLVE_VIA_DEBRID ->
                                LumaBadgeChip(qString(R.string.detail_resolve_via_debrid), LumaAmber)
                            SourceSecondaryChip.NONE -> Unit
                        }
                        if (showPlugin) {
                            LumaBadgeChip(SourceOrigin.PLUGIN.displayName, palette.accent)
                        }
                    }
                }
            }

            Spacer(Modifier.width(12.dp))

            if (isResolving) {
                CircularProgressIndicator(
                    color = palette.focusRing,
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(if (focused) palette.accent else Color.White.copy(alpha = 0.10f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (stream.isCached) Icons.Default.Bolt else Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = if (focused) palette.onAccent else Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

private val RUNTIME_ISO_REGEX = Regex("""^PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?$""", RegexOption.IGNORE_CASE)
private val RUNTIME_CLOCK_REGEX = Regex("""^(\d+):([0-5]\d):([0-5]\d)$""")
private val RUNTIME_HM_REGEX = Regex("""^(\d+)\s*(?:h|hr|hrs|hour|hours)\b(?:\s*(\d+)\s*(?:m|min|mins|minute|minutes)\b)?$""", RegexOption.IGNORE_CASE)
private val RUNTIME_MIN_REGEX = Regex("""^(\d+)(?:\s*(?:m|min|mins|minute|minutes))?$""", RegexOption.IGNORE_CASE)

internal fun formatRuntimeReadable(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val s = raw.trim()
    val totalMins: Int = when {
        RUNTIME_ISO_REGEX.matches(s) -> {
            val m = RUNTIME_ISO_REGEX.matchEntire(s)!!
            val hStr = m.groupValues[1]
            val mStr = m.groupValues[2]
            val sStr = m.groupValues[3]
            if (hStr.isEmpty() && mStr.isEmpty() && sStr.isEmpty()) return raw
            val h = hStr.toIntOrNull() ?: 0
            val mins = mStr.toIntOrNull() ?: 0
            val secs = sStr.toIntOrNull() ?: 0
            h * 60 + mins + if (secs >= 30) 1 else 0
        }
        RUNTIME_CLOCK_REGEX.matches(s) -> {
            val m = RUNTIME_CLOCK_REGEX.matchEntire(s)!!
            val h = m.groupValues[1].toIntOrNull() ?: return raw
            val mins = m.groupValues[2].toIntOrNull() ?: return raw
            h * 60 + mins
        }
        RUNTIME_HM_REGEX.matches(s) -> {
            val m = RUNTIME_HM_REGEX.matchEntire(s)!!
            val h = m.groupValues[1].toIntOrNull() ?: return raw
            val mins = m.groupValues[2].toIntOrNull() ?: 0
            h * 60 + mins
        }
        RUNTIME_MIN_REGEX.matches(s) -> {
            val m = RUNTIME_MIN_REGEX.matchEntire(s)!!
            m.groupValues[1].toIntOrNull() ?: return raw
        }
        else -> return raw
    }
    if (totalMins <= 0) return raw
    val h = totalMins / 60
    val m = totalMins % 60
    return when {
        h > 0 && m > 0 -> "${h}h ${m}m"
        h > 0 -> "${h}h"
        else -> "${m}m"
    }
}

private fun formatTimeShort(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(java.util.Locale.US, "%d:%02d", m, s)
    }
}
