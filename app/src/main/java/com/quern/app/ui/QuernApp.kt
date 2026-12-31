@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.quern.app.ui

import com.quern.app.ui.components.rememberSoundInteractions
import androidx.compose.foundation.LocalIndication
import com.quern.app.domain.model.CollectionFolder
import com.quern.app.ui.screens.CollectionsUi
import com.quern.app.ui.screens.LocalCollections
import com.quern.app.ui.screens.LocalPlugins
import com.quern.app.ui.screens.PluginsUi
import com.quern.app.ui.screens.clearProfilePin
import com.quern.app.ui.screens.addAndActivateProfile
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import com.quern.app.data.OutTodayPolicy
import com.quern.app.data.WatchedPolicy
import com.quern.app.data.update.UpdateDownloadState
import com.quern.app.ui.components.GemIcon
import com.quern.app.ui.components.vector
import com.quern.app.ui.components.UpdateFlowDialog
import com.quern.app.ui.screens.SettingsNavigationPolicy
import com.quern.app.data.metadata.IntroDbClient
import com.quern.app.data.metadata.MkvChapterReader
import com.quern.app.player.SkipSegmentPolicy
import com.quern.app.data.stability.SafeModeController
import com.quern.app.data.sync.PendingDeviceLink
import com.quern.app.domain.model.AppThemePreset
import com.quern.app.domain.model.ContinueWatchingAction
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.WatchProgress
import com.quern.app.player.QuernPlayerScreen
import com.quern.app.player.SeriesPlaybackPolicy
import com.quern.app.ui.components.AmbientBlurredBackdrop
import com.quern.app.ui.components.ContentFocusMemory
import com.quern.app.ui.components.DeviceLinkApproveDialog
import com.quern.app.ui.components.DiagnosticReportDialog
import com.quern.app.ui.components.HomeAmbientBackdropState
import com.quern.app.ui.components.SafeFocusRequester
import com.quern.app.ui.components.CardActionMenuDialog
import com.quern.app.ui.components.CardActionMenuPolicy
import com.quern.app.ui.components.CardActionTarget
import com.quern.app.ui.components.CardMenuAction
import com.quern.app.ui.components.ContinueWatchingRemovalFocusTarget
import com.quern.app.ui.components.LocalContentFocusMemory
import com.quern.app.ui.components.LocalHomeAmbientBackdrop
import com.quern.app.ui.components.CompanionApprovalDialog
import com.quern.app.ui.components.QuernAlertDialog
import com.quern.app.ui.components.LocalAppIconOption
import com.quern.app.ui.components.QuernBrandMark
import com.quern.app.ui.components.WhatsNewDialog
import com.quern.app.ui.components.currentQuernLayout
import com.quern.app.ui.components.parseReleaseEntries
import com.quern.app.ui.components.isTvHardware
import com.quern.app.ui.components.LocalShowRatingBadges
import com.quern.app.ui.components.LocalQuernLayout
import com.quern.app.ui.components.QuernLayoutClass
import com.quern.app.ui.components.tvClickable
import com.quern.app.ui.screens.DetailScreen
import com.quern.app.ui.screens.DiscoverScreen
import com.quern.app.ui.screens.HomeScreen
import com.quern.app.ui.screens.LibraryScreen
import com.quern.app.ui.screens.SearchScreen
import com.quern.app.ui.screens.SettingsGroup
import com.quern.app.ui.screens.SettingsSubPage
import com.quern.app.ui.screens.AccountUi
import com.quern.app.ui.screens.TvDeviceLinkQrPanel
import com.quern.app.ui.screens.HomeEmptyTvQr
import com.quern.app.ui.components.QuernCompanionSignInCard
import com.quern.app.ui.screens.SettingsScreen
import com.quern.app.ui.screens.ProfileLaunchGatePolicy
import com.quern.app.ui.screens.ProfilePickerScreen
import com.quern.app.ui.screens.SingleProfileLaunchPinGate
import com.quern.app.ui.components.ProfileAvatarCircle
import com.quern.app.ui.components.ProfileBackgroundLayer
import com.quern.app.ui.components.hasCustomBackground
import com.quern.app.domain.model.AppLanguage
import com.quern.app.domain.model.UserProfile
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import com.quern.app.R
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LocalQuernResources
import com.quern.app.ui.theme.LocalQuernStrings
import com.quern.app.ui.theme.LumaGreen
import com.quern.app.ui.theme.LumaTextPrimary
import com.quern.app.ui.theme.LumaTextSecondary
import com.quern.app.ui.theme.QuernTheme
import com.quern.app.ui.theme.glossySheen
import com.quern.app.ui.theme.qString
import okhttp3.OkHttpClient

/**
 * Clean 5-tab primary navigation (Addons & Plugins live neatly inside Settings -> Addons & Catalogs).
 */
enum class QuernTab(val icon: GemIcon) {
    HOME(GemIcon.HOME),
    DISCOVER(GemIcon.DISCOVER),
    SEARCH(GemIcon.SEARCH),
    LIBRARY(GemIcon.LIBRARY),
    SETTINGS(GemIcon.SETTINGS)
}

