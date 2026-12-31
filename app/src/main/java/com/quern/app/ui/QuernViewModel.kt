package com.quern.app.ui

import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.os.Trace
import android.os.Process
import com.quern.app.BuildConfig
import com.quern.app.MainActivity
import com.quern.app.data.local.QuernDatabase
import com.quern.app.data.stability.CrashRecoverySnapshot
import com.quern.app.data.stability.CrashStore
import com.quern.app.data.stability.DiagnosticReportBuilder
import com.quern.app.data.stability.DiagnosticReportInput
import com.quern.app.data.stability.LocalMetricsTracker
import com.quern.app.data.stability.SafeModeController
import com.quern.app.ui.components.QuernLayoutClass
import com.quern.app.ui.components.isTvHardware
import kotlin.system.exitProcess
import java.util.Locale
import android.content.res.Configuration
import com.quern.app.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.quern.app.data.ContinueWatchingOverlay
import com.quern.app.data.DeviceSourceFilter
import com.quern.app.data.HonestSourceInfo
import com.quern.app.data.OutTodayEpisodeEntry
import com.quern.app.data.OutTodayPolicy
import com.quern.app.data.ReleaseAlertHelper
import com.quern.app.data.ReleaseNotifier
import com.quern.app.data.SeriesEpisodeDiskCache
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import com.quern.app.data.DiscoveryAndLanguageHelper
import com.quern.app.data.DiscoverCatalogEntry
import com.quern.app.data.DiscoverPageState
import com.quern.app.data.DiscoverPagingController
import com.quern.app.data.DiscoverPolicy
import com.quern.app.data.DiscoverSelection
import com.quern.app.data.SavedDiscoverChoice
import com.quern.app.data.local.DiscoverChoiceStore
import com.quern.app.data.PlayStartPolicy
import com.quern.app.data.SeriesSourceMatcher
import com.quern.app.data.SourceOrder
import com.quern.app.data.local.RememberedSeriesSource
import com.quern.app.player.episodePluginStreams
import com.quern.app.player.resolveEpisodeSources
import com.quern.app.player.withEpisodePlugins
import com.quern.app.data.QuernRepository
import com.quern.app.data.SourceSelectionReason
import com.quern.app.data.SourceStreamGuard
import com.quern.app.data.WatchedPolicy
import com.quern.app.data.runSuspendCatching
import com.quern.app.data.addons.AddonHealthResult
import com.quern.app.data.addons.MatchedSubtitlePolicy
import com.quern.app.data.addons.SubtitleFileMatch
import com.quern.app.domain.model.SubtitleLanguage
import kotlinx.coroutines.Deferred
import com.quern.app.data.companion.CompanionApprovalRequest
import com.quern.app.data.companion.CompanionSessionState
import com.quern.app.data.companion.DeviceLinkSessionState
import com.quern.app.data.companion.TvWebCompanionServer
import com.quern.app.data.local.PinMigrationState
import com.quern.app.data.local.SeriesPreference
import com.quern.app.data.local.SeriesPreferenceStore
import com.quern.app.data.local.SeriesSkipStore
import com.quern.app.data.local.SeriesSkipTimings
import com.quern.app.data.local.SubtitleDelayStore
import com.quern.app.data.local.SettingsStore
import com.quern.app.data.plugins.PendingPluginRepoPreview
import com.quern.app.data.plugins.PluginRefreshOutcome
import com.quern.app.data.plugins.PluginRepositoryManager
import com.quern.app.data.plugins.PluginStreamRunner
import com.quern.app.player.SeriesPlaybackPolicy
import com.quern.app.player.PlayerEpisodes
import com.quern.app.player.EpisodeReason
import com.quern.app.player.EpisodeChoiceGate
import com.quern.app.player.EpisodeSwitchState
import com.quern.app.data.servers.ServerTestResult
import com.quern.app.data.servers.WebDavEntry
import com.quern.app.data.sync.CloudSyncManager
import com.quern.app.data.sync.AccountError
import com.quern.app.data.sync.AccountException
import com.quern.app.data.sync.AccountUiMessage
import com.quern.app.data.sync.DeviceLinkClient
import com.quern.app.data.sync.DeviceLinkSubmitResult
import com.quern.app.data.sync.PendingDeviceLink
import com.quern.app.data.sync.QuernAccount
import com.quern.app.data.sync.QuernAccountState
import com.quern.app.data.sync.QuernSyncEngine
import com.quern.app.data.sync.RelayConsumedStatus
import com.quern.app.data.sync.FreshStartOffer
import com.quern.app.data.sync.SyncStatus
import com.quern.app.data.update.AppUpdateManager
import com.quern.app.data.update.UpdateUiState
import com.quern.app.domain.model.CollectionFolder
import com.quern.app.domain.model.CollectionSourceOption
import com.quern.app.domain.model.DiscoverBy
import com.quern.app.domain.model.HomeCollection
import com.quern.app.domain.model.AppSettings
import com.quern.app.domain.model.CatalogRow
import com.quern.app.domain.model.DebridAccountStatus
import com.quern.app.domain.model.DebridCloudItem
import com.quern.app.domain.model.DebridServiceType
import com.quern.app.domain.model.Episode
import com.quern.app.domain.model.InstalledAddon
import com.quern.app.domain.model.InstalledPlugin
import com.quern.app.domain.model.MediaDetail
import com.quern.app.domain.model.MediaItem
import com.quern.app.domain.model.MediaServerConfig
import com.quern.app.domain.model.MediaType
import com.quern.app.domain.model.PluginRepository
import com.quern.app.domain.model.QuernDevicePreset
import com.quern.app.domain.model.SourceOrigin
import com.quern.app.domain.model.StreamSource
import com.quern.app.domain.model.SubtitleTrack
import com.quern.app.domain.model.TmdbConfig
import com.quern.app.domain.model.TraktAuthState
import com.quern.app.domain.model.TraktDeviceCode
import com.quern.app.domain.model.WatchProgress
import com.quern.app.player.HomeFeaturesPolicy
import com.quern.app.player.PlaybackRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class DetailUiState(
    val sessionId: Long = 0L,
    val openedAtMs: Long = 0L,
    val isLoading: Boolean = false,
    val detail: MediaDetail? = null,
    val selectedSeason: Int = 1,
    val selectedEpisode: Episode? = null,
    val isLoadingStreams: Boolean = false,
    val streams: List<StreamSource> = emptyList(),
    val subtitles: List<SubtitleTrack> = emptyList(),
    val resolvingStreamId: String? = null,
    val isFindingBestSource: Boolean = false,
    val statusMessage: String? = null,
    val savedPositionMs: Long = 0L,
    val savedDurationMs: Long = 0L,
    val bestSourceId: String? = null,
    val matchedSourceId: String? = null,
    val hasRememberedSeriesSource: Boolean = false,
    val subtitlesSettled: Boolean = false,
    val bestSourceReason: SourceSelectionReason? = null,
    val deviceSourceFilter: DeviceSourceFilter = DeviceSourceFilter(),
    val recommendations: List<MediaItem> = emptyList(),
    val recommendationsLoaded: Boolean = false,
    val episodesSource: String = ""
)

/** How long starting playback may wait for file-matched subtitles. */
private const val MATCHED_SUBTITLE_WAIT_MS = 2_000L

