package com.quern.app.player

import com.quern.app.ui.components.QuernLayoutClass
import com.quern.app.ui.components.LocalQuernLayout
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import com.quern.app.ui.components.compactTouchTarget
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.Typeface
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.util.Log
import android.util.TypedValue
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.quern.app.domain.model.Episode
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import com.quern.app.ui.components.QuernAlertDialog as AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onKeyEvent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.text.Cue
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.metadata.id3.ChapterFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.quern.app.BuildConfig
import com.quern.app.R
import com.quern.app.data.DiscoveryAndLanguageHelper
import com.quern.app.data.SourceStreamGuard
import com.quern.app.data.local.SeriesPreference
import com.quern.app.data.local.SeriesSkipTimings
import com.quern.app.data.metadata.ChapterSegmentKind
import com.quern.app.data.metadata.DetectedSkipSegments
import com.quern.app.data.metadata.IntroDbClient
import com.quern.app.data.metadata.MediaChapter
import com.quern.app.data.metadata.MkvChapterReader
import com.quern.app.domain.model.AppLanguage
import com.quern.app.domain.model.AppSettings
import com.quern.app.domain.model.DefaultAspectMode
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.PlayerEngine
import com.quern.app.domain.model.StreamSource
import com.quern.app.domain.model.SubtitleLanguage
import com.quern.app.domain.model.SubtitleTrack
import com.quern.app.data.runSuspendCatching
import com.quern.app.ui.components.QuernBrandMark
import com.quern.app.ui.components.tvClickable
import com.quern.app.ui.components.bidiIsolate
import com.quern.app.ui.theme.LocalQuernAccent
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LumaCyan
import com.quern.app.ui.theme.LumaGreen
import com.quern.app.ui.theme.LumaRed
import com.quern.app.ui.theme.formatEpisodeTagForDisplay
import com.quern.app.ui.theme.qString
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

data class PlaybackRequest(
    val contentId: String,
    val title: String,
    val subtitle: String? = null,
    val mediaType: MediaType = MediaType.MOVIE,
    val rawType: String? = null,
    val imdbId: String? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val logoUrl: String? = null,
    val episodeId: String? = null,
    val nextEpisodeTitle: String? = null,
    val stream: StreamSource,
    val externalSubtitles: List<SubtitleTrack> = emptyList(),
    val startPositionMs: Long = 0L,
    val introStartMs: Long? = null,
    val introEndMs: Long? = null,
    val outroStartMs: Long? = null,
    val outroEndMs: Long? = null,
    val sessionId: Long = System.nanoTime(),
    val switchedEpisode: Boolean = false,
    val sourceMemoryTitle: MediaItem? = null,
    val expectedRuntimeMinutes: Int? = null,
    val availableSources: List<StreamSource> = emptyList(),
    val failoverQueue: List<StreamSource> = emptyList(),
    val pauseForStillWatching: Boolean = false,
    val episodeIntroTimings: SeriesSkipTimings? = null,
    val seriesIntroTimings: SeriesSkipTimings? = null,
    val seriesPreference: SeriesPreference? = null,
    /** Subtitle timing chosen earlier for this movie or episode; null follows the default. */
    val savedSubtitleOffsetMs: Long? = null
)

@Stable
private class PlayerClockState(initialPositionMs: Long) {
    val positionMsState = mutableLongStateOf(initialPositionMs)
    val durationMsState = mutableLongStateOf(0L)

    var positionMs: Long
        get() = positionMsState.longValue
        set(value) { positionMsState.longValue = value }

    var durationMs: Long
        get() = durationMsState.longValue
        set(value) { durationMsState.longValue = value }
}

private data class TrackOption(
    val label: String,
    val group: Tracks.Group?,
    val trackIndex: Int,
    val selected: Boolean,
    val language: String? = null
)

private data class TrackPreferenceState(
    val audioLanguage: String? = null,
    val audioLabel: String? = null,
    val subtitlesDisabled: Boolean? = null,
    val subtitleLanguage: String? = null,
    val subtitleLabel: String? = null
)

private const val MAX_AUTO_FAILOVER_ATTEMPTS = 3
private const val EARLY_ERROR_WINDOW_MS = 15_000L
private val PlayerTimelinePlayedStart = Color(0xFFE2E8F0)
private val PlayerTimelinePlayedEnd = Color(0xFFFFFFFF)
private val PlayerEpisodeLabelTint = Color(0xFFCBD5E1)
private val PlayerHudTopGradient = Brush.verticalGradient(
    colors = listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)
)
private val PlayerHudBottomGradient = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to Color.Transparent,
        0.70f to Color.Transparent,
        0.86f to Color.Black.copy(alpha = 0.72f),
        1.0f to Color.Black.copy(alpha = 0.94f)
    )
)

/** Image cues have no text and are left alone; styling spans survive the edits. */
@UnstableApi
private fun fixRtlCue(cue: Cue, language: String?): Cue {
    val text = cue.text ?: return cue
    val edits = RtlSubtitleText.edits(text.toString(), language)
    if (edits.isEmpty()) return cue
    val builder = SpannableStringBuilder(text)
    edits.forEach { builder.replace(it.start, it.end, it.replacement) }
    return cue.buildUpon().setText(builder).build()
}

@UnstableApi
private class OffsetSubtitleParserFactory(
    private val offsetMsRef: AtomicLong
) : SubtitleParser.Factory {
    private val delegate = DefaultSubtitleParserFactory()

    override fun supportsFormat(format: Format): Boolean = delegate.supportsFormat(format)

    override fun getCueReplacementBehavior(format: Format): Int = delegate.getCueReplacementBehavior(format)

    override fun create(format: Format): SubtitleParser {
        val inner = delegate.create(format)
        return object : SubtitleParser {
            override fun parse(
                data: ByteArray,
                offset: Int,
                length: Int,
                outputOptions: SubtitleParser.OutputOptions,
                output: Consumer<CuesWithTiming>
            ) {
                val shiftUs = offsetMsRef.get() * 1000L
                val utf8 = SubtitleCharset.toUtf8(data, offset, length, format.language)
                val bytes = utf8 ?: data
                inner.parse(bytes, if (utf8 == null) offset else 0, utf8?.size ?: length, outputOptions) { cues ->
                    val shiftedStart = if (cues.startTimeUs == C.TIME_UNSET) {
                        C.TIME_UNSET
                    } else {
                        (cues.startTimeUs + shiftUs).coerceAtLeast(0L)
                    }
                    val fixed = cues.cues.map { fixRtlCue(it, format.language) }
                    output.accept(CuesWithTiming(fixed, shiftedStart, cues.durationUs))
                }
            }

            override fun reset() = inner.reset()

            override fun getCueReplacementBehavior(): Int = inner.cueReplacementBehavior
        }
    }
}

@kotlin.OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@OptIn(UnstableApi::class)
@Composable
fun QuernPlayerScreen(
    request: PlaybackRequest,
    settings: AppSettings,
    okHttpClient: OkHttpClient,
    mkvChapterReader: MkvChapterReader? = null,
    watchTogetherProfileIds: Set<String> = emptySet(),
    onToggleWatchTogetherProfile: (String) -> Unit = {},
    onProgressUpdate: (positionMs: Long, durationMs: Long, isPlaying: Boolean) -> Unit,
    onPlaybackStop: (positionMs: Long, durationMs: Long) -> Unit = { _, _ -> },
    episodes: List<Episode> = emptyList(),
    watchedEpisodes: Set<String> = emptySet(),
    episodeProgress: Map<String, Float> = emptyMap(),
    episodeSwitch: EpisodeSwitchState = EpisodeSwitchState(),
    onPlayEpisode: (String?, EpisodeReason, () -> Pair<Long, Long>) -> Boolean = { _, _, _ -> false },
    onCancelEpisode: () -> Unit = {},
    onPreloadNextEpisode: () -> Unit = {},
    onUserInteraction: () -> Unit = {},
    onSaveSeriesAudio: (language: String?, label: String?) -> Unit = { _, _ -> },
    onSaveSeriesSubtitle: (disabled: Boolean, language: String?, label: String?) -> Unit = { _, _, _ -> },
    onFetchAutoSkipSegments: suspend () -> DetectedSkipSegments? = { null },
    onResolveStream: suspend (StreamSource) -> StreamSource? = { it.takeIf { s -> s.isDirectlyPlayable } },
    onActiveStreamChanged: (StreamSource) -> Unit = {},
    onSubtitleOffsetChanged: (contentId: String, offsetMs: Long) -> Unit = { _, _ -> },
    onRecordSourceResult: (StreamSource, Boolean) -> Unit = { _, _ -> },
    onFirstFrameRendered: () -> Unit = {},
    onSourceSwitched: (isAutoFailover: Boolean) -> Unit = {},
    onPlaybackFailure: (errorCodeName: String) -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val accent = LocalQuernAccent.current
    val palette = LocalQuernPalette.current
    val isAr = settings.effectiveLanguage == AppLanguage.ARABIC
    var engineNotice by remember { mutableStateOf<String?>(null) }
    var seekToast by remember(request.sessionId) { mutableStateOf<String?>(null) }

    val lineSyncNeedsSubtitlesText = qString(R.string.player_line_sync_needs_subtitles)
    val lineSyncAddonOnlyText = qString(R.string.player_line_sync_addon_only)
    val switchedSourceText = qString(R.string.player_switched_source)
    val switchingSourceText = qString(R.string.player_switching_source)
    val failoverExhaustedText = qString(R.string.player_failover_exhausted)
    val shortStreamRejectedText = qString(R.string.player_short_stream_rejected)
    val compactEpisodeCode = remember(
        request.sessionId,
        request.mediaType,
        request.subtitle,
        request.episodeId,
        request.contentId
    ) {
        SeriesPlaybackPolicy.formatCompactEpisodeCode(
            mediaType = request.mediaType,
            subtitle = request.subtitle,
            episodeId = request.episodeId,
            contentId = request.contentId
        )
    }

    val nextRefusedText = qString(R.string.toast_playback_failed)

    val startingSubtitleOffsetMs = request.savedSubtitleOffsetMs ?: settings.defaultSubtitleOffsetMs
    val screen = remember { PlayerScreenState() }
    val session = remember(request.sessionId) { PlayerSessionState(request, startingSubtitleOffsetMs) }
    val activeStream by session.activeStream
    val stream = remember(request.sessionId, activeStream.url) { PlayerStreamState() }
    val focus = remember { PlayerFocus() }
    val activeStreamRef = remember(request.sessionId) { AtomicReference(request.stream) }
    val clock = remember(request.sessionId) { PlayerClockState(request.startPositionMs) }
    val playbackSpeedState = remember(settings.defaultPlaybackSpeed) { mutableFloatStateOf(settings.defaultPlaybackSpeed) }
    val resizeModeState = remember(settings.defaultAspectMode) {
        mutableIntStateOf(
            when (settings.defaultAspectMode) {
                DefaultAspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                DefaultAspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                DefaultAspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            }
        )
    }
    val countdownRemainingState = remember(request.sessionId, settings.nextEpisodeCountdownSec) {
        mutableIntStateOf(settings.nextEpisodeCountdownSec)
    }
    val thumbnailProvider = remember(request.sessionId, activeStream.url, okHttpClient) {
        SeekPreviewThumbnailProvider(stream = activeStream, httpClient = okHttpClient)
    }
    val thumbnailStreamDisabledState = thumbnailProvider.streamDisabled.collectAsState()
    val seekStepMs = settings.seekStepSeconds.coerceIn(5, 30) * 1000L
    val subtitleOffsetRef = remember(request.sessionId) { AtomicLong(startingSubtitleOffsetMs) }
    val effectiveMkvReader = remember(okHttpClient, mkvChapterReader) {
        mkvChapterReader ?: MkvChapterReader(okHttpClient)
    }
    val args = PlayerArgs(
        request = request,
        settings = settings,
        okHttpClient = okHttpClient,
        mkvChapterReader = mkvChapterReader,
        watchTogetherProfileIds = watchTogetherProfileIds,
        onToggleWatchTogetherProfile = onToggleWatchTogetherProfile,
        onProgressUpdate = onProgressUpdate,
        onPlaybackStop = onPlaybackStop,
        episodes = episodes,
        watchedEpisodes = watchedEpisodes,
        episodeProgress = episodeProgress,
        episodeSwitch = episodeSwitch,
        onPlayEpisode = onPlayEpisode,
        onCancelEpisode = onCancelEpisode,
        onPreloadNextEpisode = onPreloadNextEpisode,
        onUserInteraction = onUserInteraction,
        onSaveSeriesAudio = onSaveSeriesAudio,
        onSaveSeriesSubtitle = onSaveSeriesSubtitle,
        onFetchAutoSkipSegments = onFetchAutoSkipSegments,
        onResolveStream = onResolveStream,
        onActiveStreamChanged = onActiveStreamChanged,
        onSubtitleOffsetChanged = onSubtitleOffsetChanged,
        onRecordSourceResult = onRecordSourceResult,
        onFirstFrameRendered = onFirstFrameRendered,
        onSourceSwitched = onSourceSwitched,
        onPlaybackFailure = onPlaybackFailure,
        onBack = onBack,
    )
    val env = PlayerEnv(
        args = args,
        screen = screen,
        session = session,
        stream = stream,
        focus = focus,
        context = context,
        lifecycleOwner = lifecycleOwner,
        scope = scope,
        accent = accent,
        palette = palette,
        isAr = isAr,
        lineSyncNeedsSubtitlesText = lineSyncNeedsSubtitlesText,
        lineSyncAddonOnlyText = lineSyncAddonOnlyText,
        switchedSourceText = switchedSourceText,
        switchingSourceText = switchingSourceText,
        failoverExhaustedText = failoverExhaustedText,
        shortStreamRejectedText = shortStreamRejectedText,
        nextRefusedText = nextRefusedText,
        compactEpisodeCode = compactEpisodeCode,
        activeStreamRef = activeStreamRef,
        clock = clock,
        thumbnailProvider = thumbnailProvider,
        seekStepMs = seekStepMs,
        subtitleOffsetRef = subtitleOffsetRef,
        effectiveMkvReader = effectiveMkvReader,
        thumbnailStreamDisabledState = thumbnailStreamDisabledState,
        countdownRemainingState = countdownRemainingState,
        playbackSpeedState = playbackSpeedState,
        resizeModeState = resizeModeState,
    )

    PlayerEngineEffects(env)
    PlayerPreviewAndPromptEffects(env)
    PlayerSegmentLoadEffects(env)

    var controlsVisible by screen.controlsVisible
    var showAudioDialog by screen.showAudioDialog
    var showSubtitleDialog by screen.showSubtitleDialog
    var showSpeedDialog by screen.showSpeedDialog
    var showWatchTogetherDialog by screen.showWatchTogetherDialog
    var showEngineDialog by screen.showEngineDialog
    var showSubtitleSyncBar by screen.showSubtitleSyncBar
    var lineSyncStep by screen.lineSyncStep
    var isPlaying by session.isPlaying
    var showStillWatchingDialog by session.showStillWatchingDialog
    var showEndOfSeasonCard by session.showEndOfSeasonCard
    var showSwitchSourceDialog by session.showSwitchSourceDialog
    var showEpisodes by session.showEpisodes
    var detectedRecapStartMs by session.detectedRecapStartMs
    var detectedRecapEndMs by session.detectedRecapEndMs
    var detectedIntroStartMs by session.detectedIntroStartMs
    var detectedIntroEndMs by session.detectedIntroEndMs
    var detectedOutroStartMs by session.detectedOutroStartMs
    var detectedOutroEndMs by session.detectedOutroEndMs
    var id3Chapters by session.id3Chapters
    var mkvChapters by stream.mkvChapters
    var mkvChapterSegments by stream.mkvChapterSegments
    val anyDialogOpen = showEpisodes || showAudioDialog || showSubtitleDialog || showSpeedDialog ||
        showEngineDialog || showSwitchSourceDialog ||
        showStillWatchingDialog || showWatchTogetherDialog || showEndOfSeasonCard
    val anyModalOpen = anyDialogOpen || showSubtitleSyncBar || lineSyncStep != null

    val effectiveChapters = remember(id3Chapters, mkvChapters) {
        if (mkvChapters.isNotEmpty()) mkvChapters else id3Chapters
    }
    val chapterSegments = DetectedSkipSegments(
        recapStartMs = detectedRecapStartMs ?: mkvChapterSegments?.recapStartMs,
        recapEndMs = detectedRecapEndMs ?: mkvChapterSegments?.recapEndMs,
        introStartMs = detectedIntroStartMs ?: mkvChapterSegments?.introStartMs,
        introEndMs = detectedIntroEndMs ?: mkvChapterSegments?.introEndMs,
        outroStartMs = detectedOutroStartMs ?: mkvChapterSegments?.outroStartMs,
        outroEndMs = detectedOutroEndMs ?: mkvChapterSegments?.outroEndMs
    ).takeUnless { it.isEmpty }
    if (BuildConfig.DEBUG) {
        val rootRecomposeCount = remember(request.sessionId) { intArrayOf(0) }
        SideEffect {
            rootRecomposeCount[0]++
            Log.d(
                "QuernPlayerPerf",
                "rootRecompose=${rootRecomposeCount[0]} controls=$controlsVisible playing=$isPlaying"
            )
        }
    }

    val skip = rememberPlayerSkipStates(env, chapterSegments)
    val exoPlayer = rememberPlayerExoPlayer(env)
    val windowInfo = LocalWindowInfo.current
    val hostView = LocalView.current

    // The player listener keeps the first composition's functions, so read the request live.
    val liveRequestState = rememberUpdatedState(request)
    val liveEpisodeSwitchState = rememberUpdatedState(episodeSwitch)
    val latestRequestState = rememberUpdatedState(request)
    val latestOutroStartMsState = rememberUpdatedState(skip.effectiveOutroStartMs)

    val ui = PlayerUi(
        env = env,
        skip = skip,
        effectiveChapters = effectiveChapters,
        chapterSegments = chapterSegments,
        exoPlayer = exoPlayer,
        windowInfo = windowInfo,
        hostView = hostView,
        anyDialogOpen = anyDialogOpen,
        anyModalOpen = anyModalOpen,
        liveRequestState = liveRequestState,
        liveEpisodeSwitchState = liveEpisodeSwitchState,
        latestRequestState = latestRequestState,
        latestOutroStartMsState = latestOutroStartMsState,
    )

    PlayerEpisodeEffects(ui)

    val playbackView by screen.playbackView
    var playbackFrameRate by session.playbackFrameRate
    val showPlaybackInfo by session.showPlaybackInfo
    MatchPlaybackFrameRate(
        playbackView, exoPlayer, lifecycleOwner.lifecycle, settings.matchFrameRate, showPlaybackInfo
    ) { playbackFrameRate = it }

    PlayerBackEffects(ui)
    PlayerAttemptEffects(ui)
    PlayerSystemEffects(ui)
    PlayerListenerEffect(ui)
    PlayerTickerEffects(ui)
    PlayerFocusEffects(ui)
    PlayerSeekPreviewEffects(ui)
    PlayerStage(ui)

    PlayerEngineDialog(ui)
    PlayerSwitchSourceDialog(ui)
    PlayerEpisodeDialogs(ui)
    PlayerTrackDialogs(ui)
    PlayerSessionDialogs(ui)
}

/*
 * The player screen is split into sections so that no single method grows past what the debug
 * dexer handles: one huge composable failed ART verification (VerifyError) in clean debug builds.
 * The sections are non-restartable, so they recompose together with QuernPlayerScreen.
 */

/** State that lives as long as the screen itself. */
private class PlayerScreenState {
    val engineNotice = mutableStateOf<String?>(null)
    val controlsVisible = mutableStateOf(false)
    val controlBarHeightPx = mutableIntStateOf(0)
    val isBuffering = mutableStateOf(true)
    val showAudioDialog = mutableStateOf(false)
    val showSubtitleDialog = mutableStateOf(false)
    val showSpeedDialog = mutableStateOf(false)
    val showWatchTogetherDialog = mutableStateOf(false)
    val showEngineDialog = mutableStateOf(false)
    val showSubtitleSyncBar = mutableStateOf(false)
    // Sync by line: mark a heard sentence, then pick it from the loaded subtitle.
    val lineSyncStep = mutableStateOf<LineSyncStep?>(null)
    val lineSyncTrack = mutableStateOf<SubtitleTrack?>(null)
    val lineSyncLines = mutableStateOf<SubtitleLines>(SubtitleLines.Loading)
    val lineSyncHeardMs = mutableLongStateOf(0L)
    val lineSyncResume = mutableStateOf(true)
    // HUD button that opened the current dialog; focus goes back to it when the dialog closes.
    val dialogReturnFocus = mutableStateOf<FocusRequester?>(null)
    val pendingDialogReturn = mutableStateOf(false)
    // Bumped on every remote key press while the HUD is visible so auto-hide restarts.
    val hudInteraction = mutableIntStateOf(0)
    val playbackView = mutableStateOf<PlayerView?>(null)
}

/** State that restarts with every playback session. */
private class PlayerSessionState(request: PlaybackRequest, startingSubtitleOffsetMs: Long) {
    val seekToast = mutableStateOf<String?>(null)
    val activeStream = mutableStateOf(request.stream)
    val isPlaying = mutableStateOf(!request.pauseForStillWatching)
    val playWhenReadyState = mutableStateOf(!request.pauseForStillWatching)
    val hasRenderedFirstFrame = mutableStateOf(false)
    val isSwitchingSource = mutableStateOf(false)
    val preloadedNextForAttempt = mutableStateOf(false)
    val showStillWatchingDialog = mutableStateOf(request.pauseForStillWatching)
    val stillWatchingSecondsLeft = mutableIntStateOf(SeriesPlaybackPolicy.STILL_WATCHING_TIMEOUT_SECONDS)
    val firstFrameAtMs = mutableLongStateOf(0L)
    val autoAttemptsUsed = mutableIntStateOf(1)
    val failoverCursor = mutableIntStateOf(0)
    val failedSourceIds = mutableStateOf<Set<String>>(emptySet())
    val recordedOutcomeForAttempt = mutableStateOf(false)
    val shortDurationRejectedForAttempt = mutableStateOf(false)
    val accumulatedPlayMsForAttempt = mutableLongStateOf(0L)
    val failoverJob = mutableStateOf<Job?>(null)
    val manualResolveJob = mutableStateOf<Job?>(null)
    val errorMessage = mutableStateOf<String?>(null)
    val targetResumePosMs = mutableLongStateOf(request.startPositionMs)
    val finishEpisodeAndStop = mutableStateOf(false)
    val showEndOfSeasonCard = mutableStateOf(false)
    val showSwitchSourceDialog = mutableStateOf(false)
    val switchDialogNotice = mutableStateOf<String?>(null)
    val resolvingManualSourceId = mutableStateOf<String?>(null)
    val showPlaybackInfo = mutableStateOf(false)
    val exitBackPromptAtMs = mutableStateOf<Long?>(null)
    // Preserved track preferences and subtitle sync offset across automatic/manual source switches
    val trackPref = mutableStateOf(
        request.seriesPreference.let { sp ->
            TrackPreferenceState(
                audioLanguage = sp?.audioLanguage,
                audioLabel = sp?.audioLabel,
                subtitlesDisabled = sp?.subtitlesDisabled,
                subtitleLanguage = sp?.subtitleLanguage,
                subtitleLabel = sp?.subtitleLabel
            )
        }
    )
    val pendingTrackReapply = mutableStateOf(false)
    val subtitleOffsetMs = mutableLongStateOf(startingSubtitleOffsetMs)
    val appliedSubtitleOffsetMs = mutableLongStateOf(startingSubtitleOffsetMs)
    val recapDismissed = mutableStateOf(false)
    val introDismissed = mutableStateOf(false)
    val nextEpisodeCancelled = mutableStateOf(false)
    val nextEpisodeTriggered = mutableStateOf(false)
    val showEpisodes = mutableStateOf(false)
    val detectedRecapStartMs = mutableStateOf<Long?>(null)
    val detectedRecapEndMs = mutableStateOf<Long?>(null)
    val detectedIntroStartMs = mutableStateOf<Long?>(null)
    val detectedIntroEndMs = mutableStateOf<Long?>(null)
    val detectedOutroStartMs = mutableStateOf<Long?>(null)
    val detectedOutroEndMs = mutableStateOf<Long?>(null)
    val id3Chapters = mutableStateOf<List<MediaChapter>>(emptyList())
    val autoSkipSegments = mutableStateOf<DetectedSkipSegments?>(null)
    val playbackFrameRate = mutableStateOf<PlaybackFrameRate?>(null)
    val hasExitedPlayer = mutableStateOf(false)
    val attachedSubtitles = mutableStateOf(request.externalSubtitles)
}

