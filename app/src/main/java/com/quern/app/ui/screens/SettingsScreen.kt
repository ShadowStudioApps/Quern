package com.quern.app.ui.screens

import com.quern.app.ui.components.LocalUiSounds
import com.quern.app.ui.components.GemIcon
import com.quern.app.ui.components.vector
import com.quern.app.ui.components.compactTouchTarget
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.quern.app.data.ReleaseAlertHelper
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.animateScrollBy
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
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Face
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import com.quern.app.ui.components.QuernAlertDialog as AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import com.quern.app.ui.components.QuernFocusTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import kotlin.math.ceil
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quern.app.BuildConfig
import com.quern.app.R
import com.quern.app.domain.model.MaxResolutionCap
import com.quern.app.domain.model.PreferredQuality
import com.quern.app.domain.model.SourceSelectionMode
import com.quern.app.ui.components.QuernAlertDialog
import com.quern.app.ui.components.TvMultilineOutlinedTextField
import com.quern.app.ui.components.tvTextFieldFocusEscape
import com.quern.app.data.addons.AddonHealthResult
import com.quern.app.data.companion.CompanionSessionState
import com.quern.app.ui.components.QuernCompanionSignInCard
import com.quern.app.data.local.PinHasher
import com.quern.app.data.local.PinMigrationState
import com.quern.app.data.servers.ServerTestResult
import com.quern.app.data.update.CurrentVersionNotesState
import com.quern.app.data.update.ManualCheckResult
import com.quern.app.data.update.UpdateDownloadState
import com.quern.app.data.update.UpdateErrorKind
import com.quern.app.data.update.UpdateUiState

import com.quern.app.domain.model.HomeRowDescriptor
import com.quern.app.domain.model.withCrystalTheme
import com.quern.app.ui.components.ProfileBackgroundSurface
import com.quern.app.domain.model.AppFontChoice
import com.quern.app.domain.model.AppLanguage
import com.quern.app.domain.model.AppSettings
import com.quern.app.domain.model.AppThemePreset
import com.quern.app.domain.model.AudioLanguage
import com.quern.app.domain.model.BufferProfile
import com.quern.app.domain.model.CardCornerPreset
import com.quern.app.domain.model.CardShapePreset
import com.quern.app.domain.model.CardSizePreset
import com.quern.app.domain.model.ContinueWatchingAction
import com.quern.app.domain.model.ContinueWatchingSort
import com.quern.app.domain.model.DebridAccountStatus
import com.quern.app.domain.model.DebridServiceType
import com.quern.app.domain.model.DefaultAspectMode
import com.quern.app.domain.model.FontScalePreset
import com.quern.app.domain.model.InstalledAddon
import com.quern.app.domain.model.MediaServerConfig
import com.quern.app.domain.model.NavigationStyle
import com.quern.app.domain.model.PlayerEngine
import com.quern.app.domain.model.QuernDevicePreset
import com.quern.app.domain.model.SubtitleLanguage
import com.quern.app.domain.model.SubtitleSize
import com.quern.app.domain.model.TmdbConfig
import com.quern.app.domain.model.TraktAuthState
import com.quern.app.domain.model.TraktDeviceCode
import com.quern.app.domain.model.UiModeOverride
import com.quern.app.domain.model.UpdateChannel
import com.quern.app.domain.model.UserProfile
import com.quern.app.domain.model.buildDefaultHomeRowDescriptors
import com.quern.app.player.ExternalPlayerHelper
import com.quern.app.ui.DialogFocusReturnEffect
import com.quern.app.ui.ScreenMemory
import com.quern.app.ui.SettingsRowFocusScope
import com.quern.app.ui.components.LocalContentFocusMemory
import com.quern.app.ui.components.LocalQuernLayout
import com.quern.app.ui.rememberSettingsControlFocus
import com.quern.app.ui.components.ProfileAvatarCircle
import com.quern.app.ui.components.ProfileAvatarGrid
import com.quern.app.ui.components.ProfileAvatarWithBadges
import com.quern.app.ui.components.QrCodeCard
import com.quern.app.ui.components.QuernLayoutClass
import com.quern.app.ui.components.SelectedCheckBadge
import com.quern.app.ui.components.WhatsNewDialog
import com.quern.app.ui.components.buildReleaseNotesPreview
import com.quern.app.ui.components.AppIconGrid
import com.quern.app.ui.components.isTvHardware
import com.quern.app.ui.components.parseAvailableUpdateNotes
import com.quern.app.ui.components.parseReleaseEntries
import com.quern.app.ui.components.quernSwitchColors
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import com.quern.app.ui.components.TvTextFieldPolicy
import com.quern.app.ui.components.TvTextFieldState
import com.quern.app.ui.components.SafeFocusRequester
import com.quern.app.ui.components.safeFocusRequester
import com.quern.app.ui.components.tvClickable
import com.quern.app.ui.theme.LocalQuernPalette
import com.quern.app.ui.theme.LocalQuernStrings
import com.quern.app.ui.theme.LumaGreen
import com.quern.app.ui.theme.LumaRed
import com.quern.app.ui.theme.LumaTextPrimary
import com.quern.app.ui.theme.LumaTextSecondary
import com.quern.app.ui.theme.frostedSheen
import com.quern.app.ui.theme.qPlural
import com.quern.app.ui.theme.qString
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.UUID

enum class SettingsGroup(val icon: GemIcon) {
    ACCOUNT(GemIcon.ACCOUNT),
    PROFILE(GemIcon.PROFILE),
    ADDONS(GemIcon.ADDONS),
    APPEARANCE(GemIcon.APPEARANCE),
    LAYOUT(GemIcon.LAYOUT),
    PLAYBACK(GemIcon.PLAYBACK),
    INTEGRATIONS(GemIcon.INTEGRATIONS),
    ADVANCED(GemIcon.ADVANCED),
    ABOUT(GemIcon.ABOUT);

    companion object {
        fun fromStoredKey(key: String): SettingsGroup = when (key) {
            "ACCOUNTS_SYNC" -> ACCOUNT
            "PROFILES" -> PROFILE
            "SUBTITLES" -> PLAYBACK
            "SYSTEM" -> ABOUT
            else -> entries.firstOrNull { it.name == key } ?: ACCOUNT
        }
    }
}

enum class SettingsSubPage {
    NONE,
    ACCOUNT,
    INTEGRATION_HUB,
    PROFILES,
    MEDIA_SERVERS,
    INTEGRATIONS,
    TRACKING,
    HOME_ROW_ORDER,
    COLLECTIONS,
    PLUGINS,
    SOURCE_ORDER
}

private data class SettingsSearchEntry(
    val title: String,
    val keywords: String,
    val group: SettingsGroup,
    val subPage: SettingsSubPage = SettingsSubPage.NONE,
    val row: Int? = null
)