class QuernViewModel(
    val repository: QuernRepository,
    val settingsStore: SettingsStore,
    val cloudSyncManager: CloudSyncManager,
    val quernAccount: QuernAccount,
    val syncEngine: QuernSyncEngine,
    val updateManager: AppUpdateManager,
    val pluginRepositoryManager: PluginRepositoryManager,
    val pluginStreamRunner: PluginStreamRunner,
    val crashStore: CrashStore,
    val safeModeController: SafeModeController,
    val metricsTracker: LocalMetricsTracker,
    private val appContext: android.content.Context? = null
) : ViewModel() {

    val isSafeMode: Boolean get() = safeModeController.isSafeMode

    fun consumeCrashRecoverySnapshot(): CrashRecoverySnapshot? =
        safeModeController.consumeRecoverySnapshot()

    fun onCurrentTabChanged(tab: QuernTab) {
        safeModeController.updateCurrentTab(tab.name)
    }

    fun onOpenDetailChanged(id: String?, type: MediaType?, inDetailsScreen: Boolean = id != null) {
        safeModeController.updateOpenDetail(id, type?.name, inDetailsScreen)
    }

    fun markHomeStableFor10s() {
        safeModeController.markHomeStable()
    }

    fun restartNormally(activityContext: android.content.Context) {
        safeModeController.prepareNormalRestart()
        val intent = Intent(activityContext, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        activityContext.startActivity(intent)
        Process.killProcess(Process.myPid())
        exitProcess(0)
    }

    fun onPlayerFirstFrameRendered(sessionId: Long) {
        metricsTracker.recordFirstFrameRendered(sessionId)
    }

    fun onPlayerSourceSwitched(isAutoFailover: Boolean) {
        metricsTracker.recordSourceSwitch(isAutoFailover)
    }

    fun onPlayerFailure(errorCodeName: String) {
        metricsTracker.recordPlaybackFailure(errorCodeName)
        val failingStream = _activePlayback.value?.stream
        if (failingStream != null && com.quern.app.data.local.CodecLearning.isCodecOrFormatError(errorCodeName)) {
            repository.recordDeviceCodecResult(failingStream, succeeded = false)
        }
    }

    fun debugSimulateCrash() {
        if (BuildConfig.DEBUG) {
            throw RuntimeException("Simulated crash for Safe Mode verification")
        }
    }

    @Volatile
    private var lastObservedLayoutClass: QuernLayoutClass = QuernLayoutClass.COMPACT

    fun updateLayoutClass(layoutClass: QuernLayoutClass) {
        lastObservedLayoutClass = layoutClass
    }

    fun buildDiagnosticReport(layoutClass: QuernLayoutClass = lastObservedLayoutClass): String {
        val settings = appSettings.value
        val acc = accountState.value
        val sync = syncStatus.value
        val syncLabel = when {
            !acc.isSignedIn -> "signed_out"
            sync.running -> "syncing"
            sync.keyMismatch -> "key_mismatch"
            sync.lastError != null -> "error (${sync.lastError.name})"
            sync.lastSyncAt > 0L -> "synced"
            else -> "idle"
        }
        val knownSecrets = buildList {
            DebridServiceType.entries.forEach { type ->
                repository.debridManager.getApiKey(type)?.takeIf { it.length >= 4 }?.let(::add)
            }
            repository.tmdbClient.getConfig().apiKey.takeIf { it.length >= 4 }?.let(::add)
            BuildConfig.TMDB_DEFAULT_API_KEY.takeIf { it.length >= 4 }?.let(::add)
            acc.email?.takeIf { it.length >= 4 }?.let(::add)
        }
        val isTvHw = appContext?.let { isTvHardware(it) } ?: false
        return DiagnosticReportBuilder.build(
            DiagnosticReportInput(
                appVersionName = BuildConfig.VERSION_NAME,
                appVersionCode = BuildConfig.VERSION_CODE,
                deviceManufacturer = Build.MANUFACTURER.orEmpty(),
                deviceModel = Build.MODEL.orEmpty(),
                androidVersion = Build.VERSION.RELEASE.orEmpty(),
                androidSdkInt = Build.VERSION.SDK_INT,
                layoutClass = layoutClass.name,
                isTvHardware = isTvHw,
                themeName = if (isSafeMode) "SAFE_MODE_DEFAULT (saved: ${settings.theme.name})" else settings.theme.name,
                amoledPureBlack = if (isSafeMode) false else settings.amoledPureBlack,
                interfaceSizePercent = settings.screenScalePercent,
                safeModeActive = isSafeMode,
                addonsCount = addons.value.size,
                pluginsCount = installedPlugins.value.size,
                serversCount = mediaServers.value.size,
                profilesCount = settings.profiles.size,
                syncSignedIn = acc.isSignedIn,
                syncStateLabel = syncLabel,
                lastSyncedAtMs = sync.lastSyncAt.takeIf { it > 0L },
                roomVersion = QuernDatabase.SCHEMA_VERSION,
                crashes = crashStore.readCrashes(),
                metrics = metricsTracker.snapshot(),
                knownSecrets = knownSecrets
            )
        )
    }

    // ---- App updates (official GitHub Releases) ----
    val updateState: StateFlow<UpdateUiState> = updateManager.state

    fun checkForUpdatesManual() {
        updateManager.checkNow(settingsStore.settings.value.updateChannel)
    }

    fun dismissUpdateBanner() {
        updateManager.dismissCurrentUpdate()
    }

    fun downloadAndInstallUpdate(activityContext: android.content.Context) {
        updateManager.downloadAndInstall(activityContext)
    }

    fun allowUnknownSourcesPermission() {
        updateManager.allowUnknownSourcesPermission()
    }

    fun cancelAppUpdate() {
        updateManager.cancelUpdate()
    }

    fun retryAppUpdate() {
        updateManager.retryUpdate()
    }

    fun openUnknownSourcesSettings(activityContext: android.content.Context): Boolean =
        updateManager.openUnknownSourcesSettings(activityContext)

    fun consumePostUpdateNotes() = updateManager.consumePostUpdateNotes()

    fun loadCurrentVersionNotes() = updateManager.loadCurrentVersionNotes()

    fun clearCurrentVersionNotesState() = updateManager.clearCurrentVersionNotesState()

    fun debugSimulatePostUpdate() {
        if (com.quern.app.BuildConfig.DEBUG) updateManager.debugSimulatePostUpdate()
    }

    // ---- Account sync ----
    val syncStatus: StateFlow<SyncStatus> = syncEngine.status
    val profilesAppliedCount: StateFlow<Int> = syncEngine.profilesAppliedCount

    fun syncNow(confirmed: FreshStartOffer? = null) {
        viewModelScope.launch { syncEngine.syncNow(confirmed) }
    }

    init {
        // Addons installed or removed on another device / the website: reload the Home rows.
        viewModelScope.launch { syncEngine.addonsApplied.collect { refreshHome() } }
        // Synced TMDB / Trakt secrets changed: refresh UI state live without restarting the app.
        viewModelScope.launch {
            syncEngine.secretsApplied.collect {
                val prevTmdbConfigured = _tmdbConfig.value.isConfigured
                val resetPending = syncEngine.hasPendingAccountReset()
                val nextTmdb = if (resetPending) TmdbConfig() else repository.tmdbClient.getConfig()
                _tmdbConfig.value = nextTmdb
                _traktState.value = if (resetPending) TraktAuthState() else repository.traktClient.getState()
                if (resetPending || !quernAccount.state.value.isSignedIn) {
                    _traktDeviceCode.value = null
                }
                if (prevTmdbConfigured != nextTmdb.isConfigured) {
                    refreshHome()
                }
            }
        }
        // Switching active profile cancels/clears search state and reloads Home rows.
        viewModelScope.launch {
            settingsStore.settings
                .map { it.activeProfile.id }
                .distinctUntilChanged()
                .drop(1)
                .collect { profileId ->
                    clearWatchTogether()
                    closeDetail()
                    resumeMetaJob?.cancel()
                    resumeMetaJob = null
                    searchCoordinator.onProfileChanged(profileId)
                    onDiscoverProfileChanged()
                    refreshHome()
                }
        }
    }

    val appSettings: StateFlow<AppSettings> = combine(
        settingsStore.settings,
        syncEngine.accountResetPending
    ) { settings, resetPending ->
        if (resetPending) AppSettings() else settings
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        if (syncEngine.hasPendingAccountReset()) AppSettings() else settingsStore.settings.value
    )
    val pinMigrationState: StateFlow<PinMigrationState> = settingsStore.pinMigrationState

    // ---- Quern account (Shadow Studio server) ----
    val accountState: StateFlow<QuernAccountState> = quernAccount.state
    private val _accountBusy = MutableStateFlow(false)
    val accountBusy: StateFlow<Boolean> = _accountBusy.asStateFlow()
    private val _accountMessage = MutableStateFlow<AccountUiMessage?>(null)
    val accountMessage: StateFlow<AccountUiMessage?> = _accountMessage.asStateFlow()

    private fun runAccountAction(onSuccess: AccountUiMessage, action: suspend () -> Result<Unit>) {
        if (_accountBusy.value) return
        viewModelScope.launch {
            _accountBusy.value = true
            _accountMessage.value = null
            try {
                _accountMessage.value = action().fold(
                    onSuccess = { onSuccess },
                    onFailure = { AccountUiMessage.Failed((it as? AccountException)?.reason ?: AccountError.SERVER) }
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                _accountMessage.value = AccountUiMessage.Failed(AccountError.SERVER)
            } finally {
                _accountBusy.value = false
            }
        }
    }

    fun accountSignIn(email: String, password: String) =
        runAccountAction(AccountUiMessage.SignedIn) { quernAccount.signIn(email, password) }

    fun accountSignUp(email: String, password: String) =
        runAccountAction(AccountUiMessage.SignedUp) { quernAccount.signUp(email, password) }

    fun accountResendConfirmation(email: String) =
        runAccountAction(AccountUiMessage.ConfirmationResent) { quernAccount.resendConfirmation(email) }

    fun accountSignOut(discardUnsynced: Boolean) {
        if (_accountBusy.value) return
        _accountBusy.value = true
        _accountMessage.value = AccountUiMessage.SavingBeforeSignOut
        viewModelScope.launch {
            try {
                companionServer.stop()
                _accountMessage.value = syncEngine.signOut(discardUnsynced)
                if (_accountMessage.value == AccountUiMessage.SignedOut) onAccountDataCleared()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                _accountMessage.value = AccountUiMessage.Failed(AccountError.SERVER)
            } finally {
                _accountBusy.value = false
            }
        }
    }

    fun accountDelete() = runAccountAction(AccountUiMessage.Deleted) {
        companionServer.stop()
        syncEngine.deleteAccount().onSuccess { onAccountDataCleared() }
    }

    private fun onAccountDataCleared() {
        closePlayer()
        closeDetail()
        clearWatchTogether()
        searchCoordinator.resetAll()
        seriesPreferenceStore?.clearAll()
        seriesSkipStore?.clearAll()
        subtitleDelayStore?.clearAll()
        repository.clearCodecMemory()
        releaseNotifier?.clearDedupState()
        _cloudItems.value = emptyList()
        _readyTitleKeys.value = emptySet()
        val resetPending = syncEngine.hasPendingAccountReset()
        _tmdbConfig.value = if (resetPending) TmdbConfig() else repository.tmdbClient.getConfig()
        _traktState.value = if (resetPending) TraktAuthState() else repository.traktClient.getState()
        _traktDeviceCode.value = null
        _homeRows.value = emptyList()
        refreshHome()
    }

    fun retryPinMigrationIfNeeded() {
        settingsStore.retryPinMigrationIfNeeded()
    }

    private val companionServer = TvWebCompanionServer(
        backupEngine = syncEngine,
        repository = repository,
        settingsStore = settingsStore,
        cloudSyncManager = cloudSyncManager,
        quernAccount = quernAccount,
        pluginRepositoryManager = pluginRepositoryManager,
        appContext = appContext,
        diagnosticReportProvider = { buildDiagnosticReport() }
    ) {
        if (quernAccount.state.value.isSignedIn && deviceLinkState.value.isSignedIn) {
            _accountMessage.value = AccountUiMessage.SignedIn
        }
        refreshHome()
        viewModelScope.launch {
            repository.debridManager.refreshAllStatuses()
            _tmdbConfig.value = repository.tmdbClient.getConfig()
        }
    }

    val companionUrl: String
        get() = companionServer.getLocalUrl()

    val addonsCompanionUrl: String
        get() = companionServer.getLocalUrl("addons")

    val diagnosticsCompanionUrl: String
        get() = companionServer.getLocalUrl("diagnostics")

    val companionSession: StateFlow<CompanionSessionState> = companionServer.sessionState
    val deviceLinkState: StateFlow<DeviceLinkSessionState> = companionServer.deviceLinkState
    val companionApproval: StateFlow<CompanionApprovalRequest?> = companionServer.pendingApproval

    fun answerCompanionApproval(id: Long, approved: Boolean) {
        companionServer.answerApproval(id, approved)
    }

    val pluginRepositories: StateFlow<List<PluginRepository>> = pluginRepositoryManager.repositories
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val installedPlugins: StateFlow<List<InstalledPlugin>> = pluginRepositoryManager.plugins
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val pluginDisclosures = pluginRepositoryManager.awaitingConsent
    val pendingCompanionPluginUrl: StateFlow<String?> = pluginRepositoryManager.pendingCompanionUrl

    fun setPluginsMasterEnabled(enabled: Boolean) {
        updateSettings { it.copy(pluginsEnabled = enabled) }
    }

    suspend fun previewPluginRepository(url: String): Result<PendingPluginRepoPreview> =
        pluginRepositoryManager.previewRepository(url)

    suspend fun confirmInstallPluginRepository(preview: PendingPluginRepoPreview): Result<PluginRepository> =
        pluginRepositoryManager.confirmInstallRepository(preview)

    suspend fun refreshPluginRepository(repoId: String): Result<PluginRefreshOutcome> =
        pluginRepositoryManager.refreshRepository(repoId)

    fun setPluginRepositoryEnabled(repoId: String, enabled: Boolean) {
        viewModelScope.launch { pluginRepositoryManager.setRepositoryEnabled(repoId, enabled) }
    }

    fun movePluginRepository(repoId: String, delta: Int) {
        viewModelScope.launch { pluginRepositoryManager.moveRepository(repoId, delta) }
    }

    fun removePluginRepository(repoId: String) {
        viewModelScope.launch { pluginRepositoryManager.removeRepository(repoId) }
    }

    fun setInstalledPluginEnabled(repoId: String, pluginId: String, enabled: Boolean) {
        viewModelScope.launch { pluginRepositoryManager.setPluginEnabled(repoId, pluginId, enabled) }
    }

    fun moveInstalledPlugin(repoId: String, pluginId: String, delta: Int) {
        viewModelScope.launch { pluginRepositoryManager.movePlugin(repoId, pluginId, delta) }
    }

    fun clearPendingCompanionPluginUrl() {
        pluginRepositoryManager.clearPendingCompanionUrl()
    }

    val deviceLinkUrl: String
        get() = companionServer.getDeviceLinkUrl()

    @Volatile private var companionHolders = 0

    private var companionStopJob: Job? = null

    @Synchronized
    fun acquireCompanionServer() {
        companionStopJob?.cancel()
        companionStopJob = null
        companionHolders++
        if (companionHolders == 1) {
            companionServer.start(viewModelScope)
        }
    }

    /**
     * When no TV screen shows the QR any more, keep the phone page alive while a paired phone
     * is still using it, and stop the server once it has been idle for the session window.
     */
    @Synchronized
    fun releaseCompanionServer() {
        companionHolders = (companionHolders - 1).coerceAtLeast(0)
        if (companionHolders != 0) return
        companionStopJob?.cancel()
        companionStopJob = viewModelScope.launch {
            while (companionHolders == 0 && companionServer.hasActivePhone()) {
                delay(30_000L)
            }
            if (companionHolders == 0) companionServer.stop()
        }
    }

    fun refreshCompanionSession() {
        companionServer.refreshSession()
    }

    private var deviceLinkBindings = 0

    /** Starts the TV QR device-linking session (5m TTL), registers the relay row, and starts LAN fallback. */
    fun startDeviceLink(deviceName: String) {
        if (deviceLinkBindings++ > 0) return
        acquireCompanionServer()
        companionServer.startDeviceLinkSession(deviceName, viewModelScope)
    }

    /** Immediately stops relay polling, closes the device-linking endpoint, wipes the key, and releases the server. */
    fun stopDeviceLink() {
        if (deviceLinkBindings == 0 || --deviceLinkBindings > 0) return
        companionServer.stopDeviceLinkSession()
        releaseCompanionServer()
    }

    /** Rotates ephemeral key pair and session id for the TV QR (cancelling the previous relay session). */
    fun refreshDeviceLink(deviceName: String) {
        companionServer.refreshDeviceLinkSession(deviceName, viewModelScope, force = true)
    }

    /** True when this signed-in phone has both authSecret and encKey in SecureVault to approve a TV. */
    fun canApproveDeviceLink(): Boolean = quernAccount.canApproveDeviceLink()

    /** Phone side: seals credentials with v2 ECDH + HKDF-SHA256 + AES-GCM and approves via relay (or LAN fallback). */
    suspend fun approveDeviceLink(
        request: PendingDeviceLink,
        httpClient: okhttp3.OkHttpClient
    ): DeviceLinkSubmitResult {
        val bundle = quernAccount.exportLinkBundle()
            ?: return DeviceLinkSubmitResult.Failed("auth_required")
        return if (request.isRelay) {
            DeviceLinkClient.approveRelayLink(quernAccount, request, bundle)
        } else {
            DeviceLinkClient.approveLanLink(httpClient, request, bundle)
        }
    }

    /** Phone side: polls the relay row's `consumed` flag after approval until the TV picks it up. */
    suspend fun pollDeviceLinkConsumed(sessionId: String): RelayConsumedStatus =
        DeviceLinkClient.pollRelayConsumedStatus(quernAccount, sessionId)

    val addons: StateFlow<List<InstalledAddon>> = combine(
        repository.addonRepository.addons,
        syncEngine.accountResetPending
    ) { list, resetPending -> if (resetPending) emptyList() else list }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ---- Discover (Step 1: enabled addons only, lazy — never fetches until opened) ----
    private val discoverChoiceStore: DiscoverChoiceStore? by lazy {
        appContext?.let {
            DiscoverChoiceStore(
                context = it,
                json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            )
        }
    }

    private val discoverPagingController = DiscoverPagingController(
        scope = viewModelScope,
        fetcher = { entry, selection, skip ->
            repository.fetchDiscoverCatalogPage(entry, selection, skip)
        }
    )

    private val _tmdbConfig = MutableStateFlow(
        if (syncEngine.hasPendingAccountReset()) TmdbConfig() else repository.tmdbClient.getConfig()
    )
    val tmdbConfig: StateFlow<TmdbConfig> = _tmdbConfig.asStateFlow()

    val discoverCatalogsByType: StateFlow<Map<String, List<DiscoverCatalogEntry>>> =
        combine(addons, tmdbConfig) { installed, config ->
            DiscoverPolicy.buildCatalogsByType(installed, config.isConfigured)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _discoverSelection = MutableStateFlow<DiscoverSelection?>(null)
    val discoverSelection: StateFlow<DiscoverSelection?> = _discoverSelection.asStateFlow()

    val discoverPageState: StateFlow<DiscoverPageState> = discoverPagingController.state

    private var discoverHasFetched: Boolean = false
    private var discoverLastHideUnreleased: Boolean = false
    private var discoverLastLoadedSelection: DiscoverSelection? = null
    private var discoverLastLoadedSignature: String? = null

    private fun onDiscoverProfileChanged() {
        discoverPagingController.cancelAndClear()
        _discoverSelection.value = null
        discoverHasFetched = false
        discoverLastLoadedSelection = null
        discoverLastLoadedSignature = null
    }

    fun onDiscoverOpened() {
        viewModelScope.launch {
            val currentAddons = addons.value.ifEmpty {
                runSuspendCatching { repository.addonRepository.getEnabledAddons() }.getOrDefault(emptyList())
            }
            val catalogsByType = DiscoverPolicy.buildCatalogsByType(currentAddons, tmdbConfig.value.isConfigured)
            if (catalogsByType.isEmpty()) {
                _discoverSelection.value = null
                discoverPagingController.cancelAndClear()
                discoverHasFetched = false
                discoverLastLoadedSelection = null
                discoverLastLoadedSignature = null
                return@launch
            }
            val profileId = settingsStore.settings.value.activeProfile.id
            val hideUnreleased = appSettings.value.hideUnreleasedContent
            val existingSel = _discoverSelection.value

            val resolved = if (existingSel != null && existingSel.typeKey in catalogsByType) {
                DiscoverPolicy.sanitizeSelection(
                    catalogsByType = catalogsByType,
                    typeKey = existingSel.typeKey,
                    desiredAddonKey = existingSel.selectedAddonKey,
                    desiredGenre = existingSel.selectedGenre,
                    desiredLanguage = existingSel.selectedLanguage,
                    desiredYear = existingSel.selectedYear
                )
            } else {
                DiscoverPolicy.resolveInitialSelection(
                    catalogsByType = catalogsByType,
                    saved = discoverChoiceStore?.load(profileId)
                )
            } ?: return@launch

            val activeEntries = DiscoverPolicy.activeCatalogsForSelection(catalogsByType, resolved)
            val signature = DiscoverPolicy.activeCatalogsSignature(activeEntries)

            val needLoad = !discoverHasFetched ||
                discoverLastLoadedSelection != resolved ||
                discoverLastHideUnreleased != hideUnreleased ||
                discoverLastLoadedSignature != signature

            _discoverSelection.value = resolved
            if (needLoad) {
                startDiscoverLoad(catalogsByType, resolved, hideUnreleased, persistChoice = false)
            }
        }
    }

    fun selectDiscoverType(typeKey: String) {
        val catalogsByType = discoverCatalogsByType.value
        val cur = _discoverSelection.value ?: return
        if (cur.typeKey == typeKey) return
        val next = DiscoverPolicy.onTypeChanged(catalogsByType, cur, typeKey)
        applyDiscoverSelection(catalogsByType, next)
    }

    fun selectDiscoverAddon(addonKey: String?) {
        val catalogsByType = discoverCatalogsByType.value
        val cur = _discoverSelection.value ?: return
        if (cur.selectedAddonKey == addonKey) return
        val next = DiscoverPolicy.onAddonChanged(catalogsByType, cur, addonKey)
        applyDiscoverSelection(catalogsByType, next)
    }

    fun selectDiscoverGenre(genre: String?) {
        val catalogsByType = discoverCatalogsByType.value
        val cur = _discoverSelection.value ?: return
        if (cur.selectedGenre == genre) return
        val next = cur.copy(selectedGenre = genre)
        applyDiscoverSelection(catalogsByType, next)
    }

    fun selectDiscoverLanguage(language: String?) {
        val catalogsByType = discoverCatalogsByType.value
        val cur = _discoverSelection.value ?: return
        if (cur.selectedLanguage == language) return
        val next = DiscoverPolicy.onLanguageChanged(catalogsByType, cur, language)
        applyDiscoverSelection(catalogsByType, next)
    }

    fun selectDiscoverYear(year: String?) {
        val catalogsByType = discoverCatalogsByType.value
        val cur = _discoverSelection.value ?: return
        if (cur.selectedYear == year) return
        applyDiscoverSelection(catalogsByType, cur.copy(selectedYear = year))
    }

    fun loadMoreDiscover() {
        discoverPagingController.loadNextPage()
    }

    fun retryDiscover() {
        discoverPagingController.retry()
    }

    private fun applyDiscoverSelection(
        catalogsByType: Map<String, List<DiscoverCatalogEntry>>,
        next: DiscoverSelection
    ) {
        _discoverSelection.value = next
        startDiscoverLoad(
            catalogsByType = catalogsByType,
            selection = next,
            hideUnreleased = appSettings.value.hideUnreleasedContent,
            persistChoice = true
        )
    }

    private fun startDiscoverLoad(
        catalogsByType: Map<String, List<DiscoverCatalogEntry>>,
        selection: DiscoverSelection,
        hideUnreleased: Boolean,
        persistChoice: Boolean
    ) {
        val activeEntries = DiscoverPolicy.activeCatalogsForSelection(catalogsByType, selection)
        if (persistChoice) {
            val profileId = settingsStore.settings.value.activeProfile.id
            discoverChoiceStore?.save(
                profileId = profileId,
                choice = SavedDiscoverChoice(
                    typeKey = selection.typeKey,
                    addonKey = selection.selectedAddonKey,
                    genre = selection.selectedGenre,
                    language = selection.selectedLanguage,
                    year = selection.selectedYear
                )
            )
        }
        discoverHasFetched = true
        discoverLastLoadedSelection = selection
        discoverLastHideUnreleased = hideUnreleased
        discoverLastLoadedSignature = DiscoverPolicy.activeCatalogsSignature(activeEntries)
        discoverPagingController.loadChoice(activeEntries, selection, hideUnreleased)
    }

    val continueWatching: StateFlow<List<WatchProgress>> = combine(
        repository.continueWatching,
        syncEngine.accountResetPending
    ) { list, resetPending -> if (resetPending) emptyList() else list }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val watchedEpisodeIds: StateFlow<Set<String>> = combine(
        repository.watchedEpisodeIds,
        syncEngine.accountResetPending
    ) { watched, resetPending -> if (resetPending) emptySet() else watched }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val watchedMovieIds: StateFlow<Set<String>> = combine(
        repository.watchedMovieIds,
        syncEngine.accountResetPending
    ) { watched, resetPending -> if (resetPending) emptySet() else watched }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val episodeProgressMap: StateFlow<Map<String, Float>> = combine(
        repository.episodeProgressMap,
        syncEngine.accountResetPending
    ) { map, resetPending -> if (resetPending) emptyMap() else map }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    // Eagerly: search reads favorites.value while no screen is collecting this flow.
    val favorites: StateFlow<List<MediaItem>> = combine(
        repository.favorites,
        syncEngine.accountResetPending
    ) { list, resetPending -> if (resetPending) emptyList() else list }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val favoriteIds: StateFlow<Set<String>> = favorites
        .map { list ->
            buildSet {
                for (item in list) {
                    if (item.id.isNotBlank()) add(item.id)
                    item.imdbId?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val mediaServers: StateFlow<List<MediaServerConfig>> = combine(
        repository.serverManager.servers,
        syncEngine.accountResetPending
    ) { list, resetPending -> if (resetPending) emptyList() else list }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val debridStatuses: StateFlow<Map<DebridServiceType, DebridAccountStatus>> = combine(
        repository.debridManager.statuses,
        syncEngine.accountResetPending
    ) { map, resetPending -> if (resetPending) emptyMap() else map }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private var lastPinnedCollections: List<HomeCollection>? = null
    val collections = repository.collectionStore.changes
        .onEach { all ->
            val pinned = all.filter { it.pinned && it.folders.isNotEmpty() }
            val previous = lastPinnedCollections
            lastPinnedCollections = pinned
            if (previous != null && previous != pinned && !syncEngine.hasPendingAccountReset()) refreshHome()
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun editCollections(transform: (List<HomeCollection>) -> List<HomeCollection>) {
        viewModelScope.launch {
            runSuspendCatching { repository.collectionStore.update(transform) }
                .onFailure { _toastMessage.value = localizedMessage(R.string.collections_error) }
        }
    }

    fun exportCollections(): String = repository.collectionStore.encode(collections.value)

    fun importCollections(payload: String) {
        val imported = runCatching { repository.collectionStore.decode(payload) }.getOrElse {
            _toastMessage.value = localizedMessage(R.string.collections_error)
            return
        }
        editCollections { imported }
    }

    suspend fun collectionSourceOptions(by: DiscoverBy, type: MediaType, query: String): List<CollectionSourceOption> =
        repository.tmdbClient.collectionSourceOptions(by, type, query)

    suspend fun collectionCatalogOptions(): List<CollectionSourceOption> = repository.collectionCatalogOptions()

    suspend fun loadCollectionFolder(folder: CollectionFolder): List<MediaItem> =
        runSuspendCatching { repository.loadCollectionFolder(folder) }.getOrDefault(emptyList())

    private val _homeRows = MutableStateFlow<List<CatalogRow>>(emptyList())
    val homeRows: StateFlow<List<CatalogRow>> = _homeRows.asStateFlow()

    private val _readyTitleKeys = MutableStateFlow<Set<String>>(emptySet())
    val readyTitleKeys: StateFlow<Set<String>> = _readyTitleKeys.asStateFlow()

    private val releaseNotifier: ReleaseNotifier? by lazy { appContext?.let(::ReleaseNotifier) }

    fun refreshReadyTitleKeys() {
        if (isSafeMode) {
            _readyTitleKeys.value = emptySet()
            return
        }
        viewModelScope.launch {
            val worked = runSuspendCatching { repository.getWorkedTitleIds() }.getOrDefault(emptySet())
            _readyTitleKeys.value = ReleaseAlertHelper.buildReadyTitleKeys(
                cloudItems = _cloudItems.value,
                workedTitleIds = worked
            )
        }
    }

    private val _isLoadingHome = MutableStateFlow(false)
    val isLoadingHome: StateFlow<Boolean> = _isLoadingHome.asStateFlow()

    private val searchCoordinator = SearchSessionCoordinator(
        initialProfileId = settingsStore.settings.value.activeProfile.id
    )

    val personSearchTitle: StateFlow<String?> = searchCoordinator.personSearchTitle
    val searchQuery: StateFlow<String> = searchCoordinator.searchQuery
    val searchResults: StateFlow<List<MediaItem>> = searchCoordinator.searchResults
    val isSearching: StateFlow<Boolean> = searchCoordinator.isSearching
    val completedSearchQuery: StateFlow<String?> = searchCoordinator.completedQuery
    val searchError: StateFlow<Boolean> = searchCoordinator.searchError

    init {
        viewModelScope.launch {
            combine(
                addons.map { list -> list.map { "${it.manifestUrl}:${it.enabled}:${it.priority}:${it.manifest.version}" } }.distinctUntilChanged(),
                mediaServers.map { list -> list.map { "${it.id}:${it.enabled}" } }.distinctUntilChanged(),
                accountState.map { it.userId }.distinctUntilChanged()
            ) { _, _, _ -> Unit }
                .drop(1)
                .collect {
                    searchCoordinator.clearCache()
                }
        }
    }

    private val _detailState = MutableStateFlow(DetailUiState())
    val detailState: StateFlow<DetailUiState> = _detailState.asStateFlow()

    private val _activePlayback = MutableStateFlow<PlaybackRequest?>(null)
    val activePlayback: StateFlow<PlaybackRequest?> = _activePlayback.asStateFlow()

    private val _watchTogetherProfileIds = MutableStateFlow<Set<String>>(emptySet())
    val watchTogetherProfileIds: StateFlow<Set<String>> = _watchTogetherProfileIds.asStateFlow()

    fun toggleWatchTogetherProfile(profileId: String) {
        val active = activeProfileId()
        _watchTogetherProfileIds.value = HomeFeaturesPolicy.toggleCompanionProfile(
            activeProfileId = active,
            currentCompanions = _watchTogetherProfileIds.value,
            targetProfileId = profileId
        )
    }

    fun clearWatchTogether() {
        _watchTogetherProfileIds.value = emptySet()
    }

    private val _cloudItems = MutableStateFlow<List<DebridCloudItem>>(emptyList())
    val cloudItems: StateFlow<List<DebridCloudItem>> = _cloudItems.asStateFlow()

    private val _isLoadingCloud = MutableStateFlow(false)
    val isLoadingCloud: StateFlow<Boolean> = _isLoadingCloud.asStateFlow()

    private val _webDavEntries = MutableStateFlow<List<WebDavEntry>>(emptyList())
    val webDavEntries: StateFlow<List<WebDavEntry>> = _webDavEntries.asStateFlow()


    private val _traktState = MutableStateFlow(
        if (syncEngine.hasPendingAccountReset()) TraktAuthState() else repository.traktClient.getState()
    )
    val traktState: StateFlow<TraktAuthState> = _traktState.asStateFlow()

    private val _traktDeviceCode = MutableStateFlow<TraktDeviceCode?>(null)
    val traktDeviceCode: StateFlow<TraktDeviceCode?> = _traktDeviceCode.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _addonHealthMap = MutableStateFlow<Map<String, AddonHealthResult>>(emptyMap())
    val addonHealthMap: StateFlow<Map<String, AddonHealthResult>> = _addonHealthMap.asStateFlow()

    private val _checkingHealthUrls = MutableStateFlow<Set<String>>(emptySet())
    val checkingHealthUrls: StateFlow<Set<String>> = _checkingHealthUrls.asStateFlow()

    private val _isRefreshingAddons = MutableStateFlow(false)
    val isRefreshingAddons: StateFlow<Boolean> = _isRefreshingAddons.asStateFlow()

    private val _outTodayEpisodes = MutableStateFlow<List<OutTodayEpisodeEntry>>(emptyList())
    private val _recentSeriesHistoryForOverlay = MutableStateFlow<List<WatchProgress>>(emptyList())

    /**
     * Display-only Continue Watching overlay for Home: adds "New · S# E#" badges and promotes
     * followed series with episodes out today without writing `watch_progress` or touching sync.
     * Existing [continueWatching] stays untouched for all other consumers.
     */
    val homeContinueWatchingOverlay: StateFlow<ContinueWatchingOverlay> = combine(
        continueWatching,
        _outTodayEpisodes,
        _recentSeriesHistoryForOverlay,
        watchedEpisodeIds
    ) { baseHistory, episodes, recentHistory, watchedIds ->
        OutTodayPolicy.applyContinueWatchingOverlay(
            baseHistory = baseHistory,
            outTodayEpisodes = episodes,
            recentSeriesHistory = recentHistory,
            watchedEpisodeIds = watchedIds,
            todayIso = ReleaseAlertHelper.todayIsoDate()
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        ContinueWatchingOverlay(cards = emptyList(), newBadgesByCardKey = emptyMap())
    )

    private val outTodayEpisodeCache = SeriesEpisodeDiskCache(
        cacheFile = appContext?.let { File(it.filesDir, "out_today_episodes_cache.json") }
    )

    private var homeJob: Job? = null
    private var outTodayJob: Job? = null
    private var detailJob: Job? = null
    private var detailSessionCounter: Long = 0L
    private var castEnrichJob: Job? = null
    private var recommendationsJob: Job? = null
    private var streamsJob: Job? = null
    private var pluginStreamsJob: Job? = null
    private var bestSourceJob: Job? = null
    private var resumeMetaJob: Job? = null
    private var resumeSubtitlesJob: Job? = null
    private var lateSubtitlesJob: Job? = null
    private var playStreamJob: Job? = null
    private var playNextJob: Job? = null
    private var closePlayerRefreshJob: Job? = null
    private var cloudLibraryJob: Job? = null
    private var webDavBrowseJob: Job? = null

    private var lastScrobbleContentId: String? = null
    private var lastScrobbleAction: String? = null

    init {
        viewModelScope.launch {
            runSuspendCatching { repository.cleanupSuspectSourceMemory() }
        }
        viewModelScope.launch {
            settingsStore.settings.map { it.pluginsEnabled }.distinctUntilChanged().collect { enabled ->
                if (!enabled) {
                    releasePluginSandbox()
                    pluginRepositoryManager.clearPendingCompanionUrl()
                }
            }
        }
        refreshHome()
        viewModelScope.launch {
            if (!syncEngine.hasPendingAccountReset()) {
                repository.debridManager.refreshAllStatuses()
            }
        }
        viewModelScope.launch {
            if (!syncEngine.hasPendingAccountReset() && !isSafeMode) {
                refreshInstalledAddonsInternal(manual = false, formatToast = null, emptyToast = null)
            }
        }
        viewModelScope.launch {
            _activePlayback
                .map { it?.sessionId }
                .distinctUntilChanged()
                .collect { sessionId ->
                    if (sessionId != null) {
                        metricsTracker.recordPlaybackStart(sessionId)
                    }
                }
        }
    }

    override fun onCleared() {
        companionServer.stop()
        closeDetail()
        super.onCleared()
    }

    /**
     * Stops plugin work and terminates `:plugin`. Safe to call when Details leaves composition
     * because the player opened: addon loading and the best-source search keep running.
     */
    fun releasePluginSandbox() {
        pluginStreamsJob?.cancel()
        pluginStreamsJob = null
        pluginStreamRunner.releaseSandbox()
    }

    private data class PreparedNextEpisode(
        val forEpisodeId: String,
        val nextEpisode: Episode,
        val streams: List<StreamSource>,
        val subtitles: List<SubtitleTrack>,
        val playable: StreamSource,
        val failoverQueue: List<StreamSource>
    )

    private var nextEpisodePreloadJob: kotlinx.coroutines.Deferred<PreparedNextEpisode?>? = null
    private var preloadingEpisodes: Pair<String, String>? = null
    private var preparedNextEpisode: PreparedNextEpisode? = null
    private var consecutiveAutoPlayedEpisodes: Int = 0
    private val seriesSkipStore: SeriesSkipStore? by lazy { appContext?.let(::SeriesSkipStore) }
    private val seriesPreferenceStore: SeriesPreferenceStore? by lazy { appContext?.let(::SeriesPreferenceStore) }
    private val subtitleDelayStore: SubtitleDelayStore? by lazy { appContext?.let(::SubtitleDelayStore) }

    /** Keeps the timing picked in the player for this movie or episode. */
    fun saveSubtitleOffset(contentId: String, offsetMs: Long) {
        val default = settingsStore.settings.value.defaultSubtitleOffsetMs
        subtitleDelayStore?.save(activeProfileId(), contentId, offsetMs.takeIf { it != default })
    }

    private fun activeProfileId(): String =
        settingsStore.settings.value.activeProfileId.ifBlank { "default" }

    private fun seriesPreferenceFor(
        mediaType: MediaType,
        imdbId: String?,
        titleId: String?,
        contentId: String
    ): SeriesPreference? {
        val key = seriesSkipKeyFor(mediaType, imdbId, titleId, contentId) ?: return null
        return seriesPreferenceStore?.get(activeProfileId(), key)
    }

    private fun preferredAddonIdFor(item: MediaItem): String? =
        rememberedSourceFor(item)?.addonId
            ?: seriesPreferenceFor(item.type, item.imdbId, item.id, item.id)?.preferredAddonId

    private fun rememberedSourceFor(item: MediaItem, hasEpisodes: Boolean = false): RememberedSeriesSource? {
        val key = seriesSourceKeyFor(item.type, hasEpisodes, item.imdbId, item.id, item.id) ?: return null
        return seriesPreferenceStore?.get(activeProfileId(), key)?.rememberedSource
    }

    private fun seriesSourceKeyFor(
        mediaType: MediaType,
        hasEpisodes: Boolean,
        imdbId: String?,
        titleId: String?,
        contentId: String
    ): String? {
        if (mediaType != MediaType.SERIES && !hasEpisodes) return null
        val raw = imdbId?.takeIf { it.isNotBlank() }
            ?: titleId?.takeIf { it.isNotBlank() }
            ?: contentId
        return SeriesPlaybackPolicy.titleProgressKey(raw).takeIf { it.isNotEmpty() }
    }

    fun saveSeriesAudioPreference(language: String?, label: String?) {
        val current = _activePlayback.value ?: return
        val key = seriesSkipKeyFor(
            mediaType = current.mediaType,
            imdbId = current.imdbId,
            titleId = current.sourceMemoryTitle?.id,
            contentId = current.contentId
        ) ?: return
        val profileId = activeProfileId()
        seriesPreferenceStore?.saveAudio(profileId, key, language, label)
        _activePlayback.value = current.copy(seriesPreference = seriesPreferenceStore?.get(profileId, key))
    }

    fun saveSeriesSubtitlePreference(disabled: Boolean, language: String?, label: String?) {
        val current = _activePlayback.value ?: return
        val key = seriesSkipKeyFor(
            mediaType = current.mediaType,
            imdbId = current.imdbId,
            titleId = current.sourceMemoryTitle?.id,
            contentId = current.contentId
        ) ?: return
        val profileId = activeProfileId()
        seriesPreferenceStore?.saveSubtitle(profileId, key, disabled, language, label)
        _activePlayback.value = current.copy(seriesPreference = seriesPreferenceStore?.get(profileId, key))
    }

    private fun rememberSeriesSource(
        mediaType: MediaType,
        episodeId: String?,
        imdbId: String?,
        titleId: String?,
        contentId: String,
        stream: StreamSource
    ) {
        val key = seriesSourceKeyFor(mediaType, !episodeId.isNullOrBlank(), imdbId, titleId, contentId) ?: return
        val snapshot = SeriesSourceMatcher.snapshotFrom(stream) ?: return
        val profileId = activeProfileId()
        seriesPreferenceStore?.saveRememberedSource(profileId, key, snapshot)
        // Update live DetailUiState if this series is currently open so the next press knows immediately.
        val cur = _detailState.value
        val curItem = cur.detail?.item
        if (curItem != null) {
            val curKey = seriesSourceKeyFor(
                curItem.type,
                cur.detail.isEpisodic,
                curItem.imdbId,
                curItem.id,
                curItem.id
            )
            if (curKey == key) {
                _detailState.value = cur.copy(hasRememberedSeriesSource = true)
            }
        }
    }

    private fun seriesSkipKeyFor(mediaType: MediaType, imdbId: String?, titleId: String?, contentId: String): String? {
        if (mediaType != MediaType.SERIES) return null
        val raw = imdbId?.takeIf { it.isNotBlank() }
            ?: titleId?.takeIf { it.isNotBlank() }
            ?: contentId
        return SeriesPlaybackPolicy.titleProgressKey(raw).takeIf { it.isNotEmpty() }
    }

    fun updateEpisodeIntroTimings(sessionId: Long, timings: SeriesSkipTimings) {
        val current = _activePlayback.value ?: return
        if (current.sessionId != sessionId || current.mediaType != MediaType.SERIES) return
        val episodeId = current.episodeId?.takeIf { it.isNotBlank() } ?: return
        seriesSkipStore?.saveEpisodeIntro(episodeId, timings)
        val seriesKey = seriesSkipKeyFor(
            mediaType = current.mediaType,
            imdbId = current.imdbId,
            titleId = current.sourceMemoryTitle?.id,
            contentId = current.contentId
        )
        if (seriesKey != null) {
            seriesSkipStore?.save(seriesKey, timings)
        }
        val clean = timings.takeUnless { it.isEmpty }
        _activePlayback.value = current.copy(
            episodeIntroTimings = clean,
            seriesIntroTimings = clean
        )
    }

    private fun cancelNextEpisodePreload() {
        nextEpisodePreloadJob?.cancel()
        nextEpisodePreloadJob = null
        preloadingEpisodes = null
        preparedNextEpisode = null
    }

    fun onPlayerUserInteraction() {
        consecutiveAutoPlayedEpisodes = SeriesPlaybackPolicy.onUserInput()
    }

    /**
     * Resolves the next episode's best source in the background once the current episode reaches
     * its outro marker (or 90% progress). Never creates a second ExoPlayer.
     */
    fun preloadNextEpisodeForCurrentPlayback() {
        if (isSafeMode) return
        val state = _detailState.value
        val detail = state.detail ?: return
        val currentEp = state.selectedEpisode ?: return
        if (!detail.isEpisodic) return
        val nextEp = findNextEpisode(detail, currentEp) ?: return
        if (preparedNextEpisode?.forEpisodeId == currentEp.id || nextEpisodePreloadJob?.isActive == true) {
            return
        }

        preloadingEpisodes = currentEp.id to nextEp.id
        nextEpisodePreloadJob = viewModelScope.async {
            prepareEpisode(detail, currentEp, nextEp).also {
                if (kotlinx.coroutines.currentCoroutineContext().isActive && preloadingEpisodes == (currentEp.id to nextEp.id)) {
                    preparedNextEpisode = it
                    // Ask for this file's subtitles now, so switching does not wait for them.
                    it?.takeIf { next -> next.playable.isDirectlyPlayable }?.let { next ->
                        matchedSubtitles(
                            buildPlaybackRequest(detail, nextEp, next.playable, next.streams, next.failoverQueue, next.subtitles, 0L)
                        )
                    }
                }
            }
        }
    }

    private val episodePluginLock = Mutex()
    private fun canUseEpisodePlugins() = settingsStore.settings.value.pluginsEnabled && !isSafeMode

    private suspend fun prepareEpisode(
        detail: MediaDetail, currentEp: Episode, nextEp: Episode,
        plugins: Deferred<List<StreamSource>>? = null
    ): PreparedNextEpisode? {
        val (ordinary, subs) = runSuspendCatching {
            repository.loadStreamsAndSubtitles(detail, nextEp.id)
        }.getOrDefault(emptyList<StreamSource>() to emptyList())
        return resolveEpisodeSources(ordinary, plugins) { sources ->
            resolveEpisode(detail, currentEp, nextEp, sources, subs)
        }
    }

    private suspend fun resolveEpisode(
        detail: MediaDetail, currentEp: Episode, nextEp: Episode,
        streams: List<StreamSource>, subs: List<SubtitleTrack>
    ): PreparedNextEpisode? {
        if (streams.isEmpty()) return null

        val ranked = runSuspendCatching {
            val remembered = rememberedSourceFor(detail.item, hasEpisodes = detail.isEpisodic)
            repository.rankPlaybackSources(
                title = detail.item,
                sources = streams,
                preferredService = preferredConnectedDebridOrigin(),
                deviceFilter = currentDeviceSourceFilter(),
                preferredAddonId = remembered?.addonId ?: preferredAddonIdFor(detail.item),
                rememberedSource = remembered
            )
        }.getOrDefault(streams)
        val suspectIds = SourceStreamGuard.findSuspectSourceIds(streams)
        val nonSuspect = ranked.filter { it.id !in suspectIds }
        val selectionPool = if (nonSuspect.isNotEmpty()) nonSuspect else ranked

        var chosenOriginal: StreamSource? = null
        var playable: StreamSource? = null
        val failedIds = HashSet<String>()
        for (cand in selectionPool.take(3)) {
            val resolved = if (cand.isDirectlyPlayable) {
                cand
            } else {
                runSuspendCatching { repository.debridManager.resolveStream(cand) }.getOrNull()
            }
            if (resolved != null && resolved.isDirectlyPlayable) {
                chosenOriginal = cand
                playable = resolved
                break
            } else {
                failedIds += cand.id
                if (!cand.addonId.isNullOrBlank()) {
                    runSuspendCatching { repository.recordPlaybackSourceResult(detail.item, cand, false) }
                }
            }
        }
        if (playable == null || chosenOriginal == null) return null

        val failoverQueue = PlayStartPolicy.alternatives(ranked, chosenOriginal.id, playable.url, failedIds)
        return PreparedNextEpisode(
            forEpisodeId = currentEp.id,
            nextEpisode = nextEp,
            // Stable, so without a source order the list stays as it arrived.
            streams = currentDeviceSourceFilter().sourceOrder.let { order ->
                streams.sortedBy { SourceOrder.rank(it, order) }
            },
            subtitles = (subs + streams.flatMap { it.subtitles }).distinctBy { it.url },
            playable = playable,
            failoverQueue = failoverQueue
        )
    }

    /**
     * The user left Details (Back). Cancels metadata/stream loading too, so a late detail load
     * can never start a new plugin run after Details closed.
     */
    fun closeDetail() {
        Trace.beginSection("Quern.closeDetail")
        try {
            cancelBestSourceSearch()
            cancelNextEpisodePreload()
            detailJob?.cancel()
            detailJob = null
            castEnrichJob?.cancel()
            castEnrichJob = null
            recommendationsJob?.cancel()
            recommendationsJob = null
            streamsJob?.cancel()
            streamsJob = null
            playStreamJob?.cancel()
            playStreamJob = null
            releasePluginSandbox()
        } finally {
            Trace.endSection()
        }
    }

    private fun localizedMessage(id: Int, vararg args: Any): String {
        val context = checkNotNull(appContext)
        val locale = Locale.forLanguageTag(settingsStore.settings.value.effectiveLanguage.code)
        val configuration = Configuration(context.resources.configuration).apply { setLocale(locale) }
        return context.createConfigurationContext(configuration).resources.getString(id, *args)
    }

    fun showLocalizedToast(id: Int, vararg args: Any) {
        showToast(localizedMessage(id, *args))
    }

    fun showToast(msg: String) {
        _toastMessage.value = msg
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun clearProfileWatchHistory(profileId: String) {
        viewModelScope.launch {
            runSuspendCatching { repository.clearProfileWatchHistory(profileId) }
                .onFailure { appContext?.getString(com.quern.app.R.string.settings_clear_profile_history_failed)?.let(::showToast) }
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val prev = settingsStore.settings.value
        val beforeProfiles = prev.profiles.map { it.id }.toSet()
        val beforeRowOrder = prev.homeRowOrder
        settingsStore.update(transform)
        val next = settingsStore.settings.value
        searchCoordinator.onProfileChanged(next.activeProfile.id)
        val afterProfiles = next.profiles.map { it.id }.toSet()
        // A deleted profile takes its own watch history and favorites with it.
        val removed = beforeProfiles - afterProfiles
        if (removed.isNotEmpty()) {
            viewModelScope.launch {
                removed.forEach { pid ->
                    seriesPreferenceStore?.clearProfile(pid)
                    subtitleDelayStore?.clearProfile(pid)
                    runSuspendCatching { repository.deleteProfileData(pid) }
                }
            }
        }
        if (beforeRowOrder != next.homeRowOrder) {
            refreshHome()
        }
        if (!prev.releaseAlertsEnabled && next.releaseAlertsEnabled) {
            notifyReleasedTodayIfEligible(alertsEnabled = next.releaseAlertsEnabled)
        }
    }

    fun notifyReleasedTodayIfEligible(
        alertsEnabled: Boolean = settingsStore.settings.value.releaseAlertsEnabled,
        todayIso: String = ReleaseAlertHelper.todayIsoDate()
    ) {
        if (!alertsEnabled || isSafeMode) return
        val cachedItems = _homeRows.value
            .firstOrNull { it.id == ReleaseAlertHelper.RELEASED_TODAY_ROW_ID }
            ?.items
            .orEmpty()
        val eligibleToday = ReleaseAlertHelper.filterEligibleForToday(cachedItems, todayIso)
        val activeEpisodes = _outTodayEpisodes.value.filter {
            OutTodayPolicy.isBadgeActive(it, watchedEpisodeIds.value, todayIso)
        }
        if (eligibleToday.isNotEmpty() || activeEpisodes.isNotEmpty()) {
            releaseNotifier?.notifyIfNeeded(
                alertsEnabled = true,
                items = eligibleToday,
                todayIso = todayIso,
                outTodayEpisodes = activeEpisodes
            )
        }
    }

    fun applyDevicePreset(preset: QuernDevicePreset) {
        settingsStore.applyPreset(preset)
    }

    suspend fun exportPortableCode(): String = runSuspendCatching {
        cloudSyncManager.exportSyncCode()
    }.getOrElse {
        _toastMessage.value = localizedMessage(R.string.toast_invalid_settings)
        ""
    }

    fun importPortableCode(code: String) {
        viewModelScope.launch {
            cloudSyncManager.importSyncCode(code)
                .onSuccess {
                    _toastMessage.value = it
                    refreshHome()
                }
                .onFailure {
                    _toastMessage.value = localizedMessage(R.string.toast_invalid_settings)
                }
        }
    }

    fun exportSettingsCode(): String = settingsStore.exportNonSecretSettingsCode()

    fun exportSettingsJson(): String = settingsStore.exportNonSecretSettingsPrettyJson()

    fun importSettingsCode(rawCode: String) {
        settingsStore.importNonSecretSettingsCode(rawCode)
            .onSuccess {
                _toastMessage.value = it
                refreshHome()
            }
            .onFailure {
                _toastMessage.value = it.message ?: localizedMessage(R.string.toast_invalid_settings)
            }
    }

    suspend fun resolveHeroMeta(item: MediaItem): MediaItem =
        repository.resolveHeroMeta(item)

    private fun refreshFollowedOutTodayEpisodes(
        releasedTodayTitles: List<MediaItem>
    ) {
        outTodayJob?.cancel()
        if (isSafeMode) return
        outTodayJob = viewModelScope.launch(Dispatchers.IO) {
            // Wait until Home has settled after initial batches (never in first-paint path).
            delay(1_500L)
            // The repository flows are read directly below, so repeat the guard the StateFlows have.
            if (syncEngine.accountResetPending.value) return@launch
            val nowMs = System.currentTimeMillis()
            val todayIso = ReleaseAlertHelper.todayIsoDate(nowMs)

            val recentHistory = runSuspendCatching {
                repository.getRecentSeriesWatchHistory(nowMs = nowMs)
            }.getOrDefault(emptyList())
            _recentSeriesHistoryForOverlay.value = recentHistory
            // Read the database, not the StateFlows: those stay empty until a screen collects
            // them, and nothing collects favorites until Library or a card menu is opened.
            val continueWatchingNow = runSuspendCatching { repository.continueWatching.first() }
                .getOrDefault(emptyList())
            // A favorite that was never started can only raise a release notification (it is
            // never added to Continue Watching), so it is fetched only when alerts are on.
            val alertFavorites = if (appSettings.value.releaseAlertsEnabled) {
                runSuspendCatching { repository.favorites.first() }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            val followed = OutTodayPolicy.collectFollowedSeries(
                continueWatching = continueWatchingNow,
                favorites = alertFavorites,
                recentHistory = recentHistory,
                nowMs = nowMs
            )
            if (followed.isEmpty()) {
                _outTodayEpisodes.value = emptyList()
                return@launch
            }

            val cwByKey = SeriesPlaybackPolicy.latestContinueWatchingCards(continueWatchingNow)
                .associateBy { OutTodayPolicy.canonicalSeriesKey(it) }
            val allProgress = continueWatchingNow + recentHistory
            val watchedIds = runSuspendCatching { repository.watchedEpisodeIds.first() }
                .getOrDefault(emptySet())
            val semaphore = Semaphore(OutTodayPolicy.MAX_CONCURRENT_REQUESTS)
            val furthestBySeriesKey = java.util.concurrent.ConcurrentHashMap<String, Pair<Int, Int>>()
            val foundEntries = try {
                coroutineScope {
                    followed.map { series ->
                        async {
                            val key = OutTodayPolicy.canonicalSeriesKey(series)
                            val episodes = outTodayEpisodeCache.getIfFresh(key) ?: semaphore.withPermit {
                                val fetched = withTimeoutOrNull(OutTodayPolicy.PER_SERIES_TIMEOUT_MS) {
                                    runSuspendCatching { repository.fetchSeriesEpisodesForOutToday(series) }
                                        .getOrNull()
                                }
                                if (fetched != null) {
                                    outTodayEpisodeCache.put(key, fetched)
                                }
                                fetched.orEmpty()
                            }
                            val furthest = OutTodayPolicy.furthestReachedEpisode(
                                seriesKey = key,
                                episodes = episodes,
                                continueWatchingCard = cwByKey[key],
                                progressRows = allProgress,
                                watchedEpisodeIds = watchedIds
                            )
                            if (furthest != null) {
                                furthestBySeriesKey[key] = furthest
                            }
                            OutTodayPolicy.findOutTodayEpisode(
                                seriesItem = series,
                                episodes = episodes,
                                watchedEpisodeIds = watchedIds,
                                todayIso = todayIso,
                                furthestReached = furthest
                            )
                        }
                    }.awaitAll().filterNotNull()
                }
            } finally {
                // One write per check, also when a newer refresh cancels this one.
                outTodayEpisodeCache.flush()
            }

            _outTodayEpisodes.value = foundEntries

            val todayOnlyEpisodes = OutTodayPolicy.filterEpisodesForTodayNotification(
                entries = foundEntries,
                todayIso = todayIso,
                watchedEpisodeIds = watchedIds,
                furthestBySeriesKey = furthestBySeriesKey
            )
            if (todayOnlyEpisodes.isNotEmpty() || releasedTodayTitles.isNotEmpty()) {
                releaseNotifier?.notifyIfNeeded(
                    alertsEnabled = appSettings.value.releaseAlertsEnabled,
                    items = releasedTodayTitles,
                    todayIso = todayIso,
                    outTodayEpisodes = todayOnlyEpisodes
                )
            }
        }
    }

    fun refreshHome() {
        homeJob?.cancel()
        outTodayJob?.cancel()
        homeJob = viewModelScope.launch {
            val myJob = coroutineContext[Job]
            if (syncEngine.hasPendingAccountReset() && !syncEngine.finishPendingAccountReset()) {
                _homeRows.value = emptyList()
                if (homeJob === myJob) _isLoadingHome.value = false
                return@launch
            }
            _isLoadingHome.value = true
            try {
                repository.loadHomeCatalogsProgressive(
                    hiddenCatalogKeys = appSettings.value.hiddenCatalogKeys,
                    homeRowOrder = appSettings.value.homeRowOrder,
                    skipBackgroundBatches = isSafeMode
                ) { rows, isComplete ->
                    val releasedToday = ReleaseAlertHelper.findReleasedToday(
                        rows = rows,
                        favorites = favorites.value
                    )
                    val withReleasedToday = if (releasedToday.isNotEmpty()) {
                        val rowTitle = localizedMessage(R.string.home_released_today_title)
                        val todayRow = CatalogRow(
                            id = ReleaseAlertHelper.RELEASED_TODAY_ROW_ID,
                            title = rowTitle,
                            origin = SourceOrigin.TMDB,
                            items = releasedToday
                        )
                        listOf(todayRow) + rows.filterNot { it.id == ReleaseAlertHelper.RELEASED_TODAY_ROW_ID }
                    } else {
                        rows
                    }
                    _homeRows.value = withReleasedToday
                    if (isComplete && !isSafeMode && releasedToday.isNotEmpty()) {
                        releaseNotifier?.notifyIfNeeded(
                            alertsEnabled = appSettings.value.releaseAlertsEnabled,
                            items = releasedToday
                        )
                    }
                    if (isComplete) {
                        refreshReadyTitleKeys()
                        if (!isSafeMode) {
                            refreshFollowedOutTodayEpisodes(releasedTodayTitles = releasedToday)
                        }
                    }
                    if (rows.isNotEmpty()) {
                        metricsTracker.recordHomeFirstRowLoaded()
                    }
                    if (rows.isNotEmpty() || isComplete) {
                        _isLoadingHome.value = false
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                if (_homeRows.value.isEmpty()) {
                    _homeRows.value = emptyList()
                }
            } finally {
                if (homeJob === myJob) {
                    _isLoadingHome.value = false
                }
            }
        }
    }

    fun openCastResults(name: String, personId: Int?) {
        searchCoordinator.openActorSearch(
            scope = viewModelScope,
            name = name,
            personId = personId,
            isResetPending = syncEngine.hasPendingAccountReset(),
            fetchPerson = { actorName, actorId ->
                repository.tmdbClient.personTitles(actorName, actorId)
            },
            fetchAddonFallback = { actorName ->
                repository.searchAddonTitles(actorName)
            }
        )
    }

    fun setSearchGridFocused(focused: Boolean) {
        searchCoordinator.setGridHasFocus(focused)
    }

    fun updateSearchQuery(query: String) {
        searchCoordinator.updateQuery(query)
        if (query.isNotBlank()) {
            triggerStreamingSearch(query = query, immediate = false, forceRefresh = false)
        }
    }

    fun performSearch() {
        val current = searchCoordinator.searchQuery.value
        if (current.isBlank()) {
            searchCoordinator.updateQuery("")
            return
        }
        triggerStreamingSearch(query = current, immediate = true, forceRefresh = false)
    }

    fun retrySearch() {
        val current = searchCoordinator.searchQuery.value
        if (current.isBlank()) return
        triggerStreamingSearch(query = current, immediate = true, forceRefresh = true)
    }

    private fun triggerStreamingSearch(
        query: String,
        immediate: Boolean,
        forceRefresh: Boolean
    ) {
        val hasServersOrTmdb = mediaServers.value.any { it.enabled } || repository.tmdbClient.getConfig().isConfigured
        searchCoordinator.performStreamingSearch(
            scope = viewModelScope,
            query = query,
            isResetPending = syncEngine.hasPendingAccountReset(),
            immediate = immediate,
            forceRefresh = forceRefresh,
            hasServersOrTmdb = hasServersOrTmdb,
            fetchServersStreaming = { q, onPartial ->
                repository.serverManager.searchAllStreaming(q, onServerItems = onPartial)
            },
            fetchTmdb = { q -> repository.tmdbClient.searchResult(q) },
            fetchAddonsStreaming = { q, onPartial ->
                repository.addonRepository.searchCatalogsStreaming(q, onCatalogItems = onPartial)
            },
            fetchLocalArabicMatches = { q ->
                (favorites.value + _homeRows.value.flatMap { it.items })
                    .filter { DiscoveryAndLanguageHelper.matchesNormalizedQuery(it.title, q) }
            }
        )
    }

    fun retryLoadDetail() {
        val currentItem = _detailState.value.detail?.item ?: return
        openDetail(currentItem, forceRefresh = true)
    }

    fun openDetail(
        item: MediaItem,
        forceRefresh: Boolean = false,
        preferredEpisodeId: String? = null
    ) {
        detailJob?.cancel()
        castEnrichJob?.cancel()
        recommendationsJob?.cancel()
        streamsJob?.cancel()
        pluginStreamsJob?.cancel()
        pluginStreamsJob = null
        bestSourceJob?.cancel()
        cancelNextEpisodePreload()
        consecutiveAutoPlayedEpisodes = 0
        val sessionId = ++detailSessionCounter
        val cachedProgress = repository.getCachedWatchProgress(item.id)
            ?: item.imdbId?.let { repository.getCachedWatchProgress(it) }
        // Reset state synchronously so the old Details title and recommendations are never
        // observed alongside a new pendingRestore, while seeding cached progress immediately
        // so Resume does not flash as Play on frame 1.
        _detailState.value = DetailUiState(
            sessionId = sessionId,
            openedAtMs = SystemClock.elapsedRealtime(),
            isLoading = true,
            detail = MediaDetail(item),
            isLoadingStreams = true,
            hasRememberedSeriesSource = rememberedSourceFor(item, hasEpisodes = item.type == MediaType.SERIES) != null,
            savedPositionMs = cachedProgress?.positionMs ?: 0L,
            savedDurationMs = cachedProgress?.durationMs ?: 0L,
            recommendationsLoaded = false,
            episodesSource = ""
        )
        detailJob = viewModelScope.launch {
            val initialProgress = runSuspendCatching { repository.getSavedWatchProgress(item.id) }.getOrNull()
            if (initialProgress != null && _detailState.value.sessionId == sessionId) {
                _detailState.value = _detailState.value.copy(
                    savedPositionMs = initialProgress.positionMs,
                    savedDurationMs = initialProgress.durationMs
                )
            }

            // For movies whose ID is already known, kick off stream loading immediately in parallel with metadata
            val canPreloadMovieStreams = item.type == MediaType.MOVIE && (
                !item.imdbId.isNullOrBlank() ||
                    item.id.startsWith("tt") ||
                    !item.sourceId.isNullOrBlank()
                )
            if (canPreloadMovieStreams) {
                streamsJob = viewModelScope.launch {
                    fetchStreamsForCurrentDetail(sessionId, MediaDetail(item), null)
                }
            }

            val historyList = continueWatching.value
            val preferredSeason = if (item.type == MediaType.SERIES) {
                val explicitSeason = preferredEpisodeId
                    ?.split(":")
                    ?.let { parts -> if (parts.size >= 3) parts[parts.size - 2].toIntOrNull() else null }
                    ?.coerceAtLeast(1)
                if (explicitSeason != null) {
                    explicitSeason
                } else {
                    val seriesPrefix = item.imdbId ?: item.id
                    val matchingHistory = historyList.firstOrNull { hp ->
                        hp.episodeId != null && (
                            hp.contentId == item.id ||
                                hp.contentId.startsWith("$seriesPrefix:") ||
                                hp.episodeId.startsWith("$seriesPrefix:")
                            )
                    }
                    matchingHistory?.episodeId
                        ?.split(":")
                        ?.let { parts -> if (parts.size >= 3) parts[parts.size - 2].toIntOrNull() else null }
                        ?.coerceAtLeast(1)
                        ?: 1
                }
            } else 1

            var firstPaintApplied = false
            suspend fun applyDetailSnapshot(detail: MediaDetail, source: String) {
                if (_detailState.value.sessionId != sessionId) return
                if (!firstPaintApplied) {
                    firstPaintApplied = true
                    val explicitEpisode = preferredEpisodeId?.let { epId ->
                        detail.episodes.firstOrNull { it.id == epId }
                    }
                    val hasEpisodes = detail.item.type == MediaType.SERIES || detail.episodes.isNotEmpty()
                    val resumedEpisode = explicitEpisode ?: if (hasEpisodes) {
                        val seriesPrefix = detail.item.imdbId ?: detail.item.id
                        val matchingHistory = historyList.firstOrNull { hp ->
                            hp.episodeId != null && (
                                hp.contentId == detail.item.id ||
                                    hp.contentId.startsWith("$seriesPrefix:") ||
                                    hp.episodeId.startsWith("$seriesPrefix:")
                                )
                        }
                        val matchedEp = matchingHistory?.episodeId?.let { epId ->
                            detail.episodes.firstOrNull { it.id == epId }
                        }
                        val isEpisodeFinished = matchingHistory != null &&
                            SourceStreamGuard.isFinishedProgress(matchingHistory.positionMs, matchingHistory.durationMs)
                        if (matchedEp != null && isEpisodeFinished) {
                            WatchedPolicy.nextUnwatchedEpisode(
                                episodes = detail.episodes,
                                watchedEpisodeIds = watchedEpisodeIds.value,
                                afterEpisode = matchedEp
                            ) ?: findNextEpisode(detail, matchedEp) ?: matchedEp
                        } else {
                            matchedEp
                        }
                    } else null

                    val selectedSeason = resumedEpisode?.seasonNumber
                        ?: preferredSeason.takeIf { it in detail.seasons }
                        ?: detail.seasons.firstOrNull()
                        ?: 1
                    val selectedEpisode = resumedEpisode ?: if (hasEpisodes) {
                        detail.episodesForSeason(selectedSeason).firstOrNull()
                    } else {
                        null
                    }
                    val contentKey = selectedEpisode?.id ?: detail.item.id
                    val saved = runSuspendCatching { repository.getSavedWatchProgress(contentKey) }.getOrNull()
                        ?: if (detail.item.imdbId != null && detail.item.imdbId != contentKey) {
                            runSuspendCatching { repository.getSavedWatchProgress(detail.item.imdbId) }.getOrNull()
                        } else null

                    val currentStreams = _detailState.value.streams
                    val currentSubs = _detailState.value.subtitles
                    _detailState.value = _detailState.value.copy(
                        isLoading = false,
                        detail = detail,
                        selectedSeason = selectedSeason,
                        selectedEpisode = selectedEpisode,
                        savedPositionMs = saved?.positionMs ?: 0L,
                        savedDurationMs = saved?.durationMs ?: 0L,
                        episodesSource = source
                    )

                    if (detail.castPhotoUrls.isEmpty() && detail.castPersonIds.isEmpty()) {
                        castEnrichJob = viewModelScope.launch {
                            val enriched = runSuspendCatching {
                                repository.enrichCastCredits(detail)
                            }.getOrNull()
                            if (enriched != null &&
                                enriched != detail &&
                                _detailState.value.sessionId == sessionId
                            ) {
                                val latest = _detailState.value.detail
                                _detailState.value = _detailState.value.copy(
                                    detail = latest?.copy(
                                        cast = enriched.cast,
                                        castPersonIds = enriched.castPersonIds,
                                        castPhotoUrls = enriched.castPhotoUrls
                                    ) ?: enriched
                                )
                            }
                        }
                    }

                    recommendationsJob = viewModelScope.launch {
                        val recs = runSuspendCatching {
                            repository.loadRecommendations(detail.item)
                        }.getOrDefault(emptyList())
                        if (_detailState.value.sessionId == sessionId) {
                            _detailState.value = _detailState.value.copy(
                                recommendations = recs,
                                recommendationsLoaded = true
                            )
                        }
                    }

                    val needStreamReload = !canPreloadMovieStreams ||
                        selectedEpisode != null ||
                        (detail.item.imdbId != null && detail.item.imdbId != item.imdbId && currentStreams.isEmpty())
                    if (needStreamReload) {
                        streamsJob?.cancel()
                        _detailState.value = _detailState.value.copy(
                            isLoadingStreams = true,
                            streams = if (selectedEpisode != null) emptyList() else currentStreams,
                            subtitles = if (selectedEpisode != null) emptyList() else currentSubs
                        )
                        streamsJob = viewModelScope.launch {
                            fetchStreamsForCurrentDetail(sessionId, detail, selectedEpisode)
                        }
                    }
                } else {
                    // Remaining seasons arrived in background: update episode list ONLY,
                    // keeping selectedSeason, selectedEpisode, and TV focus completely untouched.
                    val latest = _detailState.value.detail
                    _detailState.value = _detailState.value.copy(
                        detail = latest?.copy(
                            episodes = detail.episodes,
                            availableSeasons = detail.availableSeasons
                        ) ?: detail,
                        episodesSource = source.ifBlank { _detailState.value.episodesSource }
                    )
                }
            }

            val finalDetail = runSuspendCatching {
                repository.loadDetailProgressive(
                    item = item,
                    preferredSeason = preferredSeason,
                    forceRefresh = forceRefresh,
                    onUpdate = { partial, source -> applyDetailSnapshot(partial, source) }
                )
            }.getOrDefault(MediaDetail(item))

            if (!firstPaintApplied) {
                applyDetailSnapshot(finalDetail, "none")
            }
        }
    }

    fun selectSeason(season: Int) {
        val current = _detailState.value
        val detail = current.detail ?: return
        val sessionId = current.sessionId
        val ep = detail.episodesForSeason(season).firstOrNull()
        streamsJob?.cancel()
        pluginStreamsJob?.cancel()
        pluginStreamsJob = null
        bestSourceJob?.cancel()
        _detailState.value = current.copy(
            selectedSeason = season, selectedEpisode = ep, isLoadingStreams = true,
            streams = emptyList(), subtitles = emptyList(), bestSourceId = null, subtitlesSettled = false
        )
        streamsJob = viewModelScope.launch {
            val saved = ep?.let { runSuspendCatching { repository.getSavedWatchProgress(it.id) }.getOrNull() }
            val latest = _detailState.value
            if (!DetailSessionGuard.isSessionCurrent(latest.sessionId, sessionId)) return@launch
            val latestDetail = latest.detail ?: detail
            _detailState.value = latest.copy(
                selectedSeason = season,
                selectedEpisode = ep,
                isLoadingStreams = true,
                isFindingBestSource = false,
                streams = emptyList(),
                savedPositionMs = saved?.positionMs ?: 0L,
                savedDurationMs = saved?.durationMs ?: 0L
            )
            fetchStreamsForCurrentDetail(sessionId, latestDetail, ep)
        }
    }

    fun selectEpisode(episode: Episode) {
        val current = _detailState.value
        val detail = current.detail ?: return
        val sessionId = current.sessionId
        streamsJob?.cancel()
        pluginStreamsJob?.cancel()
        pluginStreamsJob = null
        bestSourceJob?.cancel()
        _detailState.value = current.copy(
            selectedSeason = episode.seasonNumber, selectedEpisode = episode, isLoadingStreams = true,
            streams = emptyList(), subtitles = emptyList(), bestSourceId = null, subtitlesSettled = false
        )
        streamsJob = viewModelScope.launch {
            val saved = runSuspendCatching { repository.getSavedWatchProgress(episode.id) }.getOrNull()
            val latest = _detailState.value
            if (!DetailSessionGuard.isSessionCurrent(latest.sessionId, sessionId)) return@launch
            val latestDetail = latest.detail ?: detail
            _detailState.value = latest.copy(
                selectedSeason = episode.seasonNumber,
                selectedEpisode = episode,
                isLoadingStreams = true,
                isFindingBestSource = false,
                streams = emptyList(),
                savedPositionMs = saved?.positionMs ?: 0L,
                savedDurationMs = saved?.durationMs ?: 0L
            )
            fetchStreamsForCurrentDetail(sessionId, latestDetail, episode)
        }
    }

    fun cancelBestSourceSearch() {
        bestSourceJob?.cancel()
        bestSourceJob = null
        if (_detailState.value.isFindingBestSource) {
            _detailState.value = _detailState.value.copy(isFindingBestSource = false, resolvingStreamId = null)
        }
    }

    @Volatile private var activeStreamFlush: (suspend () -> Unit)? = null

    private suspend fun fetchStreamsForCurrentDetail(sessionId: Long, detail: MediaDetail, episode: Episode?) {
        pluginStreamsJob?.cancel()
        pluginStreamsJob = null
        if (_detailState.value.sessionId == sessionId) {
            _detailState.value = _detailState.value.copy(subtitlesSettled = false)
        }

        val mergeMutex = Mutex()
        val publishMutex = Mutex()
        val publishSeq = java.util.concurrent.atomic.AtomicLong(0L)
        val rawCallbackCount = java.util.concurrent.atomic.AtomicInteger(0)
        val publishedEmissionCount = java.util.concurrent.atomic.AtomicInteger(0)
        var lastAppliedSeq = 0L
        var baseStreams: List<StreamSource> = emptyList()
        var pluginStreams: List<StreamSource> = emptyList()
        var baseSubs: List<SubtitleTrack> = emptyList()

        suspend fun publishMerged() {
            val seq = publishSeq.incrementAndGet()
            val (combined, subsSnapshot) = mergeMutex.withLock {
                (baseStreams + pluginStreams) to baseSubs
            }
            val deviceFilter = currentDeviceSourceFilter()
            val prefService = preferredConnectedDebridOrigin()
            val remembered = rememberedSourceFor(detail.item, hasEpisodes = detail.isEpisodic)
            val prefAddon = remembered?.addonId ?: preferredAddonIdFor(detail.item)
            val (ordered, topRecommended, topReason, matchedId, allSubs) = kotlinx.coroutines.withContext(Dispatchers.Default) {
                val ranking = runSuspendCatching {
                    repository.playbackRanking(
                        title = detail.item,
                        sources = combined,
                        preferredService = prefService,
                        deviceFilter = deviceFilter,
                        preferredAddonId = prefAddon,
                        rememberedSource = remembered
                    )
                }.getOrNull()
                val ranked = ranking?.sources ?: combined
                val rankedIds = ranked.mapTo(HashSet()) { it.id }
                val ord = ranked + combined.filterNot { it.id in rankedIds }
                val topRec = if (ranking != null) {
                    ranked.firstOrNull().takeIf { ranking.reason != null }
                } else {
                    val suspectIds = SourceStreamGuard.findSuspectSourceIds(ord)
                    ranked.firstOrNull { it.id !in suspectIds }
                }
                val reason = ranking?.reason
                val embeddedSubs = ord.flatMap { it.subtitles }
                val mergedSubs = (subsSnapshot + embeddedSubs).distinctBy { it.url }
                DetailMergeResult(ord, topRec, reason, ranking?.matchedSourceId, mergedSubs)
            }
            publishMutex.withLock {
                val cur = _detailState.value
                if (!DetailSessionGuard.isEpisodeTargetCurrent(cur.sessionId, sessionId, cur.selectedEpisode?.id, episode?.id)) {
                    return@withLock
                }
                if (!DetailSessionGuard.shouldApplyPublishSequence(seq, lastAppliedSeq)) {
                    return@withLock
                }
                lastAppliedSeq = seq
                val count = publishedEmissionCount.incrementAndGet()
                if (BuildConfig.DEBUG) {
                    android.util.Log.d(
                        "QuernDetailPerf",
                        "streamEmission=$count rawCallbacks=${rawCallbackCount.get()} streams=${ordered.size} session=$sessionId"
                    )
                }
                _detailState.value = cur.copy(
                    streams = ordered,
                    subtitles = allSubs,
                    bestSourceId = topRecommended?.id,
                    matchedSourceId = matchedId,
                    hasRememberedSeriesSource = remembered != null,
                    bestSourceReason = topReason,
                    deviceSourceFilter = deviceFilter,
                    statusMessage = if (ordered.isNotEmpty()) null else cur.statusMessage
                )
            }
        }

        val coalescer = DetailStreamCoalescer(
            scope = viewModelScope,
            windowMs = DetailStreamCoalescer.DEFAULT_WINDOW_MS,
            onPublish = { publishMerged() }
        )
        activeStreamFlush = { coalescer.flush() }

        // Launch plugins on their own independent Job so Play/Resume and addon isLoadingStreams
        // never wait on a hanging plugin. Safe Mode disables plugins for this session without
        // changing the saved pluginsEnabled preference.
        if (settingsStore.settings.value.pluginsEnabled && !isSafeMode) {
            pluginStreamsJob = viewModelScope.launch {
                try {
                    runSuspendCatching {
                        pluginStreamRunner.fetchStreamsProgressive(
                            detail = detail,
                            episode = episode,
                            pluginsEnabled = settingsStore.settings.value.pluginsEnabled && !isSafeMode,
                            onStreamsUpdated = { latestPluginStreams ->
                                rawCallbackCount.incrementAndGet()
                                mergeMutex.withLock { pluginStreams = latestPluginStreams }
                                coalescer.submit()
                            }
                        )
                    }
                } finally {
                    coalescer.flush()
                }
            }
        }

        try {
            coroutineScope {
                val scope = this
                runSuspendCatching {
                    repository.loadStreamsAndSubtitlesProgressive(
                        detail = detail,
                        episodeId = episode?.id,
                        onStreamsUpdated = { latestStreams ->
                            scope.launch {
                                rawCallbackCount.incrementAndGet()
                                mergeMutex.withLock { baseStreams = latestStreams }
                                coalescer.submit()
                            }
                        },
                        onSubtitlesUpdated = { latestSubs ->
                            scope.launch {
                                rawCallbackCount.incrementAndGet()
                                mergeMutex.withLock { baseSubs = latestSubs }
                                coalescer.submit()
                            }
                        },
                        onSubtitlesSettled = {
                            scope.launch {
                                coalescer.flush()
                                val cur = _detailState.value
                                if (DetailSessionGuard.isEpisodeTargetCurrent(cur.sessionId, sessionId, cur.selectedEpisode?.id, episode?.id)) {
                                    _detailState.value = cur.copy(subtitlesSettled = true)
                                }
                            }
                        }
                    )
                }
            }
            coalescer.flush()
        } catch (e: kotlinx.coroutines.CancellationException) {
            coalescer.cancel()
            throw e
        }

        val cur = _detailState.value
        if (!DetailSessionGuard.isEpisodeTargetCurrent(cur.sessionId, sessionId, cur.selectedEpisode?.id, episode?.id)) {
            return
        }
        val finalStreams = cur.streams
        if (BuildConfig.DEBUG) {
            android.util.Log.d(
                "QuernDetailPerf",
                "streamsDone session=$sessionId rawCallbacks=${rawCallbackCount.get()} publishedEmissions=${publishedEmissionCount.get()} finalStreams=${finalStreams.size}"
            )
        }
        _detailState.value = cur.copy(
            isLoadingStreams = false,
            statusMessage = if (finalStreams.isEmpty()) {
                localizedMessage(R.string.detail_no_streams_hint)
            } else {
                null
            }
        )
    }

    private fun currentDeviceSourceFilter(): DeviceSourceFilter {
        val s = settingsStore.settings.value
        return DeviceSourceFilter(
            maxResolutionCap = s.maxResolutionCap,
            hideDolbyVision = s.hideDolbyVision,
            hideRemux = s.hideRemux,
            cachedOnly = s.cachedOnlySources,
            preferredQuality = s.preferredQuality,
            sourceOrder = s.sourceOrder.orEmpty()
        )
    }

    private suspend fun playbackOrder(): SourceOrder.PlaybackOrder? {
        val order = settingsStore.settings.value.sourceOrder.orEmpty()
        if (order.isEmpty()) return null
        return kotlinx.coroutines.withContext(Dispatchers.Default) {
            // Settings may have no subscribers while a title is open.
            val servers = if (order.any { it.startsWith("server") }) {
                repository.serverManager.getAllServers()
            } else emptyList()
            SourceOrder.PlaybackOrder(order, repository.addonRepository.getEnabledAddons(), servers)
        }
    }

    private fun preferredConnectedDebridOrigin(): SourceOrigin? {
        val connected = debridStatuses.value.entries.firstOrNull { it.value.isConnected }?.key ?: return null
        return when (connected) {
            DebridServiceType.TORBOX -> SourceOrigin.TORBOX
            DebridServiceType.REAL_DEBRID -> SourceOrigin.REAL_DEBRID
            DebridServiceType.ALL_DEBRID -> SourceOrigin.ALL_DEBRID
            DebridServiceType.PREMIUMIZE -> SourceOrigin.PREMIUMIZE
        }
    }

    private fun buildPlaybackRequest(
        detail: MediaDetail,
        ep: Episode?,
        stream: StreamSource,
        availableSources: List<StreamSource>,
        failoverQueue: List<StreamSource>,
        externalSubtitles: List<SubtitleTrack>,
        startPositionMs: Long,
        pauseForStillWatching: Boolean = false
    ): PlaybackRequest {
        val contentKey = ep?.id ?: detail.item.id
        val epLabel = ep?.let { "S${it.seasonNumber} E${it.episodeNumber} • ${it.title}" }
        val nextEp = ep?.let { findNextEpisode(detail, it) }
        val nextEpLabel = nextEp?.let { "S${it.seasonNumber} E${it.episodeNumber} • ${it.title}" }
        val expectedRuntimeMinutes = ep?.runtimeMinutes?.takeIf { it > 0 }
            ?: SourceStreamGuard.parseRuntimeMinutes(detail.runtime)
            ?: SourceStreamGuard.parseRuntimeMinutes(detail.item.runtime)
        val effectiveMediaType = if (detail.isEpisodic || ep != null) MediaType.SERIES else detail.item.type
        val savedIntroTimings = ep?.id?.let { seriesSkipStore?.getEpisodeIntro(it) }
        val savedSeriesIntroTimings = seriesSkipKeyFor(
            mediaType = effectiveMediaType,
            imdbId = detail.item.imdbId,
            titleId = detail.item.id,
            contentId = contentKey
        )?.let { seriesSkipStore?.get(it) }
        val savedSeriesPref = seriesPreferenceFor(
            mediaType = effectiveMediaType,
            imdbId = detail.item.imdbId,
            titleId = detail.item.id,
            contentId = contentKey
        )
        return PlaybackRequest(
            contentId = contentKey,
            title = detail.item.title,
            subtitle = epLabel ?: detail.item.year,
            mediaType = effectiveMediaType,
            rawType = detail.item.rawType,
            imdbId = com.quern.app.data.metadata.IntroDbClient.extractImdbId(
                detail.item.imdbId,
                detail.item.id,
                ep?.id,
                contentKey
            ),
            posterUrl = detail.item.posterUrl,
            backdropUrl = detail.item.backdropUrl,
            logoUrl = repository.cachedLogoUrl(detail.item),
            episodeId = ep?.id,
            nextEpisodeTitle = nextEpLabel,
            stream = stream,
            externalSubtitles = externalSubtitles,
            startPositionMs = startPositionMs,
            sourceMemoryTitle = detail.item,
            expectedRuntimeMinutes = expectedRuntimeMinutes,
            availableSources = availableSources,
            failoverQueue = failoverQueue,
            pauseForStillWatching = pauseForStillWatching,
            episodeIntroTimings = savedIntroTimings,
            seriesIntroTimings = savedSeriesIntroTimings,
            seriesPreference = savedSeriesPref,
            savedSubtitleOffsetMs = subtitleDelayStore?.get(activeProfileId(), contentKey)
        )
    }

    fun playStream(stream: StreamSource, startOver: Boolean = false) {
        val state = _detailState.value
        val detail = state.detail ?: return
        val ep = state.selectedEpisode
        cancelNextEpisodePreload()
        consecutiveAutoPlayedEpisodes = 0

        playStreamJob?.cancel()
        playStreamJob = viewModelScope.launch {
            try {
                val playable = if (stream.isDirectlyPlayable) {
                    stream
                } else {
                    _detailState.value = _detailState.value.copy(resolvingStreamId = stream.id)
                    val resolved = repository.debridManager.resolveStream(stream)
                    _detailState.value = _detailState.value.copy(resolvingStreamId = null)
                    if (resolved == null) {
                        _toastMessage.value = localizedMessage(R.string.toast_debrid_connect)
                        return@launch
                    }
                    resolved
                }

                val remembered = rememberedSourceFor(detail.item, hasEpisodes = detail.isEpisodic)
                val ranked = repository.rankPlaybackSources(
                    title = detail.item,
                    sources = state.streams,
                    preferredService = preferredConnectedDebridOrigin(),
                    deviceFilter = currentDeviceSourceFilter(),
                    preferredAddonId = remembered?.addonId ?: preferredAddonIdFor(detail.item),
                    rememberedSource = remembered
                )
                val failoverQueue = PlayStartPolicy.alternatives(ranked, stream.id, playable.url)
                val contentKey = ep?.id ?: detail.item.id
                val startPos = if (startOver) 0L else repository.getSavedPositionMs(contentKey)

                _detailState.value = _detailState.value.copy(resolvingStreamId = stream.id)
                val request = withMatchedSubtitles(
                    buildPlaybackRequest(
                        detail = detail,
                        ep = ep,
                        stream = playable,
                        availableSources = state.streams,
                        failoverQueue = failoverQueue,
                        externalSubtitles = state.subtitles,
                        startPositionMs = startPos
                    )
                )
                _detailState.value = _detailState.value.copy(resolvingStreamId = null)
                _activePlayback.value = request
                // A source can be picked before the subtitle addons have answered.
                addLateSubtitles(state.sessionId, ep?.id)
                attachMatchedSubtitlesLate()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                _detailState.value = _detailState.value.copy(resolvingStreamId = null)
                _toastMessage.value = localizedMessage(R.string.toast_playback_failed)
            }
        }
    }

    fun playBestSource(
        startOver: Boolean = false,
        onNoPlayableSource: () -> Unit
    ) {
        bestSourceJob?.cancel()
        cancelNextEpisodePreload()
        consecutiveAutoPlayedEpisodes = 0
        val targetSession = _detailState.value.sessionId
        val targetEpisodeId = _detailState.value.selectedEpisode?.id
        bestSourceJob = viewModelScope.launch {
            _detailState.value = _detailState.value.copy(isFindingBestSource = true)
            try {
                val ordered = playbackOrder()
                // Both jobs are re-read on every check: a new stream load replaces streamsJob.
                PlayStartPolicy.await(
                    finished = {
                        val cur = _detailState.value
                        !DetailSessionGuard.isEpisodeTargetCurrent(cur.sessionId, targetSession, cur.selectedEpisode?.id, targetEpisodeId) ||
                            ((detailJob?.isActive != true || (cur.detail != null && !cur.isLoading)) &&
                                streamsJob?.isActive != true)
                    },
                    readyEarly = {
                        val cur = _detailState.value
                        val item = cur.detail?.item
                        val remembered = item?.let { rememberedSourceFor(it, hasEpisodes = cur.detail.isEpisodic) }
                        val waitAddon = remembered?.addonId ?: item?.let { preferredAddonIdFor(it) }
                        item != null && !cur.isLoading && cur.subtitlesSettled &&
                            PlayStartPolicy.canStartEarly(
                                best = cur.streams.firstOrNull { it.id == cur.bestSourceId },
                                preferredAddonId = PlayStartPolicy.pendingAddon(
                                    waitAddon,
                                    cur.streams
                                ),
                                requiredSourceKey = if (remembered != null) null else ordered?.firstForTitle(item, cur.selectedEpisode?.id)
                            )
                    },
                    atPreferredQuality = {
                        val cur = _detailState.value
                        val best = cur.streams.firstOrNull { it.id == cur.bestSourceId }
                        best != null &&
                            HonestSourceInfo.isAtPreferredQuality(best, currentDeviceSourceFilter())
                    }
                )
                activeStreamFlush?.invoke()

                var state = _detailState.value
                if (!DetailSessionGuard.isEpisodeTargetCurrent(state.sessionId, targetSession, state.selectedEpisode?.id, targetEpisodeId)) {
                    return@launch
                }
                val detail = state.detail ?: return@launch
                val remembered = rememberedSourceFor(detail.item, hasEpisodes = detail.isEpisodic)
                var ranked = kotlinx.coroutines.withContext(Dispatchers.Default) {
                    repository.rankPlaybackSources(
                        title = detail.item,
                        sources = state.streams,
                        preferredService = preferredConnectedDebridOrigin(),
                        deviceFilter = currentDeviceSourceFilter(),
                        preferredAddonId = remembered?.addonId ?: preferredAddonIdFor(detail.item),
                        rememberedSource = remembered
                    )
                }
                var suspectIds = SourceStreamGuard.findSuspectSourceIds(state.streams)
                if (ranked.none { it.id !in suspectIds } && pluginStreamsJob?.isActive == true) {
                    pluginStreamsJob?.join()
                    activeStreamFlush?.invoke()
                    state = _detailState.value
                    if (!DetailSessionGuard.isEpisodeTargetCurrent(state.sessionId, targetSession, state.selectedEpisode?.id, targetEpisodeId)) {
                        return@launch
                    }
                    ranked = kotlinx.coroutines.withContext(Dispatchers.Default) {
                        repository.rankPlaybackSources(
                            title = detail.item,
                            sources = state.streams,
                            preferredService = preferredConnectedDebridOrigin(),
                            deviceFilter = currentDeviceSourceFilter(),
                            preferredAddonId = remembered?.addonId ?: preferredAddonIdFor(detail.item),
                            rememberedSource = remembered
                        )
                    }
                    suspectIds = SourceStreamGuard.findSuspectSourceIds(state.streams)
                }
                if (ranked.isEmpty()) {
                    onNoPlayableSource()
                    return@launch
                }

                // Never auto-select a suspect placeholder stream while any non-suspect stream exists.
                val nonSuspectRanked = ranked.filter { it.id !in suspectIds }
                val selectionPool = if (nonSuspectRanked.isNotEmpty()) nonSuspectRanked else ranked

                var chosenOriginal: StreamSource? = null
                var playable: StreamSource? = null
                val failedDuringSelection = HashSet<String>()
                val candidates = selectionPool.take(3)
                for (cand in candidates) {
                    val resolved = if (cand.isDirectlyPlayable) {
                        cand
                    } else {
                        _detailState.value = _detailState.value.copy(resolvingStreamId = cand.id)
                        runSuspendCatching { repository.debridManager.resolveStream(cand) }.getOrNull()
                    }
                    if (resolved != null && resolved.isDirectlyPlayable) {
                        chosenOriginal = cand
                        playable = resolved
                        break
                    } else {
                        failedDuringSelection += cand.id
                        if (!cand.addonId.isNullOrBlank()) {
                            runSuspendCatching { repository.recordPlaybackSourceResult(detail.item, cand, false) }
                        }
                    }
                }

                val latestForLaunch = _detailState.value
                if (!DetailSessionGuard.isEpisodeTargetCurrent(latestForLaunch.sessionId, targetSession, latestForLaunch.selectedEpisode?.id, targetEpisodeId)) {
                    return@launch
                }
                if (playable == null || chosenOriginal == null) {
                    onNoPlayableSource()
                    return@launch
                }

                val failoverQueue = PlayStartPolicy.alternatives(
                    ranked, chosenOriginal.id, playable.url, failedDuringSelection
                )
                val ep = state.selectedEpisode
                val contentKey = ep?.id ?: detail.item.id
                val startPos = if (startOver) 0L else repository.getSavedPositionMs(contentKey)

                _activePlayback.value = withMatchedSubtitles(
                    buildPlaybackRequest(
                        detail = detail,
                        ep = ep,
                        stream = playable,
                        availableSources = state.streams,
                        failoverQueue = failoverQueue,
                        externalSubtitles = state.subtitles,
                        startPositionMs = startPos
                    )
                )
                attachMatchedSubtitlesLate()
                if (streamsJob?.isActive == true) addLateSources(detail, chosenOriginal, failedDuringSelection)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                onNoPlayableSource()
            } finally {
                if (bestSourceJob === coroutineContext[Job]) {
                    _detailState.value = _detailState.value.copy(
                        isFindingBestSource = false,
                        resolvingStreamId = null
                    )
                }
            }
        }
    }

    /** File-matched subtitle requests, one per title and stream link. */
    private val matchedSubtitleRequests = LinkedHashMap<String, Deferred<List<SubtitleTrack>>>()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun matchedSubtitles(request: PlaybackRequest, retryEmpty: Boolean = true): Deferred<List<SubtitleTrack>>? {
        if (settingsStore.settings.value.subtitleLanguage == SubtitleLanguage.OFF) return null
        if (!SubtitleFileMatch.isEligible(request.stream, request.contentId)) return null
        val id = request.episodeId ?: request.imdbId?.takeIf { it.isNotBlank() } ?: request.contentId
        val key = "$id|${request.stream.url}"
        matchedSubtitleRequests[key]?.let { cached ->
            // An empty answer may have been a failure, so a new playback asks again.
            if (!retryEmpty || !cached.isCompleted || cached.getCompleted().isNotEmpty()) return cached
            matchedSubtitleRequests.remove(key)
        }
        while (matchedSubtitleRequests.size >= 8) {
            matchedSubtitleRequests.remove(matchedSubtitleRequests.keys.first())
        }
        return viewModelScope.async {
            runSuspendCatching {
                // A saved link to the user's own server carries no origin, so check the address too.
                val serverUrls = repository.serverManager.servers.first().map { it.baseUrl }
                if (SubtitleFileMatch.isServedBy(request.stream.url.orEmpty(), serverUrls)) {
                    emptyList()
                } else {
                    repository.addonRepository.fetchMatchedSubtitles(
                        request.mediaType, id, request.stream, rawType = request.rawType
                    )
                }
            }.getOrDefault(emptyList())
        }.also { matchedSubtitleRequests[key] = it }
    }

    /**
     * Waits briefly so the matched subtitles are there when playback starts, because adding them
     * later re-attaches the stream. Slower answers are added by [attachMatchedSubtitlesLate].
     */
    private suspend fun withMatchedSubtitles(request: PlaybackRequest): PlaybackRequest {
        val pending = matchedSubtitles(request) ?: return request
        val matched = withTimeoutOrNull(MATCHED_SUBTITLE_WAIT_MS) { pending.await() } ?: return request
        return request.copy(externalSubtitles = MatchedSubtitlePolicy.merge(request.externalSubtitles, matched))
    }

    private fun attachMatchedSubtitlesLate() {
        val started = _activePlayback.value ?: return
        val pending = matchedSubtitles(started, retryEmpty = false) ?: return
        viewModelScope.launch {
            val matched = pending.await()
            val active = _activePlayback.value ?: return@launch
            if (active.sessionId != started.sessionId || active.stream.url != started.stream.url) return@launch
            val merged = MatchedSubtitlePolicy.merge(active.externalSubtitles, matched)
            if (MatchedSubtitlePolicy.changesFirstChoice(active.externalSubtitles, merged)) {
                _activePlayback.value = active.copy(externalSubtitles = merged)
            }
        }
    }

    /** Merges subtitles that arrive after playback started, for the same title and episode only. */
    private fun addLateSubtitles(detailSession: Long, episodeId: String?) {
        val playbackSession = _activePlayback.value?.sessionId ?: return
        lateSubtitlesJob?.cancel()
        lateSubtitlesJob = viewModelScope.launch {
            fun sameTarget(state: DetailUiState) =
                state.sessionId == detailSession && state.selectedEpisode?.id == episodeId
            val state = withTimeoutOrNull(15_000L) {
                _detailState.first { !sameTarget(it) || it.subtitlesSettled }
            } ?: return@launch
            val active = _activePlayback.value ?: return@launch
            if (!sameTarget(state) || active.sessionId != playbackSession) return@launch
            val merged = (active.externalSubtitles + state.subtitles).distinctBy { it.url }
            if (merged.size > active.externalSubtitles.size) {
                _activePlayback.value = active.copy(externalSubtitles = merged)
            }
        }
    }

    /**
     * Playback started before every addon answered: hand the rest to failover and Switch Source.
     * New failover entries are appended, so the player's position in the queue stays valid.
     */
    private fun addLateSources(detail: MediaDetail, chosen: StreamSource, failedIds: Set<String>) {
        val playbackSession = _activePlayback.value?.sessionId ?: return
        val detailSession = _detailState.value.sessionId
        val loading = streamsJob ?: return
        viewModelScope.launch {
            loading.join()
            val state = _detailState.value
            if (state.sessionId != detailSession || streamsJob !== loading) return@launch
            val ranked = runSuspendCatching {
                val remembered = rememberedSourceFor(detail.item, hasEpisodes = detail.isEpisodic)
                repository.rankPlaybackSources(
                    title = detail.item,
                    sources = state.streams,
                    preferredService = preferredConnectedDebridOrigin(),
                    deviceFilter = currentDeviceSourceFilter(),
                    preferredAddonId = remembered?.addonId ?: preferredAddonIdFor(detail.item),
                    rememberedSource = remembered
                )
            }.getOrDefault(state.streams)
            val active = _activePlayback.value?.takeIf { it.sessionId == playbackSession } ?: return@launch
            val known = active.failoverQueue.mapTo(HashSet()) { it.id }
            _activePlayback.value = active.copy(
                availableSources = state.streams,
                failoverQueue = active.failoverQueue + ranked.filter {
                    it.id != chosen.id && it.id !in failedIds && it.id !in known
                }
            )
        }
    }

    internal fun startDebugFailoverFixture(request: PlaybackRequest) {
        if (com.quern.app.BuildConfig.DEBUG) _activePlayback.value = request
    }

    fun debugPlayWithBrokenFirstSource(brokenUrl: String, onNoPlayableSource: () -> Unit) {
        if (!com.quern.app.BuildConfig.DEBUG) return
        bestSourceJob?.cancel()
        bestSourceJob = viewModelScope.launch {
            _detailState.value = _detailState.value.copy(isFindingBestSource = true)
            try {
                detailJob?.takeIf { it.isActive }?.join()
                streamsJob?.takeIf { it.isActive }?.join()
                val state = _detailState.value
                val detail = state.detail ?: return@launch
                val ranked = repository.rankPlaybackSources(
                    title = detail.item,
                    sources = state.streams,
                    preferredService = preferredConnectedDebridOrigin(),
                    deviceFilter = currentDeviceSourceFilter()
                )
                if (ranked.isEmpty()) {
                    onNoPlayableSource()
                    return@launch
                }
                val brokenLocal = StreamSource(
                    id = "debug-broken-local-${System.currentTimeMillis()}",
                    title = "[DEBUG] Broken Local URL",
                    subtitle = null,
                    url = brokenUrl,
                    providerName = "Debug",
                    origin = SourceOrigin.DIRECT,
                    addonId = null
                )
                val ep = state.selectedEpisode
                val contentKey = ep?.id ?: detail.item.id
                val savedPos = repository.getSavedPositionMs(contentKey)
                _activePlayback.value = buildPlaybackRequest(
                    detail = detail,
                    ep = ep,
                    stream = brokenLocal,
                    availableSources = state.streams,
                    failoverQueue = ranked,
                    externalSubtitles = state.subtitles,
                    startPositionMs = savedPos
                )
            } finally {
                _detailState.value = _detailState.value.copy(isFindingBestSource = false)
            }
        }
    }

    private val episodeChoices = EpisodeChoiceGate()
    private val _episodeSwitch = MutableStateFlow(EpisodeSwitchState())
    val episodeSwitch = _episodeSwitch.asStateFlow()

    fun cancelEpisodeChoice() {
        episodeChoices.advance()
        playNextJob?.cancel()
        playNextJob = null
        _episodeSwitch.value = EpisodeSwitchState()
    }

    /** False when nothing was started, so the player can keep its Next controls usable. */
    fun playEpisode(targetId: String?, reason: EpisodeReason, position: () -> Pair<Long, Long>): Boolean {
        val original = _activePlayback.value ?: return false
        val detail = _detailState.value.detail ?: return false
        val current = detail.episodes.firstOrNull { it.id == original.episodeId } ?: return false
        val target = if (targetId == null) findNextEpisode(detail, current)
            else detail.episodes.firstOrNull { it.id == targetId }
        if (target == null || !PlayerEpisodes.playable(target, WatchedPolicy.todayIso())) return false
        if (target.id == current.id) {
            cancelEpisodeChoice()
            return false
        }

        val prepared = preparedNextEpisode?.takeIf {
            it.forEpisodeId == current.id && it.nextEpisode.id == target.id && it.playable.isDirectlyPlayable
        }
        // A preload already running for this target is finished, not restarted from zero.
        val inFlight = nextEpisodePreloadJob?.takeIf { it.isActive && preloadingEpisodes == (current.id to target.id) }
        if (inFlight != null) nextEpisodePreloadJob = null
        cancelNextEpisodePreload()
        val ticket = episodeChoices.advance()
        playNextJob?.cancel()
        _episodeSwitch.value = EpisodeSwitchState(loadingId = target.id)
        fun valid() = episodeChoices.accepts(ticket, original.sessionId, _activePlayback.value?.sessionId)
        val job = viewModelScope.launch {
            val plugins = if (canUseEpisodePlugins()) async {
                episodePluginLock.withLock {
                    episodePluginStreams(
                        detail, target, ::canUseEpisodePlugins, pluginStreamRunner::fetchStreamsProgressive
                    ) {
                        if (pluginStreamsJob?.isActive != true) pluginStreamRunner.releaseSandbox()
                    }
                }
            } else null
            val ready = runSuspendCatching {
                val cached = prepared ?: inFlight?.let { job -> runSuspendCatching { job.await() }.getOrNull() }
                val source = cached?.takeUnless {
                    plugins != null && SourceStreamGuard.isSuspect(it.playable, it.streams)
                } ?: prepareEpisode(detail, current, target, plugins)
                    ?: return@runSuspendCatching null
                val start = repository.getSavedPositionMs(target.id)
                if (!valid()) return@runSuspendCatching null
                val (pos, dur) = position()
                if (dur > 0) {
                    saveProgress(_activePlayback.value ?: original, pos, dur)
                    if (valid()) onPlaybackStopped(pos, dur)
                }
                source to start
            }.getOrNull()
            if (!valid()) return@launch
            if (ready == null) {
                _episodeSwitch.value = EpisodeSwitchState(missing = target)
                if (PlayerEpisodes.closeOnFailure(reason)) {
                    closePlayer()
                    _toastMessage.value = localizedMessage(R.string.toast_next_episode_missing, target.seasonNumber, target.episodeNumber)
                }
                return@launch
            }

            val (source, start) = ready
            val settings = settingsStore.settings.value
            val transition = SeriesPlaybackPolicy.onEpisodeTransition(
                consecutiveAutoPlayedEpisodes, reason != EpisodeReason.MANUAL,
                settings.stillWatchingEnabled, settings.stillWatchingEpisodes
            )
            val request = withMatchedSubtitles(
                buildPlaybackRequest(
                    detail, target, source.playable, source.streams, source.failoverQueue,
                    source.subtitles, start, transition.shouldPauseAndPrompt
                ).copy(switchedEpisode = true)
            )
            if (!valid()) return@launch
            consecutiveAutoPlayedEpisodes = transition.nextConsecutiveAutoPlays
            streamsJob?.cancel()
            pluginStreamsJob?.cancel()
            bestSourceJob?.cancel()
            _detailState.value = _detailState.value.copy(
                isFindingBestSource = false, bestSourceReason = null, statusMessage = null,
                selectedSeason = target.seasonNumber, selectedEpisode = target,
                streams = source.streams, subtitles = source.subtitles, isLoadingStreams = false,
                savedPositionMs = start, savedDurationMs = 0, bestSourceId = source.playable.id
            )
            _episodeSwitch.value = EpisodeSwitchState()
            _activePlayback.value = request
            attachMatchedSubtitlesLate()

            val late = plugins?.await().orEmpty()
            if (late.isEmpty() || !canUseEpisodePlugins()) return@launch
            val active = _activePlayback.value ?: return@launch
            val updated = active.withEpisodePlugins(request.sessionId, target.id, late)
            if (updated === active) return@launch
            _activePlayback.value = updated
            val state = _detailState.value
            if (state.selectedEpisode?.id == target.id && state.detail?.item?.id == detail.item.id) {
                _detailState.value = state.copy(
                    streams = updated.availableSources,
                    subtitles = (state.subtitles + late.flatMap { it.subtitles }).distinctBy { it.url }
                )
            }
        }
        playNextJob = job
        job.invokeOnCompletion {
            inFlight?.cancel()
            // Never leave the loading indicator up, which would also keep Next disabled.
            if (playNextJob === job && _episodeSwitch.value.loadingId != null) {
                _episodeSwitch.value = EpisodeSwitchState()
            }
        }
        return true
    }

    suspend fun resolveStreamForPlayer(stream: StreamSource): StreamSource? =
        if (stream.isDirectlyPlayable) stream
        else runSuspendCatching { repository.debridManager.resolveStream(stream) }.getOrNull()

    fun onPlayerActiveStreamChanged(stream: StreamSource) {
        val current = _activePlayback.value ?: return
        _activePlayback.value = current.copy(stream = stream)
        attachMatchedSubtitlesLate()
    }

    fun recordPlaybackSourceResult(stream: StreamSource, succeeded: Boolean) {
        val current = _activePlayback.value
        if (succeeded) {
            repository.recordDeviceCodecResult(stream, succeeded = true)
            if (current != null) {
                rememberSeriesSource(
                    mediaType = current.mediaType,
                    episodeId = current.episodeId,
                    imdbId = current.imdbId,
                    titleId = current.sourceMemoryTitle?.id,
                    contentId = current.contentId,
                    stream = stream
                )
            }
        }
        val title = current?.sourceMemoryTitle ?: return
        if (stream.addonId.isNullOrBlank()) return
        viewModelScope.launch {
            runSuspendCatching { repository.recordPlaybackSourceResult(title, stream, succeeded) }
        }
    }

    private fun findNextEpisode(detail: MediaDetail, current: Episode): Episode? =
        SeriesPlaybackPolicy.resolveEpisodeAndNext(
            episodes = detail.episodes,
            currentEpisodeId = current.id
        ).second?.takeIf { PlayerEpisodes.playable(it, WatchedPolicy.todayIso()) }

    fun playCloudItem(item: DebridCloudItem) {
        viewModelScope.launch {
            val url = repository.debridManager.resolveCloudItemUrl(item)
            if (url.isNullOrBlank()) {
                _toastMessage.value = localizedMessage(R.string.toast_stream_link_failed, item.name)
                return@launch
            }
            val origin = when (item.service) {
                DebridServiceType.TORBOX -> SourceOrigin.TORBOX
                DebridServiceType.REAL_DEBRID -> SourceOrigin.REAL_DEBRID
                DebridServiceType.ALL_DEBRID -> SourceOrigin.ALL_DEBRID
                DebridServiceType.PREMIUMIZE -> SourceOrigin.PREMIUMIZE
            }
            _activePlayback.value = PlaybackRequest(
                contentId = "cloud:${item.service.name}:${item.id}",
                title = item.name,
                subtitle = "${item.service.displayName} Cloud",
                mediaType = MediaType.MOVIE,
                stream = StreamSource(
                    id = item.id,
                    title = item.name,
                    url = url,
                    providerName = item.service.displayName,
                    origin = origin,
                    isCached = true
                )
            )
        }
    }

    fun playWebDavEntry(server: MediaServerConfig, entry: WebDavEntry) {
        val headers = repository.serverManager.getWebDavAuthHeaders(server, entry.fullUrl)
        _activePlayback.value = PlaybackRequest(
            contentId = "dav:${server.id}:${entry.fullUrl.hashCode()}",
            title = entry.name,
            subtitle = "${server.name} • WebDAV",
            mediaType = MediaType.MOVIE,
            stream = StreamSource(
                id = entry.fullUrl,
                title = entry.name,
                url = entry.fullUrl,
                headers = headers,
                providerName = server.name,
                origin = SourceOrigin.WEBDAV,
                isCached = true
            )
        )
    }

    fun onPlaybackProgress(positionMs: Long, durationMs: Long, isPlaying: Boolean) {
        val req = _activePlayback.value ?: return
        val action = if (isPlaying) "start" else "pause"
        val shouldScrobble = durationMs > 0L && !req.imdbId.isNullOrBlank() &&
            (lastScrobbleContentId != req.contentId || lastScrobbleAction != action)
        if (shouldScrobble) {
            lastScrobbleContentId = req.contentId
            lastScrobbleAction = action
        }
        viewModelScope.launch {
            saveProgress(req, positionMs, durationMs)
            if (shouldScrobble) {
                val pct = (positionMs.toFloat() / durationMs.toFloat()) * 100f
                repository.traktClient.scrobble(action, req.imdbId, req.mediaType, pct)
            }
        }
    }

    private suspend fun saveProgress(req: PlaybackRequest, positionMs: Long, durationMs: Long) {
        val validProfileIds = settingsStore.settings.value.profiles.map { it.id }.toSet()
        val extraProfiles = HomeFeaturesPolicy.resolveWatchTogetherProfileIds(
            activeProfileId = activeProfileId(),
            companionProfileIds = _watchTogetherProfileIds.value,
            allProfileIds = validProfileIds
        ).drop(1).toSet()
        repository.saveWatchProgress(
            progress = WatchProgress(
                contentId = req.contentId,
                title = req.title,
                type = req.rawType?.let { MediaType.fromStremio(it) } ?: req.mediaType,
                posterUrl = req.posterUrl,
                backdropUrl = req.backdropUrl,
                positionMs = positionMs,
                durationMs = durationMs,
                episodeId = req.episodeId,
                episodeLabel = req.subtitle,
                lastStreamUrl = req.stream.url,
                rawType = req.rawType
            ),
            extraProfileIds = extraProfiles
        )
    }

    fun onPlaybackStopped(positionMs: Long, durationMs: Long) {
        val req = _activePlayback.value ?: return
        if (durationMs <= 0L || req.imdbId.isNullOrBlank()) return
        if (lastScrobbleContentId == req.contentId && lastScrobbleAction == "stop") return
        lastScrobbleContentId = req.contentId
        lastScrobbleAction = "stop"
        val pct = (positionMs.toFloat() / durationMs.toFloat()) * 100f
        viewModelScope.launch {
            repository.traktClient.scrobble("stop", req.imdbId, req.mediaType, pct)
        }
    }

    fun closePlayer() {
        resumeMetaJob?.cancel()
        resumeMetaJob = null
        cancelEpisodeChoice()
        cancelNextEpisodePreload()
        consecutiveAutoPlayedEpisodes = 0
        val finishedContentId = _activePlayback.value?.contentId
        lastScrobbleContentId = null
        lastScrobbleAction = null
        _activePlayback.value = null
        // Immediately refresh Resume button state on the Detail screen underneath
        val snapshot = _detailState.value
        val detail = snapshot.detail
        val expectedSessionId = snapshot.sessionId
        val expectedEpisodeId = snapshot.selectedEpisode?.id
        val targetId = expectedEpisodeId ?: detail?.item?.id ?: finishedContentId
        closePlayerRefreshJob?.cancel()
        if (targetId != null) {
            closePlayerRefreshJob = viewModelScope.launch {
                val saved = runSuspendCatching { repository.getSavedWatchProgress(targetId) }.getOrNull()
                val cur = _detailState.value
                if (saved != null &&
                    DetailSessionGuard.isEpisodeTargetCurrent(cur.sessionId, expectedSessionId, cur.selectedEpisode?.id, expectedEpisodeId)
                ) {
                    _detailState.value = cur.copy(
                        savedPositionMs = saved.positionMs,
                        savedDurationMs = saved.durationMs
                    )
                }
            }
        }
    }

    fun resumeWatchProgress(progress: WatchProgress): Boolean {
        // For a finished series episode, fall back to Details so it selects the next episode at 0.
        if (progress.isEpisodic &&
            SourceStreamGuard.isFinishedProgress(progress.positionMs, progress.durationMs)
        ) {
            return false
        }
        val streamUrl = progress.lastStreamUrl?.takeIf { it.isNotBlank() } ?: return false
        val isWebDav = progress.contentId.startsWith("dav:")
        cancelNextEpisodePreload()
        consecutiveAutoPlayedEpisodes = 0
        val webDavHeaders = if (isWebDav) {
            val serverId = progress.contentId.split(":").getOrNull(1)
            val server = mediaServers.value.firstOrNull { it.id == serverId } ?: return false
            repository.serverManager.getWebDavAuthHeaders(server, streamUrl)
        } else {
            emptyMap()
        }
        val effectiveMediaType = progress.playbackType
        val resumeImdbId = progress.contentId.substringBefore(":").takeIf { it.startsWith("tt") }
        val savedIntroTimings = progress.episodeId?.let { seriesSkipStore?.getEpisodeIntro(it) }
        val savedSeriesIntroTimings = seriesSkipKeyFor(
            mediaType = effectiveMediaType,
            imdbId = resumeImdbId,
            titleId = null,
            contentId = progress.contentId
        )?.let { seriesSkipStore?.get(it) }
        val savedSeriesPref = seriesPreferenceFor(
            mediaType = effectiveMediaType,
            imdbId = resumeImdbId,
            titleId = null,
            contentId = progress.contentId
        )
        val resumeProviderLabel = if (isWebDav) {
            "WebDAV"
        } else {
            progress.episodeLabel?.trim()?.takeIf { it.isNotEmpty() }.orEmpty()
        }
        val resumeSeriesItem = SeriesPlaybackPolicy.continueWatchingDetailItem(progress)
        val cachedResumeLogo = _homeRows.value.asSequence()
            .flatMap { it.items.asSequence() }
            .firstOrNull { item ->
                item.type == progress.type && (
                    item.id == resumeSeriesItem.id ||
                        (resumeImdbId != null && item.imdbId == resumeImdbId)
                    )
            }
            ?.logoUrl
            ?.takeIf { it.isNotBlank() }
            ?: repository.cachedLogoUrl(resumeSeriesItem)
        val request = PlaybackRequest(
            contentId = progress.contentId,
            title = progress.title,
            subtitle = progress.episodeLabel,
            mediaType = effectiveMediaType,
            rawType = progress.rawType,
            imdbId = resumeImdbId,
            posterUrl = progress.posterUrl,
            backdropUrl = progress.backdropUrl,
            logoUrl = cachedResumeLogo,
            episodeId = progress.episodeId,
            stream = StreamSource(
                id = "resume_${progress.contentId}",
                title = progress.title,
                url = streamUrl,
                headers = webDavHeaders,
                providerName = resumeProviderLabel,
                origin = if (isWebDav) SourceOrigin.WEBDAV else SourceOrigin.ADDON,
                isCached = true
            ),
            startPositionMs = SourceStreamGuard.effectiveStartPositionMs(progress.positionMs, progress.durationMs),
            episodeIntroTimings = savedIntroTimings,
            seriesIntroTimings = savedSeriesIntroTimings,
            seriesPreference = savedSeriesPref,
            savedSubtitleOffsetMs = subtitleDelayStore?.get(activeProfileId(), progress.episodeId ?: progress.contentId)
        )
        _activePlayback.value = request

        // The saved link carries no subtitles; fetch them without delaying playback.
        resumeSubtitlesJob?.cancel()
        resumeSubtitlesJob = viewModelScope.launch {
            val pending = matchedSubtitles(request)
            val subtitles = runSuspendCatching { repository.resumeSubtitles(progress) }.getOrDefault(emptyList())
            // Both lists in one update, so the stream is re-attached once.
            val matched = pending?.let { withTimeoutOrNull(MATCHED_SUBTITLE_WAIT_MS) { it.await() } }
            val active = _activePlayback.value ?: return@launch
            if (active.sessionId != request.sessionId) return@launch
            val merged = MatchedSubtitlePolicy.merge(
                (active.externalSubtitles + subtitles).distinctBy { it.url },
                matched.orEmpty()
            )
            if (merged != active.externalSubtitles) _activePlayback.value = active.copy(externalSubtitles = merged)
            if (matched == null) attachMatchedSubtitlesLate()
        }

        // For direct-resume, hydrate series metadata (and missing title logo) in the background
        // without delaying playback start.
        resumeMetaJob?.cancel()
        val targetSessionId = request.sessionId
        if (progress.isEpisodic) {
            resumeMetaJob = viewModelScope.launch {
                val detail = runSuspendCatching {
                    val id = progress.contentId
                    if (id.startsWith("srv:")) repository.serverManager.getDetail(id.split(':')[1], id)
                    else repository.loadDetail(resumeSeriesItem)
                }.getOrNull()
                    ?: return@launch
                if (detail.episodes.isEmpty()) return@launch
                val (currentEp, nextEp) = SeriesPlaybackPolicy.resolveEpisodeAndNext(
                    episodes = detail.episodes,
                    currentEpisodeId = progress.episodeId,
                    contentId = progress.contentId,
                    episodeLabel = progress.episodeLabel
                )
                val active = _activePlayback.value ?: return@launch
                if (active.sessionId != targetSessionId) return@launch

                val resolvedEpId = currentEp?.id ?: active.episodeId
                val nextEpLabel = nextEp?.takeIf { PlayerEpisodes.playable(it, WatchedPolicy.todayIso()) }?.let { "S${it.seasonNumber} E${it.episodeNumber} • ${it.title}" }
                val resolvedImdb = com.quern.app.data.metadata.IntroDbClient.extractImdbId(
                    detail.item.imdbId,
                    detail.item.id,
                    resolvedEpId,
                    active.contentId
                ) ?: active.imdbId
                val resolvedLogo = active.logoUrl
                    ?: repository.cachedLogoUrl(detail.item)
                val expectedRuntimeMinutes = currentEp?.runtimeMinutes?.takeIf { it > 0 }
                    ?: SourceStreamGuard.parseRuntimeMinutes(detail.runtime)
                    ?: SourceStreamGuard.parseRuntimeMinutes(detail.item.runtime)
                val hydratedEpIntro = active.episodeIntroTimings
                    ?: resolvedEpId?.let { seriesSkipStore?.getEpisodeIntro(it) }
                val hydratedMediaType = if (detail.isEpisodic) MediaType.SERIES else detail.item.type
                val hydratedSeriesIntro = active.seriesIntroTimings
                    ?: seriesSkipKeyFor(
                        mediaType = hydratedMediaType,
                        imdbId = resolvedImdb,
                        titleId = detail.item.id,
                        contentId = active.contentId
                    )?.let { seriesSkipStore?.get(it) }
                val hydratedSeriesPref = active.seriesPreference
                    ?: seriesPreferenceFor(
                        mediaType = hydratedMediaType,
                        imdbId = resolvedImdb,
                        titleId = detail.item.id,
                        contentId = active.contentId
                    )

                if (_activePlayback.value?.sessionId != targetSessionId) return@launch
                if (currentEp != null) {
                    // A Home resume must not inherit another title's streams or recommendations.
                    _detailState.value = DetailUiState(
                        sessionId = ++detailSessionCounter,
                        openedAtMs = SystemClock.elapsedRealtime(),
                        detail = detail,
                        selectedSeason = currentEp.seasonNumber,
                        selectedEpisode = currentEp
                    )
                }
                _activePlayback.value = active.copy(
                    imdbId = resolvedImdb,
                    logoUrl = resolvedLogo,
                    episodeId = resolvedEpId,
                    nextEpisodeTitle = nextEpLabel,
                    sourceMemoryTitle = active.sourceMemoryTitle ?: detail.item,
                    expectedRuntimeMinutes = active.expectedRuntimeMinutes ?: expectedRuntimeMinutes,
                    episodeIntroTimings = hydratedEpIntro,
                    seriesIntroTimings = hydratedSeriesIntro,
                    seriesPreference = hydratedSeriesPref
                )
                if (resolvedLogo == null) {
                    val logo = runSuspendCatching { repository.resolveHeroMeta(detail.item).logoUrl }
                        .getOrNull()?.takeIf { it.isNotBlank() } ?: return@launch
                    val latest = _activePlayback.value ?: return@launch
                    if (latest.sessionId == targetSessionId) _activePlayback.value = latest.copy(logoUrl = logo)
                }
            }
        } else if (cachedResumeLogo == null) {
            resumeMetaJob = viewModelScope.launch {
                val resolvedLogo = runSuspendCatching { repository.resolveHeroMeta(resumeSeriesItem).logoUrl }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: return@launch
                val active = _activePlayback.value ?: return@launch
                if (active.sessionId != targetSessionId) return@launch
                _activePlayback.value = active.copy(logoUrl = resolvedLogo)
            }
        }
        return true
    }

    fun toggleFavorite(item: MediaItem, currentlyFavorite: Boolean) {
        viewModelScope.launch {
            repository.toggleFavorite(item, currentlyFavorite)
        }
    }

    fun removeFromContinueWatching(progress: WatchProgress) {
        // The overlay holds a one-time history snapshot: clear it before the database row goes.
        _recentSeriesHistoryForOverlay.value =
            OutTodayPolicy.historyWithoutRemovedSeries(_recentSeriesHistoryForOverlay.value, progress)
        viewModelScope.launch {
            repository.removeFromContinueWatching(progress)
            // Again: the overlay job may have read the old rows while the delete was running.
            _recentSeriesHistoryForOverlay.value =
                OutTodayPolicy.historyWithoutRemovedSeries(_recentSeriesHistoryForOverlay.value, progress)
        }
    }

    fun markContinueWatchingWatched(
        progress: WatchProgress,
        onCompleted: (stayedInContinueWatching: Boolean) -> Unit = {}
    ) {
        viewModelScope.launch {
            val detailItem = if (progress.isEpisodic) {
                SeriesPlaybackPolicy.continueWatchingDetailItem(progress)
            } else null
            val priorSeriesHistory = if (detailItem != null) {
                repository.getSeriesWatchHistory(detailItem)
            } else emptyList()
            repository.markContinueWatchingWatched(progress)
            if (detailItem != null) {
                val detail = runCatching { repository.loadDetail(detailItem) }.getOrNull()
                if (detail != null && detail.episodes.isNotEmpty()) {
                    val markedEpId = progress.episodeId?.takeIf { it.isNotBlank() } ?: progress.contentId
                    val markedEp = detail.episodes.firstOrNull { it.id == markedEpId }
                    val updatedWatched = watchedEpisodeIds.value + markedEpId
                    val nextUp = WatchedPolicy.resolveNextUpAfterManualMark(
                        episodes = detail.episodes,
                        priorSeriesHistory = priorSeriesHistory,
                        updatedWatchedIds = updatedWatched,
                        afterEpisode = markedEp,
                        todayIso = WatchedPolicy.todayIso()
                    )
                    if (nextUp != null) {
                        repository.upsertNextUpEpisode(
                            item = detail.item,
                            episode = nextUp.targetEpisode,
                            minTimestampMs = System.currentTimeMillis() + 1L
                        )
                        onCompleted(true)
                        return@launch
                    }
                }
            }
            onCompleted(false)
        }
    }

    fun toggleMovieWatched(item: MediaItem, markWatched: Boolean) {
        viewModelScope.launch {
            if (markWatched) {
                repository.markMovieWatched(item)
            } else {
                repository.markMovieUnwatched(item)
            }
            if (_detailState.value.detail?.item?.id == item.id) {
                _detailState.value = _detailState.value.copy(
                    savedPositionMs = 0L,
                    savedDurationMs = 0L
                )
            }
        }
    }

    fun toggleEpisodeWatched(detail: MediaDetail, episode: Episode, markWatched: Boolean) {
        viewModelScope.launch {
            val today = WatchedPolicy.todayIso()
            val updatedWatched = if (markWatched) {
                val priorSeriesHistory = repository.getSeriesWatchHistory(detail.item)
                val lastTs = repository.markEpisodesWatched(detail.item, listOf(episode))
                val nextWatched = watchedEpisodeIds.value + episode.id
                val nextUp = WatchedPolicy.resolveNextUpAfterManualMark(
                    episodes = detail.episodes,
                    priorSeriesHistory = priorSeriesHistory,
                    updatedWatchedIds = nextWatched,
                    afterEpisode = episode,
                    todayIso = today
                )
                if (nextUp != null) {
                    repository.upsertNextUpEpisode(
                        item = detail.item,
                        episode = nextUp.targetEpisode,
                        minTimestampMs = lastTs + 1L
                    )
                }
                nextWatched
            } else {
                repository.markEpisodesUnwatched(listOf(episode))
                watchedEpisodeIds.value - episode.id
            }
            val currentSelected = _detailState.value.selectedEpisode
            val targetEp = WatchedPolicy.resolveTargetEpisodeAfterToggle(
                episodes = detail.episodes,
                toggledEpisode = episode,
                markedWatched = markWatched,
                updatedWatchedIds = updatedWatched,
                currentSelectedEpisode = currentSelected
            )
            if (targetEp != null && targetEp.id != currentSelected?.id) {
                selectEpisode(targetEp)
            } else if (currentSelected?.id == episode.id) {
                _detailState.value = _detailState.value.copy(
                    savedPositionMs = 0L,
                    savedDurationMs = 0L
                )
            }
        }
    }

    fun toggleSeasonWatched(detail: MediaDetail, season: Int, markWatched: Boolean) {
        viewModelScope.launch {
            val seasonEpisodes = detail.episodesForSeason(season)
            if (seasonEpisodes.isEmpty()) return@launch
            if (markWatched) {
                val today = WatchedPolicy.todayIso()
                val priorSeriesHistory = repository.getSeriesWatchHistory(detail.item)
                val targets = WatchedPolicy.releasedEpisodes(seasonEpisodes, today).ifEmpty { seasonEpisodes }
                val lastTs = repository.markEpisodesWatched(detail.item, targets)
                val updatedWatched = watchedEpisodeIds.value + targets.map { it.id }
                val nextUp = WatchedPolicy.resolveNextUpAfterManualMark(
                    episodes = detail.episodes,
                    priorSeriesHistory = priorSeriesHistory,
                    updatedWatchedIds = updatedWatched,
                    afterEpisode = targets.lastOrNull(),
                    todayIso = today
                )
                if (nextUp != null) {
                    repository.upsertNextUpEpisode(
                        item = detail.item,
                        episode = nextUp.targetEpisode,
                        minTimestampMs = lastTs + 1L
                    )
                }
                val nextEp = nextUp?.targetEpisode ?: WatchedPolicy.nextUnwatchedEpisode(
                    episodes = detail.episodes,
                    watchedEpisodeIds = updatedWatched,
                    afterEpisode = targets.lastOrNull()
                )
                val cur = _detailState.value
                if (DetailSessionGuard.isDetailItemCurrent(cur.detail?.item?.id, detail.item.id)) {
                    if (nextEp != null && nextEp.id != cur.selectedEpisode?.id) {
                        selectEpisode(nextEp)
                    } else {
                        _detailState.value = cur.copy(savedPositionMs = 0L, savedDurationMs = 0L)
                    }
                }
            } else {
                repository.markEpisodesUnwatched(seasonEpisodes)
                val cur = _detailState.value
                if (DetailSessionGuard.isDetailItemCurrent(cur.detail?.item?.id, detail.item.id)) {
                    _detailState.value = cur.copy(savedPositionMs = 0L, savedDurationMs = 0L)
                }
            }
        }
    }

    fun toggleSeriesWatched(detail: MediaDetail, markWatched: Boolean) {
        viewModelScope.launch {
            val allEpisodes = detail.episodes
            if (allEpisodes.isEmpty()) return@launch
            if (markWatched) {
                val today = WatchedPolicy.todayIso()
                val targets = WatchedPolicy.releasedEpisodes(allEpisodes, today).ifEmpty { allEpisodes }
                repository.markEpisodesWatched(detail.item, targets)
                val cur = _detailState.value
                if (DetailSessionGuard.isDetailItemCurrent(cur.detail?.item?.id, detail.item.id)) {
                    _detailState.value = cur.copy(savedPositionMs = 0L, savedDurationMs = 0L)
                }
            } else {
                repository.markEpisodesUnwatched(allEpisodes)
                val cur = _detailState.value
                if (DetailSessionGuard.isDetailItemCurrent(cur.detail?.item?.id, detail.item.id)) {
                    _detailState.value = cur.copy(savedPositionMs = 0L, savedDurationMs = 0L)
                }
            }
        }
    }

    fun normalizeAddonManifestUrl(rawUrl: String): String =
        repository.addonRepository.normalizeManifestUrl(rawUrl)

    fun installAddon(url: String, onDone: (Result<InstalledAddon>) -> Unit = {}) {
        viewModelScope.launch {
            val result = repository.addonRepository.installAddon(url)
            result.onSuccess {
                _toastMessage.value = localizedMessage(R.string.toast_addon_installed, it.manifest.name)
                refreshHome()
            }.onFailure {
                _toastMessage.value = it.message ?: localizedMessage(R.string.toast_addon_install_failed)
            }
            onDone(result)
        }
    }

    fun toggleAddonEnabled(manifestUrl: String, enabled: Boolean) {
        viewModelScope.launch {
            repository.addonRepository.setAddonEnabled(manifestUrl, enabled)
            refreshHome()
        }
    }

    fun moveAddonUp(manifestUrl: String) {
        viewModelScope.launch {
            repository.addonRepository.moveAddonUp(manifestUrl)
            refreshHome()
        }
    }

    fun moveAddonDown(manifestUrl: String) {
        viewModelScope.launch {
            repository.addonRepository.moveAddonDown(manifestUrl)
            refreshHome()
        }
    }

    fun removeAddon(manifestUrl: String) {
        viewModelScope.launch {
            val removedAddonId = addons.value.firstOrNull { it.manifestUrl == manifestUrl }?.manifest?.id
            repository.addonRepository.removeAddon(manifestUrl)
            _addonHealthMap.value = _addonHealthMap.value - manifestUrl
            if (!removedAddonId.isNullOrBlank()) {
                val remainingIds = repository.addonRepository.getAllAddonIds()
                if (removedAddonId !in remainingIds) {
                    val prefix = "${removedAddonId}_"
                    settingsStore.update { curr ->
                        val nextHidden = curr.hiddenCatalogKeys.filterNotTo(LinkedHashSet()) { it.startsWith(prefix) }
                        val nextOrder = curr.homeRowOrder.filterNot { it.startsWith(prefix) }
                        if (nextHidden.size != curr.hiddenCatalogKeys.size || nextOrder.size != curr.homeRowOrder.size) {
                            curr.copy(hiddenCatalogKeys = nextHidden, homeRowOrder = nextOrder)
                        } else {
                            curr
                        }
                    }
                }
            }
            refreshHome()
        }
    }

    fun checkAddonHealth(manifestUrl: String) {
        viewModelScope.launch {
            _checkingHealthUrls.value = _checkingHealthUrls.value + manifestUrl
            val res = repository.addonRepository.checkAddonHealth(manifestUrl)
            _addonHealthMap.value = _addonHealthMap.value + (manifestUrl to res)
            _checkingHealthUrls.value = _checkingHealthUrls.value - manifestUrl
        }
    }

    fun checkAllAddonsHealth() {
        val current = addons.value
        current.forEach { checkAddonHealth(it.manifestUrl) }
    }

    fun refreshInstalledAddons(
        formatToast: (succeeded: Int, total: Int) -> String,
        emptyToast: String
    ) {
        if (_isRefreshingAddons.value) return
        viewModelScope.launch {
            refreshInstalledAddonsInternal(
                manual = true,
                formatToast = formatToast,
                emptyToast = emptyToast
            )
        }
    }

    private suspend fun refreshInstalledAddonsInternal(
        manual: Boolean,
        formatToast: ((succeeded: Int, total: Int) -> String)?,
        emptyToast: String?
    ) {
        if (manual) _isRefreshingAddons.value = true
        try {
            val res = runSuspendCatching {
                repository.addonRepository.refreshInstalledManifests(force = manual)
            }.getOrNull() ?: return

            if (res.totalCount == 0) {
                if (manual && !emptyToast.isNullOrBlank()) {
                    _toastMessage.value = emptyToast
                }
                return
            }

            // Keep hiddenCatalogKeys and homeRowOrder valid for catalogs that still exist; prune
            // only keys whose addon was refreshed and no longer defines that catalog.
            var prunedCatalogPrefs = false
            if (res.refreshedAddonIds.isNotEmpty()) {
                settingsStore.update { curr ->
                    val filteredHidden = curr.hiddenCatalogKeys.filterTo(LinkedHashSet()) { key ->
                        key in res.allValidCatalogKeys ||
                            res.refreshedAddonIds.none { id -> key.startsWith("${id}_") }
                    }
                    val filteredOrder = curr.homeRowOrder.filter { key ->
                        key.startsWith("collection_") ||
                            key.substringBefore("#") in res.allValidCatalogKeys ||
                            res.refreshedAddonIds.none { id -> key.startsWith("${id}_") }
                    }
                    if (filteredHidden.size != curr.hiddenCatalogKeys.size ||
                        filteredOrder.size != curr.homeRowOrder.size
                    ) {
                        prunedCatalogPrefs = true
                        curr.copy(
                            hiddenCatalogKeys = filteredHidden,
                            homeRowOrder = filteredOrder
                        )
                    } else {
                        curr
                    }
                }
            }

            if (manual || res.anyChanged || prunedCatalogPrefs) {
                refreshHome()
            }
            if (manual && formatToast != null) {
                _toastMessage.value = formatToast(res.succeededCount, res.totalCount)
            }
        } finally {
            if (manual) _isRefreshingAddons.value = false
        }
    }

    fun setCatalogsVisible(catalogKeys: List<String>, visible: Boolean) {
        settingsStore.update { curr ->
            val next = if (visible) {
                curr.hiddenCatalogKeys - catalogKeys.toSet()
            } else {
                curr.hiddenCatalogKeys + catalogKeys
            }
            curr.copy(hiddenCatalogKeys = next)
        }
        refreshHome()
    }

    fun toggleCatalogVisibility(catalogKey: String) {
        settingsStore.update { curr ->
            val next = if (catalogKey in curr.hiddenCatalogKeys) {
                curr.hiddenCatalogKeys - catalogKey
            } else {
                curr.hiddenCatalogKeys + catalogKey
            }
            curr.copy(hiddenCatalogKeys = next)
        }
        refreshHome()
    }

    fun saveDebridKey(type: DebridServiceType, apiKey: String) {
        viewModelScope.launch {
            val status = kotlinx.coroutines.withContext(Dispatchers.IO) {
                repository.debridManager.saveAndValidate(type, apiKey)
            }
            _toastMessage.value = if (status.isConnected) {
                val label = status.username ?: status.plan ?: localizedMessage(R.string.toast_debrid_active_fallback)
                localizedMessage(R.string.toast_debrid_connected, type.displayName, label)
            } else if (apiKey.isBlank()) {
                localizedMessage(R.string.toast_debrid_disconnected, type.displayName)
            } else {
                status.error ?: "Invalid ${type.displayName} API key"
            }
        }
    }

    fun refreshCloudLibrary() {
        cloudLibraryJob?.cancel()
        cloudLibraryJob = viewModelScope.launch {
            val myJob = coroutineContext[Job]
            _isLoadingCloud.value = true
            try {
                _cloudItems.value = runSuspendCatching { repository.debridManager.getAllCloudItems() }.getOrDefault(emptyList())
            } finally {
                if (cloudLibraryJob === myJob) _isLoadingCloud.value = false
            }
        }
    }

    fun saveMediaServer(config: MediaServerConfig, onResult: (ServerTestResult) -> Unit) {
        viewModelScope.launch {
            val result = kotlinx.coroutines.withContext(Dispatchers.IO) {
                repository.serverManager.testAndSaveServer(config)
            }
            _toastMessage.value = result.message
            if (result.success) refreshHome()
            onResult(result)
        }
    }

    fun deleteMediaServer(id: String) {
        viewModelScope.launch {
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                repository.serverManager.deleteServer(id)
            }
            val prefix = "server_${id}_"
            settingsStore.update { curr ->
                val nextOrder = curr.homeRowOrder.filterNot { it.startsWith(prefix) }
                if (nextOrder.size != curr.homeRowOrder.size) curr.copy(homeRowOrder = nextOrder) else curr
            }
            refreshHome()
        }
    }

    fun browseWebDav(serverId: String, pathUrl: String? = null) {
        webDavBrowseJob?.cancel()
        webDavBrowseJob = viewModelScope.launch {
            _webDavEntries.value = runSuspendCatching {
                repository.serverManager.browseWebDav(serverId, pathUrl)
            }.getOrDefault(emptyList())
        }
    }

    fun saveTmdbConfig(apiKey: String, language: String) {
        viewModelScope.launch {
            if (apiKey.isBlank()) {
                val updated = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    repository.tmdbClient.saveConfig(TmdbConfig("", language))
                    repository.tmdbClient.getConfig()
                }
                _tmdbConfig.value = updated
                _toastMessage.value = localizedMessage(
                    if (updated.isUsingBuiltInKey) R.string.toast_tmdb_using_builtin
                    else R.string.toast_tmdb_disconnected
                )
                refreshHome()
                return@launch
            }
            val check = repository.tmdbClient.testConnection(apiKey)
            check.onSuccess {
                val updated = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    repository.tmdbClient.saveConfig(TmdbConfig(apiKey.trim(), language))
                    repository.tmdbClient.getConfig()
                }
                _tmdbConfig.value = updated
                _toastMessage.value = it
                refreshHome()
            }.onFailure {
                _toastMessage.value = it.message ?: localizedMessage(R.string.toast_tmdb_auth_failed)
            }
        }
    }

    fun startTraktDeviceAuth(clientId: String, clientSecret: String) {
        viewModelScope.launch {
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                repository.traktClient.saveClientCredentials(clientId, clientSecret)
            }
            val result = repository.traktClient.requestDeviceCode(clientId)
            result.onSuccess { code ->
                _traktDeviceCode.value = code
                _toastMessage.value = localizedMessage(R.string.toast_trakt_device_code, code.verificationUrl, code.userCode)
            }.onFailure {
                _toastMessage.value = it.message ?: localizedMessage(R.string.toast_trakt_auth_failed)
            }
        }
    }

    fun confirmTraktDeviceAuth(clientId: String, clientSecret: String) {
        val code = _traktDeviceCode.value ?: return
        viewModelScope.launch {
            val res = repository.traktClient.pollDeviceToken(code.deviceCode, clientId, clientSecret)
            res.onSuccess { state ->
                _traktState.value = state
                _traktDeviceCode.value = null
                val userLabel = state.username ?: localizedMessage(R.string.toast_trakt_user_fallback)
                _toastMessage.value = localizedMessage(R.string.toast_trakt_connected, userLabel)
            }.onFailure {
                _toastMessage.value = it.message ?: localizedMessage(R.string.toast_activation_pending)
            }
        }
    }

    fun disconnectTrakt() {
        viewModelScope.launch {
            val nextState = kotlinx.coroutines.withContext(Dispatchers.IO) {
                repository.traktClient.disconnect()
                repository.traktClient.getState()
            }
            _traktState.value = nextState
            _traktDeviceCode.value = null
            _toastMessage.value = localizedMessage(R.string.toast_trakt_disconnected)
        }
    }





    fun syncFromStremio(email: String, password: String) {
        viewModelScope.launch {
            _toastMessage.value = localizedMessage(R.string.toast_stremio_syncing)
            cloudSyncManager.syncFromStremio(email = email, password = password)
                .onSuccess {
                    _toastMessage.value = it
                    refreshHome()
                }
                .onFailure { _toastMessage.value = it.message ?: localizedMessage(R.string.toast_stremio_failed) }
        }
    }

    fun importJsonBackup(rawData: String) {
        viewModelScope.launch {
            _toastMessage.value = localizedMessage(R.string.toast_backup_importing)
            cloudSyncManager.importJsonBackup(rawData)
                .onSuccess {
                    _toastMessage.value = it
                    refreshHome()
                }
                .onFailure { _toastMessage.value = it.message ?: localizedMessage(R.string.toast_backup_import_failed) }
        }
    }

    class Factory(
        private val repository: QuernRepository,
        private val settingsStore: SettingsStore,
        private val cloudSyncManager: CloudSyncManager,
        private val quernAccount: QuernAccount,
        private val syncEngine: QuernSyncEngine,
        private val updateManager: AppUpdateManager,
        private val pluginRepositoryManager: PluginRepositoryManager,
        private val pluginStreamRunner: PluginStreamRunner,
        private val crashStore: CrashStore,
        private val safeModeController: SafeModeController,
        private val metricsTracker: LocalMetricsTracker,
        private val appContext: android.content.Context? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            QuernViewModel(
                repository,
                settingsStore,
                cloudSyncManager,
                quernAccount,
                syncEngine,
                updateManager,
                pluginRepositoryManager,
                pluginStreamRunner,
                crashStore,
                safeModeController,
                metricsTracker,
                appContext
            ) as T
    }
}