/** State that restarts when the session or the stream URL changes. */
private class PlayerStreamState {
    val seekPreview = mutableStateOf(SeekPreviewState())
    val previewThumbnailBitmap = mutableStateOf<Bitmap?>(null)
    val previewThumbnailStale = mutableStateOf(false)
    val lastScrubPosMs = mutableLongStateOf(-1L)
    val lastScrubDirection = mutableIntStateOf(1)
    val playerVideoDecoderName = mutableStateOf<String?>(null)
    val hardwarePreviewRecoveredForStream = mutableStateOf(false)
    val mkvChapters = mutableStateOf<List<MediaChapter>>(emptyList())
    val mkvChapterSegments = mutableStateOf<DetectedSkipSegments?>(null)
}

private class PlayerFocus {
    val lineSyncFocusRequester = FocusRequester()
    val episodesFocus = FocusRequester()
    val rootFocusRequester = FocusRequester()
    val playPauseFocusRequester = FocusRequester()
    val skipRecapFocusRequester = FocusRequester()
    val skipIntroFocusRequester = FocusRequester()
    val nextEpisodePlayFocusRequester = FocusRequester()
    val endOfSeasonBackFocusRequester = FocusRequester()
    val syncBarFocusRequester = FocusRequester()
    val seekBarFocusRequester = FocusRequester()
    val speedFocusRequester = FocusRequester()
    val subtitlesFocusRequester = FocusRequester()
    val audioFocusRequester = FocusRequester()
    val engineFocusRequester = FocusRequester()
    val watchTogetherFocusRequester = FocusRequester()
    val errorPrimaryFocusRequester = FocusRequester()
}

/** The parameters of QuernPlayerScreen. */
private class PlayerArgs(
    val request: PlaybackRequest,
    val settings: AppSettings,
    val okHttpClient: OkHttpClient,
    val mkvChapterReader: MkvChapterReader?,
    val watchTogetherProfileIds: Set<String>,
    val onToggleWatchTogetherProfile: (String) -> Unit,
    val onProgressUpdate: (positionMs: Long, durationMs: Long, isPlaying: Boolean) -> Unit,
    val onPlaybackStop: (positionMs: Long, durationMs: Long) -> Unit,
    val episodes: List<Episode>,
    val watchedEpisodes: Set<String>,
    val episodeProgress: Map<String, Float>,
    val episodeSwitch: EpisodeSwitchState,
    val onPlayEpisode: (String?, EpisodeReason, () -> Pair<Long, Long>) -> Boolean,
    val onCancelEpisode: () -> Unit,
    val onPreloadNextEpisode: () -> Unit,
    val onUserInteraction: () -> Unit,
    val onSaveSeriesAudio: (language: String?, label: String?) -> Unit,
    val onSaveSeriesSubtitle: (disabled: Boolean, language: String?, label: String?) -> Unit,
    val onFetchAutoSkipSegments: suspend () -> DetectedSkipSegments?,
    val onResolveStream: suspend (StreamSource) -> StreamSource?,
    val onActiveStreamChanged: (StreamSource) -> Unit,
    val onSubtitleOffsetChanged: (contentId: String, offsetMs: Long) -> Unit,
    val onRecordSourceResult: (StreamSource, Boolean) -> Unit,
    val onFirstFrameRendered: () -> Unit,
    val onSourceSwitched: (isAutoFailover: Boolean) -> Unit,
    val onPlaybackFailure: (errorCodeName: String) -> Unit,
    val onBack: () -> Unit,
)

/** Everything that exists before the ExoPlayer instance. Rebuilt on every composition. */
private class PlayerEnv(
    val args: PlayerArgs,
    val screen: PlayerScreenState,
    val session: PlayerSessionState,
    val stream: PlayerStreamState,
    val focus: PlayerFocus,
    val context: android.content.Context,
    val lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    val scope: kotlinx.coroutines.CoroutineScope,
    val accent: Color,
    val palette: com.quern.app.ui.theme.QuernPalette,
    val isAr: Boolean,
    val lineSyncNeedsSubtitlesText: String,
    val lineSyncAddonOnlyText: String,
    val switchedSourceText: String,
    val switchingSourceText: String,
    val failoverExhaustedText: String,
    val shortStreamRejectedText: String,
    val nextRefusedText: String,
    val compactEpisodeCode: String?,
    val activeStreamRef: AtomicReference<StreamSource>,
    val clock: PlayerClockState,
    val thumbnailProvider: SeekPreviewThumbnailProvider,
    val seekStepMs: Long,
    val subtitleOffsetRef: AtomicLong,
    val effectiveMkvReader: MkvChapterReader,
    val thumbnailStreamDisabledState: State<Boolean>,
    val countdownRemainingState: androidx.compose.runtime.MutableIntState,
    val playbackSpeedState: androidx.compose.runtime.MutableFloatState,
    val resizeModeState: androidx.compose.runtime.MutableIntState,
)

private class PlayerSkipStates(
    val effectiveSegmentsState: State<DetectedSkipSegments>,
    val hasDurationState: State<Boolean>,
    val showSkipRecapState: State<Boolean>,
    val showSkipIntroState: State<Boolean>,
    val showNextEpisodeCardState: State<Boolean>,
    val effectiveRecapStartMs: Long?,
    val effectiveRecapEndMs: Long?,
    val effectiveIntroStartMs: Long?,
    val effectiveIntroEndMs: Long?,
    val effectiveOutroStartMs: Long?,
    val effectiveOutroEndMs: Long?,
)

/** The complete player context, rebuilt on every composition like the locals it replaces. */
private class PlayerUi(
    val env: PlayerEnv,
    val skip: PlayerSkipStates,
    val effectiveChapters: List<MediaChapter>,
    val chapterSegments: DetectedSkipSegments?,
    val exoPlayer: ExoPlayer,
    val windowInfo: androidx.compose.ui.platform.WindowInfo,
    val hostView: android.view.View,
    val anyDialogOpen: Boolean,
    val anyModalOpen: Boolean,
    val liveRequestState: State<PlaybackRequest>,
    val liveEpisodeSwitchState: State<EpisodeSwitchState>,
    val latestRequestState: State<PlaybackRequest>,
    val latestOutroStartMsState: State<Long?>,
) {
    val controller = PlayerController(this)
}

/**
 * Player actions shared by the effects and the UI. A new instance per composition: listeners
 * keep the one that existed when they were attached, exactly like the local functions did.
 */
@OptIn(UnstableApi::class)
private class PlayerController(private val ui: PlayerUi) {
    private val env = ui.env
    private val request = env.args.request
    private val settings = env.args.settings
    private val onProgressUpdate = env.args.onProgressUpdate
    private val onPlaybackStop = env.args.onPlaybackStop
    private val onPlayEpisode = env.args.onPlayEpisode
    private val onCancelEpisode = env.args.onCancelEpisode
    private val onResolveStream = env.args.onResolveStream
    private val onActiveStreamChanged = env.args.onActiveStreamChanged
    private val onRecordSourceResult = env.args.onRecordSourceResult
    private val onSourceSwitched = env.args.onSourceSwitched
    private val onPlaybackFailure = env.args.onPlaybackFailure
    private val onBack = env.args.onBack
    private var engineNotice by env.screen.engineNotice
    private var controlsVisible by env.screen.controlsVisible
    private var isBuffering by env.screen.isBuffering
    private var showAudioDialog by env.screen.showAudioDialog
    private var showSubtitleDialog by env.screen.showSubtitleDialog
    private var showSpeedDialog by env.screen.showSpeedDialog
    private var showWatchTogetherDialog by env.screen.showWatchTogetherDialog
    private var showEngineDialog by env.screen.showEngineDialog
    private var showSubtitleSyncBar by env.screen.showSubtitleSyncBar
    private var lineSyncStep by env.screen.lineSyncStep
    private var lineSyncTrack by env.screen.lineSyncTrack
    private var lineSyncHeardMs by env.screen.lineSyncHeardMs
    private var lineSyncResume by env.screen.lineSyncResume
    private var dialogReturnFocus by env.screen.dialogReturnFocus
    private var pendingDialogReturn by env.screen.pendingDialogReturn
    private var seekToast by env.session.seekToast
    private var activeStream by env.session.activeStream
    private var hasRenderedFirstFrame by env.session.hasRenderedFirstFrame
    private var isSwitchingSource by env.session.isSwitchingSource
    private var showStillWatchingDialog by env.session.showStillWatchingDialog
    private var firstFrameAtMs by env.session.firstFrameAtMs
    private var autoAttemptsUsed by env.session.autoAttemptsUsed
    private var failoverCursor by env.session.failoverCursor
    private var failedSourceIds by env.session.failedSourceIds
    private var recordedOutcomeForAttempt by env.session.recordedOutcomeForAttempt
    private var shortDurationRejectedForAttempt by env.session.shortDurationRejectedForAttempt
    private var accumulatedPlayMsForAttempt by env.session.accumulatedPlayMsForAttempt
    private var failoverJob by env.session.failoverJob
    private var manualResolveJob by env.session.manualResolveJob
    private var errorMessage by env.session.errorMessage
    private var targetResumePosMs by env.session.targetResumePosMs
    private var showEndOfSeasonCard by env.session.showEndOfSeasonCard
    private var showSwitchSourceDialog by env.session.showSwitchSourceDialog
    private var switchDialogNotice by env.session.switchDialogNotice
    private var showPlaybackInfo by env.session.showPlaybackInfo
    private var exitBackPromptAtMs by env.session.exitBackPromptAtMs
    private var trackPref by env.session.trackPref
    private var pendingTrackReapply by env.session.pendingTrackReapply
    private var subtitleOffsetMs by env.session.subtitleOffsetMs
    private var appliedSubtitleOffsetMs by env.session.appliedSubtitleOffsetMs
    private var nextEpisodeTriggered by env.session.nextEpisodeTriggered
    private var showEpisodes by env.session.showEpisodes
    private var hasExitedPlayer by env.session.hasExitedPlayer
    private var seekPreview by env.stream.seekPreview
    private var previewThumbnailBitmap by env.stream.previewThumbnailBitmap
    private val episodesFocus = env.focus.episodesFocus
    private val engineFocusRequester = env.focus.engineFocusRequester
    private val scope = env.scope
    private val lineSyncNeedsSubtitlesText = env.lineSyncNeedsSubtitlesText
    private val lineSyncAddonOnlyText = env.lineSyncAddonOnlyText
    private val switchedSourceText = env.switchedSourceText
    private val failoverExhaustedText = env.failoverExhaustedText
    private val shortStreamRejectedText = env.shortStreamRejectedText
    private val activeStreamRef = env.activeStreamRef
    private val clock = env.clock
    private val subtitleOffsetRef = env.subtitleOffsetRef
    private var playbackSpeed by env.playbackSpeedState
    private val exoPlayer = ui.exoPlayer
    private val liveRequest by ui.liveRequestState

    fun buildExoMediaItemFor(stream: StreamSource): ExoMediaItem =
        buildExoMediaItem(stream, request.externalSubtitles)

    fun switchEpisode(id: String?, reason: EpisodeReason): Boolean =
        onPlayEpisode(id, reason) {
            exoPlayer.currentPosition.coerceAtLeast(0L) to
                (exoPlayer.duration.takeIf { it > 0 } ?: clock.durationMs)
        }

    fun exitPlayer(overridePosMs: Long? = null, overrideDurMs: Long? = null) {
        if (hasExitedPlayer) return
        hasExitedPlayer = true
        failoverJob?.cancel()
        manualResolveJob?.cancel()
        manualResolveJob = null
        val livePos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val finalDur = (overrideDurMs
            ?: exoPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0L }
            ?: clock.durationMs).coerceAtLeast(0L)
        val finalPos = (overridePosMs
            ?: if (hasRenderedFirstFrame && livePos > 0L) livePos else targetResumePosMs).coerceAtLeast(0L)
        if (!isSwitchingSource && !shortDurationRejectedForAttempt &&
            (hasRenderedFirstFrame || finalPos > 0L || targetResumePosMs == 0L)
        ) {
            onProgressUpdate(finalPos, finalDur, false)
        }
        onPlaybackStop(finalPos, finalDur)
        exoPlayer.playWhenReady = false
        exoPlayer.pause()
        onBack()
    }

    fun startLineSync() {
        val selectedId = exoPlayer.currentTracks.groups
            .filter { it.type == C.TRACK_TYPE_TEXT && it.isSelected }
            .firstNotNullOfOrNull { group ->
                (0 until group.length).firstOrNull { group.isTrackSelected(it) }
                    ?.let { group.getTrackFormat(it).id.orEmpty() }
            }
        val sidecar = selectedId?.let { id ->
            (activeStream.subtitles + request.externalSubtitles)
                .firstOrNull { SubtitleLineSyncPolicy.sidecarId(it.url) == id.substringAfterLast(':') }
        }
        when {
            selectedId == null -> engineNotice = lineSyncNeedsSubtitlesText
            sidecar == null -> engineNotice = lineSyncAddonOnlyText
            else -> {
                lineSyncTrack = sidecar
                showSubtitleSyncBar = false
                controlsVisible = false
                lineSyncStep = LineSyncStep.LISTEN
                exoPlayer.play()
            }
        }
    }

    fun cancelLineSync() {
        val resume = lineSyncStep == LineSyncStep.PICK && lineSyncResume
        lineSyncStep = null
        lineSyncTrack = null
        if (resume) exoPlayer.play()
    }

    fun markHeardLine() {
        lineSyncHeardMs = SubtitleLineSyncPolicy.heardAtMs(exoPlayer.currentPosition)
        lineSyncResume = exoPlayer.playWhenReady
        exoPlayer.pause()
        lineSyncStep = LineSyncStep.PICK
    }

    fun applyHeardLine(line: SubtitleLine) {
        subtitleOffsetMs = SubtitleLineSyncPolicy.offsetFor(lineSyncHeardMs, line.startMs)
        lineSyncStep = null
        lineSyncTrack = null
        // Replay the same moment so the new timing can be checked right away.
        exoPlayer.seekTo((lineSyncHeardMs - 3_000L).coerceAtLeast(0L))
        exoPlayer.play()
        seekToast = String.format(Locale.US, "\u200E%+.1fs", subtitleOffsetMs / 1000.0)
    }

    fun handleBackAction() {
        val nowMs = SystemClock.elapsedRealtime()
        val action = PlayerBackPolicy.resolveBackAction(
            state = PlayerBackState(
                showEpisodes = showEpisodes,
                isSeekPreviewActive = seekPreview.active,
                hasErrorOverlay = errorMessage != null,
                showStillWatchingDialog = showStillWatchingDialog,
                showEndOfSeasonCard = showEndOfSeasonCard,
                showSubtitleSyncBar = showSubtitleSyncBar,
                showLineSync = lineSyncStep != null,
                showWatchTogetherDialog = showWatchTogetherDialog,
                showSwitchSourceDialog = showSwitchSourceDialog,
                showEngineDialog = showEngineDialog,
                showAudioDialog = showAudioDialog,
                showSubtitleDialog = showSubtitleDialog,
                showSpeedDialog = showSpeedDialog,
                showPlaybackInfo = showPlaybackInfo,
                controlsVisible = controlsVisible
            ),
            lastExitPromptAtMs = exitBackPromptAtMs,
            nowMs = nowMs
        )
        when (action) {
            PlayerBackAction.CLOSE_EPISODES -> {
                onCancelEpisode()
                nextEpisodeTriggered = false
                dialogReturnFocus = episodesFocus
                pendingDialogReturn = true
                showEpisodes = false
                controlsVisible = true
            }
            PlayerBackAction.CANCEL_SEEK_PREVIEW -> {
                seekPreview = SeekPreviewPolicy.cancel(seekPreview)
                previewThumbnailBitmap = null
            }
            PlayerBackAction.EXIT_FROM_STILL_WATCHING -> {
                showStillWatchingDialog = false
                exitPlayer()
            }
            PlayerBackAction.CLOSE_SUBTITLE_SYNC_BAR -> showSubtitleSyncBar = false
            PlayerBackAction.CLOSE_LINE_SYNC -> cancelLineSync()
            PlayerBackAction.CLOSE_WATCH_TOGETHER_DIALOG -> showWatchTogetherDialog = false
            PlayerBackAction.CLOSE_SWITCH_SOURCE_DIALOG -> showSwitchSourceDialog = false
            PlayerBackAction.CLOSE_ENGINE_DIALOG -> showEngineDialog = false
            PlayerBackAction.CLOSE_AUDIO_DIALOG -> showAudioDialog = false
            PlayerBackAction.CLOSE_SUBTITLE_DIALOG -> showSubtitleDialog = false
            PlayerBackAction.CLOSE_SPEED_DIALOG -> showSpeedDialog = false
            PlayerBackAction.CLOSE_PLAYBACK_INFO -> showPlaybackInfo = false
            PlayerBackAction.HIDE_CONTROLS -> controlsVisible = false
            PlayerBackAction.SHOW_EXIT_CONFIRM_PROMPT -> exitBackPromptAtMs = nowMs
            PlayerBackAction.EXIT_PLAYER -> {
                exitBackPromptAtMs = null
                exitPlayer()
            }
        }
    }

    fun switchToResolvedStream(
        next: StreamSource,
        isAutoFailover: Boolean,
        resetAutoBudget: Boolean
    ) {
        val preservePos = if (hasRenderedFirstFrame && exoPlayer.currentPosition > 0L) {
            exoPlayer.currentPosition
        } else {
            targetResumePosMs
        }
        targetResumePosMs = preservePos
        clock.positionMs = preservePos
        activeStream = next
        activeStreamRef.set(next)
        hasRenderedFirstFrame = false
        firstFrameAtMs = 0L
        recordedOutcomeForAttempt = false
        shortDurationRejectedForAttempt = false
        accumulatedPlayMsForAttempt = 0L
        errorMessage = null
        isBuffering = true
        isSwitchingSource = false
        if (resetAutoBudget) {
            autoAttemptsUsed = 1
        }

        // Preserve subtitle timing offset across the new stream without triggering a second reload
        subtitleOffsetRef.set(subtitleOffsetMs)
        appliedSubtitleOffsetMs = subtitleOffsetMs

        val paramsBuilder = exoPlayer.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)

        val prefSubDisabled = trackPref.subtitlesDisabled
        when {
            prefSubDisabled == true -> paramsBuilder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            prefSubDisabled == false -> {
                paramsBuilder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                val subLang = trackPref.subtitleLanguage
                if (subLang == "ar") {
                    paramsBuilder.setPreferredTextLanguages("ar", "ara", "arb")
                } else if (!subLang.isNullOrBlank()) {
                    paramsBuilder.setPreferredTextLanguage(subLang)
                }
            }
            settings.subtitleLanguage == SubtitleLanguage.OFF -> {
                paramsBuilder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            }
            else -> {
                paramsBuilder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                val code = settings.subtitleLanguage.isoCode
                if (code == "ar") {
                    paramsBuilder.setPreferredTextLanguages("ar", "ara", "arb")
                } else if (code.isNotBlank()) {
                    paramsBuilder.setPreferredTextLanguage(code)
                }
            }
        }
        val audioLang = trackPref.audioLanguage ?: settings.audioLanguage.isoCode
        if (!audioLang.isNullOrBlank()) {
            paramsBuilder.setPreferredAudioLanguage(audioLang)
        }
        exoPlayer.trackSelectionParameters = paramsBuilder.build()
        pendingTrackReapply = trackPref.audioLabel != null ||
            trackPref.audioLanguage != null ||
            trackPref.subtitlesDisabled == false

        exoPlayer.stop()
        exoPlayer.setMediaItem(buildExoMediaItemFor(next), if (preservePos > 5_000L) preservePos else 0L)
        exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
        exoPlayer.playWhenReady = true
        exoPlayer.prepare()
        onActiveStreamChanged(next)
        onSourceSwitched(isAutoFailover)
        if (isAutoFailover) {
            engineNotice = switchedSourceText
        }
    }

    fun handleSourceFailure(
        failingSource: StreamSource,
        errText: String,
        allowAutoFailover: Boolean
    ) {
        if (!recordedOutcomeForAttempt) {
            recordedOutcomeForAttempt = true
            onRecordSourceResult(failingSource, false)
        }
        failedSourceIds = failedSourceIds + failingSource.id

        if (allowAutoFailover && !isSwitchingSource && liveRequest.failoverQueue.isNotEmpty()) {
            failoverJob?.cancel()
            failoverJob = scope.launch {
                isSwitchingSource = true
                isBuffering = true
                errorMessage = null

                while (autoAttemptsUsed < MAX_AUTO_FAILOVER_ATTEMPTS &&
                    failoverCursor < liveRequest.failoverQueue.size
                ) {
                    val candidate = liveRequest.failoverQueue[failoverCursor++]
                    if (candidate.id in failedSourceIds || candidate.id == activeStream.id) continue
                    autoAttemptsUsed++

                    val resolved = if (candidate.isDirectlyPlayable) {
                        candidate
                    } else {
                        onResolveStream(candidate)
                    }
                    if (resolved != null && resolved.isDirectlyPlayable) {
                        switchToResolvedStream(
                            next = resolved,
                            isAutoFailover = true,
                            resetAutoBudget = false
                        )
                        return@launch
                    } else {
                        failedSourceIds = failedSourceIds + candidate.id
                        onRecordSourceResult(candidate, false)
                    }
                }

                isSwitchingSource = false
                isBuffering = false
                errorMessage = errText
                if (request.availableSources.isNotEmpty()) {
                    if (controlsVisible) {
                        dialogReturnFocus = engineFocusRequester
                        pendingDialogReturn = true
                    }
                    switchDialogNotice = failoverExhaustedText
                    showSwitchSourceDialog = true
                }
            }
        } else {
            isSwitchingSource = false
            isBuffering = false
            errorMessage = errText
        }
    }

    fun checkShortDurationRejection(rawDurationMs: Long): Boolean {
        if (rawDurationMs == C.TIME_UNSET || rawDurationMs <= 0L) return false
        if (isSwitchingSource || shortDurationRejectedForAttempt) return false
        if (!SourceStreamGuard.isStreamDurationTooShort(rawDurationMs, request.expectedRuntimeMinutes)) {
            return false
        }
        shortDurationRejectedForAttempt = true
        android.util.Log.w(
            "QuernPlayer",
            "Rejected short stream: ${rawDurationMs / 1000}s, expected ${request.expectedRuntimeMinutes} min"
        )
        exoPlayer.playWhenReady = false
        exoPlayer.stop()
        onPlaybackFailure("SHORT_DURATION_PLACEHOLDER")
        handleSourceFailure(
            failingSource = activeStream,
            errText = shortStreamRejectedText,
            allowAutoFailover = true
        )
        return true
    }
}

@OptIn(UnstableApi::class)
private fun buildExoMediaItem(stream: StreamSource, externalSubtitles: List<SubtitleTrack>): ExoMediaItem {
    val subConfigs = (stream.subtitles + externalSubtitles)
        .distinctBy { it.url }
        .map { sub ->
            ExoMediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                .setId(SubtitleLineSyncPolicy.sidecarId(sub.url))
                .setMimeType(sub.mimeType)
                .setLanguage(sub.language)
                .setLabel(sub.label)
                .build()
        }
    return ExoMediaItem.Builder()
        .setUri(stream.url.orEmpty())
        .setSubtitleConfigurations(subConfigs)
        .build()
}

