package com.quern.app.ui

import android.content.Intent
import android.os.Build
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
import com.quern.app.data.DeviceSourceFilter
import com.quern.app.data.ReleaseAlertHelper
import com.quern.app.data.ReleaseNotifier
import com.quern.app.data.DiscoveryAndLanguageHelper
import com.quern.app.data.QuernRepository
import com.quern.app.data.SourceSelectionReason
import com.quern.app.data.SourceStreamGuard
import com.quern.app.data.runSuspendCatching
import com.quern.app.data.addons.AddonHealthResult
import com.quern.app.data.companion.CompanionSessionState
import com.quern.app.data.companion.DeviceLinkSessionState
import com.quern.app.data.companion.TvWebCompanionServer
import com.quern.app.data.local.PinMigrationState
import com.quern.app.data.local.SeriesPreference
import com.quern.app.data.local.SeriesPreferenceStore
import com.quern.app.data.local.SeriesSkipStore
import com.quern.app.data.local.SeriesSkipTimings
import com.quern.app.data.local.SettingsStore
import com.quern.app.data.plugins.PendingPluginRepoPreview
import com.quern.app.data.plugins.PluginRefreshOutcome
import com.quern.app.data.plugins.PluginRepositoryManager
import com.quern.app.data.plugins.PluginStreamRunner
import com.quern.app.player.SeriesPlaybackPolicy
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class DetailUiState(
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
    val bestSourceReason: SourceSelectionReason? = null,
    val deviceSourceFilter: DeviceSourceFilter = DeviceSourceFilter()
)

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

    fun syncNow() {
        viewModelScope.launch { syncEngine.syncNow() }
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
        // Switching active profile or toggling Kids Mode cancels/clears search state and reloads Home rows.
        viewModelScope.launch {
            settingsStore.settings
                .map { it.activeProfile.id to it.activeProfile.isKids }
                .distinctUntilChanged()
                .drop(1)
                .collect { (profileId, isKids) ->
                    clearWatchTogether()
                    closeDetail()
                    cancelKidsRatingResolution()
                    resumeMetaJob?.cancel()
                    resumeMetaJob = null
                    searchCoordinator.onProfileOrModeChanged(profileId, isKids)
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
        cancelKidsRatingResolution()
        clearWatchTogether()
        searchCoordinator.resetAll()
        seriesPreferenceStore?.clearAll()
        seriesSkipStore?.clearAll()
        repository.clearCodecMemory()
        repository.clearKidsRatingCache()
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

    private var companionHolders = 0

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

    private val _kidsContinueWatchingResolved = MutableStateFlow<Map<String, MediaItem>>(emptyMap())

    val continueWatching: StateFlow<List<WatchProgress>> = combine(
        repository.continueWatching,
        syncEngine.accountResetPending,
        appSettings.map { it.activeProfile.isKids }.distinctUntilChanged(),
        _kidsContinueWatchingResolved
    ) { list, resetPending, isKids, resolvedByCardKey ->
        if (resetPending) {
            emptyList()
        } else {
            DiscoveryAndLanguageHelper.filterContinueWatchingForKids(
                history = list,
                isKidsProfile = isKids,
                resolvedItemsByCardKey = resolvedByCardKey
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val watchedEpisodeIds: StateFlow<Set<String>> = combine(
        repository.watchedEpisodeIds,
        syncEngine.accountResetPending
    ) { watched, resetPending -> if (resetPending) emptySet() else watched }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val favorites: StateFlow<List<MediaItem>> = combine(
        repository.favorites,
        syncEngine.accountResetPending
    ) { list, resetPending -> if (resetPending) emptyList() else list }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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

    private val _isCheckingKidsRatings = MutableStateFlow(false)
    val isCheckingKidsRatings: StateFlow<Boolean> = _isCheckingKidsRatings.asStateFlow()

    private val searchCoordinator = SearchSessionCoordinator(
        initialProfileId = settingsStore.settings.value.activeProfile.id,
        initialIsKids = settingsStore.settings.value.activeProfile.isKids
    )

    val personSearchTitle: StateFlow<String?> = searchCoordinator.personSearchTitle
    val searchQuery: StateFlow<String> = searchCoordinator.searchQuery
    val searchResults: StateFlow<List<MediaItem>> = searchCoordinator.searchResults
    val isSearching: StateFlow<Boolean> = searchCoordinator.isSearching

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

    private val _tmdbConfig = MutableStateFlow(
        if (syncEngine.hasPendingAccountReset()) TmdbConfig() else repository.tmdbClient.getConfig()
    )
    val tmdbConfig: StateFlow<TmdbConfig> = _tmdbConfig.asStateFlow()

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

    private var homeJob: Job? = null
    private var kidsHomeRatingJob: Job? = null
    private val kidsHomeSessionBudget = java.util.concurrent.atomic.AtomicInteger(
        com.quern.app.data.metadata.TmdbClient.MAX_KIDS_HOME_SESSION_LOOKUPS
    )
    private var kidsHomeCandidateRows: List<CatalogRow> = emptyList()
    private var kidsHomeNextRowIndex: Int = 0
    private var detailJob: Job? = null
    private var streamsJob: Job? = null
    private var pluginStreamsJob: Job? = null
    private var bestSourceJob: Job? = null
    private var resumeMetaJob: Job? = null
    private var playStreamJob: Job? = null
    private var playNextJob: Job? = null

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
        viewModelScope.launch {
            combine(
                repository.continueWatching,
                appSettings.map { it.activeProfile.id to it.activeProfile.isKids }.distinctUntilChanged(),
                syncEngine.accountResetPending
            ) { history, profilePair, resetPending ->
                Triple(history, profilePair.second, resetPending)
            }.collectLatest { (history, isKids, resetPending) ->
                if (resetPending || !isKids || history.isEmpty()) {
                    _kidsContinueWatchingResolved.value = emptyMap()
                    return@collectLatest
                }
                val catalogById = buildMap<String, MediaItem> {
                    _homeRows.value.forEach { row ->
                        row.items.forEach { item ->
                            putIfAbsent(item.id, item)
                            item.imdbId?.let { putIfAbsent(it, item) }
                        }
                    }
                }
                val latestCards = SeriesPlaybackPolicy.latestContinueWatchingCards(history)
                val keyedCandidates = latestCards.map { wp ->
                    val cardKey = SeriesPlaybackPolicy.continueWatchingCardKey(wp)
                    val titleId = SeriesPlaybackPolicy.continueWatchingTitleId(wp)
                    val base = SeriesPlaybackPolicy.continueWatchingDetailItem(wp)
                    val matched = catalogById[titleId] ?: base.imdbId?.let { catalogById[it] }
                    val candidate = if (matched != null) {
                        base.copy(
                            ageRating = matched.ageRating ?: base.ageRating,
                            genres = if (matched.genres.isNotEmpty()) matched.genres else base.genres,
                            tmdbId = matched.tmdbId ?: base.tmdbId,
                            imdbId = matched.imdbId ?: base.imdbId
                        )
                    } else {
                        base
                    }
                    cardKey to candidate
                }

                // Step 1: Apply persisted Kids rating cache immediately (0 network calls).
                val cachedList = repository.tmdbClient.enrichMissingAgeRatingsForKids(
                    items = keyedCandidates.map { it.second },
                    maxLookups = 0,
                    allowNetwork = false
                )
                if (!isActive || !appSettings.value.activeProfile.isKids) return@collectLatest
                val cachedMap = LinkedHashMap<String, MediaItem>(keyedCandidates.size)
                keyedCandidates.forEachIndexed { idx, (cardKey, _) ->
                    cachedMap[cardKey] = cachedList[idx]
                }
                _kidsContinueWatchingResolved.value = cachedMap

                // Step 2: Resolve any remaining uncached items via TMDB when online & configured.
                if (isSafeMode || !repository.tmdbClient.getConfig().isConfigured) return@collectLatest
                val unresolvedPairs = keyedCandidates.mapIndexedNotNull { idx, (cardKey, _) ->
                    val item = cachedList[idx]
                    if (item.ageRating.isNullOrBlank()) {
                        cardKey to item
                    } else {
                        null
                    }
                }
                if (unresolvedPairs.isEmpty()) return@collectLatest

                val networkList = repository.tmdbClient.enrichMissingAgeRatingsForKids(
                    items = unresolvedPairs.map { it.second },
                    maxLookups = com.quern.app.data.metadata.TmdbClient.MAX_KIDS_CONTINUE_WATCHING_LOOKUPS,
                    allowNetwork = true
                )
                if (!isActive || !appSettings.value.activeProfile.isKids) return@collectLatest
                val mergedMap = LinkedHashMap(cachedMap)
                unresolvedPairs.forEachIndexed { idx, (cardKey, _) ->
                    mergedMap[cardKey] = networkList[idx]
                }
                _kidsContinueWatchingResolved.value = mergedMap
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

    private var nextEpisodePreloadJob: Job? = null
    private var preparedNextEpisode: PreparedNextEpisode? = null
    private var consecutiveAutoPlayedEpisodes: Int = 0
    private val seriesSkipStore: SeriesSkipStore? by lazy { appContext?.let(::SeriesSkipStore) }
    private val seriesPreferenceStore: SeriesPreferenceStore? by lazy { appContext?.let(::SeriesPreferenceStore) }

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
        seriesPreferenceFor(item.type, item.imdbId, item.id, item.id)?.preferredAddonId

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

    private fun rememberSeriesPreferredAddon(
        mediaType: MediaType,
        imdbId: String?,
        titleId: String?,
        contentId: String,
        addonId: String?
    ) {
        if (addonId.isNullOrBlank()) return
        val key = seriesSkipKeyFor(mediaType, imdbId, titleId, contentId) ?: return
        seriesPreferenceStore?.savePreferredAddon(activeProfileId(), key, addonId)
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
        if (detail.item.type != MediaType.SERIES) return
        val nextEp = findNextEpisode(detail, currentEp) ?: return
        if (preparedNextEpisode?.forEpisodeId == currentEp.id || nextEpisodePreloadJob?.isActive == true) {
            return
        }

        nextEpisodePreloadJob = viewModelScope.launch {
            val (streams, subs) = runSuspendCatching {
                repository.loadStreamsAndSubtitles(detail, nextEp.id)
            }.getOrDefault(emptyList<StreamSource>() to emptyList())
            if (streams.isEmpty()) return@launch

            val ranked = runSuspendCatching {
                repository.rankPlaybackSources(
                    title = detail.item,
                    sources = streams,
                    preferredService = preferredConnectedDebridOrigin(),
                    deviceFilter = currentDeviceSourceFilter(),
                    preferredAddonId = preferredAddonIdFor(detail.item)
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
            if (playable == null || chosenOriginal == null) return@launch

            val failoverQueue = ranked.filter {
                it.id != chosenOriginal.id &&
                    it.id !in failedIds &&
                    (it.url == null || it.url != playable.url)
            }
            preparedNextEpisode = PreparedNextEpisode(
                forEpisodeId = currentEp.id,
                nextEpisode = nextEp,
                streams = streams,
                subtitles = subs,
                playable = playable,
                failoverQueue = failoverQueue
            )
        }
    }

    /**
     * The user left Details (Back). Cancels metadata/stream loading too, so a late detail load
     * can never start a new plugin run after Details closed.
     */
    fun closeDetail() {
        cancelBestSourceSearch()
        cancelNextEpisodePreload()
        detailJob?.cancel()
        detailJob = null
        streamsJob?.cancel()
        streamsJob = null
        playStreamJob?.cancel()
        playStreamJob = null
        releasePluginSandbox()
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
        searchCoordinator.onProfileOrModeChanged(next.activeProfile.id, next.activeProfile.isKids)
        val afterProfiles = next.profiles.map { it.id }.toSet()
        // A deleted profile takes its own watch history and favorites with it.
        val removed = beforeProfiles - afterProfiles
        if (removed.isNotEmpty()) {
            viewModelScope.launch {
                removed.forEach { pid ->
                    seriesPreferenceStore?.clearProfile(pid)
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
        if (eligibleToday.isNotEmpty()) {
            releaseNotifier?.notifyIfNeeded(
                alertsEnabled = true,
                items = eligibleToday,
                todayIso = todayIso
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

    fun pauseKidsRatingResolution() {
        kidsHomeRatingJob?.cancel()
        kidsHomeRatingJob = null
        _isCheckingKidsRatings.value = false
    }

    fun cancelKidsRatingResolution() {
        kidsHomeRatingJob?.cancel()
        kidsHomeRatingJob = null
        _isCheckingKidsRatings.value = false
        kidsHomeCandidateRows = emptyList()
        kidsHomeNextRowIndex = 0
        kidsHomeSessionBudget.set(com.quern.app.data.metadata.TmdbClient.MAX_KIDS_HOME_SESSION_LOOKUPS)
    }

    fun resumeKidsRatingResolution() {
        if (isSafeMode || !appSettings.value.activeProfile.isKids) {
            cancelKidsRatingResolution()
            return
        }
        if (!repository.tmdbClient.getConfig().isConfigured) return
        if (kidsHomeRatingJob?.isActive == true) return
        if (kidsHomeNextRowIndex >= kidsHomeCandidateRows.size || kidsHomeSessionBudget.get() <= 0) return

        val rowsToCheck = kidsHomeCandidateRows
        kidsHomeRatingJob = viewModelScope.launch {
            _isCheckingKidsRatings.value = true
            try {
                while (kidsHomeNextRowIndex < rowsToCheck.size) {
                    if (!isActive || !appSettings.value.activeProfile.isKids || isSafeMode) break
                    val budgetLeft = kidsHomeSessionBudget.get()
                    if (budgetLeft <= 0) break

                    val row = rowsToCheck[kidsHomeNextRowIndex]
                    val hadInitialRating = row.items.associate { "${it.type}_${it.id}" to !it.ageRating.isNullOrBlank() }
                    val unknownItems = row.items.filter { it.ageRating.isNullOrBlank() }
                    if (unknownItems.isEmpty()) {
                        logKidsHomeDecisions(row.title, row.items, hadInitialRating)
                        kidsHomeNextRowIndex++
                        continue
                    }

                    val enrichedUnknown = repository.tmdbClient.enrichMissingAgeRatingsForKids(
                        items = unknownItems,
                        maxLookups = budgetLeft,
                        allowNetwork = true,
                        onNetworkLookupConsumed = { kidsHomeSessionBudget.decrementAndGet() }
                    )
                    if (!isActive || !appSettings.value.activeProfile.isKids || isSafeMode) break

                    val enrichedById = enrichedUnknown.associateBy { "${it.type}_${it.id}" }
                    val resolvedRowItems = row.items.map { item -> enrichedById["${item.type}_${item.id}"] ?: item }
                    logKidsHomeDecisions(row.title, resolvedRowItems, hadInitialRating)
                    val updatedRows = _homeRows.value.map { existingRow ->
                        if (existingRow.id != row.id) {
                            existingRow
                        } else {
                            existingRow.copy(items = existingRow.items.map { item -> enrichedById["${item.type}_${item.id}"] ?: item })
                        }
                    }
                    val kidsSafeRows = DiscoveryAndLanguageHelper.filterRowsForKids(
                        updatedRows.filterNot { it.id == ReleaseAlertHelper.RELEASED_TODAY_ROW_ID },
                        isKidsProfile = true
                    )
                    val releasedToday = ReleaseAlertHelper.findReleasedToday(
                        rows = kidsSafeRows,
                        favorites = favorites.value
                    )
                    val baseWithoutToday = updatedRows.filterNot { it.id == ReleaseAlertHelper.RELEASED_TODAY_ROW_ID }
                    _homeRows.value = if (releasedToday.isNotEmpty()) {
                        val todayRow = CatalogRow(
                            id = ReleaseAlertHelper.RELEASED_TODAY_ROW_ID,
                            title = localizedMessage(R.string.home_released_today_title),
                            origin = SourceOrigin.TMDB,
                            items = releasedToday
                        )
                        listOf(todayRow) + baseWithoutToday
                    } else {
                        baseWithoutToday
                    }
                    if (!isSafeMode && releasedToday.isNotEmpty()) {
                        releaseNotifier?.notifyIfNeeded(
                            alertsEnabled = appSettings.value.releaseAlertsEnabled,
                            items = releasedToday
                        )
                    }
                    kidsHomeNextRowIndex++
                }
            } finally {
                _isCheckingKidsRatings.value = false
            }
        }
    }

    fun refreshHome() {
        homeJob?.cancel()
        cancelKidsRatingResolution()
        homeJob = viewModelScope.launch {
            if (syncEngine.hasPendingAccountReset() && !syncEngine.finishPendingAccountReset()) {
                _homeRows.value = emptyList()
                _isLoadingHome.value = false
                return@launch
            }
            _isLoadingHome.value = true
            try {
                val isKidsHome = appSettings.value.activeProfile.isKids
                repository.loadHomeCatalogsProgressive(
                    hiddenCatalogKeys = appSettings.value.hiddenCatalogKeys,
                    homeRowOrder = appSettings.value.homeRowOrder,
                    skipBackgroundBatches = isSafeMode,
                    isKidsProfile = isKidsHome
                ) { rows, isComplete ->
                    val releaseCandidateRows = DiscoveryAndLanguageHelper.filterRowsForKids(rows, isKidsHome)
                    val releasedToday = ReleaseAlertHelper.findReleasedToday(
                        rows = releaseCandidateRows,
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
                        if (isKidsHome && !isSafeMode && repository.tmdbClient.getConfig().isConfigured) {
                            startProgressiveKidsRatingResolution(rows)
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
                _isLoadingHome.value = false
            }
        }
    }

    private fun logKidsHomeDecisions(
        rowTitle: String,
        items: List<MediaItem>,
        hadInitialRatingByKey: Map<String, Boolean>
    ) {
        if (!BuildConfig.DEBUG) return
        items.forEach { item ->
            val decision = DiscoveryAndLanguageHelper.evaluateKidsSafety(item)
            val hadInitial = hadInitialRatingByKey["${item.type}_${item.id}"] == true
            val source = repository.tmdbClient.debugRatingSourceFor(item, hadInitial)
            android.util.Log.d(
                "QuernKids",
                "row=$rowTitle id=${item.id} tmdbId=${item.tmdbId ?: "-"} source=$source " +
                    "rawRating=${decision.rawRating ?: "null"} classification=${decision.classification.name} " +
                    "genreFallback=${decision.usedGenreFallback} allowed=${decision.allowed}"
            )
        }
    }

    /**
     * Resolves missing age ratings for Kids Home rows in effective Home order (first visible rows first)
     * with bounded concurrency and a 400-lookup session budget. Survives navigation via pause/resume.
     */
    private fun startProgressiveKidsRatingResolution(initialRows: List<CatalogRow>) {
        cancelKidsRatingResolution()
        if (isSafeMode || !appSettings.value.activeProfile.isKids) return
        val rowsToCheck = initialRows.filterNot {
            it.id.startsWith("collection_") || it.id == ReleaseAlertHelper.RELEASED_TODAY_ROW_ID
        }
        if (rowsToCheck.isEmpty()) return
        kidsHomeCandidateRows = rowsToCheck
        kidsHomeNextRowIndex = 0
        kidsHomeSessionBudget.set(com.quern.app.data.metadata.TmdbClient.MAX_KIDS_HOME_SESSION_LOOKUPS)
        resumeKidsRatingResolution()
    }

    fun openCastResults(name: String, personId: Int?) {
        searchCoordinator.openActorSearch(
            scope = viewModelScope,
            name = name,
            personId = personId,
            isResetPending = syncEngine.hasPendingAccountReset(),
            fetchPerson = { actorName, actorId, isKids ->
                repository.tmdbClient.personTitlesForProfile(actorName, actorId, isKids)
            },
            fetchAddonFallback = { actorName ->
                repository.searchAddonTitles(actorName, isKidsProfile = settingsStore.settings.value.activeProfile.isKids)
            }
        )
    }

    fun updateSearchQuery(query: String) {
        searchCoordinator.updateQuery(query)
    }

    fun performSearch() {
        searchCoordinator.performRegularSearch(
            scope = viewModelScope,
            isResetPending = syncEngine.hasPendingAccountReset(),
            fetchRemote = { q, isKids ->
                repository.searchEverywhere(q, isKidsProfile = isKids)
            },
            fetchLocalArabicMatches = { q ->
                (favorites.value + _homeRows.value.flatMap { it.items })
                    .filter { DiscoveryAndLanguageHelper.matchesNormalizedQuery(it.title, q) }
            }
        )
    }

    fun openDetail(item: MediaItem) {
        detailJob?.cancel()
        streamsJob?.cancel()
        pluginStreamsJob?.cancel()
        pluginStreamsJob = null
        bestSourceJob?.cancel()
        cancelNextEpisodePreload()
        consecutiveAutoPlayedEpisodes = 0
        detailJob = viewModelScope.launch {
            val initialProgress = runSuspendCatching { repository.getSavedWatchProgress(item.id) }.getOrNull()
            _detailState.value = DetailUiState(
                isLoading = true,
                detail = MediaDetail(item),
                isLoadingStreams = true,
                savedPositionMs = initialProgress?.positionMs ?: 0L,
                savedDurationMs = initialProgress?.durationMs ?: 0L
            )

            // For movies whose ID is already known, kick off stream loading immediately in parallel with metadata
            val canPreloadMovieStreams = item.type == MediaType.MOVIE && (
                !item.imdbId.isNullOrBlank() ||
                    item.id.startsWith("tt") ||
                    !item.sourceId.isNullOrBlank()
                )
            if (canPreloadMovieStreams) {
                streamsJob = viewModelScope.launch {
                    fetchStreamsForCurrentDetail(MediaDetail(item), null)
                }
            }

            val detail = runSuspendCatching { repository.loadDetail(item) }.getOrDefault(MediaDetail(item))
            val historyList = continueWatching.value
            val resumedEpisode = if (detail.item.type == MediaType.SERIES) {
                // If the user previously watched an episode of this series, pre-select it (or the next one if finished).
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
                    findNextEpisode(detail, matchedEp) ?: matchedEp
                } else {
                    matchedEp
                }
            } else null

            val selectedSeason = resumedEpisode?.seasonNumber ?: detail.seasons.firstOrNull() ?: 1
            val selectedEpisode = resumedEpisode ?: if (detail.item.type == MediaType.SERIES) {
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
                savedDurationMs = saved?.durationMs ?: 0L
            )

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
                    fetchStreamsForCurrentDetail(detail, selectedEpisode)
                }
            }
        }
    }

    fun selectSeason(season: Int) {
        val current = _detailState.value
        val detail = current.detail ?: return
        val ep = detail.episodesForSeason(season).firstOrNull()
        streamsJob?.cancel()
        pluginStreamsJob?.cancel()
        pluginStreamsJob = null
        bestSourceJob?.cancel()
        streamsJob = viewModelScope.launch {
            val saved = ep?.let { runSuspendCatching { repository.getSavedWatchProgress(it.id) }.getOrNull() }
            _detailState.value = current.copy(
                selectedSeason = season,
                selectedEpisode = ep,
                isLoadingStreams = true,
                isFindingBestSource = false,
                streams = emptyList(),
                savedPositionMs = saved?.positionMs ?: 0L,
                savedDurationMs = saved?.durationMs ?: 0L
            )
            fetchStreamsForCurrentDetail(detail, ep)
        }
    }

    fun selectEpisode(episode: Episode) {
        val current = _detailState.value
        val detail = current.detail ?: return
        streamsJob?.cancel()
        pluginStreamsJob?.cancel()
        pluginStreamsJob = null
        bestSourceJob?.cancel()
        streamsJob = viewModelScope.launch {
            val saved = runSuspendCatching { repository.getSavedWatchProgress(episode.id) }.getOrNull()
            _detailState.value = current.copy(
                selectedEpisode = episode,
                isLoadingStreams = true,
                isFindingBestSource = false,
                streams = emptyList(),
                savedPositionMs = saved?.positionMs ?: 0L,
                savedDurationMs = saved?.durationMs ?: 0L
            )
            fetchStreamsForCurrentDetail(detail, episode)
        }
    }

    fun cancelBestSourceSearch() {
        bestSourceJob?.cancel()
        bestSourceJob = null
        if (_detailState.value.isFindingBestSource) {
            _detailState.value = _detailState.value.copy(isFindingBestSource = false, resolvingStreamId = null)
        }
    }

    private suspend fun fetchStreamsForCurrentDetail(detail: MediaDetail, episode: Episode?) {
        pluginStreamsJob?.cancel()
        pluginStreamsJob = null

        val mergeMutex = Mutex()
        var baseStreams: List<StreamSource> = emptyList()
        var pluginStreams: List<StreamSource> = emptyList()
        var baseSubs: List<SubtitleTrack> = emptyList()

        suspend fun publishMerged() {
            val combined = mergeMutex.withLock { baseStreams + pluginStreams }
            val deviceFilter = currentDeviceSourceFilter()
            val prefService = preferredConnectedDebridOrigin()
            val prefAddon = preferredAddonIdFor(detail.item)
            val ranked = runSuspendCatching {
                repository.rankPlaybackSources(
                    title = detail.item,
                    sources = combined,
                    preferredService = prefService,
                    deviceFilter = deviceFilter,
                    preferredAddonId = prefAddon
                )
            }.getOrDefault(combined)
            val unranked = combined.filter { c -> ranked.none { it.id == c.id } }
            val ordered = ranked + unranked
            val suspectIds = SourceStreamGuard.findSuspectSourceIds(ordered)
            val topRecommended = ranked.firstOrNull { it.id !in suspectIds }
            val topReason = topRecommended?.let { top ->
                runSuspendCatching {
                    repository.explainBestSourceReason(
                        title = detail.item,
                        chosen = top,
                        allSources = ordered,
                        preferredService = prefService,
                        deviceFilter = deviceFilter,
                        preferredAddonId = prefAddon
                    )
                }.getOrNull()
            }
            val embeddedSubs = ordered.flatMap { it.subtitles }
            val allSubs = mergeMutex.withLock { (baseSubs + embeddedSubs).distinctBy { it.url } }
            _detailState.value = _detailState.value.copy(
                streams = ordered,
                subtitles = allSubs,
                bestSourceId = topRecommended?.id,
                bestSourceReason = topReason,
                deviceSourceFilter = deviceFilter,
                statusMessage = if (ordered.isNotEmpty()) null else _detailState.value.statusMessage
            )
        }

        // Launch plugins on their own independent Job so Play/Resume and addon isLoadingStreams
        // never wait on a hanging plugin. Safe Mode disables plugins for this session without
        // changing the saved pluginsEnabled preference.
        if (settingsStore.settings.value.pluginsEnabled && !isSafeMode) {
            pluginStreamsJob = viewModelScope.launch {
                runSuspendCatching {
                    pluginStreamRunner.fetchStreamsProgressive(
                        detail = detail,
                        episode = episode,
                        pluginsEnabled = settingsStore.settings.value.pluginsEnabled && !isSafeMode,
                        onStreamsUpdated = { latestPluginStreams ->
                            mergeMutex.withLock { pluginStreams = latestPluginStreams }
                            publishMerged()
                        }
                    )
                }
            }
        }

        coroutineScope {
            val scope = this
            runSuspendCatching {
                repository.loadStreamsAndSubtitlesProgressive(
                    detail = detail,
                    episodeId = episode?.id,
                    onStreamsUpdated = { latestStreams ->
                        scope.launch {
                            mergeMutex.withLock { baseStreams = latestStreams }
                            publishMerged()
                        }
                    },
                    onSubtitlesUpdated = { latestSubs ->
                        scope.launch {
                            mergeMutex.withLock { baseSubs = latestSubs }
                            publishMerged()
                        }
                    }
                )
            }
        }

        val finalStreams = _detailState.value.streams
        _detailState.value = _detailState.value.copy(
            isLoadingStreams = false,
            statusMessage = if (finalStreams.isEmpty()) {
                "No streams found yet. Add a stream Addon or link TorBox/Server in Settings → Services."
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
            cachedOnly = s.cachedOnlySources
        )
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
        val savedIntroTimings = ep?.id?.let { seriesSkipStore?.getEpisodeIntro(it) }
        val savedSeriesIntroTimings = seriesSkipKeyFor(
            mediaType = detail.item.type,
            imdbId = detail.item.imdbId,
            titleId = detail.item.id,
            contentId = contentKey
        )?.let { seriesSkipStore?.get(it) }
        val savedSeriesPref = seriesPreferenceFor(
            mediaType = detail.item.type,
            imdbId = detail.item.imdbId,
            titleId = detail.item.id,
            contentId = contentKey
        )
        return PlaybackRequest(
            contentId = contentKey,
            title = detail.item.title,
            subtitle = epLabel ?: detail.item.year,
            mediaType = detail.item.type,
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
            seriesPreference = savedSeriesPref
        )
    }

    fun playStream(stream: StreamSource) {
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

                val ranked = repository.rankPlaybackSources(
                    title = detail.item,
                    sources = state.streams,
                    preferredService = preferredConnectedDebridOrigin(),
                    deviceFilter = currentDeviceSourceFilter(),
                    preferredAddonId = preferredAddonIdFor(detail.item)
                )
                val failoverQueue = ranked.filter { it.id != stream.id && (it.url == null || it.url != playable.url) }
                val contentKey = ep?.id ?: detail.item.id
                val savedPos = repository.getSavedPositionMs(contentKey)
                rememberSeriesPreferredAddon(
                    mediaType = detail.item.type,
                    imdbId = detail.item.imdbId,
                    titleId = detail.item.id,
                    contentId = contentKey,
                    addonId = stream.addonId
                )

                _activePlayback.value = buildPlaybackRequest(
                    detail = detail,
                    ep = ep,
                    stream = playable,
                    availableSources = state.streams,
                    failoverQueue = failoverQueue,
                    externalSubtitles = state.subtitles,
                    startPositionMs = savedPos
                )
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
        bestSourceJob = viewModelScope.launch {
            _detailState.value = _detailState.value.copy(isFindingBestSource = true)
            try {
                detailJob?.takeIf { it.isActive }?.join()
                streamsJob?.takeIf { it.isActive }?.join()

                var state = _detailState.value
                val detail = state.detail ?: return@launch
                var ranked = repository.rankPlaybackSources(
                    title = detail.item,
                    sources = state.streams,
                    preferredService = preferredConnectedDebridOrigin(),
                    deviceFilter = currentDeviceSourceFilter(),
                    preferredAddonId = preferredAddonIdFor(detail.item)
                )
                var suspectIds = SourceStreamGuard.findSuspectSourceIds(state.streams)
                if (ranked.none { it.id !in suspectIds } && pluginStreamsJob?.isActive == true) {
                    pluginStreamsJob?.join()
                    state = _detailState.value
                    ranked = repository.rankPlaybackSources(
                        title = detail.item,
                        sources = state.streams,
                        preferredService = preferredConnectedDebridOrigin(),
                        deviceFilter = currentDeviceSourceFilter(),
                        preferredAddonId = preferredAddonIdFor(detail.item)
                    )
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

                if (playable == null || chosenOriginal == null) {
                    onNoPlayableSource()
                    return@launch
                }

                val failoverQueue = ranked.filter {
                    it.id != chosenOriginal.id &&
                        it.id !in failedDuringSelection &&
                        (it.url == null || it.url != playable.url)
                }
                val ep = state.selectedEpisode
                val contentKey = ep?.id ?: detail.item.id
                val startPos = if (startOver) 0L else repository.getSavedPositionMs(contentKey)

                _activePlayback.value = buildPlaybackRequest(
                    detail = detail,
                    ep = ep,
                    stream = playable,
                    availableSources = state.streams,
                    failoverQueue = failoverQueue,
                    externalSubtitles = state.subtitles,
                    startPositionMs = startPos
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                onNoPlayableSource()
            } finally {
                _detailState.value = _detailState.value.copy(
                    isFindingBestSource = false,
                    resolvingStreamId = null
                )
            }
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

    fun playNextEpisode(isAutoPlay: Boolean = false) {
        val state = _detailState.value
        val detail = state.detail ?: return
        val currentEp = state.selectedEpisode ?: return
        val nextEp = findNextEpisode(detail, currentEp) ?: return

        val settings = settingsStore.settings.value
        val transition = SeriesPlaybackPolicy.onEpisodeTransition(
            currentConsecutiveAutoPlays = consecutiveAutoPlayedEpisodes,
            isAutoPlay = isAutoPlay,
            enabled = settings.stillWatchingEnabled,
            threshold = settings.stillWatchingEpisodes
        )
        consecutiveAutoPlayedEpisodes = transition.nextConsecutiveAutoPlays
        val pauseForPrompt = transition.shouldPauseAndPrompt

        val prepared = preparedNextEpisode?.takeIf {
            it.forEpisodeId == currentEp.id && it.nextEpisode.id == nextEp.id
        }
        cancelNextEpisodePreload()

        playNextJob?.cancel()
        playNextJob = viewModelScope.launch {
            if (prepared != null && prepared.playable.isDirectlyPlayable) {
                _detailState.value = state.copy(
                    selectedSeason = nextEp.seasonNumber,
                    selectedEpisode = nextEp,
                    isLoadingStreams = false,
                    streams = prepared.streams,
                    subtitles = prepared.subtitles
                )
                val startPos = repository.getSavedPositionMs(nextEp.id)
                _activePlayback.value = buildPlaybackRequest(
                    detail = detail,
                    ep = nextEp,
                    stream = prepared.playable,
                    availableSources = prepared.streams,
                    failoverQueue = prepared.failoverQueue,
                    externalSubtitles = prepared.subtitles,
                    startPositionMs = startPos,
                    pauseForStillWatching = pauseForPrompt
                )
                return@launch
            }

            _detailState.value = state.copy(selectedSeason = nextEp.seasonNumber, selectedEpisode = nextEp, isLoadingStreams = true)
            val (streams, subs) = runSuspendCatching {
                repository.loadStreamsAndSubtitles(detail, nextEp.id)
            }.getOrDefault(emptyList<StreamSource>() to emptyList())
            _detailState.value = _detailState.value.copy(isLoadingStreams = false, streams = streams, subtitles = subs)
            val ranked = repository.rankPlaybackSources(
                title = detail.item,
                sources = streams,
                preferredService = preferredConnectedDebridOrigin(),
                deviceFilter = currentDeviceSourceFilter(),
                preferredAddonId = preferredAddonIdFor(detail.item)
            )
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
            if (playable != null && chosenOriginal != null) {
                val failoverQueue = ranked.filter {
                    it.id != chosenOriginal.id &&
                        it.id !in failedIds &&
                        (it.url == null || it.url != playable.url)
                }
                val startPos = repository.getSavedPositionMs(nextEp.id)
                _activePlayback.value = buildPlaybackRequest(
                    detail = detail,
                    ep = nextEp,
                    stream = playable,
                    availableSources = streams,
                    failoverQueue = failoverQueue,
                    externalSubtitles = subs,
                    startPositionMs = startPos,
                    pauseForStillWatching = pauseForPrompt
                )
            } else {
                _activePlayback.value = null
                _toastMessage.value = localizedMessage(R.string.toast_next_episode_missing, nextEp.seasonNumber, nextEp.episodeNumber)
            }
        }
    }

    suspend fun resolveStreamForPlayer(stream: StreamSource): StreamSource? =
        if (stream.isDirectlyPlayable) stream
        else runSuspendCatching { repository.debridManager.resolveStream(stream) }.getOrNull()

    fun onPlayerActiveStreamChanged(stream: StreamSource) {
        val current = _activePlayback.value ?: return
        rememberSeriesPreferredAddon(
            mediaType = current.mediaType,
            imdbId = current.imdbId,
            titleId = current.sourceMemoryTitle?.id,
            contentId = current.contentId,
            addonId = stream.addonId
        )
        _activePlayback.value = current.copy(stream = stream)
    }

    fun recordPlaybackSourceResult(stream: StreamSource, succeeded: Boolean) {
        if (succeeded) {
            repository.recordDeviceCodecResult(stream, succeeded = true)
        }
        val title = _activePlayback.value?.sourceMemoryTitle ?: return
        if (stream.addonId.isNullOrBlank()) return
        viewModelScope.launch {
            runSuspendCatching { repository.recordPlaybackSourceResult(title, stream, succeeded) }
        }
    }

    private fun findNextEpisode(detail: MediaDetail, current: Episode): Episode? =
        SeriesPlaybackPolicy.resolveEpisodeAndNext(
            episodes = detail.episodes,
            currentEpisodeId = current.id
        ).second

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
        val headers = repository.serverManager.getWebDavAuthHeaders(server)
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
        val validProfileIds = settingsStore.settings.value.profiles.map { it.id }.toSet()
        val extraProfiles = HomeFeaturesPolicy.resolveWatchTogetherProfileIds(
            activeProfileId = activeProfileId(),
            companionProfileIds = _watchTogetherProfileIds.value,
            allProfileIds = validProfileIds
        ).drop(1).toSet()
        viewModelScope.launch {
            repository.saveWatchProgress(
                progress = WatchProgress(
                    contentId = req.contentId,
                    title = req.title,
                    type = req.mediaType,
                    posterUrl = req.posterUrl,
                    backdropUrl = req.backdropUrl,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    episodeId = req.episodeId,
                    episodeLabel = req.subtitle,
                    lastStreamUrl = req.stream.url
                ),
                extraProfileIds = extraProfiles
            )
            if (shouldScrobble) {
                val pct = (positionMs.toFloat() / durationMs.toFloat()) * 100f
                repository.traktClient.scrobble(action, req.imdbId, req.mediaType, pct)
            }
        }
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
        playNextJob?.cancel()
        playNextJob = null
        cancelNextEpisodePreload()
        consecutiveAutoPlayedEpisodes = 0
        val finishedContentId = _activePlayback.value?.contentId
        lastScrobbleContentId = null
        lastScrobbleAction = null
        _activePlayback.value = null
        // Immediately refresh Resume button state on the Detail screen underneath
        val detail = _detailState.value.detail
        val targetId = _detailState.value.selectedEpisode?.id ?: detail?.item?.id ?: finishedContentId
        if (targetId != null) {
            viewModelScope.launch {
                val saved = runSuspendCatching { repository.getSavedWatchProgress(targetId) }.getOrNull()
                if (saved != null) {
                    _detailState.value = _detailState.value.copy(
                        savedPositionMs = saved.positionMs,
                        savedDurationMs = saved.durationMs
                    )
                }
            }
        }
    }

    fun resumeWatchProgress(progress: WatchProgress): Boolean {
        // For a finished series episode, fall back to Details so it selects the next episode at 0.
        if (progress.type == MediaType.SERIES &&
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
            repository.serverManager.getWebDavAuthHeaders(server)
        } else {
            emptyMap()
        }
        val resumeImdbId = progress.contentId.substringBefore(":").takeIf { it.startsWith("tt") }
        val savedIntroTimings = progress.episodeId?.let { seriesSkipStore?.getEpisodeIntro(it) }
        val savedSeriesIntroTimings = seriesSkipKeyFor(
            mediaType = progress.type,
            imdbId = resumeImdbId,
            titleId = null,
            contentId = progress.contentId
        )?.let { seriesSkipStore?.get(it) }
        val savedSeriesPref = seriesPreferenceFor(
            mediaType = progress.type,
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
            mediaType = progress.type,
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
            seriesPreference = savedSeriesPref
        )
        _activePlayback.value = request

        // For direct-resume, hydrate series metadata (and missing title logo) in the background
        // without delaying playback start.
        resumeMetaJob?.cancel()
        val targetSessionId = request.sessionId
        if (progress.type == MediaType.SERIES) {
            resumeMetaJob = viewModelScope.launch {
                val detail = runSuspendCatching { repository.loadDetail(resumeSeriesItem) }.getOrNull()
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
                val nextEpLabel = nextEp?.let { "S${it.seasonNumber} E${it.episodeNumber} • ${it.title}" }
                val resolvedImdb = com.quern.app.data.metadata.IntroDbClient.extractImdbId(
                    detail.item.imdbId,
                    detail.item.id,
                    resolvedEpId,
                    active.contentId
                ) ?: active.imdbId
                val resolvedLogo = active.logoUrl
                    ?: repository.cachedLogoUrl(detail.item)
                    ?: runSuspendCatching { repository.resolveHeroMeta(detail.item).logoUrl }.getOrNull()
                        ?.takeIf { it.isNotBlank() }
                val expectedRuntimeMinutes = currentEp?.runtimeMinutes?.takeIf { it > 0 }
                    ?: SourceStreamGuard.parseRuntimeMinutes(detail.runtime)
                    ?: SourceStreamGuard.parseRuntimeMinutes(detail.item.runtime)
                val hydratedEpIntro = active.episodeIntroTimings
                    ?: resolvedEpId?.let { seriesSkipStore?.getEpisodeIntro(it) }
                val hydratedSeriesIntro = active.seriesIntroTimings
                    ?: seriesSkipKeyFor(
                        mediaType = detail.item.type,
                        imdbId = resolvedImdb,
                        titleId = detail.item.id,
                        contentId = active.contentId
                    )?.let { seriesSkipStore?.get(it) }
                val hydratedSeriesPref = active.seriesPreference
                    ?: seriesPreferenceFor(
                        mediaType = detail.item.type,
                        imdbId = resolvedImdb,
                        titleId = detail.item.id,
                        contentId = active.contentId
                    )

                if (currentEp != null) {
                    _detailState.value = _detailState.value.copy(
                        isLoading = false,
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
                        curr.copy(hiddenCatalogKeys = filteredHidden, homeRowOrder = filteredOrder)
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
            val status = repository.debridManager.saveAndValidate(type, apiKey)
            _toastMessage.value = if (status.isConnected) {
                "${type.displayName} connected (${status.username ?: status.plan ?: "Active"})"
            } else if (apiKey.isBlank()) {
                "${type.displayName} disconnected"
            } else {
                status.error ?: "Invalid ${type.displayName} API key"
            }
        }
    }

    fun refreshCloudLibrary() {
        viewModelScope.launch {
            _isLoadingCloud.value = true
            _cloudItems.value = runSuspendCatching { repository.debridManager.getAllCloudItems() }.getOrDefault(emptyList())
            _isLoadingCloud.value = false
        }
    }

    fun saveMediaServer(config: MediaServerConfig, onResult: (ServerTestResult) -> Unit) {
        viewModelScope.launch {
            val result = repository.serverManager.testAndSaveServer(config)
            _toastMessage.value = result.message
            if (result.success) refreshHome()
            onResult(result)
        }
    }

    fun deleteMediaServer(id: String) {
        viewModelScope.launch {
            repository.serverManager.deleteServer(id)
            val prefix = "server_${id}_"
            settingsStore.update { curr ->
                val nextOrder = curr.homeRowOrder.filterNot { it.startsWith(prefix) }
                if (nextOrder.size != curr.homeRowOrder.size) curr.copy(homeRowOrder = nextOrder) else curr
            }
            refreshHome()
        }
    }

    fun browseWebDav(serverId: String, pathUrl: String? = null) {
        viewModelScope.launch {
            _webDavEntries.value = runSuspendCatching {
                repository.serverManager.browseWebDav(serverId, pathUrl)
            }.getOrDefault(emptyList())
        }
    }

    fun saveTmdbConfig(apiKey: String, language: String) {
        viewModelScope.launch {
            if (apiKey.isBlank()) {
                repository.tmdbClient.saveConfig(TmdbConfig("", language))
                _tmdbConfig.value = repository.tmdbClient.getConfig()
                _toastMessage.value = localizedMessage(R.string.toast_tmdb_disconnected)
                refreshHome()
                return@launch
            }
            val check = repository.tmdbClient.testConnection(apiKey)
            check.onSuccess {
                repository.tmdbClient.saveConfig(TmdbConfig(apiKey.trim(), language))
                _tmdbConfig.value = repository.tmdbClient.getConfig()
                _toastMessage.value = it
                refreshHome()
            }.onFailure {
                _toastMessage.value = it.message ?: localizedMessage(R.string.toast_tmdb_auth_failed)
            }
        }
    }

    fun startTraktDeviceAuth(clientId: String, clientSecret: String) {
        viewModelScope.launch {
            repository.traktClient.saveClientCredentials(clientId, clientSecret)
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
                _toastMessage.value = "Trakt connected as ${state.username ?: "User"}"
            }.onFailure {
                _toastMessage.value = it.message ?: localizedMessage(R.string.toast_activation_pending)
            }
        }
    }

    fun disconnectTrakt() {
        repository.traktClient.disconnect()
        _traktState.value = repository.traktClient.getState()
        _traktDeviceCode.value = null
        _toastMessage.value = localizedMessage(R.string.toast_trakt_disconnected)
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