private fun isGroupModified(
    group: SettingsGroup,
    settings: AppSettings,
    isTvDevice: Boolean,
    showsSidebar: Boolean
): Boolean {
    val d = AppSettings()
    return when (group) {
        SettingsGroup.ADDONS -> settings.hiddenCatalogKeys != d.hiddenCatalogKeys
        SettingsGroup.APPEARANCE -> settings.theme != d.theme ||
            settings.amoledPureBlack != d.amoledPureBlack || settings.fontChoice != d.fontChoice ||
            settings.fontScale != d.fontScale || settings.screenScalePercent != d.screenScalePercent ||
            settings.language != d.language || settings.appIcon != d.appIcon ||
            settings.activeProfile.backgroundKey?.let { it != settings.theme.backgroundKey } == true ||
            settings.activeProfile.backgroundUrl != null
        SettingsGroup.LAYOUT -> (showsSidebar && settings.sidebarAutoHide != isTvDevice) ||
            settings.showHeroBanner != d.showHeroBanner ||
            settings.showPosterLabels != d.showPosterLabels || settings.showRatingBadges != d.showRatingBadges ||
            settings.hideUnreleasedContent != d.hideUnreleasedContent ||
            settings.showContinueWatching != d.showContinueWatching ||
            settings.continueWatchingSort != d.continueWatchingSort ||
            settings.continueWatchingAction != d.continueWatchingAction ||
            settings.hideEpisodeSpoilers != d.hideEpisodeSpoilers ||
            settings.cardSize != d.cardSize || settings.cardShape != d.cardShape ||
            settings.cardCorner != d.cardCorner || settings.uiModeOverride != d.uiModeOverride ||
            settings.homeRowOrder.isNotEmpty()
        SettingsGroup.PLAYBACK -> settings.playerEngine != d.playerEngine || settings.seekStepSeconds != d.seekStepSeconds || settings.seekPreviewImagesEnabled != d.seekPreviewImagesEnabled ||
            settings.matchFrameRate != isTvDevice ||
            settings.subtitleLanguage != d.subtitleLanguage ||
            settings.subtitleSize != d.subtitleSize || settings.subtitleColorHex != d.subtitleColorHex ||
            settings.subtitleBackgroundHex != d.subtitleBackgroundHex || settings.defaultSubtitleOffsetMs != d.defaultSubtitleOffsetMs ||
            settings.defaultPlaybackSpeed != d.defaultPlaybackSpeed ||
            settings.defaultAspectMode != d.defaultAspectMode ||
            settings.bufferProfile != d.bufferProfile ||
            settings.audioLanguage != d.audioLanguage ||
            settings.audioVolumeBoostEnabled != d.audioVolumeBoostEnabled ||
            settings.skipIntroEnabled != d.skipIntroEnabled ||
            settings.introDbLookupEnabled != d.introDbLookupEnabled ||
            settings.skipOutroEnabled != d.skipOutroEnabled ||
            settings.autoPlayNext != d.autoPlayNext ||
            settings.nextEpisodeCountdownSec != d.nextEpisodeCountdownSec ||
            settings.stillWatchingEnabled != d.stillWatchingEnabled ||
            settings.stillWatchingEpisodes != d.stillWatchingEpisodes ||
            settings.sourceSelectionMode != d.sourceSelectionMode ||
            settings.preferredQuality != d.preferredQuality ||
            !settings.sourceOrder.isNullOrEmpty() ||
            settings.maxResolutionCap != d.maxResolutionCap ||
            settings.hideDolbyVision != d.hideDolbyVision ||
            settings.hideRemux != d.hideRemux ||
            settings.cachedOnlySources != d.cachedOnlySources ||
            (settings.playerEngine == PlayerEngine.EXTERNAL &&
                settings.preferredExternalPlayerPackage != d.preferredExternalPlayerPackage)
        SettingsGroup.PROFILE -> false
        SettingsGroup.ACCOUNT, SettingsGroup.INTEGRATIONS, SettingsGroup.ADVANCED -> false
        SettingsGroup.ABOUT -> settings.updateChannel != d.updateChannel ||
            settings.showWhatsNewAfterUpdate != d.showWhatsNewAfterUpdate
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    pinMigrationState: PinMigrationState = PinMigrationState.DONE,
    onRetryPinMigration: () -> Unit = {},
    companionUrl: String,
    addonsQrUrl: String,
    companionSession: CompanionSessionState = CompanionSessionState("QRN-000", System.currentTimeMillis() + 600_000L),
    onRefreshCompanionSession: () -> Unit = {},
    onBindCompanionServer: () -> Unit = {},
    onUnbindCompanionServer: () -> Unit = {},
    account: AccountUi,
    addons: List<InstalledAddon>,
    debridStatuses: Map<DebridServiceType, DebridAccountStatus>,
    getDebridKey: (DebridServiceType) -> String,
    mediaServers: List<MediaServerConfig>,
    tmdbConfig: TmdbConfig,
    traktState: TraktAuthState,
    traktDeviceCode: TraktDeviceCode?,
    isTv: Boolean,
    initialGroup: SettingsGroup = SettingsGroup.ACCOUNT,
    initialSubPage: SettingsSubPage = SettingsSubPage.NONE,
    navigationNonce: Int = 0,
    screenMemory: ScreenMemory? = null,
    addonHealthMap: Map<String, AddonHealthResult> = emptyMap(),
    checkingHealthUrls: Set<String> = emptySet(),
    isRefreshingAddons: Boolean = false,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onSyncStremio: (String, String) -> Unit = { _, _ -> },
    onExportPortableCode: suspend () -> String = { "" },
    onImportPortableCode: (String) -> Unit = {},
    onImportJsonBackup: (String) -> Unit = {},
    onInstallAddon: (String, () -> Unit) -> Unit,
    onToggleAddon: (String, Boolean) -> Unit,
    onMoveAddonUp: (String) -> Unit,
    onMoveAddonDown: (String) -> Unit = {},
    onRemoveAddon: (String) -> Unit,
    onCheckAddonHealth: (String) -> Unit = {},
    onCheckAllAddonsHealth: () -> Unit = {},
    onRefreshAddons: () -> Unit = {},
    onToggleCatalogVisibility: (String) -> Unit = {},
    onSetCatalogsVisible: (List<String>, Boolean) -> Unit = { _, _ -> },
    onRefreshHome: () -> Unit = {},
    onShowToast: (String) -> Unit = {},
    onApplyPreset: (QuernDevicePreset, String) -> Unit = { _, _ -> },
    onClearProfileHistory: (String) -> Unit = {},
    onExitSettingsContent: () -> Unit = {},
    onExportSettingsCode: () -> String = { "" },
    onExportSettingsJson: () -> String = { "" },
    onImportSettingsCode: (String) -> Unit = {},
    onSaveDebridKey: (DebridServiceType, String) -> Unit,
    onSaveMediaServer: (MediaServerConfig, (ServerTestResult) -> Unit) -> Unit,
    onDeleteMediaServer: (String) -> Unit,
    onSaveTmdb: (String, String) -> Unit,
    onStartTraktAuth: (String, String) -> Unit,
    onConfirmTraktAuth: (String, String) -> Unit,
    onDisconnectTrakt: () -> Unit,
    onClearCache: () -> Unit,
    updateState: UpdateUiState = UpdateUiState(),
    onCheckForUpdates: () -> Unit = {},
    onDownloadAndInstallUpdate: (FocusRequester?) -> Unit = {},
    onDismissUpdate: () -> Unit = {},
    onOpenUnknownSourcesSettings: () -> Boolean = { false },
    onLoadCurrentVersionNotes: () -> Unit = {},
    onClearCurrentVersionNotes: () -> Unit = {},
    onDebugSimulatePostUpdate: (() -> Unit)? = null,
    onOpenDiagnosticReport: () -> Unit = {},
    onDebugSimulateCrash: (() -> Unit)? = null
) {
    val palette = LocalQuernPalette.current

    var compactGroupOpen by rememberSaveable { mutableStateOf(false) }
    var localSelectedGroup by remember { mutableStateOf(initialGroup) }
    var localActiveSubPage by remember { mutableStateOf(initialSubPage) }
    var localLastAppliedNavNonce by remember { mutableIntStateOf(0) }

    // Resolve deep-links ("Manage Addons", "Sign in", etc.) synchronously during composition so
    // the rail focus-restore LaunchedEffect sees the requested group on the very first frame and
    // never focuses the old group (which would clobber selectedGroup back on focus).
    val navResolution = SettingsNavigationPolicy.resolve(
        navigationNonce = navigationNonce,
        lastAppliedNonce = screenMemory?.settingsLastAppliedNavNonce ?: localLastAppliedNavNonce,
        initialGroup = initialGroup,
        initialSubPage = initialSubPage,
        rememberedGroup = screenMemory?.settingsSelectedGroup ?: localSelectedGroup,
        rememberedSubPage = screenMemory?.settingsActiveSubPage ?: localActiveSubPage
    )
    if (navResolution.isFromDeepLink) {
        compactGroupOpen = true
        if (screenMemory != null) {
            screenMemory.settingsSelectedGroup = navResolution.group
            screenMemory.settingsActiveSubPage = navResolution.subPage
            screenMemory.settingsLastAppliedNavNonce = navResolution.appliedNonce
            screenMemory.settingsSubPageReturnTarget = null
            screenMemory.settingsRestoreFocusToContent = false
        } else {
            localSelectedGroup = navResolution.group
            localActiveSubPage = navResolution.subPage
            localLastAppliedNavNonce = navResolution.appliedNonce
        }
    }

    val selectedGroup = navResolution.group
    val activeSubPage = navResolution.subPage
    val setSelectedGroup: (SettingsGroup) -> Unit = { grp ->
        if (screenMemory != null) screenMemory.settingsSelectedGroup = grp else localSelectedGroup = grp
    }
    val setActiveSubPage: (SettingsSubPage) -> Unit = { sub ->
        if (screenMemory != null) screenMemory.settingsActiveSubPage = sub else localActiveSubPage = sub
    }
    val closeSubPage: () -> Unit = {
        val returnsToIntegrationHub = selectedGroup == SettingsGroup.INTEGRATIONS && (
            activeSubPage == SettingsSubPage.INTEGRATIONS ||
            activeSubPage == SettingsSubPage.MEDIA_SERVERS ||
            activeSubPage == SettingsSubPage.TRACKING
        )
        if (returnsToIntegrationHub) {
            screenMemory?.settingsSubPageReturnTarget = activeSubPage
        } else {
            screenMemory?.settingsSubPageReturnTarget = null
            screenMemory?.settingsRestoreFocusToContent = true
            screenMemory?.settingsRestoreNonce = (screenMemory?.settingsRestoreNonce ?: 0) + 1
        }
        setActiveSubPage(SettingsSubPage.NONE)
    }
    var showSearchDialog by remember { mutableStateOf(false) }
    var searchDestination by remember { mutableStateOf<SettingsSearchEntry?>(null) }
    var searchFocusPending by remember { mutableStateOf(false) }
    var searchAccepted by remember { mutableStateOf(false) }
    var searchSelectionNonce by remember { mutableIntStateOf(0) }
    fun expandOnSearch(group: SettingsGroup, row: Int): Int =
        if (searchDestination?.let { it.group == group && it.row == row } == true) searchSelectionNonce else 0
    val searchBtnFocus = remember { FocusRequester() }
    DialogFocusReturnEffect(isOpen = showSearchDialog, isTv = isTv,
        openerFocus = searchBtnFocus.takeIf { !searchAccepted })

    BackHandler(enabled = showSearchDialog) {
        showSearchDialog = false
    }
    BackHandler(enabled = !showSearchDialog && activeSubPage != SettingsSubPage.NONE) {
        closeSubPage()
    }

    if (activeSubPage == SettingsSubPage.INTEGRATIONS || activeSubPage == SettingsSubPage.MEDIA_SERVERS || activeSubPage == SettingsSubPage.TRACKING) {
        val initialTab = when (activeSubPage) {
            SettingsSubPage.MEDIA_SERVERS -> 1
            SettingsSubPage.TRACKING -> 2
            else -> 0
        }
        var serversActiveTab by remember(activeSubPage) { mutableIntStateOf(initialTab) }
        val barTitle = when (serversActiveTab) {
            1 -> qString(R.string.services_media_servers_title)
            2 -> qString(R.string.accounts_tracking_title)
            else -> qString(R.string.services_debrid_title)
        }
        val serversBackFocus = remember { FocusRequester() }
        LaunchedEffect(activeSubPage) {
            if (isTv) {
                withFrameNanos { }
                runCatching { serversBackFocus.requestFocus() }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .onKeyEvent { event ->
                    if (event.key != Key.Back && event.key != Key.Escape) return@onKeyEvent false
                    if (event.type == KeyEventType.KeyDown) {
                        if (BuildConfig.DEBUG) Log.d("QuernFocus", "BACK_DOWN consumed=ServersSubPage.onKeyEvent subPage=$activeSubPage")
                        true
                    } else if (event.type == KeyEventType.KeyUp) {
                        if (BuildConfig.DEBUG) Log.d("QuernFocus", "BACK_UP consumed=ServersSubPage.onKeyEvent before=subPage:$activeSubPage after=closeSubPage")
                        closeSubPage()
                        true
                    } else false
                }
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = 14.dp,
                    bottom = 14.dp
                )
        ) {
            SubPageTopBar(
                title = barTitle,
                onBack = closeSubPage,
                backFocusRequester = serversBackFocus
            )
            ServersScreen(
                debridStatuses = debridStatuses,
                getDebridKey = getDebridKey,
                mediaServers = mediaServers,
                tmdbConfig = tmdbConfig,
                traktState = traktState,
                traktDeviceCode = traktDeviceCode,
                isTv = isTv,
                onSaveDebridKey = onSaveDebridKey,
                onSaveMediaServer = onSaveMediaServer,
                onDeleteMediaServer = onDeleteMediaServer,
                onSaveTmdb = onSaveTmdb,
                onStartTraktAuth = onStartTraktAuth,
                onConfirmTraktAuth = onConfirmTraktAuth,
                onDisconnectTrakt = onDisconnectTrakt,
                initialSection = initialTab,
                singleSection = true,
                onSectionChanged = { serversActiveTab = it },
                listState = rememberLazyListState()
            )
        }
        return
    }

    val groupLabel: @Composable (SettingsGroup) -> String = { grp ->
        when (grp) {
            SettingsGroup.ACCOUNT -> qString(R.string.settings_group_account)
            SettingsGroup.PROFILE -> qString(R.string.settings_group_profile)
            SettingsGroup.ADDONS -> qString(R.string.settings_addons_catalogs_group)
            SettingsGroup.APPEARANCE -> qString(R.string.settings_group_appearance)
            SettingsGroup.LAYOUT -> qString(R.string.settings_group_layout)
            SettingsGroup.PLAYBACK -> qString(R.string.group_playback)
            SettingsGroup.INTEGRATIONS -> qString(R.string.settings_group_integrations)
            SettingsGroup.ADVANCED -> qString(R.string.settings_group_advanced)
            SettingsGroup.ABOUT -> qString(R.string.settings_group_about)
        }
    }

    val isTvDevice = isTvHardware(LocalContext.current)
    val collectionsUi = LocalCollections.current
    val pluginsUi = LocalPlugins.current
    val showsSidebar = LocalQuernLayout.current != QuernLayoutClass.COMPACT
    val searchIndex = buildList {
        fun entry(title: String, keywords: String, group: SettingsGroup, row: Int? = null,
                  subPage: SettingsSubPage = SettingsSubPage.NONE) {
            add(SettingsSearchEntry(title, keywords, group, subPage, row))
        }

        entry(qString(R.string.qa_title),
            if (isTvDevice) "sign in QR sync now sign out delete account حساب تسجيل الدخول مزامنة حذف"
            else "sign in email password sync now sign out delete account حساب تسجيل الدخول بريد مزامنة حذف",
            SettingsGroup.ACCOUNT, 1)
        if (!isTvDevice) entry(qString(R.string.qa_link_tv_btn), "link scan qr ربط تلفاز", SettingsGroup.ACCOUNT, 1)
        entry(qString(R.string.settings_export_import_title), "export import portable QUERN1 backup تصدير استيراد نسخ احتياطي", SettingsGroup.ACCOUNT, 2)
        entry(qString(R.string.backup_full), "full backup restore نسخ احتياطي استعادة", SettingsGroup.ACCOUNT, 3)
        entry(qString(R.string.account_import_json_backup_btn), "json restore backup استيراد استعادة", SettingsGroup.ACCOUNT, 2)

        entry(qString(R.string.settings_group_profile), "profiles manage create edit rename delete avatar picture color PIN lock ملف بروفايل إنشاء تعديل حذف صورة لون قفل", SettingsGroup.PROFILE, 1)
        entry(qString(R.string.settings_clear_profile_history), "clear watch history سجل المشاهدة مسح", SettingsGroup.PROFILE, 2)
        entry(qString(R.string.settings_addons_catalogs_group), "install url order enable disable إضافات تثبيت ترتيب تفعيل", SettingsGroup.ADDONS, 0)
        entry(qString(R.string.addons_refresh_btn), "refresh update تحديث", SettingsGroup.ADDONS, 0)
        entry(qString(R.string.addons_check_all), "health check فحص صحة", SettingsGroup.ADDONS, 0)
        entry(qString(R.string.addons_catalogs_label), "catalog visibility show hide كتالوغ إظهار إخفاء", SettingsGroup.ADDONS, if (isTv) 0 else 1)
        entry(qString(R.string.services_media_servers_title), "personal media server خادم خوادم", SettingsGroup.ADDONS, subPage = SettingsSubPage.MEDIA_SERVERS)
        if (pluginsUi != null) {
            entry(
                qString(R.string.plugins_title),
                "plugins plugin repository repositories script scripts custom sources بلجن إضافات مستودع مستودعات",
                SettingsGroup.ADDONS,
                subPage = SettingsSubPage.PLUGINS
            )
        }

        entry(qString(R.string.appearance_theme_title), "theme المظهر سمة", SettingsGroup.APPEARANCE, 1)
        entry(qString(R.string.appearance_amoled_toggle), "amoled oled pure black أسود", SettingsGroup.APPEARANCE, 1)
        entry(qString(R.string.appearance_font_title), "font text scale size خط حجم النص", SettingsGroup.APPEARANCE, 2)
        entry(qString(R.string.appearance_screen_size_title), "interface screen size scale 75 80 85 90 95 100 حجم الواجهة", SettingsGroup.APPEARANCE, 3)
        entry(qString(R.string.appearance_lang_title), "language arabic english rtl اللغة عربي", SettingsGroup.APPEARANCE, 4)
        entry(qString(R.string.appearance_icon_title), "icon banner launcher أيقونة بانر", SettingsGroup.APPEARANCE, 5)
        entry(qString(R.string.settings_choose_background), "wallpaper profile background خلفية", SettingsGroup.APPEARANCE, 1)

        entry(qString(R.string.home_hero_label), "hero spotlight بانر", SettingsGroup.LAYOUT, 1)
        entry(qString(R.string.home_poster_labels_label), "poster titles labels عناوين ملصقات", SettingsGroup.LAYOUT, 1)
        entry(qString(R.string.home_hide_unreleased_label), "hide unreleased إخفاء غير المعروض", SettingsGroup.LAYOUT, 1)
        if (!isTvDevice) entry(qString(R.string.home_release_alerts_label), "released today notifications alerts إشعارات نزل اليوم تنبيهات", SettingsGroup.LAYOUT, 1)
        entry(qString(R.string.settings_show_rating_badges), "ratings badges تقييم شارات", SettingsGroup.LAYOUT, 1)
        entry(qString(R.string.home_card_style_title), "poster card size shape corner radius بطاقات حجم شكل حواف", SettingsGroup.LAYOUT, 2)
        entry(qString(R.string.home_cw_title), "continue watching sort resume history متابعة المشاهدة", SettingsGroup.LAYOUT, 3)
        entry(qString(R.string.home_interface_mode), "interface mode display layout tv phone auto وضع الواجهة عرض", SettingsGroup.LAYOUT, 4)
        if (collectionsUi != null) entry(qString(R.string.collections_title), "collections folders مجموعات مجلدات",
            SettingsGroup.LAYOUT, subPage = SettingsSubPage.COLLECTIONS)
        entry(qString(R.string.home_row_order_title), "home row order sort reorder ترتيب صفوف الرئيسية", SettingsGroup.LAYOUT, subPage = SettingsSubPage.HOME_ROW_ORDER)
        if (showsSidebar) entry(qString(R.string.appearance_sidebar_title), "sidebar rail navigation auto-hide الشريط الجانبي إخفاء", SettingsGroup.LAYOUT, 6)

        entry(qString(R.string.playback_match_frame_rate), "frame rate fps معدل الإطارات", SettingsGroup.PLAYBACK, 1)
        entry(qString(R.string.playback_engine_title), "player engine external app مشغّل خارجي محرّك", SettingsGroup.PLAYBACK, 2)
        entry(qString(R.string.playback_defaults_title), "speed aspect ratio default سرعة نسبة العرض", SettingsGroup.PLAYBACK, 3)
        entry(qString(R.string.settings_seek_step), "seek skip step seconds تقديم ترجيع ثواني", SettingsGroup.PLAYBACK, 3)
        entry(qString(R.string.playback_audio_lang_title), "audio language volume boost صوت لغة رفع الصوت", SettingsGroup.PLAYBACK, 4)
        entry(qString(R.string.settings_subtitles_group), "subtitles caption language size color background timing offset ترجمة لون توقيت خلفية", SettingsGroup.PLAYBACK, 5)
        entry(qString(R.string.playback_automation_title), "auto-play next countdown still watching episodes skip intro outro introdb online intro timings تشغيل تلقائي ما زلت تشاهد تخطي النهاية توقيتات المقدمة", SettingsGroup.PLAYBACK, 6)
        entry(qString(R.string.playback_introdb_lookup_label), "introdb introdb.app online intro timings skip intro credits privacy توقيتات المقدمة عبر الإنترنت الخصوصية", SettingsGroup.PLAYBACK, 6)
        entry(qString(R.string.playback_sub_lang_title), "caption language لغة الترجمة", SettingsGroup.PLAYBACK, 5)
        entry(qString(R.string.playback_sub_style_title), "preview subtitle appearance معاينة مظهر الترجمة", SettingsGroup.PLAYBACK, 5)
        entry(qString(R.string.playback_device_filter_title), "source filter device preferred quality highest 4k 1080p 720p 480p dolby vision remux cached فلتر مصادر جودة مفضلة دقة كاش دولبي", SettingsGroup.PLAYBACK, 7)
        entry(qString(R.string.source_order_title), "source order priority addons sort ترتيب مصادر التشغيل الأولوية", SettingsGroup.PLAYBACK, subPage = SettingsSubPage.SOURCE_ORDER)
        entry(qString(R.string.playback_buffer_title), "buffer network ram cache 4k تخزين مؤقت", SettingsGroup.PLAYBACK, 8)

        entry(qString(R.string.services_debrid_title), "debrid services خدمات ديبريد", SettingsGroup.INTEGRATIONS, subPage = SettingsSubPage.INTEGRATIONS)
        entry(qString(R.string.accounts_tracking_title), "metadata tracking بيانات وصفية تتبع", SettingsGroup.INTEGRATIONS, subPage = SettingsSubPage.TRACKING)
        entry(qString(R.string.account_sync_stremio_btn), "external account sync مزامنة خارجية", SettingsGroup.INTEGRATIONS, 1)
        if (isTvDevice) entry(qString(R.string.settings_group_companion), "phone companion qr مرافق هاتف", SettingsGroup.INTEGRATIONS, 2)

        entry(qString(R.string.settings_presets_title), "performance preset low end أداء أجهزة ضعيفة", SettingsGroup.ADVANCED, 1)
        entry(qString(R.string.system_storage_title), "cache storage clear تخزين كاش", SettingsGroup.ADVANCED, 2)
        entry(qString(R.string.system_diagnostics_title), "diagnostics device تشخيص", SettingsGroup.ADVANCED, 3)
        if (BuildConfig.DEBUG) entry(qString(R.string.system_debug_title), "debug developer مطور تصحيح", SettingsGroup.ADVANCED, 4)
        entry(qString(R.string.system_about_title), "version licenses حول الإصدار التراخيص", SettingsGroup.ABOUT, 1)
        entry(qString(R.string.diagnostic_report_btn), "diagnostic report crash log metrics export تقرير التشخيص أعطال", SettingsGroup.ABOUT, 1)
        entry(qString(R.string.update_section_title), "check updates release channel beta stable whats new changelog تحديثات قناة تجريبي ما الجديد", SettingsGroup.ABOUT, 2)
    }

    val resetToast = qString(R.string.settings_reset_done)

    val renderActiveGroup: @Composable (SettingsGroup, SettingsSubPage) -> Unit = { targetGroup, targetSubPage ->
        when {
            targetGroup == SettingsGroup.ADDONS && targetSubPage == SettingsSubPage.NONE -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    SettingsSectionHeaderBar(
                        title = qString(R.string.settings_addons_catalogs_group),
                        subtitle = qString(R.string.group_addons_desc_phone),
                        isModified = isGroupModified(SettingsGroup.ADDONS, settings, isTvDevice, showsSidebar),
                        onResetSection = {
                            onUpdateSettings { it.copy(hiddenCatalogKeys = emptySet()) }
                            onRefreshHome()
                            onShowToast(resetToast)
                        }
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SelectablePillOption(
                            qString(R.string.services_media_servers_title), false, Modifier.settingsPaneEntry()
                        ) { setActiveSubPage(SettingsSubPage.MEDIA_SERVERS) }
                        if (pluginsUi != null) {
                            SelectablePillOption(
                                qString(R.string.plugins_title), false
                            ) { setActiveSubPage(SettingsSubPage.PLUGINS) }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        AddonsScreen(
                            addons = addons,
                            addonsQrUrl = addonsQrUrl,
                            showPhoneCompanion = false,
                            isTv = isTv,
                            companionSession = companionSession,
                            onRefreshCompanionSession = onRefreshCompanionSession,
                            onBindCompanionServer = onBindCompanionServer,
                            onUnbindCompanionServer = onUnbindCompanionServer,
                            hiddenCatalogKeys = settings.hiddenCatalogKeys,
                            hasCustomHomeRowOrder = settings.homeRowOrder.isNotEmpty(),
                            healthMap = addonHealthMap,
                            checkingUrls = checkingHealthUrls,
                            isRefreshingAddons = isRefreshingAddons,
                            onInstallAddon = onInstallAddon,
                            onToggleEnabled = onToggleAddon,
                            onMoveUp = onMoveAddonUp,
                            onMoveDown = onMoveAddonDown,
                            onRemove = onRemoveAddon,
                            onCheckHealth = onCheckAddonHealth,
                            onCheckAllHealth = onCheckAllAddonsHealth,
                            onRefreshAddons = onRefreshAddons,
                            onToggleCatalogVisibility = onToggleCatalogVisibility,
                            onSetCatalogsVisible = onSetCatalogsVisible,
                            listState = screenMemory?.settingsListState(SettingsGroup.ADDONS) ?: rememberLazyListState()
                        )
                    }
                }
            }

            (targetGroup == SettingsGroup.APPEARANCE || targetGroup == SettingsGroup.LAYOUT) &&
                targetSubPage == SettingsSubPage.NONE -> {
                AppearanceSectionPane(
                    group = targetGroup, settings = settings,
                    isModified = isGroupModified(targetGroup, settings, isTvDevice, showsSidebar),
                    listState = screenMemory?.settingsListState(targetGroup) ?: rememberLazyListState(),
                    screenMemory = screenMemory,
                    expandRequest = expandOnSearch(SettingsGroup.LAYOUT, 4),
                    onUpdateSettings = onUpdateSettings,
                    onOpenRowOrder = { setActiveSubPage(SettingsSubPage.HOME_ROW_ORDER) },
                    onOpenCollections = if (collectionsUi != null) {
                        { setActiveSubPage(SettingsSubPage.COLLECTIONS) }
                    } else null,
                    onResetSection = {
                        val d = AppSettings()
                        onUpdateSettings { current ->
                            if (targetGroup == SettingsGroup.APPEARANCE) current.copy(
                                theme = d.theme, accentColor = d.accentColor, amoledPureBlack = false,
                                fontChoice = d.fontChoice, fontScale = d.fontScale,
                                screenScalePercent = d.screenScalePercent, language = d.language,
                                appIcon = d.appIcon,
                                profiles = current.profiles.map {
                                    if (it.id == current.activeProfileId) it.copy(backgroundKey = null, backgroundUrl = null)
                                    else it
                                }
                            ) else current.copy(
                                sidebarAutoHide = if (showsSidebar) isTvDevice else current.sidebarAutoHide,
                                showHeroBanner = d.showHeroBanner, showPosterLabels = d.showPosterLabels,
                                showRatingBadges = d.showRatingBadges, hideUnreleasedContent = d.hideUnreleasedContent,
                                hideEpisodeSpoilers = d.hideEpisodeSpoilers,
                                showContinueWatching = d.showContinueWatching, continueWatchingSort = d.continueWatchingSort,
                                continueWatchingAction = d.continueWatchingAction, cardSize = d.cardSize,
                                cardShape = d.cardShape, cardCorner = d.cardCorner, uiModeOverride = d.uiModeOverride,
                                homeRowOrder = emptyList()
                            )
                        }
                        onShowToast(resetToast)
                    }
                )
            }

            targetSubPage == SettingsSubPage.COLLECTIONS && collectionsUi != null -> {
                Column(Modifier.fillMaxSize()) {
                    val backFocus = remember { FocusRequester() }
                    LaunchedEffect(Unit) {
                        if (isTv) {
                            withFrameNanos { }
                            runCatching { backFocus.requestFocus() }
                        }
                    }
                    SubPageTopBar(qString(R.string.collections_title), closeSubPage, backFocus)
                    CollectionsEditor(collectionsUi, anchorFocus = backFocus)
                }
            }

            targetSubPage == SettingsSubPage.PLUGINS && pluginsUi != null -> {
                Column(Modifier.fillMaxSize()) {
                    val backFocus = remember { FocusRequester() }
                    LaunchedEffect(Unit) {
                        if (isTv) {
                            withFrameNanos { }
                            runCatching { backFocus.requestFocus() }
                        }
                    }
                    SubPageTopBar(qString(R.string.plugins_title), closeSubPage, backFocus)
                    PluginsEditor(pluginsUi, anchorFocus = backFocus)
                }
            }

            targetSubPage == SettingsSubPage.HOME_ROW_ORDER -> {
                HomeRowOrderSubPage(
                    addons = addons,
                    mediaServers = mediaServers,
                    tmdbConfig = tmdbConfig,
                    hiddenCatalogKeys = settings.hiddenCatalogKeys,
                    homeRowOrder = settings.homeRowOrder,
                    collectionRows = collectionsUi?.items.orEmpty()
                        .filter { it.pinned && it.folders.isNotEmpty() }
                        .map { HomeRowDescriptor(it.rowKey, it.name, qString(R.string.collections_title)) },
                    isTv = isTv,
                    listState = screenMemory?.settingsSubPageListState(SettingsSubPage.HOME_ROW_ORDER) ?: rememberLazyListState(),
                    screenMemory = screenMemory,
                    onUpdateHomeRowOrder = { nextOrder ->
                        onUpdateSettings { it.copy(homeRowOrder = nextOrder) }
                    },
                    onShowToast = onShowToast,
                    onBack = closeSubPage
                )
            }

            targetSubPage == SettingsSubPage.SOURCE_ORDER -> {
                SourceOrderSubPage(
                    addons = addons,
                    mediaServers = mediaServers,
                    sourceOrder = settings.sourceOrder.orEmpty(),
                    isTv = isTv,
                    listState = screenMemory?.settingsSubPageListState(SettingsSubPage.SOURCE_ORDER) ?: rememberLazyListState(),
                    screenMemory = screenMemory,
                    onUpdateSourceOrder = { nextOrder ->
                        onUpdateSettings { it.copy(sourceOrder = nextOrder) }
                    },
                    onShowToast = onShowToast,
                    onBack = closeSubPage
                )
            }

            targetGroup == SettingsGroup.PLAYBACK && targetSubPage == SettingsSubPage.NONE -> {
                PlaybackSectionPane(
                    settings = settings,
                    isModified = isGroupModified(SettingsGroup.PLAYBACK, settings, isTvDevice, showsSidebar),
                    listState = screenMemory?.settingsListState(SettingsGroup.PLAYBACK) ?: rememberLazyListState(),
                    screenMemory = screenMemory,
                    expandRequest = expandOnSearch(SettingsGroup.PLAYBACK, 7),
                    onOpenSourceOrder = { setActiveSubPage(SettingsSubPage.SOURCE_ORDER) },
                    onUpdateSettings = onUpdateSettings,
                    onResetSection = {
                        val d = AppSettings()
                        onUpdateSettings {
                            it.copy(
                                subtitleLanguage = d.subtitleLanguage,
                                subtitleSize = d.subtitleSize,
                                subtitleColorHex = d.subtitleColorHex,
                                subtitleBackgroundHex = d.subtitleBackgroundHex,
                                defaultSubtitleOffsetMs = d.defaultSubtitleOffsetMs,
                                playerEngine = d.playerEngine,
                                matchFrameRate = isTvDevice,
                                defaultPlaybackSpeed = d.defaultPlaybackSpeed,
                                defaultAspectMode = d.defaultAspectMode,
                                bufferProfile = d.bufferProfile,
                                seekStepSeconds = d.seekStepSeconds,
                                seekPreviewImagesEnabled = d.seekPreviewImagesEnabled,
                                audioLanguage = d.audioLanguage,
                                audioVolumeBoostEnabled = d.audioVolumeBoostEnabled,
                                skipIntroEnabled = d.skipIntroEnabled,
                                introDbLookupEnabled = d.introDbLookupEnabled,
                                skipOutroEnabled = d.skipOutroEnabled,
                                autoPlayNext = d.autoPlayNext,
                                nextEpisodeCountdownSec = d.nextEpisodeCountdownSec,
                                stillWatchingEnabled = d.stillWatchingEnabled,
                                stillWatchingEpisodes = d.stillWatchingEpisodes,
                                sourceSelectionMode = d.sourceSelectionMode,
                                preferredQuality = d.preferredQuality,
                                sourceOrder = it.sourceOrder?.let { emptyList() },
                                maxResolutionCap = d.maxResolutionCap,
                                hideDolbyVision = d.hideDolbyVision,
                                hideRemux = d.hideRemux,
                                cachedOnlySources = d.cachedOnlySources,
                                preferredExternalPlayerPackage = d.preferredExternalPlayerPackage
                            )
                        }
                        onShowToast(resetToast)
                    }
                )
            }

            (targetGroup == SettingsGroup.ABOUT || targetGroup == SettingsGroup.ADVANCED) && targetSubPage == SettingsSubPage.NONE -> {
                SystemSectionPane(
                    group = targetGroup,
                    settings = settings,
                    companionUrl = companionUrl,
                    addons = addons,
                    isTv = isTv,
                    isModified = isGroupModified(targetGroup, settings, isTvDevice, showsSidebar),
                    listState = screenMemory?.settingsListState(targetGroup) ?:  rememberLazyListState(),
                    screenMemory = screenMemory,
                    expandRequest = expandOnSearch(SettingsGroup.ADVANCED, 4),
                    updateState = updateState,
                    onCheckForUpdates = onCheckForUpdates,
                    onDownloadAndInstallUpdate = onDownloadAndInstallUpdate,
                    onDismissUpdate = onDismissUpdate,
                    onOpenUnknownSourcesSettings = onOpenUnknownSourcesSettings,
                    onLoadCurrentVersionNotes = onLoadCurrentVersionNotes,
                    onClearCurrentVersionNotes = onClearCurrentVersionNotes,
                    onDebugSimulatePostUpdate = onDebugSimulatePostUpdate,
                    onOpenDiagnosticReport = onOpenDiagnosticReport,
                    onDebugSimulateCrash = onDebugSimulateCrash,
                    onShowToast = onShowToast,
                    onUpdateSettings = onUpdateSettings,
                    onApplyPreset = onApplyPreset,
                    onExportSettingsJson = onExportSettingsJson,
                    onRefreshHome = onRefreshHome,
                    onClearCache = onClearCache,
                    onResetSection = {
                        val d = AppSettings()
                        onUpdateSettings {
                            it.copy(
                                updateChannel = d.updateChannel,
                                showWhatsNewAfterUpdate = d.showWhatsNewAfterUpdate,
                            )
                        }
                        onShowToast(resetToast)
                    }
                )
            }

            else -> {
                SettingsSubPageContent(
                    screenMemory = screenMemory,
                    subPage = if (targetSubPage != SettingsSubPage.NONE) targetSubPage
                        else when (targetGroup) {
                            SettingsGroup.PROFILE -> SettingsSubPage.PROFILES
                            SettingsGroup.INTEGRATIONS -> SettingsSubPage.INTEGRATION_HUB
                            else -> SettingsSubPage.ACCOUNT
                        },
                    embedded = targetSubPage == SettingsSubPage.NONE,
                    onClearProfileHistory = onClearProfileHistory,
                    onOpenService = setActiveSubPage,
                    isTv = isTv,
                    settings = settings,
                    pinMigrationState = pinMigrationState,
                    onRetryPinMigration = onRetryPinMigration,
                    companionUrl = companionUrl,
                    account = account,
                    listState = screenMemory?.let { if (targetSubPage == SettingsSubPage.NONE) it.settingsListState(targetGroup) else it.settingsSubPageListState(targetSubPage) } ?: rememberLazyListState(),
                    onBack = closeSubPage,
                    onUpdateSettings = onUpdateSettings,
                    onSyncStremio = onSyncStremio,
                    onExportPortableCode = onExportPortableCode,
                    onImportPortableCode = onImportPortableCode,
                    addonsQrUrl = addonsQrUrl,
                    companionSession = companionSession,
                    onRefreshCompanionSession = onRefreshCompanionSession,
                    onBindCompanionServer = onBindCompanionServer,
                    onUnbindCompanionServer = onUnbindCompanionServer,
                    onImportJsonBackup = onImportJsonBackup,
                    onExportSettingsCode = onExportSettingsCode,
                    onImportSettingsCode = onImportSettingsCode
                )
            }
        }
    }

    if (isTv || LocalQuernLayout.current == QuernLayoutClass.WIDE) {
        val groupFocusRequesters = remember { SettingsGroup.entries.associateWith { SafeFocusRequester() } }
        val railListState = screenMemory?.settingsRailListState ?: rememberLazyListState()
        val focusScope = rememberCoroutineScope()
        var paneFocused by remember { mutableStateOf(false) }
        var groupsFocused by remember { mutableStateOf(false) }

        fun returnFocusToSelectedGroup(group: SettingsGroup = selectedGroup) {
            screenMemory?.settingsRestoreFocusToContent = false
            val targetRequester = groupFocusRequesters.getValue(group)
            val immediateOk = targetRequester.requestFocusSafe()
            if (!immediateOk || !groupsFocused) {
                focusScope.launch {
                    val railIndex = SettingsGroup.entries.indexOf(group).coerceAtLeast(0) + 2
                    if (railListState.layoutInfo.visibleItemsInfo.none { it.index == railIndex }) {
                        railListState.scrollToItem(railIndex)
                    }
                    repeat(3) {
                        withFrameNanos { }
                        if (groupsFocused) return@launch
                        targetRequester.requestFocusSafe()
                    }
                }
            }
        }

        val contentFocusMemory = LocalContentFocusMemory.current
        if (contentFocusMemory != null) {
            DisposableEffect(contentFocusMemory, screenMemory, selectedGroup, activeSubPage) {
                val entry: () -> Boolean = {
                    val saved = if (activeSubPage == SettingsSubPage.NONE && screenMemory?.settingsRestoreFocusToContent == true) {
                        screenMemory.getSettingsFocus(selectedGroup)
                    } else null
                    if (saved != null && screenMemory != null && screenMemory.tryFocusSettings(selectedGroup, saved)) {
                        true
                    } else {
                        val ok = groupFocusRequesters[selectedGroup]?.requestFocusSafe() == true
                        if (!ok) returnFocusToSelectedGroup(selectedGroup)
                        true
                    }
                }
                contentFocusMemory.fallbackEntry = entry
                onDispose {
                    if (contentFocusMemory.fallbackEntry === entry) {
                        contentFocusMemory.fallbackEntry = null
                    }
                }
            }
        }
        val settingsRestoreNonce = screenMemory?.settingsRestoreNonce ?: 0
        val currentSelectedGroup by rememberUpdatedState(selectedGroup)
        LaunchedEffect(activeSubPage, settingsRestoreNonce, navigationNonce) {
            if (activeSubPage != SettingsSubPage.NONE) return@LaunchedEffect
            if (screenMemory?.settingsSubPageReturnTarget != null) return@LaunchedEffect
            withFrameNanos { }
            val targetGroup = currentSelectedGroup
            val saved = if (screenMemory?.settingsRestoreFocusToContent == true) {
                screenMemory.getSettingsFocus(targetGroup)
            } else null
            if (saved != null && screenMemory != null) {
                var ok = screenMemory.tryFocusSettings(targetGroup, saved)
                if (!ok) {
                    val listState = screenMemory.settingsListState(targetGroup)
                    val visible = listState.layoutInfo.visibleItemsInfo.any { it.index == saved.rowIndex }
                    if (!visible) {
                        listState.scrollToItem(saved.rowIndex.coerceAtLeast(0))
                    }
                    withFrameNanos { }
                    ok = screenMemory.tryFocusSettings(targetGroup, saved)
                    if (!ok) {
                        withFrameNanos { }
                        ok = screenMemory.tryFocusSettings(targetGroup, saved)
                    }
                }
                if (!ok) {
                    returnFocusToSelectedGroup(targetGroup)
                }
            } else {
                returnFocusToSelectedGroup(targetGroup)
            }
        }

        val towardContent = if (LocalLayoutDirection.current == LayoutDirection.Rtl) FocusDirection.Left else FocusDirection.Right
        val towardGroups = if (towardContent == FocusDirection.Right) FocusDirection.Left else FocusDirection.Right
        val enterKey = if (towardContent == FocusDirection.Right) Key.DirectionRight else Key.DirectionLeft
        val entryFocus = remember(selectedGroup) { FocusRequester() }
        val currentEntryFocus by rememberUpdatedState(entryFocus)
        val paneFocusManager = LocalFocusManager.current
        val sounds = LocalUiSounds.current
        val enterPaneSafely: (SettingsGroup) -> Unit = { grp ->
            if (grp != selectedGroup) {
                setSelectedGroup(grp)
                setActiveSubPage(SettingsSubPage.NONE)
                screenMemory?.settingsSubPageReturnTarget = null
                screenMemory?.settingsRestoreFocusToContent = false
            }
            val immediateOk = if (grp == selectedGroup) {
                runCatching { currentEntryFocus.requestFocus(); true }.getOrDefault(false)
            } else false
            if (!immediateOk && !paneFocused) {
                focusScope.launch {
                    screenMemory?.settingsListState(grp)?.scrollToItem(0)
                    repeat(4) {
                        withFrameNanos { }
                        if (paneFocused) return@launch
                        if (runCatching { currentEntryFocus.requestFocus(); true }.getOrDefault(false)) {
                            return@launch
                        }
                    }
                    if (!paneFocused) paneFocusManager.moveFocus(towardContent)
                }
            }
        }
        val settingsWindowFocused = LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(searchSelectionNonce, searchFocusPending, settingsWindowFocused, selectedGroup, activeSubPage) {
            val destination = searchDestination ?: return@LaunchedEffect
            if (!searchFocusPending || !settingsWindowFocused ||
                selectedGroup != destination.group || activeSubPage != SettingsSubPage.NONE) return@LaunchedEffect

            withFrameNanos { }
            val list = screenMemory?.settingsListState(selectedGroup)
            val row = destination.row
            if (row != null) {
                list?.requestScrollToItem(row)
                withFrameNanos { }
                // A collapsed card must finish mounting its controls before requesting focus.
                if (expandOnSearch(selectedGroup, row) > 0 &&
                    (selectedGroup == SettingsGroup.PLAYBACK && row == 7 ||
                        selectedGroup == SettingsGroup.LAYOUT && row == 4 ||
                        selectedGroup == SettingsGroup.ADVANCED && row == 4)) {
                    kotlinx.coroutines.delay(220)
                }
            }
            val focused = row?.let { screenMemory?.tryFocusSearchControl(selectedGroup, it, destination.title) } == true
            if (!focused) {
                list?.requestScrollToItem(0)
                withFrameNanos { }
                runCatching { entryFocus.requestFocus() }
                if (!paneFocused) paneFocusManager.moveFocus(towardContent)
            }
            searchFocusPending = false
        }
        val backTarget = SettingsBackRoutingPolicy.resolveTarget(
            showSearchDialog = showSearchDialog,
            hasActiveSubPage = activeSubPage != SettingsSubPage.NONE,
            paneFocused = paneFocused,
            groupsFocused = groupsFocused
        )
        BackHandler(enabled = backTarget == SettingsBackTarget.RETURN_TO_GROUP_RAIL) {
            if (BuildConfig.DEBUG) {
                Log.d("QuernFocus", "BACK consumed=Settings.BackHandler(pane) before=pane:$selectedGroup after=group:$selectedGroup")
            }
            returnFocusToSelectedGroup(selectedGroup)
        }
        BackHandler(enabled = backTarget == SettingsBackTarget.EXIT_TO_SIDEBAR) {
            if (BuildConfig.DEBUG) {
                Log.d("QuernFocus", "BACK consumed=Settings.BackHandler(groups) before=group:$selectedGroup after=sidebar:SETTINGS")
            }
            onExitSettingsContent()
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
        ) {
            LazyColumn(
                state = railListState,
                modifier = Modifier
                    .width(240.dp)
                    .fillMaxHeight()
                    .onKeyEvent { event ->
                        if ((event.key != Key.Back && event.key != Key.Escape) ||
                            showSearchDialog || activeSubPage != SettingsSubPage.NONE
                        ) return@onKeyEvent false
                        if (event.type == KeyEventType.KeyDown) {
                            if (BuildConfig.DEBUG) {
                                Log.d("QuernFocus", "BACK_DOWN consumed=SettingsRail.onKeyEvent before=group:$selectedGroup")
                            }
                            true
                        } else if (event.type == KeyEventType.KeyUp) {
                            if (BuildConfig.DEBUG) {
                                Log.d("QuernFocus", "BACK_UP consumed=SettingsRail.onKeyEvent before=group:$selectedGroup after=sidebar:SETTINGS")
                            }
                            onExitSettingsContent()
                            true
                        } else false
                    }
                    .onFocusChanged { groupsFocused = it.hasFocus }
                    .focusGroup()
                    .padding(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                item(key = "title") {
                    Text(
                        text = qString(R.string.settings_title),
                        color = LumaTextPrimary,
                        fontSize = 24.sp,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }

                item(key = "global_search_btn") {
                    var searchFocused by remember { mutableStateOf(false) }
                    Surface(
                        color = if (searchFocused) palette.accent else palette.glassSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = if (searchFocused) BorderStroke(2.dp, palette.focusRing) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .focusRequester(searchBtnFocus)
                            .onPreviewKeyEvent { event ->
                                if (event.key == enterKey && event.type == KeyEventType.KeyDown) {
                                    enterPaneSafely(selectedGroup)
                                    true
                                } else false
                            }
                            .clip(RoundedCornerShape(14.dp))
                            .frostedSheen(cornerRadius = 14.dp, intensity = 0.65f)
                            .tvClickable(
                                onFocusChangedState = { searchFocused = it },
                                onClick = { searchAccepted = false; showSearchDialog = true }
                            )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = null,
                                tint = if (searchFocused) palette.onAccent else palette.focusRing,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = qString(R.string.settings_search_placeholder),
                                color = if (searchFocused) palette.onAccent else LumaTextSecondary,
                                fontSize = 13.sp,
                                fontFamily = FontFamily.SansSerif,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }

                items(SettingsGroup.entries, key = { it.name }) { grp ->
                    SettingsCategoryRailItem(
                        label = groupLabel(grp),
                        icon = grp.icon,
                        selected = selectedGroup == grp,
                        isModified = isGroupModified(grp, settings, isTvDevice, showsSidebar),
                        modifier = Modifier.safeFocusRequester(groupFocusRequesters.getValue(grp))
                            .onPreviewKeyEvent { event ->
                                val direction = event.key == enterKey
                                val confirm = event.key == Key.DirectionCenter ||
                                    event.key == Key.Enter || event.key == Key.NumPadEnter
                                if (!direction && !confirm) return@onPreviewKeyEvent false
                                val trigger = if (direction) KeyEventType.KeyDown else KeyEventType.KeyUp
                                if (event.type == trigger) {
                                    if (confirm) sounds?.selected()
                                    enterPaneSafely(grp)
                                }
                                true
                            },
                        onSelect = {
                            if (grp != selectedGroup) {
                                setSelectedGroup(grp)
                                setActiveSubPage(SettingsSubPage.NONE)
                                screenMemory?.settingsSubPageReturnTarget = null
                                screenMemory?.settingsRestoreFocusToContent = false
                            }
                        }
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .onKeyEvent { event ->
                        if ((event.key != Key.Back && event.key != Key.Escape) ||
                            showSearchDialog || activeSubPage != SettingsSubPage.NONE
                        ) return@onKeyEvent false
                        if (event.type == KeyEventType.KeyDown) {
                            if (BuildConfig.DEBUG) {
                                Log.d("QuernFocus", "BACK_DOWN consumed=SettingsPane.onKeyEvent before=pane:$selectedGroup")
                            }
                            true
                        } else if (event.type == KeyEventType.KeyUp) {
                            if (BuildConfig.DEBUG) {
                                Log.d("QuernFocus", "BACK_UP consumed=SettingsPane.onKeyEvent before=pane:$selectedGroup after=group:$selectedGroup")
                            }
                            returnFocusToSelectedGroup(selectedGroup)
                            true
                        } else false
                    }
                    .onFocusChanged { paneFocused = it.hasFocus }
                    .focusProperties {
                        exit = { direction ->
                            if (direction == towardGroups) {
                                screenMemory?.settingsRestoreFocusToContent = false
                                groupFocusRequesters.getValue(selectedGroup).destination()
                            } else {
                                FocusRequester.Default
                            }
                        }
                    }
                    .focusGroup()
                    .padding(horizontal = 18.dp, vertical = 20.dp)
            ) {
                AnimatedContent(
                    targetState = Pair(selectedGroup, activeSubPage),
                    transitionSpec = {
                        fadeIn(tween(140, easing = FastOutSlowInEasing))
                            .togetherWith(fadeOut(tween(90, easing = FastOutSlowInEasing)))
                    },
                    label = "settings_pane_anim"
                ) { (targetGroup, targetSubPage) ->
                    CompositionLocalProvider(LocalSettingsPaneEntry provides
                        entryFocus.takeIf { targetGroup == selectedGroup && targetSubPage == SettingsSubPage.NONE }
                    ) {
                        renderActiveGroup(targetGroup, targetSubPage)
                    }
                }
            }
        }
    } else {
        BackHandler(enabled = !showSearchDialog && activeSubPage == SettingsSubPage.NONE && compactGroupOpen) {
            compactGroupOpen = false
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp)) {
            if (!compactGroupOpen && activeSubPage == SettingsSubPage.NONE) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(qString(R.string.settings_title), fontSize = 24.sp, fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold, color = LumaTextPrimary)
                    SelectablePillOption(qString(R.string.search_button), false, onClick = { searchAccepted = false; showSearchDialog = true })
                }
                val compactNavBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                LazyColumn(
                    state = screenMemory?.settingsRailListState ?: rememberLazyListState(),
                    contentPadding = PaddingValues(top = 12.dp, bottom = compactNavBarBottom + 132.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(SettingsGroup.entries, key = { it.name }) { group ->
                        SettingsCategoryRailItem(
                            label = groupLabel(group), icon = group.icon,
                            selected = selectedGroup == group,
                            isModified = isGroupModified(group, settings, isTvDevice, showsSidebar),
                            selectOnFocus = false,
                            onSelect = {
                                setSelectedGroup(group)
                                compactGroupOpen = true
                            }
                        )
                    }
                }
            } else {
                if (activeSubPage == SettingsSubPage.NONE) {
                    SubPageTopBar(groupLabel(selectedGroup), { compactGroupOpen = false })
                }
                Box(Modifier.weight(1f)) { renderActiveGroup(selectedGroup, activeSubPage) }
            }
        }
    }

    if (showSearchDialog) {
        SettingsGlobalSearchDialog(
            entries = searchIndex,
            onDismiss = { showSearchDialog = false },
            onSelect = { entry ->
                compactGroupOpen = true
                searchAccepted = true
                searchFocusPending = showsSidebar && entry.subPage == SettingsSubPage.NONE
                searchDestination = entry
                searchSelectionNonce += 1
                setSelectedGroup(entry.group)
                setActiveSubPage(entry.subPage)
                entry.row?.let { screenMemory?.settingsListState(entry.group)?.requestScrollToItem(it) }
                screenMemory?.settingsSubPageReturnTarget = null
                screenMemory?.settingsRestoreFocusToContent = false
                showSearchDialog = false
            }
        )
    }
}

@Composable
private fun SettingsSectionHeaderBar(
    title: String,
    subtitle: String,
    isModified: Boolean,
    onResetSection: (() -> Unit)? = null
) {
    val palette = LocalQuernPalette.current
    val isTvLayout = LocalQuernLayout.current == QuernLayoutClass.TV
    val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    var resetFocused by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
    val resetBtnFocus = remember { FocusRequester() }
    DialogFocusReturnEffect(isOpen = showResetConfirm, isTv = isTvLayout, openerFocus = resetBtnFocus)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            if (!isCompact || isModified) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!isCompact) {
                        Text(
                            text = title,
                            color = LumaTextPrimary,
                            fontSize = 23.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (isModified) {
                        Surface(
                            color = palette.accent.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, palette.focusRing.copy(alpha = 0.7f))
                        ) {
                            Text(
                                text = qString(R.string.settings_changed_badge),
                                color = palette.focusRing,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = LumaTextSecondary,
                    fontSize = 12.sp
                )
            }
        }

        if (isModified && onResetSection != null) {
            val isCompactReset = LocalQuernLayout.current == QuernLayoutClass.COMPACT
            Surface(
                color = if (resetFocused) palette.accent else palette.surfaceElevated,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(
                    width = if (resetFocused) 2.dp else 1.dp,
                    color = if (resetFocused) palette.focusRing else palette.border
                ),
                modifier = Modifier
                    .focusRequester(resetBtnFocus)
                    .then(if (isCompactReset) Modifier.heightIn(min = 48.dp) else Modifier)
                    .clip(RoundedCornerShape(999.dp))
                    .tvClickable(
                        onFocusChangedState = { resetFocused = it },
                        onClick = { showResetConfirm = true }
                    )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        Icons.Default.RestartAlt,
                        contentDescription = null,
                        tint = if (resetFocused) palette.onAccent else LumaTextPrimary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = qString(R.string.settings_reset_section),
                        color = if (resetFocused) palette.onAccent else LumaTextPrimary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }

    if (showResetConfirm && onResetSection != null) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = palette.surfaceElevated,
            title = {
                Text(qString(R.string.settings_reset_confirm_title, title), color = Color.White, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(qString(R.string.settings_reset_confirm_body), color = LumaTextSecondary, fontSize = 13.sp, lineHeight = 19.sp)
            },
            confirmButton = {
                SelectablePillOption(
                    label = qString(R.string.settings_reset_section),
                    selected = true,
                    onClick = {
                        showResetConfirm = false
                        onResetSection()
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text(qString(R.string.common_cancel), color = LumaTextSecondary)
                }
            }
        )
    }
}

@Composable
internal fun HelpTextLine(text: String) {
    Text(
        text = text,
        color = LumaTextSecondary,
        fontSize = 11.5.sp,
        lineHeight = 16.sp,
        modifier = Modifier.padding(bottom = 10.dp)
    )
}

private fun LazyListScope.rememberedSettingsItem(
    memory: ScreenMemory?,
    group: SettingsGroup,
    key: String,
    rowIndex: Int,
    content: @Composable LazyItemScope.() -> Unit
) {
    item(key = key) {
        SettingsRowFocusScope(memory = memory, group = group, rowKey = key, rowIndex = rowIndex) {
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
private fun AppearanceSectionPane(
    group: SettingsGroup,
    settings: AppSettings,
    isModified: Boolean,
    listState: LazyListState = rememberLazyListState(),
    screenMemory: ScreenMemory? = null,
    expandRequest: Int = 0,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onOpenRowOrder: () -> Unit,
    onOpenCollections: (() -> Unit)? = null,
    onResetSection: () -> Unit
) {
    val palette = LocalQuernPalette.current
    val s = LocalQuernStrings.current
    val isAr = settings.effectiveLanguage == AppLanguage.ARABIC
    val appearance = group == SettingsGroup.APPEARANCE
    val showsSidebar = LocalQuernLayout.current != QuernLayoutClass.COMPACT
    val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    val navBarBottom = if (isCompact) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = if (isCompact) navBarBottom + 136.dp else 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        rememberedSettingsItem(screenMemory, group, "header", 0) {
            SettingsSectionHeaderBar(
                title = qString(if (appearance) R.string.settings_group_appearance else R.string.settings_group_layout),
                subtitle = qString(if (appearance) R.string.settings_group_appearance_desc else R.string.settings_group_layout_desc),
                isModified = isModified,
                onResetSection = onResetSection
            )
        }

        if (appearance) {
            rememberedSettingsItem(screenMemory, group, "theme_amoled", 1) {
                val themeBtnFocus = remember { FocusRequester() }
                val amoledRowFocus = remember { FocusRequester() }
                val bgBtnFocus = remember { FocusRequester() }
                SettingSectionCard(title = qString(R.string.appearance_theme_title)) {
                    SettingsPicker(
                        qString(R.string.appearance_choose_theme),
                        Modifier
                            .settingsPaneEntry()
                            .focusRequester(themeBtnFocus)
                            .focusProperties { down = amoledRowFocus }
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AppThemePreset.entries.forEach { preset ->
                                val selected = settings.theme == preset
                                var focused by remember { mutableStateOf(false) }
                                val background = com.quern.app.ui.components.profileBackgroundFor(preset.backgroundKey)
                                Surface(
                                    color = palette.surfaceElevated,
                                    shape = RoundedCornerShape(12.dp),
                                    border = if (focused || selected) BorderStroke(2.dp, preset.focusRingColor) else null,
                                    modifier = Modifier.width(114.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .tvClickable(
                                            onFocusChangedState = { focused = it },
                                            onClick = {
                                                onUpdateSettings { it.withCrystalTheme(preset) }
                                            }
                                        )
                                ) {
                                    Column {
                                        Box(Modifier.fillMaxWidth().height(54.dp)) {
                                            ProfileBackgroundSurface(background, customUrl = null, isTile = true)
                                        }
                                        Text(
                                            text = if (isAr) preset.displayNameAr else preset.displayNameEn,
                                            color = if (selected || focused) preset.focusRingColor else LumaTextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(8.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    SettingToggleRow(
                        label = qString(R.string.appearance_amoled_toggle),
                        checked = settings.amoledPureBlack,
                        modifier = Modifier
                            .focusRequester(amoledRowFocus)
                            .focusProperties {
                                up = themeBtnFocus
                                down = bgBtnFocus
                            },
                        onCheckedChange = { enabled -> onUpdateSettings { it.copy(amoledPureBlack = enabled) } }
                    )
                    Spacer(Modifier.height(10.dp))
                    ActiveProfileBackgroundCard(
                        settings = settings,
                        modifier = Modifier
                            .focusRequester(bgBtnFocus)
                            .focusProperties { up = amoledRowFocus },
                        onUpdateSettings = onUpdateSettings
                    )
                }
            }

            // 4. Font Family & Text Scale
            rememberedSettingsItem(screenMemory, group, "font_and_scale", 2) {
                SettingSectionCard(title = qString(R.string.appearance_font_title)) {
                    HelpTextLine(qString(R.string.appearance_font_help))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppFontChoice.entries.forEach { fc ->
                            SelectablePillOption(
                                label = if (isAr) fc.labelAr else fc.labelEn,
                                selected = settings.fontChoice == fc,
                                onClick = { onUpdateSettings { it.copy(fontChoice = fc) } }
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FontScalePreset.entries.forEach { fs ->
                            SelectablePillOption(
                                label = if (isAr) fs.labelAr else fs.labelEn,
                                selected = settings.fontScale == fs,
                                onClick = { onUpdateSettings { it.copy(fontScale = fs) } }
                            )
                        }
                    }
                }
            }

            // 4b. Interface Size (Full-screen LocalDensity scale, synced per device class)
            rememberedSettingsItem(screenMemory, group, "screen_size", 3) {
                val steps = remember { listOf(75, 80, 85, 90, 95, 100) }
                val stepRequesters = remember { steps.associateWith { SafeFocusRequester() } }
                val activeStep by rememberUpdatedState(
                    steps.minByOrNull { kotlin.math.abs(it - settings.screenScalePercent) } ?: 100
                )
                SettingSectionCard(title = qString(R.string.appearance_screen_size_title)) {
                    HelpTextLine(qString(R.string.appearance_screen_size_help))
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            // Entering this row lands on the currently selected step so scrolling past
                            // vertically never changes it, while moving LEFT/RIGHT applies live immediately.
                            .focusProperties {
                                enter = { stepRequesters[activeStep]?.destination() ?: FocusRequester.Default }
                            }
                            .focusGroup(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        steps.forEach { pct ->
                            SelectablePillOption(
                                label = "$pct%",
                                selected = settings.screenScalePercent == pct,
                                modifier = Modifier.safeFocusRequester(stepRequesters.getValue(pct)),
                                onFocused = {
                                    if (settings.screenScalePercent != pct) {
                                        onUpdateSettings { it.copy(screenScalePercent = pct) }
                                    }
                                },
                                onClick = {
                                    if (settings.screenScalePercent != pct) {
                                        onUpdateSettings { it.copy(screenScalePercent = pct) }
                                    }
                                }
                            )
                        }
                    }
                }
            }

            // 5. Language (System Default + Manual, RTL-safe)
            rememberedSettingsItem(screenMemory, group, "language", 4) {
                SettingSectionCard(title = qString(R.string.appearance_lang_title)) {
                    HelpTextLine(qString(R.string.appearance_lang_help))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppLanguage.entries.forEach { lang ->
                            SelectablePillOption(
                                label = lang.displayName,
                                selected = settings.language == lang,
                                onClick = { onUpdateSettings { it.copy(language = lang) } }
                            )
                        }
                    }
                }
            }

            rememberedSettingsItem(screenMemory, group, "app_icon", 5) {
                SettingSectionCard(title = qString(R.string.appearance_icon_title)) {
                    HelpTextLine(qString(R.string.appearance_icon_help))
                    SettingsPicker(qString(R.string.appearance_icon_title)) {
                        AppIconGrid(settings.appIcon, isAr) { chosen ->
                            onUpdateSettings { it.copy(appIcon = chosen) }
                        }
                    }
                }
            }
        } else {
            rememberedSettingsItem(screenMemory, group, "home_visibility", 1) {
                SettingSectionCard(title = qString(R.string.home_visibility_title)) {
                    SettingToggleRow(qString(R.string.settings_show_rating_badges), settings.showRatingBadges) { value ->
                        onUpdateSettings { it.copy(showRatingBadges = value) }
                    }
                    SettingToggleRow(
                        label = qString(R.string.home_hero_label),
                        checked = settings.showHeroBanner, modifier = Modifier.settingsPaneEntry(),
                        onCheckedChange = { v -> onUpdateSettings { it.copy(showHeroBanner = v) } }
                    )
                    HelpTextLine(qString(R.string.home_hero_help))

                    SettingToggleRow(
                        label = qString(R.string.home_poster_labels_label),
                        checked = settings.showPosterLabels,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(showPosterLabels = v) } }
                    )
                    HelpTextLine(qString(R.string.home_poster_labels_help))

                    SettingToggleRow(
                        label = qString(R.string.home_hide_unreleased_label),
                        checked = settings.hideUnreleasedContent,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(hideUnreleasedContent = v) } }
                    )
                    HelpTextLine(qString(R.string.home_hide_unreleased_help))

                    val notifContext = LocalContext.current
                    if (!isTvHardware(notifContext)) {
                        var notifPermissionDeniedNotice by remember { mutableStateOf(false) }
                        val hasPostNotifPermission = Build.VERSION.SDK_INT < ReleaseAlertHelper.ANDROID_13_SDK_INT ||
                            notifContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                        val notifPermissionLauncher = rememberLauncherForActivityResult(
                            contract = ActivityResultContracts.RequestPermission()
                        ) { granted ->
                            if (granted) {
                                notifPermissionDeniedNotice = false
                                onUpdateSettings { it.copy(releaseAlertsEnabled = true) }
                            } else {
                                notifPermissionDeniedNotice = true
                                onUpdateSettings { it.copy(releaseAlertsEnabled = false) }
                            }
                        }
                        SettingToggleRow(
                            label = qString(R.string.home_release_alerts_label),
                            checked = settings.releaseAlertsEnabled,
                            onCheckedChange = { enable ->
                                if (!enable) {
                                    notifPermissionDeniedNotice = false
                                    onUpdateSettings { it.copy(releaseAlertsEnabled = false) }
                                } else {
                                    val hasPermNow = Build.VERSION.SDK_INT < ReleaseAlertHelper.ANDROID_13_SDK_INT ||
                                        notifContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                                    when (ReleaseAlertHelper.decideOptInAction(Build.VERSION.SDK_INT, hasPermNow)) {
                                        ReleaseAlertHelper.NotificationPermissionRequestDecision.REQUEST_RUNTIME_PERMISSION -> {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            }
                                        }
                                        ReleaseAlertHelper.NotificationPermissionRequestDecision.ENABLE_IMMEDIATELY -> {
                                            notifPermissionDeniedNotice = false
                                            onUpdateSettings { it.copy(releaseAlertsEnabled = true) }
                                        }
                                    }
                                }
                            }
                        )
                        HelpTextLine(qString(R.string.home_release_alerts_help))
                        if (notifPermissionDeniedNotice || (settings.releaseAlertsEnabled && !hasPostNotifPermission)) {
                            HelpTextLine(qString(R.string.home_release_alerts_permission_denied))
                        }
                    }
                }
            }

            // 2. Home row order (mix rows across addons, TMDB, and media servers)
            rememberedSettingsItem(screenMemory, group, "poster_style", 2) {
                SettingSectionCard(title = qString(R.string.home_card_style_title)) {
                    Text(s.posterSizeLabel, color = LumaTextSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CardSizePreset.entries.forEach { preset ->
                            SelectablePillOption(
                                label = if (isAr) preset.labelAr else preset.labelEn,
                                selected = settings.cardSize == preset,
                                onClick = { onUpdateSettings { it.copy(cardSize = preset) } }
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Text(s.posterShapeLabel, color = LumaTextSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CardShapePreset.entries.forEach { shape ->
                            SelectablePillOption(
                                label = if (isAr) shape.labelAr else shape.labelEn,
                                selected = settings.cardShape == shape,
                                onClick = { onUpdateSettings { it.copy(cardShape = shape) } }
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Text(s.posterCornerLabel, color = LumaTextSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CardCornerPreset.entries.forEach { corner ->
                            SelectablePillOption(
                                label = if (isAr) corner.labelAr else corner.labelEn,
                                selected = settings.cardCorner == corner,
                                onClick = { onUpdateSettings { it.copy(cardCorner = corner) } }
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    val previewWidth = when (settings.cardSize) {
                        CardSizePreset.COMPACT -> 76.dp
                        CardSizePreset.STANDARD -> 92.dp
                        CardSizePreset.LARGE -> 110.dp
                        CardSizePreset.XLARGE -> 126.dp
                    }
                    val previewShape = RoundedCornerShape(settings.cardCorner.radiusDp.dp)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.background)
                            .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                            .padding(12.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.Start) {
                            Box(
                                modifier = Modifier
                                    .width(previewWidth)
                                    .aspectRatio(settings.cardShape.aspectRatio)
                                    .clip(previewShape)
                                    .background(Brush.linearGradient(listOf(palette.accent, palette.surfaceElevated)))
                                    .border(1.5.dp, palette.focusRing, previewShape),
                                contentAlignment = Alignment.BottomStart
                            ) {
                                Text(
                                    text = "4K HDR",
                                    color = palette.onAccent,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Black,
                                    modifier = Modifier
                                        .padding(6.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(palette.accent)
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                            if (settings.showPosterLabels) {
                                Spacer(Modifier.height(4.dp))
                                Text(qString(R.string.settings_poster_sample_title), color = LumaTextPrimary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                Text("2026", color = LumaTextSecondary, fontSize = 8.5.sp)
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = if (isAr) settings.cardSize.labelAr else settings.cardSize.labelEn,
                                color = LumaTextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${if (isAr) settings.cardShape.labelAr else settings.cardShape.labelEn} • ${if (isAr) settings.cardCorner.labelAr else settings.cardCorner.labelEn}",
                                color = LumaTextSecondary,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }
            }

            // 4. Continue Watching (Show/Hide, Sort, Action on Select)
            rememberedSettingsItem(screenMemory, group, "continue_watching", 3) {
                val cwToggleFocus = remember { FocusRequester() }
                SettingSectionCard(title = qString(R.string.home_cw_title)) {
                    SettingToggleRow(
                        label = qString(R.string.home_cw_show),
                        checked = settings.showContinueWatching,
                        modifier = Modifier.focusRequester(cwToggleFocus),
                        onCheckedChange = { v -> onUpdateSettings { it.copy(showContinueWatching = v) } }
                    )

                    if (settings.showContinueWatching) {
                        Spacer(Modifier.height(10.dp))
                        Text(qString(R.string.home_cw_sort), color = LumaTextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ContinueWatchingSort.entries.forEach { sort ->
                                SelectablePillOption(
                                    label = if (isAr) sort.labelAr else sort.labelEn,
                                    selected = settings.continueWatchingSort == sort,
                                    modifier = Modifier.focusProperties { up = cwToggleFocus },
                                    onClick = { onUpdateSettings { it.copy(continueWatchingSort = sort) } }
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        Text(qString(R.string.home_cw_action), color = LumaTextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ContinueWatchingAction.entries.forEach { act ->
                                SelectablePillOption(
                                    label = if (isAr) act.labelAr else act.labelEn,
                                    selected = settings.continueWatchingAction == act,
                                    onClick = { onUpdateSettings { it.copy(continueWatchingAction = act) } }
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    SettingToggleRow(
                        label = qString(R.string.home_hide_spoilers_label),
                        checked = settings.hideEpisodeSpoilers,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(hideEpisodeSpoilers = v) } }
                    )
                    HelpTextLine(qString(R.string.home_hide_spoilers_help))
                }
            }

            // 5. Collapsed Advanced Options (Interface Mode Override)
            rememberedSettingsItem(screenMemory, group, "home_advanced", 4) {
                CollapsibleAdvancedCard(expandRequest) {
                    Text(
                        text = qString(R.string.home_interface_mode),
                        color = LumaTextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        UiModeOverride.entries.forEach { mode ->
                            SelectablePillOption(
                                label = if (isAr) mode.labelAr else mode.label,
                                selected = settings.uiModeOverride == mode,
                                onClick = { onUpdateSettings { it.copy(uiModeOverride = mode) } }
                            )
                        }
                    }
                }
            }
            rememberedSettingsItem(screenMemory, group, "home_row_order", 5) {
                SettingSectionCard(qString(R.string.home_row_order_title)) {
                    SelectablePillOption(qString(R.string.settings_manage_home_rows), false, onClick = onOpenRowOrder)
                }
            }
            if (showsSidebar) {
                rememberedSettingsItem(screenMemory, group, "sidebar", 6) {
                    SettingSectionCard(title = qString(R.string.appearance_sidebar_title)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SelectablePillOption(qString(R.string.appearance_sidebar_always), !settings.sidebarAutoHide) {
                                onUpdateSettings { it.copy(sidebarAutoHide = false) }
                            }
                            SelectablePillOption(qString(R.string.appearance_sidebar_auto_hide), settings.sidebarAutoHide) {
                                onUpdateSettings { it.copy(sidebarAutoHide = true) }
                            }
                        }
                    }
                }
            }
            if (onOpenCollections != null) {
                rememberedSettingsItem(screenMemory, group, "collections", if (showsSidebar) 7 else 6) {
                    SettingSectionCard(qString(R.string.collections_title)) {
                        SelectablePillOption(qString(R.string.collections_manage), false, onClick = onOpenCollections)
                    }
                }
            }
        }
    }
}

@Composable
private fun CollapsibleAdvancedCard(
    expandRequest: Int = 0,
    content: @Composable () -> Unit
) {
    val palette = LocalQuernPalette.current
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(expandRequest) {
        if (expandRequest > 0) expanded = true
    }
    var focused by remember { mutableStateOf(false) }

    Surface(
        color = palette.glassSurface,
        shape = RoundedCornerShape(18.dp),
        border = if (focused) BorderStroke(2.dp, palette.focusRing) else null,
        modifier = Modifier
            .fillMaxWidth()
            .frostedSheen(cornerRadius = 18.dp, intensity = 0.75f)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (focused) palette.accent.copy(alpha = 0.25f) else Color.Transparent)
                    .tvClickable(
                        onFocusChangedState = { focused = it },
                        onClick = { expanded = !expanded }
                    )
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = qString(R.string.settings_advanced_toggle),
                        color = LumaTextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = qString(R.string.settings_advanced_help),
                        color = LumaTextSecondary,
                        fontSize = 11.5.sp
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = if (focused) palette.focusRing else LumaTextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 12.dp)) {
                    content()
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaybackSectionPane(
    settings: AppSettings,
    isModified: Boolean,
    listState: LazyListState = rememberLazyListState(),
    screenMemory: ScreenMemory? = null,
    expandRequest: Int = 0,
    onOpenSourceOrder: () -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onResetSection: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalQuernPalette.current
    val isAr = settings.effectiveLanguage == AppLanguage.ARABIC
    val installedExternalPlayers = remember(context) { ExternalPlayerHelper.detectInstalledPlayers(context) }
    val supportsVolumeBoost = remember { ExternalPlayerHelper.isVolumeBoostSupported() }
    val speedOptions = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    val navBarBottom = if (isCompact) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = if (isCompact) navBarBottom + 136.dp else 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        rememberedSettingsItem(screenMemory, SettingsGroup.PLAYBACK, "header", 0) {
            SettingsSectionHeaderBar(
                title = qString(R.string.group_playback),
                subtitle = qString(R.string.group_playback_desc),
                isModified = isModified,
                onResetSection = onResetSection
            )
        }

        rememberedSettingsItem(screenMemory, SettingsGroup.PLAYBACK, "match_frame_rate", 1) {
            SettingSectionCard(title = qString(R.string.playback_display_title)) {
                SettingToggleRow(
                    label = qString(R.string.playback_match_frame_rate),
                    modifier = Modifier.settingsPaneEntry(),
                    checked = settings.matchFrameRate,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(matchFrameRate = enabled) } }
                )
                HelpTextLine(qString(R.string.playback_match_frame_rate_help))
            }
        }

        // 1. Player Engine
        rememberedSettingsItem(screenMemory, SettingsGroup.PLAYBACK, "player_engine", 2) {
            SettingSectionCard(title = qString(R.string.playback_engine_title)) {
                HelpTextLine(qString(R.string.playback_engine_help))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlayerEngine.entries.forEach { engine ->
                        val selected = settings.playerEngine == engine
                        var focused by remember { mutableStateOf(false) }
                        Surface(
                            color = if (focused) palette.accent else if (selected) palette.surfaceElevated else palette.surface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                width = if (focused || selected) 2.5.dp else 1.dp,
                                color = if (focused || selected) palette.focusRing else palette.border
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .tvClickable(
                                    onFocusChangedState = { focused = it },
                                    onClick = { onUpdateSettings { it.copy(playerEngine = engine) } }
                                )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (isAr) engine.labelAr else engine.labelEn,
                                        color = if (focused) palette.onAccent else LumaTextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = if (isAr) engine.descAr else engine.descEn,
                                        color = if (focused) palette.onAccent.copy(alpha = 0.85f) else LumaTextSecondary,
                                        fontSize = 11.5.sp
                                    )
                                }
                                if (selected) {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = null,
                                        tint = if (focused) palette.onAccent else palette.focusRing,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                if (settings.playerEngine == PlayerEngine.EXTERNAL) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = qString(R.string.playback_external_app_title),
                        color = LumaTextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    HelpTextLine(qString(R.string.playback_external_app_help))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SelectablePillOption(
                            label = qString(R.string.playback_external_chooser),
                            selected = settings.preferredExternalPlayerPackage.isBlank() ||
                                installedExternalPlayers.none { it.packageName == settings.preferredExternalPlayerPackage },
                            onClick = { onUpdateSettings { it.copy(preferredExternalPlayerPackage = "") } }
                        )
                        installedExternalPlayers.forEach { player ->
                            SelectablePillOption(
                                label = player.displayName,
                                selected = settings.preferredExternalPlayerPackage == player.packageName,
                                onClick = { onUpdateSettings { it.copy(preferredExternalPlayerPackage = player.packageName) } }
                            )
                        }
                    }
                    if (installedExternalPlayers.isEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = qString(R.string.playback_external_none_installed),
                            color = LumaTextSecondary,
                            fontSize = 11.5.sp
                        )
                    }
                }
            }
        }

        // 2. Default Speed & Aspect Ratio
        rememberedSettingsItem(screenMemory, SettingsGroup.PLAYBACK, "speed_aspect", 3) {
            SettingSectionCard(title = qString(R.string.playback_defaults_title)) {
                SettingsChoiceRow(qString(R.string.settings_seek_step)) {
                    listOf(5, 10, 15, 30).forEach { seconds ->
                        SelectablePillOption(qString(R.string.settings_seconds, seconds), settings.seekStepSeconds == seconds) {
                            onUpdateSettings { it.copy(seekStepSeconds = seconds) }
                        }
                    }
                }
                SettingsChoiceRow(qString(R.string.settings_seek_preview_images)) {
                    SelectablePillOption(
                        label = qString(R.string.settings_seek_preview_auto),
                        selected = settings.seekPreviewImagesEnabled
                    ) {
                        onUpdateSettings { it.copy(seekPreviewImagesEnabled = true) }
                    }
                    SelectablePillOption(
                        label = qString(R.string.settings_seek_preview_off),
                        selected = !settings.seekPreviewImagesEnabled
                    ) {
                        onUpdateSettings { it.copy(seekPreviewImagesEnabled = false) }
                    }
                }
                Text(
                    text = qString(R.string.settings_seek_preview_images_sub),
                    color = LumaTextSecondary,
                    fontSize = 11.5.sp
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    speedOptions.forEach { sp ->
                        SelectablePillOption(
                            label = "${sp}x",
                            selected = settings.defaultPlaybackSpeed == sp,
                            onClick = { onUpdateSettings { it.copy(defaultPlaybackSpeed = sp) } }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DefaultAspectMode.entries.forEach { aspect ->
                        SelectablePillOption(
                            label = if (isAr) aspect.labelAr else aspect.labelEn,
                            selected = settings.defaultAspectMode == aspect,
                            onClick = { onUpdateSettings { it.copy(defaultAspectMode = aspect) } }
                        )
                    }
                }
            }
        }

        // 3. Default Audio Track & Normalization (if supported by device audio HAL)
        rememberedSettingsItem(screenMemory, SettingsGroup.PLAYBACK, "audio_sub_lang", 4) {
            SettingSectionCard(title = qString(R.string.playback_audio_lang_title)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AudioLanguage.entries.forEach { lang ->
                        SelectablePillOption(
                            label = if (isAr) lang.displayNameAr else lang.displayNameEn,
                            selected = settings.audioLanguage == lang,
                            onClick = { onUpdateSettings { it.copy(audioLanguage = lang) } }
                        )
                    }
                }
                if (supportsVolumeBoost) {
                    Spacer(Modifier.height(12.dp))
                    SettingToggleRow(
                        label = qString(R.string.playback_audio_boost_label),
                        checked = settings.audioVolumeBoostEnabled,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(audioVolumeBoostEnabled = v) } }
                    )
                    HelpTextLine(qString(R.string.playback_audio_boost_help))
                }
            }
        }

        // 5. Up Next & Chapter Skip (Marker-Only Skip Intro!)
        rememberedSettingsItem(screenMemory, SettingsGroup.PLAYBACK, "subtitle_controls", 5) {
            SettingSectionCard(qString(R.string.playback_sub_style_title)) {
                Box(
                    Modifier.fillMaxWidth().background(Color(0xFF151C29), RoundedCornerShape(8.dp)).padding(14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(qString(R.string.settings_subtitle_preview), fontSize = settings.subtitleSize.spValue.sp,
                        color = Color(settings.subtitleColorHex),
                        modifier = Modifier.background(Color(settings.subtitleBackgroundHex)).padding(horizontal = 6.dp))
                }
                Spacer(Modifier.height(12.dp))
                SettingsChoiceRow(qString(R.string.playback_sub_lang_title)) {
                    SubtitleLanguage.entries.forEach { lang ->
                        SelectablePillOption(if (isAr) lang.displayNameAr else lang.displayNameEn, settings.subtitleLanguage == lang) {
                            onUpdateSettings { it.copy(subtitleLanguage = lang) }
                        }
                    }
                }
                SettingsChoiceRow(qString(R.string.settings_subtitle_size)) {
                    SubtitleSize.entries.forEach { size ->
                        SelectablePillOption(if (isAr) size.displayNameAr else size.displayNameEn, settings.subtitleSize == size) {
                            onUpdateSettings { it.copy(subtitleSize = size) }
                        }
                    }
                }
                SettingsChoiceRow(qString(R.string.settings_subtitle_color)) {
                    listOf(0xFFFFFFFFL to R.string.settings_white, 0xFFFACC15L to R.string.settings_yellow,
                        0xFF38BDF8L to R.string.settings_cyan, 0xFF4ADE80L to R.string.settings_green).forEach { (hex, label) ->
                        SelectablePillOption(qString(label), settings.subtitleColorHex == hex) {
                            onUpdateSettings { it.copy(subtitleColorHex = hex) }
                        }
                    }
                }
                SettingsChoiceRow(qString(R.string.settings_subtitle_background)) {
                    listOf(0x00000000L to R.string.settings_none, 0x8C000000L to R.string.settings_dim,
                        0xFF000000L to R.string.settings_black).forEach { (hex, label) ->
                        SelectablePillOption(qString(label), settings.subtitleBackgroundHex == hex) {
                            onUpdateSettings { it.copy(subtitleBackgroundHex = hex) }
                        }
                    }
                }
                SettingsChoiceRow(qString(R.string.settings_subtitle_offset, settings.defaultSubtitleOffsetMs)) {
                    listOf(-250L, 0L, 250L).forEach { delta ->
                        val label = if (delta == 0L) "0 ms" else if (delta < 0) "−250 ms" else "+250 ms"
                        SelectablePillOption(label, delta == 0L && settings.defaultSubtitleOffsetMs == 0L) {
                            onUpdateSettings { current ->
                                current.copy(defaultSubtitleOffsetMs = if (delta == 0L) 0L
                                    else (current.defaultSubtitleOffsetMs + delta).coerceIn(-30_000L, 30_000L))
                            }
                        }
                    }
                }
            }
        }

        rememberedSettingsItem(screenMemory, SettingsGroup.PLAYBACK, "automation", 6) {
            val autoPlayFocus = remember { FocusRequester() }
            val stillWatchingFocus = remember { FocusRequester() }
            val skipOutroFocus = remember { FocusRequester() }
            SettingSectionCard(title = qString(R.string.playback_automation_title)) {
                SettingToggleRow(
                    label = qString(R.string.playback_autoplay_label),
                    checked = settings.autoPlayNext,
                    modifier = Modifier.focusRequester(autoPlayFocus),
                    onCheckedChange = { v -> onUpdateSettings { it.copy(autoPlayNext = v) } }
                )
                if (settings.autoPlayNext) {
                    Spacer(Modifier.height(8.dp))
                    Text(qString(R.string.playback_countdown_label), color = LumaTextSecondary, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5, 10, 15).forEach { sec ->
                            SelectablePillOption(
                                label = "${sec}s",
                                selected = settings.nextEpisodeCountdownSec == sec,
                                modifier = Modifier.focusProperties {
                                    up = autoPlayFocus
                                    down = stillWatchingFocus
                                },
                                onClick = { onUpdateSettings { it.copy(nextEpisodeCountdownSec = sec) } }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                SettingToggleRow(
                    label = qString(R.string.playback_still_watching_label),
                    checked = settings.stillWatchingEnabled,
                    modifier = Modifier.focusRequester(stillWatchingFocus),
                    onCheckedChange = { v -> onUpdateSettings { it.copy(stillWatchingEnabled = v) } }
                )
                if (settings.stillWatchingEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Text(qString(R.string.playback_still_watching_count_label), color = LumaTextSecondary, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(2, 3, 4).forEach { count ->
                            SelectablePillOption(
                                label = qPlural(R.plurals.playback_still_watching_episodes, count, count),
                                selected = settings.stillWatchingEpisodes == count,
                                modifier = Modifier.focusProperties {
                                    up = stillWatchingFocus
                                    down = skipOutroFocus
                                },
                                onClick = { onUpdateSettings { it.copy(stillWatchingEpisodes = count) } }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                SettingToggleRow(
                    label = qString(R.string.playback_skip_outro_label),
                    checked = settings.skipOutroEnabled,
                    modifier = Modifier.focusRequester(skipOutroFocus),
                    onCheckedChange = { v -> onUpdateSettings { it.copy(skipOutroEnabled = v) } }
                )
                HelpTextLine(qString(R.string.playback_skip_outro_help))
                SettingToggleRow(
                    label = qString(R.string.playback_skip_intro_label),
                    checked = settings.skipIntroEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(skipIntroEnabled = v) } }
                )
                HelpTextLine(qString(R.string.playback_skip_intro_help))
                SettingToggleRow(
                    label = qString(R.string.playback_introdb_lookup_label),
                    checked = settings.introDbLookupEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(introDbLookupEnabled = v) } }
                )
                HelpTextLine(qString(R.string.playback_introdb_lookup_help))
            }
        }

        // 6. Per-device Source Filter (Honest Source)
        rememberedSettingsItem(screenMemory, SettingsGroup.PLAYBACK, "device_source_filter", 7) {
            val dvToggleFocus = remember { FocusRequester() }
            val maxResFocus = remember { FocusRequester() }
            SettingSectionCard(title = qString(R.string.playback_device_filter_title)) {
                Text(
                    text = qString(R.string.playback_source_selection_title),
                    color = LumaTextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                HelpTextLine(qString(R.string.playback_source_selection_help))
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SelectablePillOption(
                        label = qString(R.string.playback_source_selection_choose),
                        selected = settings.sourceSelectionMode == SourceSelectionMode.CHOOSE_SOURCE,
                        onClick = { onUpdateSettings { it.copy(sourceSelectionMode = SourceSelectionMode.CHOOSE_SOURCE) } }
                    )
                    SelectablePillOption(
                        label = qString(R.string.playback_source_selection_auto),
                        selected = settings.sourceSelectionMode == SourceSelectionMode.AUTO_PLAY_BEST,
                        onClick = { onUpdateSettings { it.copy(sourceSelectionMode = SourceSelectionMode.AUTO_PLAY_BEST) } }
                    )
                }
                Spacer(Modifier.height(10.dp))
                SelectablePillOption(
                    label = qString(R.string.source_order_title),
                    selected = false,
                    onClick = onOpenSourceOrder
                )
                HelpTextLine(qString(R.string.source_order_help))
                Spacer(Modifier.height(10.dp))
                Text(
                    text = qString(R.string.playback_quality_title),
                    color = LumaTextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                HelpTextLine(qString(R.string.playback_quality_help))
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PreferredQuality.entries.forEach { quality ->
                        SelectablePillOption(
                            label = if (quality == PreferredQuality.HIGHEST) {
                                qString(R.string.playback_quality_highest)
                            } else {
                                "${quality.height}p"
                            },
                            selected = settings.preferredQuality == quality,
                            modifier = Modifier.focusProperties { down = maxResFocus },
                            onClick = { onUpdateSettings { it.copy(preferredQuality = quality) } }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                HelpTextLine(qString(R.string.playback_device_filter_help))
                Spacer(Modifier.height(6.dp))
                Text(
                    text = qString(R.string.playback_device_filter_max_res),
                    color = LumaTextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MaxResolutionCap.entries.forEach { cap ->
                        SelectablePillOption(
                            label = if (isAr) cap.labelAr else cap.labelEn,
                            selected = settings.maxResolutionCap == cap,
                            modifier = Modifier
                                .then(
                                    if (cap == MaxResolutionCap.UNLIMITED) {
                                        Modifier.focusRequester(maxResFocus)
                                    } else {
                                        Modifier
                                    }
                                )
                                .focusProperties { down = dvToggleFocus },
                            onClick = { onUpdateSettings { it.copy(maxResolutionCap = cap) } }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                SettingToggleRow(
                    label = qString(R.string.playback_device_filter_hide_dv, "Dolby Vision"),
                    checked = settings.hideDolbyVision,
                    modifier = Modifier.focusRequester(dvToggleFocus),
                    onCheckedChange = { v -> onUpdateSettings { it.copy(hideDolbyVision = v) } }
                )
                SettingToggleRow(
                    label = qString(R.string.playback_device_filter_hide_remux),
                    checked = settings.hideRemux,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(hideRemux = v) } }
                )
                SettingToggleRow(
                    label = qString(R.string.playback_device_filter_cached_only),
                    checked = settings.cachedOnlySources,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(cachedOnlySources = v) } }
                )
            }
        }

        // 7. Collapsed Advanced Options (Buffer Profile)
        rememberedSettingsItem(screenMemory, SettingsGroup.PLAYBACK, "playback_advanced", 8) {
            CollapsibleAdvancedCard(expandRequest) {
                Text(
                    text = qString(R.string.playback_buffer_title),
                    color = LumaTextPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                HelpTextLine(qString(R.string.playback_buffer_help))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BufferProfile.entries.forEach { bp ->
                        SelectablePillOption(
                            label = if (isAr) bp.labelAr else bp.labelEn,
                            selected = settings.bufferProfile == bp,
                            onClick = { onUpdateSettings { it.copy(bufferProfile = bp) } }
                        )
                    }
                }
            }
        }
    }
}

private fun calculateDirBytes(dir: File?): Long {
    if (dir == null || !dir.exists()) return 0L
    var total = 0L
    val children = dir.listFiles() ?: return 0L
    for (child in children) {
        total += if (child.isDirectory) calculateDirBytes(child) else child.length()
    }
    return total
}

private fun formatBytesReadable(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.1f MB", mb)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SystemSectionPane(
    group: SettingsGroup,
    settings: AppSettings,
    companionUrl: String,
    addons: List<InstalledAddon>,
    isTv: Boolean,
    isModified: Boolean,
    listState: LazyListState = rememberLazyListState(),
    screenMemory: ScreenMemory? = null,
    expandRequest: Int = 0,
    updateState: UpdateUiState,
    onCheckForUpdates: () -> Unit,
    onDownloadAndInstallUpdate: (FocusRequester?) -> Unit,
    onDismissUpdate: () -> Unit,
    onOpenUnknownSourcesSettings: () -> Boolean,
    onLoadCurrentVersionNotes: () -> Unit,
    onClearCurrentVersionNotes: () -> Unit,
    onDebugSimulatePostUpdate: (() -> Unit)?,
    onOpenDiagnosticReport: () -> Unit,
    onDebugSimulateCrash: (() -> Unit)?,
    onShowToast: (String) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onApplyPreset: (QuernDevicePreset, String) -> Unit,
    onExportSettingsJson: () -> String,
    onRefreshHome: () -> Unit,
    onClearCache: () -> Unit,
    onResetSection: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalQuernPalette.current
    val isAr = settings.effectiveLanguage == AppLanguage.ARABIC
    var cacheRefreshTick by remember { mutableIntStateOf(0) }
    var cacheSizeText by remember(context) { mutableStateOf("…") }
    LaunchedEffect(context, cacheRefreshTick) {
        cacheSizeText = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            formatBytesReadable(calculateDirBytes(context.cacheDir))
        }
    }
    var showLicensesDialog by remember { mutableStateOf(false) }
    var showDebugJsonDialog by remember { mutableStateOf(false) }
    var showLowEndConfirmDialog by remember { mutableStateOf(false) }
    val licensesBtnFocus = remember { FocusRequester() }
    val debugJsonBtnFocus = remember { FocusRequester() }
    val lowEndBtnFocus = remember { FocusRequester() }
    DialogFocusReturnEffect(isOpen = showLicensesDialog, isTv = isTv, openerFocus = licensesBtnFocus)
    DialogFocusReturnEffect(isOpen = showDebugJsonDialog, isTv = isTv, openerFocus = debugJsonBtnFocus)
    DialogFocusReturnEffect(isOpen = showLowEndConfirmDialog, isTv = isTv, openerFocus = lowEndBtnFocus)

    val lowEndLabel = qString(R.string.preset_low_end)
    val lowEndAppliedToast = qString(R.string.preset_applied, lowEndLabel)
    val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    val navBarBottom = if (isCompact) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = if (isCompact) navBarBottom + 136.dp else 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        rememberedSettingsItem(screenMemory, group, "header", 0) {
            SettingsSectionHeaderBar(
                title = qString(if (group == SettingsGroup.ABOUT) R.string.settings_group_about else R.string.settings_group_advanced),
                subtitle = qString(if (group == SettingsGroup.ABOUT) R.string.settings_group_about_desc else R.string.settings_group_advanced_desc),
                isModified = isModified,
                onResetSection = onResetSection.takeIf { group == SettingsGroup.ABOUT }
            )
        }

        if (group == SettingsGroup.ABOUT) {
            // 4. About & Open-Source Licenses
            rememberedSettingsItem(screenMemory, group, "about_licenses", 1) {
                SettingSectionCard(title = qString(R.string.system_about_title)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.shadow_studio_logo),
                            contentDescription = "SHADOW STUDIO",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = "Quern v${BuildConfig.VERSION_NAME}",
                                color = LumaTextPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Black
                            )
                            Text(
                                text = "By SHADOW STUDIO",
                                color = palette.focusRing,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = qString(R.string.settings_about_tagline),
                                color = LumaTextSecondary,
                                fontSize = 11.5.sp
                            )
                            Text(
                                text = qString(R.string.system_about_introdb_credit),
                                color = LumaTextSecondary,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SelectablePillOption(
                            label = qString(R.string.system_licenses_btn),
                            selected = false,
                            modifier = Modifier.settingsPaneEntry().focusRequester(licensesBtnFocus),
                            onClick = { showLicensesDialog = true }
                        )
                        SelectablePillOption(
                            label = qString(R.string.diagnostic_report_btn),
                            selected = false,
                            onClick = onOpenDiagnosticReport
                        )
                    }
                }
            }

            // 6. Developer Debug Section — STRICTLY VISIBLE IN DEBUG BUILDS ONLY
            // 0. App Updates (official GitHub Releases)
            rememberedSettingsItem(screenMemory, group, "app_updates", 2) {
                val avail = updateState.available
                val dl = updateState.downloadState
                val isDownloading = dl is UpdateDownloadState.Downloading
                val isReady = dl is UpdateDownloadState.ReadyToInstall
                val isBlocked = dl is UpdateDownloadState.UnknownSourcesBlocked
                SettingSectionCard(
                    title = if (avail != null) qString(R.string.update_available_title) else qString(R.string.update_section_title)
                ) {
                    if (avail != null) {
                        val parsedNotes = remember(avail, isAr) { parseAvailableUpdateNotes(avail, isAr) }
                        val previewText = remember(parsedNotes) { buildReleaseNotesPreview(parsedNotes) }
                        var showWhatsNew by remember(avail.version) { mutableStateOf(false) }
                        val downloadBtnFocus = remember { FocusRequester() }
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

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Surface(
                                color = palette.accent.copy(alpha = 0.25f),
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, palette.focusRing.copy(alpha = 0.7f))
                            ) {
                                Text(
                                    text = "v${avail.version}",
                                    color = palette.focusRing,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                )
                            }
                            if (avail.isPrerelease) {
                                Surface(
                                    color = Color(0xFFF59E0B).copy(alpha = 0.2f),
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.6f))
                                ) {
                                    Text(
                                        text = qString(R.string.update_prerelease_badge),
                                        color = Color(0xFFFDE68A),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            if (avail.publishedDateText.isNotBlank()) {
                                Text(
                                    text = qString(R.string.update_released_on, avail.publishedDateText),
                                    color = LumaTextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        Surface(
                            color = palette.surfaceElevated,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, palette.border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (parsedNotes.isNotEmpty()) {
                                Text(
                                    text = previewText,
                                    color = LumaTextPrimary.copy(alpha = 0.9f),
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(10.dp)
                                )
                            } else {
                                Text(
                                    text = qString(R.string.update_no_notes),
                                    color = LumaTextSecondary,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        if (dl is UpdateDownloadState.Downloading) {
                            Spacer(Modifier.height(10.dp))
                            val pct = (dl.progress * 100f).toInt().coerceIn(0, 100)
                            val sizeText = if (dl.totalBytes > 0L) {
                                "${formatBytesReadable(dl.downloadedBytes)} / ${formatBytesReadable(dl.totalBytes)}"
                            } else {
                                formatBytesReadable(dl.downloadedBytes)
                            }
                            Text(
                                text = qString(R.string.update_downloading, pct, sizeText),
                                color = palette.focusRing,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { dl.progress },
                                color = palette.focusRing,
                                trackColor = palette.surfaceElevated,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(999.dp))
                            )
                        } else if (isBlocked) {
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                color = Color(0xFFF59E0B).copy(alpha = 0.14f),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = qString(R.string.update_unknown_sources_blocked),
                                    color = Color(0xFFFDE68A),
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        } else if (dl is UpdateDownloadState.Error) {
                            Spacer(Modifier.height(8.dp))
                            val errRes = when (dl.kind) {
                                UpdateErrorKind.DOWNLOAD_FAILED -> R.string.update_download_failed
                                UpdateErrorKind.INSTALLER_UNAVAILABLE -> R.string.update_installer_unavailable
                            }
                            Text(
                                text = qString(errRes),
                                color = LumaRed,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SelectablePillOption(
                                label = when {
                                    isDownloading -> qString(R.string.update_action_downloading)
                                    isReady || isBlocked -> qString(R.string.update_action_install_now)
                                    else -> qString(R.string.update_action_download_install)
                                },
                                selected = true,
                                modifier = Modifier.focusRequester(downloadBtnFocus),
                                onClick = { if (!isDownloading) onDownloadAndInstallUpdate(downloadBtnFocus) }
                            )
                            if (parsedNotes.isNotEmpty()) {
                                SelectablePillOption(
                                    label = qString(R.string.update_action_whats_new),
                                    selected = false,
                                    modifier = Modifier.focusRequester(whatsNewFocus),
                                    onClick = {
                                        pendingWhatsNewFocusReturn = true
                                        showWhatsNew = true
                                    }
                                )
                            }
                            if (isBlocked) {
                                SelectablePillOption(
                                    label = qString(R.string.update_action_open_permission),
                                    selected = false,
                                    onClick = { onOpenUnknownSourcesSettings() }
                                )
                            }
                            if (updateState.showHomeBanner) {
                                SelectablePillOption(
                                    label = qString(R.string.update_action_later),
                                    selected = false,
                                    onClick = onDismissUpdate
                                )
                            }
                            SelectablePillOption(
                                label = if (updateState.checking) qString(R.string.update_action_checking)
                                    else qString(R.string.update_action_check),
                                selected = false,
                                onClick = { if (!updateState.checking) onCheckForUpdates() }
                            )
                        }

                        if (showWhatsNew && parsedNotes.isNotEmpty()) {
                            WhatsNewDialog(
                                release = avail,
                                sections = parsedNotes,
                                isTv = isTv,
                                updateLabel = if (isDownloading) qString(R.string.update_action_downloading)
                                    else qString(R.string.update_action_view),
                                updateEnabled = !isDownloading,
                                onUpdate = {
                                    pendingWhatsNewFocusReturn = false
                                    showWhatsNew = false
                                    if (!isDownloading) onDownloadAndInstallUpdate(downloadBtnFocus)
                                },
                                onLater = { showWhatsNew = false },
                                onDismiss = { showWhatsNew = false }
                            )
                        }
                    } else {
                        Text(
                            text = qString(R.string.update_current_version, BuildConfig.VERSION_NAME),
                            color = LumaTextPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        when (updateState.manualCheckResult) {
                            ManualCheckResult.UP_TO_DATE -> {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = qString(R.string.update_up_to_date),
                                    color = LumaGreen,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            ManualCheckResult.FAILED_RATE_LIMIT -> {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = qString(R.string.update_check_rate_limited),
                                    color = LumaRed,
                                    fontSize = 12.sp
                                )
                            }
                            ManualCheckResult.FAILED_NETWORK -> {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = qString(R.string.update_check_failed),
                                    color = LumaRed,
                                    fontSize = 12.sp
                                )
                            }
                            else -> Unit
                        }
                        Spacer(Modifier.height(10.dp))
                        SelectablePillOption(
                            label = if (updateState.checking) qString(R.string.update_action_checking)
                                else qString(R.string.update_action_check),
                            selected = true,
                            onClick = { if (!updateState.checking) onCheckForUpdates() }
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    val whatsNewToggleFocus = remember { FocusRequester() }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = qString(R.string.update_channel_label),
                            color = LumaTextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        UpdateChannel.entries.forEach { ch ->
                            SelectablePillOption(
                                label = if (isAr) ch.labelAr else ch.labelEn,
                                selected = settings.updateChannel == ch,
                                modifier = Modifier.focusProperties { down = whatsNewToggleFocus },
                                onClick = {
                                    if (settings.updateChannel != ch) {
                                        onUpdateSettings { it.copy(updateChannel = ch) }
                                        onCheckForUpdates()
                                    }
                                }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    Spacer(Modifier.height(8.dp))

                    SettingToggleRow(
                        label = qString(R.string.update_show_whats_new_after_label),
                        checked = settings.showWhatsNewAfterUpdate,
                        modifier = Modifier.focusRequester(whatsNewToggleFocus),
                        onCheckedChange = { enabled ->
                            onUpdateSettings { it.copy(showWhatsNewAfterUpdate = enabled) }
                        }
                    )

                    Spacer(Modifier.height(8.dp))

                    var showCurrentVersionNotes by remember { mutableStateOf(false) }
                    val currentNotesFocus = remember { FocusRequester() }
                    var pendingCurrentNotesFocusReturn by remember { mutableStateOf(false) }
                    val currentNotesWindowInfo = LocalWindowInfo.current
                    val currentNotesState = updateState.currentVersionNotesState
                    val isLoadingCurrentNotes = currentNotesState is CurrentVersionNotesState.Loading
                    val notesUnavailableText = qString(R.string.update_current_notes_unavailable, BuildConfig.VERSION_NAME)

                    LaunchedEffect(showCurrentVersionNotes, currentNotesWindowInfo.isWindowFocused, pendingCurrentNotesFocusReturn) {
                        if (!isTv || showCurrentVersionNotes || !pendingCurrentNotesFocusReturn || !currentNotesWindowInfo.isWindowFocused) {
                            return@LaunchedEffect
                        }
                        withFrameNanos { }
                        delay(50L)
                        if (!showCurrentVersionNotes) {
                            runCatching { currentNotesFocus.requestFocus() }
                            pendingCurrentNotesFocusReturn = false
                        }
                    }

                    var currentRowFocused by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (LocalQuernLayout.current == QuernLayoutClass.COMPACT) Modifier.heightIn(min = 48.dp) else Modifier)
                            .focusRequester(currentNotesFocus)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (currentRowFocused) palette.accent else Color.Transparent)
                            .border(
                                width = if (currentRowFocused) 2.5.dp else 0.dp,
                                color = if (currentRowFocused) palette.focusRing else Color.Transparent,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .tvClickable(
                                enabled = !isLoadingCurrentNotes,
                                onFocusChangedState = { currentRowFocused = it },
                                onClick = {
                                    pendingCurrentNotesFocusReturn = true
                                    showCurrentVersionNotes = true
                                    onLoadCurrentVersionNotes()
                                }
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = qString(R.string.update_whats_new_this_version),
                            color = if (currentRowFocused) palette.onAccent else LumaTextPrimary,
                            fontSize = 14.sp,
                            fontWeight = if (currentRowFocused) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (isLoadingCurrentNotes) qString(R.string.update_loading_notes)
                            else "v${BuildConfig.VERSION_NAME}",
                            color = if (currentRowFocused) palette.onAccent.copy(alpha = 0.9f) else LumaTextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    if (showCurrentVersionNotes) {
                        when (currentNotesState) {
                            is CurrentVersionNotesState.Loaded -> {
                                val sections = remember(currentNotesState.payload, isAr) {
                                    parseReleaseEntries(currentNotesState.payload.entries, isAr)
                                }
                                if (sections.isEmpty()) {
                                    LaunchedEffect(currentNotesState) {
                                        showCurrentVersionNotes = false
                                        onClearCurrentVersionNotes()
                                        onShowToast(notesUnavailableText)
                                    }
                                } else {
                                    WhatsNewDialog(
                                        version = currentNotesState.payload.version,
                                        sections = sections,
                                        isTv = isTv,
                                        primaryLabel = qString(R.string.common_ok),
                                        secondaryLabel = null,
                                        onPrimary = {
                                            showCurrentVersionNotes = false
                                            onClearCurrentVersionNotes()
                                        },
                                        onDismiss = {
                                            showCurrentVersionNotes = false
                                            onClearCurrentVersionNotes()
                                        }
                                    )
                                }
                            }
                            CurrentVersionNotesState.Unavailable -> {
                                LaunchedEffect(Unit) {
                                    showCurrentVersionNotes = false
                                    onClearCurrentVersionNotes()
                                    onShowToast(notesUnavailableText)
                                }
                            }
                            CurrentVersionNotesState.Idle,
                            CurrentVersionNotesState.Loading -> Unit
                        }
                    }
                }
            }

            // 1. Low-end Device Preset
        } else {
            rememberedSettingsItem(screenMemory, group, "quick_presets", 1) {
                SettingSectionCard(title = qString(R.string.settings_presets_title)) {
                    HelpTextLine(qString(R.string.settings_presets_help))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SelectablePillOption(
                            label = lowEndLabel,
                            selected = !settings.showHeroBanner && settings.bufferProfile == BufferProfile.LOW,
                            modifier = Modifier.settingsPaneEntry().focusRequester(lowEndBtnFocus),
                            onClick = { showLowEndConfirmDialog = true }
                        )
                    }
                }
            }

            // 2. Storage & Cache
            rememberedSettingsItem(screenMemory, group, "storage_cache", 2) {
                SettingSectionCard(title = qString(R.string.system_storage_title)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = qString(R.string.system_cache_size, cacheSizeText),
                            color = LumaTextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        SelectablePillOption(
                            label = qString(R.string.system_clear_cache),
                            selected = true,
                            onClick = {
                                onClearCache()
                                cacheRefreshTick++
                            }
                        )
                    }
                }
            }

            // 3. Diagnostics (Read-Only, Zero Secrets)
            rememberedSettingsItem(screenMemory, group, "diagnostics", 3) {
                SettingSectionCard(title = qString(R.string.system_diagnostics_title)) {
                    val diagIsTvDevice = isTvHardware(LocalContext.current)
                    HelpTextLine(qString(if (diagIsTvDevice) R.string.system_diagnostics_help else R.string.system_diagnostics_help_phone))
                    val diagLines = buildList {
                        add("App Version" to "v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE}, ${BuildConfig.BUILD_TYPE})")
                        add("Device" to "${Build.MANUFACTURER} ${Build.MODEL}")
                        add("Android OS" to "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                        add("CPU ABI" to (Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"))
                        add("Media Engine" to "Media3 ExoPlayer 1.5.1 + FFmpeg Audio Extension")
                        if (diagIsTvDevice) {
                            add("Local Companion" to companionUrl)
                        }
                        add("Installed Addons" to "${addons.count { it.enabled }} enabled / ${addons.size} total")
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        diagLines.forEach { (k, v) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(palette.surfaceElevated)
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(k, color = LumaTextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.width(12.dp))
                                Text(v, color = LumaTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            if (BuildConfig.DEBUG) {
                rememberedSettingsItem(screenMemory, group, "debug_only", 4) {
                    CollapsibleAdvancedCard(expandRequest) {
                        Text(
                            text = qString(R.string.system_debug_title),
                            color = palette.focusRing,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Mode: ${if (isTv) "TV" else "Phone"} • Build: ${BuildConfig.BUILD_TYPE} • AppID: ${BuildConfig.APPLICATION_ID}",
                            color = LumaTextSecondary,
                            fontSize = 11.5.sp
                        )
                        Spacer(Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SelectablePillOption(
                                label = "Inspect Non-Secret Settings JSON",
                                selected = false,
                                modifier = Modifier.focusRequester(debugJsonBtnFocus),
                                onClick = { showDebugJsonDialog = true }
                            )
                            SelectablePillOption(
                                label = "Force Refresh Home Catalogs",
                                selected = false,
                                onClick = onRefreshHome
                            )
                            if (onDebugSimulatePostUpdate != null) {
                                SelectablePillOption(
                                    label = "Simulate Post-Update What's New",
                                    selected = false,
                                    onClick = {
                                        onDebugSimulatePostUpdate()
                                        onShowToast("Simulated update to v${BuildConfig.VERSION_NAME} — go back to Home")
                                    }
                                )
                            }
                            if (onDebugSimulateCrash != null) {
                                SelectablePillOption(
                                    label = "Simulate crash",
                                    selected = false,
                                    onClick = onDebugSimulateCrash
                                )
                            }
                        }
                    }
                }
            }
        }

    }

    if (showLicensesDialog) {
        var licenseRows by remember(context) { mutableStateOf(OPEN_SOURCE_COMPONENT_ATTRIBUTIONS) }
        LaunchedEffect(context) {
            licenseRows = loadOpenSourceLicenseRows(context.resources)
        }
        val licensesListState = rememberLazyListState()
        val licensesScope = rememberCoroutineScope()
        val licensesCloseFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            if (isTv) {
                withFrameNanos { }
                runCatching { licensesCloseFocus.requestFocus() }
            }
        }
        val handleLicenseScrollKey: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { event ->
            if (event.type == KeyEventType.KeyDown) {
                when (event.key) {
                    Key.DirectionDown -> {
                        licensesScope.launch { licensesListState.animateScrollBy(220f) }
                        true
                    }
                    Key.DirectionUp -> {
                        licensesScope.launch { licensesListState.animateScrollBy(-220f) }
                        true
                    }
                    else -> false
                }
            } else false
        }
        AlertDialog(
            onDismissRequest = { showLicensesDialog = false },
            containerColor = palette.surfaceElevated,
            title = { Text(qString(R.string.system_licenses_btn), color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(
                    state = licensesListState,
                    modifier = Modifier
                        .height(260.dp)
                        .onPreviewKeyEvent(handleLicenseScrollKey),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(licenseRows, key = { it.key }) { row ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.surface)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            if (row.title != null) {
                                Text(row.title, color = LumaTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                if (row.isVerbatimBlock) Spacer(Modifier.height(4.dp))
                            }
                            Text(
                                text = row.body,
                                color = LumaTextSecondary,
                                fontSize = if (row.isVerbatimBlock) 10.sp else 11.sp,
                                lineHeight = if (row.isVerbatimBlock) 14.sp else 15.sp
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                SelectablePillOption(
                    label = qString(R.string.common_close),
                    selected = false,
                    modifier = Modifier
                        .focusRequester(licensesCloseFocus)
                        .onPreviewKeyEvent(handleLicenseScrollKey),
                    onClick = { showLicensesDialog = false }
                )
            }
        )
    }

    if (showDebugJsonDialog && BuildConfig.DEBUG) {
        val snapshotJson = remember { onExportSettingsJson() }
        AlertDialog(
            onDismissRequest = { showDebugJsonDialog = false },
            containerColor = palette.surfaceElevated,
            title = { Text("Non-Secret Settings JSON (Debug)", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                TvMultilineOutlinedTextField(
                    value = snapshotJson,
                    onValueChange = {},
                    readOnly = true,
                    maxLines = 12,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.focusRing,
                        unfocusedBorderColor = palette.border,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showDebugJsonDialog = false }) {
                    Text(qString(R.string.common_close), color = LumaTextSecondary)
                }
            }
        )
    }

    if (showLowEndConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showLowEndConfirmDialog = false },
            containerColor = palette.surfaceElevated,
            title = {
                Text(
                    qString(R.string.preset_low_end_confirm_title),
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    qString(R.string.preset_low_end_confirm_body),
                    color = LumaTextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                SelectablePillOption(
                    label = qString(R.string.preset_low_end_confirm_apply),
                    selected = true,
                    onClick = {
                        showLowEndConfirmDialog = false
                        onApplyPreset(QuernDevicePreset.LOW_END, lowEndAppliedToast)
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showLowEndConfirmDialog = false }) {
                    Text(qString(R.string.common_cancel), color = LumaTextSecondary)
                }
            }
        )
    }
}

@Composable
private fun SettingsGlobalSearchDialog(
    entries: List<SettingsSearchEntry>,
    onDismiss: () -> Unit,
    onSelect: (SettingsSearchEntry) -> Unit
) {
    val palette = LocalQuernPalette.current
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, entries) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) entries else entries.filter {
            it.title.lowercase().contains(q) || it.keywords.lowercase().contains(q)
        }
    }

    val isTvDevice = isTvHardware(LocalContext.current)
    val keyboard = LocalSoftwareKeyboardController.current
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val fieldFocus = remember { FocusRequester() }
    val firstResultFocus = remember { FocusRequester() }
    val resultsState = rememberLazyListState()
    val focusScope = rememberCoroutineScope()

    fun focusFirstResult() {
        if (filtered.isEmpty()) return
        focusScope.launch {
            resultsState.scrollToItem(0)
            withFrameNanos { }
            runCatching { firstResultFocus.requestFocus() }
        }
    }

    fun submitSearch() {
        keyboard?.hide()
        focusFirstResult()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated,
        title = { Text(qString(R.string.settings_search_placeholder), color = Color.White, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(qString(R.string.settings_search_placeholder), fontSize = 12.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.focusRing,
                        unfocusedBorderColor = palette.border,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = if (isTvDevice) ImeAction.Search else ImeAction.Done),
                    keyboardActions = if (isTvDevice) {
                        KeyboardActions(onSearch = { submitSearch() }, onDone = { submitSearch() })
                    } else KeyboardActions.Default,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(fieldFocus)
                        .onPreviewKeyEvent { event ->
                            if (!isTvDevice || keyboardVisible || filtered.isEmpty() || event.key != Key.DirectionDown) {
                                return@onPreviewKeyEvent false
                            }
                            if (event.type == KeyEventType.KeyDown) focusFirstResult()
                            true
                        }
                )

                if (filtered.isEmpty()) {
                    Text(qString(R.string.settings_search_no_results), color = LumaTextSecondary, fontSize = 12.sp)
                } else {
                    LazyColumn(
                        state = resultsState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(filtered, key = { _, entry -> "${entry.group}_${entry.subPage}_${entry.title}" }) { index, entry ->
                            var itemFocused by remember { mutableStateOf(false) }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (isTvDevice && index == 0) {
                                        Modifier.focusRequester(firstResultFocus)
                                            .onPreviewKeyEvent { event ->
                                                if (event.key != Key.DirectionUp) return@onPreviewKeyEvent false
                                                if (event.type == KeyEventType.KeyDown) runCatching { fieldFocus.requestFocus() }
                                                true
                                            }
                                    } else Modifier)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (itemFocused) palette.accent else palette.surface)
                                    .border(
                                        width = if (itemFocused) 2.dp else 1.dp,
                                        color = if (itemFocused) palette.focusRing else palette.border,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .tvClickable(
                                        onFocusChangedState = { itemFocused = it },
                                        onClick = { onSelect(entry) }
                                    )
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    entry.group.icon.vector(active = false),
                                    contentDescription = null,
                                    tint = Color.Unspecified,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = entry.title,
                                    color = if (itemFocused) palette.onAccent else LumaTextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(qString(R.string.common_close), color = LumaTextSecondary)
            }
        }
    )
}

@Composable
private fun SettingsCategoryRailItem(
    label: String,
    icon: GemIcon,
    selected: Boolean,
    modifier: Modifier = Modifier,
    isModified: Boolean = false,
    selectOnFocus: Boolean = true,
    onSelect: () -> Unit
) {
    val palette = LocalQuernPalette.current
    var focused by remember { mutableStateOf(false) }

    val bg = when {
        focused -> Color.White
        selected -> Color.White.copy(alpha = 0.11f)
        else -> Color.Transparent
    }
    val scale by animateFloatAsState(
        targetValue = when {
            focused && selected -> 1.03f
            focused -> 1.02f
            else -> 1f
        },
        animationSpec = tween(150, easing = FastOutSlowInEasing),
        label = "rail_scale"
    )
    val fg = when {
        focused -> Color(0xFF11151E)
        selected -> Color.White
        else -> LumaTextSecondary
    }
    val shape = RoundedCornerShape(14.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .drawWithCache {
                val radiusPx = 14.dp.toPx()
                val glowStroke = if (focused && selected) 3.dp.toPx() else 2.dp.toPx()
                val glowAlpha = if (focused && selected) 0.45f else if (focused) 0.30f else 0f
                onDrawBehind {
                    if (glowAlpha > 0f) {
                        drawRoundRect(
                            color = palette.focusRing.copy(alpha = glowAlpha),
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                            style = Stroke(width = glowStroke * 2.2f)
                        )
                    }
                }
            }
            .clip(shape)
            .background(bg)
            .border(
                width = when {
                    focused && selected -> 2.5.dp
                    focused -> 2.dp
                    selected -> 1.dp
                    else -> 0.dp
                },
                color = when {
                    focused -> palette.focusRing
                    selected -> palette.accent.copy(alpha = 0.45f)
                    else -> Color.Transparent
                },
                shape = shape
            )
            .tvClickable(
                onFocusChangedState = { focused = it },
                onFocused = { if (selectOnFocus) onSelect() },
                onClick = onSelect
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(
                    when {
                        // Dark tile: the icon's white rim would vanish on the white focused row.
                        focused -> fg
                        selected -> palette.accent.copy(alpha = 0.24f)
                        else -> Color.Transparent
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(imageVector = icon.vector(selected), contentDescription = label, tint = Color.Unspecified, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            color = fg,
            fontSize = 15.sp,
            fontFamily = FontFamily.SansSerif,
            fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (isModified) {
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (focused) fg else palette.focusRing)
            )
        }
    }
}

private data class SettingsGroupRow(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val target: SettingsSubPage
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsSubPageContent(
    subPage: SettingsSubPage,
    embedded: Boolean = false,
    onClearProfileHistory: (String) -> Unit = {},
    onOpenService: (SettingsSubPage) -> Unit = {},
    isTv: Boolean = false,
    settings: AppSettings,
    pinMigrationState: PinMigrationState = PinMigrationState.DONE,
    onRetryPinMigration: () -> Unit = {},
    companionUrl: String,
    account: AccountUi,
    screenMemory: ScreenMemory? = null,
    listState: LazyListState = rememberLazyListState(),
    onBack: () -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onSyncStremio: (String, String) -> Unit = { _, _ -> },
    onExportPortableCode: suspend () -> String = { "" },
    onImportPortableCode: (String) -> Unit = {},
    addonsQrUrl: String,
    companionSession: CompanionSessionState,
    onRefreshCompanionSession: () -> Unit,
    onBindCompanionServer: () -> Unit,
    onUnbindCompanionServer: () -> Unit,
    onImportJsonBackup: (String) -> Unit = {},
    onExportSettingsCode: () -> String = { "" },
    onImportSettingsCode: (String) -> Unit = {}
) {
    val palette = LocalQuernPalette.current
    val isTvDevice = isTvHardware(LocalContext.current)
    val isAr = settings.effectiveLanguage == AppLanguage.ARABIC
    val backFocus = remember { FocusRequester() }

    LaunchedEffect(subPage) {
        if (isTv && !embedded) {
            withFrameNanos { }
            runCatching { backFocus.requestFocus() }
        }
    }

    val backupFocus = remember { FocusRequester() }
    val backupScope = rememberCoroutineScope()
    val title = when (subPage) {
        SettingsSubPage.ACCOUNT -> qString(R.string.settings_group_account)
        SettingsSubPage.PROFILES -> qString(R.string.settings_group_profile)
        else -> qString(R.string.settings_title)
    }

    val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    val navBarBottom = if (isCompact) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = if (isCompact) navBarBottom + 136.dp else 110.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (!embedded) {
            item(key = "topbar") {
                SubPageTopBar(title = title, onBack = onBack, backFocusRequester = backFocus)
            }
        } else {
            val headerStrings = when (subPage) {
                SettingsSubPage.ACCOUNT -> R.string.settings_group_account to R.string.settings_group_account_desc
                SettingsSubPage.PROFILES -> R.string.settings_group_profile to R.string.settings_profiles_desc
                SettingsSubPage.INTEGRATION_HUB -> R.string.settings_group_integrations to R.string.settings_group_integrations_desc
                else -> null
            }
            if (headerStrings != null) {
                item(key = "header") {
                    SettingsSectionHeaderBar(
                        title = qString(headerStrings.first),
                        subtitle = qString(headerStrings.second),
                        isModified = false
                    )
                }
            }
        }

        when (subPage) {
            SettingsSubPage.ACCOUNT -> {
                rememberedSettingsItem(screenMemory, SettingsGroup.ACCOUNT, "quern_account", 1) {
                    QuernAccountCard(account = account) {
                        backupScope.launch {
                            withFrameNanos { }
                            listState.scrollToItem(3)
                            withFrameNanos { }
                            if (isTvDevice && listState.layoutInfo.visibleItemsInfo.any { it.key == "full_backup" }) {
                                backupFocus.requestFocus()
                            }
                        }
                    }
                }

                // Portable Settings Backup (Strictly NO Secrets)
                rememberedSettingsItem(screenMemory, SettingsGroup.ACCOUNT, "settings_export_import", 2) {
                    var showExportDialog by remember { mutableStateOf(false) }
                    var showImportDialog by remember { mutableStateOf(false) }
                    var portable by remember { mutableStateOf(false) }
                    val exportBtnFocus = remember { FocusRequester() }
                    val importBtnFocus = remember { FocusRequester() }
                    val exportPortableFocus = remember { FocusRequester() }
                    val importPortableFocus = remember { FocusRequester() }
                    DialogFocusReturnEffect(isOpen = showExportDialog, isTv = isTv,
                        openerFocus = if (portable) exportPortableFocus else exportBtnFocus)
                    DialogFocusReturnEffect(isOpen = showImportDialog, isTv = isTv,
                        openerFocus = if (portable) importPortableFocus else importBtnFocus)
                    var exportedCode by remember(showExportDialog, portable) { mutableStateOf("") }
                    LaunchedEffect(showExportDialog, portable) {
                        exportedCode = when {
                            !showExportDialog -> ""
                            portable -> onExportPortableCode()
                            else -> onExportSettingsCode()
                        }
                    }
                    val codeHelp = if (portable) R.string.settings_portable_code_help
                        else R.string.settings_export_import_help

                    var showJsonBackupDialog by remember { mutableStateOf(false) }
                    val jsonBackupBtnFocus = remember { FocusRequester() }
                    DialogFocusReturnEffect(isOpen = showJsonBackupDialog, isTv = isTv, openerFocus = jsonBackupBtnFocus)

                    SettingSectionCard(title = qString(R.string.settings_export_import_title)) {
                        HelpTextLine(qString(R.string.settings_export_import_help))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SelectablePillOption(
                                label = qString(R.string.settings_export_btn),
                                selected = true,
                                modifier = Modifier.focusRequester(exportBtnFocus),
                                onClick = { portable = false; showExportDialog = true }
                            )
                            SelectablePillOption(
                                label = qString(R.string.settings_import_btn),
                                selected = false,
                                modifier = Modifier.focusRequester(importBtnFocus),
                                onClick = { portable = false; showImportDialog = true }
                            )
                        }
                        HelpTextLine(qString(R.string.settings_portable_code_help))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SelectablePillOption(qString(R.string.settings_export_portable_code), false,
                                Modifier.focusRequester(exportPortableFocus)) {
                                portable = true
                                showExportDialog = true
                            }
                            SelectablePillOption(qString(R.string.settings_import_portable_code), false,
                                Modifier.focusRequester(importPortableFocus)) {
                                portable = true
                                showImportDialog = true
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = if (isTvDevice) {
                                qString(R.string.account_json_backup_dialog_desc, companionUrl)
                            } else {
                                qString(R.string.account_json_backup_dialog_desc_phone)
                            },
                            color = LumaTextSecondary,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.height(12.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SelectablePillOption(
                                label = qString(R.string.account_import_json_backup_btn),
                                selected = false,
                                modifier = Modifier.focusRequester(jsonBackupBtnFocus),
                                onClick = { showJsonBackupDialog = true }
                            )
                        }
                    }

                    if (showExportDialog) {
                        AlertDialog(
                            onDismissRequest = { showExportDialog = false },
                            containerColor = palette.surfaceElevated,
                            title = { Text(qString(if (portable) R.string.settings_export_portable_code else R.string.settings_export_import_title), color = Color.White, fontWeight = FontWeight.Bold) },
                            text = {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(qString(codeHelp), color = LumaTextSecondary, fontSize = 12.sp)
                                    if (exportedCode.isNotBlank()) {
                                        if (!portable) QrCodeCard(content = exportedCode, size = 150.dp)
                                        TvMultilineOutlinedTextField(
                                            value = exportedCode,
                                            onValueChange = {},
                                            readOnly = true,
                                            maxLines = 4,
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedBorderColor = palette.focusRing,
                                                unfocusedBorderColor = palette.border,
                                                focusedTextColor = Color.White,
                                                unfocusedTextColor = Color.White
                                            ),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            },
                            confirmButton = {},
                            dismissButton = {
                                TextButton(onClick = { showExportDialog = false }) {
                                    Text(qString(R.string.common_close), color = LumaTextSecondary)
                                }
                            }
                        )
                    }

                    if (showImportDialog) {
                        var draftCode by remember { mutableStateOf("") }
                        AlertDialog(
                            onDismissRequest = { showImportDialog = false },
                            containerColor = palette.surfaceElevated,
                            title = { Text(qString(if (portable) R.string.settings_import_portable_code else R.string.settings_import_btn), color = Color.White, fontWeight = FontWeight.Bold) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(qString(codeHelp), color = LumaTextSecondary, fontSize = 12.sp)
                                    TvMultilineOutlinedTextField(
                                        value = draftCode,
                                        onValueChange = { draftCode = it },
                                        placeholder = { Text(if (portable) "QUERN1:..." else "QUERN-CFG-1:...", fontSize = 12.sp) },
                                        maxLines = 5,
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = palette.focusRing,
                                            unfocusedBorderColor = palette.border,
                                            focusedTextColor = Color.White,
                                            unfocusedTextColor = Color.White
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            },
                            confirmButton = {
                                SelectablePillOption(
                                    label = qString(R.string.common_save),
                                    selected = true,
                                    onClick = {
                                        if (draftCode.isNotBlank()) {
                                            if (portable) onImportPortableCode(draftCode) else onImportSettingsCode(draftCode)
                                            showImportDialog = false
                                        }
                                    }
                                )
                            },
                            dismissButton = {
                                TextButton(onClick = { showImportDialog = false }) {
                                    Text(qString(R.string.common_cancel), color = LumaTextSecondary)
                                }
                            }
                        )
                    }

                    if (showJsonBackupDialog) {
                        var jsonBackupInput by remember { mutableStateOf("") }
                        AlertDialog(
                            onDismissRequest = { showJsonBackupDialog = false },
                            containerColor = palette.surfaceElevated,
                            title = { Text(qString(R.string.account_import_json_backup_btn), color = Color.White, fontWeight = FontWeight.Bold) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = if (isTvDevice) {
                                            qString(R.string.account_json_backup_dialog_desc, companionUrl)
                                        } else {
                                            qString(R.string.account_json_backup_dialog_desc_phone)
                                        },
                                        color = LumaTextSecondary,
                                        fontSize = 12.sp
                                    )
                                    TvMultilineOutlinedTextField(
                                        value = jsonBackupInput,
                                        onValueChange = { jsonBackupInput = it },
                                        maxLines = 6,
                                        label = { Text(qString(R.string.account_json_backup_field)) },
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = palette.focusRing,
                                            unfocusedBorderColor = palette.border,
                                            focusedTextColor = Color.White,
                                            unfocusedTextColor = Color.White
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            },
                            confirmButton = {
                                SelectablePillOption(
                                    label = qString(R.string.account_import_btn),
                                    selected = true,
                                    onClick = {
                                        showJsonBackupDialog = false
                                        onImportJsonBackup(jsonBackupInput)
                                    }
                                )
                            },
                            dismissButton = {
                                TextButton(onClick = { showJsonBackupDialog = false }) { Text(qString(R.string.common_cancel), color = LumaTextSecondary) }
                            }
                        )
                    }
                }

                rememberedSettingsItem(screenMemory, SettingsGroup.ACCOUNT, "full_backup", 3) {
                    if (isTvDevice) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(qString(R.string.backup_tv_hint), color = LumaTextSecondary)
                            QuernCompanionSignInCard(
                                url = companionUrl.substringBefore("#").trimEnd('/') + "/#backup",
                                session = companionSession,
                                onRefreshSession = onRefreshCompanionSession,
                                onBindServer = onBindCompanionServer,
                                onUnbindServer = onUnbindCompanionServer,
                                titleRes = R.string.backup_full,
                                modifier = Modifier.fillMaxWidth().focusRequester(backupFocus)
                            )
                        }
                    } else PhoneBackupCard()
                }
            }

            SettingsSubPage.INTEGRATION_HUB -> {
                rememberedSettingsItem(screenMemory, SettingsGroup.INTEGRATIONS, "integration_services", 1) {
                    var showStremioDialog by remember { mutableStateOf(false) }
                    val stremioBtnFocus = remember { FocusRequester() }
                    DialogFocusReturnEffect(isOpen = showStremioDialog, isTv = isTv, openerFocus = stremioBtnFocus)
                    SettingSectionCard(qString(R.string.group_services)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SelectablePillOption(
                                qString(R.string.services_debrid_title), false, Modifier.settingsPaneEntry()
                            ) { onOpenService(SettingsSubPage.INTEGRATIONS) }
                            SelectablePillOption(qString(R.string.accounts_tracking_title), false) {
                                onOpenService(SettingsSubPage.TRACKING)
                            }
                            SelectablePillOption(
                                qString(R.string.account_sync_stremio_btn), false,
                                Modifier.focusRequester(stremioBtnFocus)
                            ) { showStremioDialog = true }
                        }
                    }
                    if (showStremioDialog) {
                        var stEmail by remember { mutableStateOf("") }
                        var stPass by remember { mutableStateOf("") }
                        val stFocusManager = LocalFocusManager.current
                        val stKeyboard = LocalSoftwareKeyboardController.current
                        AlertDialog(
                            onDismissRequest = { showStremioDialog = false },
                            containerColor = palette.surfaceElevated,
                            title = { Text(qString(R.string.account_stremio_dialog_title), color = Color.White, fontWeight = FontWeight.Bold) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(qString(R.string.account_stremio_dialog_desc), color = LumaTextSecondary, fontSize = 12.sp)
                                    OutlinedTextField(
                                        value = stEmail,
                                        onValueChange = { stEmail = it },
                                        label = { Text(qString(R.string.account_stremio_email)) },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                        keyboardActions = KeyboardActions(onNext = {
                                            if (!stFocusManager.moveFocus(FocusDirection.Down)) {
                                                stFocusManager.moveFocus(FocusDirection.Next)
                                            }
                                        }),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = palette.focusRing,
                                            unfocusedBorderColor = palette.border,
                                            focusedTextColor = Color.White,
                                            unfocusedTextColor = Color.White
                                        ),
                                        modifier = Modifier.fillMaxWidth().tvTextFieldFocusEscape()
                                    )
                                    OutlinedTextField(
                                        value = stPass,
                                        onValueChange = { stPass = it },
                                        label = { Text(qString(R.string.account_stremio_password)) },
                                        singleLine = true,
                                        visualTransformation = PasswordVisualTransformation(),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                        keyboardActions = KeyboardActions(onDone = {
                                            stKeyboard?.hide()
                                            if (!stFocusManager.moveFocus(FocusDirection.Down)) {
                                                stFocusManager.moveFocus(FocusDirection.Next)
                                            }
                                        }),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = palette.focusRing,
                                            unfocusedBorderColor = palette.border,
                                            focusedTextColor = Color.White,
                                            unfocusedTextColor = Color.White
                                        ),
                                        modifier = Modifier.fillMaxWidth().tvTextFieldFocusEscape()
                                    )
                                }
                            },
                            confirmButton = {
                                SelectablePillOption(
                                    label = qString(R.string.account_sync_now),
                                    selected = true,
                                    onClick = {
                                        showStremioDialog = false
                                        onSyncStremio(stEmail, stPass)
                                    }
                                )
                            },
                            dismissButton = {
                                TextButton(onClick = { showStremioDialog = false }) { Text(qString(R.string.common_cancel), color = LumaTextSecondary) }
                            }
                        )
                    }

                }
                if (isTvDevice) {
                    rememberedSettingsItem(screenMemory, SettingsGroup.INTEGRATIONS, "phone_companion", 2) {
                        QuernCompanionSignInCard(
                            url = addonsQrUrl,
                            session = companionSession,
                            onRefreshSession = onRefreshCompanionSession,
                            onBindServer = onBindCompanionServer,
                            onUnbindServer = onUnbindCompanionServer,
                            compactVertical = false,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            SettingsSubPage.PROFILES -> {
                rememberedSettingsItem(screenMemory, SettingsGroup.PROFILE, "profiles_manager", 1) {
                    ProfilesManagerSection(
                        settings = settings,
                        pinMigrationState = pinMigrationState,
                        onRetryPinMigration = onRetryPinMigration,
                        isAr = isAr,
                        onUpdateSettings = onUpdateSettings
                    )
                }
                rememberedSettingsItem(screenMemory, SettingsGroup.PROFILE, "clear_profile_history", 2) {
                    ClearProfileHistoryCard(settings.activeProfile, onClearProfileHistory)
                }
            }

            else -> Unit
        }
    }
}

@Composable
internal fun SubPageTopBar(
    title: String,
    onBack: () -> Unit,
    backFocusRequester: FocusRequester? = null
) {
    val palette = LocalQuernPalette.current
    var focused by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = if (focused) palette.accent else palette.surfaceElevated,
            shape = CircleShape,
            border = BorderStroke(if (focused) 2.5.dp else 1.dp, if (focused) palette.focusRing else palette.border),
            modifier = Modifier.compactTouchTarget()
                .size(42.dp)
                .then(if (backFocusRequester != null) Modifier.focusRequester(backFocusRequester) else Modifier)
                .clip(CircleShape)
                .tvClickable(
                    onFocusChangedState = { focused = it },
                    onClick = onBack
                )
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = qString(R.string.a11y_back),
                    tint = if (focused) palette.onAccent else Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Text(title, color = LumaTextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
    }
}

private val LocalSettingsPaneEntry = staticCompositionLocalOf<FocusRequester?> { null }

@Composable
internal fun Modifier.settingsPaneEntry(): Modifier =
    LocalSettingsPaneEntry.current?.let { focusRequester(it) } ?: this

@Composable
private fun SettingsPicker(label: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val opener = remember { FocusRequester() }
    val close = remember { FocusRequester() }
    val isTv = LocalQuernLayout.current == QuernLayoutClass.TV
    DialogFocusReturnEffect(open, isTv, opener)
    SelectablePillOption(label, false, modifier.focusRequester(opener)) { open = true }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(label, fontFamily = FontFamily.Serif) },
            text = { Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) { content() } },
            confirmButton = {
                LaunchedEffect(Unit) {
                    if (isTv) {
                        withFrameNanos { }
                        runCatching { close.requestFocus() }
                    }
                }
                SelectablePillOption(qString(R.string.common_close), false, Modifier.focusRequester(close)) { open = false }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsChoiceRow(label: String, content: @Composable androidx.compose.foundation.layout.FlowRowScope.() -> Unit) {
    if (LocalQuernLayout.current == QuernLayoutClass.COMPACT) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, color = LumaTextPrimary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
        }
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = LumaTextPrimary, modifier = Modifier.weight(1f))
            FlowRow(Modifier.weight(2f), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
        }
    }
    Spacer(Modifier.height(10.dp))
}


@Composable
private fun ActiveProfileBackgroundCard(
    settings: AppSettings,
    modifier: Modifier = Modifier,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit
) {
    val profile = settings.activeProfile
    var selecting by remember { mutableStateOf(false) }
    val opener = remember { FocusRequester() }
    DialogFocusReturnEffect(selecting, LocalQuernLayout.current == QuernLayoutClass.TV, opener)
    SelectablePillOption(qString(R.string.settings_choose_background), false, modifier.focusRequester(opener)) {
        selecting = true
    }
    if (selecting) {
        AlertDialog(
            onDismissRequest = { selecting = false },
            title = { Text(qString(R.string.profile_choose_background), fontFamily = FontFamily.Serif) },
            text = {
                // The compact grid shows all its rows at once when the screen is tall enough.
                val listHeight = if (LocalQuernLayout.current == QuernLayoutClass.COMPACT) 560.dp else 420.dp
                Column(Modifier.heightIn(max = listHeight).verticalScroll(rememberScrollState())) {
                    com.quern.app.ui.components.ProfileBackgroundPicker(
                        selectedKey = profile.backgroundKey ?: settings.theme.backgroundKey,
                        customUrl = profile.backgroundUrl,
                        onSelectPreset = { key ->
                            onUpdateSettings { current ->
                                current.copy(profiles = current.profiles.map {
                                    if (it.id == profile.id) it.copy(backgroundKey = key, backgroundUrl = null) else it
                                })
                            }
                        },
                        onApplyCustomUrl = { url ->
                            onUpdateSettings { current ->
                                current.copy(profiles = current.profiles.map {
                                    if (it.id == profile.id) it.copy(backgroundUrl = url) else it
                                })
                            }
                        }
                    )
                }
            },
            confirmButton = { TextButton(onClick = { selecting = false }) { Text(qString(R.string.common_close)) } }
        )
    }
}

@Composable
internal fun DestructiveSettingsPill(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = tween(150, easing = FastOutSlowInEasing),
        label = "destructive_pill_scale"
    )
    val shape = RoundedCornerShape(999.dp)
    Surface(
        color = if (focused) LumaRed else LumaRed.copy(alpha = 0.06f),
        shape = shape,
        border = BorderStroke(if (focused) 2.dp else 1.5.dp, if (focused) Color.White else LumaRed.copy(alpha = 0.78f)),
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .drawWithCache {
                val radiusPx = size.height / 2f
                val glowStroke = 3.dp.toPx()
                onDrawBehind {
                    if (focused) {
                        drawRoundRect(
                            color = LumaRed.copy(alpha = 0.45f),
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                            style = Stroke(width = glowStroke * 2f)
                        )
                    }
                }
            }
            .compactTouchTarget()
            .clip(shape)
            .tvClickable(onFocusChangedState = { focused = it }, onClick = onClick)
    ) {
        Text(
            text = label,
            color = if (focused) Color.White else LumaRed,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun ClearProfileHistoryCard(profile: UserProfile, onClearProfileHistory: (String) -> Unit) {
    var confirming by remember(profile.id) { mutableStateOf(false) }
    val opener = remember { FocusRequester() }
    val cancel = remember { FocusRequester() }
    val isTv = LocalQuernLayout.current == QuernLayoutClass.TV
    DialogFocusReturnEffect(confirming, isTv, opener)
    SettingSectionCard(qString(R.string.settings_profile_history)) {
        DestructiveSettingsPill(qString(R.string.settings_clear_profile_history), Modifier.focusRequester(opener)) {
            confirming = true
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(qString(R.string.settings_clear_profile_history)) },
            text = { Text(qString(R.string.settings_clear_profile_history_confirm, profile.name)) },
            dismissButton = {
                LaunchedEffect(Unit) {
                    if (isTv) {
                        withFrameNanos { }
                        runCatching { cancel.requestFocus() }
                    }
                }
                SelectablePillOption(qString(R.string.common_cancel), false, Modifier.focusRequester(cancel)) {
                    confirming = false
                }
            },
            confirmButton = {
                DestructiveSettingsPill(qString(R.string.settings_clear_profile_history)) {
                    confirming = false
                    onClearProfileHistory(profile.id)
                }
            }
        )
    }
}

@Composable
internal fun SettingSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    val palette = LocalQuernPalette.current
    Surface(
        color = if (palette.amoled) palette.surface else Color.White.copy(alpha = 0.035f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, if (palette.amoled) palette.border else Color.White.copy(alpha = 0.08f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(title, color = LumaTextPrimary, fontSize = 18.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
internal fun SelectablePillOption(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val palette = LocalQuernPalette.current
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = tween(150, easing = FastOutSlowInEasing),
        label = "pill_scale"
    )
    val bg = when {
        focused -> Color.White
        selected -> palette.accent.copy(alpha = 0.24f)
        else -> Color.White.copy(alpha = 0.06f)
    }
    val fg = when {
        focused -> Color(0xFF11151E)
        selected -> Color.White
        else -> LumaTextPrimary
    }
    val border = when {
        focused -> BorderStroke(2.dp, palette.focusRing)
        selected -> BorderStroke(1.5.dp, palette.accent.copy(alpha = 0.78f))
        else -> BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
    }

    val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    Surface(
        color = bg,
        shape = RoundedCornerShape(999.dp),
        border = border,
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .drawWithCache {
                val radiusPx = size.height / 2f
                val glowStroke = 2.5.dp.toPx()
                onDrawBehind {
                    if (focused) {
                        drawRoundRect(
                            color = palette.focusRing.copy(alpha = 0.36f),
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                            style = Stroke(width = glowStroke * 2f)
                        )
                    }
                }
            }
            .rememberSettingsControlFocus("pill:$label", searchPreferred = selected)
            .compactTouchTarget()
            .clip(RoundedCornerShape(999.dp))
            .tvClickable(
                enabled = enabled,
                onFocusChangedState = { focused = it },
                onFocused = onFocused,
                onClick = onClick
            )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(
                horizontal = 16.dp,
                vertical = if (isCompact) 12.dp else 10.dp
            )
        ) {
            Text(
                text = label,
                color = fg,
                fontSize = 13.sp,
                fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium
            )
        }
    }
}

@Composable
private fun SettingToggleRow(
    label: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = LocalQuernPalette.current
    val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (enabled && focused) 1.012f else 1f,
        animationSpec = tween(150, easing = FastOutSlowInEasing),
        label = "toggle_row_scale"
    )
    val interactiveModifier = if (enabled) {
        Modifier.tvClickable(
            onFocusChangedState = { focused = it },
            onClick = { onCheckedChange(!checked) }
        )
    } else {
        Modifier
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .drawWithCache {
                val radiusPx = 12.dp.toPx()
                val glowStroke = 2.dp.toPx()
                onDrawBehind {
                    if (enabled && focused) {
                        drawRoundRect(
                            color = palette.focusRing.copy(alpha = 0.34f),
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                            style = Stroke(width = glowStroke * 2f)
                        )
                    }
                }
            }
            .then(if (enabled) Modifier.rememberSettingsControlFocus("toggle:$label") else Modifier)
            .clip(RoundedCornerShape(12.dp))
            .background(if (enabled && focused) palette.accent else Color.Transparent)
            .border(
                width = if (enabled && focused) 2.dp else 0.dp,
                color = if (enabled && focused) palette.focusRing else Color.Transparent,
                shape = RoundedCornerShape(12.dp)
            )
            .then(interactiveModifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            label,
            color = when {
                !enabled -> LumaTextSecondary.copy(alpha = 0.6f)
                focused -> palette.onAccent
                else -> LumaTextPrimary
            },
            fontSize = 14.sp,
            fontWeight = if (enabled && focused) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = quernSwitchColors(onAccentSurface = enabled && focused),
            modifier = Modifier.focusProperties { canFocus = false }
        )
    }
}

private enum class ProfilePinAction {
    UNLOCK_SWITCH,
    REMOVE_PIN,
    CHANGE_PIN,
    DELETE_PROFILE
}

private val PROFILE_ROW_HEIGHT = 76.dp
private val PROFILE_ROW_RADIUS = 14.dp
private val PROFILE_ICON_ONLY_COL_WIDTH = 48.dp
private val PROFILE_NAME_MIN_WIDTH = ProfileManagementPolicy.PROFILE_NAME_MIN_DP.dp
private val PROFILE_BUTTON_HORIZONTAL_PADDING = 12.dp
private val PROFILE_BUTTON_ICON_SIZE = 15.dp
private val PROFILE_BUTTON_ICON_GAP = 5.dp
private const val PROFILE_BUTTON_SLACK_DP = 4f

@Composable
private fun profileActionLabelStyle(bold: Boolean): TextStyle =
    LocalTextStyle.current.merge(
        TextStyle(
            fontSize = 12.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold
        )
    )

@Composable
private fun ProfileRowActionButton(
    icon: ImageVector,
    label: String,
    destructive: Boolean = false,
    fixedWidth: Dp? = null,
    iconOnly: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalQuernPalette.current
    val isCompact = LocalQuernLayout.current == QuernLayoutClass.COMPACT
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = tween(150, easing = FastOutSlowInEasing),
        label = "profile_action_scale"
    )
    val shape = RoundedCornerShape(999.dp)
    val bg = when {
        destructive && focused -> LumaRed
        destructive -> LumaRed.copy(alpha = 0.06f)
        focused -> Color.White
        else -> Color.White.copy(alpha = 0.05f)
    }
    val fg = when {
        destructive && focused -> Color.White
        destructive -> LumaRed
        focused -> Color(0xFF11151E)
        else -> LumaTextPrimary
    }
    val border = when {
        destructive && focused -> BorderStroke(2.dp, Color.White)
        destructive -> BorderStroke(1.5.dp, LumaRed.copy(alpha = 0.78f))
        focused -> BorderStroke(2.dp, palette.focusRing)
        else -> BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))
    }
    val glowColor = if (destructive) LumaRed else palette.focusRing

    val sizeModifier = when {
        iconOnly -> Modifier.size(fixedWidth ?: PROFILE_ICON_ONLY_COL_WIDTH)
        fixedWidth != null -> Modifier.width(fixedWidth).height(36.dp)
        else -> Modifier.heightIn(min = if (isCompact) 48.dp else 36.dp)
    }

    Surface(
        color = bg,
        shape = shape,
        border = border,
        modifier = modifier
            .then(sizeModifier)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .drawWithCache {
                val radiusPx = size.height / 2f
                val glowStroke = 2.5.dp.toPx()
                onDrawBehind {
                    if (focused) {
                        drawRoundRect(
                            color = glowColor.copy(alpha = 0.38f),
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                            style = Stroke(width = glowStroke * 2f)
                        )
                    }
                }
            }
            .clip(shape)
            .tvClickable(
                onFocusChangedState = { focused = it },
                onClick = onClick
            )
    ) {
        if (iconOnly) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = fg,
                    modifier = Modifier.size(18.dp)
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(horizontal = PROFILE_BUTTON_HORIZONTAL_PADDING),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PROFILE_BUTTON_ICON_GAP, Alignment.CenterHorizontally)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(PROFILE_BUTTON_ICON_SIZE)
                )
                Text(
                    text = label,
                    color = fg,
                    style = profileActionLabelStyle(bold = focused),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun AddProfileListRow(
    label: String,
    isCompact: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalQuernPalette.current
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.015f else 1f,
        animationSpec = tween(150, easing = FastOutSlowInEasing),
        label = "add_profile_row_scale"
    )
    val shape = RoundedCornerShape(PROFILE_ROW_RADIUS)
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (isCompact) Modifier.heightIn(min = 64.dp) else Modifier.height(PROFILE_ROW_HEIGHT))
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .drawWithCache {
                val radiusPx = PROFILE_ROW_RADIUS.toPx()
                val strokePx = if (focused) 2.dp.toPx() else 1.5.dp.toPx()
                val glowStroke = 2.5.dp.toPx()
                onDrawBehind {
                    if (focused) {
                        drawRoundRect(
                            color = palette.focusRing.copy(alpha = 0.36f),
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                            style = Stroke(width = glowStroke * 2f)
                        )
                    } else {
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.24f),
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                            style = Stroke(width = strokePx, pathEffect = dashEffect)
                        )
                    }
                }
            }
            .clip(shape)
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.025f))
            .then(if (focused) Modifier.border(2.dp, palette.focusRing, shape) else Modifier)
            .tvClickable(
                onFocusChangedState = { focused = it },
                onClick = onClick
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .drawWithCache {
                    val strokePx = 1.5.dp.toPx()
                    onDrawBehind {
                        drawCircle(
                            color = if (focused) Color(0xFF11151E).copy(alpha = 0.35f) else Color.White.copy(alpha = 0.32f),
                            style = Stroke(width = strokePx, pathEffect = dashEffect)
                        )
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = null,
                tint = if (focused) Color(0xFF11151E) else LumaTextPrimary,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            color = if (focused) Color(0xFF11151E) else LumaTextPrimary,
            fontSize = 15.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfilesManagerSection(
    settings: AppSettings,
    pinMigrationState: PinMigrationState = PinMigrationState.DONE,
    onRetryPinMigration: () -> Unit = {},
    isAr: Boolean,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit
) {
    val palette = LocalQuernPalette.current
    val layoutClass = LocalQuernLayout.current
    val isTvLayout = layoutClass == QuernLayoutClass.TV
    val isCompactLayout = layoutClass == QuernLayoutClass.COMPACT
    var showCreateDialog by remember { mutableStateOf(false) }
    var pinChallenge by remember { mutableStateOf<Pair<String, ProfilePinAction>?>(null) }
    var pendingPinChallenge by remember { mutableStateOf<Pair<String, ProfilePinAction>?>(null) }
    var managePinOptionsProfileId by remember { mutableStateOf<String?>(null) }
    var forgotPinProfileId by remember { mutableStateOf<String?>(null) }
    var failedMigrationProfileId by remember { mutableStateOf<String?>(null) }
    var setPinTargetProfile by remember { mutableStateOf<UserProfile?>(null) }
    var renameProfileId by remember { mutableStateOf<String?>(null) }
    var avatarPickerProfileId by remember { mutableStateOf<String?>(null) }
    var confirmDeleteProfileId by remember { mutableStateOf<String?>(null) }
    val addProfileBtnFocus = remember { FocusRequester() }
    var lastDialogOpener by remember { mutableStateOf<FocusRequester?>(null) }
    val anyProfileDialogOpen = showCreateDialog ||
        pinChallenge != null ||
        managePinOptionsProfileId != null ||
        forgotPinProfileId != null ||
        failedMigrationProfileId != null ||
        setPinTargetProfile != null ||
        avatarPickerProfileId != null ||
        renameProfileId != null ||
        confirmDeleteProfileId != null
    DialogFocusReturnEffect(isOpen = anyProfileDialogOpen, isTv = isTvLayout, openerFocus = lastDialogOpener)

    fun requestPinChallenge(profile: UserProfile, action: ProfilePinAction) {
        when {
            pinMigrationState == PinMigrationState.MIGRATING -> {
                pendingPinChallenge = profile.id to action
            }
            PinHasher.isHashed(profile.pinCode) -> {
                pinChallenge = profile.id to action
            }
            else -> {
                failedMigrationProfileId = profile.id
            }
        }
    }

    // Wait for PIN migration to complete before opening any PIN challenge so it never fails closed during the race
    LaunchedEffect(pendingPinChallenge, pinMigrationState, settings.profiles) {
        val (pendingId, action) = pendingPinChallenge ?: return@LaunchedEffect
        if (pinMigrationState == PinMigrationState.MIGRATING) return@LaunchedEffect
        val live = settings.profiles.firstOrNull { it.id == pendingId }
        pendingPinChallenge = null
        if (live == null) return@LaunchedEffect
        when {
            !live.isLocked -> {
                when (action) {
                    ProfilePinAction.UNLOCK_SWITCH -> onUpdateSettings { it.copy(activeProfileId = live.id) }
                    else -> Unit
                }
            }
            PinHasher.isHashed(live.pinCode) -> pinChallenge = live.id to action
            else -> failedMigrationProfileId = live.id
        }
    }

    Surface(
        color = palette.glassSurface,
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier
            .fillMaxWidth()
            .frostedSheen(cornerRadius = 22.dp, intensity = if (palette.isGlossy) 0.95f else 0.7f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isCompactLayout) 14.dp else 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = qString(R.string.profiles_section_header),
                    color = LumaTextPrimary,
                    fontSize = 16.sp,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = qString(R.string.profiles_count_of_max, settings.profiles.size, MAX_PROFILES),
                    color = LumaTextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            if (pinMigrationState == PinMigrationState.MIGRATING) {
                Text(
                    text = qString(R.string.profiles_pin_migrating),
                    color = palette.focusRing,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            } else if (pinMigrationState == PinMigrationState.FAILED) {
                Text(
                    text = qString(R.string.profiles_pin_migration_failed),
                    color = LumaRed,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }

            settings.profiles.forEachIndexed { index, profile ->
                val isMain = ProfileManagementPolicy.isMainProfile(settings.profiles, profile.id)
                val isActive = profile.id == settings.activeProfileId
                val canDelete = ProfileManagementPolicy.canDeleteProfile(settings.profiles, profile.id)
                val editNameFocus = remember(profile.id) { FocusRequester() }
                val pictureFocus = remember(profile.id) { FocusRequester() }
                val pinFocus = remember(profile.id) { FocusRequester() }
                val deleteFocus = remember(profile.id) { FocusRequester() }
                val rowShape = RoundedCornerShape(PROFILE_ROW_RADIUS)
                val rowBg = if (isActive) Color.White.copy(alpha = 0.085f) else Color.White.copy(alpha = 0.035f)
                val rowBorder = if (isActive) palette.accent.copy(alpha = 0.34f) else Color.White.copy(alpha = 0.08f)

                val onEditName: () -> Unit = {
                    lastDialogOpener = editNameFocus
                    renameProfileId = profile.id
                }
                val onPickPicture: () -> Unit = {
                    lastDialogOpener = pictureFocus
                    avatarPickerProfileId = profile.id
                }
                val onToggleLock: () -> Unit = {
                    lastDialogOpener = pinFocus
                    if (profile.isLocked) {
                        managePinOptionsProfileId = profile.id
                    } else {
                        setPinTargetProfile = profile
                    }
                }
                val onRequestDelete: () -> Unit = {
                    if (canDelete) {
                        lastDialogOpener = deleteFocus
                        if (profile.isLocked) {
                            requestPinChallenge(profile, ProfilePinAction.DELETE_PROFILE)
                        } else {
                            confirmDeleteProfileId = profile.id
                        }
                    }
                }
                val onSwitchProfile: () -> Unit = {
                    if (!isActive) {
                        if (profile.isLocked) {
                            requestPinChallenge(profile, ProfilePinAction.UNLOCK_SWITCH)
                        } else {
                            onUpdateSettings { it.copy(activeProfileId = profile.id) }
                        }
                    }
                }

                if (isCompactLayout) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(rowShape)
                            .background(rowBg)
                            .border(1.dp, rowBorder, rowShape)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvClickable(onClick = onSwitchProfile),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ProfileAvatarWithBadges(
                                profile = profile,
                                size = 48.dp,
                                fontSizeSp = 17f,
                                isMainProfile = isMain,
                                isActiveProfile = isActive,
                                badgeSize = 19.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = profile.name,
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (profile.isLocked) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = null,
                                        tint = LumaTextSecondary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            ProfileRowActionButton(
                                icon = Icons.Default.Edit,
                                label = qString(R.string.profile_edit_name),
                                modifier = Modifier.focusRequester(editNameFocus),
                                onClick = onEditName
                            )
                            ProfileRowActionButton(
                                icon = Icons.Default.Face,
                                label = qString(R.string.profile_picture_label),
                                modifier = Modifier.focusRequester(pictureFocus),
                                onClick = onPickPicture
                            )
                            ProfileRowActionButton(
                                icon = if (profile.isLocked) Icons.Default.LockOpen else Icons.Default.Lock,
                                label = qString(if (profile.isLocked) R.string.profile_unlock_action else R.string.profile_lock_action),
                                modifier = Modifier.focusRequester(pinFocus),
                                onClick = onToggleLock
                            )
                            if (canDelete) {
                                ProfileRowActionButton(
                                    icon = Icons.Default.Delete,
                                    label = qString(R.string.profile_delete_action),
                                    destructive = true,
                                    modifier = Modifier.focusRequester(deleteFocus),
                                    onClick = onRequestDelete
                                )
                            }
                        }
                    }
                } else {
                    val textMeasurer = rememberTextMeasurer()
                    val density = LocalDensity.current
                    val labelMeasureStyle = profileActionLabelStyle(bold = true)
                    val editNameLabel = qString(R.string.profile_edit_name)
                    val pictureLabel = qString(R.string.profile_picture_label)
                    val lockLabel = qString(R.string.profile_lock_action)
                    val unlockLabel = qString(R.string.profile_unlock_action)
                    val deleteLabel = qString(R.string.profile_delete_action)
                    val measuredColWidthsDp = remember(
                        editNameLabel, pictureLabel, lockLabel, unlockLabel, deleteLabel,
                        labelMeasureStyle, density.density, density.fontScale
                    ) {
                        fun buttonWidthDp(vararg labels: String): Float {
                            val maxTextPx = labels.maxOf { text ->
                                textMeasurer.measure(text = text, style = labelMeasureStyle, maxLines = 1).size.width
                            }
                            val textDp = with(density) { maxTextPx.toDp().value }
                            // icon (15dp) + icon-to-text gap (5dp) + 12dp padding each side (24dp) + 4dp focus/border slack
                            return ceil(textDp) + PROFILE_BUTTON_ICON_SIZE.value + PROFILE_BUTTON_ICON_GAP.value +
                                (PROFILE_BUTTON_HORIZONTAL_PADDING.value * 2f) + PROFILE_BUTTON_SLACK_DP
                        }
                        listOf(
                            buttonWidthDp(editNameLabel),
                            buttonWidthDp(pictureLabel),
                            buttonWidthDp(lockLabel, unlockLabel),
                            buttonWidthDp(deleteLabel)
                        )
                    }

                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val tier = ProfileManagementPolicy.chooseRowButtonTier(
                            availableWidthDp = maxWidth.value,
                            columnWidthsDp = measuredColWidthsDp
                        )
                        val useIconOnlyButtons = tier == ProfileRowButtonTier.ICON_ONLY
                        val buttonGap = if (useIconOnlyButtons) 6.dp else ProfileManagementPolicy.PROFILE_BUTTON_GAP_DP.dp
                        val editColW = if (useIconOnlyButtons) PROFILE_ICON_ONLY_COL_WIDTH else measuredColWidthsDp[0].dp
                        val pictureColW = if (useIconOnlyButtons) PROFILE_ICON_ONLY_COL_WIDTH else measuredColWidthsDp[1].dp
                        val lockColW = if (useIconOnlyButtons) PROFILE_ICON_ONLY_COL_WIDTH else measuredColWidthsDp[2].dp
                        val deleteColW = if (useIconOnlyButtons) PROFILE_ICON_ONLY_COL_WIDTH else measuredColWidthsDp[3].dp

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(PROFILE_ROW_HEIGHT)
                                .clip(rowShape)
                                .background(rowBg)
                                .border(1.dp, rowBorder, rowShape)
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ProfileAvatarWithBadges(
                                profile = profile,
                                size = 48.dp,
                                fontSizeSp = 17f,
                                isMainProfile = isMain,
                                isActiveProfile = isActive,
                                badgeSize = 19.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .widthIn(min = PROFILE_NAME_MIN_WIDTH),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = profile.name,
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (profile.isLocked) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = null,
                                        tint = LumaTextSecondary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(buttonGap),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ProfileRowActionButton(
                                    icon = Icons.Default.Edit,
                                    label = editNameLabel,
                                    fixedWidth = editColW,
                                    iconOnly = useIconOnlyButtons,
                                    modifier = Modifier
                                        .then(if (index == 0) Modifier.settingsPaneEntry() else Modifier)
                                        .focusRequester(editNameFocus),
                                    onClick = onEditName
                                )
                                ProfileRowActionButton(
                                    icon = Icons.Default.Face,
                                    label = pictureLabel,
                                    fixedWidth = pictureColW,
                                    iconOnly = useIconOnlyButtons,
                                    modifier = Modifier.focusRequester(pictureFocus),
                                    onClick = onPickPicture
                                )
                                ProfileRowActionButton(
                                    icon = if (profile.isLocked) Icons.Default.LockOpen else Icons.Default.Lock,
                                    label = if (profile.isLocked) unlockLabel else lockLabel,
                                    fixedWidth = lockColW,
                                    iconOnly = useIconOnlyButtons,
                                    modifier = Modifier.focusRequester(pinFocus),
                                    onClick = onToggleLock
                                )
                                if (canDelete) {
                                    ProfileRowActionButton(
                                        icon = Icons.Default.Delete,
                                        label = deleteLabel,
                                        destructive = true,
                                        fixedWidth = deleteColW,
                                        iconOnly = useIconOnlyButtons,
                                        modifier = Modifier.focusRequester(deleteFocus),
                                        onClick = onRequestDelete
                                    )
                                } else {
                                    // Reserve the Delete column on the main profile so columns stay aligned.
                                    Spacer(Modifier.width(deleteColW))
                                }
                            }
                        }
                    }
                }
            }

            if (settings.profiles.size < MAX_PROFILES) {
                AddProfileListRow(
                    label = qString(R.string.profile_add_new_row),
                    isCompact = isCompactLayout,
                    modifier = Modifier.focusRequester(addProfileBtnFocus),
                    onClick = {
                        lastDialogOpener = addProfileBtnFocus
                        showCreateDialog = true
                    }
                )
            }
        }
    }

    val profileScope = rememberCoroutineScope()

    settings.profiles.firstOrNull { it.id == confirmDeleteProfileId }?.let { target ->
        val cancelFocus = remember { FocusRequester() }
        AlertDialog(
            onDismissRequest = { confirmDeleteProfileId = null },
            title = { Text(qString(R.string.profile_delete_confirm_title, target.name)) },
            text = { Text(qString(R.string.profile_delete_confirm_body)) },
            dismissButton = {
                LaunchedEffect(Unit) {
                    if (isTvLayout) {
                        withFrameNanos { }
                        runCatching { cancelFocus.requestFocus() }
                    }
                }
                SelectablePillOption(
                    label = qString(R.string.common_cancel),
                    selected = false,
                    modifier = Modifier.focusRequester(cancelFocus)
                ) {
                    confirmDeleteProfileId = null
                }
            },
            confirmButton = {
                DestructiveSettingsPill(qString(R.string.profile_delete_action)) {
                    confirmDeleteProfileId = null
                    onUpdateSettings { st -> ProfileManagementPolicy.deleteProfileSafely(st, target.id) }
                }
            }
        )
    }

    settings.profiles.firstOrNull { it.id == renameProfileId }?.let { profile ->
        var name by remember(profile.id) { mutableStateOf(profile.name) }
        val renameFocusManager = LocalFocusManager.current
        val renameKeyboard = LocalSoftwareKeyboardController.current
        QuernAlertDialog(
            onDismissRequest = { renameProfileId = null },
            title = { Text(qString(R.string.profile_name_label)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        renameKeyboard?.hide()
                        if (!renameFocusManager.moveFocus(FocusDirection.Down)) {
                            renameFocusManager.moveFocus(FocusDirection.Next)
                        }
                    }),
                    label = { Text(qString(R.string.profile_name_label)) },
                    modifier = Modifier.fillMaxWidth().tvTextFieldFocusEscape()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank(),
                    onClick = {
                        onUpdateSettings { current ->
                            current.copy(profiles = current.profiles.map {
                                if (it.id == profile.id) it.copy(name = name.trim()) else it
                            })
                        }
                        renameProfileId = null
                    }
                ) { Text(qString(R.string.common_save)) }
            },
            dismissButton = {
                TextButton(onClick = { renameProfileId = null }) {
                    Text(qString(R.string.common_cancel))
                }
            }
        )
    }

    if (showCreateDialog) {
        CreateProfileDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { name, colorHex, pin, avatarKey, avatarUrl ->
                showCreateDialog = false
                profileScope.launch {
                    val newProfile = buildNewProfile(name, colorHex, pin, avatarKey, avatarUrl)
                    onUpdateSettings { st ->
                        st.addAndActivateProfile(newProfile)
                    }
                }
            }
        )
    }

    val avatarPickerProfile = avatarPickerProfileId?.let { id ->
        settings.profiles.firstOrNull { it.id == id }
    }
    avatarPickerProfile?.let { target ->
        AlertDialog(
            onDismissRequest = { avatarPickerProfileId = null },
            containerColor = palette.surfaceElevated,
            modifier = Modifier.widthIn(max = 580.dp),
            title = {
                Text(
                    text = "${qString(R.string.profile_choose_picture)} — ${target.name}",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 480.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    ProfileAvatarGrid(
                        profileName = target.name,
                        colorHex = target.avatarColorHex,
                        selectedKey = target.avatarKey,
                        customUrl = target.avatarUrl,
                        itemSize = 72.dp,
                        onSelect = { key ->
                            avatarPickerProfileId = null
                            onUpdateSettings { st ->
                                st.copy(profiles = st.profiles.map {
                                    if (it.id == target.id) it.copy(avatarKey = key, avatarUrl = null) else it
                                })
                            }
                        },
                        onSelectMonogram = { tintHex ->
                            onUpdateSettings { st ->
                                st.copy(profiles = st.profiles.map {
                                    if (it.id == target.id) {
                                        it.copy(avatarKey = null, avatarUrl = null, avatarColorHex = tintHex)
                                    } else {
                                        it
                                    }
                                })
                            }
                        },
                        onApplyCustomUrl = { url ->
                            onUpdateSettings { st ->
                                st.copy(profiles = st.profiles.map {
                                    if (it.id == target.id) it.copy(avatarUrl = url) else it
                                })
                            }
                            if (url != null) avatarPickerProfileId = null
                        }
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { avatarPickerProfileId = null }) {
                    Text(qString(R.string.common_close), color = LumaTextSecondary)
                }
            }
        )
    }

    val manageOptionsProfile = managePinOptionsProfileId?.let { id ->
        settings.profiles.firstOrNull { it.id == id }
    }
    manageOptionsProfile?.let { target ->
        AlertDialog(
            onDismissRequest = { managePinOptionsProfileId = null },
            containerColor = palette.surfaceElevated,
            title = {
                Text(
                    text = if (isAr) "إدارة رمز PIN — ${target.name}" else "Manage PIN — ${target.name}",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = if (isAr) {
                            "يتطلب تغيير أو إزالة الرمز إدخال الرمز الحالي أولاً."
                        } else {
                            "Changing or removing the PIN requires verifying the current PIN first."
                        },
                        color = LumaTextSecondary,
                        fontSize = 13.sp
                    )
                    SelectablePillOption(
                        label = if (isAr) "تغيير رمز PIN" else "Change PIN",
                        selected = true,
                        onClick = {
                            managePinOptionsProfileId = null
                            requestPinChallenge(target, ProfilePinAction.CHANGE_PIN)
                        }
                    )
                    SelectablePillOption(
                        label = if (isAr) "إزالة رمز PIN" else "Remove PIN",
                        selected = false,
                        onClick = {
                            managePinOptionsProfileId = null
                            requestPinChallenge(target, ProfilePinAction.REMOVE_PIN)
                        }
                    )
                    SelectablePillOption(
                        label = if (isAr) "نسيت الرمز؟" else "Forgot PIN?",
                        selected = false,
                        onClick = {
                            managePinOptionsProfileId = null
                            forgotPinProfileId = target.id
                        }
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { managePinOptionsProfileId = null }) {
                    Text(qString(R.string.common_cancel), color = LumaTextSecondary)
                }
            }
        )
    }

    val activeChallenge = pinChallenge?.let { (id, action) ->
        settings.profiles.firstOrNull { it.id == id }?.let { it to action }
    }
    activeChallenge?.let { (target, action) ->
        val (dialogTitle, dialogSubtitle) = when (action) {
            ProfilePinAction.UNLOCK_SWITCH ->
                qString(R.string.profile_unlock_title, target.name) to qString(R.string.profile_unlock_subtitle)
            ProfilePinAction.REMOVE_PIN ->
                (if (isAr) "تأكيد إزالة رمز PIN" else "Verify Current PIN") to
                    (if (isAr) "أدخل الرمز الحالي لإزالة القفل عن ${target.name}" else "Enter current PIN to remove lock on ${target.name}")
            ProfilePinAction.CHANGE_PIN ->
                (if (isAr) "تأكيد تغيير رمز PIN" else "Verify Current PIN") to
                    (if (isAr) "أدخل الرمز الحالي لملف ${target.name} لتغييره" else "Enter current PIN for ${target.name} before setting a new one")
            ProfilePinAction.DELETE_PROFILE ->
                (if (isAr) "تأكيد حذف الملف" else "Verify PIN to Delete") to
                    (if (isAr) "أدخل الرمز الحالي لحذف ${target.name}" else "Enter current PIN to delete ${target.name}")
        }
        PinKeypadDialog(
            profileId = target.id,
            title = dialogTitle,
            subtitle = dialogSubtitle,
            expectedPinHash = target.pinCode,
            isAr = isAr,
            onForgotPin = {
                pinChallenge = null
                forgotPinProfileId = target.id
            },
            onDismiss = { pinChallenge = null },
            onPinAccepted = {
                pinChallenge = null
                when (action) {
                    ProfilePinAction.UNLOCK_SWITCH -> {
                        onUpdateSettings { it.copy(activeProfileId = target.id) }
                    }
                    ProfilePinAction.REMOVE_PIN -> {
                        onUpdateSettings { st ->
                            st.copy(
                                profiles = st.profiles.map {
                                    if (it.id == target.id) it.copy(pinCode = null) else it
                                }
                            )
                        }
                    }
                    ProfilePinAction.CHANGE_PIN -> {
                        setPinTargetProfile = target
                    }
                    ProfilePinAction.DELETE_PROFILE -> {
                        onUpdateSettings { st ->
                            ProfileManagementPolicy.deleteProfileSafely(st, target.id)
                        }
                    }
                }
            }
        )
    }

    val forgotPinProfile = forgotPinProfileId?.let { id ->
        settings.profiles.firstOrNull { it.id == id }
    }
    forgotPinProfile?.let { target ->
        ForgotProfilePinDialog(
            target = target,
            isAr = isAr,
            onDismiss = { forgotPinProfileId = null },
            onConfirm = {
                forgotPinProfileId = null
                onUpdateSettings { it.clearProfilePin(target.id) }
            }
        )
    }

    val failedMigrationProfile = failedMigrationProfileId?.let { id ->
        settings.profiles.firstOrNull { it.id == id }
    }
    failedMigrationProfile?.let { target ->
        AlertDialog(
            onDismissRequest = { failedMigrationProfileId = null },
            containerColor = palette.surfaceElevated,
            title = {
                Text(
                    text = if (isAr) "تعذر ترقية رمز PIN" else "PIN Upgrade Required",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = if (isAr) {
                        "لم تكتمل ترقية رمز PIN القديم للملف '${target.name}'. يمكنك إعادة المحاولة أو إعادة تعيين الرمز لفتح الملف دون فقدان الوصول."
                    } else {
                        "The legacy PIN for '${target.name}' could not be upgraded automatically. You can retry the upgrade or reset the PIN to open the profile."
                    },
                    color = LumaTextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                SelectablePillOption(
                    label = if (isAr) "إعادة المحاولة" else "Retry Upgrade",
                    selected = true,
                    onClick = {
                        failedMigrationProfileId = null
                        pendingPinChallenge = target.id to ProfilePinAction.UNLOCK_SWITCH
                        onRetryPinMigration()
                    }
                )
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectablePillOption(
                        label = if (isAr) "إزالة الرمز والفتح" else "Reset PIN & Open",
                        selected = false,
                        onClick = {
                            failedMigrationProfileId = null
                            onUpdateSettings { st ->
                                st.copy(
                                    profiles = st.profiles.map {
                                        if (it.id == target.id) it.copy(pinCode = null) else it
                                    },
                                    activeProfileId = target.id
                                )
                            }
                        }
                    )
                    TextButton(onClick = { failedMigrationProfileId = null }) {
                        Text(qString(R.string.common_cancel), color = LumaTextSecondary)
                    }
                }
            }
        )
    }

    setPinTargetProfile?.let { target ->
        PinKeypadDialog(
            profileId = target.id,
            title = qString(R.string.profile_set_pin_title, target.name),
            subtitle = qString(R.string.profile_set_pin_subtitle),
            expectedPinHash = null,
            isAr = isAr,
            onDismiss = { setPinTargetProfile = null },
            onPinAccepted = { newPin ->
                setPinTargetProfile = null
                profileScope.launch {
                    val hashed = PinHasher.hashPinAsync(newPin)
                    onUpdateSettings { st ->
                        st.copy(
                            profiles = st.profiles.map {
                                if (it.id == target.id) it.copy(pinCode = hashed) else it
                            }
                        )
                    }
                }
            }
        )
    }
}

@Composable
private fun MiniActionChip(
    icon: ImageVector,
    label: String,
    tint: Color,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalQuernPalette.current
    var focused by remember { mutableStateOf(false) }
    Surface(
        color = if (focused) palette.accent else palette.surfaceElevated,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(if (focused) 2.dp else 1.dp, if (focused) palette.focusRing else palette.border),
        modifier = modifier.compactTouchTarget()
            .clip(RoundedCornerShape(999.dp))
            .tvClickable(
                onFocusChangedState = { focused = it },
                onClick = onClick
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (label.isEmpty()) 8.dp else 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                icon,
                contentDescription = if (label.isEmpty()) contentDescription else null,
                tint = if (focused) palette.onAccent else tint,
                modifier = Modifier.size(14.dp)
            )
            if (label.isNotEmpty()) {
                Text(label, color = if (focused) palette.onAccent else Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

internal const val MAX_PROFILES = 6

internal fun AppSettings.addAndActivateProfile(profile: UserProfile): AppSettings =
    if (profiles.size >= MAX_PROFILES) this
    else copy(profiles = profiles + profile, activeProfileId = profile.id)

internal fun AppSettings.clearProfilePin(profileId: String): AppSettings {
    PinAttemptTracker.recordSuccess(profileId)
    return copy(profiles = profiles.map {
        if (it.id == profileId) it.copy(pinCode = null) else it
    })
}

@Composable
internal fun ForgotProfilePinDialog(
    target: UserProfile,
    isAr: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val palette = LocalQuernPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated,
        title = {
            Text(
                text = if (isAr) "نسيت رمز PIN؟" else "Forgot PIN?",
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Text(
                text = if (isAr) {
                    "سيؤدي هذا إلى إزالة رمز PIN للملف '${target.name}' فقط. لن تتأثر رموز الملفات الأخرى."
                } else {
                    "This will remove the PIN for '${target.name}' only. Other profiles will not be affected."
                },
                color = LumaTextSecondary,
                fontSize = 13.sp
            )
        },
        confirmButton = {
            SelectablePillOption(
                label = if (isAr) "إزالة رمز هذا الملف" else "Remove PIN for Profile",
                selected = true,
                onClick = onConfirm
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(qString(R.string.common_cancel), color = LumaTextSecondary)
            }
        }
    )
}

/** New profile from the create dialog; a 4-digit PIN is hashed off the main thread. */
internal suspend fun buildNewProfile(
    name: String,
    colorHex: Long,
    pin: String,
    avatarKey: String?,
    avatarUrl: String? = null
): UserProfile {
    val hashedPin = pin.takeIf { it.length == 4 }?.let { PinHasher.hashPinAsync(it) }
    return UserProfile(
        id = "prof_${UUID.randomUUID().toString().take(8)}",
        name = name.trim(),
        avatarColorHex = colorHex,
        pinCode = hashedPin,
        avatarKey = avatarKey,
        avatarUrl = avatarUrl
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun CreateProfileDialog(
    onDismiss: () -> Unit,
    onCreate: (String, Long, String, String?, String?) -> Unit
) {
    val palette = LocalQuernPalette.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val isTvDevice = isTvHardware(LocalContext.current)
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val nameFieldRequester = remember { FocusRequester() }
    val firstColorRequester = remember { FocusRequester() }
    val pinFieldRequester = remember { FocusRequester() }
    val createButtonRequester = remember { FocusRequester() }
    val cancelButtonRequester = remember { FocusRequester() }
    var name by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var nameFieldState by remember { mutableStateOf(TvTextFieldState()) }
    var pinFieldState by remember { mutableStateOf(TvTextFieldState()) }
    var nameFieldFocused by remember { mutableStateOf(false) }
    var pinFieldFocused by remember { mutableStateOf(false) }
    var avatarKey by remember { mutableStateOf<String?>(null) }
    var avatarUrl by remember { mutableStateOf<String?>(null) }
    val avatarColors = listOf(
        0xFFD97736L,
        0xFF8C3B5EL,
        0xFF0E7C7BL,
        0xFF345372L,
        0xFF10B981L,
        0xFFD3D3D3L
    )
    var selectedColor by remember { mutableLongStateOf(avatarColors.first()) }

    LaunchedEffect(isTvDevice) {
        if (isTvDevice) {
            withFrameNanos { }
            runCatching { nameFieldRequester.requestFocus() }
        }
    }
    LaunchedEffect(nameFieldState.showKeyboardNonce) {
        if (isTvDevice && nameFieldState.showKeyboardNonce > 0) {
            withFrameNanos { }
            runCatching { nameFieldRequester.requestFocus() }
            withFrameNanos { }
            keyboard?.show()
        }
    }
    LaunchedEffect(pinFieldState.showKeyboardNonce) {
        if (isTvDevice && pinFieldState.showKeyboardNonce > 0) {
            withFrameNanos { }
            runCatching { pinFieldRequester.requestFocus() }
            withFrameNanos { }
            keyboard?.show()
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (isTvDevice && (nameFieldState.isEditing || pinFieldState.isEditing)) {
                val returnToPin = pinFieldState.isEditing || pinFieldFocused
                val returnToName = nameFieldState.isEditing || nameFieldFocused
                nameFieldState = TvTextFieldPolicy.onBack(nameFieldState).first
                pinFieldState = TvTextFieldPolicy.onBack(pinFieldState).first
                keyboard?.hide()
                when {
                    returnToPin -> runCatching { pinFieldRequester.requestFocus() }
                    returnToName -> runCatching { nameFieldRequester.requestFocus() }
                }
            } else {
                onDismiss()
            }
        },
        modifier = Modifier
            .focusGroup()
            .focusProperties {
                exit = { FocusRequester.Cancel }
            },
        containerColor = palette.surfaceElevated,
        title = {
            Text(
                text = qString(R.string.profile_create_title),
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    readOnly = TvTextFieldPolicy.isReadOnly(isTvDevice, nameFieldState),
                    label = { Text(qString(R.string.profile_name_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(
                        onNext = {
                            if (isTvDevice) {
                                nameFieldState = TvTextFieldPolicy.onSubmit(nameFieldState)
                                keyboard?.hide()
                            }
                            runCatching { firstColorRequester.requestFocus() }
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.focusRing,
                        unfocusedBorderColor = palette.border,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(nameFieldRequester)
                        .pointerInput(isTvDevice) {
                            awaitPointerEventScope {
                                while (true) {
                                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                                    if (isTvDevice && ev.changes.any { it.changedToDownIgnoreConsumed() }) {
                                        if (!nameFieldState.isEditing) {
                                            ev.changes.forEach { it.consume() }
                                        }
                                        nameFieldState = TvTextFieldPolicy.onPointerActivate(nameFieldState)
                                    }
                                }
                            }
                        }
                        .onFocusChanged { state ->
                            nameFieldFocused = state.isFocused
                            if (!state.isFocused) nameFieldState = TvTextFieldPolicy.onFocusLost(nameFieldState)
                        }
                        .focusProperties {
                            up = FocusRequester.Cancel
                            left = FocusRequester.Cancel
                            right = FocusRequester.Cancel
                            down = firstColorRequester
                        }
                        .onPreInterceptKeyBeforeSoftKeyboard { event ->
                            if (isTvDevice && (event.key == Key.Back || event.key == Key.Escape)) {
                                val (next, consumed) = TvTextFieldPolicy.onBackKeyEvent(
                                    state = nameFieldState,
                                    isKeyDown = event.type == KeyEventType.KeyDown,
                                    isKeyUp = event.type == KeyEventType.KeyUp
                                )
                                if (consumed) {
                                    nameFieldState = next
                                    if (event.type == KeyEventType.KeyDown) {
                                        keyboard?.hide()
                                        runCatching { nameFieldRequester.requestFocus() }
                                    }
                                    return@onPreInterceptKeyBeforeSoftKeyboard true
                                }
                            }
                            false
                        }
                        .onPreviewKeyEvent { event ->
                            when {
                                isTvDevice &&
                                    (event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter) -> {
                                    val (next, consumed) = TvTextFieldPolicy.onActivateKeyEvent(
                                        state = nameFieldState,
                                        isDirectionCenter = event.key == Key.DirectionCenter,
                                        isEnter = event.key == Key.Enter || event.key == Key.NumPadEnter,
                                        isKeyDown = event.type == KeyEventType.KeyDown,
                                        isKeyUp = event.type == KeyEventType.KeyUp
                                    )
                                    nameFieldState = next
                                    consumed
                                }
                                isTvDevice && (event.key == Key.Back || event.key == Key.Escape) -> {
                                    val (next, consumed) = TvTextFieldPolicy.onBackKeyEvent(
                                        state = nameFieldState,
                                        isKeyDown = event.type == KeyEventType.KeyDown,
                                        isKeyUp = event.type == KeyEventType.KeyUp
                                    )
                                    if (consumed) {
                                        nameFieldState = next
                                        if (event.type == KeyEventType.KeyDown) {
                                            keyboard?.hide()
                                            runCatching { nameFieldRequester.requestFocus() }
                                        }
                                        true
                                    } else false
                                }
                                event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown -> {
                                    nameFieldState = TvTextFieldPolicy.onFocusLost(nameFieldState)
                                    keyboard?.hide()
                                    runCatching { firstColorRequester.requestFocus() }
                                    true
                                }
                                else -> false
                            }
                        }
                )

                Text(
                    text = qString(R.string.profile_avatar_color),
                    color = LumaTextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    avatarColors.forEachIndexed { idx, hex ->
                        val chosen = selectedColor == hex
                        var focused by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .compactTouchTarget().size(36.dp)
                                .then(
                                    if (idx == 0) {
                                        Modifier
                                            .focusRequester(firstColorRequester)
                                            .focusProperties {
                                                up = nameFieldRequester
                                                left = if (isRtl) FocusRequester.Default else FocusRequester.Cancel
                                                right = if (isRtl) FocusRequester.Cancel else FocusRequester.Default
                                            }
                                    } else if (idx == avatarColors.lastIndex) {
                                        Modifier.focusProperties {
                                            up = nameFieldRequester
                                            left = if (isRtl) FocusRequester.Cancel else FocusRequester.Default
                                            right = if (isRtl) FocusRequester.Default else FocusRequester.Cancel
                                        }
                                    } else {
                                        Modifier.focusProperties {
                                            up = nameFieldRequester
                                        }
                                    }
                                )
                                .clip(CircleShape)
                                .background(Color(hex))
                                .border(
                                    width = if (focused || chosen) 3.dp else 1.dp,
                                    color = if (focused) palette.focusRing else if (chosen) Color.White else palette.border,
                                    shape = CircleShape
                                )
                                .tvClickable(
                                    onFocusChangedState = { focused = it },
                                    onClick = { selectedColor = hex }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (chosen) {
                                Icon(
                                    Icons.Default.Check,
                                    null,
                                    tint = if (hex == 0xFFD3D3D3L) Color.Black else Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                Text(
                    text = qString(R.string.profile_picture_label),
                    color = LumaTextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                ProfileAvatarGrid(
                    profileName = name,
                    colorHex = selectedColor,
                    selectedKey = avatarKey,
                    customUrl = avatarUrl,
                    itemSize = 56.dp,
                    onSelect = {
                        avatarKey = it
                        avatarUrl = null
                    },
                    onSelectMonogram = { tintHex ->
                        selectedColor = tintHex
                        avatarKey = null
                        avatarUrl = null
                    },
                    onApplyCustomUrl = { url -> avatarUrl = url }
                )

                OutlinedTextField(
                    value = pin,
                    onValueChange = { input -> pin = input.filter { it.isDigit() }.take(4) },
                    readOnly = TvTextFieldPolicy.isReadOnly(isTvDevice, pinFieldState),
                    label = { Text(qString(R.string.profile_pin_optional)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (isTvDevice) {
                                pinFieldState = TvTextFieldPolicy.onSubmit(pinFieldState)
                                keyboard?.hide()
                                runCatching { pinFieldRequester.requestFocus() }
                            } else {
                                keyboard?.hide()
                                runCatching { createButtonRequester.requestFocus() }
                            }
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.focusRing,
                        unfocusedBorderColor = palette.border,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(pinFieldRequester)
                        .pointerInput(isTvDevice) {
                            awaitPointerEventScope {
                                while (true) {
                                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                                    if (isTvDevice && ev.changes.any { it.changedToDownIgnoreConsumed() }) {
                                        if (!pinFieldState.isEditing) {
                                            ev.changes.forEach { it.consume() }
                                        }
                                        pinFieldState = TvTextFieldPolicy.onPointerActivate(pinFieldState)
                                    }
                                }
                            }
                        }
                        .onFocusChanged { state ->
                            pinFieldFocused = state.isFocused
                            if (!state.isFocused) pinFieldState = TvTextFieldPolicy.onFocusLost(pinFieldState)
                        }
                        .focusProperties {
                            down = createButtonRequester
                            left = FocusRequester.Cancel
                            right = FocusRequester.Cancel
                        }
                        .onPreInterceptKeyBeforeSoftKeyboard { event ->
                            if (isTvDevice && (event.key == Key.Back || event.key == Key.Escape)) {
                                val (next, consumed) = TvTextFieldPolicy.onBackKeyEvent(
                                    state = pinFieldState,
                                    isKeyDown = event.type == KeyEventType.KeyDown,
                                    isKeyUp = event.type == KeyEventType.KeyUp
                                )
                                if (consumed) {
                                    pinFieldState = next
                                    if (event.type == KeyEventType.KeyDown) {
                                        keyboard?.hide()
                                        runCatching { pinFieldRequester.requestFocus() }
                                    }
                                    return@onPreInterceptKeyBeforeSoftKeyboard true
                                }
                            }
                            false
                        }
                        .onPreviewKeyEvent { event ->
                            when {
                                isTvDevice &&
                                    (event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter) -> {
                                    val (next, consumed) = TvTextFieldPolicy.onActivateKeyEvent(
                                        state = pinFieldState,
                                        isDirectionCenter = event.key == Key.DirectionCenter,
                                        isEnter = event.key == Key.Enter || event.key == Key.NumPadEnter,
                                        isKeyDown = event.type == KeyEventType.KeyDown,
                                        isKeyUp = event.type == KeyEventType.KeyUp
                                    )
                                    pinFieldState = next
                                    consumed
                                }
                                isTvDevice && (event.key == Key.Back || event.key == Key.Escape) -> {
                                    val (next, consumed) = TvTextFieldPolicy.onBackKeyEvent(
                                        state = pinFieldState,
                                        isKeyDown = event.type == KeyEventType.KeyDown,
                                        isKeyUp = event.type == KeyEventType.KeyUp
                                    )
                                    if (consumed) {
                                        pinFieldState = next
                                        if (event.type == KeyEventType.KeyDown) {
                                            keyboard?.hide()
                                            runCatching { pinFieldRequester.requestFocus() }
                                        }
                                        true
                                    } else false
                                }
                                event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown -> {
                                    pinFieldState = TvTextFieldPolicy.onFocusLost(pinFieldState)
                                    keyboard?.hide()
                                    runCatching { createButtonRequester.requestFocus() }
                                    true
                                }
                                event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp -> {
                                    pinFieldState = TvTextFieldPolicy.onFocusLost(pinFieldState)
                                    keyboard?.hide()
                                    focusManager.moveFocus(FocusDirection.Up)
                                    true
                                }
                                event.type == KeyEventType.KeyDown &&
                                    (event.key == Key.DirectionLeft || event.key == Key.DirectionRight) ->
                                    (!pinFieldState.isEditing && isTvDevice) || pin.isEmpty()
                                else -> false
                            }
                        }
                )
            }
        },
        confirmButton = {
            SelectablePillOption(
                label = qString(R.string.profile_create_btn),
                selected = true,
                modifier = Modifier
                    .focusRequester(createButtonRequester)
                    .focusProperties {
                        up = pinFieldRequester
                        down = FocusRequester.Cancel
                        left = if (isRtl) FocusRequester.Cancel else cancelButtonRequester
                        right = if (isRtl) cancelButtonRequester else FocusRequester.Cancel
                        start = cancelButtonRequester
                        end = FocusRequester.Cancel
                    },
                onClick = {
                    if (name.isNotBlank()) {
                        onCreate(name, selectedColor, pin, avatarKey, avatarUrl)
                    }
                }
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .focusRequester(cancelButtonRequester)
                    .focusProperties {
                        up = pinFieldRequester
                        down = FocusRequester.Cancel
                        left = if (isRtl) createButtonRequester else FocusRequester.Cancel
                        right = if (isRtl) FocusRequester.Cancel else createButtonRequester
                        start = FocusRequester.Cancel
                        end = createButtonRequester
                    }
            ) {
                Text(qString(R.string.common_cancel), color = LumaTextSecondary)
            }
        }
    )
}

private object PinAttemptTracker {
    private const val MAX_ATTEMPTS = 5
    private const val LOCKOUT_MS = 30_000L
    private val failedCounts = mutableMapOf<String, Int>()
    private val lockUntilMap = mutableMapOf<String, Long>()

    @Synchronized
    fun lockoutRemainingSec(profileId: String, nowMs: Long = System.currentTimeMillis()): Long {
        val until = lockUntilMap[profileId] ?: 0L
        return ((until - nowMs + 999L) / 1000L).coerceAtLeast(0L)
    }

    @Synchronized
    fun recordFailure(profileId: String, nowMs: Long = System.currentTimeMillis()): Int {
        val next = (failedCounts[profileId] ?: 0) + 1
        if (next >= MAX_ATTEMPTS) {
            failedCounts[profileId] = 0
            lockUntilMap[profileId] = nowMs + LOCKOUT_MS
        } else {
            failedCounts[profileId] = next
        }
        return next
    }

    @Synchronized
    fun recordSuccess(profileId: String) {
        failedCounts.remove(profileId)
        lockUntilMap.remove(profileId)
    }
}

@Composable
internal fun PinKeypadDialog(
    profileId: String,
    title: String,
    subtitle: String,
    expectedPinHash: String?,
    isAr: Boolean,
    onForgotPin: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onPinAccepted: (String) -> Unit
) {
    val palette = LocalQuernPalette.current
    val scope = rememberCoroutineScope()
    var entered by remember { mutableStateOf("") }
    var wrongPin by remember { mutableStateOf(false) }
    var isVerifying by remember { mutableStateOf(false) }
    var lockoutSec by remember(profileId) { mutableLongStateOf(PinAttemptTracker.lockoutRemainingSec(profileId)) }

    LaunchedEffect(profileId, lockoutSec) {
        while (lockoutSec > 0L) {
            delay(1000L)
            lockoutSec = PinAttemptTracker.lockoutRemainingSec(profileId)
        }
    }

    fun pushDigit(d: String) {
        if (isVerifying || lockoutSec > 0L || entered.length >= 4) return
        wrongPin = false
        val next = entered + d
        entered = next
        if (next.length == 4) {
            if (expectedPinHash == null) {
                PinAttemptTracker.recordSuccess(profileId)
                onPinAccepted(next)
            } else {
                isVerifying = true
                scope.launch {
                    val ok = PinHasher.verifyPinAsync(next, expectedPinHash)
                    isVerifying = false
                    if (ok) {
                        PinAttemptTracker.recordSuccess(profileId)
                        onPinAccepted(next)
                    } else {
                        PinAttemptTracker.recordFailure(profileId)
                        lockoutSec = PinAttemptTracker.lockoutRemainingSec(profileId)
                        wrongPin = true
                        entered = ""
                    }
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated,
        title = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Lock, null, tint = palette.focusRing, modifier = Modifier.size(28.dp))
                Spacer(Modifier.height(6.dp))
                Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(subtitle, color = LumaTextSecondary, fontSize = 12.sp)
            }
        },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                // 4 PIN Dots
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    repeat(4) { idx ->
                        val filled = idx < entered.length
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(if (filled) palette.focusRing else Color.Transparent)
                                .border(2.dp, if (wrongPin) LumaRed else palette.focusRing, CircleShape)
                        )
                    }
                }
                if (lockoutSec > 0L) {
                    Text(
                        text = qString(R.string.profile_pin_locked_out, lockoutSec),
                        color = LumaRed,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                } else if (wrongPin) {
                    Text(
                        text = qString(R.string.profile_pin_wrong),
                        color = LumaRed,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // TV-D-Pad friendly 3x4 Number Pad (always LTR so 1-2-3 stays left-to-right in Arabic RTL)
                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("C", "0", "⌫")
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        rows.forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                row.forEach { key ->
                                    var focused by remember { mutableStateOf(false) }
                                    Surface(
                                        color = if (focused) palette.accent else palette.surface,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(
                                            width = if (focused) 2.dp else 1.dp,
                                            color = if (focused) palette.focusRing else palette.border
                                        ),
                                        modifier = Modifier
                                            .size(
                                                width = 68.dp,
                                                height = if (LocalQuernLayout.current == QuernLayoutClass.COMPACT) 48.dp else 46.dp
                                            )
                                            .clip(RoundedCornerShape(12.dp))
                                            .tvClickable(
                                                onFocusChangedState = { focused = it },
                                                onClick = {
                                                    when (key) {
                                                        "C" -> { entered = ""; wrongPin = false }
                                                        "⌫" -> if (entered.isNotEmpty()) entered = entered.dropLast(1)
                                                        else -> pushDigit(key)
                                                    }
                                                }
                                            )
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = key,
                                                color = if (focused) palette.onAccent else Color.White,
                                                fontSize = 18.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (expectedPinHash != null && onForgotPin != null) {
                TextButton(onClick = onForgotPin) {
                    Text(
                        text = if (isAr) "نسيت الرمز؟" else "Forgot PIN?",
                        color = palette.focusRing,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(qString(R.string.common_cancel), color = LumaTextSecondary)
            }
        }
    )
}