@OptIn(UnstableApi::class)
@Composable
private fun rememberPlayerExoPlayer(env: PlayerEnv): ExoPlayer {
    val request = env.args.request
    val settings = env.args.settings
    val okHttpClient = env.args.okHttpClient
    val context = env.context
    val activeStreamRef = env.activeStreamRef
    val subtitleOffsetRef = env.subtitleOffsetRef

    return remember(request.sessionId, settings.subtitleLanguage, settings.audioLanguage, settings.bufferProfile) {
        val dataSourceFactory = DataSource.Factory {
            createStreamDataSource(okHttpClient, activeStreamRef.get())
        }
        val subtitleParserFactory = OffsetSubtitleParserFactory(subtitleOffsetRef)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
            .setSubtitleParserFactory(subtitleParserFactory)

        // QuernRenderersFactory = DefaultRenderersFactory + Dolby Vision profile 7 -> HEVC base-layer fallback
        val renderersFactory = QuernRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableDecoderFallback(true)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                settings.bufferProfile.minBufferMs,
                settings.bufferProfile.maxBufferMs,
                settings.bufferProfile.playbackBufferMs,
                settings.bufferProfile.rebufferMs
            )
            .build()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .build()
            .apply {
                setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
                if (settings.defaultPlaybackSpeed != 1.0f) {
                    setPlaybackParameters(PlaybackParameters(settings.defaultPlaybackSpeed))
                }
                val trackParams = trackSelectionParameters.buildUpon().apply {
                    val savedPref = request.seriesPreference
                    when {
                        savedPref?.subtitlesDisabled == true -> {
                            setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        }
                        !savedPref?.subtitleLanguage.isNullOrBlank() -> {
                            setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            val code = savedPref!!.subtitleLanguage!!
                            if (code == "ar") {
                                setPreferredTextLanguages("ar", "ara", "arb")
                            } else {
                                setPreferredTextLanguage(code)
                            }
                        }
                        settings.subtitleLanguage == SubtitleLanguage.OFF -> {
                            setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        }
                        else -> {
                            setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            val code = settings.subtitleLanguage.isoCode
                            if (code == "ar") {
                                setPreferredTextLanguages("ar", "ara", "arb")
                            } else if (code.isNotBlank()) {
                                setPreferredTextLanguage(code)
                            }
                        }
                    }
                    val effectiveAudio = savedPref?.audioLanguage?.takeIf { it.isNotBlank() }
                        ?: settings.audioLanguage.isoCode.takeIf { it.isNotBlank() }
                    if (!effectiveAudio.isNullOrBlank()) {
                        setPreferredAudioLanguage(effectiveAudio)
                    }
                }.build()
                trackSelectionParameters = trackParams

                setMediaItem(buildExoMediaItem(request.stream, request.externalSubtitles))
                if (request.startPositionMs > 5_000L) {
                    seekTo(request.startPositionMs)
                }
                playWhenReady = !request.pauseForStillWatching
                prepare()
            }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun rememberPlayerSkipStates(env: PlayerEnv, chapterSegments: DetectedSkipSegments?): PlayerSkipStates {
    val request = env.args.request
    val settings = env.args.settings
    var showWatchTogetherDialog by env.screen.showWatchTogetherDialog
    var showSubtitleSyncBar by env.screen.showSubtitleSyncBar
    var lineSyncStep by env.screen.lineSyncStep
    var isPlaying by env.session.isPlaying
    var showStillWatchingDialog by env.session.showStillWatchingDialog
    var finishEpisodeAndStop by env.session.finishEpisodeAndStop
    var recapDismissed by env.session.recapDismissed
    var introDismissed by env.session.introDismissed
    var nextEpisodeCancelled by env.session.nextEpisodeCancelled
    var showEpisodes by env.session.showEpisodes
    var autoSkipSegments by env.session.autoSkipSegments
    val clock = env.clock

    val effectiveSegmentsState = remember(
        request.sessionId,
        request.introStartMs,
        request.introEndMs,
        request.outroStartMs,
        request.outroEndMs,
        chapterSegments,
        autoSkipSegments,
        request.mediaType,
        request.episodeIntroTimings,
        request.seriesIntroTimings,
        request.nextEpisodeTitle
    ) {
        derivedStateOf {
            SkipSegmentPolicy.resolveEffectiveSegments(
                requestIntroStartMs = request.introStartMs,
                requestIntroEndMs = request.introEndMs,
                requestOutroStartMs = request.outroStartMs,
                requestOutroEndMs = request.outroEndMs,
                chapterSegments = chapterSegments,
                introDbSegments = autoSkipSegments,
                mediaType = request.mediaType,
                durationMs = clock.durationMs,
                episodeIntroTimings = request.episodeIntroTimings,
                seriesIntroTimings = request.seriesIntroTimings,
                hasNextEpisode = !request.nextEpisodeTitle.isNullOrBlank()
            )
        }
    }
    val effectiveSegments by effectiveSegmentsState
    val hasDurationState = remember(request.sessionId) { derivedStateOf { clock.durationMs > 0L } }
    val hasDuration by hasDurationState
    val effectiveRecapStartMs = effectiveSegments.recapStartMs
    val effectiveRecapEndMs = effectiveSegments.recapEndMs
    val showSkipRecapState = remember(settings.skipIntroEnabled, effectiveRecapStartMs, effectiveRecapEndMs) {
        derivedStateOf {
            val blocking = showEpisodes || showSubtitleSyncBar || lineSyncStep != null ||
                showWatchTogetherDialog || showStillWatchingDialog
            SkipSegmentPolicy.shouldShowSkipRecap(
                skipIntroEnabled = settings.skipIntroEnabled,
                isPlaying = isPlaying,
                recapDismissed = recapDismissed,
                inRecapWindow = SkipSegmentPolicy.isInRange(clock.positionMs, effectiveRecapStartMs, effectiveRecapEndMs),
                hasBlockingModal = blocking
            )
        }
    }
    val showSkipRecap by showSkipRecapState

    val effectiveIntroStartMs = effectiveSegments.introStartMs
    val effectiveIntroEndMs = effectiveSegments.introEndMs
    val showSkipIntroState = remember(settings.skipIntroEnabled, effectiveIntroStartMs, effectiveIntroEndMs) {
        derivedStateOf {
            val blocking = showEpisodes || showSubtitleSyncBar || lineSyncStep != null ||
                showWatchTogetherDialog || showStillWatchingDialog
            SkipSegmentPolicy.shouldShowSkipIntro(
                skipIntroEnabled = settings.skipIntroEnabled,
                isPlaying = isPlaying,
                introDismissed = introDismissed,
                showingSkipRecap = showSkipRecap,
                inIntroWindow = SkipSegmentPolicy.isInRange(clock.positionMs, effectiveIntroStartMs, effectiveIntroEndMs),
                hasBlockingModal = blocking
            )
        }
    }
    val showSkipIntro by showSkipIntroState

    val effectiveOutroStartMs = effectiveSegments.outroStartMs
    val effectiveOutroEndMs = effectiveSegments.outroEndMs
    val showNextEpisodeCardState = remember(
        request.nextEpisodeTitle,
        settings.skipOutroEnabled,
        effectiveOutroStartMs,
        effectiveOutroEndMs
    ) {
        derivedStateOf {
            val blocking = showEpisodes || showSubtitleSyncBar || lineSyncStep != null ||
                showWatchTogetherDialog || showStillWatchingDialog
            SkipSegmentPolicy.shouldShowSkipOutroCard(
                hasNextEpisode = !request.nextEpisodeTitle.isNullOrBlank(),
                skipOutroEnabled = settings.skipOutroEnabled,
                finishEpisodeAndStop = finishEpisodeAndStop,
                inOutroWindow = SkipSegmentPolicy.isInOutroWindow(clock.positionMs, effectiveOutroStartMs, effectiveOutroEndMs),
                nextEpisodeCancelled = nextEpisodeCancelled,
                hasBlockingModal = blocking
            )
        }
    }
    val showNextEpisodeCard by showNextEpisodeCardState

    return PlayerSkipStates(
        effectiveSegmentsState = effectiveSegmentsState,
        hasDurationState = hasDurationState,
        showSkipRecapState = showSkipRecapState,
        showSkipIntroState = showSkipIntroState,
        showNextEpisodeCardState = showNextEpisodeCardState,
        effectiveRecapStartMs = effectiveRecapStartMs,
        effectiveRecapEndMs = effectiveRecapEndMs,
        effectiveIntroStartMs = effectiveIntroStartMs,
        effectiveIntroEndMs = effectiveIntroEndMs,
        effectiveOutroStartMs = effectiveOutroStartMs,
        effectiveOutroEndMs = effectiveOutroEndMs,
    )
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun PlayerEngineEffects(env: PlayerEnv) {
    val request = env.args.request
    val settings = env.args.settings
    val onBack = env.args.onBack
    var engineNotice by env.screen.engineNotice
    var seekToast by env.session.seekToast
    var activeStream by env.session.activeStream
    val context = env.context
    val isAr = env.isAr

    // Respect user's Player Engine preference: External Player (incl. installed mpv/VLC/MX/Just) vs Media3 ExoPlayer
    LaunchedEffect(request.sessionId, settings.playerEngine, settings.preferredExternalPlayerPackage) {
        val url = activeStream.url
        if (url.isNullOrBlank()) return@LaunchedEffect
        val prefSubIso = settings.subtitleLanguage.isoCode.takeIf { it.isNotBlank() }

        if (settings.playerEngine == PlayerEngine.EXTERNAL) {
            when (
                val res = ExternalPlayerHelper.launchExternalPlayer(
                    context = context,
                    request = request.copy(stream = activeStream),
                    targetPackage = settings.preferredExternalPlayerPackage.takeIf { it.isNotBlank() },
                    preferredSubLangIso = prefSubIso
                )
            ) {
                ExternalLaunchResult.Launched -> onBack()
                is ExternalLaunchResult.TargetNotInstalled -> {
                    engineNotice = if (isAr) {
                        "تطبيق ${res.displayName} غير مثبت — يتم التشغيل عبر Media3 ExoPlayer"
                    } else {
                        "${res.displayName} is not installed — playing via Media3 ExoPlayer"
                    }
                }
                ExternalLaunchResult.NoExternalPlayerAvailable,
                ExternalLaunchResult.Failed -> {
                    engineNotice = if (isAr) {
                        "لا يوجد مشغل خارجي متاح — يتم التشغيل عبر Media3 ExoPlayer"
                    } else {
                        "No external video player available — playing via Media3 ExoPlayer"
                    }
                }
            }
        }
    }

    LaunchedEffect(engineNotice) {
        if (engineNotice != null) {
            delay(4200L)
            engineNotice = null
        }
    }

    LaunchedEffect(seekToast) {
        if (seekToast != null) {
            delay(1100L)
            seekToast = null
        }
    }
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun PlayerPreviewAndPromptEffects(env: PlayerEnv) {
    val request = env.args.request
    val okHttpClient = env.args.okHttpClient
    var controlsVisible by env.screen.controlsVisible
    var showSubtitleSyncBar by env.screen.showSubtitleSyncBar
    var lineSyncStep by env.screen.lineSyncStep
    var lineSyncTrack by env.screen.lineSyncTrack
    var lineSyncLines by env.screen.lineSyncLines
    var activeStream by env.session.activeStream
    var isSwitchingSource by env.session.isSwitchingSource
    var errorMessage by env.session.errorMessage
    var showPlaybackInfo by env.session.showPlaybackInfo
    var exitBackPromptAtMs by env.session.exitBackPromptAtMs
    var seekPreview by env.stream.seekPreview
    var previewThumbnailBitmap by env.stream.previewThumbnailBitmap
    var playerVideoDecoderName by env.stream.playerVideoDecoderName
    val thumbnailProvider = env.thumbnailProvider

    LaunchedEffect(thumbnailProvider, playerVideoDecoderName) {
        thumbnailProvider.setPlayerDecoderName(playerVideoDecoderName)
    }
    DisposableEffect(thumbnailProvider) {
        onDispose { thumbnailProvider.close() }
    }
    // Cancel preview automatically on error or source switch
    LaunchedEffect(errorMessage, isSwitchingSource) {
        if ((errorMessage != null || isSwitchingSource) && seekPreview.active) {
            seekPreview = SeekPreviewPolicy.cancel(seekPreview)
            previewThumbnailBitmap = null
        }
    }
    // 10 s idle timeout cancels preview without committing
    LaunchedEffect(seekPreview.active, seekPreview.lastInteractionMs) {
        if (!seekPreview.active) return@LaunchedEffect
        delay(SeekPreviewPolicy.IDLE_CANCEL_MS)
        if (SeekPreviewPolicy.isIdleExpired(seekPreview, SystemClock.elapsedRealtime())) {
            seekPreview = SeekPreviewPolicy.cancel(seekPreview)
            previewThumbnailBitmap = null
        }
    }

    LaunchedEffect(exitBackPromptAtMs) {
        val startedAt = exitBackPromptAtMs ?: return@LaunchedEffect
        delay(PlayerBackPolicy.EXIT_CONFIRM_WINDOW_MS)
        if (exitBackPromptAtMs == startedAt) {
            exitBackPromptAtMs = null
        }
    }

    LaunchedEffect(request.sessionId) {
        lineSyncStep = null
        lineSyncTrack = null
    }
    LaunchedEffect(lineSyncTrack) {
        val track = lineSyncTrack ?: return@LaunchedEffect
        lineSyncLines = SubtitleLines.Loading
        val lines = runSuspendCatching {
            loadSubtitleLines(createStreamDataSource(okHttpClient, activeStream), track)
        }.getOrNull()
        lineSyncLines = if (lines.isNullOrEmpty()) SubtitleLines.Unavailable else SubtitleLines.Ready(lines)
    }

    LaunchedEffect(controlsVisible, showSubtitleSyncBar, lineSyncStep, showPlaybackInfo, errorMessage) {
        if (controlsVisible || showSubtitleSyncBar || lineSyncStep != null || showPlaybackInfo || errorMessage != null) {
            exitBackPromptAtMs = null
        }
    }
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun PlayerSegmentLoadEffects(env: PlayerEnv) {
    val request = env.args.request
    val settings = env.args.settings
    val onFetchAutoSkipSegments = env.args.onFetchAutoSkipSegments
    var activeStream by env.session.activeStream
    var autoSkipSegments by env.session.autoSkipSegments
    var mkvChapters by env.stream.mkvChapters
    var mkvChapterSegments by env.stream.mkvChapterSegments
    val effectiveMkvReader = env.effectiveMkvReader

    LaunchedEffect(request.sessionId, activeStream.url) {
        val parsed = runCatching {
            effectiveMkvReader.readChapters(activeStream.url, activeStream.headers)
        }.getOrNull()
        mkvChapters = parsed?.chapters.orEmpty()
        mkvChapterSegments = parsed?.segments
    }

    LaunchedEffect(request.sessionId, settings.introDbLookupEnabled, request.imdbId, request.episodeId) {
        autoSkipSegments = SkipSegmentPolicy.fetchIntroDbSegmentsIfEnabled(settings.introDbLookupEnabled) {
            runCatching { onFetchAutoSkipSegments() }.getOrNull()
        }
    }
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun PlayerEpisodeEffects(ui: PlayerUi) {
    val env = ui.env
    val settings = env.args.settings
    val episodeSwitch = env.args.episodeSwitch
    var isPlaying by env.session.isPlaying
    var finishEpisodeAndStop by env.session.finishEpisodeAndStop
    var nextEpisodeCancelled by env.session.nextEpisodeCancelled
    var nextEpisodeTriggered by env.session.nextEpisodeTriggered
    var countdownRemaining by env.countdownRemainingState
    val showNextEpisodeCard by ui.skip.showNextEpisodeCardState

    LaunchedEffect(episodeSwitch.missing) {
        if (episodeSwitch.missing != null) {
            nextEpisodeTriggered = false
            nextEpisodeCancelled = true
        }
    }

    LaunchedEffect(showNextEpisodeCard, settings.autoPlayNext, finishEpisodeAndStop) {
        if (showNextEpisodeCard && settings.autoPlayNext && !finishEpisodeAndStop && !nextEpisodeTriggered) {
            countdownRemaining = settings.nextEpisodeCountdownSec.coerceAtLeast(3)
            while (countdownRemaining > 0 && showNextEpisodeCard && !finishEpisodeAndStop && !nextEpisodeCancelled) {
                delay(1000L)
                if (isPlaying) {
                    countdownRemaining--
                }
            }
            if (SkipSegmentPolicy.shouldAutoTriggerNextEpisode(
                    showNextEpisodeCard = showNextEpisodeCard,
                    autoPlayNext = settings.autoPlayNext,
                    finishEpisodeAndStop = finishEpisodeAndStop,
                    nextEpisodeCancelled = nextEpisodeCancelled,
                    nextEpisodeTriggered = nextEpisodeTriggered,
                    countdownRemaining = countdownRemaining
                )
            ) {
                nextEpisodeTriggered = ui.controller.switchEpisode(null, EpisodeReason.COUNTDOWN)
            }
        }
    }
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun PlayerBackEffects(ui: PlayerUi) {
    val env = ui.env
    val request = env.args.request
    var showStillWatchingDialog by env.session.showStillWatchingDialog
    var stillWatchingSecondsLeft by env.session.stillWatchingSecondsLeft

    LaunchedEffect(showStillWatchingDialog, request.sessionId) {
        if (!showStillWatchingDialog) return@LaunchedEffect
        stillWatchingSecondsLeft = SeriesPlaybackPolicy.STILL_WATCHING_TIMEOUT_SECONDS
        while (stillWatchingSecondsLeft > 0 && showStillWatchingDialog) {
            delay(1_000L)
            stillWatchingSecondsLeft--
        }
        if (showStillWatchingDialog) {
            showStillWatchingDialog = false
            ui.controller.exitPlayer()
        }
    }

    BackHandler(enabled = true) {
        ui.controller.handleBackAction()
    }
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun PlayerAttemptEffects(ui: PlayerUi) {
    val env = ui.env
    val request = env.args.request
    val onSubtitleOffsetChanged = env.args.onSubtitleOffsetChanged
    val onRecordSourceResult = env.args.onRecordSourceResult
    var isBuffering by env.screen.isBuffering
    var activeStream by env.session.activeStream
    var isPlaying by env.session.isPlaying
    var hasRenderedFirstFrame by env.session.hasRenderedFirstFrame
    var isSwitchingSource by env.session.isSwitchingSource
    var recordedOutcomeForAttempt by env.session.recordedOutcomeForAttempt
    var shortDurationRejectedForAttempt by env.session.shortDurationRejectedForAttempt
    var accumulatedPlayMsForAttempt by env.session.accumulatedPlayMsForAttempt
    var errorMessage by env.session.errorMessage
    var subtitleOffsetMs by env.session.subtitleOffsetMs
    var appliedSubtitleOffsetMs by env.session.appliedSubtitleOffsetMs
    var attachedSubtitles by env.session.attachedSubtitles
    val clock = env.clock
    val subtitleOffsetRef = env.subtitleOffsetRef
    val exoPlayer = ui.exoPlayer

    // Record source success only after sustained real playback (60 s or 10% of runtime),
    // never on start and never for streams rejected as short placeholders.
    LaunchedEffect(
        activeStream.id,
        hasRenderedFirstFrame,
        isPlaying,
        isBuffering,
        isSwitchingSource,
        errorMessage,
        shortDurationRejectedForAttempt
    ) {
        if (!hasRenderedFirstFrame || !isPlaying || isBuffering || isSwitchingSource ||
            errorMessage != null || recordedOutcomeForAttempt || shortDurationRejectedForAttempt
        ) {
            return@LaunchedEffect
        }
        while (!recordedOutcomeForAttempt && !shortDurationRejectedForAttempt) {
            delay(1_000L)
            if (!hasRenderedFirstFrame || !isPlaying || isBuffering || isSwitchingSource ||
                errorMessage != null || shortDurationRejectedForAttempt
            ) {
                break
            }
            accumulatedPlayMsForAttempt += 1_000L
            val knownDurationMs = exoPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: clock.durationMs
            if (SourceStreamGuard.shouldRecordPlaybackSuccess(
                    playedMs = accumulatedPlayMsForAttempt,
                    streamDurationMs = knownDurationMs,
                    expectedRuntimeMinutes = request.expectedRuntimeMinutes
                )
            ) {
                recordedOutcomeForAttempt = true
                onRecordSourceResult(activeStream, true)
                break
            }
        }
    }

    // Debounced live application of Subtitle Timing Shift (shifts both external & embedded subtitles!)
    LaunchedEffect(subtitleOffsetMs) {
        if (subtitleOffsetMs == appliedSubtitleOffsetMs) return@LaunchedEffect
        // Applying reloads the stream, so let repeated remote presses settle first.
        delay(600L)
        subtitleOffsetRef.set(subtitleOffsetMs)
        appliedSubtitleOffsetMs = subtitleOffsetMs
        onSubtitleOffsetChanged(request.episodeId ?: request.contentId, subtitleOffsetMs)
        val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val wasPlaying = exoPlayer.playWhenReady
        val savedParams = exoPlayer.trackSelectionParameters
        exoPlayer.setMediaItem(ui.controller.buildExoMediaItemFor(activeStream), resumePos)
        exoPlayer.trackSelectionParameters = savedParams
        exoPlayer.prepare()
        exoPlayer.playWhenReady = wasPlaying
    }

    // Subtitles can arrive after playback started (direct resume); attach them at the same position.
    LaunchedEffect(request.sessionId, request.externalSubtitles) {
        if (request.externalSubtitles == attachedSubtitles) return@LaunchedEffect
        attachedSubtitles = request.externalSubtitles
        val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val playWhenReady = exoPlayer.playWhenReady
        val savedParams = exoPlayer.trackSelectionParameters
        exoPlayer.setMediaItem(ui.controller.buildExoMediaItemFor(activeStream), resumePos)
        exoPlayer.trackSelectionParameters = savedParams
        exoPlayer.prepare()
        exoPlayer.playWhenReady = playWhenReady
    }
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun PlayerSystemEffects(ui: PlayerUi) {
    val env = ui.env
    val settings = env.args.settings
    val onProgressUpdate = env.args.onProgressUpdate
    var isBuffering by env.screen.isBuffering
    var isPlaying by env.session.isPlaying
    var hasRenderedFirstFrame by env.session.hasRenderedFirstFrame
    var isSwitchingSource by env.session.isSwitchingSource
    var shortDurationRejectedForAttempt by env.session.shortDurationRejectedForAttempt
    var targetResumePosMs by env.session.targetResumePosMs
    val lifecycleOwner = env.lifecycleOwner
    val exoPlayer = ui.exoPlayer
    val hostView = ui.hostView

    // Dedicated LoudnessEnhancer lifecycle: released on every audioSessionId change AND when player exits
    DisposableEffect(exoPlayer, settings.audioVolumeBoostEnabled) {
        var loudnessEnhancer: LoudnessEnhancer? = null

        fun releaseEnhancer() {
            runCatching {
                loudnessEnhancer?.enabled = false
                loudnessEnhancer?.release()
            }
            loudnessEnhancer = null
        }

        fun applyVolumeBoost(sessionId: Int) {
            releaseEnhancer()
            if (!settings.audioVolumeBoostEnabled || sessionId <= 0) return
            runCatching {
                val enhancer = LoudnessEnhancer(sessionId)
                enhancer.setTargetGain(600) // +6 dB volume boost
                enhancer.enabled = true
                loudnessEnhancer = enhancer
            }
        }

        applyVolumeBoost(exoPlayer.audioSessionId)

        val audioSessionListener = object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                applyVolumeBoost(audioSessionId)
            }
        }
        exoPlayer.addListener(audioSessionListener)
        onDispose {
            exoPlayer.removeListener(audioSessionListener)
            releaseEnhancer()
        }
    }

    // Keep the TV/phone screen awake while a video is playing or buffering, so the system
    // screen saver never starts mid-playback. Paused playback lets the screen sleep normally.
    val keepAwake = isPlaying || isBuffering || isSwitchingSource
    DisposableEffect(hostView, keepAwake) {
        hostView.keepScreenOn = keepAwake
        onDispose { hostView.keepScreenOn = false }
    }

    // Pause playback cleanly when app moves to background (Home button on TV / app switch on phone)
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                val pos = if (hasRenderedFirstFrame && exoPlayer.currentPosition > 0L) {
                    exoPlayer.currentPosition
                } else {
                    targetResumePosMs
                }
                val dur = exoPlayer.duration.coerceAtLeast(0L)
                exoPlayer.playWhenReady = false
                exoPlayer.pause()
                if (!isSwitchingSource && !shortDurationRejectedForAttempt && (hasRenderedFirstFrame || pos > 0L || targetResumePosMs == 0L)) {
                    onProgressUpdate(pos, dur, false)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun PlayerListenerEffect(ui: PlayerUi) {
    val env = ui.env
    val settings = env.args.settings
    val onProgressUpdate = env.args.onProgressUpdate
    val onPlaybackStop = env.args.onPlaybackStop
    val onFirstFrameRendered = env.args.onFirstFrameRendered
    val onPlaybackFailure = env.args.onPlaybackFailure
    var isBuffering by env.screen.isBuffering
    var activeStream by env.session.activeStream
    var isPlaying by env.session.isPlaying
    var playWhenReadyState by env.session.playWhenReadyState
    var hasRenderedFirstFrame by env.session.hasRenderedFirstFrame
    var isSwitchingSource by env.session.isSwitchingSource
    var firstFrameAtMs by env.session.firstFrameAtMs
    var shortDurationRejectedForAttempt by env.session.shortDurationRejectedForAttempt
    var failoverJob by env.session.failoverJob
    var manualResolveJob by env.session.manualResolveJob
    var targetResumePosMs by env.session.targetResumePosMs
    var finishEpisodeAndStop by env.session.finishEpisodeAndStop
    var showEndOfSeasonCard by env.session.showEndOfSeasonCard
    var trackPref by env.session.trackPref
    var pendingTrackReapply by env.session.pendingTrackReapply
    var nextEpisodeCancelled by env.session.nextEpisodeCancelled
    var nextEpisodeTriggered by env.session.nextEpisodeTriggered
    var showEpisodes by env.session.showEpisodes
    var detectedRecapStartMs by env.session.detectedRecapStartMs
    var detectedRecapEndMs by env.session.detectedRecapEndMs
    var detectedIntroStartMs by env.session.detectedIntroStartMs
    var detectedIntroEndMs by env.session.detectedIntroEndMs
    var detectedOutroStartMs by env.session.detectedOutroStartMs
    var detectedOutroEndMs by env.session.detectedOutroEndMs
    var id3Chapters by env.session.id3Chapters
    var hasExitedPlayer by env.session.hasExitedPlayer
    var seekPreview by env.stream.seekPreview
    var previewThumbnailBitmap by env.stream.previewThumbnailBitmap
    var previewThumbnailStale by env.stream.previewThumbnailStale
    var playerVideoDecoderName by env.stream.playerVideoDecoderName
    var hardwarePreviewRecoveredForStream by env.stream.hardwarePreviewRecoveredForStream
    val context = env.context
    val clock = env.clock
    val thumbnailProvider = env.thumbnailProvider
    val exoPlayer = ui.exoPlayer
    val liveEpisodeSwitch by ui.liveEpisodeSwitchState
    val latestRequest by ui.latestRequestState

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                playWhenReadyState = playWhenReady
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                if (!isSwitchingSource && !shortDurationRejectedForAttempt && (hasRenderedFirstFrame || pos > 0L || targetResumePosMs == 0L)) {
                    onProgressUpdate(pos, exoPlayer.duration.coerceAtLeast(0L), playing)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    val rawDur = exoPlayer.duration
                    if (ui.controller.checkShortDurationRejection(rawDur)) return
                    clock.durationMs = rawDur.coerceAtLeast(0L)
                } else if (playbackState == Player.STATE_ENDED) {
                    if (seekPreview.active) {
                        seekPreview = SeekPreviewPolicy.cancel(seekPreview)
                        previewThumbnailBitmap = null
                    }
                    val dur = exoPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                        ?: clock.durationMs.coerceAtLeast(0L)
                    val currentReq = latestRequest
                    if (currentReq.mediaType == MediaType.SERIES) {
                        if (!isSwitchingSource && !shortDurationRejectedForAttempt && dur > 0L) {
                            onProgressUpdate(dur, dur, false)
                        }
                        onPlaybackStop(dur, dur)
                        val hasNext = !currentReq.nextEpisodeTitle.isNullOrBlank()
                        when (
                            EpisodeEndPolicy.decide(
                                switchingSource = isSwitchingSource || shortDurationRejectedForAttempt,
                                finishEpisodeAndStop = finishEpisodeAndStop,
                                episodesPanelOpen = showEpisodes,
                                switchPending = nextEpisodeTriggered || liveEpisodeSwitch.loadingId != null,
                                canAutoPlayNext = HomeFeaturesPolicy.shouldAutoPlayNextEpisode(
                                    autoPlaySettingEnabled = settings.autoPlayNext,
                                    hasNextEpisode = hasNext,
                                    nextEpisodeCancelled = nextEpisodeCancelled,
                                    finishEpisodeAndStop = finishEpisodeAndStop
                                ),
                                hasNextEpisode = hasNext
                            )
                        ) {
                            EpisodeEndAction.WAIT -> Unit
                            EpisodeEndAction.SEASON_CARD -> showEndOfSeasonCard = true
                            EpisodeEndAction.EXIT -> ui.controller.exitPlayer(overridePosMs = dur, overrideDurMs = dur)
                            EpisodeEndAction.PLAY_NEXT -> {
                                nextEpisodeTriggered = ui.controller.switchEpisode(null, EpisodeReason.ENDED)
                                // A refused switch must not leave a finished player on screen.
                                if (!nextEpisodeTriggered) ui.controller.exitPlayer(overridePosMs = dur, overrideDurMs = dur)
                            }
                        }
                    } else if (!isSwitchingSource && !shortDurationRejectedForAttempt) {
                        ui.controller.exitPlayer(overridePosMs = dur, overrideDurMs = dur)
                    }
                }
            }

            override fun onRenderedFirstFrame() {
                hasRenderedFirstFrame = true
                isBuffering = false
                firstFrameAtMs = SystemClock.elapsedRealtime()
                onFirstFrameRendered()
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (pendingTrackReapply && tracks.groups.isNotEmpty()) {
                    val paramsBuilder = exoPlayer.trackSelectionParameters.buildUpon()
                    var modified = false
                    if (trackPref.audioLabel != null || trackPref.audioLanguage != null) {
                        findMatchingTrack(
                            tracks = tracks,
                            trackType = C.TRACK_TYPE_AUDIO,
                            preferredLabel = trackPref.audioLabel,
                            preferredLanguage = trackPref.audioLanguage
                        )?.let { (grp, idx) ->
                            paramsBuilder.setOverrideForType(TrackSelectionOverride(grp.mediaTrackGroup, idx))
                            modified = true
                        }
                    }
                    if (trackPref.subtitlesDisabled == false) {
                        findMatchingTrack(
                            tracks = tracks,
                            trackType = C.TRACK_TYPE_TEXT,
                            preferredLabel = trackPref.subtitleLabel,
                            preferredLanguage = trackPref.subtitleLanguage
                        )?.let { (grp, idx) ->
                            paramsBuilder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            paramsBuilder.setOverrideForType(TrackSelectionOverride(grp.mediaTrackGroup, idx))
                            modified = true
                        }
                    }
                    if (modified) {
                        exoPlayer.trackSelectionParameters = paramsBuilder.build()
                    }
                    pendingTrackReapply = false
                }
            }

            override fun onMetadata(metadata: Metadata) {
                for (i in 0 until metadata.length()) {
                    val entry = metadata.get(i)
                    if (entry is ChapterFrame) {
                        var title = entry.chapterId
                        for (j in 0 until entry.subFrameCount) {
                            val sub = entry.getSubFrame(j)
                            if (sub is TextInformationFrame && sub.values.isNotEmpty()) {
                                title = sub.values.first()
                            }
                        }
                        if (entry.endTimeMs > entry.startTimeMs && entry.startTimeMs >= 0) {
                            val chStart = entry.startTimeMs.toLong()
                            val chEnd = entry.endTimeMs.toLong()
                            val newChapter = MediaChapter(startMs = chStart, endMs = chEnd, title = title)
                            if (id3Chapters.none { it.startMs == chStart && it.title == title }) {
                                id3Chapters = (id3Chapters + newChapter).sortedBy { it.startMs }
                            }
                            when (IntroDbClient.classifyChapterTitle(title)) {
                                ChapterSegmentKind.RECAP -> {
                                    detectedRecapStartMs = entry.startTimeMs.toLong()
                                    detectedRecapEndMs = entry.endTimeMs.toLong()
                                }
                                ChapterSegmentKind.INTRO -> {
                                    detectedIntroStartMs = entry.startTimeMs.toLong()
                                    detectedIntroEndMs = entry.endTimeMs.toLong()
                                }
                                ChapterSegmentKind.OUTRO -> {
                                    detectedOutroStartMs = entry.startTimeMs.toLong()
                                    detectedOutroEndMs = entry.endTimeMs.toLong()
                                }
                                null -> Unit
                            }
                        }
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // Playback always wins: if a decoder/reclaim error hits while a preview hardware
                // decoder is open or within 2 s of closing, disable HW previews until restart and
                // re-prepare ExoPlayer once at the same position with no failover or SourceMemory write.
                val causeSummary = buildString {
                    append(error.errorCodeName)
                    var cur: Throwable? = error.cause
                    var depth = 0
                    while (cur != null && depth < 4) {
                        append(' ')
                        append(cur.javaClass.simpleName)
                        cur.message?.let { append(' ').append(it) }
                        cur = cur.cause
                        depth++
                    }
                }
                if (SeekPreviewHardwareGuard.processGlobal.shouldRecoverPlayerError(
                        errorCode = error.errorCode,
                        causeSummary = causeSummary,
                        nowMs = System.currentTimeMillis(),
                        alreadyRecoveredForStream = hardwarePreviewRecoveredForStream
                    )
                ) {
                    hardwarePreviewRecoveredForStream = true
                    thumbnailProvider.disableHardwareAndReleaseAsync()
                    if (seekPreview.active) {
                        seekPreview = SeekPreviewPolicy.cancel(seekPreview)
                        previewThumbnailBitmap = null
                        previewThumbnailStale = false
                    }
                    val resumePos = if (hasRenderedFirstFrame && exoPlayer.currentPosition > 0L) {
                        exoPlayer.currentPosition
                    } else {
                        targetResumePosMs
                    }
                    val keepPlaying = exoPlayer.playWhenReady
                    exoPlayer.prepare()
                    if (resumePos > 0L) {
                        exoPlayer.seekTo(resumePos)
                    }
                    exoPlayer.playWhenReady = keepPlaying
                    return
                }

                onPlaybackFailure(error.errorCodeName)
                if (hasRenderedFirstFrame && exoPlayer.currentPosition > 0L) {
                    targetResumePosMs = exoPlayer.currentPosition
                    clock.positionMs = targetResumePosMs
                }
                val failingSource = activeStream
                val isEarlyError = !hasRenderedFirstFrame ||
                    (firstFrameAtMs > 0L && (SystemClock.elapsedRealtime() - firstFrameAtMs) <= EARLY_ERROR_WINDOW_MS)
                val errText = error.localizedMessage
                    ?: context.getString(R.string.player_playback_failed_code, error.errorCodeName)
                ui.controller.handleSourceFailure(
                    failingSource = failingSource,
                    errText = errText,
                    allowAutoFailover = isEarlyError
                )
            }
        }
        val analyticsListener = object : AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                playerVideoDecoderName = decoderName
                thumbnailProvider.setPlayerDecoderName(decoderName)
            }
        }
        exoPlayer.addListener(listener)
        exoPlayer.addAnalyticsListener(analyticsListener)
        onDispose {
            failoverJob?.cancel()
            manualResolveJob?.cancel()
            manualResolveJob = null
            if (!hasExitedPlayer) {
                val livePos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val finalPos = if (hasRenderedFirstFrame && livePos > 0L) livePos else targetResumePosMs
                val finalDur = exoPlayer.duration.coerceAtLeast(0L)
                if (!isSwitchingSource && !shortDurationRejectedForAttempt &&
                    (hasRenderedFirstFrame || finalPos > 0L || targetResumePosMs == 0L)
                ) {
                    onProgressUpdate(finalPos, finalDur, false)
                }
                onPlaybackStop(finalPos, finalDur)
            }
            exoPlayer.playWhenReady = false
            exoPlayer.pause()
            exoPlayer.stop()
            exoPlayer.removeAnalyticsListener(analyticsListener)
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun PlayerTickerEffects(ui: PlayerUi) {
    val env = ui.env
    val onProgressUpdate = env.args.onProgressUpdate
    val onPreloadNextEpisode = env.args.onPreloadNextEpisode
    var controlsVisible by env.screen.controlsVisible
    var hudInteraction by env.screen.hudInteraction
    var isPlaying by env.session.isPlaying
    var hasRenderedFirstFrame by env.session.hasRenderedFirstFrame
    var isSwitchingSource by env.session.isSwitchingSource
    var preloadedNextForAttempt by env.session.preloadedNextForAttempt
    val clock = env.clock
    val exoPlayer = ui.exoPlayer
    val anyModalOpen = ui.anyModalOpen
    val latestRequest by ui.latestRequestState
    val latestOutroStartMs by ui.latestOutroStartMsState

    LaunchedEffect(exoPlayer) {
        var tick = 0
        while (true) {
            if (!isSwitchingSource && (hasRenderedFirstFrame || exoPlayer.currentPosition > 0L)) {
                val rawDur = exoPlayer.duration
                if (!ui.controller.checkShortDurationRejection(rawDur)) {
                    val posNow = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val durNow = rawDur.coerceAtLeast(0L)
                    clock.positionMs = posNow
                    if (durNow != clock.durationMs) {
                        clock.durationMs = durNow
                    }
                    val currentReq = latestRequest
                    if (!preloadedNextForAttempt && SeriesPlaybackPolicy.shouldPreloadNextEpisode(
                            mediaType = currentReq.mediaType,
                            hasNextEpisode = !currentReq.nextEpisodeTitle.isNullOrBlank(),
                            alreadyPreloaded = preloadedNextForAttempt,
                            positionMs = posNow,
                            durationMs = durNow,
                            outroStartMs = latestOutroStartMs
                        )
                    ) {
                        preloadedNextForAttempt = true
                        onPreloadNextEpisode()
                    }
                    tick++
                    if (tick % 10 == 0 && durNow > 0L) {
                        onProgressUpdate(posNow, durNow, exoPlayer.isPlaying)
                    }
                }
            }
            delay(1000L)
        }
    }

    // Auto-hide controls after inactivity (pause timer while dialogs or subtitle sync bar are open)
    LaunchedEffect(controlsVisible, isPlaying, anyModalOpen, hudInteraction) {
        if (controlsVisible && isPlaying && !anyModalOpen) {
            delay(6000L)
            controlsVisible = false
        }
    }
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun PlayerFocusEffects(ui: PlayerUi) {
    val env = ui.env
    var controlsVisible by env.screen.controlsVisible
    var showSubtitleSyncBar by env.screen.showSubtitleSyncBar
    var lineSyncStep by env.screen.lineSyncStep
    var dialogReturnFocus by env.screen.dialogReturnFocus
    var pendingDialogReturn by env.screen.pendingDialogReturn
    var hudInteraction by env.screen.hudInteraction
    var errorMessage by env.session.errorMessage
    var seekPreview by env.stream.seekPreview
    val lineSyncFocusRequester = env.focus.lineSyncFocusRequester
    val rootFocusRequester = env.focus.rootFocusRequester
    val playPauseFocusRequester = env.focus.playPauseFocusRequester
    val skipRecapFocusRequester = env.focus.skipRecapFocusRequester
    val skipIntroFocusRequester = env.focus.skipIntroFocusRequester
    val nextEpisodePlayFocusRequester = env.focus.nextEpisodePlayFocusRequester
    val syncBarFocusRequester = env.focus.syncBarFocusRequester
    val seekBarFocusRequester = env.focus.seekBarFocusRequester
    val errorPrimaryFocusRequester = env.focus.errorPrimaryFocusRequester
    val windowInfo = ui.windowInfo
    val anyDialogOpen = ui.anyDialogOpen
    val anyModalOpen = ui.anyModalOpen
    val showSkipRecap by ui.skip.showSkipRecapState
    val showSkipIntro by ui.skip.showSkipIntroState
    val showNextEpisodeCard by ui.skip.showNextEpisodeCardState

    // Smart TV Remote Focus Management:
    // - When Playback Error overlay shows -> focus primary error action (Switch Source / External Player)
    // - When Subtitle Sync Bar opens -> focus sync controls
    // - When Controls HUD opens -> focus Play/Pause so user can navigate ALL HUD buttons (Subtitles, Sync, Audio, Skip, etc.)
    // - When Controls HUD hides -> focus Skip Recap / Skip Intro / Next Episode card if visible, else root box
    LaunchedEffect(
        controlsVisible,
        showSubtitleSyncBar,
        lineSyncStep,
        showSkipRecap,
        showSkipIntro,
        showNextEpisodeCard,
        errorMessage,
        anyDialogOpen,
        windowInfo.isWindowFocused
    ) {
        if (anyDialogOpen || pendingDialogReturn || !windowInfo.isWindowFocused) return@LaunchedEffect
        withFrameNanos { }
        delay(60L)
        if (anyDialogOpen || pendingDialogReturn) return@LaunchedEffect
        when {
            errorMessage != null -> runCatching { errorPrimaryFocusRequester.requestFocus() }
            showSubtitleSyncBar -> runCatching { syncBarFocusRequester.requestFocus() }
            // The line picker is its own window and focuses its own list.
            lineSyncStep == LineSyncStep.LISTEN -> runCatching { lineSyncFocusRequester.requestFocus() }
            lineSyncStep == LineSyncStep.PICK -> Unit
            controlsVisible && seekPreview.active -> runCatching { seekBarFocusRequester.requestFocus() }
            controlsVisible -> runCatching { playPauseFocusRequester.requestFocus() }
            showSkipRecap -> runCatching { skipRecapFocusRequester.requestFocus() }
            showSkipIntro -> runCatching { skipIntroFocusRequester.requestFocus() }
            showNextEpisodeCard -> runCatching { nextEpisodePlayFocusRequester.requestFocus() }
            else -> runCatching { rootFocusRequester.requestFocus() }
        }
    }

    // A closed dialog leaves Compose with no focused node, so the remote would stop reaching
    // the HUD. Wait for the host window to regain focus before restoring focus to the caller button.
    LaunchedEffect(anyModalOpen, windowInfo.isWindowFocused, pendingDialogReturn) {
        if (anyModalOpen || !pendingDialogReturn || !windowInfo.isWindowFocused) return@LaunchedEffect
        withFrameNanos { }
        delay(60L)
        if (anyModalOpen) return@LaunchedEffect
        val target = dialogReturnFocus ?: playPauseFocusRequester
        when {
            errorMessage != null -> runCatching { errorPrimaryFocusRequester.requestFocus() }
            controlsVisible -> {
                hudInteraction++
                runCatching { target.requestFocus() }
                    .onFailure { runCatching { playPauseFocusRequester.requestFocus() } }
            }
            showSkipRecap -> runCatching { skipRecapFocusRequester.requestFocus() }
            showSkipIntro -> runCatching { skipIntroFocusRequester.requestFocus() }
            showNextEpisodeCard -> runCatching { nextEpisodePlayFocusRequester.requestFocus() }
            else -> runCatching { rootFocusRequester.requestFocus() }
        }
        dialogReturnFocus = null
        pendingDialogReturn = false
    }
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun PlayerSeekPreviewEffects(ui: PlayerUi) {
    val env = ui.env
    val settings = env.args.settings
    var seekPreview by env.stream.seekPreview
    var previewThumbnailBitmap by env.stream.previewThumbnailBitmap
    var previewThumbnailStale by env.stream.previewThumbnailStale
    var lastScrubPosMs by env.stream.lastScrubPosMs
    var lastScrubDirection by env.stream.lastScrubDirection
    val thumbnailProvider = env.thumbnailProvider
    val seekStepMs = env.seekStepMs
    val exoPlayer = ui.exoPlayer

    // Lifecycle hook for scrub start/end (opens file index when scrubbing starts; releases decoder 10 s after end)
    LaunchedEffect(seekPreview.active, thumbnailProvider, settings.seekPreviewImagesEnabled) {
        if (seekPreview.active) {
            val fmt = exoPlayer.videoFormat
            val bufferedAheadMs = (exoPlayer.bufferedPosition - exoPlayer.currentPosition).coerceAtLeast(0L)
            val allowNet = SeekPreviewPolicy.shouldAllowNetworkRead(exoPlayer.isPlaying, bufferedAheadMs)
            thumbnailProvider.onScrubbingStarted(
                settingEnabled = settings.seekPreviewImagesEnabled,
                videoWidth = fmt?.width ?: 0,
                videoHeight = fmt?.height ?: 0,
                codecString = fmt?.codecs ?: fmt?.sampleMimeType,
                allowNetworkRead = allowNet
            )
        } else {
            thumbnailProvider.onScrubbingEnded()
            previewThumbnailBitmap = null
            previewThumbnailStale = false
            lastScrubPosMs = -1L
        }
    }

    // Receive completed thumbnails from the background worker as soon as they are cached
    LaunchedEffect(thumbnailProvider) {
        thumbnailProvider.latestUpdate.collect { update ->
            if (update != null && seekPreview.active) {
                val currentBucket = SeekPreviewPolicy.cacheKeyForPosition(seekPreview.previewPositionMs, seekStepMs)
                if (update.bucketKey == currentBucket) {
                    previewThumbnailBitmap = update.bitmap
                    previewThumbnailStale = false
                }
            }
        }
    }

    // Newest-position-wins thumbnail request with 10 s buffer gate; keeps previous picture dimmed while loading
    LaunchedEffect(
        seekPreview.active,
        seekPreview.previewPositionMs,
        settings.seekPreviewImagesEnabled,
        thumbnailProvider
    ) {
        if (!seekPreview.active) return@LaunchedEffect
        val targetPos = seekPreview.previewPositionMs
        if (lastScrubPosMs >= 0L && targetPos != lastScrubPosMs) {
            lastScrubDirection = if (targetPos > lastScrubPosMs) 1 else -1
        }
        lastScrubPosMs = targetPos

        val fmt = exoPlayer.videoFormat
        val durMs = exoPlayer.duration.coerceAtLeast(0L)
        val cached = thumbnailProvider.getCached(targetPos, seekStepMs)
        if (cached != null) {
            previewThumbnailBitmap = cached
            previewThumbnailStale = false
            val bufferedAheadMs = (exoPlayer.bufferedPosition - exoPlayer.currentPosition).coerceAtLeast(0L)
            val allowNet = SeekPreviewPolicy.shouldAllowNetworkRead(exoPlayer.isPlaying, bufferedAheadMs)
            thumbnailProvider.requestPosition(
                positionMs = targetPos,
                stepMs = seekStepMs,
                durationMs = durMs,
                direction = lastScrubDirection,
                settingEnabled = settings.seekPreviewImagesEnabled,
                videoWidth = fmt?.width ?: 0,
                videoHeight = fmt?.height ?: 0,
                codecString = fmt?.codecs ?: fmt?.sampleMimeType,
                allowNetworkRead = allowNet
            )
            return@LaunchedEffect
        }

        if (!settings.seekPreviewImagesEnabled || thumbnailProvider.disabledForStream) {
            previewThumbnailBitmap = null
            previewThumbnailStale = false
            return@LaunchedEffect
        }

        // Keep showing the previous picture slightly dimmed while the next one loads
        if (previewThumbnailBitmap != null) {
            previewThumbnailStale = true
        }

        delay(SeekPreviewPolicy.EXTRACT_DEBOUNCE_MS)

        // Respect playback buffer gate: wait and re-check while scrubbing if < 10 s buffered and playing
        while (seekPreview.active && !thumbnailProvider.disabledForStream) {
            val bufferedAheadMs = (exoPlayer.bufferedPosition - exoPlayer.currentPosition).coerceAtLeast(0L)
            val allowNet = SeekPreviewPolicy.shouldAllowNetworkRead(exoPlayer.isPlaying, bufferedAheadMs)
            if (allowNet) {
                val nowFmt = exoPlayer.videoFormat
                val immediate = thumbnailProvider.requestPosition(
                    positionMs = targetPos,
                    stepMs = seekStepMs,
                    durationMs = exoPlayer.duration.coerceAtLeast(0L),
                    direction = lastScrubDirection,
                    settingEnabled = settings.seekPreviewImagesEnabled,
                    videoWidth = nowFmt?.width ?: 0,
                    videoHeight = nowFmt?.height ?: 0,
                    codecString = nowFmt?.codecs ?: nowFmt?.sampleMimeType,
                    allowNetworkRead = true
                )
                if (immediate != null) {
                    previewThumbnailBitmap = immediate
                    previewThumbnailStale = false
                }
                break
            }
            delay(500L)
        }
    }
}

/** The video surface, the remote key handling and every overlay. */
@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun PlayerStage(ui: PlayerUi) {
    val env = ui.env
    val onUserInteraction = env.args.onUserInteraction
    var controlsVisible by env.screen.controlsVisible
    var showSubtitleSyncBar by env.screen.showSubtitleSyncBar
    var lineSyncStep by env.screen.lineSyncStep
    var hudInteraction by env.screen.hudInteraction
    var seekToast by env.session.seekToast
    var showStillWatchingDialog by env.session.showStillWatchingDialog
    var errorMessage by env.session.errorMessage
    var seekPreview by env.stream.seekPreview
    var previewThumbnailBitmap by env.stream.previewThumbnailBitmap
    var previewThumbnailStale by env.stream.previewThumbnailStale
    val rootFocusRequester = env.focus.rootFocusRequester
    val seekBarFocusRequester = env.focus.seekBarFocusRequester
    val clock = env.clock
    val thumbnailProvider = env.thumbnailProvider
    val seekStepMs = env.seekStepMs
    val exoPlayer = ui.exoPlayer
    val anyModalOpen = ui.anyModalOpen
    val showSkipRecap by ui.skip.showSkipRecapState
    val showSkipIntro by ui.skip.showSkipIntroState
    val showNextEpisodeCard by ui.skip.showNextEpisodeCardState

    val rootLayoutDirection = LocalLayoutDirection.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val code = keyEvent.nativeKeyEvent.keyCode
                if (!showStillWatchingDialog) onUserInteraction()
                if (controlsVisible) hudInteraction++

                // Dedicated media keys and Back ALWAYS work in every player state
                when (code) {
                    KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                        ui.controller.handleBackAction()
                        return@onPreviewKeyEvent true
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        controlsVisible = true
                        return@onPreviewKeyEvent true
                    }
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        exoPlayer.seekTo((exoPlayer.currentPosition + seekStepMs).coerceAtMost(clock.durationMs.coerceAtLeast(0L)))
                        seekToast = "+${seekStepMs / 1000}s"
                        return@onPreviewKeyEvent true
                    }
                    KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        exoPlayer.seekTo((exoPlayer.currentPosition - seekStepMs).coerceAtLeast(0L))
                        seekToast = "-${seekStepMs / 1000}s"
                        return@onPreviewKeyEvent true
                    }
                }

                // While seek preview is active, handle OK/BACK/LEFT/RIGHT at the player root
                // regardless of which HUD element currently holds focus.
                val isRtlLayout = rootLayoutDirection == LayoutDirection.Rtl
                if (seekPreview.active && !anyModalOpen && errorMessage == null) {
                    val rootAction = SeekPreviewPolicy.resolveRootKeyAction(
                        previewActive = true,
                        isOkKey = code == KeyEvent.KEYCODE_DPAD_CENTER ||
                            code == KeyEvent.KEYCODE_ENTER ||
                            code == KeyEvent.KEYCODE_NUMPAD_ENTER,
                        isBackKey = code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE,
                        isLeftKey = code == KeyEvent.KEYCODE_DPAD_LEFT,
                        isRightKey = code == KeyEvent.KEYCODE_DPAD_RIGHT,
                        isRtl = isRtlLayout
                    )
                    when (rootAction) {
                        SeekPreviewRootKeyAction.COMMIT -> {
                            // Release any preview HW decoder asynchronously before ExoPlayer starts the seek.
                            thumbnailProvider.onScrubbingEnded()
                            val committed = SeekPreviewPolicy.commit(seekPreview)
                            seekPreview = committed.nextState
                            previewThumbnailBitmap = null
                            previewThumbnailStale = false
                            committed.seekTargetMs?.let { targetMs ->
                                clock.positionMs = targetMs
                                exoPlayer.seekTo(targetMs)
                            }
                            hudInteraction++
                            return@onPreviewKeyEvent true
                        }
                        SeekPreviewRootKeyAction.CANCEL -> {
                            seekPreview = SeekPreviewPolicy.cancel(seekPreview)
                            previewThumbnailBitmap = null
                            return@onPreviewKeyEvent true
                        }
                        SeekPreviewRootKeyAction.SCRUB_FORWARD,
                        SeekPreviewRootKeyAction.SCRUB_BACKWARD -> {
                            val dir = if (rootAction == SeekPreviewRootKeyAction.SCRUB_FORWARD) 1 else -1
                            val step = SeekPreviewPolicy.computeStepMs(seekStepMs, keyEvent.nativeKeyEvent.repeatCount)
                            seekPreview = SeekPreviewPolicy.enterOrMove(
                                state = seekPreview,
                                currentPositionMs = exoPlayer.currentPosition,
                                durationMs = clock.durationMs,
                                deltaMs = dir * step,
                                nowMs = SystemClock.elapsedRealtime()
                            )
                            runCatching { seekBarFocusRequester.requestFocus() }
                            return@onPreviewKeyEvent true
                        }
                        SeekPreviewRootKeyAction.PASS_THROUGH -> Unit
                    }
                }

                // When HUD controls, dialogs, subtitle sync bar, or playback error overlay are visible:
                // DO NOT intercept DPAD_LEFT / RIGHT / UP / DOWN / CENTER!
                // Let the TV remote navigate & click every single button freely!
                if (controlsVisible || anyModalOpen || errorMessage != null) {
                    return@onPreviewKeyEvent false
                }

                // When HUD is hidden (pure watching mode):
                when (code) {
                    KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_LEFT -> {
                        // Allow horizontal navigation between Next episode and Watch credits.
                        if (showNextEpisodeCard) {
                            false
                        } else {
                            val dir = SeekPreviewPolicy.resolveDirection(
                                isRightKey = code == KeyEvent.KEYCODE_DPAD_RIGHT,
                                isRtl = isRtlLayout
                            )
                            val durMs = clock.durationMs
                            if (SeekPreviewPolicy.canUsePreview(durMs)) {
                                val step = SeekPreviewPolicy.computeStepMs(seekStepMs, keyEvent.nativeKeyEvent.repeatCount)
                                seekPreview = SeekPreviewPolicy.enterOrMove(
                                    state = seekPreview,
                                    currentPositionMs = exoPlayer.currentPosition,
                                    durationMs = durMs,
                                    deltaMs = dir * step,
                                    nowMs = SystemClock.elapsedRealtime()
                                )
                                controlsVisible = true
                                hudInteraction++
                                runCatching { seekBarFocusRequester.requestFocus() }
                                true
                            } else {
                                val target = (exoPlayer.currentPosition + dir * seekStepMs).coerceAtLeast(0L)
                                exoPlayer.seekTo(target)
                                seekToast = if (dir > 0) "+${seekStepMs / 1000}s" else "-${seekStepMs / 1000}s"
                                true
                            }
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                        controlsVisible = true
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        // Let the focused skip or next episode button handle OK.
                        if (showSkipRecap || showSkipIntro || showNextEpisodeCard) {
                            false
                        } else {
                            controlsVisible = true
                            true
                        }
                    }
                    else -> false
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                if (!showStillWatchingDialog) onUserInteraction()
                if (showSubtitleSyncBar) {
                    showSubtitleSyncBar = false
                } else if (lineSyncStep != null) {
                    ui.controller.cancelLineSync()
                } else {
                    controlsVisible = !controlsVisible
                }
            }
    ) {
        PlayerSurfaceLayer(ui)
        PlayerSkipOverlays(ui)
        PlayerPauseAndSeasonEndLayer(ui)
        PlayerSubtitleSyncLayer(ui)
        PlayerStatusLayer(ui)
        PlayerHudLayer(ui)
    }
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun BoxScope.PlayerSurfaceLayer(ui: PlayerUi) {
    val env = ui.env
    val request = env.args.request
    val settings = env.args.settings
    var engineNotice by env.screen.engineNotice
    var controlsVisible by env.screen.controlsVisible
    var isBuffering by env.screen.isBuffering
    var showSubtitleSyncBar by env.screen.showSubtitleSyncBar
    var lineSyncStep by env.screen.lineSyncStep
    var playbackView by env.screen.playbackView
    var seekToast by env.session.seekToast
    var activeStream by env.session.activeStream
    var hasRenderedFirstFrame by env.session.hasRenderedFirstFrame
    var isSwitchingSource by env.session.isSwitchingSource
    var errorMessage by env.session.errorMessage
    var showPlaybackInfo by env.session.showPlaybackInfo
    var playbackFrameRate by env.session.playbackFrameRate
    val palette = env.palette
    val switchingSourceText = env.switchingSourceText
    val compactEpisodeCode = env.compactEpisodeCode
    var resizeMode by env.resizeModeState
    val exoPlayer = ui.exoPlayer
    val hostView = ui.hostView
    val showSkipRecap by ui.skip.showSkipRecapState
    val showSkipIntro by ui.skip.showSkipIntroState
    val showNextEpisodeCard by ui.skip.showNextEpisodeCardState

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            PlayerView(ctx).apply {
                player = exoPlayer
                useController = false
                isFocusable = false
                isFocusableInTouchMode = false
                // CRITICAL: Disable Media3's built-in boring spinner so ONLY our animated Quern logo shows!
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                this.resizeMode = resizeMode
                subtitleView?.apply {
                    setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, settings.subtitleSize.spValue)
                    setStyle(
                        CaptionStyleCompat(
                            settings.subtitleColorHex.toInt(),
                            settings.subtitleBackgroundHex.toInt(),
                            AndroidColor.TRANSPARENT,
                            CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                            AndroidColor.BLACK,
                            Typeface.DEFAULT_BOLD
                        )
                    )
                }
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
        },
        update = { view ->
            playbackView = view
            if (view.player !== exoPlayer) {
                view.player = exoPlayer
            }
            view.resizeMode = resizeMode
            val hasVisibleSkipOverlay = (showSkipRecap || showSkipIntro || showNextEpisodeCard) &&
                errorMessage == null
            view.subtitleView?.setBottomPaddingFraction(
                PlayerBackPolicy.subtitleBottomPaddingFraction(
                    controlsVisible = controlsVisible && !showSubtitleSyncBar,
                    hasVisibleSkipOverlay = hasVisibleSkipOverlay,
                    timingBarVisible = showSubtitleSyncBar || lineSyncStep == LineSyncStep.LISTEN,
                    defaultFraction = androidx.media3.ui.SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION
                )
            )
        },
        onRelease = { view ->
            if (playbackView === view) playbackView = null
            view.player = null
        }
    )

    if (showPlaybackInfo) {
        PlaybackInfoPanel(
            player = exoPlayer,
            view = hostView,
            providerName = activeStream.providerName,
            frameRate = { playbackFrameRate },
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = 16.dp)
        )
    }

    // Full-Bleed Cinema Title-Card Starting Screen (first load) or lighter overlay on re-buffer / switch
    if ((isBuffering || !hasRenderedFirstFrame || isSwitchingSource) && errorMessage == null) {
        val isFirstLoad = !hasRenderedFirstFrame && !isSwitchingSource
        val statusText = when {
            isSwitchingSource -> switchingSourceText
            isFirstLoad -> qString(R.string.player_starting_stream)
            else -> qString(R.string.player_buffering)
        }
        val spacedEpisodeCode = compactEpisodeCode?.replaceFirst("E", " E")
        QuernPlayerLoadingOverlay(
            title = request.title,
            backdropUrl = request.backdropUrl ?: request.posterUrl,
            logoUrl = request.logoUrl,
            showFullBackdrop = isFirstLoad,
            subtitle = when {
                isFirstLoad && !spacedEpisodeCode.isNullOrBlank() -> "$spacedEpisodeCode · $statusText"
                isSwitchingSource && !spacedEpisodeCode.isNullOrBlank() -> "$spacedEpisodeCode · $statusText"
                else -> statusText
            },
            modifier = Modifier.fillMaxSize()
        )
    }

    // Quick Seek Feedback Pill (+10s / -10s)
    seekToast?.let { txt ->
        Surface(
            color = Color(0xCC090D16),
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.5.dp, palette.focusRing),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 32.dp)
        ) {
            Text(
                text = txt,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
        }
    }

    // Engine Fallback Notice Pill
    engineNotice?.let { notice ->
        Surface(
            color = Color(0xE6101520),
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, palette.focusRing.copy(alpha = 0.65f)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 74.dp)
        ) {
            Text(
                text = notice,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

@kotlin.OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun BoxScope.PlayerSkipOverlays(ui: PlayerUi) {
    val env = ui.env
    val request = env.args.request
    val settings = env.args.settings
    val episodeSwitch = env.args.episodeSwitch
    val onCancelEpisode = env.args.onCancelEpisode
    val onUserInteraction = env.args.onUserInteraction
    var controlsVisible by env.screen.controlsVisible
    var controlBarHeightPx by env.screen.controlBarHeightPx
    var showSubtitleSyncBar by env.screen.showSubtitleSyncBar
    var seekToast by env.session.seekToast
    var errorMessage by env.session.errorMessage
    var recapDismissed by env.session.recapDismissed
    var introDismissed by env.session.introDismissed
    var nextEpisodeCancelled by env.session.nextEpisodeCancelled
    var nextEpisodeTriggered by env.session.nextEpisodeTriggered
    var seekPreview by env.stream.seekPreview
    val skipRecapFocusRequester = env.focus.skipRecapFocusRequester
    val skipIntroFocusRequester = env.focus.skipIntroFocusRequester
    val nextEpisodePlayFocusRequester = env.focus.nextEpisodePlayFocusRequester
    val accent = env.accent
    val palette = env.palette
    val isAr = env.isAr
    val nextRefusedText = env.nextRefusedText
    val clock = env.clock
    var countdownRemaining by env.countdownRemainingState
    val exoPlayer = ui.exoPlayer
    val showSkipRecap by ui.skip.showSkipRecapState
    val showSkipIntro by ui.skip.showSkipIntroState
    val showNextEpisodeCard by ui.skip.showNextEpisodeCardState
    val effectiveRecapStartMs = ui.skip.effectiveRecapStartMs
    val effectiveRecapEndMs = ui.skip.effectiveRecapEndMs
    val effectiveIntroStartMs = ui.skip.effectiveIntroStartMs
    val effectiveIntroEndMs = ui.skip.effectiveIntroEndMs

    // Sleek White "⏭ Skip Recap" Pill at Bottom-Left (TV-Remote Focusable & Clickable)
    AnimatedVisibility(
        visible = showSkipRecap && errorMessage == null && !seekPreview.active,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(140)),
        modifier = Modifier
            .align(Alignment.BottomStart)
            .padding(start = 26.dp, bottom = 32.dp)
            .skipOverlayBottomLift(
                controlsVisible = controlsVisible && !showSubtitleSyncBar,
                controlBarHeightPx = controlBarHeightPx
            )
    ) {
        var recapFocused by remember { mutableStateOf(false) }
        val skippedRecapText = qString(R.string.player_skipped_recap)
        Surface(
            color = Color.White,
            shape = RoundedCornerShape(14.dp),
            border = if (recapFocused) BorderStroke(3.dp, palette.focusRing) else null,
            shadowElevation = 10.dp,
            modifier = Modifier
                .focusRequester(skipRecapFocusRequester)
                .clip(RoundedCornerShape(14.dp))
                .tvClickable(
                    onFocusChangedState = { recapFocused = it },
                    onClick = {
                        val markerEnd = effectiveRecapEndMs
                        if (markerEnd != null) {
                            val target = SkipSegmentPolicy.computeSkipSeekTarget(markerEnd, clock.durationMs)
                            exoPlayer.seekTo(target)
                            clock.positionMs = target
                            recapDismissed = true
                            seekToast = skippedRecapText
                        }
                    }
                )
        ) {
            Column(modifier = Modifier.width(172.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Default.SkipNext, null, tint = Color.Black, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = qString(R.string.player_skip_recap_button),
                        color = Color.Black,
                        fontWeight = FontWeight.Black,
                        fontSize = 14.sp,
                        maxLines = 1
                    )
                }
                PlayerSkipProgressBar(
                    clock = clock,
                    startMs = effectiveRecapStartMs,
                    endMs = effectiveRecapEndMs,
                    height = 3.dp,
                    trackColor = Color.Black.copy(alpha = 0.14f),
                    fillColor = Color.Black.copy(alpha = 0.72f)
                )
            }
        }
    }

    // Reference-Style Sleek White "⏭ Skip Intro" Pill at Bottom-Left (100% TV-Remote Focusable & Clickable!)
    AnimatedVisibility(
        visible = showSkipIntro && errorMessage == null && !seekPreview.active,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(140)),
        modifier = Modifier
            .align(Alignment.BottomStart)
            .padding(start = 26.dp, bottom = 32.dp)
            .skipOverlayBottomLift(
                controlsVisible = controlsVisible && !showSubtitleSyncBar,
                controlBarHeightPx = controlBarHeightPx
            )
    ) {
        var skipFocused by remember { mutableStateOf(false) }
        Surface(
            color = Color.White,
            shape = RoundedCornerShape(14.dp),
            border = if (skipFocused) BorderStroke(3.dp, palette.focusRing) else null,
            shadowElevation = 10.dp,
            modifier = Modifier
                .focusRequester(skipIntroFocusRequester)
                .clip(RoundedCornerShape(14.dp))
                .tvClickable(
                    onFocusChangedState = { skipFocused = it },
                    onClick = {
                        val markerEnd = effectiveIntroEndMs
                        if (markerEnd != null) {
                            val target = SkipSegmentPolicy.computeSkipSeekTarget(markerEnd, clock.durationMs)
                            exoPlayer.seekTo(target)
                            clock.positionMs = target
                            introDismissed = true
                            seekToast = if (isAr) "تم تخطي المقدمة" else "Skipped Intro"
                        }
                    }
                )
        ) {
            Column(modifier = Modifier.width(172.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = qString(R.string.a11y_skip_intro),
                        tint = Color(0xFF111827),
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isAr) "تخطي المقدمة" else "Skip Intro",
                        color = Color(0xFF111827),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                }
                PlayerSkipProgressBar(
                    clock = clock,
                    startMs = effectiveIntroStartMs,
                    endMs = effectiveIntroEndMs,
                    height = 3.5.dp,
                    trackColor = Color(0xFFE5E7EB),
                    fillColor = Color(0xFF6B7280)
                )
            }
        }
    }

    // Skip Outro & Auto-Play Next Episode Countdown Card (TV-Remote Focusable)
    if (showNextEpisodeCard && errorMessage == null && !seekPreview.active) {
        Surface(
            color = Color(0xEB0A0E16),
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(2.dp, accent),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 28.dp, bottom = 32.dp)
                .skipOverlayBottomLift(
                    controlsVisible = controlsVisible && !showSubtitleSyncBar,
                    controlBarHeightPx = controlBarHeightPx
                )
                .widthIn(max = 410.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = request.nextEpisodeTitle.orEmpty(),
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PlayerPillButton(
                        label = if (settings.autoPlayNext) qString(R.string.player_up_next_in, countdownRemaining)
                            else qString(R.string.a11y_next_episode),
                        isPrimary = true,
                        modifier = Modifier.focusRequester(nextEpisodePlayFocusRequester),
                        onClick = {
                            if (episodeSwitch.loadingId == null) {
                                onUserInteraction()
                                nextEpisodeTriggered = ui.controller.switchEpisode(null, EpisodeReason.MANUAL)
                                if (!nextEpisodeTriggered) seekToast = nextRefusedText
                            }
                        }
                    )
                    PlayerPillButton(
                        label = qString(R.string.player_watch_credits),
                        isPrimary = false,
                        onClick = {
                            if (nextEpisodeTriggered) onCancelEpisode()
                            nextEpisodeTriggered = false
                            nextEpisodeCancelled = true
                        }
                    )
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun BoxScope.PlayerPauseAndSeasonEndLayer(ui: PlayerUi) {
    val env = ui.env
    val request = env.args.request
    var controlsVisible by env.screen.controlsVisible
    var playWhenReadyState by env.session.playWhenReadyState
    var showEndOfSeasonCard by env.session.showEndOfSeasonCard
    val endOfSeasonBackFocusRequester = env.focus.endOfSeasonBackFocusRequester
    val accent = env.accent
    val isAr = env.isAr
    val compactEpisodeCode = env.compactEpisodeCode
    val clock = env.clock
    val exoPlayer = ui.exoPlayer
    val anyModalOpen = ui.anyModalOpen
    val hasDuration by ui.skip.hasDurationState

    // Cinematic Pause Screen (only when playback is intentionally paused, never during seek/rebuffer)
    AnimatedVisibility(
        visible = !playWhenReadyState && !controlsVisible && !anyModalOpen && !showEndOfSeasonCard && hasDuration,
        enter = fadeIn(tween(300)),
        exit = fadeOut(tween(150)),
        modifier = Modifier.fillMaxSize()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.25f),
                            Color.Black.copy(alpha = 0.45f),
                            Color.Black.copy(alpha = 0.85f)
                        )
                    )
                )
                .padding(horizontal = 42.dp, vertical = 38.dp)
        ) {
            Column(
                modifier = Modifier.align(Alignment.BottomStart),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    color = accent.copy(alpha = 0.22f),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.6f))
                ) {
                    Text(
                        text = qString(R.string.player_paused_badge).uppercase(),
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
                Text(
                    text = if (compactEpisodeCode != null) "${bidiIsolate(request.title)} · $compactEpisodeCode" else bidiIsolate(request.title),
                    color = Color.White,
                    fontSize = 28.sp,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                PlayerPauseClockText(clock = clock, isAr = isAr)
            }
        }
    }

    // End-of-Season Card (when last episode of a series finishes)
    AnimatedVisibility(
        visible = showEndOfSeasonCard,
        enter = fadeIn(tween(220)),
        exit = fadeOut(tween(150)),
        modifier = Modifier
            .align(Alignment.Center)
            .padding(24.dp)
    ) {
        Surface(
            color = Color(0xF00B101A),
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.5.dp, accent.copy(alpha = 0.75f)),
            modifier = Modifier.widthIn(min = 320.dp, max = 460.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = qString(R.string.player_season_complete_title),
                    color = Color.White,
                    fontSize = 22.sp,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = qString(R.string.player_season_complete_desc),
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 13.5.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PlayerPillButton(
                        label = qString(R.string.player_season_complete_back),
                        isPrimary = true,
                        modifier = Modifier.focusRequester(endOfSeasonBackFocusRequester),
                        onClick = {
                            showEndOfSeasonCard = false
                            ui.controller.exitPlayer()
                        }
                    )
                    PlayerPillButton(
                        label = qString(R.string.player_season_complete_replay),
                        isPrimary = false,
                        onClick = {
                            showEndOfSeasonCard = false
                            exoPlayer.seekTo(0L)
                            exoPlayer.play()
                        }
                    )
                }
            }
        }
    }
    LaunchedEffect(showEndOfSeasonCard) {
        if (showEndOfSeasonCard) {
            withFrameNanos { }
            runCatching { endOfSeasonBackFocusRequester.requestFocus() }
        }
    }
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun BoxScope.PlayerSubtitleSyncLayer(ui: PlayerUi) {
    val env = ui.env
    var showSubtitleSyncBar by env.screen.showSubtitleSyncBar
    var lineSyncStep by env.screen.lineSyncStep
    var lineSyncLines by env.screen.lineSyncLines
    var lineSyncHeardMs by env.screen.lineSyncHeardMs
    var subtitleOffsetMs by env.session.subtitleOffsetMs
    val lineSyncFocusRequester = env.focus.lineSyncFocusRequester
    val syncBarFocusRequester = env.focus.syncBarFocusRequester
    val palette = env.palette
    val isAr = env.isAr

    // Live Non-Blocking Subtitle Timing / Delay Adjustment Bar (watch subtitles sync live!)
    AnimatedVisibility(
        visible = showSubtitleSyncBar,
        enter = fadeIn(tween(150)),
        exit = fadeOut(tween(120)),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(horizontal = 24.dp, vertical = 24.dp)
    ) {
        val formattedOffset = String.format(
            Locale.US,
            "\u200E%+.2fs", // LRM keeps the sign in front in right-to-left layouts
            subtitleOffsetMs / 1000.0
        )
        Surface(
            color = Color(0xEB0B101A),
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.5.dp, palette.focusRing),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = if (isAr) "مزامنة توقيت الترجمة (Subtitle Sync)" else "Subtitle Timing Sync",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isAr) {
                                "السالب (−) لتبكير الترجمة • الموجب (+) لتأخير الترجمة"
                            } else {
                                "Negative (−) shows subtitles earlier • Positive (+) delays subtitles"
                            },
                            color = Color(0xFF94A3B8),
                            fontSize = 11.5.sp
                        )
                    }
                    Surface(
                        color = palette.accent.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, palette.focusRing)
                    ) {
                        Text(
                            text = formattedOffset,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlayerPillButton(
                        label = qString(R.string.player_line_sync),
                        isPrimary = false,
                        modifier = Modifier.focusRequester(syncBarFocusRequester),
                        onClick = { ui.controller.startLineSync() }
                    )
                    PlayerPillButton(label = "\u200E-2.0s", isPrimary = false, onClick = { subtitleOffsetMs = (subtitleOffsetMs - 2000L).coerceIn(-30_000L, 30_000L) })
                    PlayerPillButton(label = "\u200E-0.5s", isPrimary = false, onClick = { subtitleOffsetMs = (subtitleOffsetMs - 500L).coerceIn(-30_000L, 30_000L) })
                    PlayerPillButton(label = "\u200E-0.1s", isPrimary = false, onClick = { subtitleOffsetMs = (subtitleOffsetMs - 100L).coerceIn(-30_000L, 30_000L) })
                    PlayerPillButton(label = "0.0s", isPrimary = subtitleOffsetMs == 0L, onClick = { subtitleOffsetMs = 0L })
                    PlayerPillButton(label = "\u200E+0.1s", isPrimary = false, onClick = { subtitleOffsetMs = (subtitleOffsetMs + 100L).coerceIn(-30_000L, 30_000L) })
                    PlayerPillButton(label = "\u200E+0.5s", isPrimary = false, onClick = { subtitleOffsetMs = (subtitleOffsetMs + 500L).coerceIn(-30_000L, 30_000L) })
                    PlayerPillButton(label = "\u200E+2.0s", isPrimary = false, onClick = { subtitleOffsetMs = (subtitleOffsetMs + 2000L).coerceIn(-30_000L, 30_000L) })
                    PlayerPillButton(
                        label = if (isAr) "تم" else "Done",
                        isPrimary = true,
                        onClick = { showSubtitleSyncBar = false }
                    )
                }
            }
        }
    }

    if (lineSyncStep == LineSyncStep.LISTEN) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 24.dp, vertical = 24.dp)
        ) {
            LineSyncListenBar(
                lines = lineSyncLines,
                focusRequester = lineSyncFocusRequester,
                onHeard = { ui.controller.markHeardLine() },
                onCancel = { ui.controller.cancelLineSync() }
            ) { label, primary, modifier, onClick ->
                PlayerPillButton(label = label, isPrimary = primary, modifier = modifier, onClick = onClick)
            }
        }
    }
    val pickable = lineSyncLines as? SubtitleLines.Ready
    if (lineSyncStep == LineSyncStep.PICK && pickable != null) {
        LineSyncPicker(
            lines = pickable.lines,
            heardMs = lineSyncHeardMs,
            currentOffsetMs = subtitleOffsetMs,
            onPick = { ui.controller.applyHeardLine(it) },
            onDismiss = { ui.controller.cancelLineSync() }
        )
    }
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun BoxScope.PlayerStatusLayer(ui: PlayerUi) {
    val env = ui.env
    val request = env.args.request
    val settings = env.args.settings
    val episodes = env.args.episodes
    val episodeSwitch = env.args.episodeSwitch
    val onCancelEpisode = env.args.onCancelEpisode
    val onBack = env.args.onBack
    var engineNotice by env.screen.engineNotice
    var controlsVisible by env.screen.controlsVisible
    var dialogReturnFocus by env.screen.dialogReturnFocus
    var pendingDialogReturn by env.screen.pendingDialogReturn
    var activeStream by env.session.activeStream
    var errorMessage by env.session.errorMessage
    var showSwitchSourceDialog by env.session.showSwitchSourceDialog
    var switchDialogNotice by env.session.switchDialogNotice
    var exitBackPromptAtMs by env.session.exitBackPromptAtMs
    var showEpisodes by env.session.showEpisodes
    var seekPreview by env.stream.seekPreview
    val errorPrimaryFocusRequester = env.focus.errorPrimaryFocusRequester
    val context = env.context
    val isAr = env.isAr
    val clock = env.clock
    val exoPlayer = ui.exoPlayer
    val anyModalOpen = ui.anyModalOpen

    if (errorMessage != null) {
        Surface(
            color = Color(0xF210131A),
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.16f)),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 36.dp, vertical = 24.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = if (isAr) "تعذر تشغيل هذا المصدر" else "Playback Error",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = errorMessage.orEmpty(),
                    color = Color(0xFFCBD5E1),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (request.availableSources.isNotEmpty()) {
                        PlayerPillButton(
                            label = qString(R.string.player_switch_source),
                            isPrimary = true,
                            modifier = Modifier.focusRequester(errorPrimaryFocusRequester),
                            onClick = {
                                dialogReturnFocus = errorPrimaryFocusRequester
                                pendingDialogReturn = true
                                switchDialogNotice = null
                                showSwitchSourceDialog = true
                            }
                        )
                    }
                    PlayerPillButton(
                        label = if (isAr) "فتح بمشغل خارجي" else "Open in External Player",
                        isPrimary = request.availableSources.isEmpty(),
                        modifier = if (request.availableSources.isEmpty()) {
                            Modifier.focusRequester(errorPrimaryFocusRequester)
                        } else {
                            Modifier
                        },
                        onClick = {
                            when (
                                val res = ExternalPlayerHelper.launchExternalPlayer(
                                    context = context,
                                    request = request.copy(stream = activeStream, startPositionMs = clock.positionMs),
                                    targetPackage = settings.preferredExternalPlayerPackage.takeIf { it.isNotBlank() },
                                    preferredSubLangIso = settings.subtitleLanguage.isoCode.takeIf { it.isNotBlank() }
                                )
                            ) {
                                ExternalLaunchResult.Launched -> onBack()
                                is ExternalLaunchResult.TargetNotInstalled -> {
                                    engineNotice = if (isAr) {
                                        "تطبيق ${res.displayName} غير مثبت — يتم التشغيل عبر Media3 ExoPlayer"
                                    } else {
                                        "${res.displayName} is not installed — playing via Media3 ExoPlayer"
                                    }
                                }
                                ExternalLaunchResult.NoExternalPlayerAvailable,
                                ExternalLaunchResult.Failed -> {
                                    engineNotice = if (isAr) {
                                        "لا يوجد مشغل خارجي متاح — يتم التشغيل عبر Media3 ExoPlayer"
                                    } else {
                                        "No external video player available — playing via Media3 ExoPlayer"
                                    }
                                }
                            }
                        }
                    )
                    PlayerPillButton(
                        label = if (isAr) "الرجوع للمصادر" else "Back to Sources",
                        isPrimary = false,
                        onClick = { ui.controller.exitPlayer() }
                    )
                }
            }
        }
    }

    // Sources can take seconds; without this, pressing Next looks like it did nothing.
    val switchingTo = episodeSwitch.loadingId
    if (!showEpisodes && switchingTo != null) {
        Row(
            modifier = Modifier.align(Alignment.TopCenter).padding(24.dp)
                .background(Color.Black.copy(.88f), RoundedCornerShape(12.dp)).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
            val target = episodes.firstOrNull { it.id == switchingTo }
            Text(
                target?.let { "S${it.seasonNumber} E${it.episodeNumber}" }
                    ?: qString(R.string.a11y_next_episode),
                color = Color.White
            )
        }
    }

    if (!showEpisodes) {
        episodeSwitch.missing?.let { ep ->
            Text(qString(R.string.toast_next_episode_missing, ep.seasonNumber, ep.episodeNumber),
                modifier = Modifier.align(Alignment.TopCenter).padding(24.dp)
                    .background(Color.Black.copy(.88f), RoundedCornerShape(12.dp)).padding(14.dp),
                color = Color.White)
            LaunchedEffect(ep.id) {
                delay(4500)
                onCancelEpisode()
                // Next failed after the video had already ended: nothing is left to watch here.
                if (exoPlayer.playbackState == Player.STATE_ENDED) ui.controller.exitPlayer()
            }
        }
    }

    // Non-focusable double-BACK exit confirmation pill.
    AnimatedVisibility(
        visible = exitBackPromptAtMs != null && !controlsVisible && !anyModalOpen && errorMessage == null && !seekPreview.active,
        enter = fadeIn(tween(120)),
        exit = fadeOut(tween(150)),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(bottom = 28.dp)
            .focusProperties { canFocus = false }
    ) {
        Surface(
            color = Color(0xD90B101A),
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
            modifier = Modifier.focusProperties { canFocus = false }
        ) {
            Text(
                text = qString(R.string.player_back_again_to_exit),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp)
            )
        }
    }
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun BoxScope.PlayerHudLayer(ui: PlayerUi) {
    val env = ui.env
    val request = env.args.request
    val settings = env.args.settings
    val watchTogetherProfileIds = env.args.watchTogetherProfileIds
    val episodes = env.args.episodes
    val episodeSwitch = env.args.episodeSwitch
    val onCancelEpisode = env.args.onCancelEpisode
    val onUserInteraction = env.args.onUserInteraction
    var controlsVisible by env.screen.controlsVisible
    var controlBarHeightPx by env.screen.controlBarHeightPx
    var showAudioDialog by env.screen.showAudioDialog
    var showSubtitleDialog by env.screen.showSubtitleDialog
    var showSpeedDialog by env.screen.showSpeedDialog
    var showWatchTogetherDialog by env.screen.showWatchTogetherDialog
    var showEngineDialog by env.screen.showEngineDialog
    var showSubtitleSyncBar by env.screen.showSubtitleSyncBar
    var dialogReturnFocus by env.screen.dialogReturnFocus
    var pendingDialogReturn by env.screen.pendingDialogReturn
    var hudInteraction by env.screen.hudInteraction
    var seekToast by env.session.seekToast
    var activeStream by env.session.activeStream
    var isPlaying by env.session.isPlaying
    var errorMessage by env.session.errorMessage
    var finishEpisodeAndStop by env.session.finishEpisodeAndStop
    var showPlaybackInfo by env.session.showPlaybackInfo
    var nextEpisodeTriggered by env.session.nextEpisodeTriggered
    var showEpisodes by env.session.showEpisodes
    var seekPreview by env.stream.seekPreview
    var previewThumbnailBitmap by env.stream.previewThumbnailBitmap
    var previewThumbnailStale by env.stream.previewThumbnailStale
    val episodesFocus = env.focus.episodesFocus
    val playPauseFocusRequester = env.focus.playPauseFocusRequester
    val seekBarFocusRequester = env.focus.seekBarFocusRequester
    val speedFocusRequester = env.focus.speedFocusRequester
    val subtitlesFocusRequester = env.focus.subtitlesFocusRequester
    val audioFocusRequester = env.focus.audioFocusRequester
    val engineFocusRequester = env.focus.engineFocusRequester
    val watchTogetherFocusRequester = env.focus.watchTogetherFocusRequester
    val nextRefusedText = env.nextRefusedText
    val compactEpisodeCode = env.compactEpisodeCode
    val clock = env.clock
    val thumbnailProvider = env.thumbnailProvider
    val seekStepMs = env.seekStepMs
    val thumbnailStreamDisabled by env.thumbnailStreamDisabledState
    var resizeMode by env.resizeModeState
    val effectiveChapters = ui.effectiveChapters
    val exoPlayer = ui.exoPlayer
    val effectiveSegments by ui.skip.effectiveSegmentsState
    val showSkipRecap by ui.skip.showSkipRecapState
    val showSkipIntro by ui.skip.showSkipIntroState
    val showNextEpisodeCard by ui.skip.showNextEpisodeCardState

    // Cinema HUD: Top-Start Title Block + Shorter Bottom Control Bar (Seek Bar + Time + Icon Buttons)
    AnimatedVisibility(
        visible = controlsVisible && !showSubtitleSyncBar,
        enter = fadeIn(tween(150)),
        exit = fadeOut(tween(140)),
        modifier = Modifier.fillMaxSize()
    ) {
        val compactControls = LocalQuernLayout.current == QuernLayoutClass.COMPACT
        var seekBarWidthPx by remember { mutableIntStateOf(0) }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(PlayerHudBottomGradient)
        ) {
            // Static top gradient behind the top-start title block (black 55% -> transparent over 140 dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .align(Alignment.TopCenter)
                    .background(PlayerHudTopGradient)
            )

            // Top-Start Title Block (Title + Stream Meta + ExoPlayer pill), capped at 60% width
            val isRtlPlayer = LocalLayoutDirection.current == LayoutDirection.Rtl
            val displayEpisodeCode = compactEpisodeCode?.let { formatEpisodeTagForDisplay(it, isRtlPlayer) }
            val headlineTitle = if (!displayEpisodeCode.isNullOrBlank()) {
                "${bidiIsolate(request.title)} · $displayEpisodeCode"
            } else {
                bidiIsolate(request.title)
            }
            val streamMetaParts = remember(
                activeStream.id,
                activeStream.qualityBadges,
                activeStream.sizeBytes,
                activeStream.providerName,
                activeStream.title,
                activeStream.subtitle
            ) {
                buildList {
                    activeStream.qualityBadges.take(3).forEach { badge ->
                        val clean = badge.trim()
                        if (clean.isNotEmpty()) add(clean)
                    }
                    extractCompactSourceSize(activeStream)?.let { add(it) }
                    activeStream.providerName.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
                    if (isEmpty()) {
                        activeStream.title.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
                    }
                }.distinct().joinToString(" · ")
            }
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .then(if (compactControls) Modifier.statusBarsPadding() else Modifier)
                    .padding(start = 26.dp, top = 22.dp)
                    .fillMaxWidth(0.60f)
            ) {
                Text(
                    text = headlineTitle,
                    color = Color.White,
                    fontSize = 23.sp,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (streamMetaParts.isNotBlank()) {
                        Text(
                            text = streamMetaParts,
                            color = PlayerEpisodeLabelTint,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                    Surface(
                        color = Color(0xFF0E2920),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, LumaGreen.copy(alpha = 0.55f))
                    ) {
                        Text(
                            text = "ExoPlayer",
                            color = LumaGreen,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            // Floating Seek Preview Overlay (thumbnail + time + chapter) above the seek marker.
            // Sibling of the bottom Column so toggling preview never shifts the bar or changes controlBarHeightPx.
            if (seekPreview.active) {
                PlayerSeekPreviewOverlay(
                    clock = clock,
                    seekPreview = seekPreview,
                    previewThumbnail = previewThumbnailBitmap,
                    isThumbnailStale = previewThumbnailStale,
                    imagesPossible = settings.seekPreviewImagesEnabled && !thumbnailStreamDisabled,
                    effectiveSegments = effectiveSegments,
                    effectiveChapters = effectiveChapters,
                    seekBarWidthPx = seekBarWidthPx,
                    controlBarHeightPx = controlBarHeightPx,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 26.dp)
                )
            }

            // Shorter Bottom Control Bar (Seek Bar + Time + Fixed Hint/Segment Slot + Circular Icon Buttons)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { size ->
                        if (size.height > 0 && size.height != controlBarHeightPx) {
                            controlBarHeightPx = size.height
                        }
                    }
                    .padding(horizontal = 26.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Fixed-height slot above the seek bar (so the buttons sit close under it): shows the
                // preview hint or chapter/segment label without changing the bottom column's height.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(16.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (seekPreview.active && !compactControls) {
                        Text(
                            text = qString(R.string.player_seek_preview_hint),
                            color = PlayerEpisodeLabelTint.copy(alpha = 0.85f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        PlayerSegmentLabel(
                            clock = clock,
                            effectiveSegments = effectiveSegments,
                            effectiveChapters = effectiveChapters
                        )
                    }
                }

                // Progress bar + elapsed/total time at the end of the bar row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlayerSeekBar(
                        clock = clock,
                        exoPlayer = exoPlayer,
                        seekBarFocusRequester = seekBarFocusRequester,
                        seekStepMs = seekStepMs,
                        seekPreview = seekPreview,
                        effectiveSegments = effectiveSegments,
                        effectiveChapters = effectiveChapters,
                        onBarWidthChanged = { w ->
                            if (w > 0 && w != seekBarWidthPx) seekBarWidthPx = w
                        },
                        onSeekPreviewChanged = { updated ->
                            val justEntered = !seekPreview.active && updated.active
                            seekPreview = updated
                            if (updated.active) {
                                hudInteraction++
                                if (justEntered) {
                                    runCatching { seekBarFocusRequester.requestFocus() }
                                }
                            }
                        },
                        onCommitSeek = { targetMs ->
                            thumbnailProvider.onScrubbingEnded()
                            exoPlayer.seekTo(targetMs)
                            clock.positionMs = targetMs
                            seekPreview = SeekPreviewPolicy.cancel(seekPreview)
                            previewThumbnailBitmap = null
                            previewThumbnailStale = false
                            hudInteraction++
                        },
                        onSeekToast = { seekToast = it },
                        onTopRowUp = {
                            if (seekPreview.active) {
                                seekPreview = SeekPreviewPolicy.cancel(seekPreview)
                                previewThumbnailBitmap = null
                                true
                            } else {
                                val hideBar = PlayerBackPolicy.shouldHideControlsOnTopRowUp(
                                    hasVisibleSkipRecap = showSkipRecap && errorMessage == null,
                                    hasVisibleSkipIntro = showSkipIntro && errorMessage == null,
                                    hasVisibleNextEpisodeCard = showNextEpisodeCard && errorMessage == null
                                )
                                if (hideBar) {
                                    controlsVisible = false
                                    true
                                } else {
                                    false
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(14.dp))
                    PlayerTimeLabel(clock = clock)
                }

                val zoomLabel = qString(R.string.playback_aspect_zoom)
                val stretchLabel = qString(R.string.playback_aspect_stretch)
                val fitLabel = qString(R.string.playback_aspect_fit)
                Row(
                    modifier = Modifier.fillMaxWidth().then(
                        if (compactControls) Modifier.horizontalScroll(rememberScrollState()) else Modifier
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compactControls) 6.dp else 14.dp)
                ) {
                    // 1. Play/Pause Circle (matches Quern PC primary button using active theme accent)
                    PlayerCircleIconButton(
                        icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = qString(R.string.a11y_play_pause),
                        size = 44.dp,
                        iconSize = 24.dp,
                        isPrimary = true,
                        primaryColorOverride = null,
                        modifier = Modifier.focusRequester(playPauseFocusRequester),
                        onClick = { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() }
                    )

                    // 1b. Next Episode (shown for series whenever a next episode exists)
                    if (!request.nextEpisodeTitle.isNullOrBlank()) {
                        PlayerMinimalIconButton(
                            icon = Icons.Default.SkipNext,
                            contentDescription = qString(R.string.a11y_next_episode),
                            onClick = {
                                if (episodeSwitch.loadingId == null) {
                                    onUserInteraction()
                                    nextEpisodeTriggered = ui.controller.switchEpisode(null, EpisodeReason.MANUAL)
                                if (!nextEpisodeTriggered) seekToast = nextRefusedText
                                }
                            }
                        )
                    }

                    if (PlayerEpisodes.visible(request.mediaType, episodes)) {
                        PlayerMinimalIconButton(
                            icon = Icons.Default.VideoLibrary,
                            contentDescription = qString(R.string.detail_episodes),
                            modifier = Modifier.focusRequester(episodesFocus),
                            onClick = {
                                seekPreview = SeekPreviewPolicy.cancel(seekPreview)
                                previewThumbnailBitmap = null
                                if (nextEpisodeTriggered) onCancelEpisode()
                                nextEpisodeTriggered = false
                                showEpisodes = true
                            }
                        )
                    }

                    // 2. Aspect Ratio [ ]
                    PlayerMinimalIconButton(
                        icon = Icons.Default.AspectRatio,
                        contentDescription = qString(R.string.a11y_aspect),
                        onClick = {
                            resizeMode = when (resizeMode) {
                                AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                            seekToast = when (resizeMode) {
                                AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> zoomLabel
                                AspectRatioFrameLayout.RESIZE_MODE_FILL -> stretchLabel
                                else -> fitLabel
                            }
                        }
                    )

                    // 3. Playback Speed
                    PlayerMinimalIconButton(
                        icon = Icons.Default.Speed,
                        contentDescription = qString(R.string.a11y_speed),
                        modifier = Modifier.focusRequester(speedFocusRequester),
                        onClick = {
                            dialogReturnFocus = speedFocusRequester
                            pendingDialogReturn = true
                            showSpeedDialog = true
                        }
                    )

                    // 4. Subtitles (CC)
                    PlayerMinimalIconButton(
                        icon = Icons.Default.ClosedCaption,
                        contentDescription = qString(R.string.a11y_subtitles),
                        modifier = Modifier.focusRequester(subtitlesFocusRequester),
                        onClick = {
                            dialogReturnFocus = subtitlesFocusRequester
                            pendingDialogReturn = true
                            showSubtitleDialog = true
                        }
                    )

                    // 5. Audio Tracks (Speaker)
                    PlayerMinimalIconButton(
                        icon = Icons.Default.Speaker,
                        contentDescription = qString(R.string.a11y_audio),
                        modifier = Modifier.focusRequester(audioFocusRequester),
                        onClick = {
                            dialogReturnFocus = audioFocusRequester
                            pendingDialogReturn = true
                            showAudioDialog = true
                        }
                    )

                    // 6. Cloud / Sources / mpv Switch
                    PlayerMinimalIconButton(
                        icon = Icons.Default.CloudQueue,
                        contentDescription = qString(R.string.a11y_sources),
                        modifier = Modifier.focusRequester(engineFocusRequester),
                        onClick = {
                            dialogReturnFocus = engineFocusRequester
                            pendingDialogReturn = true
                            showEngineDialog = true
                        }
                    )

                    // 6b. Finish Episode & Stop (Sleep timer at end of current episode/movie)
                    val finishStopOnText = qString(R.string.player_finish_episode_stop_on)
                    val finishStopOffText = qString(R.string.player_finish_episode_stop_off)
                    PlayerMinimalIconButton(
                        icon = Icons.Default.Bedtime,
                        contentDescription = qString(R.string.player_finish_episode_stop_cd),
                        highlighted = finishEpisodeAndStop,
                        onClick = {
                            finishEpisodeAndStop = !finishEpisodeAndStop
                            seekToast = if (finishEpisodeAndStop) finishStopOnText else finishStopOffText
                        }
                    )

                    // 6c. Watch Together (multi-profile sync when household has > 1 profile)
                    if (settings.profiles.size > 1) {
                        PlayerMinimalIconButton(
                            icon = Icons.Default.Group,
                            contentDescription = qString(R.string.player_watch_together_title),
                            highlighted = watchTogetherProfileIds.isNotEmpty(),
                            modifier = Modifier.focusRequester(watchTogetherFocusRequester),
                            onClick = {
                                dialogReturnFocus = watchTogetherFocusRequester
                                pendingDialogReturn = true
                                showWatchTogetherDialog = true
                            }
                        )
                    }

                    // 7. Playback Info (i)
                    PlayerMinimalIconButton(
                        icon = Icons.Default.Info,
                        contentDescription = qString(if (showPlaybackInfo) R.string.player_info_hide else R.string.player_info_title),
                        highlighted = showPlaybackInfo,
                        onClick = {
                            showPlaybackInfo = !showPlaybackInfo
                        }
                    )
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun PlayerEngineDialog(ui: PlayerUi) {
    val env = ui.env
    val request = env.args.request
    val settings = env.args.settings
    var engineNotice by env.screen.engineNotice
    var showEngineDialog by env.screen.showEngineDialog
    var dialogReturnFocus by env.screen.dialogReturnFocus
    var pendingDialogReturn by env.screen.pendingDialogReturn
    var activeStream by env.session.activeStream
    var showSwitchSourceDialog by env.session.showSwitchSourceDialog
    var switchDialogNotice by env.session.switchDialogNotice
    var showPlaybackInfo by env.session.showPlaybackInfo
    val engineFocusRequester = env.focus.engineFocusRequester
    val context = env.context
    val palette = env.palette
    val isAr = env.isAr
    val clock = env.clock
    val exoPlayer = ui.exoPlayer

    if (showEngineDialog) {
        val installedPlayers = remember(context) { ExternalPlayerHelper.detectInstalledPlayers(context) }
        val prefSubIso = settings.subtitleLanguage.isoCode.takeIf { it.isNotBlank() }
        val hasSwitchableSources = request.availableSources.isNotEmpty()
        AlertDialog(
            onDismissRequest = { showEngineDialog = false },
            containerColor = palette.surfaceElevated,
            title = { Text(if (isAr) "المشغل الخارجي والمصادر" else "External Players & Sources", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (hasSwitchableSources) {
                        PlayerPillButton(
                            label = qString(R.string.player_switch_source),
                            isPrimary = true,
                            onClick = {
                                dialogReturnFocus = engineFocusRequester
                                pendingDialogReturn = true
                                showEngineDialog = false
                                switchDialogNotice = null
                                showSwitchSourceDialog = true
                            }
                        )
                    }
                    PlayerPillButton(
                        label = qString(if (showPlaybackInfo) R.string.player_info_hide else R.string.player_info_title),
                        isPrimary = false,
                        onClick = {
                            showPlaybackInfo = !showPlaybackInfo
                            showEngineDialog = false
                        }
                    )
                    installedPlayers.forEachIndexed { idx, player ->
                        PlayerPillButton(
                            label = if (isAr) "تشغيل عبر ${player.displayName}" else "Play in ${player.displayName}",
                            isPrimary = !hasSwitchableSources && idx == 0,
                            onClick = {
                                showEngineDialog = false
                                exoPlayer.pause()
                                val res = ExternalPlayerHelper.launchExternalPlayer(
                                    context = context,
                                    request = request.copy(stream = activeStream, startPositionMs = clock.positionMs),
                                    targetPackage = player.packageName,
                                    preferredSubLangIso = prefSubIso
                                )
                                if (res != ExternalLaunchResult.Launched) {
                                    engineNotice = if (isAr) {
                                        "تعذر فتح ${player.displayName} — استمرار التشغيل بـ ExoPlayer"
                                    } else {
                                        "Could not open ${player.displayName} — continuing in ExoPlayer"
                                    }
                                    exoPlayer.play()
                                }
                            }
                        )
                    }
                    PlayerPillButton(
                        label = if (isAr) "اختيار مشغل من النظام…" else "Open with System Chooser…",
                        isPrimary = !hasSwitchableSources && installedPlayers.isEmpty(),
                        onClick = {
                            showEngineDialog = false
                            exoPlayer.pause()
                            val res = ExternalPlayerHelper.launchExternalPlayer(
                                context = context,
                                request = request.copy(stream = activeStream, startPositionMs = clock.positionMs),
                                targetPackage = null,
                                preferredSubLangIso = prefSubIso
                            )
                            if (res != ExternalLaunchResult.Launched) {
                                engineNotice = if (isAr) {
                                    "لا يوجد مشغل فيديو خارجي مثبت على هذا الجهاز"
                                } else {
                                    "No external video player installed on this device"
                                }
                                exoPlayer.play()
                            }
                        }
                    )
                    PlayerPillButton(
                        label = if (isAr) "الرجوع لقائمة المصادر" else "Back to Stream Sources",
                        isPrimary = false,
                        onClick = {
                            showEngineDialog = false
                            ui.controller.exitPlayer()
                        }
                    )
                }
            },
            confirmButton = {
                PlayerPillButton(label = if (isAr) "إغلاق" else "Close", isPrimary = false, onClick = { showEngineDialog = false })
            }
        )
    }
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun PlayerSwitchSourceDialog(ui: PlayerUi) {
    val env = ui.env
    val request = env.args.request
    val onResolveStream = env.args.onResolveStream
    val onRecordSourceResult = env.args.onRecordSourceResult
    var activeStream by env.session.activeStream
    var failedSourceIds by env.session.failedSourceIds
    var failoverJob by env.session.failoverJob
    var manualResolveJob by env.session.manualResolveJob
    var showSwitchSourceDialog by env.session.showSwitchSourceDialog
    var switchDialogNotice by env.session.switchDialogNotice
    var resolvingManualSourceId by env.session.resolvingManualSourceId
    val scope = env.scope

    if (showSwitchSourceDialog && request.availableSources.isNotEmpty()) {
        val unplayableText = qString(R.string.player_source_unplayable)
        val resolveFailedText = qString(R.string.player_source_resolve_failed)
        SwitchSourceDialog(
            sources = request.availableSources,
            activeStream = activeStream,
            failedSourceIds = failedSourceIds,
            resolvingSourceId = resolvingManualSourceId,
            notice = switchDialogNotice,
            onSelectSource = { candidate ->
                val isPlayingCurrent = candidate.id == activeStream.id ||
                    (!candidate.url.isNullOrBlank() && candidate.url == activeStream.url)
                if (isPlayingCurrent) {
                    showSwitchSourceDialog = false
                    return@SwitchSourceDialog
                }
                if (!candidate.isDirectlyPlayable && !candidate.needsDebridResolution) {
                    switchDialogNotice = unplayableText
                    return@SwitchSourceDialog
                }
                if (resolvingManualSourceId != null) return@SwitchSourceDialog
                manualResolveJob?.cancel()
                manualResolveJob = scope.launch {
                    val myJob = coroutineContext[kotlinx.coroutines.Job]
                    failoverJob?.cancel()
                    resolvingManualSourceId = candidate.id
                    switchDialogNotice = null
                    try {
                        val resolved = if (candidate.isDirectlyPlayable) {
                            candidate
                        } else {
                            onResolveStream(candidate)
                        }
                        if (manualResolveJob !== myJob) return@launch
                        resolvingManualSourceId = null
                        if (resolved != null && resolved.isDirectlyPlayable) {
                            showSwitchSourceDialog = false
                            ui.controller.switchToResolvedStream(
                                next = resolved,
                                isAutoFailover = false,
                                resetAutoBudget = true
                            )
                        } else {
                            failedSourceIds = failedSourceIds + candidate.id
                            onRecordSourceResult(candidate, false)
                            switchDialogNotice = resolveFailedText
                        }
                    } finally {
                        if (manualResolveJob === myJob) {
                            resolvingManualSourceId = null
                            manualResolveJob = null
                        }
                    }
                }
            },
            onDismiss = {
                manualResolveJob?.cancel()
                manualResolveJob = null
                resolvingManualSourceId = null
                switchDialogNotice = null
                showSwitchSourceDialog = false
            }
        )
    }
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun PlayerEpisodeDialogs(ui: PlayerUi) {
    val env = ui.env
    val request = env.args.request
    val settings = env.args.settings
    val episodes = env.args.episodes
    val watchedEpisodes = env.args.watchedEpisodes
    val episodeProgress = env.args.episodeProgress
    val episodeSwitch = env.args.episodeSwitch
    val onUserInteraction = env.args.onUserInteraction
    var showStillWatchingDialog by env.session.showStillWatchingDialog
    var stillWatchingSecondsLeft by env.session.stillWatchingSecondsLeft
    var showEpisodes by env.session.showEpisodes
    val palette = env.palette
    val exoPlayer = ui.exoPlayer

    if (showEpisodes) {
        PlayerEpisodePanel(episodes, request.episodeId, watchedEpisodes, episodeProgress,
            settings.hideUnreleasedContent, settings.hideEpisodeSpoilers, episodeSwitch,
            onDismiss = ui.controller::handleBackAction,
            onChoose = { ui.controller.switchEpisode(it.id, EpisodeReason.MANUAL) })
    }

    if (showStillWatchingDialog) {
        val keepWatchingFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { keepWatchingFocus.requestFocus() }
        }
        AlertDialog(
            onDismissRequest = {
                showStillWatchingDialog = false
                ui.controller.exitPlayer()
            },
            containerColor = palette.surfaceElevated,
            title = {
                Text(
                    text = qString(R.string.player_still_watching_title),
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!request.subtitle.isNullOrBlank()) {
                        Text(
                            text = request.subtitle,
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = qString(R.string.player_still_watching_body, stillWatchingSecondsLeft),
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 13.sp
                    )
                }
            },
            confirmButton = {
                PlayerPillButton(
                    label = qString(R.string.player_still_watching_keep),
                    isPrimary = true,
                    modifier = Modifier.focusRequester(keepWatchingFocus),
                    onClick = {
                        showStillWatchingDialog = false
                        onUserInteraction()
                        exoPlayer.playWhenReady = true
                        exoPlayer.play()
                    }
                )
            },
            dismissButton = {
                PlayerPillButton(
                    label = qString(R.string.player_still_watching_stop),
                    isPrimary = false,
                    onClick = {
                        showStillWatchingDialog = false
                        ui.controller.exitPlayer()
                    }
                )
            }
        )
    }
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun PlayerTrackDialogs(ui: PlayerUi) {
    val env = ui.env
    val settings = env.args.settings
    val onSaveSeriesAudio = env.args.onSaveSeriesAudio
    val onSaveSeriesSubtitle = env.args.onSaveSeriesSubtitle
    var controlsVisible by env.screen.controlsVisible
    var showAudioDialog by env.screen.showAudioDialog
    var showSubtitleDialog by env.screen.showSubtitleDialog
    var showSubtitleSyncBar by env.screen.showSubtitleSyncBar
    var dialogReturnFocus by env.screen.dialogReturnFocus
    var pendingDialogReturn by env.screen.pendingDialogReturn
    var trackPref by env.session.trackPref
    val context = env.context
    val isAr = env.isAr
    val exoPlayer = ui.exoPlayer

    if (showAudioDialog) {
        val trackLabelFormatter: (Int) -> String = { context.getString(R.string.player_track_numbered, it) }
        val options = remember(exoPlayer.currentTracks) {
            extractTrackOptions(exoPlayer.currentTracks, C.TRACK_TYPE_AUDIO, trackLabelFormatter)
        }
        TrackPickerDialog(
            title = if (isAr) "مسارات الصوت" else "Audio Tracks",
            options = options,
            onSelect = { opt ->
                val params = exoPlayer.trackSelectionParameters.buildUpon()
                if (opt.group != null) {
                    val fmt = opt.group.getTrackFormat(opt.trackIndex)
                    trackPref = trackPref.copy(audioLanguage = fmt.language, audioLabel = fmt.label)
                    onSaveSeriesAudio(fmt.language, fmt.label)
                    params.setOverrideForType(TrackSelectionOverride(opt.group.mediaTrackGroup, opt.trackIndex))
                    if (!fmt.language.isNullOrBlank()) {
                        params.setPreferredAudioLanguage(fmt.language)
                    }
                }
                exoPlayer.trackSelectionParameters = params.build()
                showAudioDialog = false
            },
            onDismiss = { showAudioDialog = false }
        )
    }

    if (showSubtitleDialog) {
        val options = remember(exoPlayer.currentTracks) {
            val tracks = SubtitleTrackNames.preferredFirst(
                extractTrackOptions(exoPlayer.currentTracks, C.TRACK_TYPE_TEXT) {
                    context.getString(R.string.player_track_numbered, it)
                },
                settings.subtitleLanguage.isoCode.ifBlank { trackPref.subtitleLanguage }
            ) { it.language }
            val names = SubtitleTrackNames.displayLabels(tracks.map { it.label to it.language })
            listOf(TrackOption(if (isAr) "إيقاف الترجمة (Off)" else "Off (Disable Subtitles)", null, -1, false)) +
                tracks.mapIndexed { index, track -> track.copy(label = names[index]) }
        }
        TrackPickerDialog(
            title = if (isAr) "الترجمة (Subtitles)" else "Subtitles",
            options = options,
            extraActionLabel = if (isAr) "تعديل توقيت الترجمة (Sync)" else "Adjust Subtitle Timing (Sync)",
            extraActionIcon = Icons.Default.Timer,
            onExtraAction = {
                pendingDialogReturn = false
                dialogReturnFocus = null
                showSubtitleDialog = false
                controlsVisible = false
                showSubtitleSyncBar = true
            },
            onSelect = { opt ->
                val params = exoPlayer.trackSelectionParameters.buildUpon()
                if (opt.group == null) {
                    trackPref = trackPref.copy(subtitlesDisabled = true, subtitleLanguage = null, subtitleLabel = null)
                    onSaveSeriesSubtitle(true, null, null)
                    params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                } else {
                    val fmt = opt.group.getTrackFormat(opt.trackIndex)
                    trackPref = trackPref.copy(
                        subtitlesDisabled = false,
                        subtitleLanguage = fmt.language,
                        subtitleLabel = fmt.label
                    )
                    onSaveSeriesSubtitle(false, fmt.language, fmt.label)
                    params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    params.setOverrideForType(TrackSelectionOverride(opt.group.mediaTrackGroup, opt.trackIndex))
                    if (!fmt.language.isNullOrBlank()) {
                        if (fmt.language == "ar") {
                            params.setPreferredTextLanguages("ar", "ara", "arb")
                        } else {
                            params.setPreferredTextLanguage(fmt.language!!)
                        }
                    }
                }
                exoPlayer.trackSelectionParameters = params.build()
                showSubtitleDialog = false
            },
            onDismiss = { showSubtitleDialog = false }
        )
    }
}

@OptIn(UnstableApi::class)
@NonRestartableComposable
@Composable
private fun PlayerSessionDialogs(ui: PlayerUi) {
    val env = ui.env
    val settings = env.args.settings
    val watchTogetherProfileIds = env.args.watchTogetherProfileIds
    val onToggleWatchTogetherProfile = env.args.onToggleWatchTogetherProfile
    var showSpeedDialog by env.screen.showSpeedDialog
    var showWatchTogetherDialog by env.screen.showWatchTogetherDialog
    val accent = env.accent
    val palette = env.palette
    val isAr = env.isAr
    var playbackSpeed by env.playbackSpeedState
    val exoPlayer = ui.exoPlayer

    if (showWatchTogetherDialog && settings.profiles.size > 1) {
        AlertDialog(
            onDismissRequest = { showWatchTogetherDialog = false },
            containerColor = palette.surfaceElevated,
            title = {
                Text(
                    text = qString(R.string.player_watch_together_title),
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = qString(R.string.player_watch_together_desc),
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 12.sp
                    )
                    settings.profiles.forEach { profile ->
                        val isActive = profile.id == settings.activeProfileId
                        val isSelected = isActive || profile.id in watchTogetherProfileIds
                        var focused by remember { mutableStateOf(false) }
                        Surface(
                            color = when {
                                focused -> accent.copy(alpha = 0.25f)
                                isSelected -> accent.copy(alpha = 0.14f)
                                else -> Color.White.copy(alpha = 0.05f)
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                if (focused) 2.dp else 1.dp,
                                when {
                                    focused -> Color.White
                                    isSelected -> accent.copy(alpha = 0.7f)
                                    else -> Color.White.copy(alpha = 0.12f)
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .tvClickable(
                                    onFocusChangedState = { focused = it },
                                    onClick = {
                                        if (!isActive) onToggleWatchTogetherProfile(profile.id)
                                    }
                                )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = profile.name,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isActive) {
                                    Text(
                                        text = qString(R.string.player_watch_together_active_badge),
                                        color = accent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                } else if (isSelected) {
                                    Icon(Icons.Default.Check, null, tint = accent, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                PlayerPillButton(
                    label = if (isAr) "تم" else "Done",
                    isPrimary = true,
                    onClick = { showWatchTogetherDialog = false }
                )
            }
        )
    }

    if (showSpeedDialog) {
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            containerColor = palette.surfaceElevated,
            title = { Text(if (isAr) "سرعة التشغيل" else "Playback Speed", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    speeds.forEach { spd ->
                        val active = spd == playbackSpeed
                        var focused by remember { mutableStateOf(false) }
                        Surface(
                            color = if (focused) palette.accent else if (active) palette.accent.copy(alpha = 0.25f) else palette.surface,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(if (focused) 2.dp else 1.dp, if (focused) palette.focusRing else palette.border),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .tvClickable(
                                    onFocusChangedState = { focused = it },
                                    onClick = {
                                        playbackSpeed = spd
                                        exoPlayer.playbackParameters = PlaybackParameters(spd)
                                        showSpeedDialog = false
                                    }
                                )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${spd}x",
                                    color = if (focused) palette.onAccent else Color.White,
                                    fontWeight = if (active || focused) FontWeight.Bold else FontWeight.Normal
                                )
                                if (active) {
                                    Icon(Icons.Default.Check, null, tint = if (focused) palette.onAccent else LumaCyan, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                PlayerPillButton(label = if (isAr) "إغلاق" else "Close", isPrimary = false, onClick = { showSpeedDialog = false })
            }
        )
    }
}

@Composable
private fun PlayerCircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    size: Dp,
    iconSize: Dp,
    isPrimary: Boolean = false,
    primaryColorOverride: Color? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalQuernPalette.current
    var focused by remember { mutableStateOf(false) }
    val primaryBg = primaryColorOverride ?: palette.accent
    val bg = when {
        focused -> primaryBg
        isPrimary -> primaryBg
        else -> Color.White.copy(alpha = 0.14f)
    }
    val tint = if (primaryColorOverride != null) Color.White else if (focused || isPrimary) palette.onAccent else Color.White

    Surface(
        color = bg,
        shape = CircleShape,
        border = BorderStroke(
            width = if (focused) 2.5.dp else 1.dp,
            color = if (focused) Color.White else Color.Transparent
        ),
        modifier = modifier.compactTouchTarget()
            .size(size)
            .clip(CircleShape)
            .tvClickable(
                onFocusChangedState = { focused = it },
                onClick = onClick
            )
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(iconSize))
        }
    }
}

@Composable
private fun PlayerMinimalIconButton(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    val palette = LocalQuernPalette.current
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> palette.accent
        highlighted -> palette.accent.copy(alpha = 0.28f)
        else -> Color.White.copy(alpha = 0.08f)
    }
    val iconTint = when {
        focused -> palette.onAccent
        else -> Color.White
    }

    Surface(
        color = bg,
        shape = CircleShape,
        border = BorderStroke(
            width = if (focused) 2.dp else 1.dp,
            color = if (focused) Color.White else Color.White.copy(alpha = 0.14f)
        ),
        modifier = modifier.compactTouchTarget()
            .size(40.dp)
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
                tint = iconTint,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun PlayerPillButton(
    label: String,
    isPrimary: Boolean,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    val palette = LocalQuernPalette.current
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> palette.accent
        isPrimary -> Color.White
        else -> Color.White.copy(alpha = 0.14f)
    }
    val fg = when {
        focused -> palette.onAccent
        isPrimary -> Color.Black
        else -> Color.White
    }

    Surface(
        color = bg,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(
            width = if (focused) 2.5.dp else 1.dp,
            color = if (focused) palette.focusRing else Color.White.copy(alpha = 0.22f)
        ),
        modifier = modifier.compactTouchTarget()
            .clip(RoundedCornerShape(999.dp))
            .tvClickable(
                onFocusChangedState = { focused = it },
                onClick = onClick
            )
    ) {
        if (icon != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = label,
                    color = fg,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(
                    text = label,
                    color = fg,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun TrackPickerDialog(
    title: String,
    options: List<TrackOption>,
    extraActionLabel: String? = null,
    extraActionIcon: ImageVector? = null,
    onExtraAction: (() -> Unit)? = null,
    onSelect: (TrackOption) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalQuernPalette.current
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated,
        title = { Text(title, color = Color.White, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (extraActionLabel != null && onExtraAction != null) {
                    PlayerPillButton(
                        label = extraActionLabel,
                        modifier = if (options.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier,
                        isPrimary = true,
                        icon = extraActionIcon,
                        onClick = onExtraAction
                    )
                }
                if (options.isEmpty()) {
                    Text(qString(R.string.playback_no_tracks), color = Color(0xFF94A3B8))
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.height(260.dp)
                    ) {
                        items(options) { opt ->
                            val isFirst = opt == options.firstOrNull()
                            var focused by remember { mutableStateOf(false) }
                            Surface(
                                color = if (focused) palette.accent else if (opt.selected) palette.accent.copy(alpha = 0.25f) else palette.surface,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    width = if (focused) 2.dp else 1.dp,
                                    color = if (focused) palette.focusRing else palette.border
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (isFirst) Modifier.focusRequester(firstFocus) else Modifier)
                                    .clip(RoundedCornerShape(10.dp))
                                    .tvClickable(
                                        onFocusChangedState = { focused = it },
                                        onClick = { onSelect(opt) }
                                    )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = opt.label,
                                        color = if (focused) palette.onAccent else Color.White,
                                        fontWeight = if (opt.selected || focused) FontWeight.Bold else FontWeight.Normal,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (opt.selected) {
                                        Icon(
                                            Icons.Default.Check,
                                            null,
                                            tint = if (focused) palette.onAccent else LumaCyan,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            PlayerPillButton(label = qString(R.string.playback_close_tracks), isPrimary = false, onClick = onDismiss,
                modifier = if (options.isEmpty() && onExtraAction == null) Modifier.focusRequester(firstFocus) else Modifier)
        }
    )
}

private val COMPACT_SIZE_REGEX =
    Regex("""\b\d+(?:\.\d+)?\s*(?:TiB|GiB|MiB|TB|GB|MB)\b""", RegexOption.IGNORE_CASE)

private fun extractCompactSourceFileName(src: StreamSource): String {
    val firstLine = src.subtitle
        ?.lineSequence()
        ?.map { it.trim() }
        ?.firstOrNull { it.isNotEmpty() }
    return firstLine ?: src.title.ifBlank { src.providerName }
}

private fun extractCompactSourceSize(src: StreamSource): String? {
    val bytes = src.sizeBytes
    if (bytes != null && bytes > 0L) {
        val gb = 1024.0 * 1024.0 * 1024.0
        val mb = 1024.0 * 1024.0
        return if (bytes >= gb) {
            String.format(Locale.US, "%.1f GB", bytes / gb)
        } else {
            String.format(Locale.US, "%.0f MB", (bytes / mb).coerceAtLeast(1.0))
        }
    }
    val match = src.subtitle?.let { COMPACT_SIZE_REGEX.find(it) }
        ?: COMPACT_SIZE_REGEX.find(src.title)
    return match?.value?.replace(Regex("""\s+"""), " ")?.trim()
}

@Composable
private fun SwitchSourceDialog(
    sources: List<StreamSource>,
    activeStream: StreamSource,
    failedSourceIds: Set<String>,
    resolvingSourceId: String?,
    notice: String?,
    onSelectSource: (StreamSource) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalQuernPalette.current
    val initialFocusIndex = remember(sources, activeStream.id, activeStream.url) {
        sources.indexOfFirst { src ->
            src.id == activeStream.id || (!src.url.isNullOrBlank() && src.url == activeStream.url)
        }.coerceAtLeast(0)
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialFocusIndex)
    val targetFocus = remember { FocusRequester() }
    val playingLabel = qString(R.string.player_source_playing)
    val failedLabel = qString(R.string.player_source_failed)

    LaunchedEffect(initialFocusIndex, sources.size) {
        if (sources.isNotEmpty()) {
            runCatching { listState.scrollToItem(initialFocusIndex) }
            withFrameNanos { }
            runCatching { targetFocus.requestFocus() }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated,
        title = {
            Text(
                text = qString(R.string.player_switch_source_title),
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!notice.isNullOrBlank()) {
                    Surface(
                        color = LumaRed.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, LumaRed.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = notice,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
                LazyColumn(
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                ) {
                    itemsIndexed(sources, key = { idx, src -> "${idx}_${src.id}" }) { idx, src ->
                        val isPlayingCurrent = src.id == activeStream.id ||
                            (!src.url.isNullOrBlank() && src.url == activeStream.url)
                        val isFailed = src.id in failedSourceIds
                        val isResolving = resolvingSourceId == src.id
                        var focused by remember { mutableStateOf(false) }

                        val fileNameLine = remember(src.id, src.subtitle, src.title, src.providerName) {
                            extractCompactSourceFileName(src)
                        }
                        val metaLine = remember(src.id, src.sizeBytes, src.subtitle, src.title, src.providerName, src.qualityBadges) {
                            listOfNotNull(
                                extractCompactSourceSize(src),
                                src.providerName.takeIf { it.isNotBlank() },
                                src.qualityBadges.take(4).joinToString(" • ").takeIf { it.isNotBlank() }
                            ).joinToString(" • ")
                        }

                        Surface(
                            color = when {
                                focused -> palette.accent
                                isPlayingCurrent -> palette.accent.copy(alpha = 0.25f)
                                else -> palette.surface
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                width = if (focused) 2.dp else 1.dp,
                                color = if (focused) palette.focusRing else palette.border
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (idx == initialFocusIndex) Modifier.focusRequester(targetFocus) else Modifier)
                                .clip(RoundedCornerShape(10.dp))
                                .tvClickable(
                                    onFocusChangedState = { focused = it },
                                    onClick = { onSelectSource(src) }
                                )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = fileNameLine,
                                        color = if (focused) palette.onAccent else Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = if (isPlayingCurrent || focused) FontWeight.Bold else FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (metaLine.isNotBlank()) {
                                        Text(
                                            text = metaLine,
                                            color = if (focused) palette.onAccent.copy(alpha = 0.85f) else Color(0xFF94A3B8),
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                when {
                                    isResolving -> {
                                        CircularProgressIndicator(
                                            color = if (focused) palette.onAccent else palette.focusRing,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    isPlayingCurrent -> {
                                        Text(
                                            text = playingLabel,
                                            color = if (focused) palette.onAccent else LumaGreen,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    isFailed -> {
                                        Text(
                                            text = failedLabel,
                                            color = if (focused) palette.onAccent else LumaRed,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            PlayerPillButton(
                label = qString(R.string.common_close),
                isPrimary = false,
                onClick = onDismiss
            )
        }
    )
}

@OptIn(UnstableApi::class)
private fun findMatchingTrack(
    tracks: Tracks,
    trackType: Int,
    preferredLabel: String?,
    preferredLanguage: String?
): Pair<Tracks.Group, Int>? {
    var fallbackByLabel: Pair<Tracks.Group, Int>? = null
    var fallbackByLanguage: Pair<Tracks.Group, Int>? = null
    val wantLabel = preferredLabel?.trim().orEmpty()
    val wantLang = preferredLanguage?.trim().orEmpty()

    for (group in tracks.groups) {
        if (group.type != trackType) continue
        for (i in 0 until group.length) {
            if (!group.isTrackSupported(i)) continue
            val fmt = group.getTrackFormat(i)
            val labelMatches = wantLabel.isNotBlank() && fmt.label?.trim().equals(wantLabel, ignoreCase = true)
            val langMatches = wantLang.isNotBlank() && (
                fmt.language?.trim().equals(wantLang, ignoreCase = true) ||
                    (wantLang.equals("ar", true) && fmt.language?.trim()?.lowercase() in setOf("ar", "ara", "arb"))
                )
            if (labelMatches && langMatches) return group to i
            if (labelMatches && fallbackByLabel == null) fallbackByLabel = group to i
            if (langMatches && fallbackByLanguage == null) fallbackByLanguage = group to i
        }
    }
    return fallbackByLabel ?: fallbackByLanguage
}

@OptIn(UnstableApi::class)
private fun extractTrackOptions(
    tracks: Tracks,
    trackType: Int,
    trackLabelFormatter: (Int) -> String = { "Track $it" }
): List<TrackOption> {
    val result = mutableListOf<TrackOption>()
    for (group in tracks.groups) {
        if (group.type != trackType) continue
        for (i in 0 until group.length) {
            val format = group.getTrackFormat(i)
            val label = buildString {
                append(format.label ?: format.language?.uppercase() ?: trackLabelFormatter(result.size + 1))
                if (format.channelCount > 0) append(" (${format.channelCount}ch)")
            }
            result += TrackOption(
                label = label,
                group = group,
                trackIndex = i,
                selected = group.isTrackSelected(i),
                language = format.language
            )
        }
    }
    return result
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

/**
 * Cinematic first-load title card (sharp backdrop + static scrim + title logo + pulsing status line)
 * and lighter Quern brand overlay for mid-playback re-buffering or source switching.
 */
@Composable
private fun QuernPlayerLoadingOverlay(
    title: String,
    backdropUrl: String?,
    logoUrl: String?,
    showFullBackdrop: Boolean,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val infinite = rememberInfiniteTransition(label = "quernPlayerLoader")

    val pulseAlphaState = infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "statusPulse"
    )

    if (showFullBackdrop) {
        val backdropReq = remember(backdropUrl) {
            if (backdropUrl.isNullOrBlank()) null else {
                ImageRequest.Builder(context)
                    .data(backdropUrl)
                    .size(1280, 720)
                    .memoryCachePolicy(coil.request.CachePolicy.ENABLED)
                    .crossfade(false)
                    .build()
            }
        }
        val cleanLogoUrl = logoUrl?.trim()?.takeIf { it.isNotEmpty() }
        val logoReq = remember(cleanLogoUrl) {
            if (cleanLogoUrl == null) null else {
                ImageRequest.Builder(context)
                    .data(cleanLogoUrl)
                    .size(900, 400)
                    .memoryCachePolicy(coil.request.CachePolicy.ENABLED)
                    .crossfade(false)
                    .build()
            }
        }
        var logoLoaded by remember(cleanLogoUrl) { mutableStateOf(false) }
        var logoFailed by remember(cleanLogoUrl) { mutableStateOf(false) }
        val logoFadeAlpha by animateFloatAsState(
            targetValue = if (logoLoaded) 1f else 0f,
            animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
            label = "titleLogoFadeIn"
        )

        BoxWithConstraints(
            modifier = modifier.background(Color.Black)
        ) {
            val logoMaxWidth = maxWidth * 0.46f
            val logoMaxHeight = maxHeight * 0.26f

            if (backdropReq != null) {
                AsyncImage(
                    model = backdropReq,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Single cached vertical scrim draw (no per-frame gradient allocation, no blur)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val scrimBrush = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Black.copy(alpha = 0.35f),
                                0.5f to Color.Black.copy(alpha = 0.45f),
                                1.0f to Color.Black.copy(alpha = 0.75f)
                            )
                        )
                        onDrawBehind {
                            drawRect(brush = scrimBrush)
                        }
                    }
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 42.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.weight(0.42f))

                Box(
                    modifier = Modifier.sizeIn(maxWidth = logoMaxWidth, maxHeight = logoMaxHeight),
                    contentAlignment = Alignment.Center
                ) {
                    if (logoReq != null && !logoFailed) {
                        AsyncImage(
                            model = logoReq,
                            contentDescription = title,
                            contentScale = ContentScale.Fit,
                            onSuccess = { logoLoaded = true },
                            onError = { logoFailed = true },
                            modifier = Modifier
                                .sizeIn(maxWidth = logoMaxWidth, maxHeight = logoMaxHeight)
                                .graphicsLayer { alpha = logoFadeAlpha }
                        )
                    } else {
                        Text(
                            text = bidiIsolate(title),
                            color = Color.White,
                            fontSize = 42.sp,
                            lineHeight = 48.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.height(28.dp))

                Text(
                    text = subtitle,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.graphicsLayer { alpha = pulseAlphaState.value * 0.80f }
                )

                Spacer(Modifier.weight(0.58f))
            }
        }
        return
    }

    // Lighter overlay for re-buffering and source switching (unchanged)
    val logoScaleState = infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "logoPulse"
    )

    Box(
        modifier = modifier.background(Color.Black.copy(alpha = 0.45f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 42.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        val s = logoScaleState.value
                        scaleX = s
                        scaleY = s
                    }
            ) {
                QuernBrandMark(size = 42.dp)
            }

            Text(
                text = subtitle,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.4.sp,
                modifier = Modifier.graphicsLayer { alpha = pulseAlphaState.value * 0.88f }
            )
        }
    }
}

/**
 * Lifts a skip pill or next-episode card above the measured control bar with a 12 dp gap while
 * the bar is visible, using a single 180 ms tween read in the placement phase (zero full-screen
 * recomposition during the animation, while keeping DPAD layout focus bounds accurate).
 */
@Composable
private fun Modifier.skipOverlayBottomLift(
    controlsVisible: Boolean,
    controlBarHeightPx: Int
): Modifier {
    val density = LocalDensity.current
    val baseBottomPx = with(density) { 32.dp.roundToPx() }
    val gapPx = with(density) { 12.dp.roundToPx() }
    val targetExtraLiftPx = PlayerBackPolicy.computeSkipOverlayExtraLiftPx(
        controlsVisible = controlsVisible,
        controlBarHeightPx = controlBarHeightPx,
        baseBottomPx = baseBottomPx,
        gapPx = gapPx
    )
    val animatedLiftState = animateIntAsState(
        targetValue = targetExtraLiftPx,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "skipOverlayBottomLift"
    )
    return this.offset { IntOffset(0, -animatedLiftState.value) }
}

@Composable
private fun PlayerSkipProgressBar(
    clock: PlayerClockState,
    startMs: Long?,
    endMs: Long?,
    height: Dp,
    trackColor: Color,
    fillColor: Color
) {
    val progress = if (startMs != null && endMs != null) {
        ((clock.positionMs - startMs).toFloat() /
            (endMs - startMs).coerceAtLeast(1L).toFloat())
            .coerceIn(0.06f, 1f)
    } else {
        0f
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .background(trackColor)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress)
                .height(height)
                .background(fillColor)
        )
    }
}

@Composable
private fun PlayerPauseClockText(
    clock: PlayerClockState,
    isAr: Boolean
) {
    val posMs = clock.positionMs
    val durMs = clock.durationMs
    val pauseClock = remember(posMs / 30_000L, durMs, isAr) {
        if (durMs > 0L) {
            DiscoveryAndLanguageHelper.formatPauseClock(
                positionMs = posMs,
                durationMs = durMs,
                isArabic = isAr
            )
        } else null
    }
    pauseClock?.let { (rem, end) ->
        Text(
            text = "$rem  ·  $end",
            color = Color.White.copy(alpha = 0.78f),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun PlayerTimeLabel(clock: PlayerClockState) {
    Text(
        text = "${formatDuration(clock.positionMs)} / ${formatDuration(clock.durationMs)}",
        color = PlayerEpisodeLabelTint,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1
    )
}

@Composable
private fun PlayerSegmentLabel(
    clock: PlayerClockState,
    effectiveSegments: DetectedSkipSegments,
    effectiveChapters: List<MediaChapter>
) {
    val posMs = clock.positionMs
    val activeSegmentDisplay = remember(posMs, effectiveSegments, effectiveChapters) {
        SkipSegmentPolicy.resolveChapterOrSegmentDisplay(posMs, effectiveSegments, effectiveChapters)
    }
    if (activeSegmentDisplay != null) {
        val segmentLabelText = activeSegmentDisplay.customChapterName ?: when (activeSegmentDisplay.label) {
            SkipSegmentPolicy.PlayerSegmentLabel.RECAP -> qString(R.string.player_segment_recap)
            SkipSegmentPolicy.PlayerSegmentLabel.INTRO -> qString(R.string.player_segment_intro)
            SkipSegmentPolicy.PlayerSegmentLabel.CREDITS -> qString(R.string.player_segment_credits)
            SkipSegmentPolicy.PlayerSegmentLabel.MAIN -> qString(R.string.player_segment_main)
            null -> ""
        }
        if (segmentLabelText.isNotEmpty()) {
            Text(
                text = segmentLabelText,
                color = PlayerEpisodeLabelTint,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Floating seek preview card (optional thumbnail + time + chapter label) positioned above the
 * preview marker as an overlay, taking zero layout space inside the bottom control column.
 */
@Composable
private fun PlayerSeekPreviewOverlay(
    clock: PlayerClockState,
    seekPreview: SeekPreviewState,
    previewThumbnail: Bitmap?,
    isThumbnailStale: Boolean,
    imagesPossible: Boolean,
    effectiveSegments: DetectedSkipSegments,
    effectiveChapters: List<MediaChapter>,
    seekBarWidthPx: Int,
    controlBarHeightPx: Int,
    modifier: Modifier = Modifier
) {
    val durMs = clock.durationMs
    if (!seekPreview.active || !SeekPreviewPolicy.canUsePreview(durMs)) return
    val safeDuration = durMs.coerceAtLeast(1L)
    val density = LocalDensity.current
    val previewFraction = (seekPreview.previewPositionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    val previewDisplay = remember(seekPreview.previewPositionMs, effectiveSegments, effectiveChapters) {
        SkipSegmentPolicy.resolveChapterOrSegmentDisplay(
            seekPreview.previewPositionMs,
            effectiveSegments,
            effectiveChapters
        )
    }
    val previewChapterLabel = previewDisplay?.customChapterName ?: when (previewDisplay?.label) {
        SkipSegmentPolicy.PlayerSegmentLabel.RECAP -> qString(R.string.player_segment_recap)
        SkipSegmentPolicy.PlayerSegmentLabel.INTRO -> qString(R.string.player_segment_intro)
        SkipSegmentPolicy.PlayerSegmentLabel.CREDITS -> qString(R.string.player_segment_credits)
        SkipSegmentPolicy.PlayerSegmentLabel.MAIN -> qString(R.string.player_segment_main)
        null -> null
    }
    // Keep width stable while images are enabled so arriving pictures never shift the box horizontally.
    val cardWidth = if (previewThumbnail != null || imagesPossible) 188.dp else 132.dp
    val cardWidthPx = with(density) { cardWidth.roundToPx() }
    val bottomLiftPx = (controlBarHeightPx - with(density) { 10.dp.roundToPx() }).coerceAtLeast(0)
    // Modifier.offset mirrors positive X automatically in RTL (Start -> End), matching Canvas xFor().
    val rawXPx = (seekBarWidthPx * previewFraction).toInt() - cardWidthPx / 2
    val maxXPx = (seekBarWidthPx - cardWidthPx).coerceAtLeast(0)
    val clampedXPx = rawXPx.coerceIn(0, maxXPx)

    Surface(
        color = Color(0xEB0A0E16),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.28f)),
        modifier = modifier
            .offset { IntOffset(clampedXPx, -bottomLiftPx) }
            .width(cardWidth)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(6.dp)
        ) {
            if (imagesPossible || previewThumbnail != null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(98.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (previewThumbnail != null) Color.Black else Color(0xFF0E131D))
                ) {
                    if (previewThumbnail != null) {
                        Image(
                            bitmap = previewThumbnail.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = if (isThumbnailStale) 0.55f else 1f }
                        )
                    }
                }
                Spacer(Modifier.height(5.dp))
            }
            Text(
                text = formatDuration(seekPreview.previewPositionMs),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            if (!previewChapterLabel.isNullOrBlank()) {
                Text(
                    text = previewChapterLabel,
                    color = PlayerEpisodeLabelTint,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PlayerSeekBar(
    clock: PlayerClockState,
    exoPlayer: ExoPlayer,
    seekBarFocusRequester: FocusRequester,
    seekStepMs: Long,
    seekPreview: SeekPreviewState,
    effectiveSegments: DetectedSkipSegments,
    effectiveChapters: List<MediaChapter>,
    modifier: Modifier = Modifier,
    onBarWidthChanged: (Int) -> Unit = {},
    onSeekPreviewChanged: (SeekPreviewState) -> Unit,
    onCommitSeek: (Long) -> Unit,
    onSeekToast: (String) -> Unit,
    onTopRowUp: () -> Boolean,
) {
    val posMs = clock.positionMs
    val durMs = clock.durationMs
    val safeDuration = durMs.coerceAtLeast(1L)
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val isCompactSeekBar = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    val seekBarHeight = if (isCompactSeekBar) 48.dp else 22.dp
    val segmentMarkerFractions = remember(durMs, effectiveSegments, effectiveChapters) {
        SkipSegmentPolicy.computeSegmentMarkerFractions(durMs, effectiveSegments, effectiveChapters)
    }
    var seekBarFocused by remember { mutableStateOf(false) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(seekBarHeight)
            .onSizeChanged { onBarWidthChanged(it.width) }
            .focusRequester(seekBarFocusRequester)
            .onFocusChanged { seekBarFocused = it.isFocused }
            .onKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                val native = ev.nativeKeyEvent
                when (native.keyCode) {
                    KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_LEFT -> {
                        val dir = SeekPreviewPolicy.resolveDirection(
                            isRightKey = native.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT,
                            isRtl = isRtl
                        )
                        val step = SeekPreviewPolicy.computeStepMs(seekStepMs, native.repeatCount)
                        if (SeekPreviewPolicy.canUsePreview(durMs)) {
                            onSeekPreviewChanged(
                                SeekPreviewPolicy.enterOrMove(
                                    state = seekPreview,
                                    currentPositionMs = exoPlayer.currentPosition,
                                    durationMs = durMs,
                                    deltaMs = dir * step,
                                    nowMs = SystemClock.elapsedRealtime()
                                )
                            )
                        } else {
                            val target = (exoPlayer.currentPosition + dir * step).coerceAtLeast(0L)
                            exoPlayer.seekTo(target)
                            clock.positionMs = target
                            onSeekToast(if (dir > 0) "+${step / 1000}s" else "-${step / 1000}s")
                        }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> onTopRowUp()
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (seekPreview.active) {
                            val committed = SeekPreviewPolicy.commit(seekPreview)
                            committed.seekTargetMs?.let { onCommitSeek(it) }
                        } else {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        }
                        true
                    }
                    else -> false
                }
            }
            .focusable()
    ) {
        val progressFraction = (posMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
        val bufferedFraction = (exoPlayer.bufferedPosition.coerceAtLeast(0L).toFloat() / safeDuration.toFloat())
            .coerceIn(0f, 1f)
        val originFraction = (seekPreview.originPositionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
        val previewFraction = (seekPreview.previewPositionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
        ) {
            val cy = size.height / 2f
            val trackHeightPx = (if (seekBarFocused) 7.dp else 5.dp).toPx()
            val thumbRadiusPx = (if (seekBarFocused) 8.dp else 6.dp).toPx()
            val startPadPx = thumbRadiusPx
            val endPadPx = size.width - thumbRadiusPx
            val usableWidth = (endPadPx - startPadPx).coerceAtLeast(1f)
            val trackStartX = if (isRtl) endPadPx else startPadPx
            fun xFor(fraction: Float): Float = if (isRtl) {
                endPadPx - usableWidth * fraction
            } else {
                startPadPx + usableWidth * fraction
            }
            val bufferedX = xFor(bufferedFraction)
            val liveX = xFor(progressFraction)

            drawLine(
                color = Color.White.copy(alpha = 0.20f),
                start = Offset(startPadPx, cy),
                end = Offset(endPadPx, cy),
                strokeWidth = trackHeightPx,
                cap = StrokeCap.Round
            )

            if (bufferedFraction > 0f) {
                drawLine(
                    color = Color.White.copy(alpha = 0.34f),
                    start = Offset(trackStartX, cy),
                    end = Offset(bufferedX, cy),
                    strokeWidth = trackHeightPx,
                    cap = StrokeCap.Round
                )
            }

            if (progressFraction > 0f) {
                val gradientBrush = Brush.horizontalGradient(
                    colors = listOf(PlayerTimelinePlayedStart, PlayerTimelinePlayedEnd),
                    startX = trackStartX,
                    endX = liveX
                )
                drawLine(
                    brush = gradientBrush,
                    start = Offset(trackStartX, cy),
                    end = Offset(liveX, cy),
                    strokeWidth = trackHeightPx,
                    cap = StrokeCap.Round
                )
            }

            if (segmentMarkerFractions.isNotEmpty()) {
                val tickWidthPx = 2.dp.toPx()
                val halfTrackPx = trackHeightPx / 2f
                for (fraction in segmentMarkerFractions) {
                    val markerX = xFor(fraction)
                    drawLine(
                        color = Color.Black.copy(alpha = 0.85f),
                        start = Offset(markerX, cy - halfTrackPx),
                        end = Offset(markerX, cy + halfTrackPx),
                        strokeWidth = tickWidthPx,
                        cap = StrokeCap.Butt
                    )
                }
            }

            if (seekPreview.active && SeekPreviewPolicy.canUsePreview(durMs)) {
                // Fixed tick at the original position where BACK returns
                val originX = xFor(originFraction)
                drawLine(
                    color = Color.White.copy(alpha = 0.90f),
                    start = Offset(originX, cy - 8.dp.toPx()),
                    end = Offset(originX, cy + 8.dp.toPx()),
                    strokeWidth = 2.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
                // Preview scrub marker
                val previewX = xFor(previewFraction)
                drawCircle(
                    color = PlayerTimelinePlayedEnd.copy(alpha = 0.42f),
                    radius = thumbRadiusPx + 5.dp.toPx(),
                    center = Offset(previewX, cy)
                )
                drawCircle(
                    color = Color.White,
                    radius = thumbRadiusPx,
                    center = Offset(previewX, cy)
                )
            } else {
                drawCircle(
                    color = Color.White.copy(alpha = if (seekBarFocused) 0.36f else 0.24f),
                    radius = thumbRadiusPx + (if (seekBarFocused) 4.dp else 2.5.dp).toPx(),
                    center = Offset(liveX, cy)
                )
                drawCircle(
                    color = Color.White,
                    radius = thumbRadiusPx,
                    center = Offset(liveX, cy)
                )
            }
        }
        Slider(
            value = if (seekPreview.active && SeekPreviewPolicy.canUsePreview(durMs)) previewFraction else progressFraction,
            onValueChange = { fraction ->
                val target = (fraction * safeDuration).toLong()
                if (SeekPreviewPolicy.canUsePreview(durMs)) {
                    onSeekPreviewChanged(
                        SeekPreviewPolicy.onTouchDrag(
                            state = seekPreview,
                            currentPositionMs = exoPlayer.currentPosition,
                            targetPositionMs = target,
                            durationMs = durMs,
                            nowMs = SystemClock.elapsedRealtime()
                        )
                    )
                } else {
                    clock.positionMs = target
                    exoPlayer.seekTo(target)
                }
            },
            onValueChangeFinished = {
                if (seekPreview.active) {
                    val released = SeekPreviewPolicy.onTouchRelease(seekPreview)
                    if (released.seekTargetMs != null) {
                        onCommitSeek(released.seekTargetMs)
                    } else {
                        onSeekPreviewChanged(released.nextState)
                    }
                }
            },
            colors = SliderDefaults.colors(
                thumbColor = Color.Transparent,
                activeTrackColor = Color.Transparent,
                inactiveTrackColor = Color.Transparent,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(seekBarHeight)
                .focusProperties { canFocus = false }
        )
    }
}