@OptIn(ExperimentalCoilApi::class)
@Composable
fun QuernApp(
    viewModel: QuernViewModel,
    okHttpClient: OkHttpClient,
    mediaHttpClient: OkHttpClient,
    pendingDeepLinkAddonUrl: String? = null,
    onDeepLinkConsumed: () -> Unit = {},
    pendingDeviceLink: PendingDeviceLink? = null,
    onDeviceLinkDismissed: () -> Unit = {}
) {
    val settings by viewModel.appSettings.collectAsState()
    val pinMigrationState by viewModel.pinMigrationState.collectAsState()
    val updateState by viewModel.updateState.collectAsState()

    // Interface size: scale LocalDensity by `scale` (fontScale unchanged relative to it) across the
    // full edge-to-edge screen so more posters and rows fit with sharp vector text and exact focus
    // rects (never graphicsLayer scaling). Covers Home, Settings, profile picker, and player.
    val screenScale = settings.screenScalePercent.coerceIn(75, 100) / 100f
    val rootDensity = LocalDensity.current
    val scaledRootDensity = remember(rootDensity, screenScale) {
        if (screenScale >= 0.999f) rootDensity
        else Density(density = rootDensity.density * screenScale, fontScale = rootDensity.fontScale)
    }

    val isSafeMode = viewModel.isSafeMode
    val layoutClass = currentQuernLayout(settings.uiModeOverride)
    LaunchedEffect(layoutClass) {
        viewModel.updateLayoutClass(layoutClass)
    }
    CompositionLocalProvider(LocalDensity provides scaledRootDensity, LocalQuernLayout provides layoutClass, LocalShowRatingBadges provides settings.showRatingBadges, LocalAppIconOption provides settings.appIcon) {
        QuernTheme(
            themePreset = if (isSafeMode) AppThemePreset.RUBY else settings.theme,
            amoledPureBlack = if (isSafeMode) false else settings.amoledPureBlack,
            language = settings.language,
            fontScaleMultiplier = settings.fontScale.multiplier,
            fontFamilyChoice = settings.fontChoice.fontFamily
        ) {
        val context = LocalContext.current
        val isTv = layoutClass == QuernLayoutClass.TV
        val palette = LocalQuernPalette.current

        val activePlayback by viewModel.activePlayback.collectAsState()
        val toastMessage by viewModel.toastMessage.collectAsState()

        var currentTab by rememberSaveable { mutableStateOf(QuernTab.HOME) }
        val screenMemory = rememberSaveable(saver = Saver(
            save = {
                SettingsNavigationPolicy.encodeSavedState(
                    group = it.settingsSelectedGroup,
                    subPage = it.settingsActiveSubPage,
                    appliedNonce = it.settingsLastAppliedNavNonce
                )
            },
            restore = { raw ->
                val (grp, sub, nonce) = SettingsNavigationPolicy.decodeSavedState(raw)
                ScreenMemory().apply {
                    settingsSelectedGroup = grp
                    settingsActiveSubPage = sub
                    settingsLastAppliedNavNonce = nonce
                }
            }
        )) { ScreenMemory() }
        var railFocusSyncSignal by remember { mutableIntStateOf(0) }
        var searchFieldEntryNonce by remember { mutableIntStateOf(0) }
        var handledSearchFieldEntryNonce by remember { mutableIntStateOf(0) }
        var settingsInitialGroup by rememberSaveable(
            stateSaver = Saver(save = { it.name }, restore = { SettingsGroup.fromStoredKey(it) })
        ) { mutableStateOf(SettingsGroup.ADDONS) }
        var settingsInitialSubPage by rememberSaveable(
            stateSaver = Saver(
                save = { it.name },
                restore = { runCatching { SettingsSubPage.valueOf(it) }.getOrDefault(SettingsSubPage.NONE) }
            )
        ) { mutableStateOf(SettingsSubPage.NONE) }
        var settingsNavNonce by rememberSaveable { mutableIntStateOf(0) }
        var updateDialogReturnFocus by remember { mutableStateOf<FocusRequester?>(null) }
        var showingDetail by rememberSaveable { mutableStateOf(false) }
        var openDetailId by rememberSaveable { mutableStateOf<String?>(null) }
        var openDetailType by rememberSaveable { mutableStateOf<String?>(null) }
        val detailsBackStack = remember { DetailsBackStack() }
        var pendingDetailRestore by remember { mutableStateOf<DetailsBackStackEntry?>(null) }
        var pendingCastReturn by remember { mutableStateOf<CastReturnSnapshot?>(null) }
        LaunchedEffect(currentTab) {
            if (currentTab != QuernTab.SEARCH) pendingCastReturn = null
        }
        var detailRestoreNonce by remember { mutableIntStateOf(0) }
        var detailPlayerReturnEpisodeId by rememberSaveable { mutableStateOf<String?>(null) }
        var detailPlayerReturnNonce by remember { mutableIntStateOf(0) }
        var detailEntryFocus by remember { mutableStateOf<SafeFocusRequester?>(null) }
        // Single host for the poster / Continue Watching long-press menu so opening it never recomposes rows.
        var cardMenuTarget by remember { mutableStateOf<CardActionTarget?>(null) }
        var cardMenuRelatedSnapshot by remember { mutableStateOf<DetailsBackStackEntry?>(null) }
        var showDiagnosticReportDialog by remember { mutableStateOf(false) }
        var openFolder by remember(settings.activeProfileId) {
            mutableStateOf<CollectionFolder?>(null)
        }
        var folderTitles by remember(settings.activeProfileId) {
            mutableStateOf<List<MediaItem>>(emptyList())
        }
        LaunchedEffect(settings.activeProfileId) {
            screenMemory.clearSearchRestore()
        }
        var folderLoading by remember { mutableStateOf(false) }
        val folderMemory = remember(openFolder?.id) { ScreenMemory() }
        LaunchedEffect(openFolder) {
            val folder = openFolder ?: return@LaunchedEffect
            try {
                folderTitles = viewModel.loadCollectionFolder(folder)
                if (folderTitles.isNotEmpty()) {
                    val item = folderTitles.first()
                    folderMemory.recordSearchTarget("${item.origin}_${item.type}_${item.id}", 0)
                    folderMemory.requestSearchRestore()
                }
            } finally {
                folderLoading = false
            }
        }
        BackHandler(enabled = !showingDetail && currentTab == QuernTab.HOME && openFolder != null) {
            openFolder = null
            screenMemory.requestHomeRestore()
        }

        var wasPlaying by remember { mutableStateOf(false) }
        // "Who's watching?" at launch when there is more than one profile; also opened from the rail
        // or after the first account sync pulls multiple profiles onto a new device.
        // unlockedProfileId survives background->foreground (rememberSaveable) and resets on cold start.
        var unlockedProfileId by rememberSaveable { mutableStateOf<String?>(null) }
        var profilePickerOpen by rememberSaveable { mutableStateOf(settings.profiles.size > 1) }
        var profilePickerIsLaunchGate by rememberSaveable { mutableStateOf(settings.profiles.size > 1) }
        var profilePickerShownThisLaunch by rememberSaveable { mutableStateOf(profilePickerOpen) }
        var profilePickerAtLaunch by rememberSaveable { mutableStateOf(profilePickerOpen) }
        val profilesAppliedCount by viewModel.profilesAppliedCount.collectAsState()
        val singleProfilePinRequired = !profilePickerOpen && activePlayback == null &&
            ProfileLaunchGatePolicy.requiresSingleProfileLaunchPin(
                profiles = settings.profiles,
                activeProfile = settings.activeProfile,
                unlockedProfileId = unlockedProfileId
            )

        // Crash recovery & SavedState restoration (reopen same tab; reopen Details only if crash wasn't inside Details).
        LaunchedEffect(Unit) {
            val recovery = viewModel.consumeCrashRecoverySnapshot()
            if (recovery != null) {
                currentTab = QuernTab.entries.firstOrNull { it.name == recovery.tabName } ?: QuernTab.HOME
                if (recovery.shouldReopenDetails) {
                    val type = MediaType.entries.firstOrNull { it.name == recovery.detailType } ?: MediaType.MOVIE
                    val id = recovery.detailId!!
                    openDetailId = id
                    openDetailType = type.name
                    viewModel.openDetail(MediaItem(id = id, title = "", type = type))
                    showingDetail = true
                } else {
                    showingDetail = false
                    openDetailId = null
                    openDetailType = null
                }
            } else if (showingDetail && !openDetailId.isNullOrBlank() && viewModel.detailState.value.detail == null) {
                val type = MediaType.entries.firstOrNull { it.name == openDetailType } ?: MediaType.MOVIE
                viewModel.openDetail(MediaItem(id = openDetailId!!, title = "", type = type))
            }
        }

        LaunchedEffect(currentTab) {
            viewModel.onCurrentTabChanged(currentTab)
        }
        LaunchedEffect(showingDetail, openDetailId, openDetailType, activePlayback) {
            if (showingDetail && !openDetailId.isNullOrBlank()) {
                val type = MediaType.entries.firstOrNull { it.name == openDetailType } ?: MediaType.MOVIE
                viewModel.onOpenDetailChanged(openDetailId, type, inDetailsScreen = activePlayback == null)
            } else {
                viewModel.onOpenDetailChanged(null, null, inDetailsScreen = false)
            }
        }

        val isHomeVisibleNow = !profilePickerOpen && !singleProfilePinRequired && activePlayback == null &&
            !showingDetail && currentTab == QuernTab.HOME && openFolder == null
        LaunchedEffect(isHomeVisibleNow) {
            if (isHomeVisibleNow) {
                delay(SafeModeController.HOME_STABLE_MS)
                viewModel.markHomeStableFor10s()
            }
        }

        LaunchedEffect(activePlayback) {
            if (activePlayback != null) {
                wasPlaying = true
            } else if (wasPlaying) {
                wasPlaying = false
                val target = DetailPlayerReturnPolicy.resolvePlayerCloseRestoreTarget(showingDetail)
                if (com.quern.app.BuildConfig.DEBUG) {
                    Log.d("QuernFocus", "PlayerClosed restoreTarget=$target tab=$currentTab")
                }
                when (target) {
                    PlayerCloseRestoreTarget.DETAIL -> {
                        detailPlayerReturnNonce += 1
                    }
                    PlayerCloseRestoreTarget.TAB_CONTENT -> {
                        screenMemory.requestRestoreForTab(currentTab)
                    }
                }
            }
        }

        LaunchedEffect(profilesAppliedCount, settings.profiles.size, activePlayback) {
            if (profilesAppliedCount > 0 && settings.profiles.size > 1 && !profilePickerShownThisLaunch && activePlayback == null) {
                profilePickerIsLaunchGate = unlockedProfileId == null
                profilePickerAtLaunch = false
                profilePickerOpen = true
                profilePickerShownThisLaunch = true
            }
        }

        val snackbarHostState = remember { SnackbarHostState() }

        val handleDetailBack: () -> Unit = {
            val previous = detailsBackStack.pop()
            if (previous != null) {
                pendingDetailRestore = previous
                detailRestoreNonce += 1
                openDetailId = previous.item.id
                openDetailType = previous.item.type.name
                viewModel.openDetail(previous.item)
            } else {
                pendingDetailRestore = null
                viewModel.closeDetail()
                showingDetail = false
                openDetailId = null
                openDetailType = null
                if (currentTab == QuernTab.HOME && openFolder != null) folderMemory.requestSearchRestore()
                else screenMemory.requestRestoreForTab(currentTab)
            }
        }

        BackHandler(enabled = showingDetail) {
            handleDetailBack()
        }
        BackHandler(enabled = !showingDetail && currentTab != QuernTab.HOME) {
            if (com.quern.app.BuildConfig.DEBUG) {
                Log.d("QuernFocus", "BACK consumed=QuernApp.BackHandler before=tab:$currentTab after=tab:HOME")
            }
            pendingCastReturn = null
            currentTab = QuernTab.HOME
            railFocusSyncSignal += 1
        }
        BackHandler(enabled = !showingDetail && currentTab == QuernTab.SEARCH && pendingCastReturn != null) {
            val saved = pendingCastReturn
            pendingCastReturn = null
            if (saved != null) {
                if (com.quern.app.BuildConfig.DEBUG) {
                    Log.d("QuernFocus", "BACK consumed=QuernApp.BackHandler(castReturn) before=tab:SEARCH after=detail:cast originTab=${saved.originTab}")
                }
                currentTab = saved.originTab
                pendingDetailRestore = saved.detailEntry
                detailRestoreNonce += 1
                openDetailId = saved.detailEntry.item.id
                openDetailType = saved.detailEntry.item.type.name
                viewModel.openDetail(saved.detailEntry.item)
                showingDetail = true
            }
        }

        LaunchedEffect(toastMessage) {
            toastMessage?.let { msg ->
                snackbarHostState.showSnackbar(msg)
                viewModel.clearToast()
            }
        }

        var confirmDeepLinkAddonUrl by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(pendingDeepLinkAddonUrl) {
            if (!pendingDeepLinkAddonUrl.isNullOrBlank()) {
                confirmDeepLinkAddonUrl = viewModel.normalizeAddonManifestUrl(pendingDeepLinkAddonUrl)
                onDeepLinkConsumed()
            }
        }
        // Above every early return, so it shows over the player, the profile picker and the PIN gate.
        val companionApproval by viewModel.companionApproval.collectAsState()
        companionApproval?.let { request ->
            CompanionApprovalDialog(request, onAnswer = viewModel::answerCompanionApproval)
        }
        confirmDeepLinkAddonUrl?.let { manifestUrl ->
            val confirmFocus = remember { FocusRequester() }
            val isCompactDialog = LocalQuernLayout.current == QuernLayoutClass.COMPACT
            LaunchedEffect(manifestUrl) {
                if (isTv) {
                    withFrameNanos { }
                    runCatching { confirmFocus.requestFocus() }
                }
            }
            QuernAlertDialog(
                onDismissRequest = { confirmDeepLinkAddonUrl = null },
                containerColor = palette.surfaceElevated,
                title = {
                    Text(
                        text = qString(R.string.addon_deeplink_confirm_title),
                        color = LumaTextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Text(
                        text = qString(R.string.addon_deeplink_confirm_body, manifestUrl),
                        color = LumaTextSecondary,
                        fontSize = 13.sp
                    )
                },
                confirmButton = {
                    var focused by remember { mutableStateOf(false) }
                    Surface(
                        color = if (focused) palette.accent else palette.accent.copy(alpha = 0.8f),
                        shape = RoundedCornerShape(999.dp),
                        border = if (focused) androidx.compose.foundation.BorderStroke(2.dp, palette.focusRing) else null,
                        modifier = Modifier
                            .focusRequester(confirmFocus)
                            .then(if (isCompactDialog) Modifier.sizeIn(minHeight = 48.dp) else Modifier)
                            .clip(RoundedCornerShape(999.dp))
                            .tvClickable(
                                onFocusChangedState = { focused = it },
                                onClick = {
                                    confirmDeepLinkAddonUrl = null
                                    settingsInitialGroup = SettingsGroup.ADDONS
                                    settingsInitialSubPage = SettingsSubPage.NONE
                                    settingsNavNonce += 1
                                    currentTab = QuernTab.SETTINGS
                                    viewModel.installAddon(manifestUrl)
                                }
                            )
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = if (isCompactDialog) 12.dp else 8.dp)
                        ) {
                            Text(
                                text = qString(R.string.addon_deeplink_confirm_install),
                                color = palette.onAccent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                },
                dismissButton = {
                    var focused by remember { mutableStateOf(false) }
                    Surface(
                        color = if (focused) palette.accent else palette.surface,
                        shape = RoundedCornerShape(999.dp),
                        border = if (focused) androidx.compose.foundation.BorderStroke(2.dp, palette.focusRing) else null,
                        modifier = Modifier
                            .then(if (isCompactDialog) Modifier.sizeIn(minHeight = 48.dp) else Modifier)
                            .clip(RoundedCornerShape(999.dp))
                            .tvClickable(
                                onFocusChangedState = { focused = it },
                                onClick = { confirmDeepLinkAddonUrl = null }
                            )
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = if (isCompactDialog) 12.dp else 8.dp)
                        ) {
                            Text(
                                text = qString(R.string.common_cancel),
                                color = if (focused) palette.onAccent else LumaTextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            )
        }

        val linkAccountState by viewModel.accountState.collectAsState()
        val canApproveLink = remember(linkAccountState) { viewModel.canApproveDeviceLink() }
        var redirectedSignInSession by remember { mutableStateOf<String?>(null) }

        if (pendingDeviceLink != null && !isTvHardware(context)) {
            if (!linkAccountState.isSignedIn || !canApproveLink) {
                // Signed-out phone scanned a TV QR: open the Account sign-in screen automatically
                // without dropping pendingDeviceLink so the confirm sheet returns as soon as sign-in finishes.
                LaunchedEffect(pendingDeviceLink.sessionId, linkAccountState.isSignedIn, canApproveLink) {
                    if (redirectedSignInSession != pendingDeviceLink.sessionId) {
                        redirectedSignInSession = pendingDeviceLink.sessionId
                        profilePickerOpen = false
                        showingDetail = false
                        settingsInitialGroup = SettingsGroup.ACCOUNT
                        settingsInitialSubPage = SettingsSubPage.ACCOUNT
                        settingsNavNonce += 1
                        currentTab = QuernTab.SETTINGS
                    }
                }
            } else {
                LaunchedEffect(pendingDeviceLink.sessionId) {
                    redirectedSignInSession = null
                }
                DeviceLinkApproveDialog(
                    request = pendingDeviceLink,
                    accountState = linkAccountState,
                    canApprove = canApproveLink,
                    httpClient = okHttpClient,
                    onApprove = { req ->
                        viewModel.approveDeviceLink(req, okHttpClient)
                    },
                    onPollConsumed = { sessionId ->
                        viewModel.pollDeviceLinkConsumed(sessionId)
                    },
                    onOpenAccountSettings = {
                        profilePickerOpen = false
                        showingDetail = false
                        settingsInitialGroup = SettingsGroup.ACCOUNT
                        settingsInitialSubPage = SettingsSubPage.ACCOUNT
                        settingsNavNonce += 1
                        currentTab = QuernTab.SETTINGS
                    },
                    onDismiss = {
                        redirectedSignInSession = null
                        onDeviceLinkDismissed()
                    }
                )
            }
        } else {
            redirectedSignInSession = null
        }

        if (profilePickerOpen && activePlayback == null) {
            val resetNavigationForProfileChange = {
                screenMemory.resetOnProfileSwitch()
                detailsBackStack.clear()
                pendingDetailRestore = null
                if (showingDetail) viewModel.closeDetail()
                showingDetail = false
                openDetailId = null
                openDetailType = null
                openFolder = null
                cardMenuTarget = null
                cardMenuRelatedSnapshot = null
                currentTab = QuernTab.HOME
            }
            ProfilePickerScreen(
                profiles = settings.profiles,
                activeProfileId = settings.activeProfileId,
                isAr = settings.effectiveLanguage == AppLanguage.ARABIC,
                isLaunchGate = profilePickerIsLaunchGate,
                openedAtLaunch = profilePickerAtLaunch,
                unlockedProfileId = unlockedProfileId,
                onProfileChosen = { id ->
                    // Keeping the same profile keeps the current tab and Details, so crash
                    // recovery (restored while the launch picker is open) is not undone here.
                    if (ProfileSwitchNavigationPolicy.shouldResetNavigationOnProfileChosen(id, settings.activeProfileId)) {
                        resetNavigationForProfileChange()
                        viewModel.updateSettings { it.copy(activeProfileId = id) }
                    }
                    unlockedProfileId = id
                    profilePickerOpen = false
                    profilePickerIsLaunchGate = false
                },
                onDismiss = {
                    profilePickerOpen = false
                    profilePickerIsLaunchGate = false
                },
                onCreateProfile = { profile ->
                    if (ProfileSwitchNavigationPolicy.shouldResetNavigationOnProfileCreated()) {
                        resetNavigationForProfileChange()
                    }
                    viewModel.updateSettings { it.addAndActivateProfile(profile) }
                    unlockedProfileId = profile.id
                    profilePickerOpen = false
                    profilePickerIsLaunchGate = false
                },
                pinMigrationState = pinMigrationState,
                onRetryPinMigration = viewModel::retryPinMigrationIfNeeded,
                onClearProfilePin = { id -> viewModel.updateSettings { it.clearProfilePin(id) } }
            )
            return@QuernTheme
        }

        if (singleProfilePinRequired) {
            SingleProfileLaunchPinGate(
                profile = settings.activeProfile,
                isAr = settings.effectiveLanguage == AppLanguage.ARABIC,
                pinMigrationState = pinMigrationState,
                onRetryPinMigration = viewModel::retryPinMigrationIfNeeded,
                onClearProfilePin = { id -> viewModel.updateSettings { it.clearProfilePin(id) } },
                onUnlocked = { id -> unlockedProfileId = id }
            )
            return@QuernTheme
        }

        val introDbClient = remember(okHttpClient) { IntroDbClient(okHttpClient) }
        val mkvChapterReader = remember(mediaHttpClient) { MkvChapterReader(mediaHttpClient) }
        val playback = activePlayback
        val watchTogetherProfileIds by viewModel.watchTogetherProfileIds.collectAsState()
        if (playback != null) {
            val playingDetail by viewModel.detailState.collectAsState()
            val watched by viewModel.watchedEpisodeIds.collectAsState()
            val progress by viewModel.episodeProgressMap.collectAsState()
            val switching by viewModel.episodeSwitch.collectAsState()
            val episodeList = playingDetail.detail?.takeIf {
                playback.episodeId != null && playingDetail.selectedEpisode?.id == playback.episodeId &&
                    it.item.id == playback.sourceMemoryTitle?.id
            }?.episodes.orEmpty()
            LaunchedEffect(playback.sessionId) {
                if (playback.switchedEpisode) {
                    detailPlayerReturnEpisodeId = playback.episodeId
                    openDetailId = playback.sourceMemoryTitle?.id
                    openDetailType = playback.mediaType.name
                    showingDetail = true
                }
            }
            androidx.compose.runtime.key(playback.sessionId) {
                QuernPlayerScreen(
                    request = playback,
                    settings = settings,
                    okHttpClient = mediaHttpClient,
                    mkvChapterReader = mkvChapterReader,
                    watchTogetherProfileIds = watchTogetherProfileIds,
                    onToggleWatchTogetherProfile = { id -> viewModel.toggleWatchTogetherProfile(id) },
                    onProgressUpdate = { pos, dur, playing -> if (viewModel.activePlayback.value?.sessionId == playback.sessionId) viewModel.onPlaybackProgress(pos, dur, playing) },
                    onPlaybackStop = { pos, dur -> if (viewModel.activePlayback.value?.sessionId == playback.sessionId) viewModel.onPlaybackStopped(pos, dur) },
                    episodes = episodeList,
                    watchedEpisodes = watched,
                    episodeProgress = progress,
                    episodeSwitch = switching,
                    onPlayEpisode = viewModel::playEpisode,
                    onCancelEpisode = viewModel::cancelEpisodeChoice,
                    onPreloadNextEpisode = { viewModel.preloadNextEpisodeForCurrentPlayback() },
                    onUserInteraction = { viewModel.onPlayerUserInteraction() },
                    onSaveSeriesAudio = { lang, label -> viewModel.saveSeriesAudioPreference(lang, label) },
                    onSaveSeriesSubtitle = { disabled, lang, label -> viewModel.saveSeriesSubtitlePreference(disabled, lang, label) },
                    onFetchAutoSkipSegments = {
                        SkipSegmentPolicy.fetchIntroDbSegmentsIfEnabled(
                            !viewModel.isSafeMode && settings.introDbLookupEnabled
                        ) {
                            val (season, episode) = IntroDbClient.parseSeasonEpisode(
                                episodeId = playback.episodeId,
                                contentId = playback.contentId,
                                subtitle = playback.subtitle
                            ) ?: (null to null)
                            val resolvedImdb = IntroDbClient.extractImdbId(
                                playback.imdbId,
                                playback.sourceMemoryTitle?.imdbId,
                                playback.sourceMemoryTitle?.id,
                                playback.episodeId,
                                playback.contentId
                            )
                            introDbClient.fetchSegments(
                                imdbId = resolvedImdb,
                                mediaType = playback.mediaType,
                                season = season,
                                episode = episode
                            )
                        }
                    },
                    onResolveStream = { stream -> viewModel.resolveStreamForPlayer(stream) },
                    onActiveStreamChanged = { stream -> viewModel.onPlayerActiveStreamChanged(stream) },
                    onSubtitleOffsetChanged = { contentId, offsetMs -> viewModel.saveSubtitleOffset(contentId, offsetMs) },
                    onRecordSourceResult = { stream, ok -> viewModel.recordPlaybackSourceResult(stream, ok) },
                    onFirstFrameRendered = { viewModel.onPlayerFirstFrameRendered(playback.sessionId) },
                    onSourceSwitched = { isAuto -> viewModel.onPlayerSourceSwitched(isAuto) },
                    onPlaybackFailure = { code -> viewModel.onPlayerFailure(code) },
                    onBack = { viewModel.closePlayer() }
                )
            }
            return@QuernTheme
        }

        val openItemDetail: (MediaItem) -> Unit = { item ->
            detailsBackStack.clear()
            pendingDetailRestore = null
            openDetailId = item.id
            openDetailType = item.type.name
            viewModel.openDetail(item)
            showingDetail = true
        }

        val openItemDetailOnEpisode: (MediaItem, String) -> Unit = { item, episodeId ->
            detailsBackStack.clear()
            pendingDetailRestore = null
            openDetailId = item.id
            openDetailType = item.type.name
            viewModel.openDetail(item, preferredEpisodeId = episodeId)
            showingDetail = true
        }

        val openRelatedDetail: (MediaItem, DetailsBackStackEntry) -> Unit = { nextItem, snapshot ->
            detailsBackStack.push(snapshot)
            pendingDetailRestore = null
            openDetailId = nextItem.id
            openDetailType = nextItem.type.name
            viewModel.openDetail(nextItem)
            showingDetail = true
        }

        val accountUi: @Composable () -> AccountUi = {
            val deviceLinkState by viewModel.deviceLinkState.collectAsState()
            val accountState by viewModel.accountState.collectAsState()
            val accountBusy by viewModel.accountBusy.collectAsState()
            val accountMessage by viewModel.accountMessage.collectAsState()
            val syncStatus by viewModel.syncStatus.collectAsState()
            AccountUi(
                state = accountState,
                busy = accountBusy,
                message = accountMessage,
                onSignIn = { e, p -> viewModel.accountSignIn(e, p) },
                onSignUp = { e, p -> viewModel.accountSignUp(e, p) },
                onResend = { e -> viewModel.accountResendConfirmation(e) },
                onSignOut = viewModel::accountSignOut,
                onDelete = { viewModel.accountDelete() },
                sync = syncStatus,
                onSyncNow = { viewModel.syncNow() },
                onStartFresh = { viewModel.syncNow(it) },
                deviceLink = deviceLinkState,
                deviceLinkUrl = { viewModel.deviceLinkUrl },
                onStartDeviceLink = { name -> viewModel.startDeviceLink(name) },
                onStopDeviceLink = { viewModel.stopDeviceLink() },
                onRefreshDeviceLink = { name -> viewModel.refreshDeviceLink(name) },
                canApproveLink = canApproveLink,
                httpClient = okHttpClient,
                onApproveDeviceLink = { req ->
                    viewModel.approveDeviceLink(req, okHttpClient)
                },
                onPollDeviceLinkConsumed = { sessionId ->
                    viewModel.pollDeviceLinkConsumed(sessionId)
                },
                pendingLinkTvName = if (!isTvHardware(context) && (!linkAccountState.isSignedIn || !canApproveLink)) {
                    pendingDeviceLink?.deviceName
                } else null,
                onCancelPendingLink = {
                    redirectedSignInSession = null
                    onDeviceLinkDismissed()
                }
            )
        }

        val tabContent: @Composable () -> Unit = {
            // Keep the active tab (especially Home) alive while Details is open so BACK
            // never rebuilds all Home rows from scratch (~1s freeze). Hidden tabs do zero
            // drawing (alpha = 0f) and block descendant focus entry via focusGroup + Cancel.
            val tabFocusable = DetailPlayerReturnPolicy.isUnderlyingTabFocusable(
                showingDetail = showingDetail,
                showingPlayer = activePlayback != null
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = if (tabFocusable) 1f else 0f }
                    .focusProperties {
                        if (!tabFocusable) canFocus = false
                        enter = {
                            when (
                                DetailPlayerReturnPolicy.resolveHiddenTabEnterAction(
                                    tabFocusable = tabFocusable,
                                    showingDetail = showingDetail,
                                    detailEntryAttached = detailEntryFocus?.isAttached == true
                                )
                            ) {
                                HiddenTabEnterAction.ALLOW_DEFAULT -> FocusRequester.Default
                                HiddenTabEnterAction.REDIRECT_TO_DETAIL ->
                                    detailEntryFocus?.destination() ?: FocusRequester.Cancel
                                HiddenTabEnterAction.CANCEL -> FocusRequester.Cancel
                            }
                        }
                    }
                    .focusGroup()
            ) {
                    AnimatedContent(
                        targetState = currentTab,
                        transitionSpec = {
                            fadeIn(tween(150, easing = FastOutSlowInEasing))
                                .togetherWith(fadeOut(tween(100, easing = FastOutSlowInEasing)))
                        },
                        label = "mainTabTransition"
                    ) { tab ->
                        when (tab) {
                        QuernTab.HOME -> {
                            val folder = openFolder
                            if (folder == null) {
                                val homeRows by viewModel.homeRows.collectAsState()
                                val isLoadingHome by viewModel.isLoadingHome.collectAsState()
                                val continueWatchingOverlay by viewModel.homeContinueWatchingOverlay.collectAsState()
                                val companionSession by viewModel.companionSession.collectAsState()
                                val homeAccount by viewModel.accountState.collectAsState()
                                val homeSync by viewModel.syncStatus.collectAsState()
                                val waitingForFirstPull = homeAccount.isSignedIn &&
                                    homeSync.firstPullAttemptedFor != homeAccount.userId
                                val homeAddons by viewModel.addons.collectAsState()
                                val showEmptyTvQr = isTvHardware(context) &&
                                    currentTab == QuernTab.HOME && !showingDetail && homeAddons.isEmpty()
                                val collectionSet by viewModel.collections.collectAsState()
                                val readyTitleKeys by viewModel.readyTitleKeys.collectAsState()
                                val watchedMovieIds by viewModel.watchedMovieIds.collectAsState()
                                HomeScreen(
                                    rows = homeRows,
                                    continueWatching = continueWatchingOverlay.cards,
                                    cwNewEpisodeBadges = continueWatchingOverlay.newBadgesByCardKey,
                                    isLoading = isLoadingHome || waitingForFirstPull,
                                    isTv = isTv,
                                    readyTitleKeys = readyTitleKeys,
                                    watchedMovieIds = watchedMovieIds,
                                    onItemClick = { item ->
                                        if (item.id.startsWith("folder_") && item.origin == com.quern.app.domain.model.SourceOrigin.DIRECT) {
                                            collectionSet.asSequence().flatMap { it.folders.asSequence() }
                                                .firstOrNull { "folder_${it.id}" == item.id }?.let {
                                                    folderTitles = emptyList()
                                                    folderLoading = true
                                                    openFolder = it
                                                }
                                        } else openItemDetail(item)
                                    },
                                    onItemLongClick = { item ->
                                        if (!item.id.startsWith("folder_")) {
                                            cardMenuRelatedSnapshot = null
                                            cardMenuTarget = CardActionTarget.Poster(item)
                                        }
                                    },
                                    onContinueClick = { progress ->
                                        val resumedDirect = settings.continueWatchingAction == ContinueWatchingAction.RESUME_DIRECT &&
                                            viewModel.resumeWatchProgress(progress)
                                        if (!resumedDirect) {
                                            val detailItem = SeriesPlaybackPolicy.continueWatchingDetailItem(progress)
                                            val epId = progress.episodeId?.takeIf { it.isNotBlank() }
                                            if (epId != null) {
                                                openItemDetailOnEpisode(detailItem, epId)
                                            } else {
                                                openItemDetail(detailItem)
                                            }
                                        }
                                    },
                                    onContinueLongClick = { progress, idx ->
                                        cardMenuRelatedSnapshot = null
                                        cardMenuTarget = CardActionTarget.ContinueWatching(progress, idx)
                                    },
                                    onResumeDirect = { progress ->
                                        if (!viewModel.resumeWatchProgress(progress)) {
                                            val detailItem = SeriesPlaybackPolicy.continueWatchingDetailItem(progress)
                                            val epId = progress.episodeId?.takeIf { it.isNotBlank() }
                                            if (epId != null) {
                                                openItemDetailOnEpisode(detailItem, epId)
                                            } else {
                                                openItemDetail(detailItem)
                                            }
                                        }
                                    },
                                    onResolveHeroMeta = { item -> viewModel.resolveHeroMeta(item) },
                                    onOpenAddons = {
                                        settingsInitialGroup = SettingsGroup.ADDONS
                                        settingsInitialSubPage = SettingsSubPage.NONE
                                        settingsNavNonce += 1
                                        currentTab = QuernTab.SETTINGS
                                    },
                                    onOpenServers = {
                                        settingsInitialGroup = SettingsGroup.ADDONS
                                        settingsInitialSubPage = SettingsSubPage.MEDIA_SERVERS
                                        settingsNavNonce += 1
                                        currentTab = QuernTab.SETTINGS
                                    },
                                    onRefresh = { viewModel.refreshHome() },
                                    emptyTvQr = if (showEmptyTvQr) {
                                        {
                                            val state by viewModel.accountState.collectAsState()
                                            HomeEmptyTvQr(
                                                signedIn = state.isSignedIn,
                                                signInQr = { refreshRequester ->
                                                    TvDeviceLinkQrPanel(
                                                        account = accountUi(),
                                                        titleRes = R.string.home_qr_sign_in,
                                                        stepsRes = R.string.home_qr_sign_in_steps,
                                                        refreshRequester = refreshRequester
                                                    )
                                                },
                                                addonQr = {
                                                    QuernCompanionSignInCard(
                                                        url = viewModel.addonsCompanionUrl,
                                                        session = companionSession,
                                                        onRefreshSession = viewModel::refreshCompanionSession,
                                                        onBindServer = viewModel::acquireCompanionServer,
                                                        onUnbindServer = viewModel::releaseCompanionServer,
                                                        titleRes = R.string.home_qr_add_addons
                                                    )
                                                },
                                                onOpenAddons = {
                                                    settingsInitialGroup = SettingsGroup.ADDONS
                                                    settingsInitialSubPage = SettingsSubPage.NONE
                                                    settingsNavNonce += 1
                                                    currentTab = QuernTab.SETTINGS
                                                }
                                            )
                                        }
                                    } else null,
                                    showHeroBanner = settings.showHeroBanner,
                                    showPosterLabels = settings.showPosterLabels,
                                    hideUnreleasedContent = settings.hideUnreleasedContent,
                                    showContinueWatching = settings.showContinueWatching,
                                    continueWatchingSort = settings.continueWatchingSort,
                                    cardSize = settings.cardSize,
                                    cardShape = settings.cardShape,
                                    cardCorner = settings.cardCorner,
                                    updateBannerRelease = if (updateState.showHomeBanner) updateState.available else null,
                                    onOpenUpdate = { openerFocus ->
                                        updateDialogReturnFocus = openerFocus
                                        viewModel.downloadAndInstallUpdate(context)
                                    },
                                    onDismissUpdate = { viewModel.dismissUpdateBanner() },
                                    isSafeMode = isSafeMode,
                                    onRestartNormally = { viewModel.restartNormally(context) },
                                    onOpenDiagnosticReport = { showDiagnosticReportDialog = true },
                                    hasCustomProfileBackground = !isSafeMode && settings.activeProfile.hasCustomBackground(),
                                    isVisible = tabFocusable,
                                    screenMemory = screenMemory
                                )
                            } else {
                                val watchedMovieIds by viewModel.watchedMovieIds.collectAsState()
                                SearchScreen(
                                    query = "", results = folderTitles, isSearching = folderLoading,
                                    isTv = isTv, cardSize = settings.cardSize,
                                    cardShape = settings.cardShape, cardCorner = settings.cardCorner,
                                    showPosterLabels = settings.showPosterLabels,
                                    watchedMovieIds = watchedMovieIds,
                                    screenMemory = folderMemory, folderTitle = folder.title,
                                    onQueryChange = {}, onSearchSubmit = {}, onItemClick = openItemDetail,
                                    onItemLongClick = { item ->
                                        cardMenuRelatedSnapshot = null
                                        cardMenuTarget = CardActionTarget.Poster(item)
                                    }
                                )
                            }
                        }

                        QuernTab.DISCOVER -> {
                            val catalogsByType by viewModel.discoverCatalogsByType.collectAsState()
                            val discoverSelection by viewModel.discoverSelection.collectAsState()
                            val discoverPageState by viewModel.discoverPageState.collectAsState()
                            val watchedMovieIds by viewModel.watchedMovieIds.collectAsState()
                            DiscoverScreen(
                                catalogsByType = catalogsByType,
                                selection = discoverSelection,
                                pageState = discoverPageState,
                                isTv = isTv,
                                cardSize = settings.cardSize,
                                showPosterLabels = settings.showPosterLabels,
                                cardShape = settings.cardShape,
                                cardCorner = settings.cardCorner,
                                watchedMovieIds = watchedMovieIds,
                                screenMemory = screenMemory,
                                onOpened = { viewModel.onDiscoverOpened() },
                                onSelectType = { viewModel.selectDiscoverType(it) },
                                onSelectAddon = { viewModel.selectDiscoverAddon(it) },
                                onSelectGenre = { viewModel.selectDiscoverGenre(it) },
                                onSelectLanguage = { viewModel.selectDiscoverLanguage(it) },
                                onSelectYear = { viewModel.selectDiscoverYear(it) },
                                onLoadMore = { viewModel.loadMoreDiscover() },
                                onRetry = { viewModel.retryDiscover() },
                                onBackToHome = {
                                    railFocusSyncSignal += 1
                                    currentTab = QuernTab.HOME
                                },
                                onOpenAddonsSettings = {
                                    settingsInitialGroup = SettingsGroup.ADDONS
                                    settingsInitialSubPage = SettingsSubPage.NONE
                                    settingsNavNonce++
                                    currentTab = QuernTab.SETTINGS
                                },
                                onItemClick = openItemDetail,
                                onItemLongClick = { item ->
                                    cardMenuRelatedSnapshot = null
                                    cardMenuTarget = CardActionTarget.Poster(item)
                                }
                            )
                        }

                        QuernTab.SEARCH -> {
                            val searchQuery by viewModel.searchQuery.collectAsState()
                            val searchResults by viewModel.searchResults.collectAsState()
                            val isSearching by viewModel.isSearching.collectAsState()
                            val completedSearchQuery by viewModel.completedSearchQuery.collectAsState()
                            val searchError by viewModel.searchError.collectAsState()
                            val personTitle by viewModel.personSearchTitle.collectAsState()
                            val watchedMovieIds by viewModel.watchedMovieIds.collectAsState()
                            SearchScreen(
                                personTitle = personTitle,
                                query = searchQuery,
                                results = searchResults,
                                isSearching = isSearching,
                                completedQuery = completedSearchQuery,
                                searchError = searchError,
                                isTv = isTv,
                                cardSize = settings.cardSize,
                                showPosterLabels = settings.showPosterLabels,
                                cardShape = settings.cardShape,
                                cardCorner = settings.cardCorner,
                                watchedMovieIds = watchedMovieIds,
                                screenMemory = screenMemory,
                                onQueryChange = {
                                    pendingCastReturn = null
                                    viewModel.updateSearchQuery(it)
                                },
                                onExitToSidebar = { railFocusSyncSignal += 1 },
                                onSearchSubmit = {
                                    pendingCastReturn = null
                                    viewModel.performSearch()
                                },
                                onRetrySearch = { viewModel.retrySearch() },
                                onGridFocusChanged = { viewModel.setSearchGridFocused(it) },
                                focusFieldEntryNonce = if (searchFieldEntryNonce != handledSearchFieldEntryNonce) searchFieldEntryNonce else 0,
                                onFocusFieldEntryHandled = { handledSearchFieldEntryNonce = it },
                                onItemClick = openItemDetail,
                                onItemLongClick = { item ->
                                    cardMenuRelatedSnapshot = null
                                    cardMenuTarget = CardActionTarget.Poster(item)
                                }
                            )
                        }

                        QuernTab.LIBRARY -> {
                            val favorites by viewModel.favorites.collectAsState()
                            val cloudItems by viewModel.cloudItems.collectAsState()
                            val isLoadingCloud by viewModel.isLoadingCloud.collectAsState()
                            val debridStatuses by viewModel.debridStatuses.collectAsState()
                            val mediaServers by viewModel.mediaServers.collectAsState()
                            val webDavEntries by viewModel.webDavEntries.collectAsState()
                            val watchedMovieIds by viewModel.watchedMovieIds.collectAsState()
                            LibraryScreen(
                                favorites = favorites,
                                cloudItems = cloudItems,
                                isLoadingCloud = isLoadingCloud,
                                debridStatuses = debridStatuses,
                                servers = mediaServers,
                                webDavEntries = webDavEntries,
                                isTv = isTv,
                                cardSize = settings.cardSize,
                                showPosterLabels = settings.showPosterLabels,
                                cardShape = settings.cardShape,
                                cardCorner = settings.cardCorner,
                                watchedMovieIds = watchedMovieIds,
                                screenMemory = screenMemory,
                                onItemClick = openItemDetail,
                                onItemLongClick = { item ->
                                    cardMenuRelatedSnapshot = null
                                    cardMenuTarget = CardActionTarget.Poster(item)
                                },
                                onRefreshCloud = { viewModel.refreshCloudLibrary() },
                                onPlayCloudItem = { viewModel.playCloudItem(it) },
                                onBrowseWebDav = { srvId, path -> viewModel.browseWebDav(srvId, path) },
                                onPlayWebDavEntry = { srv, entry -> viewModel.playWebDavEntry(srv, entry) }
                            )
                        }

                        QuernTab.SETTINGS -> {
                            val companionSession by viewModel.companionSession.collectAsState()
                            val addons by viewModel.addons.collectAsState()
                            val debridStatuses by viewModel.debridStatuses.collectAsState()
                            val mediaServers by viewModel.mediaServers.collectAsState()
                            val tmdbConfig by viewModel.tmdbConfig.collectAsState()
                            val traktState by viewModel.traktState.collectAsState()
                            val traktDeviceCode by viewModel.traktDeviceCode.collectAsState()
                            val addonHealthMap by viewModel.addonHealthMap.collectAsState()
                            val checkingHealthUrls by viewModel.checkingHealthUrls.collectAsState()
                            val isRefreshingAddons by viewModel.isRefreshingAddons.collectAsState()
                            val quernRes = LocalQuernResources.current ?: context.resources
                            val collections by viewModel.collections.collectAsState()
                            val pluginRepositories by viewModel.pluginRepositories.collectAsState()
                            val installedPlugins by viewModel.installedPlugins.collectAsState()
                            val pluginDisclosures by viewModel.pluginDisclosures.collectAsState(emptyList())
                            val pendingCompanionPluginUrl by viewModel.pendingCompanionPluginUrl.collectAsState()
                            CompositionLocalProvider(
                                LocalCollections provides CollectionsUi(
                                    items = collections,
                                    edit = viewModel::editCollections,
                                    export = viewModel::exportCollections,
                                    import = viewModel::importCollections,
                                    options = viewModel::collectionSourceOptions,
                                    catalogs = viewModel::collectionCatalogOptions,
                                    firstPoster = { draft -> viewModel.loadCollectionFolder(draft).firstOrNull()?.posterUrl }
                                ),
                                LocalPlugins provides PluginsUi(
                                    pluginsEnabled = settings.pluginsEnabled,
                                    repositories = pluginRepositories,
                                    plugins = installedPlugins,
                                    pendingDisclosures = pluginDisclosures,
                                    pendingCompanionUrl = pendingCompanionPluginUrl,
                                    companionUrl = viewModel.companionUrl,
                                    companionSession = companionSession,
                                    onToggleMasterEnabled = viewModel::setPluginsMasterEnabled,
                                    onPreviewRepository = viewModel::previewPluginRepository,
                                    onConfirmInstallRepository = viewModel::confirmInstallPluginRepository,
                                    onRefreshRepository = viewModel::refreshPluginRepository,
                                    onToggleRepositoryEnabled = viewModel::setPluginRepositoryEnabled,
                                    onMoveRepository = viewModel::movePluginRepository,
                                    onRemoveRepository = viewModel::removePluginRepository,
                                    onTogglePluginEnabled = viewModel::setInstalledPluginEnabled,
                                    onMovePlugin = viewModel::moveInstalledPlugin,
                                    onClearPendingCompanionUrl = viewModel::clearPendingCompanionPluginUrl,
                                    onBindCompanionServer = { viewModel.acquireCompanionServer() },
                                    onUnbindCompanionServer = { viewModel.releaseCompanionServer() },
                                    onRefreshCompanionSession = { viewModel.refreshCompanionSession() },
                                    onShowToast = { viewModel.showToast(it) }
                                )
                            ) {
                                SettingsScreen(
                                    settings = settings,
                                    pinMigrationState = pinMigrationState,
                                    onRetryPinMigration = { viewModel.retryPinMigrationIfNeeded() },
                                    companionUrl = viewModel.companionUrl,
                                    addonsQrUrl = viewModel.addonsCompanionUrl,
                                    companionSession = companionSession,
                                    onRefreshCompanionSession = { viewModel.refreshCompanionSession() },
                                    onBindCompanionServer = { viewModel.acquireCompanionServer() },
                                    onUnbindCompanionServer = { viewModel.releaseCompanionServer() },
                                    account = accountUi(),
                                    addons = addons,
                                    debridStatuses = debridStatuses,
                                    getDebridKey = { viewModel.repository.debridManager.getApiKey(it) },
                                    mediaServers = mediaServers,
                                    tmdbConfig = tmdbConfig,
                                    traktState = traktState,
                                    traktDeviceCode = traktDeviceCode,
                                    isTv = isTv,
                                    initialGroup = settingsInitialGroup,
                                    initialSubPage = settingsInitialSubPage,
                                    navigationNonce = settingsNavNonce,
                                    screenMemory = screenMemory,
                                    addonHealthMap = addonHealthMap,
                                    checkingHealthUrls = checkingHealthUrls,
                                    isRefreshingAddons = isRefreshingAddons,
                                    onUpdateSettings = { viewModel.updateSettings(it) },
                                    onSyncStremio = { email, pass -> viewModel.syncFromStremio(email, pass) },
                                    onImportJsonBackup = { raw -> viewModel.importJsonBackup(raw) },
                                    onInstallAddon = { url, done -> viewModel.installAddon(url) { done() } },
                                    onToggleAddon = { url, enabled -> viewModel.toggleAddonEnabled(url, enabled) },
                                    onMoveAddonUp = { url -> viewModel.moveAddonUp(url) },
                                    onMoveAddonDown = { url -> viewModel.moveAddonDown(url) },
                                    onRemoveAddon = { url -> viewModel.removeAddon(url) },
                                    onCheckAddonHealth = { url -> viewModel.checkAddonHealth(url) },
                                    onCheckAllAddonsHealth = { viewModel.checkAllAddonsHealth() },
                                    onRefreshAddons = {
                                        viewModel.refreshInstalledAddons(
                                            formatToast = { ok, total ->
                                                quernRes.getString(R.string.addons_refreshed_toast, ok, total)
                                            },
                                            emptyToast = quernRes.getString(R.string.addons_refresh_empty_toast)
                                        )
                                    },
                                    onToggleCatalogVisibility = { key -> viewModel.toggleCatalogVisibility(key) },
                                    onSetCatalogsVisible = { keys, visible -> viewModel.setCatalogsVisible(keys, visible) },
                                    onRefreshHome = { viewModel.refreshHome() },
                                    onShowToast = { viewModel.showToast(it) },
                                    onApplyPreset = { preset, label ->
                                        viewModel.applyDevicePreset(preset)
                                        viewModel.showToast(label)
                                    },
                                    onExportPortableCode = viewModel::exportPortableCode,
                                    onImportPortableCode = viewModel::importPortableCode,
                                    onExportSettingsCode = { viewModel.exportSettingsCode() },
                                    onExportSettingsJson = { viewModel.exportSettingsJson() },
                                    onImportSettingsCode = { viewModel.importSettingsCode(it) },
                                    onSaveDebridKey = { type, key -> viewModel.saveDebridKey(type, key) },
                                    onSaveMediaServer = { cfg, cb -> viewModel.saveMediaServer(cfg, cb) },
                                    onExitSettingsContent = { railFocusSyncSignal += 1 },
                                    onClearProfileHistory = viewModel::clearProfileWatchHistory,
                                    onDeleteMediaServer = { viewModel.deleteMediaServer(it) },
                                    onSaveTmdb = { key, lang -> viewModel.saveTmdbConfig(key, lang) },
                                    onStartTraktAuth = { id, sec -> viewModel.startTraktDeviceAuth(id, sec) },
                                    onConfirmTraktAuth = { id, sec -> viewModel.confirmTraktDeviceAuth(id, sec) },
                                    onDisconnectTrakt = { viewModel.disconnectTrakt() },
                                    onClearCache = {
                                        val appCtx = context.applicationContext
                                        appCtx.imageLoader.memoryCache?.clear()
                                        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                                            runCatching { appCtx.imageLoader.diskCache?.clear() }
                                            viewModel.showLocalizedToast(R.string.toast_cache_cleared)
                                        }
                                    },
                                    updateState = updateState,
                                    onCheckForUpdates = { viewModel.checkForUpdatesManual() },
                                    onDownloadAndInstallUpdate = { openerFocus ->
                                        updateDialogReturnFocus = openerFocus
                                        viewModel.downloadAndInstallUpdate(context)
                                    },
                                    onDismissUpdate = { viewModel.dismissUpdateBanner() },
                                    onOpenUnknownSourcesSettings = { viewModel.openUnknownSourcesSettings(context) },
                                    onLoadCurrentVersionNotes = { viewModel.loadCurrentVersionNotes() },
                                    onClearCurrentVersionNotes = { viewModel.clearCurrentVersionNotesState() },
                                    onDebugSimulatePostUpdate = if (com.quern.app.BuildConfig.DEBUG) {
                                        { viewModel.debugSimulatePostUpdate() }
                                    } else null,
                                    onOpenDiagnosticReport = { showDiagnosticReportDialog = true },
                                    onDebugSimulateCrash = if (com.quern.app.BuildConfig.DEBUG) {
                                        { viewModel.debugSimulateCrash() }
                                    } else null
                                )
                            }
                        }
                    }
                }
            }
        }

        val detailOverlay: @Composable () -> Unit = {
            if (showingDetail) {
                    val detailState by viewModel.detailState.collectAsState()
                    val detailItemId = detailState.detail?.item?.id.orEmpty()
                    val isFavFlow = remember(detailItemId) { viewModel.repository.observeIsFavorite(detailItemId) }
                    val isFav by isFavFlow.collectAsState(initial = false)
                    DisposableEffect(Unit) {
                        onDispose { viewModel.releasePluginSandbox() }
                    }
                    val watchedEpIds by viewModel.watchedEpisodeIds.collectAsState()
                    val watchedMovieIds by viewModel.watchedMovieIds.collectAsState()
                    val episodeProgressMap by viewModel.episodeProgressMap.collectAsState()
                    val baseContinueWatching by viewModel.continueWatching.collectAsState()
                    val detailSeriesCwCard = remember(detailState.detail, baseContinueWatching) {
                        val detailObj = detailState.detail
                        val detailItem = detailObj?.item
                        if (detailItem == null || !detailObj.isEpisodic) {
                            null
                        } else {
                            val key = OutTodayPolicy.canonicalSeriesKey(detailItem)
                            SeriesPlaybackPolicy.latestContinueWatchingCards(baseContinueWatching)
                                .firstOrNull { OutTodayPolicy.canonicalSeriesKey(it) == key }
                        }
                    }
                    DetailScreen(
                        state = detailState,
                        isFavorite = isFav,
                        isTv = isTv,
                        cardSize = settings.cardSize,
                        cardShape = settings.cardShape,
                        cardCorner = settings.cardCorner,
                        showPosterLabels = settings.showPosterLabels,
                        hideEpisodeSpoilers = settings.hideEpisodeSpoilers,
                        watchedEpisodeIds = watchedEpIds,
                        watchedMovieIds = watchedMovieIds,
                        episodeProgressMap = episodeProgressMap,
                        seriesContinueWatchingCard = detailSeriesCwCard,
                        pendingRestore = pendingDetailRestore,
                        restoreNonce = detailRestoreNonce,
                        onRestoreConsumed = { pendingDetailRestore = null },
                        playerReturnEpisodeId = detailPlayerReturnEpisodeId,
                        playerReturnNonce = detailPlayerReturnNonce,
                        onPlayerReturnConsumed = { detailPlayerReturnEpisodeId = null },
                        onRememberPlaybackOrigin = { epId -> detailPlayerReturnEpisodeId = epId },
                        onRegisterEntryFocus = { detailEntryFocus = it },
                        onBack = handleDetailBack,
                        onOpenRelatedItem = openRelatedDetail,
                        onRelatedItemLongClick = { recItem, snapshot ->
                            cardMenuRelatedSnapshot = snapshot
                            cardMenuTarget = CardActionTarget.Poster(recItem)
                        },
                        onToggleFavorite = { item -> viewModel.toggleFavorite(item, isFav) },
                        onToggleMovieWatched = { item, markWatched ->
                            viewModel.toggleMovieWatched(item, markWatched)
                        },
                        onToggleEpisodeWatched = { ep, markWatched ->
                            detailState.detail?.let { viewModel.toggleEpisodeWatched(it, ep, markWatched) }
                        },
                        onToggleSeasonWatched = { season, markWatched ->
                            detailState.detail?.let { viewModel.toggleSeasonWatched(it, season, markWatched) }
                        },
                        onToggleSeriesWatched = { markWatched ->
                            detailState.detail?.let { viewModel.toggleSeriesWatched(it, markWatched) }
                        },
                        onSelectSeason = { viewModel.selectSeason(it) },
                        onSelectEpisode = { viewModel.selectEpisode(it) },
                        onRetryLoadDetail = { viewModel.retryLoadDetail() },
                        sourceSelectionMode = settings.sourceSelectionMode,
                        onPlayStream = { stream, startOver -> viewModel.playStream(stream, startOver) },
                        onPlayBestSource = { startOver, onNoPlayable ->
                            viewModel.playBestSource(startOver = startOver, onNoPlayableSource = onNoPlayable)
                        },
                        onCancelBestSourceSearch = { viewModel.cancelBestSourceSearch() },
                        onCastClick = { personName, personId, castSnapshot ->
                            pendingCastReturn = CastReturnSnapshot(
                                detailEntry = castSnapshot,
                                originTab = currentTab
                            )
                            pendingDetailRestore = null
                            viewModel.closeDetail()
                            showingDetail = false
                            screenMemory.searchPendingRestore = null
                            // An actor page starts unfiltered.
                            screenMemory.searchTypeFilter = com.quern.app.ui.screens.SearchTypeFilter.ALL
                            viewModel.openCastResults(personName, personId)
                            currentTab = QuernTab.SEARCH
                        },
                        onDebugTestFailover = if (com.quern.app.BuildConfig.DEBUG) {
                            { onNoPlayable ->
                                viewModel.debugPlayWithBrokenFirstSource(context.getString(R.string.debug_failover_url), onNoPlayable)
                            }
                        } else {
                            null
                        }
                    )
            }
        }

        // Profile-specific light-painting or custom HTTPS background behind every page; pages are transparent on top.
        // In Safe Mode, render the plain default theme background with no profile background.
        if (isSafeMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.background)
            )
        } else {
            ProfileBackgroundLayer(
                profile = settings.activeProfile,
                palette = palette
            )
        }

        // Full-screen Home ambient backdrop above ProfileBackgroundLayer and below both the
        // transparent sidebar veil and page content so no vertical seam appears at the rail edge.
        val homeAmbientBackdrop = remember { MutableStateFlow(HomeAmbientBackdropState()) }
        RootHomeAmbientBackdrop(
            visible = !isSafeMode && !showingDetail && currentTab == QuernTab.HOME && openFolder == null,
            stateFlow = homeAmbientBackdrop
        )

        if (showDiagnosticReportDialog) {
            val companionSession by viewModel.companionSession.collectAsState()
            val reportText = remember(showDiagnosticReportDialog) {
                viewModel.buildDiagnosticReport(layoutClass)
            }
            DiagnosticReportDialog(
                reportText = reportText,
                isTv = isTv,
                diagnosticsCompanionUrl = viewModel.diagnosticsCompanionUrl,
                companionSession = companionSession,
                onRefreshCompanionSession = viewModel::refreshCompanionSession,
                onBindCompanionServer = viewModel::acquireCompanionServer,
                onUnbindCompanionServer = viewModel::releaseCompanionServer,
                onDismiss = { showDiagnosticReportDialog = false }
            )
        }

        val activeUpdateRelease = updateState.available
        val isUpdateDialogOpen = activeUpdateRelease != null && (
            updateState.downloadState is UpdateDownloadState.PermissionRequired ||
                updateState.downloadState is UpdateDownloadState.Downloading ||
                updateState.downloadState is UpdateDownloadState.Error
            )
        DialogFocusReturnEffect(
            isOpen = isUpdateDialogOpen,
            isTv = isTv,
            openerFocus = updateDialogReturnFocus
        )
        if (activeUpdateRelease != null && isUpdateDialogOpen) {
            UpdateFlowDialog(
                release = activeUpdateRelease,
                downloadState = updateState.downloadState,
                isTv = isTv,
                onAllowPermission = { viewModel.allowUnknownSourcesPermission() },
                onRetry = { viewModel.retryAppUpdate() },
                onCancel = { viewModel.cancelAppUpdate() }
            )
        }

        val contentFocusMemory = remember { ContentFocusMemory() }
        val inputModeManager = androidx.compose.ui.platform.LocalInputModeManager.current
        CompositionLocalProvider(LocalHomeAmbientBackdrop provides homeAmbientBackdrop) {
        if (layoutClass != QuernLayoutClass.COMPACT) {
    var handledSidebarFocusSignal by remember { mutableIntStateOf(0) }
            var contentHasFocus by remember { mutableStateOf(false) }
            val homeBackTarget = HomeBackRoutingPolicy.resolveTarget(
                showingDetail = showingDetail,
                currentTab = currentTab,
                hasOpenFolder = openFolder != null,
                contentFocused = contentHasFocus,
                sidebarFocused = !contentHasFocus
            )
            BackHandler(enabled = homeBackTarget == HomeBackTarget.MOVE_TO_SIDEBAR_HOME) {
                if (com.quern.app.BuildConfig.DEBUG) {
                    Log.d("QuernFocus", "BACK consumed=QuernApp.BackHandler(homeContent) before=home:content after=sidebar:HOME")
                }
                railFocusSyncSignal += 1
            }
            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = { SnackbarHost(snackbarHostState) }
            ) { innerPadding ->
                BoxWithConstraints(
                    modifier = Modifier.fillMaxSize().padding(innerPadding)
                ) {
                    val sidebarWidth = (maxWidth * 0.12f).coerceAtLeast(150.dp)
                    val underlyingVisible = DetailPlayerReturnPolicy.isUnderlyingTabFocusable(
                        showingDetail = showingDetail,
                        showingPlayer = activePlayback != null
                    )
                    // Keep the sidebar mounted in the Row while Details is open (hidden via alpha = 0f
                    // and focus-blocked inside each child focusGroup) so the tab pane keeps its exact
                    // width and LazyVerticalGrid never shifts scroll position on BACK from Details.
                    // Never put focusProperties directly on this Row without a focusGroup, or its
                    // properties leak onto QuernTvNavigationRail's focusGroup and trap sidebar focus.
                    val hiddenRailEnterAction: () -> FocusRequester = {
                        when (
                            DetailPlayerReturnPolicy.resolveHiddenTabEnterAction(
                                tabFocusable = underlyingVisible,
                                showingDetail = showingDetail,
                                detailEntryAttached = detailEntryFocus?.isAttached == true
                            )
                        ) {
                            HiddenTabEnterAction.ALLOW_DEFAULT -> FocusRequester.Default
                            HiddenTabEnterAction.REDIRECT_TO_DETAIL ->
                                detailEntryFocus?.destination() ?: FocusRequester.Cancel
                            HiddenTabEnterAction.CANCEL -> FocusRequester.Cancel
                        }
                    }
                    Row(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = if (underlyingVisible) 1f else 0f }
                    ) {
                        QuernTvNavigationRail(
                            currentTab = currentTab,
                            expandedWidth = sidebarWidth,
                            autoHide = settings.sidebarAutoHide,
                            isFocusable = underlyingVisible,
                            hiddenEnterAction = hiddenRailEnterAction,
                            activeProfile = settings.activeProfile,
                            onOpenProfiles = {
                                profilePickerIsLaunchGate = false
                                profilePickerAtLaunch = false
                                profilePickerOpen = true
                                profilePickerShownThisLaunch = true
                            },
                            hasSettingsUpdateDot = updateState.showSettingsDot,
                            focusSyncSignal = if (!showingDetail && railFocusSyncSignal != handledSidebarFocusSignal) {
                                railFocusSyncSignal
                            } else 0,
                            onFocusSyncHandled = { handledSidebarFocusSignal = it },
                            requestInitialFocus = isTv && !showingDetail && !screenMemory.initialRailFocused &&
                                !screenMemory.hasPendingRestore(currentTab),
                            onInitialFocusDone = { screenMemory.initialRailFocused = true },
                            onExitToContent = {
                                if (settings.sidebarAutoHide && isTv) {
                                    contentFocusMemory.restoreRemembered() || run {
                                        screenMemory.requestRestoreForTab(currentTab)
                                        screenMemory.hasPendingRestore(currentTab) || contentFocusMemory.restore()
                                    }
                                } else {
                                    contentFocusMemory.restore()
                                }
                            },
                            onBackToHome = if (currentTab != QuernTab.HOME) {
                                {
                                    currentTab = QuernTab.HOME
                                    railFocusSyncSignal += 1
                                }
                            } else null,
                            onBackExitApp = if (currentTab == QuernTab.HOME) {
                                { (context as? android.app.Activity)?.finish() }
                            } else null,
                            onSelectTab = { tab ->
                                currentTab = tab
                                if (com.quern.app.ui.components.TvTextFieldPolicy.shouldFocusSearchFieldOnSidebarOk(
                                        isTvDevice = isTvHardware(context),
                                        isSearchTab = tab == QuernTab.SEARCH
                                    )
                                ) {
                                    // Entering content restores the remembered card first; OK on Search means the field.
                                    contentFocusMemory.forgetRemembered()
                                    searchFieldEntryNonce += 1
                                }
                            }
                        )
                        Box(
                            Modifier.weight(1f).fillMaxHeight().clipToBounds()
                                .onFocusChanged { contentHasFocus = it.hasFocus }
                                .onKeyEvent { ev ->
                                    if (ev.key != Key.Back && ev.key != Key.Escape) return@onKeyEvent false
                                    val target = HomeBackRoutingPolicy.resolveTarget(
                                        showingDetail = showingDetail,
                                        currentTab = currentTab,
                                        hasOpenFolder = openFolder != null,
                                        contentFocused = true,
                                        sidebarFocused = false
                                    )
                                    if (target != HomeBackTarget.MOVE_TO_SIDEBAR_HOME) return@onKeyEvent false
                                    if (ev.type == KeyEventType.KeyDown) {
                                        if (com.quern.app.BuildConfig.DEBUG) {
                                            Log.d("QuernFocus", "BACK_DOWN consumed=HomeContent.onKeyEvent before=home:content")
                                        }
                                        true
                                    } else if (ev.type == KeyEventType.KeyUp) {
                                        if (com.quern.app.BuildConfig.DEBUG) {
                                            Log.d("QuernFocus", "BACK_UP consumed=HomeContent.onKeyEvent before=home:content after=sidebar:HOME")
                                        }
                                        railFocusSyncSignal += 1
                                        true
                                    } else false
                                }
                                .restoreLastContentFocus(contentFocusMemory) {
                                    layoutClass == QuernLayoutClass.WIDE &&
                                        (currentTab == QuernTab.SETTINGS || currentTab == QuernTab.DISCOVER) &&
                                        inputModeManager.inputMode == androidx.compose.ui.input.InputMode.Touch
                                }
                        ) {
                            CompositionLocalProvider(LocalContentFocusMemory provides contentFocusMemory) {
                                tabContent()
                            }
                        }
                    }
                    detailOverlay()
                }
            }
        } else {
            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets.statusBars,
                snackbarHost = { SnackbarHost(snackbarHostState) }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    tabContent()
                    detailOverlay()
                    if (!showingDetail) {
                        QuernFloatingPhoneDock(
                            currentTab = currentTab,
                            hasSettingsUpdateDot = updateState.showSettingsDot,
                            onSelectTab = { currentTab = it },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(horizontal = 6.dp, vertical = 14.dp)
                        )
                    }
                }
            }
        }
        }

        val isHomeVisible = !profilePickerOpen && !singleProfilePinRequired &&
            activePlayback == null &&
            !showingDetail &&
            currentTab == QuernTab.HOME &&
            pendingDeviceLink == null

        var pendingCardMenuFocusReturn by remember { mutableStateOf(false) }
        val appWindowInfo = LocalWindowInfo.current
        LaunchedEffect(cardMenuTarget == null, pendingCardMenuFocusReturn, appWindowInfo.isWindowFocused) {
            if (cardMenuTarget != null || !pendingCardMenuFocusReturn || !appWindowInfo.isWindowFocused) {
                return@LaunchedEffect
            }
            withFrameNanos { }
            delay(50L)
            if (cardMenuTarget == null && pendingCardMenuFocusReturn) {
                pendingCardMenuFocusReturn = false
                if (isTv && !contentFocusMemory.restoreRemembered()) {
                    contentFocusMemory.restore()
                }
            }
        }

        cardMenuTarget?.let { target ->
            // Read favorite & watched sets only while the menu is open (zero per-card reads).
            val favoriteIds by viewModel.favoriteIds.collectAsState()
            val watchedMovieIds by viewModel.watchedMovieIds.collectAsState()
            val detailItem = when (target) {
                is CardActionTarget.Poster -> target.item
                is CardActionTarget.ContinueWatching -> SeriesPlaybackPolicy.continueWatchingDetailItem(target.progress)
            }
            val isFav = CardActionMenuPolicy.isFavoriteItem(detailItem, favoriteIds)
            val isWatched = WatchedPolicy.isMovieWatched(detailItem, watchedMovieIds)
            val actions = when (target) {
                is CardActionTarget.Poster -> CardActionMenuPolicy.actionsForPoster(target.item, isFav, isWatched)
                is CardActionTarget.ContinueWatching -> CardActionMenuPolicy.actionsForContinueWatching(target.progress, isFav)
            }
            val dismissMenuAndRestoreFocus = {
                cardMenuTarget = null
                cardMenuRelatedSnapshot = null
                if (isTv) {
                    pendingCardMenuFocusReturn = true
                }
            }
            val scheduleCwRemovalFocus: (WatchProgress, Int) -> Unit = { removedProgress, removedIdx ->
                val removedTitleId = SeriesPlaybackPolicy.continueWatchingTitleId(removedProgress)
                val remaining = SeriesPlaybackPolicy.latestContinueWatchingCards(viewModel.continueWatching.value)
                    .filterNot { SeriesPlaybackPolicy.continueWatchingTitleId(it) == removedTitleId }
                val rows = viewModel.homeRows.value
                when (
                    val focusTarget = CardActionMenuPolicy.focusTargetAfterContinueWatchingRemoval(
                        remainingCards = remaining,
                        removedIndex = removedIdx,
                        hasNextRow = rows.isNotEmpty()
                    )
                ) {
                    is ContinueWatchingRemovalFocusTarget.CardAt -> {
                        screenMemory.recordHomeTarget(HOME_ROW_CONTINUE, focusTarget.cardKey, focusTarget.index)
                        screenMemory.requestHomeRestore()
                    }
                    ContinueWatchingRemovalFocusTarget.NextRowFirstCard -> {
                        val firstRow = rows.firstOrNull { it.items.isNotEmpty() }
                        val firstItem = firstRow?.items?.firstOrNull()
                        if (firstRow != null && firstItem != null) {
                            screenMemory.recordHomeTarget(
                                firstRow.id,
                                "${firstRow.id}_${firstItem.type}_${firstItem.id}",
                                0
                            )
                            screenMemory.requestHomeRestore()
                        }
                    }
                    ContinueWatchingRemovalFocusTarget.None -> Unit
                }
            }
            CardActionMenuDialog(
                title = CardActionMenuPolicy.dialogTitle(target),
                actions = actions,
                onDismiss = dismissMenuAndRestoreFocus,
                onAction = { action ->
                    val relatedSnapshot = cardMenuRelatedSnapshot
                    cardMenuTarget = null
                    cardMenuRelatedSnapshot = null
                    when (action) {
                        CardMenuAction.RESUME -> {
                            val cw = (target as? CardActionTarget.ContinueWatching)?.progress ?: return@CardActionMenuDialog
                            if (!viewModel.resumeWatchProgress(cw)) {
                                openItemDetail(SeriesPlaybackPolicy.continueWatchingDetailItem(cw))
                            }
                        }
                        CardMenuAction.OPEN_DETAILS -> {
                            if (relatedSnapshot != null && target is CardActionTarget.Poster) {
                                openRelatedDetail(target.item, relatedSnapshot)
                            } else {
                                openItemDetail(detailItem)
                            }
                        }
                        CardMenuAction.ADD_FAVORITE -> {
                            viewModel.toggleFavorite(detailItem, currentlyFavorite = false)
                            if (isTv) pendingCardMenuFocusReturn = true
                        }
                        CardMenuAction.REMOVE_FAVORITE -> {
                            viewModel.toggleFavorite(detailItem, currentlyFavorite = true)
                            if (isTv) pendingCardMenuFocusReturn = true
                        }
                        CardMenuAction.MARK_WATCHED -> {
                            when (target) {
                                is CardActionTarget.Poster -> {
                                    viewModel.toggleMovieWatched(target.item, markWatched = true)
                                    if (isTv) pendingCardMenuFocusReturn = true
                                }
                                is CardActionTarget.ContinueWatching -> {
                                    viewModel.markContinueWatchingWatched(target.progress) { stayedInCw ->
                                        if (stayedInCw) {
                                            screenMemory.recordHomeTarget(
                                                HOME_ROW_CONTINUE,
                                                SeriesPlaybackPolicy.continueWatchingCardKey(target.progress),
                                                0
                                            )
                                            screenMemory.requestHomeRestore()
                                        } else {
                                            scheduleCwRemovalFocus(target.progress, target.indexInRow)
                                        }
                                    }
                                }
                            }
                        }
                        CardMenuAction.MARK_UNWATCHED -> {
                            if (target is CardActionTarget.Poster) {
                                viewModel.toggleMovieWatched(target.item, markWatched = false)
                                if (isTv) pendingCardMenuFocusReturn = true
                            }
                        }
                        CardMenuAction.REMOVE_FROM_CONTINUE_WATCHING -> {
                            val cw = target as? CardActionTarget.ContinueWatching ?: return@CardActionMenuDialog
                            scheduleCwRemovalFocus(cw.progress, cw.indexInRow)
                            viewModel.removeFromContinueWatching(cw.progress)
                        }
                    }
                }
            )
        }
        var homeShownForPostUpdate by remember { mutableStateOf(false) }
        LaunchedEffect(isHomeVisible) {
            if (isHomeVisible) {
                withFrameNanos { }
                delay(250L)
                homeShownForPostUpdate = true
            } else {
                homeShownForPostUpdate = false
            }
        }
        if (isHomeVisible && homeShownForPostUpdate) {
            val postUpdate = updateState.pendingPostUpdate
            if (postUpdate != null) {
                val isAr = LocalLayoutDirection.current == LayoutDirection.Rtl
                val sections = remember(postUpdate, isAr) {
                    parseReleaseEntries(postUpdate.entries, isAr)
                }
                if (sections.isEmpty()) {
                    LaunchedEffect(postUpdate) { viewModel.consumePostUpdateNotes() }
                } else {
                    WhatsNewDialog(
                        version = postUpdate.version,
                        sections = sections,
                        isTv = isTv,
                        primaryLabel = qString(R.string.common_ok),
                        secondaryLabel = null,
                        onPrimary = { viewModel.consumePostUpdateNotes() },
                        onDismiss = { viewModel.consumePostUpdateNotes() }
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun RootHomeAmbientBackdrop(
    visible: Boolean,
    stateFlow: StateFlow<HomeAmbientBackdropState>
) {
    if (!visible) return
    val state by stateFlow.collectAsState()
    AmbientBlurredBackdrop(imageUrl = state.imageUrl, alpha = state.alpha)
}

@Composable
private fun tabLabel(tab: QuernTab): String {
    val s = LocalQuernStrings.current
    return when (tab) {
        QuernTab.HOME -> s.navHome
        QuernTab.DISCOVER -> s.navDiscover
        QuernTab.SEARCH -> s.navSearch
        QuernTab.LIBRARY -> s.navLibrary
        QuernTab.SETTINGS -> s.navSettings
    }
}

@Composable
fun QuernTvTopNavBar(
    currentTab: QuernTab,
    hasSettingsUpdateDot: Boolean = false,
    focusSyncSignal: Int = 0,
    requestInitialFocus: Boolean = true,
    onInitialFocusDone: () -> Unit = {},
    onSelectTab: (QuernTab) -> Unit
) {
    val palette = LocalQuernPalette.current
    val tabRequesters = remember { QuernTab.entries.associateWith { FocusRequester() } }
    LaunchedEffect(Unit) {
        if (requestInitialFocus) {
            runCatching { tabRequesters[currentTab]?.requestFocus() }
            onInitialFocusDone()
        }
    }
    LaunchedEffect(focusSyncSignal) {
        if (focusSyncSignal > 0) {
            runCatching { tabRequesters[currentTab]?.requestFocus() }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            QuernBrandMark(size = 20.dp)
            Spacer(Modifier.width(7.dp))
            Text(
                text = "QUERN",
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.4.sp
            )
        }

        Surface(
            color = palette.glassSurface,
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier.glossySheen(palette.isGlossy, cornerRadius = 999.dp, intensity = 0.9f)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                QuernTab.entries.forEach { tab ->
                    var focused by remember { mutableStateOf(false) }
                    val selected = tab == currentTab
                    val label = tabLabel(tab)

                    val scale by animateFloatAsState(
                        targetValue = if (focused) 1.03f else 1f,
                        animationSpec = tween(150, easing = FastOutSlowInEasing),
                        label = "topTabScale"
                    )
                    val focusedPillFill = lerp(Color(0xFF141824), palette.accent, 0.28f)
                    val selectedPillFill = lerp(Color(0xFF141824), palette.accent, 0.12f).copy(alpha = 0.80f)
                    val bg by animateColorAsState(
                        targetValue = when {
                            focused -> focusedPillFill
                            selected -> selectedPillFill
                            else -> Color.Transparent
                        },
                        animationSpec = tween(150, easing = FastOutSlowInEasing),
                        label = "topTabBg"
                    )

                    Row(
                        modifier = Modifier
                            .graphicsLayer { scaleX = scale; scaleY = scale }
                            .focusRequester(tabRequesters.getValue(tab))
                            .clip(RoundedCornerShape(999.dp))
                            .background(bg)
                            .border(
                                width = when {
                                    focused -> 1.5.dp
                                    selected -> 1.dp
                                    else -> 0.dp
                                },
                                color = when {
                                    focused -> palette.accent.copy(alpha = 0.78f)
                                    selected -> palette.accent.copy(alpha = 0.28f)
                                    else -> Color.Transparent
                                },
                                shape = RoundedCornerShape(999.dp)
                            )
                            .tvClickable(
                                onFocusChangedState = { focused = it },
                                onClick = { onSelectTab(tab) }
                            )
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box {
                            Icon(tab.icon.vector(selected), contentDescription = label, tint = Color.Unspecified, modifier = Modifier.size(18.dp))
                            if (tab == QuernTab.SETTINGS && hasSettingsUpdateDot) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(LumaGreen)
                                )
                            }
                        }
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = label,
                            color = if (focused) Color.White else if (selected) LumaTextPrimary else LumaTextSecondary,
                            fontSize = 13.sp,
                            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun QuernFloatingPhoneDock(
    currentTab: QuernTab,
    modifier: Modifier = Modifier,
    hasSettingsUpdateDot: Boolean = false,
    onSelectTab: (QuernTab) -> Unit,
) {
    val palette = LocalQuernPalette.current
    Surface(
        color = palette.glassSurface.copy(alpha = 0.88f),
        shape = RoundedCornerShape(999.dp),
        shadowElevation = 16.dp,
        modifier = modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .glossySheen(palette.isGlossy, cornerRadius = 999.dp, intensity = 0.85f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            QuernTab.entries.forEach { tab ->
                val selected = tab == currentTab
                val label = tabLabel(tab)
                val selectedPillBg = lerp(Color(0xFF141824), palette.accent, 0.28f)
                val bg by animateColorAsState(
                    targetValue = if (selected) selectedPillBg else Color.Transparent,
                    animationSpec = tween(150),
                    label = "dockBg"
                )
                Box(
                    modifier = Modifier
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(bg)
                        .then(
                            if (selected) Modifier.border(1.dp, palette.accent.copy(alpha = 0.65f), RoundedCornerShape(999.dp))
                            else Modifier
                        )
                        .clickable(interactionSource = rememberSoundInteractions(), indication = LocalIndication.current) { onSelectTab(tab) }
                        .padding(horizontal = if (selected) 8.dp else 4.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box {
                            Icon(
                                imageVector = tab.icon.vector(selected),
                                contentDescription = label,
                                tint = Color.Unspecified,
                                modifier = Modifier.size(20.dp)
                            )
                            if (tab == QuernTab.SETTINGS && hasSettingsUpdateDot) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(LumaGreen)
                                )
                            }
                        }
                        if (selected) {
                            Text(
                                text = label,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * When focus enters the content area from outside (DPAD_RIGHT from the rail), put it back on
 * the exact item that had it before. Falls back to normal geometric search if that item is gone.
 */
private fun Modifier.restoreLastContentFocus(memory: ContentFocusMemory, directTouch: () -> Boolean): Modifier = this
    .focusProperties {
        // A tapped field already has a target. Restoring the group here cancels its focus request.
        enter = { if (!directTouch() && memory.restore()) FocusRequester.Cancel else FocusRequester.Default }
    }
    .focusGroup()

private val RailItemShape = RoundedCornerShape(14.dp)

@Composable
fun QuernTvNavigationRail(
    currentTab: QuernTab,
    modifier: Modifier = Modifier,
    expandedWidth: Dp = 150.dp,
    autoHide: Boolean = false,
    isFocusable: Boolean = true,
    hiddenEnterAction: (() -> FocusRequester)? = null,
    activeProfile: UserProfile? = null,
    onOpenProfiles: (() -> Unit)? = null,
    hasSettingsUpdateDot: Boolean = false,
    focusSyncSignal: Int = 0,
    onFocusSyncHandled: (Int) -> Unit = {},
    requestInitialFocus: Boolean = true,
    onInitialFocusDone: () -> Unit = {},
    onExitToContent: (() -> Boolean)? = null,
    onBackToHome: (() -> Unit)? = null,
    onBackExitApp: (() -> Unit)? = null,
    onSelectTab: (QuernTab) -> Unit
) {
    val palette = LocalQuernPalette.current
    val toContentKey = if (LocalLayoutDirection.current == LayoutDirection.Rtl) {
        Key.DirectionLeft
    } else {
        Key.DirectionRight
    }
    // One requester per tab so focus entering the rail lands on the selected tab, not the geometrically nearest one
    val tabFocusRequesters = remember { QuernTab.entries.associateWith { FocusRequester() } }
    val profileFocusRequester = remember { FocusRequester() }
    val firstItemFocusRequester = tabFocusRequesters.getValue(currentTab)
    val latestTab by rememberUpdatedState(currentTab)
    var railHasFocus by remember { mutableStateOf(false) }
    val expanded = !autoHide || railHasFocus
    val width by animateDpAsState(
        targetValue = if (expanded) expandedWidth else minOf(expandedWidth, 72.dp),
        animationSpec = tween(durationMillis = 180),
        label = "sidebarWidth"
    )

    LaunchedEffect(Unit) {
        if (requestInitialFocus) {
            runCatching { firstItemFocusRequester.requestFocus() }
            onInitialFocusDone()
        }
    }

    // Keep rail focus aligned with the active tab when switching tabs programmatically (e.g. BACK to Home).
    LaunchedEffect(currentTab) {
        if (railHasFocus) {
            runCatching { tabFocusRequesters.getValue(currentTab).requestFocus() }
        }
    }
    LaunchedEffect(focusSyncSignal) {
        if (focusSyncSignal > 0) {
            delay(50L)
            runCatching { tabFocusRequesters.getValue(latestTab).requestFocus() }
            onFocusSyncHandled(focusSyncSignal)
        }
    }

    val hasProfileButton = activeProfile != null && onOpenProfiles != null

    val isAmoled = palette.amoled
    val isNonTvWide = LocalQuernLayout.current == QuernLayoutClass.WIDE
    Box(
        modifier = modifier
            .layout { measurable, constraints ->
                // Read the animated width during measurement, leaving rail composition stable.
                val px = width.roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
                val rail = measurable.measure(constraints.copy(minWidth = px, maxWidth = px))
                layout(rail.width, rail.height) { rail.placeRelative(0, 0) }
            }
            .fillMaxHeight()
            .drawWithCache {
                if (isAmoled) {
                    onDrawBehind { drawRect(Color.Black) }
                } else {
                    val isRtl = layoutDirection == LayoutDirection.Rtl
                    val veil = Brush.horizontalGradient(
                        colorStops = if (!expanded) {
                            arrayOf(
                                0.0f to Color.Black.copy(alpha = 0.22f),
                                0.55f to Color.Black.copy(alpha = 0.06f),
                                1.0f to Color.Transparent
                            )
                        } else {
                            arrayOf(
                                0.0f to Color.Black.copy(alpha = 0.42f),
                                0.62f to Color.Black.copy(alpha = 0.14f),
                                1.0f to Color.Transparent
                            )
                        },
                        startX = if (isRtl) size.width else 0f,
                        endX = if (isRtl) 0f else size.width
                    )
                    onDrawBehind { drawRect(veil) }
                }
            }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == toContentKey) {
                    onExitToContent?.invoke() == true
                } else {
                    false
                }
            }
            .onKeyEvent { ev ->
                if (ev.key != Key.Back && ev.key != Key.Escape) return@onKeyEvent false
                when {
                    onBackToHome != null -> {
                        if (ev.type == KeyEventType.KeyDown) {
                            if (com.quern.app.BuildConfig.DEBUG) {
                                Log.d("QuernFocus", "BACK_DOWN consumed=SidebarRail.onKeyEvent before=sidebar:$latestTab")
                            }
                            true
                        } else if (ev.type == KeyEventType.KeyUp) {
                            if (com.quern.app.BuildConfig.DEBUG) {
                                Log.d("QuernFocus", "BACK_UP consumed=SidebarRail.onKeyEvent before=sidebar:$latestTab after=tab:HOME")
                            }
                            onBackToHome()
                            true
                        } else false
                    }
                    onBackExitApp != null -> {
                        if (ev.type == KeyEventType.KeyDown) {
                            if (com.quern.app.BuildConfig.DEBUG) {
                                Log.d("QuernFocus", "BACK_DOWN consumed=SidebarRail.onKeyEvent before=sidebar:HOME")
                            }
                            true
                        } else if (ev.type == KeyEventType.KeyUp) {
                            if (com.quern.app.BuildConfig.DEBUG) {
                                Log.d("QuernFocus", "BACK_UP consumed=SidebarRail.onKeyEvent before=sidebar:HOME after=exitApp")
                            }
                            onBackExitApp()
                            true
                        } else false
                    }
                    else -> false
                }
            }
            .focusProperties {
                if (!isFocusable) canFocus = false
                enter = {
                    if (isFocusable) {
                        tabFocusRequesters.getValue(latestTab)
                    } else {
                        hiddenEnterAction?.invoke() ?: FocusRequester.Cancel
                    }
                }
            }
            .onFocusChanged { railHasFocus = it.hasFocus }
            .focusGroup()
            .then(if (isNonTvWide) Modifier.statusBarsPadding() else Modifier)
            .padding(top = 13.dp, bottom = 16.dp, start = 10.dp, end = 10.dp)
    ) {
        // Always-visible brand mark aligned horizontally with the Hero top bar pills & tab icons below
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(if (expanded) Alignment.TopStart else Alignment.TopCenter)
                .padding(start = if (expanded) 11.dp else 0.dp)
        ) {
            QuernBrandMark(size = 22.dp)
            if (expanded) {
                Spacer(Modifier.width(9.dp))
                Text(
                    text = "QUERN",
                    color = palette.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 2.2.sp,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier
                )
            }
        }

        // Keep the tab targets mounted while focus moves between sidebar and content, centred vertically.
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.Start
        ) {
            val lastTab = QuernTab.entries.last()
            QuernTab.entries.forEach { tab ->
                var focused by remember { mutableStateOf(false) }
                val selected = currentTab == tab
                val label = tabLabel(tab)

                val railScale by animateFloatAsState(
                    targetValue = if (focused) 1.02f else 1f,
                    animationSpec = tween(150, easing = FastOutSlowInEasing),
                    label = "railTabScale"
                )
                val itemTint = when {
                    focused -> Color.White
                    selected -> LumaTextPrimary
                    else -> Color.White.copy(alpha = 0.80f)
                }
                val itemFill = when {
                    focused -> lerp(Color(0xFF141824), palette.accent, 0.28f)
                    selected -> lerp(Color(0xFF141824), palette.accent, 0.12f).copy(alpha = 0.80f)
                    else -> Color.Transparent
                }
                val itemBorder = when {
                    focused -> palette.accent.copy(alpha = 0.78f)
                    selected -> palette.accent.copy(alpha = 0.28f)
                    else -> Color.Transparent
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .graphicsLayer { scaleX = railScale; scaleY = railScale }
                        .focusRequester(tabFocusRequesters.getValue(tab))
                        .then(
                            if (tab == lastTab && hasProfileButton) {
                                Modifier.focusProperties { down = profileFocusRequester }
                            } else Modifier
                        )
                        .clip(RailItemShape)
                        .background(itemFill)
                        .border(
                            if (focused) 1.5.dp else 1.dp,
                            itemBorder,
                            RailItemShape
                        )
                        .tvClickable(
                            onFocusChangedState = { focused = it },
                            onClick = { onSelectTab(tab) }
                        )
                        .padding(horizontal = if (expanded) 12.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (expanded) Arrangement.Start else Arrangement.Center
                ) {
                    Box {
                        Icon(
                            imageVector = tab.icon.vector(selected),
                            contentDescription = if (expanded) null else label,
                            tint = Color.Unspecified,
                            modifier = Modifier.size(22.dp)
                        )
                        if (tab == QuernTab.SETTINGS && hasSettingsUpdateDot) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(LumaGreen)
                            )
                        }
                    }
                    if (expanded) {
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = label,
                            color = itemTint,
                            fontSize = 15.sp,
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 17.sp,
                            maxLines = 2,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Active profile, pinned bottom-left: reached with DOWN from the last tab; one press opens "Who's watching?".
        if (activeProfile != null && onOpenProfiles != null) {
            var profileFocused by remember { mutableStateOf(false) }
            val profileLabel = qString(R.string.profile_picker_title)
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .heightIn(min = 60.dp)
                    .then(if (expanded) Modifier else Modifier.semantics { contentDescription = profileLabel })
                    .focusRequester(profileFocusRequester)
                    .focusProperties { up = tabFocusRequesters.getValue(QuernTab.entries.last()) }
                    .clip(RailItemShape)
                    .background(if (profileFocused) palette.accent else palette.accent.copy(alpha = 0.12f))
                    .then(
                        if (profileFocused) Modifier.border(1.75.dp, palette.focusRing.copy(alpha = 0.95f), RailItemShape)
                        else Modifier.border(1.dp, palette.accent.copy(alpha = 0.30f), RailItemShape)
                    )
                    .tvClickable(
                        onFocusChangedState = { profileFocused = it },
                        onClick = onOpenProfiles
                    )
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (expanded) Arrangement.Start else Arrangement.Center
            ) {
                ProfileAvatarCircle(activeProfile, size = 28.dp, fontSizeSp = 11f)
                if (expanded) {
                    Spacer(Modifier.width(5.dp))
                    Column(Modifier.weight(1f)) {
                        val profileTint = if (profileFocused) palette.onAccent else Color.White
                        Text(
                            text = activeProfile.name,
                            color = profileTint,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = qString(R.string.profile_picker_title),
                            color = if (profileFocused) palette.onAccent.copy(alpha = 0.78f) else palette.accent.copy(alpha = 0.85f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
